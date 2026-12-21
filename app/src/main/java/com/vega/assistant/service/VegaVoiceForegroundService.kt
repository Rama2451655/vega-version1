package com.vega.assistant.service

import com.vega.assistant.core.AppName
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.vega.assistant.MainActivity
import com.vega.assistant.core.AssistantState
import com.vega.assistant.core.VegaSettings
import com.vega.assistant.service.WakeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File

/**
 * Offline wake-word listener.
 *
 * This service deliberately does NOT use Android SpeechRecognizer. It keeps one
 * AudioRecord stream open while idle and runs Sherpa-ONNX keyword spotting locally.
 * The microphone is released as soon as a wake phrase is detected or the assistant
 * takes over the microphone for a command/conversation.
 */
class VegaVoiceForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "vega_background_voice_channel"
        const val NOTIFICATION_ID = 4010
        const val ACTION_STOP = "com.vega.assistant.action.STOP_WAKE"
        const val ACTION_PAUSE_PAYMENT = "com.vega.assistant.action.PAUSE_PAYMENT"
        const val ACTION_RESUME_PAYMENT = "com.vega.assistant.action.RESUME_PAYMENT"
        private const val TAG = "VegaOfflineWake"
        private const val SAMPLE_RATE = 16_000
        private const val MODEL_ARCHIVE_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/" +
                "sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2"
        private const val MODEL_DIR = "vega-kws-zipformer-zh-en"
    }

    private val main = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeSettings = VegaSettings()
    private var keywordSpotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null
    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private val wakeAlreadyHandled = AtomicBoolean(false)

    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var capturing = false
    @Volatile private var paymentPaused = false
    private var pauseStatus = ""
    private var lastMessage = "Offline wake-word active"
    private val payTick = object : Runnable {
        override fun run() {
            if (!paymentPaused) return
            val reason = PaymentPause.tick(this@VegaVoiceForegroundService)
            if (reason != null) resumeFromPayment(reason) else main.postDelayed(this, 1500L)
        }
    }
    private var idleChecks = 0

    private val loopRunnable = Runnable { startOfflineCapture() }
    private val resumeRunnable = Runnable { resumeIfIdle() }

    @Volatile private var saverOn = false
    @Volatile private var pausedSince = 0L
    @Volatile private var forceStart = false

    /**
     * Safety net: if the listener is paused for too long (the app crashed or was killed mid-conversation) or its mic
     * thread died, start listening again. Without this the wake word could stay dead until you pressed the mic button.
     */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            saverOn = SuperSaver.isOn(this@VegaVoiceForegroundService)
            if (!paymentPaused && keywordSpotter != null) {
                val waited = if (paused && pausedSince > 0) android.os.SystemClock.elapsedRealtime() - pausedSince else 0L
                val stalePause = paused && waited > 12_000L
                val dead = !paused && !capturing && captureThread?.isAlive != true
                if (stalePause || dead) {
                    Log.w(TAG, "Watchdog restarting wake listening (stalePause=$stalePause dead=$dead)")
                    if (waited > 30_000L) forceStart = true   // the app looks stuck "busy": listen anyway
                    paused = false
                    pausedSince = 0L
                    idleChecks = 0
                    main.removeCallbacks(loopRunnable)
                    main.post(loopRunnable)
                }
            }
            verifyExec.execute { runCatching { com.vega.assistant.voice.SoundEnhancer.refreshIfChanged(applicationContext) } }   // re-tune for video/music and speaker/earbuds
            main.postDelayed(this, 5_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Thread { runCatching { com.vega.assistant.voice.SoundEnhancer.applyAll(applicationContext) } }.apply { isDaemon = true }.start()   // soft 3D sound, off the main thread
        HmmCue.prepare(applicationContext)   // sound + audio tracks ready before the first "Vega"
        createChannel()
        val micGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            stopSelf()
            return
        }
        try {
            startForeground(NOTIFICATION_ID, buildNotification("Preparing offline wake-word engine…"))
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start foreground service", e)
            stopSelf()
            return
        }

        running = true
        if (PaymentPause.isActive(this)) {
            paymentPaused = true
            PaymentGuard.manualPause = true
            pauseStatus = PaymentPause.statusText(this)
            main.postDelayed(payTick, 1500L)
        }
        saverOn = SuperSaver.isOn(this)
        main.postDelayed(watchdog, 15_000L)
        WakeBridge.pauseCallback = { main.post { pauseUntilIdle() } }
        WakeBridge.capturingProvider = { capturing && !paused }

        ioScope.launch {
            try {
                val ds = com.vega.assistant.core.SettingsDataStore(
                    applicationContext,
                    com.vega.assistant.core.KeystoreCryptoManager()
                )
                wakeSettings = ds.settingsFlow.first()
                ioScope.launch {
                    ds.settingsFlow.collect { latest -> wakeSettings = latest }
                }

                initEngine()
            } catch (t: Throwable) {
                Log.e(TAG, "Wake service settings load failed", t)
                scheduleInitRetry()
            }
        }
    }

    /** Loads (downloading once if needed) the wake model and starts listening. Never kills the service on failure. */
    private fun initEngine() {
        try {
            val modelDir = ensureModelInstalled()
            val model = createKeywordSpotter(modelDir)
            keywordSpotter = model
            main.post {
                updateNotification("Offline wake-word active · Say Hey ${AppName.current}")
                startOfflineCapture()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Offline wake-word initialization failed", t)
            scheduleInitRetry()
        }
    }

    /** No internet on first run (model download) used to stop the service for good; now it keeps retrying. */
    private fun scheduleInitRetry() {
        main.post {
            updateNotification("Wake-word setup failed · retrying (needs internet once)")
            main.postDelayed({
                if (running && keywordSpotter == null) ioScope.launch { initEngine() }
            }, 15_000L)
        }
    }

    private fun ensureModelInstalled(): File {
        val modelDir = File(filesDir, MODEL_DIR)
        val encoder = File(modelDir, "encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx")
        val decoder = File(modelDir, "decoder-epoch-13-avg-2-chunk-16-left-64.onnx")
        val joiner = File(modelDir, "joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx")
        val tokens = File(modelDir, "tokens.txt")
        val keywords = File(modelDir, "keywords.txt")
        if (encoder.length() > 100_000 && decoder.length() > 50_000 &&
            joiner.length() > 20_000 && tokens.exists() && keywords.exists()
        ) {
            keywords.writeText(buildKeywordsText(tokens))
            return modelDir
        }

        updateNotification("Downloading offline wake-word model (one-time setup)…")
        modelDir.mkdirs()
        val archive = File(cacheDir, "vega-kws-model.tar.bz2")
        val connection = java.net.URL(MODEL_ARCHIVE_URL).openConnection() as java.net.HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = true
            connection.connect()
            if (connection.responseCode !in 200..299) {
                error("Model download failed: HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                archive.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        val required = setOf(
            encoder.name, decoder.name, joiner.name, "tokens.txt"
        )
        val found = mutableSetOf<String>()
        org.apache.commons.compress.archivers.tar.TarArchiveInputStream(
            org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(
                java.io.BufferedInputStream(java.io.FileInputStream(archive))
            )
        ).use { tar ->
            while (true) {
                val entry = tar.nextTarEntry ?: break
                val baseName = entry.name.substringAfterLast('/')
                if (entry.isFile && baseName in required) {
                    val destination = File(modelDir, baseName)
                    destination.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = tar.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                    found += baseName
                }
            }
        }
        archive.delete()
        check(found.containsAll(required)) {
            "Wake-word model archive is incomplete. Found: $found"
        }

        // English phoneme tokens for the wake phrases. "Vega" is pronounced
        // RUHK-shee; the pronunciation variants are accepted by the local KWS decoder.
        keywords.writeText(buildKeywordsText(tokens))
        return modelDir
    }

    /**
     * Many pronunciations of the name so a slightly "off" Vega still triggers:
     * Vega / Veega / Vaga / Vegha, with Hey / Hi / Ok prefixes.
     */
    /**
     * Keywords for the CURRENT assistant name: the name and its 10 misspellings, each with a rough pronunciation,
     * with and without Hey/Hi/Ok. Lines using a phone the model does not know are dropped (an unknown token would
     * crash the spotter); if nothing usable is left, the built-in Vega list is used.
     */
    private fun buildKeywordsText(tokensFile: File): String {
        val name = wakeSettings.assistantName.ifBlank { "Vega" }
        val known = runCatching {
            tokensFile.readLines().mapNotNull { it.trim().split(' ', '\t').firstOrNull()?.takeIf { t -> t.isNotEmpty() } }.toHashSet()
        }.getOrDefault(hashSetOf())

        // Hand-tuned pronunciations (Indian-English style) for "Vega", the name people really say.
        // The generic generator below covers any custom name.
        val handTuned: List<String> = if (com.vega.assistant.ai.WakeFuzzy.skeleton(name) == "vg") listOf(
            // "Vega": VEE-guh (US), VAY-guh (UK / Indian English), VEH-guh, plus a long final vowel (VAY-gaa)
            "V IY1 G AH0", "V EY1 G AH0", "V EH1 G AH0", "V IY1 G AA1", "V EY1 G AA1", "V EH1 G AA1", "V AA1 G AH0"
        ) else emptyList()

        val words = LinkedHashSet<String>()
        words.add(com.vega.assistant.ai.WakeNameVariants.clean(name))
        // Up to 36 spellings of the name for the sound-based listener (generated + learned). Only plain a-z ones can be turned into sounds.
        com.vega.assistant.ai.WakeNameVariants.all(name, 60)
            .filter { v -> v.all { c -> c in 'a'..'z' || c == ' ' } && v.replace(" ", "").length >= 4 }   // very short ones would wake on any noise
            .take(36)
            .forEach { words.add(it) }

        // Prefix -> label. A bare name needs a clearer match than "Hey <name>", which keeps the music / TV from waking her.
        val prefixes = listOf(
            "" to "WAKE", "HH EY1" to "HEY_WAKE", "HH AY1" to "HEY_WAKE", "OW1 K EY1" to "OK_WAKE",
            "HH AH0 M" to "HEY_WAKE", "HH EH1 L OW0" to "HEY_WAKE"
        )
        val seen = HashSet<String>()
        val sb = StringBuilder()
        fun add(pron: String, shortWord: Boolean, isChosenName: Boolean = false) {
            if (!known.containsAll(pron.split(' '))) return
            for ((prefix, label) in prefixes) {
                if (prefix.isNotEmpty() && !known.containsAll(prefix.split(' '))) continue
                val phones = if (prefix.isEmpty()) pron else "$prefix $pron"
                // bare name: stricter (0.20 / 0.26 for short forms); with Hey/Hi/Ok: easier (0.12), so "hay vega" always works
                // The name the user chose is made easier to trigger than the generated misspellings.
                // Short names ("Vega", 2 syllables) are the easiest to trigger by accident, so the BARE name needs a
                // clearer match (0.24) while "Hey Vega" stays easy (0.10): the "Hey" adds the extra syllable that
                // Other assistants rely on to avoid false wakes.
                val threshold = if (prefix.isNotEmpty()) { if (isChosenName) 0.08f else 0.12f }
                    else if (isChosenName) (if (shortWord) 0.16f else 0.12f) else if (shortWord) 0.26f else 0.20f
                val boost = if (isChosenName) "2.0" else "1.5"
                if (seen.add("$phones@$label") && seen.size <= 700) {
                    sb.append(phones).append(" :").append(boost).append(" #").append(threshold).append(" @").append(label).append('\n')
                }
            }
        }
        // The chosen name goes in first, with more vowel guesses, so it always gets the easier settings.
        val chosen = com.vega.assistant.ai.WakeNameVariants.clean(name).replace(" ", "")
        for (pron in com.vega.assistant.ai.SimpleG2P.pronunciations(chosen, 3)) add(pron, chosen.length <= 5, true)
        handTuned.forEach { add(it, it.split(' ').size <= 4, isChosenName = com.vega.assistant.ai.WakeFuzzy.skeleton(name) == "vg") }
        var rank = 0
        for (word in words) {
            val shortWord = word.replace(" ", "").length <= 5
            // the best spellings get two pronunciations, the rest one (keeps the listener fast)
            val prons = if (rank++ < 18) 2 else 1
            for (pron in com.vega.assistant.ai.SimpleG2P.pronunciations(word.replace(" ", ""), prons)) add(pron, shortWord)
        }
        if (sb.isEmpty()) {
            Log.w(TAG, "No usable wake pronunciations for '$name'; falling back to built-in Vega keywords")
            return legacyKeywordsText(tokensFile) + mediaWordKeywords(known) + com.vega.assistant.ai.CallWordKeywords.keywordsText(known)
        }
        return sb.toString() + mediaWordKeywords(known) + com.vega.assistant.ai.CallWordKeywords.keywordsText(known)
    }

    /**
     * Name-free media words. They only act while something is playing (or paused) and, with a voiceprint enrolled,
     * only for the owner's voice (see the MEDIA_ branch in the capture loop).
     */
    private fun mediaWordKeywords(known: Set<String>): String {
        val words = listOf(
            "MEDIA_NEXT" to listOf("N EH1 K S T" to "0.22"),
            "MEDIA_PREVIOUS" to listOf("P R IY1 V IY0 AH0 S" to "0.18", "P R IY1 V Y AH0 S" to "0.18"),
            "MEDIA_PAUSE" to listOf("P AO1 Z" to "0.24", "P AA1 Z" to "0.24"),
            "MEDIA_RESUME" to listOf("R IH0 Z UW1 M" to "0.22", "R IY0 Z UW1 M" to "0.22"),
            "MEDIA_CONTINUE" to listOf("K AH0 N T IH1 N Y UW0" to "0.22"),
            "MEDIA_REPEAT" to listOf("R IH0 P IY1 T" to "0.24", "R IY0 P IY1 T" to "0.24")
        )
        val sb = StringBuilder()
        for ((label, prons) in words) for ((pron, thr) in prons) {
            if (known.isNotEmpty() && !known.containsAll(pron.split(' '))) continue
            sb.append(pron).append(" :1.5 #").append(thr).append(" @").append(label).append('\n')
        }
        return sb.toString()
    }

    private fun legacyKeywordsText(tokensFile: File): String {
        val known = runCatching {
            tokensFile.readLines().mapNotNull { it.trim().split(' ', '\t').firstOrNull()?.takeIf { t -> t.isNotEmpty() } }.toHashSet()
        }.getOrDefault(hashSetOf<String>())
        // Built-in pronunciations of "Vega".
        val names = listOf(
            "V IY1 G AH0", "V EY1 G AH0", "V EH1 G AH0", "V IY1 G AA1", "V EY1 G AA1", "V EH1 G AA1", "V AA1 G AH0"
        )
        val prefixes = listOf(
            "" to "VEGA", "HH EY1" to "HEY_VEGA", "HH AY1" to "HEY_VEGA", "OW1 K EY1" to "OK_VEGA"
        )
        val sb = StringBuilder()
        for ((prefix, label) in prefixes) for (n in names) {
            val phones = if (prefix.isEmpty()) n else "$prefix $n"
            if (known.isNotEmpty() && !known.containsAll(phones.split(' '))) continue
            sb.append(phones).append(" :1.5 #").append(if (prefix.isEmpty()) "0.2" else "0.12").append(" @").append(label).append('\n')
        }
        return sb.toString()
    }

    private fun createKeywordSpotter(modelDir: File): KeywordSpotter {
        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = File(modelDir, "encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx").absolutePath,
                decoder = File(modelDir, "decoder-epoch-13-avg-2-chunk-16-left-64.onnx").absolutePath,
                joiner = File(modelDir, "joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx").absolutePath
            ),
            tokens = File(modelDir, "tokens.txt").absolutePath,
            numThreads = 1,
            provider = "cpu",
            modelType = "zipformer2"
        )
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = modelConfig,
            maxActivePaths = 4,
            keywordsFile = File(modelDir, "keywords.txt").absolutePath,
            keywordsScore = 1.0f,
            keywordsThreshold = 0.12f,
            numTrailingBlanks = 1
        )
        return KeywordSpotter(config = config)
    }

    private fun startOfflineCapture() {
        if (paymentPaused) return   // Vega is switched off for a payment
        if (!running || paused || keywordSpotter == null) return
        if (!forceStart && WakeBridge.busyProvider?.invoke() == true) {
            scheduleResume(800L)
            return
        }
        forceStart = false
        if (captureThread?.isAlive == true) {
            scheduleResume(500L)
            return
        }

        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) {
            Log.e(TAG, "Invalid AudioRecord buffer size: $minBytes")
            scheduleResume(3000L)
            return
        }

        // While music / a video / her own voice plays out of the phone speaker, use the communication mic source: the phone's
        // echo canceller is tied to it, so the speaker sound is subtracted before the wake engine and voiceprint hear it.
        val speakerPlayback = !outputIsPrivateCached() && (musicPlayingCached() || com.vega.assistant.voice.SelfSoundGuard.inSelfWindow(1500L))
        // During a call, never the "communication" source: it is privacy-sensitive and is silenced then. VOICE_RECOGNITION is the source an
        // Accessibility service may keep using next to a call.
        val inCallNow = runCatching { CallActions.inCall() }.getOrDefault(false)
        val primarySource = if (speakerPlayback && !inCallNow) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val recorder = try {
            val vr = AudioRecord(
                primarySource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBytes * 2, SAMPLE_RATE * 2 / 5)
            )
            if (vr.state == AudioRecord.STATE_INITIALIZED) vr else {
                runCatching { vr.release() }
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBytes * 2, SAMPLE_RATE * 2 / 5)
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "AudioRecord creation failed", t)
            scheduleResume(3000L)
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            scheduleResume(3000L)
            return
        }

        val kws = keywordSpotter ?: run {
            recorder.release()
            return
        }
        val kwsStream = try {
            kws.createStream()
        } catch (t: Throwable) {
            Log.e(TAG, "Unable to create KWS stream", t)
            recorder.release()
            scheduleResume(3000L)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            runCatching {
                if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                    android.media.audiofx.AcousticEchoCanceler.create(recorder.audioSessionId)?.enabled = true
                }
                if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                    android.media.audiofx.NoiseSuppressor.create(recorder.audioSessionId)?.enabled = true
                }
            }
        }
        preferBuiltInMic(recorder)   // v17: never pull the earbuds into call mode (low-quality audio) just to listen
        audioRecord = recorder
        stream = kwsStream
        wakeAlreadyHandled.set(false)
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                recorder.registerAudioRecordingCallback(mainExecutor, object : android.media.AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>) {
                        val mine = configs.firstOrNull { it.clientAudioSessionId == recorder.audioSessionId } ?: return
                        WakeBridge.captureSilenced = mine.isClientSilenced
                    }
                })
            }
        }
        try {
            recorder.startRecording()
        } catch (t: Throwable) {
            Log.e(TAG, "AudioRecord start failed", t)
            cleanupCapture()
            scheduleResume(3000L)
            return
        }

        capturing = true
        updateNotification("Offline wake-word active · Say Hey ${AppName.current}")
        captureThread = Thread({ captureLoop(recorder, kwsStream, kws) }, "VegaOfflineKws").apply {
            priority = Thread.MIN_PRIORITY + 2
            start()
        }
    }

    /**
     * v17: Bluetooth earbuds drop to phone-call quality (mono, muffled) as soon as their microphone is used.
     * Listening through the phone's own microphone instead keeps music and videos in full A2DP quality.
     */
    private fun headsetMic(am: android.media.AudioManager) =
        am.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= 31 && !am.isMusicActive &&
                    (it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == 26))
        }

    @Volatile private var bluetoothMicOn = false

    /** Gives Bluetooth earbuds their music quality back. */
    private fun releaseBluetoothMic() {
        if (!bluetoothMicOn || Build.VERSION.SDK_INT < 31) return
        bluetoothMicOn = false
        runCatching { (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).clearCommunicationDevice() }
    }

    private fun preferBuiltInMic(rec: AudioRecord) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val mic = am.getDevices(android.media.AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC }
            val headset = headsetMic(am)
            if (headset != null && Build.VERSION.SDK_INT >= 31 &&
                (headset.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO || headset.type == 26)) {
                bluetoothMicOn = am.availableCommunicationDevices.firstOrNull { it.type == headset.type }
                    ?.let { am.setCommunicationDevice(it) } ?: false
            }
            val chosen = headset ?: mic
            if (chosen != null) rec.setPreferredDevice(chosen)
        }
    }

    @Volatile private var privateOutCheckedAt = 0L
    @Volatile private var privateOutCached = false

    /** True when sound goes to earbuds / headphones (so songs cannot leak into the microphone). Cached for 1.5 s. */
    private fun outputIsPrivateCached(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - privateOutCheckedAt > 1500L) {
            privateOutCheckedAt = now
            privateOutCached = runCatching {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return@runCatching false
                val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                        it.type == 26 // TYPE_BLE_HEADSET (API 31)
                }
            }.getOrDefault(false)
        }
        return privateOutCached
    }

    /** While a song or video plays out of the phone speaker, a bare name in the lyrics must not wake her: only "Hey / Ok <name>". */
    private val speakerMusicNeedsHey = false

    @Volatile private var musicCheckedAt = 0L
    @Volatile private var musicCached = false

    /** AudioManager.isMusicActive, refreshed at most every 600 ms (the capture loop runs 50 times a second). */
    private fun musicPlayingCached(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - musicCheckedAt > 600L) {
            musicCheckedAt = now
            musicCached = runCatching {
                (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).isMusicActive
            }.getOrDefault(false)
        }
        return musicCached
    }

    @Volatile private var lastMediaWordAt = 0L

    /**
     * "next / previous / pause / resume / continue / repeat" without the assistant's name: executed at once from here.
     * Safety: only when it makes sense (something plays / is paused), never during her own speech, and with a voiceprint
     * enrolled only for the owner's voice (a short word gets a slightly lower bar than a full wake phrase).
     */
    private fun handleMediaWord(label: String, ring: FloatArray, writePos: Int, filled: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastMediaWordAt < 700L) return   // "next next" / echo of the same word: one action only
        if (com.vega.assistant.voice.SelfSoundGuard.inSelfWindow(900L)) return
        val cmd = when (label) {
            "MEDIA_NEXT" -> "next"
            "MEDIA_PREVIOUS" -> "previous"
            "MEDIA_PAUSE" -> "pause"
            "MEDIA_RESUME", "MEDIA_CONTINUE" -> "play"
            "MEDIA_REPEAT" -> "repeat"
            else -> return
        }
        val ownerGateOn = wakeSettings.onlyOwnerVoice && wakeSettings.ownerVoiceprintCsv.isNotBlank()
        if (ownerGateOn && filled < 3200) return
        // Copy the last 1.2 s now (cheap); everything slow runs on a worker. With Accessibility on, the "is a reel / Short on
        // screen" check walks the screen's view tree through Binder: done on the microphone thread it froze listening.
        val n = minOf(filled, 19200)
        val recent = if (ownerGateOn) FloatArray(n) { ring[(writePos - n + it + ring.size) % ring.size] } else FloatArray(0)
        val csv = wakeSettings.ownerVoiceprintCsv
        val musicSpkNow = musicPlayingCached() && !outputIsPrivateCached()
        // v18: the voiceprint (the slow part) starts at once on its own thread while the "does this make sense now" check runs
        // beside it; the command fires the moment both agree. No main-thread hop for music / video players.
        val simFuture: java.util.concurrent.Future<Float?>? = if (ownerGateOn) {
            embedExec.submit<Float?> {
                runCatching {
                    val needF = (com.vega.assistant.voice.OwnerVoiceprintEngine.threshold(false, musicSpkNow) - 0.08f).coerceAtLeast(0.30f)
                    com.vega.assistant.voice.OwnerVoiceprintEngine.extractEmbedding(applicationContext, recent, allowNetworkDownload = false)
                        ?.let { com.vega.assistant.voice.OwnerVoiceprintEngine.scoreWithStyles(applicationContext, csv, recent, it, needF) }
                }.getOrNull()
            }
        } else null
        mediaExec.execute {
            runCatching {
                if (PaymentGuard.blocked(this)) { simFuture?.cancel(true); return@runCatching }
                if (!com.vega.assistant.voice.MediaVoiceActions.applicable(this, cmd)) { simFuture?.cancel(true); return@runCatching }
                if (simFuture != null) {
                    val sim = runCatching { simFuture.get(900L, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull() ?: return@runCatching
                    val need = (com.vega.assistant.voice.OwnerVoiceprintEngine.threshold(false, musicSpkNow) - 0.08f).coerceAtLeast(0.30f)
                    if (sim < need) { Log.i(TAG, "Media word ignored (similarity=$sim, needed=$need)"); return@runCatching }
                } else if (musicSpkNow) {
                    return@runCatching   // no voiceprint and the sound comes from the speaker: the video itself could say "next"
                }
                // debounce only on success, so a missed word can be repeated at once
                val t = android.os.SystemClock.elapsedRealtime()
                if (t - lastMediaWordAt < 700L) return@runCatching
                lastMediaWordAt = t
                com.vega.assistant.voice.MediaVoiceActions.runFast(applicationContext, cmd)
            }
        }
    }

    @Volatile private var lastCallWordAt = 0L
    private val callExec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "vega-call-word") }

    /**
     * "hang up", "mute", "hold the call", "speaker on", "conference"... heard by the offline spotter DURING a call, with no wake name.
     * Only acts while a call is going on. Safety: the caller's voice can come out of the loudspeaker, so with the loudspeaker on the words
     * are accepted only for the owner's voice (voiceprint), or, without a voiceprint, only "speaker off".
     */
    private fun handleCallWord(label: String, ring: FloatArray, writePos: Int, filled: Int) {
        val kind = com.vega.assistant.ai.CallWordKeywords.kindFor(label) ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastCallWordAt < 1500L) return
        if (!CallActions.inCall()) return
        if (com.vega.assistant.voice.SelfSoundGuard.inSelfWindow(900L)) return
        val ownerGateOn = wakeSettings.onlyOwnerVoice && wakeSettings.ownerVoiceprintCsv.isNotBlank()
        val loud = CallHub.state.value.speaker
        if (!ownerGateOn && loud && !com.vega.assistant.ai.CallWordKeywords.acceptedOnLoudspeakerWithoutVoiceprint(kind)) return
        if (ownerGateOn && filled < 3200) return
        val n = minOf(filled, 19200)
        val recent = if (ownerGateOn) FloatArray(n) { ring[(writePos - n + it + ring.size) % ring.size] } else FloatArray(0)
        val csv = wakeSettings.ownerVoiceprintCsv
        callExec.execute {
            runCatching {
                if (ownerGateOn) {
                    val live = com.vega.assistant.voice.OwnerVoiceprintEngine.extractEmbedding(applicationContext, recent, allowNetworkDownload = false)
                        ?: return@runCatching
                    val need = (com.vega.assistant.voice.OwnerVoiceprintEngine.threshold(false, loud) - 0.08f).coerceAtLeast(0.30f)
                    val sim = com.vega.assistant.voice.OwnerVoiceprintEngine.scoreWithStyles(applicationContext, csv, recent, live, need)
                    if (sim < need) { Log.i(TAG, "Call word ignored (similarity=$sim, needed=$need)"); return@runCatching }
                }
                val t = android.os.SystemClock.elapsedRealtime()
                if (t - lastCallWordAt < 1500L) return@runCatching
                lastCallWordAt = t
                main.post {
                    runCatching {
                        val app = applicationContext
                        val done = CallActions.byKind(app, kind)
                        // nothing is spoken (the caller would hear it): a buzz and a message tell what happened
                        CallActions.feedback(app, kind, done, if (done) null else CallActions.whyNot(app, kind))
                    }
                }
            }
        }
    }

    private val mediaExec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "vega-media-word").apply { priority = Thread.MAX_PRIORITY - 1 } }
    /** Dedicated worker for the media-word voiceprint so it never waits behind the wake-word check. */
    private val embedExec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "vega-media-embed").apply { priority = Thread.MAX_PRIORITY - 1 } }

    /** One worker for the voiceprint check: the neural model must never run on the microphone thread (it made the mic buffer overflow = lag). */
    private val verifyExec = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "vega-voiceprint").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    private fun fireWake(label: String) {
        if (!wakeAlreadyHandled.compareAndSet(false, true)) return
        val spoken = wakeSettings.assistantName.ifBlank { "Vega" }
        val phrase = when {
            label.contains("OK_") -> "Ok $spoken"
            label.contains("HEY_") -> "Hey $spoken"
            else -> spoken
        }
        main.post { onWakeHeard(phrase) }
    }

    private fun captureLoop(recorder: AudioRecord, kwsStream: OnlineStream, kws: KeywordSpotter) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE)
        val chunkSize = if (saverOn) 800 else 640 // 40 ms normally, 50 ms in super power saving (fewer CPU wake-ups)
        val shortBuffer = ShortArray(chunkSize)
        val floatBuffer = FloatArray(chunkSize)
        val ringCapacity = SAMPLE_RATE * 2 // last 2.0 seconds of audio for speaker voiceprint check
        val audioRing = FloatArray(ringCapacity)
        var ringWritePos = 0
        var ringFilled = 0
        var silentChunks = 0
        var zeroRun = 0       // consecutive chunks of perfect digital silence: Android is silencing this microphone
        var readErrors = 0
        var noiseFloor = 0f   // slow average of background loudness; the silence gate follows it
        try {
            while (running && capturing && !paused) {
                val read = recorder.read(shortBuffer, 0, shortBuffer.size)
                if (read <= 0) {
                    // Used to spin the CPU at 100% when the mic returned an error. Back off, then let the watchdog restart.
                    readErrors++
                    if (readErrors > 40) { Log.w(TAG, "Mic read keeps failing, stopping capture"); break }
                    try { Thread.sleep(25L) } catch (_: InterruptedException) { break }
                    continue
                }
                readErrors = 0
                // music started: hand the Bluetooth earbuds back to it
                if (bluetoothMicOn && musicPlayingCached()) { releaseBluetoothMic(); preferBuiltInMic(recorder) }
                var peak = 0
                for (i in 0 until read) {
                    val s = shortBuffer[i].toInt()
                    val absVal = if (s < 0) -s else s
                    if (absVal > peak) peak = absVal
                    val f = s * (1.0f / 32768.0f)
                    floatBuffer[i] = f
                    audioRing[ringWritePos] = f
                    ringWritePos = (ringWritePos + 1) % ringCapacity
                    if (ringFilled < ringCapacity) ringFilled++
                }
                // Exactly zero for ~1.6 s during a call = the phone gave the microphone to the call and this app gets nothing.
                if (peak == 0) {
                    zeroRun++
                    if (zeroRun == 40 && CallActions.inCall()) WakeBridge.captureSilenced = true
                } else {
                    zeroRun = 0
                    if (WakeBridge.captureSilenced) WakeBridge.captureSilenced = false
                }
                // Skip heavy ONNX neural decoding during extended dead silence to save CPU/battery
                // In a noisy room a fixed gate never closes and the neural decoder runs non-stop (heat + battery).
                // The gate now rises with the room noise, but real speech is far louder than the floor so it still passes.
                if (noiseFloor == 0f) noiseFloor = peak.toFloat()
                else if (peak <= noiseFloor * 2.5f + 40f) noiseFloor = (noiseFloor * 0.97f + peak * 0.03f).coerceAtMost(1500f)
                val gate = maxOf(if (saverOn) 60 else 28, (noiseFloor * 1.8f).toInt())
                if (peak < gate) {
                    silentChunks++
                    if (silentChunks > (if (saverOn) 12 else 20)) continue
                } else {
                    // Sound after a skipped silence: first feed the 0.6 s before it, so the soft start of
                    // "Hey <name>" is not lost.
                    if (silentChunks > (if (saverOn) 12 else 20)) {
                        val before = minOf(9600, ringFilled - read)
                        if (before > 0) {
                            val from = (ringWritePos - read - before + ringCapacity) % ringCapacity
                            kwsStream.acceptWaveform(FloatArray(before) { audioRing[(from + it) % ringCapacity] }, SAMPLE_RATE)
                        }
                    }
                    silentChunks = 0
                }
                val samples = if (read == chunkSize) floatBuffer else floatBuffer.copyOf(read)
                kwsStream.acceptWaveform(samples, SAMPLE_RATE)
                while (kws.isReady(kwsStream)) {
                    kws.decode(kwsStream)
                    val result = kws.getResult(kwsStream)
                    if (result.keyword.isNotBlank()) {
                        if (result.keyword.uppercase().startsWith("CALL_")) {
                            handleCallWord(result.keyword.uppercase(), audioRing, ringWritePos, ringFilled)
                            kws.reset(kwsStream)
                            continue
                        }
                        if (result.keyword.uppercase().startsWith("MEDIA_")) {
                            handleMediaWord(result.keyword.uppercase(), audioRing, ringWritePos, ringFilled)
                            kws.reset(kwsStream)
                            continue
                        }
                        // While music / a video is playing, the song itself can sound like the name. Then only the clearer
                        // "Hey / Hi / Ok / Hmm <name>" forms wake her, so the music is not interrupted again and again.
                        // v16: no extra gate while media plays: just "Vega ..." now works over music and videos.
                        // (Turn on "Only my voice" so songs and videos can never wake her by accident.)
                        // v17: music or a video on the phone speaker can say the name by accident. Earbuds cannot leak into the
                        // microphone, so there the bare name still works.
                        if (speakerMusicNeedsHey && musicPlayingCached() && !outputIsPrivateCached()) {
                            val lbl = result.keyword.uppercase()
                            if (!(lbl.contains("OK_") || lbl.contains("HEY_"))) {
                                kws.reset(kwsStream)
                                continue
                            }
                        }
                        // Biometric Voiceprint Lock: if "Only My Voice" is enabled and enrolled, verify speaker identity first
                        val ownerGateOn = wakeSettings.onlyOwnerVoice && wakeSettings.ownerVoiceprintCsv.isNotBlank()
                        val selfPlay = com.vega.assistant.voice.SelfSoundGuard.inSelfWindow(if (outputIsPrivateCached()) 700L else 1100L)
                        val musicSpk = musicPlayingCached() && !outputIsPrivateCached()
                        // Her own voice must never wake her. (With a voiceprint, the owner can still barge in: higher bar below.)
                        if (!ownerGateOn && selfPlay) {
                            kws.reset(kwsStream)
                            continue
                        }
                        if (ownerGateOn && ringFilled < 3200) {
                            // Too little audio to check the speaker yet (capture just restarted): do not let it through unchecked.
                            kws.reset(kwsStream)
                            continue
                        }
                        if (ownerGateOn) {
                            // Last 1.5 s only (the wake word), checked on a worker thread: no more frozen microphone.
                            val n = minOf(ringFilled, 24000)
                            val recent = FloatArray(n) { audioRing[(ringWritePos - n + it + ringCapacity) % ringCapacity] }
                            val csv = wakeSettings.ownerVoiceprintCsv
                            val label = result.keyword.uppercase()
                            kws.reset(kwsStream)
                            verifyExec.execute {
                                runCatching {
                                    val live = com.vega.assistant.voice.OwnerVoiceprintEngine.extractEmbedding(
                                        applicationContext, recent, allowNetworkDownload = false
                                    )
                                    // Strict: a voice that cannot be checked is ignored too.
                                    val need = com.vega.assistant.voice.OwnerVoiceprintEngine.threshold(selfPlay, musicSpk)
                                    val sim = live?.let { com.vega.assistant.voice.OwnerVoiceprintEngine.scoreWithStyles(applicationContext, csv, recent, it, need) } ?: 0f
                                    if (sim < need) {
                                        Log.i(TAG, "Ignored voice (similarity=$sim, needed=$need, self=$selfPlay, music=$musicSpk)")
                                        return@runCatching
                                    }
                                    // Clean, confident match: let the voiceprint learn it (improves a little every day).
                                    if (live != null && !selfPlay && !musicSpk) {
                                        com.vega.assistant.voice.OwnerVoiceprintEngine.learnFromConfirmedVoice(applicationContext, live, sim)
                                    }
                                    fireWake(label)
                                }
                            }
                            continue
                        }
                        if (wakeAlreadyHandled.get().not()) {
                            fireWake(result.keyword.uppercase())
                            return
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (running && !paused) Log.e(TAG, "Offline wake capture failed", t)
        } finally {
            capturing = false
            WakeBridge.captureSilenced = false
            cleanupCapture(recorder, kwsStream)
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeDeviceScreenIfLocked() {
        runCatching {
            val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
            if (!pm.isInteractive) {
                val wl = pm.newWakeLock(
                    android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        android.os.PowerManager.ON_AFTER_RELEASE,
                    "vega:wake_on_phrase"
                )
                wl.acquire(4_000L)
            }
        }
    }

    /**
     * Does NOT pause the player any more (pausing it on every wake is what made "next / previous" fail and left the music
     * stopped). It only remembers that music was playing, so it is brought back when the assistant is done.
     */
    private fun pauseAnyPlayingMediaNow() {
        runCatching {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            if (am.isMusicActive) VegaMediaNotificationListener.pausedByVega = true
        }
    }

    private fun onWakeHeard(phrase: String) {
        if (!running || paused) return
        if (PaymentGuard.blocked(this)) return   // stay silent and hands-off in payment / banking apps
        HmmCue.play()   // FIRST thing: the "hmm?" is heard the instant her name is detected
        paused = true
        pausedSince = android.os.SystemClock.elapsedRealtime()
        main.removeCallbacks(loopRunnable)
        main.removeCallbacks(resumeRunnable)
        stopCapture()
        // Hand off to the app FIRST (next main-loop tick, AudioRecord is released by the
        // capture thread's finally block); media pause / screen wake / popup run after.
        main.post {
            val handler = WakeBridge.handler
            if (handler != null) {
                handler(phrase)
            } else {
                runCatching {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                            .putExtra("vega_quick_cmd", phrase)
                            .putExtra("vega_from_wake", true)
                    )
                }
            }
            wakeDeviceScreenIfLocked()
            runCatching {
                VegaOverlayService.showPopup(
                    context = this,
                    state = AssistantState.LISTENING,
                    headline = "Yes",
                    subText = "${AppName.current} is active",
                    heard = "",
                    reply = ""
                )
            }
            pauseAnyPlayingMediaNow()
        }
        main.postDelayed(resumeRunnable, 600L)
    }

    private fun pauseUntilIdle() {
        paused = true
        if (pausedSince == 0L) pausedSince = android.os.SystemClock.elapsedRealtime()
        idleChecks = 0
        main.removeCallbacks(loopRunnable)
        stopCapture()
        main.removeCallbacks(resumeRunnable)
        main.postDelayed(resumeRunnable, 300L)
    }

    private fun resumeIfIdle() {
        if (!running || paymentPaused) return
        if (WakeBridge.busyProvider?.invoke() == true) {
            idleChecks = 0
            // a long companion voice chat is not a "stuck" pause: keep the watchdog from grabbing the microphone
            if (WakeBridge.companionVoiceActive) pausedSince = android.os.SystemClock.elapsedRealtime()
            main.removeCallbacks(resumeRunnable)
            main.postDelayed(resumeRunnable, 120L)
            return
        }
        if (++idleChecks < 1) {
            main.removeCallbacks(resumeRunnable)
            main.postDelayed(resumeRunnable, 300L)
            return
        }
        idleChecks = 0
        paused = false
        pausedSince = 0L
        main.removeCallbacks(loopRunnable)
        main.postDelayed(loopRunnable, 30L)
    }

    private fun scheduleResume(delayMs: Long) {
        main.removeCallbacks(loopRunnable)
        main.postDelayed(loopRunnable, delayMs)
    }

    private fun stopCapture() {
        releaseBluetoothMic()
        capturing = false
        runCatching { audioRecord?.stop() }
    }

    @Synchronized
    private fun cleanupCapture(
        recorder: AudioRecord? = audioRecord,
        kwsStream: OnlineStream? = stream
    ) {
        if (recorder != null) {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
        if (kwsStream != null) runCatching { kwsStream.release() }
        if (audioRecord === recorder) audioRecord = null
        if (stream === kwsStream) stream = null
        if (captureThread === Thread.currentThread()) captureThread = null
    }

    override fun onDestroy() {
        runCatching { verifyExec.shutdownNow() }; runCatching { mediaExec.shutdownNow() }; runCatching { embedExec.shutdownNow() }
        running = false
        paused = true
        main.removeCallbacks(loopRunnable)
        main.removeCallbacks(resumeRunnable)
        main.removeCallbacks(payTick)
        main.removeCallbacks(watchdog)
        stopCapture()
        val worker = captureThread
        runCatching { worker?.join(1000L) }
        cleanupCapture()
        runCatching { keywordSpotter?.release() }
        keywordSpotter = null
        WakeBridge.pauseCallback = null
        WakeBridge.capturingProvider = null
        ioScope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE_PAYMENT) {
            beginPaymentPause()
            return START_STICKY
        }
        if (intent?.action == ACTION_RESUME_PAYMENT) {
            if (paymentPaused) resumeFromPayment("you tapped Resume")
            return START_STICKY
        }
        // ACTION_STOP is ignored on purpose: the name must always work. Use the wake-word switch in Settings to turn it off.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Swiping the app away from Recents must not kill the wake word: schedule an immediate restart. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        runCatching {
            val restart = PendingIntent.getService(
                this, 7, Intent(this, VegaVoiceForegroundService::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
            )
            val am = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
            am.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 1500L, restart)
        }
    }

    private fun beginPaymentPause() {
        if (paymentPaused) return
        pauseStatus = PaymentPause.begin(this)
        paymentPaused = true
        main.removeCallbacks(loopRunnable)
        main.removeCallbacks(resumeRunnable)
        stopCapture()
        updateNotification(lastMessage)
        main.removeCallbacks(payTick)
        main.postDelayed(payTick, 1500L)
    }

    private fun resumeFromPayment(reason: String) {
        main.removeCallbacks(payTick)
        PaymentPause.end(this, reason)
        paymentPaused = false
        paused = false
        updateNotification(lastMessage)
        scheduleResume(400L)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "${AppName.current} Offline Wake Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps ${AppName.current} ready for offline wake-word detection."
                setSound(null, null)
                enableVibration(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val payIntent = Intent(this, VegaVoiceForegroundService::class.java).apply {
            action = if (paymentPaused) ACTION_RESUME_PAYMENT else ACTION_PAUSE_PAYMENT
        }
        val pendingPay = PendingIntent.getService(
            this, 2, payIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(if (paymentPaused) "${AppName.current} is paused for payment" else "${AppName.current} is waiting for its name")
            .setContentText(if (paymentPaused) pauseStatus else message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (paymentPaused) pauseStatus else message))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingOpen)
            .addAction(0, if (paymentPaused) "Resume now" else "Pause for payment", pendingPay)
            .build()
    }

    private fun updateNotification(message: String) {
        lastMessage = message
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(message))
    }
}

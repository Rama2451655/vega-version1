package com.vega.assistant.voice

import com.vega.assistant.core.AppName
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.vega.assistant.core.AssistantState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.vega.assistant.service.WakeBridge
import java.util.Locale
import java.util.UUID

class VoiceAndSystemController(
    private val context: Context,
    private val onStateChanged: (AssistantState) -> Unit,
    private val onPartialSpeech: (String) -> Unit,
    private val onSpeechResult: (String) -> Unit,
    private val onSpeechError: (String) -> Unit,
    private val isContinuousDictationActiveProvider: () -> Boolean
) {
    data class ContactCandidate(
        val displayName: String,
        val phoneNumber: String,
        val label: String = ""   // Mobile / Work / Home, used to tell two contacts with the same name apart
    )

    data class AppLaunchOutcome(
        val opened: Boolean,
        val matchedLabel: String?,
        val message: String
    )

    enum class CallLaunchResult {
        DIRECT_CALL_STARTED,
        OPENED_DIALER_FALLBACK,
        FAILED
    }

    enum class ScreenUnlockResult {
        UNLOCKED_OR_DISMISSED,
        PROMPTED_SYSTEM_KEYGUARD
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var activeVoiceName: String = ""
    private var activeRate: Float = 1.04f
    private var activePitch: Float = 1.02f
    private val _availableVoices = MutableStateFlow<List<String>>(emptyList())
    val availableVoices: StateFlow<List<String>> = _availableVoices.asStateFlow()
    @Volatile var lastRmsDb: Float = 0f
    /** Set by the ViewModel: true when "Only my voice" is on and a voiceprint is enrolled. */
    @Volatile var ownerGateEnabled: () -> Boolean = { false }
    private val voiceGuard by lazy { CommandVoiceGuard(context.applicationContext) }
    fun verifyOwner(enrolledCsv: String): Boolean? {
        val wasRunning = guardRunning
        guardRunning = false
        if (!wasRunning) return null
        return runCatching { voiceGuard.verify(enrolledCsv) }.getOrNull()
    }

    // Parallel "only my voice" check for COMMANDS. It opens a second mic reader next to the speech recognizer, so it is only
    // used when music / a video plays out of the phone speaker (the case where other voices can reach the command), and it
    // switches itself off for good if the phone answers with a mic error.
    @Volatile private var guardRunning = false
    @Volatile private var parallelGuardBroken = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var onSpeechFinished: (() -> Unit)? = null
    var muteCueStreamsEnabled: Boolean = true
    private var lastLanguageTag: String = "en-IN"
    private var micRetryCount = 0
    // v15.4: detect "recognizer opened but the mic delivered nothing" and retry instead of closing the pop-up
    @Volatile private var listenStartedAt = 0L
    @Volatile private var speechBegan = false
    private var earlyRetryCount = 0
    private var internalRetry = false
    private var wakeReleaseWaited = false
    private var wakeWaitTicks = 0
    private var lastTtsTag: String? = null

    /** True when the UI says "listening" but nothing has been heard for a while: the recognizer is probably dead. */
    fun isListeningStale(): Boolean = !speechBegan && listenStartedAt > 0L && System.currentTimeMillis() - listenStartedAt > 4000L
    private var languageFallbackUsed = false
    @Volatile private var latestPartialText: String = ""
    @Volatile private var turnResultDelivered: Boolean = false
    private var fastCommitRunnable: Runnable? = null
    private var instantRunnable: Runnable? = null
    /** Set by the ViewModel: returns a stability delay (ms) when a partial transcript is a command that is safe to run early. */
    @Volatile var instantPartialMatcher: ((String) -> Long?)? = null

    /** Prefer Android's on-device recognizer so voice commands work with no internet. */
    private fun createRecognizer(): SpeechRecognizer =
        if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }

    private fun describeSpeechError(code: Int): String = when (code) {
        1 -> "Speech timed out. Try again."
        2 -> "Offline speech pack missing. Tap Download below and ${AppName.current} will fetch it."
        3 -> "Microphone audio problem. Close other apps using the mic and try again."
        4 -> "Speech server error. Try again in a moment."
        5 -> "Speech service client error. Update the Google app and try again."
        8 -> "Speech service is busy. Try again."
        9 -> "Microphone permission missing. Allow Microphone for ${AppName.current} in phone Settings > Apps > ${AppName.current} > Permissions."
        10 -> "Too many requests. Wait a few seconds and try again."
        11 -> "Speech service disconnected. Update or enable the Google app."
        12, 13 -> "This language is not available offline yet. Tap Download below and ${AppName.current} will fetch the pack."
        else -> "Speech recognition error ($code)."
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) runCatching {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
            lastTtsTag = null
            if (ttsReady) {
                runCatching { tts?.playSilentUtterance(5L, TextToSpeech.QUEUE_FLUSH, "mid_warm") }   // loads the voice now
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == "mid_warm") return   // silent engine warm-up, not a real reply
                        SelfSoundGuard.onSpeechStarted()
                        mainHandler.post { onStateChanged(AssistantState.SPEAKING) }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId?.startsWith("mid_") == true) return   // streaming chunk, more is coming
                        SelfSoundGuard.onSpeechEnded()
                        mainHandler.post {
                            releaseSpeechAudioFocus()
                            val next = onSpeechFinished
                            onSpeechFinished = null
                            if (next != null) {
                                // let the speaker's tail die out, or the mic re-opens on the end of her own sentence
                                mainHandler.postDelayed({ next.invoke() }, if (SelfSoundGuard.outputIsPrivate(context)) 300L else 480L)
                            } else {
                                onStateChanged(AssistantState.IDLE)
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        SelfSoundGuard.onSpeechEnded()
                        mainHandler.post {
                            releaseSpeechAudioFocus()
                            onSpeechFinished = null
                            onStateChanged(AssistantState.IDLE)
                        }
                    }
                })
            }
        }
    }

    /** True when the last listening turn ended only because nobody spoke (so a continued conversation may re-open the mic). */
    @Volatile var lastEndWasSilence = false

    fun requestSpeechAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            // MAY_DUCK: music, reels and videos keep playing a little quieter while she listens or speaks.
            // (GAIN_TRANSIENT used to make players PAUSE, which is why every reply stopped your music.)
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .setAcceptsDelayedFocusGain(false)
                .build()
            audioFocusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    fun releaseSpeechAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
    }

    private var lastVoiceStyleKey: String = ""

    fun setVoiceStyle(presetTitle: String, deviceVoiceName: String, rate: Float, pitch: Float) {
        activeVoiceName = deviceVoiceName
        com.vega.assistant.service.CallVoice.preferredVoiceName = deviceVoiceName
        activeRate = rate
        activePitch = pitch
        val styleKey = "$presetTitle|$deviceVoiceName"
        if (ttsReady && styleKey == lastVoiceStyleKey) return   // same voice as last time: no slow voice-list scan
        if (ttsReady) lastVoiceStyleKey = styleKey
        lastTtsTag = null   // a new voice may reset the language: set it again on the next reply
        if (ttsReady && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            runCatching {
                // Only voices installed on the phone, so speech never waits for the internet.
                val voices = tts?.voices.orEmpty().filter { !it.isNetworkConnectionRequired && !it.features.contains("notInstalled") }
                val exact = if (deviceVoiceName.isNotBlank()) voices.firstOrNull { it.name == deviceVoiceName } else null
                val presetMatch = exact ?: voices.firstOrNull { v ->
                    when {
                        presetTitle.contains("Telugu", ignoreCase = true) -> v.locale.language.equals("te", ignoreCase = true)
                        presetTitle.contains("Hindi", ignoreCase = true) -> v.locale.language.equals("hi", ignoreCase = true)
                        presetTitle.contains("Crisp", ignoreCase = true) -> v.locale.country.equals("IN", ignoreCase = true) && v.name.contains("female", ignoreCase = true)
                        presetTitle.contains("Smooth", ignoreCase = true) -> v.locale.language.equals("en", ignoreCase = true)
                        presetTitle.contains("Calm", ignoreCase = true) -> v.locale.language.equals("en", ignoreCase = true)
                        else -> false
                    }
                }
                if (presetMatch != null) {
                    tts?.voice = presetMatch
                }
            }
        }
    }


    // ---------------------------------------------------------------------------------------------
    // Offline voices (text-to-speech) and offline speech recognition packs
    // ---------------------------------------------------------------------------------------------

    data class OfflineVoiceInfo(
        val name: String,
        val label: String,
        val languageTag: String,
        val installed: Boolean,
        val highQuality: Boolean
    )

    /** State of the offline speech-recognition (voice command) pack for one language. */
    data class OfflineSpeechState(
        val languageTag: String = "",
        val supported: Boolean = true,
        val installed: Boolean = false,
        val downloading: Boolean = false,
        val progress: Int = -1,
        val message: String = ""
    )

    private var packRecognizer: SpeechRecognizer? = null
    private val _speechPack = MutableStateFlow(OfflineSpeechState())
    /** Live state of the offline speech pack (checking / downloading / installed), shown on Home and Settings. */
    val speechPack: StateFlow<OfflineSpeechState> = _speechPack.asStateFlow()
    private val autoPackRequested = mutableSetOf<String>()

    /** Every offline-capable voice the speech engine knows, installed ones first. Downloadable ones are flagged. */
    fun listOfflineVoices(): List<OfflineVoiceInfo> {
        val engine = tts ?: return emptyList()
        if (!ttsReady) return emptyList()
        val priority = listOf("te", "hi", "en")
        return runCatching {
            engine.voices.orEmpty()
                .filter { !it.isNetworkConnectionRequired }
                .map { v ->
                    val code = v.name.substringAfter("x-", "").substringBefore("-").uppercase(Locale.ROOT)
                    val place = v.locale.getDisplayName(Locale.ENGLISH).ifBlank { v.locale.toLanguageTag() }
                    OfflineVoiceInfo(
                        name = v.name,
                        label = if (code.isNotBlank()) "$place \u00B7 $code" else place,
                        languageTag = v.locale.toLanguageTag(),
                        installed = !v.features.contains("notInstalled"),
                        highQuality = v.quality >= android.speech.tts.Voice.QUALITY_HIGH
                    )
                }
                .sortedWith(
                    compareByDescending<OfflineVoiceInfo> { it.installed }
                        .thenBy { v -> priority.indexOf(v.languageTag.substringBefore("-")).let { if (it < 0) 99 else it } }
                        .thenBy { it.label }
                )
        }.getOrDefault(emptyList())
    }

    /** Plays a short sample in the chosen voice so you can hear it before using it. */
    fun previewVoice(name: String, rate: Float, pitch: Float) {
        mainHandler.post {
            val engine = tts ?: return@post
            runCatching {
                val voice = engine.voices.orEmpty().firstOrNull { it.name == name } ?: return@post
                if (voice.features.contains("notInstalled")) return@post
                engine.voice = voice
                engine.setSpeechRate(rate)
                engine.setPitch(pitch)
                engine.speak("Hello, I am ${AppName.current}. This is how I will sound.", TextToSpeech.QUEUE_FLUSH, null, "preview_" + UUID.randomUUID())
            }
        }
    }

    /** Opens the speech engine's own voice-data downloader (Android only lets the engine download voices). */
    fun openVoiceDownloader(): Boolean {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val attempts = listOf(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(flags),
            Intent("com.android.settings.TTS_SETTINGS").addFlags(flags)
        )
        for (intent in attempts) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return false
    }

    /** Fallback for Android 12 and older, where apps cannot download speech packs themselves. */
    fun openSpeechPackSettings(): Boolean {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val attempts = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(flags),
            Intent(Settings.ACTION_SETTINGS).addFlags(flags)
        )
        for (i in attempts) if (runCatching { context.startActivity(i) }.isSuccess) return true
        return false
    }

    /** Checks whether the on-device speech recogniser pack for [languageTag] is installed (Android 13+). */
    fun checkOfflineSpeech(languageTag: String, callback: (OfflineSpeechState) -> Unit = {}) {
        val onResult: (OfflineSpeechState) -> Unit = { _speechPack.value = it; callback(it) }
        mainHandler.post {
            if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                onResult(OfflineSpeechState(languageTag, supported = false,
                    message = "This phone (Android 12 or older) cannot download speech packs inside apps. Use Open voice input settings."))
                return@post
            }
            runCatching {
                packRecognizer?.destroy()
                val rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                packRecognizer = rec
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                }
                rec.checkRecognitionSupport(intent, ContextCompat.getMainExecutor(context), object : android.speech.RecognitionSupportCallback {
                    override fun onSupportResult(support: android.speech.RecognitionSupport) {
                        val want = languageTag.lowercase(Locale.ROOT)
                        fun List<String>.has() = any { it.lowercase(Locale.ROOT) == want || it.lowercase(Locale.ROOT).substringBefore("-") == want.substringBefore("-") && !want.contains("-") }
                        val installed = support.installedOnDeviceLanguages.has()
                        val downloadable = support.supportedOnDeviceLanguages.has() || support.pendingOnDeviceLanguages.has()
                        onResult(OfflineSpeechState(
                            languageTag = languageTag,
                            supported = installed || downloadable,
                            installed = installed,
                            message = when {
                                installed -> "Offline speech pack installed."
                                downloadable -> "Not downloaded yet."
                                else -> "This language has no offline pack on this phone."
                            }
                        ))
                    }
                    override fun onError(error: Int) {
                        onResult(OfflineSpeechState(languageTag, supported = false, message = "Could not check the offline pack (error $error)."))
                    }
                })
            }.onFailure {
                onResult(OfflineSpeechState(languageTag, supported = false, message = "Offline speech is not available here."))
            }
        }
    }

    /** Downloads the offline speech pack inside the app (Android 13+). Progress is reported on Android 14+. */
    fun downloadOfflineSpeech(languageTag: String, callback: (OfflineSpeechState) -> Unit = {}) {
        val onUpdate: (OfflineSpeechState) -> Unit = { _speechPack.value = it; callback(it) }
        mainHandler.post {
            if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                onUpdate(OfflineSpeechState(languageTag, supported = false, message = "In-app download needs Android 13+."))
                return@post
            }
            runCatching {
                packRecognizer?.destroy()
                val rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                packRecognizer = rec
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                }
                onUpdate(OfflineSpeechState(languageTag, downloading = true, message = "Starting download\u2026"))
                if (Build.VERSION.SDK_INT >= 34) {
                    rec.triggerModelDownload(intent, ContextCompat.getMainExecutor(context), object : android.speech.ModelDownloadListener {
                        override fun onProgress(completedPercent: Int) {
                            onUpdate(OfflineSpeechState(languageTag, downloading = true, progress = completedPercent, message = "Downloading\u2026 $completedPercent%"))
                        }
                        override fun onSuccess() {
                            onUpdate(OfflineSpeechState(languageTag, installed = true, message = "Downloaded. Voice commands now work offline."))
                        }
                        override fun onScheduled() {
                            onUpdate(OfflineSpeechState(languageTag, downloading = true, message = "Download scheduled. It starts on Wi\u2011Fi or when the phone is idle."))
                        }
                        override fun onError(error: Int) {
                            onUpdate(OfflineSpeechState(languageTag, message = "Download failed (error $error). Check your internet and try again."))
                        }
                    })
                } else {
                    rec.triggerModelDownload(intent)
                    onUpdate(OfflineSpeechState(languageTag, downloading = true,
                        message = "Download requested. Check again in a minute."))
                }
            }.onFailure {
                onUpdate(OfflineSpeechState(languageTag, message = "Could not start the download."))
            }
        }
    }

    fun speak(
        text: String,
        languageTag: String,
        rate: Float,
        pitch: Float,
        listenAfterDone: Boolean = false,
        onDoneCallback: (() -> Unit)? = null
    ) {
        val cleaned = text.replace(Regex("[*_`#>]"), "").trim()
        if (cleaned.isEmpty()) {
            if (listenAfterDone) mainHandler.post { onDoneCallback?.invoke() }
            return
        }
        if (!ttsReady || tts == null) {
            onStateChanged(AssistantState.IDLE)
            if (listenAfterDone) mainHandler.post { onDoneCallback?.invoke() }
            return
        }

        onSpeechFinished = if (listenAfterDone) onDoneCallback else null
        SelfSoundGuard.onSpeakRequested(cleaned)
        requestSpeechAudioFocus()

        // Telugu-script text -> Telugu voice; Latin text -> Indian-English voice (reads English replies properly).
        val effectiveTag = when {
            com.vega.assistant.ai.VegaLanguage.hasTeluguScript(cleaned) -> "te-IN"
            com.vega.assistant.ai.VegaLanguage.hasDevanagariScript(cleaned) -> "hi-IN"
            languageTag.lowercase().startsWith("te") || languageTag.lowercase().startsWith("hi") -> "en-IN"
            else -> languageTag
        }
        if (lastTtsTag != effectiveTag) {
            val locale = Locale.forLanguageTag(effectiveTag)
            tts?.language = if ((tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_MISSING_DATA) >= 0) {
                locale
            } else {
                Locale.getDefault()
            }
            lastTtsTag = effectiveTag
        }
        tts?.setSpeechRate(rate.coerceIn(0.85f, 1.15f))
        tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
        onStateChanged(AssistantState.SPEAKING)
        tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, VoiceBoost.prepare(context), UUID.randomUUID().toString())
    }


    /** Streaming speech: speak each sentence the moment it arrives (first = flush old speech). */
    fun speakChunk(text: String, languageTag: String, rate: Float, pitch: Float, first: Boolean) {
        val cleaned = text.replace(Regex("[*_`#>]"), "").trim()
        if (cleaned.isEmpty()) return
        mainHandler.post {
            if (!ttsReady || tts == null) return@post
            if (first) {
                onSpeechFinished = null
                requestSpeechAudioFocus()
                val tag = when {
                    com.vega.assistant.ai.VegaLanguage.hasTeluguScript(cleaned) -> "te-IN"
                    com.vega.assistant.ai.VegaLanguage.hasDevanagariScript(cleaned) -> "hi-IN"
                    languageTag.lowercase().startsWith("te") || languageTag.lowercase().startsWith("hi") -> "en-IN"
                    else -> languageTag
                }
                if (lastTtsTag != tag) {
                    val locale = Locale.forLanguageTag(tag)
                    tts?.language = if ((tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_MISSING_DATA) >= 0) locale else Locale.getDefault()
                    lastTtsTag = tag
                }
                tts?.setSpeechRate(rate.coerceIn(0.85f, 1.15f))
                tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
                onStateChanged(AssistantState.SPEAKING)
            }
            SelfSoundGuard.onSpeakRequested(cleaned)
            tts?.speak(cleaned, if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, VoiceBoost.prepare(context), "mid_" + UUID.randomUUID())
        }
    }

    /** Call once the stream ends: runs [onDone] after the last queued sentence has been spoken. */
    fun finishSpeakChunks(onDone: (() -> Unit)?) {
        mainHandler.post {
            if (!ttsReady || tts == null) { onDone?.invoke(); return@post }
            onSpeechFinished = onDone
            tts?.playSilentUtterance(30, TextToSpeech.QUEUE_ADD, "end_" + UUID.randomUUID())
        }
    }

    fun stopSpeaking() {
        SelfSoundGuard.onSpeechEnded()
        onSpeechFinished = null
        releaseSpeechAudioFocus()
        tts?.stop()
        onStateChanged(AssistantState.IDLE)
    }

    /**
     * Silent speech recognition start with zero beep sound.
     */
    private var savedNotificationMuted = false
    private var savedSystemMuted = false

    private fun silenceRecognizerBeeps() {
        runCatching {
            val am = audioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                savedNotificationMuted = am.isStreamMute(AudioManager.STREAM_NOTIFICATION)
                savedSystemMuted = am.isStreamMute(AudioManager.STREAM_SYSTEM)
            }
        }
    }

    private fun restoreRecognizerBeeps() {
        mainHandler.postDelayed({
            runCatching {
                val am = audioManager ?: return@runCatching
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    if (!savedNotificationMuted) {
                        am.isStreamMute(AudioManager.STREAM_NOTIFICATION)
                    }
                    if (!savedSystemMuted) {
                        am.isStreamMute(AudioManager.STREAM_SYSTEM)
                    }
                }
            }
        }, 350L)
    }
    /** Builds the SpeechRecognizer ahead of time so the first wake has no setup delay. */
    fun prewarmRecognizer() {
        mainHandler.post {
            if (speechRecognizer == null) {
                runCatching {
                    if (SpeechRecognizer.isRecognitionAvailable(context)) {
                        speechRecognizer = createRecognizer()
                    }
                }
            }
        }
    }

    private var selfWaitTicks = 0

    // PackageManager query on the main thread on every listen cost ~5-20 ms each time; a positive answer never changes while the app runs.
    @Volatile private var recogAvailableCached = false
    private fun recogAvailable(): Boolean {
        if (recogAvailableCached) return true
        recogAvailableCached = SpeechRecognizer.isRecognitionAvailable(context)
        return recogAvailableCached
    }

    fun startListeningSilent(languageTag: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { startListeningSilent(languageTag) }
            return
        }
        lastLanguageTag = languageTag
        // v18: never open the microphone while she is still talking (her own voice would be heard as a command).
        if (SelfSoundGuard.speaking && selfWaitTicks < 10) {
            selfWaitTicks++
            mainHandler.postDelayed({ startListeningSilent(languageTag) }, 100L)
            return
        }
        selfWaitTicks = 0
        val micGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            onStateChanged(AssistantState.IDLE)
            onSpeechError(describeSpeechError(9))
            return
        }
        if (!recogAvailable()) {
            onStateChanged(AssistantState.IDLE)
            onSpeechError("No speech recognition service found. Install or enable the 'Google' app (Play Store) and set it in Settings > Apps > Default apps > Voice input.")
            return
        }
        // v15.5: the wake engine now also runs while she speaks (voice barge-in). If it still holds the mic,
        // release it and give it a moment before the recognizer opens, or the recognizer would hear silence.
        if (WakeBridge.capturingProvider?.invoke() == true && wakeWaitTicks < 12) {
            // Poll every 30 ms until the wake engine lets go of the mic (was a fixed 320 ms wait).
            wakeWaitTicks++
            runCatching { WakeBridge.pauseWakeListening() }
            mainHandler.postDelayed({ startListeningSilent(languageTag) }, 30L)
            return
        }
        wakeWaitTicks = 0
        wakeReleaseWaited = false
        runCatching { WakeBridge.pauseWakeListening() }
        // v17: listening needs no audio focus. Asking for it made music quieter (or paused YouTube), so only speaking asks for it.
        val musicOnNow = runCatching { audioManager?.isMusicActive == true }.getOrDefault(false)
        if (!musicOnNow) requestSpeechAudioFocus()
        // v18: while she listens, only YOUR voice may reach the recognizer: a playing song / video is paused for those few seconds
        // (it is restored afterwards, or skipped / paused by what you say), and earbuds use their own close microphone.
        if (musicOnNow) ListenIsolation.begin(context)
        fastCommitRunnable?.let { mainHandler.removeCallbacks(it) }
        instantRunnable?.let { mainHandler.removeCallbacks(it) }
        guardRunning = false
        if (!parallelGuardBroken && ownerGateEnabled() && SelfSoundGuard.musicOnSpeaker(context)) {
            runCatching { voiceGuard.start(); guardRunning = true }
        }
        latestPartialText = ""
        turnResultDelivered = false
        if (!internalRetry) earlyRetryCount = 0
        internalRetry = false
        speechBegan = false
        listenStartedAt = System.currentTimeMillis()
        onStateChanged(AssistantState.LISTENING)

        val recognizer = speechRecognizer ?: createRecognizer().also {
            speechRecognizer = it
        }
        runCatching { recognizer.cancel() }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                micRetryCount = 0
                languageFallbackUsed = false
                onStateChanged(AssistantState.LISTENING)
            }
            override fun onBeginningOfSpeech() { speechBegan = true; earlyRetryCount = 0; onStateChanged(AssistantState.LISTENING) }
            override fun onRmsChanged(rmsdB: Float) { lastRmsDb = rmsdB }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                onStateChanged(AssistantState.THINKING)
                fastCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                val r = Runnable {
                    val snap = latestPartialText.trim()
                    if (!turnResultDelivered && snap.isNotEmpty()) {
                        turnResultDelivered = true
                        latestPartialText = ""
                        onPartialSpeech("")
                        runCatching { recognizer.cancel() }
                        onSpeechResult(snap)
                    }
                }
                fastCommitRunnable = r
                mainHandler.postDelayed(r, 25L)
            }

            override fun onError(error: Int) {
                fastCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                if (guardRunning && (error == SpeechRecognizer.ERROR_AUDIO || error == SpeechRecognizer.ERROR_CLIENT)) {
                    parallelGuardBroken = true   // the second mic reader disturbed the recognizer on this phone: never use it again
                    guardRunning = false
                    runCatching { voiceGuard.stop() }
                }
                if (turnResultDelivered) return
                val snap = latestPartialText.trim()
                if (snap.isNotEmpty() && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    turnResultDelivered = true
                    latestPartialText = ""
                    onPartialSpeech("")
                    onSpeechResult(snap)
                    return
                }
                val languageProblem = error == 12 || error == 13 || error == 2 || error == 11
                if (languageProblem && !languageFallbackUsed && !lastLanguageTag.equals("en-IN", true)) {
                    languageFallbackUsed = true
                    hardResetRecognizer()
                    mainHandler.postDelayed({ startListeningSilent("en-IN") }, 60L)
                    return
                }
                val transientMicError = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_AUDIO ||
                    error == SpeechRecognizer.ERROR_CLIENT
                if (transientMicError && micRetryCount < 4) {
                    micRetryCount++
                    hardResetRecognizer()
                    mainHandler.postDelayed({ startListeningSilent(lastLanguageTag) }, 35L * micRetryCount)
                    return
                }
                // "No speech" reported within ~2.5 s of opening, before any voice was detected, means the mic was not
                // delivering audio (still held by the wake engine / audio focus not settled). Retry quietly.
                val noAudioYet = !speechBegan &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    System.currentTimeMillis() - listenStartedAt < 2500L
                if (noAudioYet && earlyRetryCount < 3 && !isContinuousDictationActiveProvider()) {
                    earlyRetryCount++
                    internalRetry = true
                    hardResetRecognizer()
                    mainHandler.postDelayed({ startListeningSilent(lastLanguageTag) }, 120L * earlyRetryCount)
                    return
                }
                micRetryCount = 0
                val isSilenceOrTimeout = error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                lastEndWasSilence = isSilenceOrTimeout
                if (isContinuousDictationActiveProvider() && isSilenceOrTimeout) {
                    mainHandler.postDelayed({
                        if (isContinuousDictationActiveProvider()) {
                            startListeningSilent(lastLanguageTag)
                        }
                    }, 150L)
                    return
                }
                onPartialSpeech("")
                onStateChanged(AssistantState.IDLE)
                if (!isSilenceOrTimeout) {
                    if (error == 2 || error == 12 || error == 13) {
                        val tag = lastLanguageTag
                        if (autoPackRequested.add(tag)) {
                            downloadOfflineSpeech(tag)   // fetch the pack inside the app; progress shows on Home
                        }
                    }
                    onSpeechError(describeSpeechError(error))
                }
            }

            override fun onResults(results: Bundle?) {
                lastEndWasSilence = false
                fastCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                if (turnResultDelivered) return
                turnResultDelivered = true
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { latestPartialText.trim() }
                latestPartialText = ""
                onPartialSpeech("")
                if (best.isNotBlank()) {
                    onSpeechResult(best)
                } else {
                    onStateChanged(AssistantState.IDLE)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    latestPartialText = partial
                    onPartialSpeech(partial)
                    // "next" / "next song": do not wait for the end-of-speech silence, run it once the words stop changing.
                    instantRunnable?.let { mainHandler.removeCallbacks(it) }
                    val wait = instantPartialMatcher?.invoke(partial)
                    if (wait != null && !turnResultDelivered) {
                        val spoken = partial
                        val r = Runnable {
                            if (!turnResultDelivered && latestPartialText == spoken) {
                                turnResultDelivered = true
                                fastCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                                latestPartialText = ""
                                onPartialSpeech("")
                                runCatching { recognizer.cancel() }
                                onStateChanged(AssistantState.THINKING)
                                onSpeechResult(spoken)
                            }
                        }
                        instantRunnable = r
                        mainHandler.postDelayed(r, wait)
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            // Understand whichever language is spoken (Telugu, Hindi, English, Tamil, Kannada ...) without switching settings first:
            // the chosen language stays primary, the others are accepted too and the recognizer detects / follows a switch mid-sentence.
            val allLangs = ArrayList(
                (listOf(languageTag) + listOf("en-IN", "te-IN", "hi-IN", "ta-IN", "kn-IN", "ml-IN", "mr-IN", "bn-IN", "gu-IN", "ur-IN")).distinct()
            )
            putStringArrayListExtra(RecognizerIntent.EXTRA_ADDITIONAL_LANGUAGES, ArrayList(allLangs.drop(1)))
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, allLangs)
            }
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, allLangs)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            // v15.3: 190 ms cut commands off at the first tiny pause ("call ... Ravi" -> "call").
            val dictating = isContinuousDictationActiveProvider()
            // While typing, allow natural pauses inside a sentence (a pause then ends the sentence).
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (dictating) 900L else 330L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (dictating) 700L else 240L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 400L)
            // Dictation: let the recognizer add its own punctuation (Android 13+) and use the online model when available.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !dictating)
            if (dictating) putExtra("android.speech.extra.ENABLE_FORMATTING", "quality")
        }
        runCatching {
        silenceAllCueStreams()
        // v15.3: no parallel AudioRecord here. Most phones give the mic to only ONE recorder, so a second
        // capture made Google's recognizer hear silence -> "Listening" forever and the command was lost.
        // The owner's voice is verified on the wake word instead (VegaVoiceForegroundService).
        recognizer.startListening(intent)
        }.onFailure { e ->
            hardResetRecognizer()
            onStateChanged(AssistantState.IDLE)
            onSpeechError("Could not start speech listener: ${e.localizedMessage ?: "error"}")
        }
    }

    private var prevNotifVol: Int? = null
    private var prevSystemVol: Int? = null

    private fun silenceAllCueStreams() {
        if (!muteCueStreamsEnabled) return
        runCatching {
            val am = audioManager ?: return
            if (prevNotifVol == null) prevNotifVol = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
            if (prevSystemVol == null) prevSystemVol = am.getStreamVolume(AudioManager.STREAM_SYSTEM)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE
            } else {
                0
            }
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, flags)
            am.setStreamVolume(AudioManager.STREAM_SYSTEM, 0, flags)
        }
    }

    private fun restoreCueStreams() {
        mainHandler.postDelayed({
            runCatching {
                val am = audioManager ?: return@runCatching
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE
                } else {
                    0
                }
                prevNotifVol?.let { am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, it, flags) }
                prevSystemVol?.let { am.setStreamVolume(AudioManager.STREAM_SYSTEM, it, flags) }
                prevNotifVol = null
                prevSystemVol = null
            }
        }, 350L)
    }

    fun hardResetRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
            
        }
    }

    fun getBatterySummary(): String {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        return "Battery is at $pct%${if (charging) " and charging" else ""}."
    }

    /** "close whatsapp": swipe it away if it is on screen, otherwise stop its background processes. */
    suspend fun closeInstalledApp(rawAppName: String): String {
        val matched = resolveInstalledApp(rawAppName.trim()) ?: return "I could not find an app called ${rawAppName.trim()}."
        val (label, pkg) = matched
        if (pkg == context.packageName) return "I won't close myself."
        val a11y = com.vega.assistant.service.VegaAccessibilityService.instance
        val foreground = a11y?.livePackage() ?: com.vega.assistant.service.VegaAccessibilityService.currentForegroundPackage
        if (a11y != null && foreground == pkg) {
            return if (a11y.closeCurrentApp()) "Closed $label." else "Could not close $label."
        }
        val ok = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.killBackgroundProcesses(pkg)
            true
        }.getOrDefault(false)
        return if (ok) "Closed $label." else "Could not close $label."
    }

    fun openAnyInstalledApp(rawAppName: String): AppLaunchOutcome {
        val cleaned = rawAppName
            .replace(Regex("""^(?:the\s+app\s+|app\s+|open\s+)""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isEmpty()) {
            return AppLaunchOutcome(false, null, "Tell me which app you want to open.")
        }

        val queryLower = cleaned.lowercase()
        if (queryLower == "camera") {
            val i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (runCatching { context.startActivity(i); true }.getOrDefault(false)) {
                AppLaunchOutcome(true, "Camera", "Opening Camera.")
            } else {
                AppLaunchOutcome(false, "Camera", "Unable to open Camera.")
            }
        }
        if (queryLower == "settings") {
            val i = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (runCatching { context.startActivity(i); true }.getOrDefault(false)) {
                AppLaunchOutcome(true, "Settings", "Opening Settings.")
            } else {
                AppLaunchOutcome(false, "Settings", "Unable to open Settings.")
            }
        }

        val matched = resolveInstalledApp(cleaned)
        if (matched != null) {
            val (label, pkg) = matched
            val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                return try {
                    context.startActivity(launchIntent)
                    AppLaunchOutcome(true, label, "Opening $label.")
                } catch (e: Exception) {
                    AppLaunchOutcome(false, label, "Could not open $label.")
                }
            }
        }

        return AppLaunchOutcome(false, null, "I couldn't find an installed app named $cleaned.")
    }

    // ---------------- App resolution & search ----------------

    private fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }

    private val knownPackages = mapOf(
        "chrome" to "com.android.chrome",
        "googlechrome" to "com.android.chrome",
        "youtube" to "com.google.android.youtube",
        "spotify" to "com.spotify.music",
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "maps" to "com.google.android.apps.maps",
        "googlemaps" to "com.google.android.apps.maps",
        "playstore" to "com.android.vending",
        "gmail" to "com.google.android.gm",
        "facebook" to "com.facebook.katana",
        "telegram" to "org.telegram.messenger",
        "firefox" to "org.mozilla.firefox",
        "brave" to "com.brave.browser",
        "edge" to "com.microsoft.emmx"
    )

    private val appAliases = mapOf(
        "gpay" to listOf("gpay", "googlepay"),
        "googlepay" to listOf("googlepay", "gpay"),
        "phonepay" to listOf("phonepe"),
        "yt" to listOf("youtube"),
        "youtubemusic" to listOf("youtubemusic", "ytmusic"),
        "ytmusic" to listOf("youtubemusic", "ytmusic"),
        "wa" to listOf("whatsapp"),
        "whatsappbusiness" to listOf("whatsappbusiness", "wabusiness"),
        "insta" to listOf("instagram"),
        "fb" to listOf("facebook"),
        "gmail" to listOf("gmail", "googlemail"),
        "mail" to listOf("gmail", "mail", "email"),
        "browser" to listOf("chrome", "browser", "internet"),
        "playstore" to listOf("playstore", "googleplaystore"),
        "store" to listOf("playstore", "googleplaystore")
    )

    /** Finds an installed launcher app by spoken name: (label, package) or null. */
    fun resolveInstalledApp(rawName: String): Pair<String, String>? {
        val q = norm(rawName.replace(Regex("""\s+app$""", RegexOption.IGNORE_CASE), ""))
        if (q.isEmpty()) return null

        knownPackages[q]?.let { pkg ->
            val i = context.packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) {
                val label = runCatching {
                    context.packageManager.getApplicationLabel(
                        context.packageManager.getApplicationInfo(pkg, 0)
                    ).toString()
                }.getOrDefault(rawName)
                return label to pkg
            }
        }

        val targets = (appAliases[q] ?: listOf(q)).map { norm(it) }
        val mainIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PackageManager.MATCH_ALL else 0
        val installed = context.packageManager.queryIntentActivities(mainIntent, flags)
            .mapNotNull { info ->
                val label = info.loadLabel(context.packageManager)?.toString()?.trim().orEmpty()
                val pkg = info.activityInfo?.packageName?.trim().orEmpty()
                if (label.isNotBlank() && pkg.isNotBlank()) label to pkg else null
            }
            .distinctBy { it.second }

        return installed.firstOrNull { (l, _) -> norm(l) in targets }
            ?: installed.firstOrNull { (l, _) -> targets.any { t -> norm(l).startsWith(t) } }
            ?: installed.firstOrNull { (l, _) -> targets.any { t -> t.length >= 3 && norm(l).contains(t) } }
            ?: installed.firstOrNull { (l, _) -> targets.any { t -> norm(l).length >= 4 && t.contains(norm(l)) } }
            ?: installed.minByOrNull { (l, _) -> editDistance(q, norm(l)) }
                ?.takeIf { (l, _) -> editDistance(q, norm(l)) <= maxOf(2, q.length / 3) }
    }

    data class SearchOutcome(val ok: Boolean, val message: String)

    private val browserPackages = setOf(
        "com.android.chrome", "org.mozilla.firefox", "com.brave.browser", "com.microsoft.emmx",
        "com.opera.browser", "com.sec.android.app.sbrowser", "com.duckduckgo.mobile.android"
    )

    private val webWords = setOf("google", "web", "theweb", "internet", "online", "googlesearch")

    /** Native search deep-links for popular apps; null means "use the generic UI approach". */
    private fun nativeSearchIntent(pkg: String, query: String): Intent? {
        val enc = Uri.encode(query)
        val uri = when {
            pkg in browserPackages -> "https://www.google.com/search?q=$enc"
            pkg == "com.google.android.youtube" -> "https://www.youtube.com/results?search_query=$enc"
            pkg == "com.google.android.apps.youtube.music" -> "https://music.youtube.com/search?q=$enc"
            pkg == "com.spotify.music" -> "spotify:search:$enc"
            pkg == "com.google.android.apps.maps" -> "geo:0,0?q=$enc"
            pkg == "com.android.vending" -> "market://search?q=$enc"
            else -> return null
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun launcherPackage(): String? {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }

    private fun webSearch(query: String): SearchOutcome {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val online = cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        if (!online) return SearchOutcome(false, "You're offline, so I can't search the web. Device commands still work.")
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, query)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { context.startActivity(i); true }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
        }
        return if (ok) SearchOutcome(true, "Searching for $query.") else SearchOutcome(false, "Couldn't open a browser to search.")
    }

    /**
     * Search [query] in [appName]. With no app: search inside the app that's currently open,
     * otherwise fall back to a web search.
     */
    suspend fun searchInApp(appName: String?, query: String): SearchOutcome {
        val a11y = com.vega.assistant.service.VegaAccessibilityService.instance

        if (appName != null && norm(appName) !in webWords) {
            val app = resolveInstalledApp(appName)
                ?: return SearchOutcome(false, "I couldn't find an installed app named $appName.")
            val (label, pkg) = app

            nativeSearchIntent(pkg, query)?.let { i ->
                if (runCatching { context.startActivity(i); true }.getOrDefault(false)) {
                    return SearchOutcome(true, "Searching $label for $query.")
                }
            }

            // Generic path: open the app, then type into its search box.
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?: return SearchOutcome(false, "Could not open $label.")
            if (!runCatching { context.startActivity(launch); true }.getOrDefault(false)) {
                return SearchOutcome(false, "Could not open $label.")
            }
            if (a11y == null) {
                return SearchOutcome(false, "Opened $label. Enable ${AppName.current} Accessibility so I can type the search for you.")
            }
            kotlinx.coroutines.delay(1200)
            val done = a11y.searchInCurrentApp(query)
            return if (done) SearchOutcome(true, "Searching $label for $query.")
            else SearchOutcome(false, "Opened $label but couldn't find its search box.")
        }

        // No app named: use the app that's open right now (except Vega and the home screen).
        if (appName == null && a11y != null) {
            val pkg = a11y.rootInActiveWindow?.packageName?.toString()
            if (pkg != null && pkg != context.packageName && pkg != launcherPackage()) {
                nativeSearchIntent(pkg, query)?.let { i ->
                    if (runCatching { context.startActivity(i); true }.getOrDefault(false)) {
                        return SearchOutcome(true, "Searching for $query.")
                    }
                }
                if (a11y.searchInCurrentApp(query)) return SearchOutcome(true, "Searching for $query.")
            }
        }
        return webSearch(query)
    }


    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Opens this app's page in Android Settings so the person can switch Contacts on. */
    fun openAppPermissionSettings() {
        runCatching {
            context.startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** A spelling-proof key: "Dwarka", "Dwaraka" and "Dvaraka" all become "dvrk". */
    private fun contactKey(text: String): String {
        var t = text.lowercase().filter { it.isLetterOrDigit() }
        t = t.replace("w", "v").replace("ph", "f").replace("th", "t").replace("dh", "d")
            .replace("kh", "k").replace("gh", "g").replace("bh", "b").replace("ck", "k")
            .replace("q", "k").replace("z", "j")
        val sb = StringBuilder()
        for ((i, c) in t.withIndex()) {
            if (i > 0 && c in "aeiouy") continue
            if (sb.isNotEmpty() && sb.last() == c) continue
            sb.append(c)
        }
        return sb.toString()
    }

    private fun editDistanceAtMostOne(a: String, b: String): Boolean {
        if (a == b) return true
        if (Math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return when {
            a.length == b.length -> a.substring(i + 1) == b.substring(i + 1)
            a.length > b.length -> a.substring(i + 1) == b.substring(i)
            else -> a.substring(i) == b.substring(i + 1)
        }
    }

    fun searchDeviceContacts(query: String): List<ContactCandidate> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        if (!hasContactsPermission()) return emptyList()

        // Read every phone contact once, then match in code so spelling differences from speech do not hide a contact.
        val all = ArrayList<ContactCandidate>()
        val seen = HashSet<String>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.LABEL
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx)?.filter { it.isDigit() || it == '+' }.orEmpty() else ""
                    if (name.isNotBlank() && num.isNotBlank() && seen.add("${name.lowercase()}|$num")) {
                        val kind = runCatching {
                            ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                                context.resources,
                                if (typeIdx >= 0) cursor.getInt(typeIdx) else 0,
                                if (labelIdx >= 0) cursor.getString(labelIdx) else null
                            ).toString().lowercase()
                        }.getOrDefault("")
                        all.add(ContactCandidate(name, num, kind))
                    }
                }
            }
        }
        if (all.isEmpty()) return emptyList()

        val filler = setOf("call", "to", "please", "ki", "ni", "ko", "garu", "the", "a", "my", "phone", "dial", "mobile", "number")
        val words = q.split(Regex("\\s+")).filter { it.isNotBlank() && it !in filler }
        val queries = (listOf(q) + words).distinct()

        for (candidate in queries) {
            val qKey = contactKey(candidate)
            // 1) the written name contains what was said
            val exact = all.filter { it.displayName.lowercase().contains(candidate) }
            if (exact.isNotEmpty()) return exact.take(6)
            if (qKey.length < 2) continue
            // 2) same sound: spelling differences like Dwarka / Dwaraka
            val similar = all.filter { c ->
                val nameKey = contactKey(c.displayName)
                val tokenKeys = c.displayName.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.map { contactKey(it) }
                tokenKeys.any { it == qKey } || (qKey.length >= 3 && nameKey.contains(qKey))
            }
            if (similar.isNotEmpty()) return similar.take(6)
            // 3) one letter different
            if (qKey.length >= 4) {
                val near = all.filter { c ->
                    c.displayName.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
                        .any { editDistanceAtMostOne(contactKey(it), qKey) }
                }
                if (near.isNotEmpty()) return near.take(6)
            }
        }
        return emptyList()
    }

    fun resolveCallerDisplayOrDigits(incomingNumber: String?): Pair<String, String> {
        val cleanNumber = incomingNumber?.filter { it.isDigit() || it == '+' }.orEmpty()
        if (cleanNumber.isBlank()) {
            return "Unknown Caller" to "Incoming call from an unknown number."
        }

        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(cleanNumber))
            val name = context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.trim() else null
            }
            if (!name.isNullOrBlank()) {
                return name to "Incoming call from $name."
            }
        }

        val spokenDigits = cleanNumber.toCharArray().joinToString(" ")
        return cleanNumber to "Incoming call from $spokenDigits."
    }

    fun placeDirectOrDialCall(phoneNumber: String, displayName: String = ""): CallLaunchResult {
        val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleaned.isEmpty()) return CallLaunchResult.FAILED

        val telUri = Uri.parse("tel:$cleaned")
        val hasCallPerm = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

        if (hasCallPerm) {
            val directIntent = Intent(Intent.ACTION_CALL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(directIntent); true }.getOrDefault(false)) {
                com.vega.assistant.service.CallHub.beginOutgoing(context, displayName, cleaned)   // premium outgoing call screen
                return CallLaunchResult.DIRECT_CALL_STARTED
            }
        }

        val dialIntent = Intent(Intent.ACTION_DIAL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { context.startActivity(dialIntent); true }.getOrDefault(false)) {
            CallLaunchResult.OPENED_DIALER_FALLBACK
        } else {
            CallLaunchResult.FAILED
        }
    }

    fun openWhatsAppChatForNumber(rawPhone: String, message: String? = null): Boolean {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.isEmpty()) return false

        val normalizedPhone = if (digits.length == 10) "91$digits" else digits
        val queryText = message?.takeIf { it.isNotBlank() }?.let { "?text=${Uri.encode(it)}" }.orEmpty()
        val uri = Uri.parse("https://wa.me/$normalizedPhone$queryText")

        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            val fallback = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback); true }.getOrDefault(false)
        }
    }

    fun launchWhatsAppMessageOrChat(phoneOrText: String, message: String?): Boolean {
        val digits = phoneOrText.filter { it.isDigit() }
        val uri = if (digits.length >= 7) {
            Uri.parse("https://wa.me/$digits?text=${Uri.encode(message.orEmpty())}")
        } else {
            Uri.parse("https://api.whatsapp.com/send?text=${Uri.encode(message ?: phoneOrText)}")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun launchUpiChooser(recipient: String, amount: String, preferredApp: String): Boolean {
        val uri = Uri.parse(
            "upi://pay?pa=${Uri.encode(recipient)}&pn=${Uri.encode(recipient)}&am=${Uri.encode(amount)}&cu=INR"
        )
        val baseIntent = Intent(Intent.ACTION_VIEW, uri)
        val targetPkg = when (preferredApp.lowercase()) {
            "phonepe" -> "com.phonepe.app"
            "google pay", "gpay" -> "com.google.android.apps.nbu.paisa.user"
            "paytm" -> "net.one97.paytm"
            "bhim" -> "in.org.npci.upiapp"
            else -> null
        }
        // A spoken name ("Vinod") is not a UPI ID. Putting it in the pay link made the payment app show an error, so with a
        // name only the app itself is opened and you pick the contact there. A real UPI ID (name@bank) fills the link.
        if (!recipient.contains("@")) {
            val candidates = listOfNotNull(targetPkg) + listOf("net.one97.paytm", "com.phonepe.app", "com.google.android.apps.nbu.paisa.user", "in.org.npci.upiapp")
            for (pkg in candidates) {
                val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: continue
                if (runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
            }
            return false
        }
        val intentToStart = if (targetPkg != null && context.packageManager.getLaunchIntentForPackage(targetPkg) != null) {
            baseIntent.setPackage(targetPkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent.createChooser(baseIntent, "Authorize UPI Payment").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intentToStart)
            true
        }.getOrElse {
            mainHandler.post {
                runCatching {
                    Toast.makeText(context, "No UPI app available to handle payment intent.", Toast.LENGTH_SHORT).show()
                }
            }
            false
        }
    }

    @Suppress("DEPRECATION")
    fun wakeAndRequestUnlock(activity: Activity?): ScreenUnlockResult {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "vega:wake_screen"
        )
        runCatching { wakeLock.acquire(3_000L) }

        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isKeyguardLocked) {
            return ScreenUnlockResult.UNLOCKED_OR_DISMISSED
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
            km.requestDismissKeyguard(activity, null)
            return if (!km.isDeviceLocked) {
                ScreenUnlockResult.UNLOCKED_OR_DISMISSED
            } else {
                ScreenUnlockResult.PROMPTED_SYSTEM_KEYGUARD
            }
        }
        return ScreenUnlockResult.PROMPTED_SYSTEM_KEYGUARD
    }

    private fun editDistance(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[a.length][b.length]
    }

    fun destroy() {
        hardResetRecognizer()
        releaseSpeechAudioFocus()
        tts?.stop()
        tts?.shutdown()
    }
}

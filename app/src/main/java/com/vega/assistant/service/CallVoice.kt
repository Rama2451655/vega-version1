package com.vega.assistant.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** One text-to-speech engine kept ready, so caller names are spoken without a cold start. */
object CallVoice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    /** The voice picked in the app's voice settings; the call announcements use the same one. */
    @Volatile
    var preferredVoiceName: String = ""
    private var pickedFor: String? = null
    private var appCtx: Context? = null
    private var focus: android.media.AudioFocusRequest? = null
    private var repeatLines: List<String> = emptyList()
    private var repeatCount = 0

    private val speechAttrs = android.media.AudioAttributes.Builder()
        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** The microphone waits until this time, so it does not cut off the announcement. */
    @Volatile
    var busyUntil = 0L
        private set

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var repeatText: String? = null
    private var repeatUntil = 0L
    private val repeat = Runnable {
        val first = repeatText ?: return@Runnable
        if (System.currentTimeMillis() < repeatUntil) {
            busyUntil = System.currentTimeMillis() + 5_000L
            val line = if (repeatLines.isEmpty()) first else repeatLines[repeatCount++ % repeatLines.size]
            speakNow(line)
        } else stop()   // safety limit, in case the end of the call is never reported
    }

    private var sensors: SensorManager? = null
    private var liftListener: SensorEventListener? = null

    /** Stops speaking when the phone is picked up (tilted away from how it was lying). It keeps ringing. */
    private fun watchForLift(context: Context) {
        stopWatching()
        val manager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val listener = object : SensorEventListener {
            private var smooth: FloatArray? = null
            private var start: FloatArray? = null
            private var samples = 0
            override fun onSensorChanged(event: SensorEvent) {
                // Smoothing removes the ringing vibration, leaving only real movement.
                val now = smooth ?: event.values.copyOf().also { smooth = it }
                for (i in 0..2) now[i] += 0.15f * (event.values[i] - now[i])
                if (++samples < 20) return
                val first = start ?: now.copyOf().also { start = it }
                var moved = 0f
                for (i in 0..2) moved += (now[i] - first[i]) * (now[i] - first[i])
                if (moved > 12f) stop()
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensors = manager
        liftListener = listener
        manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopWatching() {
        liftListener?.let { sensors?.unregisterListener(it) }
        liftListener = null
    }

    private fun finished() {
        busyUntil = 0L
        stopWatching()
        dropFocus()
    }

    private fun takeFocus() {
        val c = appCtx ?: return
        runCatching {
            if (focus != null) return
            val request = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(speechAttrs).build()
            focus = request
            audio(c).requestAudioFocus(request)
        }
    }

    private fun dropFocus() {
        val c = appCtx ?: return
        runCatching { focus?.let { audio(c).abandonAudioFocusRequest(it) } }
        focus = null
    }

    /** The best installed voice: the one chosen in the app, otherwise the highest quality voice for the phone's language. */
    private fun pickVoice() {
        val engine = tts ?: return
        pickedFor = preferredVoiceName
        runCatching {
            val locale = Locale.getDefault()
            val all = engine.voices.orEmpty().filter { !it.features.contains("notInstalled") }
            val chosen = all.firstOrNull { preferredVoiceName.isNotBlank() && it.name == preferredVoiceName }
                ?: all.filter { !it.isNetworkConnectionRequired && (it.locale.language == locale.language || it.locale.language == "en") }
                    .maxByOrNull { v ->
                        v.quality + v.locale.let { l -> (if (l.language == locale.language) 200 else 0) + (if (l.country == locale.country) 60 else 0) } -
                            v.latency / 10 + (if (v.name.contains("female", true)) 20 else 0)
                    }
            if (chosen != null) engine.voice = chosen else engine.language = locale
        }
        engine.setSpeechRate(1.0f)    // an even, unhurried pace
        engine.setPitch(1.0f)
        runCatching { engine.setAudioAttributes(speechAttrs) }
    }

    private const val PREFS = "call_voice"
    private const val SAVED_RING = "saved_ring"

    private fun audio(c: Context) = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager

    /** Turns the ringtone down to about 20% while ringing, so "answer" or "reject" can be heard. */
    private fun lowerRinger(context: Context) {
        runCatching {
            val am = audio(context)
            val ring = android.media.AudioManager.STREAM_RING
            val current = am.getStreamVolume(ring)
            val low = maxOf(1, am.getStreamMaxVolume(ring) / 5)
            val prefs = context.getSharedPreferences(PREFS, 0)
            if (current > low && !prefs.contains(SAVED_RING)) {
                prefs.edit().putInt(SAVED_RING, current).commit()   // saved first, in case the app is closed
                am.setStreamVolume(ring, low, 0)
            }
        }
    }

    fun restoreRinger(context: Context) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, 0)
            if (prefs.contains(SAVED_RING)) {
                audio(context).setStreamVolume(android.media.AudioManager.STREAM_RING, prefs.getInt(SAVED_RING, 0), 0)
                prefs.edit().remove(SAVED_RING).apply()
            }
        }
    }

    fun warmUp(context: Context) {
        appCtx = context.applicationContext
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                pickVoice()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        // Say it again after a short gap, which also lets "answer" or "reject" be heard.
                        busyUntil = 0L
                        dropFocus()
                        main.removeCallbacks(repeat)
                        if (repeatText != null) main.postDelayed(repeat, 7_000L)   // a calm pause, not a loop
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finished() }
                })
                pending?.let { speakNow(it) }
                pending = null
            } else {
                tts?.shutdown()
                tts = null   // try again on the next call
                finished()
            }
        }
    }

    fun announce(context: Context, text: String, repeats: List<String> = emptyList()) {
        appCtx = context.applicationContext
        busyUntil = System.currentTimeMillis() + 5_000L
        main.removeCallbacks(repeat)
        repeatLines = repeats
        repeatCount = 0
        repeatText = text
        repeatUntil = System.currentTimeMillis() + 90_000L
        watchForLift(context)
        lowerRinger(context)
        val app = context.applicationContext
        main.postDelayed({ restoreRinger(app) }, 90_000L)
        if (ready) {
            if (pickedFor != preferredVoiceName) pickVoice()
            speakNow(text)
        } else { pending = text; warmUp(context) }
    }

    fun stop() {
        pending = null
        repeatText = null
        main.removeCallbacks(repeat)
        finished()
        tts?.stop()
    }

    private fun speakNow(text: String) {
        takeFocus()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, (appCtx?.let { com.vega.assistant.voice.VoiceBoost.prepare(it) } ?: android.os.Bundle()), "caller_announce")
    }
}

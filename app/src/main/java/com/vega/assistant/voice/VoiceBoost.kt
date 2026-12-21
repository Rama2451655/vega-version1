package com.vega.assistant.voice

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Log

/**
 * Louder, fuller, clearer SPOKEN voice (assistant replies, companion voice chat, reminders, caller names).
 *
 * Phones ignore effects applied to "the whole output", so each spoken sentence is played on its own audio session
 * ([prepare] returns the parameters to pass to TextToSpeech.speak) and loudness, bass and an equaliser curve are
 * attached to that session. The curve depends on where the sound is going, found automatically:
 *  - BLUETOOTH (earbuds, headphones, car, Bluetooth speaker): deep bass, clear voice, a good loudness lift.
 *  - WIRED (headphones / earphones / USB): the same bass-rich curve, a little gentler on the ears.
 *  - SPEAKER (phone speaker): a bigger loudness lift, warmth at 120 to 300 Hz and clear 2 to 5 kHz. Very low bass is NOT
 *    boosted there, because a tiny speaker cannot play it and it would only crackle and make the voice quieter.
 *
 * Levels: NORMAL (effects off, full TTS volume), LOUD (default), MAX (strongest; also lifts the phone speaker's volume to a
 * comfortable minimum). For hearing safety the earbud and headphone boost is always smaller than the speaker boost.
 */
object VoiceBoost {
    private const val TAG = "VegaVoiceBoost"
    private const val PREFS = "vega_voice_boost_v1"

    enum class Level { NORMAL, LOUD, MAX }
    enum class Route { SPEAKER, BLUETOOTH, WIRED }

    private var session = 0
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var loud: LoudnessEnhancer? = null
    private var appliedKey = ""

    fun level(c: Context): Level = runCatching {
        Level.valueOf(c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("level", Level.LOUD.name)!!)
    }.getOrDefault(Level.LOUD)

    fun setLevel(c: Context, l: Level) {
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("level", l.name).apply()
        if (l == Level.NORMAL) releaseEffects()
    }

    /** Where the sound is going right now. Bluetooth beats wired, wired beats the phone speaker. */
    fun route(c: Context): Route {
        val am = c.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return Route.SPEAKER
        var bt = false
        var wired = false
        for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            when (d.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 23 /* hearing aid */,
                26 /* BLE headset */, 27 /* BLE speaker */, 30 /* BLE broadcast */ -> bt = true
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> wired = true
            }
        }
        return if (bt) Route.BLUETOOTH else if (wired) Route.WIRED else Route.SPEAKER
    }

    // SOFT voice: a small loudness lift and a light, warm low end. (Was +9 to +11 dB bass and bass strength up to 1000,
    // which made the voice thumpy and hard.)
    private fun gainMb(r: Route, l: Level) = when (r) {
        Route.SPEAKER -> if (l == Level.MAX) 900 else 500
        Route.BLUETOOTH -> if (l == Level.MAX) 700 else 300
        Route.WIRED -> if (l == Level.MAX) 600 else 250
    }

    private fun bassStrength(r: Route, l: Level) = when (r) {
        Route.SPEAKER -> if (l == Level.MAX) 300 else 150
        Route.BLUETOOTH -> if (l == Level.MAX) 350 else 200
        Route.WIRED -> if (l == Level.MAX) 350 else 200
    }

    /** Equaliser gain in dB for a band centred on [hz]. */
    internal fun eqDb(r: Route, l: Level, hz: Int): Int {
        val max = l == Level.MAX
        return when (r) {
            Route.SPEAKER -> when {
                hz < 90 -> 0
                hz < 300 -> if (max) 3 else 2
                hz < 1000 -> 1
                hz < 2500 -> 2
                hz < 6000 -> if (max) 3 else 2
                else -> 1
            }
            else -> when {
                hz < 120 -> if (max) 3 else 2
                hz < 300 -> if (max) 3 else 2
                hz < 1000 -> 1
                hz < 2500 -> 1
                hz < 6000 -> 2
                else -> 1
            }
        }
    }

    /**
     * Call right before every TextToSpeech.speak and pass the result as its `params`:
     * `tts.speak(text, mode, VoiceBoost.prepare(context), id)`. Never throws; if the phone refuses the effects the
     * voice is still played at full TTS volume.
     */
    @Synchronized
    fun prepare(c: Context): Bundle {
        val ctx = c.applicationContext
        val b = Bundle()
        b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        val l = level(ctx)
        if (l == Level.NORMAL) return b
        try {
            val r = route(ctx)
            ensureSession(ctx)
            configure(r, l)
            if (r == Route.SPEAKER && l == Level.MAX) liftSpeakerVolume(ctx)
            if (session > 0 && (eq != null || bass != null || loud != null)) {
                b.putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, session)
            }
        } catch (e: Exception) {
            Log.w(TAG, "voice boost unavailable: ${e.message}")
        }
        return b
    }

    private fun ensureSession(ctx: Context) {
        if (session > 0) return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        session = am.generateAudioSessionId()
    }

    private fun configure(r: Route, l: Level) {
        val key = "${r.name}/${l.name}/$session"
        if (key == appliedKey && (eq != null || bass != null || loud != null)) return
        runCatching {
            if (eq == null) eq = Equalizer(0, session)
            eq?.let { e ->
                val range = e.bandLevelRange
                for (band in 0 until e.numberOfBands.toInt()) {
                    val hz = e.getCenterFreq(band.toShort()) / 1000
                    val mb = (eqDb(r, l, hz) * 100).coerceIn(range[0].toInt(), range[1].toInt())
                    e.setBandLevel(band.toShort(), mb.toShort())
                }
                e.enabled = true
            }
        }.onFailure { Log.w(TAG, "equalizer unavailable") }
        runCatching {
            if (bass == null) bass = BassBoost(0, session)
            bass?.let { if (it.strengthSupported) it.setStrength(bassStrength(r, l).toShort()); it.enabled = true }
        }.onFailure { Log.w(TAG, "bass boost unavailable") }
        runCatching {
            if (loud == null) loud = LoudnessEnhancer(session)
            loud?.let { it.setTargetGain(gainMb(r, l)); it.enabled = true }
        }.onFailure { Log.w(TAG, "loudness unavailable") }
        appliedKey = key
    }

    /** MAX on the phone speaker: make sure the media volume is at least about 80% so the voice is really heard. */
    private fun liftSpeakerVolume(ctx: Context) {
        runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val want = (max * 0.8f).toInt()
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) < want) am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0)
        }
    }

    @Synchronized
    private fun releaseEffects() {
        runCatching { eq?.release() }; runCatching { bass?.release() }; runCatching { loud?.release() }
        eq = null; bass = null; loud = null; appliedKey = ""
    }

    /**
     * Voice control. "voice boost max / maximum", "voice boost loud / on", "voice boost normal / off", "louder voice", "bass voice".
     * Returns the spoken reply, or null if the sentence is not about this.
     */
    /** The level a sentence asks for, or null when it is not a voice-boost command. Pure text, so it is unit tested. */
    internal fun parseLevel(raw: String): Level? {
        val t = raw.lowercase().replace(Regex("[.,!?]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.split(" ").size > 9) return null
        if (!Regex("\\b(voice (boost|loudness|volume|bass)|louder voice|bass voice|speech boost|boost (my |the )?voice)\\b").containsMatchIn(t)) return null
        return when {
            Regex("\\b(off|normal|disable|stop|default|reset)\\b").containsMatchIn(t) -> Level.NORMAL
            Regex("\\b(max|maximum|full|highest)\\b").containsMatchIn(t) -> Level.MAX
            else -> Level.LOUD
        }
    }

    internal fun handleCommandText(raw: String): Level? = parseLevel(raw)

    fun handleCommand(c: Context, raw: String): String? {
        val l = parseLevel(raw) ?: return null
        setLevel(c, l)
        val where = when (route(c)) {
            Route.BLUETOOTH -> "for your Bluetooth audio"
            Route.WIRED -> "for your headphones"
            Route.SPEAKER -> "for the phone speaker"
        }
        return when (l) {
            Level.NORMAL -> "Voice boost is off."
            Level.LOUD -> "Voice boost is on, louder with extra bass $where."
            Level.MAX -> "Maximum voice boost is on $where."
        }
    }
}

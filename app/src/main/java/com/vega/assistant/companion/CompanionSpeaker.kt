package com.vega.assistant.companion

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.vega.assistant.voice.VoiceBoost
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Lets the character SAY its first message out loud (not only show a notification).
 * Uses the phone's own voice so it also works in the background and without internet.
 * It stays quiet when the phone is on silent or vibrate, in Do Not Disturb, in a call, or while music is playing.
 */
object CompanionSpeaker {
    private const val MAX_CHARS = 150

    /** One or two short sentences (at most [max] characters), without emojis, so the line is quick to say and kind to a short background window. */
    fun shortLine(text: String, max: Int = MAX_CHARS): String {
        val plain = CompanionLang.forSpeech(CompanionLang.speakable(text))
        if (plain.length <= max) return plain
        val parts = plain.split(Regex("(?<=[.!?\\u2026\\u0964])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        val sb = StringBuilder()
        for (s in parts) {
            if (sb.isNotEmpty() && sb.length + 1 + s.length > max) break
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
            if (sb.length >= max) break
        }
        return sb.toString().take(max).trim()
    }

    /** Pitch and speed that suit who the character is (same idea as the call screen). */
    private fun colour(type: CompanionType): Pair<Float, Float> = when (type) {
        CompanionType.AMMA -> 1.08f to 0.92f
        CompanionType.NANNA -> 0.82f to 0.90f
        CompanionType.SISTER -> 1.16f to 1.03f
        CompanionType.BROTHER -> 0.9f to 1.0f
        CompanionType.BEST_FRIEND -> 1.0f to 1.04f
        CompanionType.GIRLFRIEND -> 1.12f to 0.96f
        CompanionType.BOYFRIEND -> 0.88f to 0.95f
    }

    /** True only when speaking out loud will not disturb: normal ring mode, no Do Not Disturb, no call, no music. */
    fun canSpeakNow(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val am = app.getSystemService(AudioManager::class.java) ?: return false
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return false
        if (am.mode != AudioManager.MODE_NORMAL) return false
        if (am.isMusicActive) return false
        val nm = app.getSystemService(NotificationManager::class.java)
        if (nm != null && nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return false
        return true
    }

    /** Says [text] in the character's voice and waits until it is finished (or a safe time limit passes). Never throws. */
    fun speak(ctx: Context, profile: CompanionProfile, text: String) {
        val app = ctx.applicationContext
        val line = shortLine(text)
        if (line.isBlank()) return
        val ready = CountDownLatch(1)
        var ok = false
        var tts: TextToSpeech? = null
        try {
            tts = TextToSpeech(app) { status -> ok = status == TextToSpeech.SUCCESS; ready.countDown() }
            if (!ready.await(4, TimeUnit.SECONDS) || !ok) return
            val engine = tts ?: return
            val tag = CompanionLang.detectTag(line, profile.languages)
            val loc = Locale.forLanguageTag(tag)
            var res = engine.setLanguage(loc)
            if (res < 0) res = engine.setLanguage(Locale(loc.language))
            if (res < 0) return   // that language's voice is not installed: the notification already carries the message
            val gender = CompanionPolicy.characterGenderOf(profile)
            var voiceFound = false
            runCatching {
                val all = engine.voices.orEmpty().filter {
                    it.locale.language == loc.language && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                }
                val pool = all.filter { it.locale.country == loc.country }.ifEmpty { all }.sortedBy { it.name }
                val saved = CompanionStore.voiceChoice(app, profile.type.name + "_" + loc.language)
                val chosen = pool.firstOrNull { it.name == saved }
                    ?: CompanionVoices.pick(pool.map { it.name to it.quality }, profile.type, gender)?.let { n -> pool.first { it.name == n } }
                if (chosen != null) { engine.voice = chosen; voiceFound = true }
            }
            val (pitch0, rate) = colour(profile.type)
            val shift = if (voiceFound || gender == null) 0f else if (gender == CompanionGender.FEMALE) 0.10f else -0.12f
            engine.setPitch((pitch0 + shift).coerceIn(0.6f, 1.5f))
            engine.setSpeechRate(rate)
            val done = CountDownLatch(1)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { done.countDown() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { done.countDown() }
            })
            val params = VoiceBoost.prepare(app).also { it.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC) }
            if (engine.speak(line, TextToSpeech.QUEUE_FLUSH, params, "companion_reach") != TextToSpeech.SUCCESS) return
            done.await(14, TimeUnit.SECONDS)
        } catch (_: Throwable) {
        } finally {
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
        }
    }
}

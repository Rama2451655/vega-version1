package com.vega.assistant.companion

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/**
 * A much more natural, expressive voice than the phone's built-in text to speech: Gemini's speech models, with a different
 * voice for each character. It needs internet and the same Gemini key; when it fails (offline, quota, a changed model name)
 * the screen falls back to the phone's own voice, so a call never goes silent.
 */
object CompanionCloudVoice {
    /** Tried in order: the first one that answers is used. If Google renames the model, only this list needs updating. */
    private val MODELS = listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-flash-tts")

    class Clip(val pcm: ByteArray, val rate: Int)

    /** A different prebuilt voice for each character (female: warm, youthful, gentle...; male: deep, upbeat, smooth...). */
    fun voiceFor(type: CompanionType, gender: CompanionGender?): String {
        val female = (gender ?: CompanionPolicy.characterGenderOf(
            CompanionProfile("", "", type, 25, emptyList(), "", false)
        ) ?: CompanionGender.FEMALE) == CompanionGender.FEMALE
        return when (type) {
            CompanionType.AMMA -> "Sulafat"
            CompanionType.NANNA -> "Charon"
            CompanionType.SISTER -> "Leda"
            CompanionType.BROTHER -> "Fenrir"
            CompanionType.GIRLFRIEND -> "Achernar"
            CompanionType.BOYFRIEND -> "Algieba"
            CompanionType.BEST_FRIEND -> if (female) "Callirhoe" else "Achird"
        }
    }

    /** The acting note put in front of the text (spoken style only, never read out). */
    fun styled(type: CompanionType, text: String): String {
        val who = when (type) {
            CompanionType.AMMA -> "a loving mother"
            CompanionType.NANNA -> "a calm, caring father"
            CompanionType.SISTER -> "a playful elder sister"
            CompanionType.BROTHER -> "a easy-going brother"
            CompanionType.BEST_FRIEND -> "a close best friend"
            CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> "a loving, gentle partner"
        }
        return "Say this naturally and warmly, like $who talking on a phone call, relaxed, with small natural pauses: ${text.take(520)}"
    }

    /** Blocking: call from a background thread. Returns null on any failure. */
    fun synthesize(text: String, voice: String, apiKey: String): Clip? {
        for (model in MODELS) {
            var c: HttpURLConnection? = null
            try {
                c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                c.setRequestProperty("x-goog-api-key", apiKey)
                c.connectTimeout = 6_000
                c.readTimeout = 25_000
                c.doOutput = true
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))))
                    .put(
                        "generationConfig", JSONObject()
                            .put("responseModalities", JSONArray().put("AUDIO"))
                            .put(
                                "speechConfig", JSONObject().put(
                                    "voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))
                                )
                            )
                    )
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                if (code == 404) continue            // this model name is not available: try the next one
                if (code !in 200..299) return null
                val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val part = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                val inline = part.getJSONObject("inlineData")
                val pcm = Base64.decode(inline.getString("data"), Base64.DEFAULT)
                val rate = Regex("rate=(\\d+)").find(inline.optString("mimeType"))?.groupValues?.get(1)?.toIntOrNull() ?: 24_000
                return if (pcm.size < 2_000) null else Clip(pcm, rate)
            } catch (_: Throwable) {
                return null
            } finally {
                runCatching { c?.disconnect() }
            }
        }
        return null
    }

    /** Plays one clip at a time; [stop] cuts it at once (the user interrupts). [onDone] runs only when it finished by itself. */
    class Player(private val ctx: android.content.Context? = null) {
        /** true = loudspeaker, false = earpiece (ignored when a headset or Bluetooth is connected). */
        @Volatile var speaker: Boolean = true
        private val gen = AtomicInteger()
        @Volatile private var track: AudioTrack? = null

        fun play(clip: Clip, onDone: () -> Unit) {
            val mine = gen.incrementAndGet()
            Thread {
                var tr: AudioTrack? = null
                try {
                    tr = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(clip.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                        )
                        .setBufferSizeInBytes(clip.pcm.size)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()
                    track = tr
                    runCatching {
                        val am = ctx?.getSystemService(android.media.AudioManager::class.java)
                        val outs = am?.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
                        val external = outs.any {
                            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                                it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                        if (!external) {
                            val want = if (speaker) android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                            outs.firstOrNull { it.type == want }?.let { tr.setPreferredDevice(it) }
                        }
                    }
                    tr.write(clip.pcm, 0, clip.pcm.size)
                    if (gen.get() != mine) return@Thread
                    tr.play()
                    val frames = clip.pcm.size / 2
                    val deadline = System.currentTimeMillis() + frames * 1000L / clip.rate + 3_000L
                    while (gen.get() == mine && tr.playbackHeadPosition < frames && System.currentTimeMillis() < deadline) Thread.sleep(40)
                } catch (_: Throwable) {
                } finally {
                    runCatching { tr?.stop() }
                    runCatching { tr?.release() }
                    if (track === tr) track = null
                    if (gen.get() == mine) { gen.incrementAndGet(); onDone() }
                }
            }.start()
        }

        fun stop() {
            gen.incrementAndGet()
            runCatching { track?.pause(); track?.flush() }
        }
    }
}

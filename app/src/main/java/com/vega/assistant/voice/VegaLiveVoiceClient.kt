package com.vega.assistant.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import com.vega.assistant.core.AssistantState
import com.vega.assistant.core.VegaSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class VegaLiveVoiceClient(
    private val onStateChanged: (AssistantState) -> Unit,
    private val onUserTranscript: (String) -> Unit,
    private val onAssistantTranscript: (String) -> Unit,
    private val onSessionClosed: () -> Unit,
    private val onError: (String) -> Unit
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
            if (t !is CancellationException) {
                stopLiveConversation()
                onError("Live voice error: ${t.localizedMessage ?: "unexpected error"}")
            }
        }
    )
    private val okHttp = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordJob: Job? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile
    var isSessionActive: Boolean = false
        private set

    fun startLiveConversation(apiKey: String, settings: VegaSettings) {
        if (isSessionActive) return
        if (apiKey.isBlank()) {
            onError("Add your Gemini API key in Settings to start real-time Gemini Live voice chat.")
            return
        }

        isSessionActive = true
        onStateChanged(AssistantState.THINKING)
        initAudioOutput24k()

        val wsUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder().url(wsUrl).build()

        webSocket = okHttp.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (!isSessionActive) {
                    runCatching { ws.close(1000, "Inactive") }
                    return
                }
                val setupPayload = JSONObject().put(
                    "setup",
                    JSONObject()
                        .put("model", "models/gemini-2.5-flash-native-audio-preview-12-2025")
                        .put(
                            "generationConfig",
                            JSONObject()
                                .put("responseModalities", JSONArray().put("AUDIO"))
                                .put(
                                    "speechConfig",
                                    JSONObject().put(
                                        "voiceConfig",
                                        JSONObject().put(
                                            "prebuiltVoiceConfig",
                                            JSONObject().put("voiceName", "Aoede")
                                        )
                                    )
                                )
                        )
                        .put("inputAudioTranscription", JSONObject())
                        .put("outputAudioTranscription", JSONObject())
                        .put(
                            "systemInstruction",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "You are ${settings.assistantName}, a natural, warm, fast real-time voice assistant for ${settings.ownerName}. Keep answers concise and conversational."
                                    )
                                )
                            )
                        )
                )
                val sent = runCatching { ws.send(setupPayload.toString()) }.getOrDefault(false)
                if (!sent) {
                    stopLiveConversation()
                    onError("Could not start the live voice session.")
                }
                // Microphone streaming starts after the server confirms setup (see onMessage).
            }

            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    if (text.contains("setupComplete") && recordJob == null && isSessionActive) {
                        onStateChanged(AssistantState.LISTENING)
                        startMicStream16k(ws)
                    } else {
                        handleServerMessage(text)
                    }
                }
            }

            override fun onMessage(ws: WebSocket, bytes: okio.ByteString) {
                // Gemini Live may deliver JSON in binary frames.
                onMessage(ws, bytes.utf8())
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                stopLiveConversation()
                onError("Live voice connection closed: ${t.localizedMessage ?: "network error"}")
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                stopLiveConversation()
            }
        })
    }

    private fun handleServerMessage(rawJson: String) {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val serverContent = root.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            flushAudioPlayback()
            onStateChanged(AssistantState.LISTENING)
            return
        }

        val inputTx = serverContent.optJSONObject("inputTranscription")?.optString("text").orEmpty()
        if (inputTx.isNotBlank()) {
            onUserTranscript(inputTx)
        }

        val outputTx = serverContent.optJSONObject("outputTranscription")?.optString("text").orEmpty()
        if (outputTx.isNotBlank()) {
            onAssistantTranscript(outputTx)
        }

        val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData")
                if (inlineData != null) {
                    val mime = inlineData.optString("mimeType")
                    val b64 = inlineData.optString("data")
                    if (mime.startsWith("audio/pcm") && b64.isNotEmpty() && isSessionActive) {
                        onStateChanged(AssistantState.SPEAKING)
                        runCatching {
                            val pcmBytes = Base64.decode(b64, Base64.DEFAULT)
                            audioTrack?.write(pcmBytes, 0, pcmBytes.size)
                        }
                    }
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            onStateChanged(AssistantState.LISTENING)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicStream16k(ws: WebSocket) {
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            stopLiveConversation()
            onError("Microphone hardware buffer unavailable.")
            return
        }
        val bufSize = minBuf.coerceAtLeast(3200) * 2

        val recorder = try {
            AudioRecord(
                // Earbuds connected: plain recognition source, so they stay in high-quality music mode (no call mode).
                if (com.vega.assistant.core.AudioRoute.isPrivateOutput()) MediaRecorder.AudioSource.VOICE_RECOGNITION
                else MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
        } catch (e: Exception) {
            stopLiveConversation()
            onError("Microphone access failed: ${e.localizedMessage ?: "permission or hardware error"}")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            stopLiveConversation()
            onError("Could not initialize microphone for live voice.")
            return
        }

        com.vega.assistant.core.AudioRoute.preferBuiltInMic(recorder)
        audioRecord = recorder

        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
            }
        }

        try {
            recorder.startRecording()
        } catch (e: Exception) {
            stopLiveConversation()
            onError("Failed to start microphone recording: ${e.localizedMessage ?: "error"}")
            return
        }

        recordJob = scope.launch {
            val buffer = ByteArray(1600)
            while (isActive && isSessionActive) {
                val read = try {
                    recorder.read(buffer, 0, buffer.size)
                } catch (_: Exception) {
                    -1
                }
                if (read > 0) {
                    if (detectLoudSpeech(buffer, read)) {
                        flushAudioPlayback()
                        onStateChanged(AssistantState.LISTENING)
                    }
                    val b64 = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                    val msg = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "audio",
                            JSONObject()
                                .put("data", b64)
                                .put("mimeType", "audio/pcm;rate=16000")
                        )
                    )
                    val sent = runCatching { ws.send(msg.toString()) }.getOrDefault(false)
                    if (!sent) break
                } else if (read < 0) {
                    break
                }
            }
        }
    }

    private fun detectLoudSpeech(pcm: ByteArray, length: Int): Boolean {
        var peak = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)
            val amp = abs(sample)
            if (amp > peak) peak = amp
            i += 2
        }
        return peak > 6500
    }

    private fun initAudioOutput24k() {
        runCatching {
            val sampleRate = 24_000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4800)

            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(
                            if (com.vega.assistant.core.AudioRoute.isPrivateOutput()) AudioAttributes.USAGE_ASSISTANT
                            else AudioAttributes.USAGE_VOICE_COMMUNICATION
                        )
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .apply { play() }
        }
    }

    private fun flushAudioPlayback() {
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        }
    }

    @Synchronized
    fun stopLiveConversation() {
        val wasActive = isSessionActive
        isSessionActive = false
        recordJob?.cancel()
        recordJob = null
        runCatching { echoCanceler?.release() }
        runCatching { noiseSuppressor?.release() }
        echoCanceler = null
        noiseSuppressor = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        runCatching { webSocket?.close(1000, "Session ended") }
        webSocket = null
        if (wasActive) {
            onStateChanged(AssistantState.IDLE)
            onSessionClosed()
        }
    }

    /** Call from ViewModel.onCleared(): stops everything and cancels the scope. */
    fun release() {
        stopLiveConversation()
        scope.cancel()
    }
}

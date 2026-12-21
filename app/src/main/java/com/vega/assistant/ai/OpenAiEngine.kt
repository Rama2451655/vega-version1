package com.vega.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * OPTIONAL backup brain. Gemini stays the main engine; this is used only when an OpenAI key has been saved in
 * Settings AND Gemini failed (no internet to Google, quota, error). With no OpenAI key nothing here ever runs.
 * The model name is a plain setting-style constant so it can be changed in one place.
 */
object OpenAiEngine {
    const val DEFAULT_MODEL = "gpt-4o-mini"
    private const val ENDPOINT = "https://api.openai.com/v1/chat/completions"

    suspend fun chat(
        prompt: String,
        apiKey: String,
        assistantName: String,
        history: List<Pair<String, String>>,
        model: String = DEFAULT_MODEL
    ): String = withContext(Dispatchers.IO) {
        val msgs = JSONArray()
        msgs.put(
            JSONObject().put("role", "system").put(
                "content",
                "You are $assistantName, a fast, friendly voice assistant on an Android phone. Answer in one to three short spoken sentences, plain text only."
            )
        )
        // history = (sender, text) pairs from the chat log; sender "user" is the person, anything else is the assistant
        history.takeLast(8).forEach { (sender, text) ->
            if (text.isBlank()) return@forEach
            msgs.put(JSONObject().put("role", if (sender == "user") "user" else "assistant").put("content", text.take(600)))
        }
        msgs.put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject().put("model", model).put("messages", msgs).put("max_tokens", 220).toString()

        val c = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 8_000
            c.readTimeout = 20_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            OutputStreamWriter(c.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) error("OpenAI error $code")
            JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
        } finally {
            c.disconnect()
        }
    }
}

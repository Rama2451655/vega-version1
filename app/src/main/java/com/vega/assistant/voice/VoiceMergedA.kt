package com.vega.assistant.voice

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import com.vega.assistant.service.VegaAccessibilityService
import com.vega.assistant.service.VegaMediaNotificationListener
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.StatFs
import android.os.SystemClock
import java.time.MonthDay
import java.time.format.DateTimeFormatterBuilder
import java.security.SecureRandom
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Email
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import com.vega.assistant.service.CallPhrases
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import android.media.AudioDeviceInfo
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.provider.AlarmClock
import java.time.Period
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.*

// --- Merged from MediaVoiceActions.kt ---
/**
 * Name-free media words ("next", "previous", "pause", "resume", "continue", "repeat").
 * Runs straight from the always-on wake listener: no assistant wake-up, no popup, no speech recognizer, no delay.
 * Works for music apps (media session), YouTube, and Reels / Shorts (swipe / tap through Accessibility).
 */
object MediaVoiceActions {

    private fun pausedSessionExists(c: Context): Boolean = runCatching {
        val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        msm.getActiveSessions(ComponentName(c, VegaMediaNotificationListener::class.java)).any {
            val s = it.playbackState?.state
            s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_BUFFERING
        }
    }.getOrDefault(false)

    /** True when saying [cmd] now makes sense (so a word in a TV show / chat cannot do anything when nothing plays). */
    fun applicable(c: Context, cmd: String): Boolean {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val playing = am.isMusicActive
        val reels = VegaAccessibilityService.isReelsAppActive()
        return when (cmd) {
            "next", "previous", "pause", "repeat" -> playing || reels
            else -> playing.not() && (pausedSessionExists(c) || VegaMediaNotificationListener.pausedByVega ||
                VegaAccessibilityService.isTapPauseAppActive())   // resume / continue
        }
    }

    private val mainH by lazy { Handler(Looper.getMainLooper()) }

    /**
     * v18: the quickest route for "next / previous / pause / play". Music and video players are driven straight from the calling
     * (worker) thread: no hop to the main thread, no screen check. Only Reels / Shorts (a swipe or a tap through Accessibility) and
     * "repeat" are handed to the main thread, as before. Returns true when a player or screen accepted the command.
     */
    fun runFast(c: Context, cmd: String): Boolean {
        val a11y = VegaAccessibilityService.instance
        if (cmd == "pause" || cmd == "play" || cmd == "next" || cmd == "previous") VegaMediaNotificationListener.pausedByVega = false
        if (a11y != null && (cmd == "next" || cmd == "previous") && VegaAccessibilityService.isReelsAppActive()) {
            mainH.post { runCatching { if (cmd == "next") a11y.swipeNextReel() else a11y.swipePreviousReel() } }
            return true
        }
        if (cmd == "repeat" || (a11y != null && (cmd == "pause" || cmd == "play") && VegaAccessibilityService.isTapPauseAppActive())) {
            mainH.post { runCatching { run(c.applicationContext, cmd) } }
            return true
        }
        return VegaMediaNotificationListener.dispatchMediaAction(c, cmd) != VegaMediaNotificationListener.MediaResult.NO_PLAYER
    }

    /** cmd: next | previous | pause | play | repeat. Must be called on the main thread. */
    fun run(c: Context, cmd: String): Boolean {
        val a11y = VegaAccessibilityService.instance
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (cmd == "pause" || cmd == "play") VegaMediaNotificationListener.pausedByVega = false
        if (cmd == "next" || cmd == "previous") {
            VegaMediaNotificationListener.pausedByVega = false
            if (a11y != null && VegaAccessibilityService.isReelsAppActive()) {
                return if (cmd == "next") a11y.swipeNextReel() else a11y.swipePreviousReel()
            }
        }
        // Reels / Shorts have no media session: a tap in the middle toggles play / pause.
        if ((cmd == "pause" || cmd == "play") && a11y != null && VegaAccessibilityService.isTapPauseAppActive()) {
            val playing = am.isMusicActive
            if ((cmd == "pause" && playing) || (cmd == "play" && !playing)) return a11y.tapScreenCenter()
        }
        if (cmd == "repeat") {
            if (VegaMediaNotificationListener.seekToAbsolute(c, 0L)) return true
            if (a11y != null && VegaAccessibilityService.isReelsAppActive()) {
                // go back one reel and forward again = the same reel plays again from the start
                val ok = a11y.swipePreviousReel()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { a11y.swipeNextReel() } }, 650L)
                return ok
            }
            return VegaMediaNotificationListener.dispatchMediaAction(c, "previous") != VegaMediaNotificationListener.MediaResult.NO_PLAYER
        }
        return VegaMediaNotificationListener.dispatchMediaAction(c, cmd) != VegaMediaNotificationListener.MediaResult.NO_PLAYER
    }
}

// --- Merged from MoreTools.kt ---
/** More offline tools: teaching, savings, home and vehicle. Returns null when not matched. */
object MoreTools {
    private const val DAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday"
    private const val NUM = """(\d+(?:\.\d+)?)"""

    fun handle(c: Context, raw: String): String? {
        val t = raw.trim().lowercase().trimEnd('.', '!', '?')
        val p = c.getSharedPreferences("more", 0)
        val today = LocalDate.now()
        fun read(k: String) = p.getString(k, "").orEmpty().lines().filter { it.isNotBlank() }
        fun write(k: String, v: List<String>) = p.edit().putString(k, v.takeLast(200).joinToString("\n")).apply()
        fun find(pattern: String) = Regex(pattern).matchEntire(t)?.groupValues
        fun f(x: Double) = "%.2f".format(Locale.US, x).removeSuffix(".00")
        fun list(v: List<String>) = v.joinToString("\n").ifBlank { "Nothing saved yet." }

        // Teaching
        find("""add class ($DAYS) (.+)""")?.let {
            write("class_${it[1]}", read("class_${it[1]}") + it[2]); return "Class added for ${it[1]}."
        }
        find("""(?:my )?(?:classes (today|tomorrow)|(today|tomorrow)'?s classes)""")?.let {
            val d = if ("tomorrow" in t) today.plusDays(1) else today
            return list(read("class_${d.dayOfWeek.name.lowercase()}"))
        }
        find("""clear classes (?:on )?($DAYS)""")?.let { write("class_${it[1]}", emptyList()); return "Cleared ${it[1]}." }
        find("""add student (.+) to (.+)""")?.let {
            write("students_${it[2]}", (read("students_${it[2]}") + it[1]).distinct()); return "Added ${it[1]} to ${it[2]}."
        }
        find("""pick (?:a )?student from (.+)""")?.let {
            return read("students_${it[1]}").randomOrNull() ?: "No students in ${it[1]}."
        }
        find("""make (\d{1,2}) teams from (.+)""")?.let {
            val names = read("students_${it[2]}").shuffled()
            val n = it[1].toInt()
            if (n < 1 || names.size < n) return "Not enough students."
            return (0 until n).joinToString("\n") { i ->
                "Team ${i + 1}: " + names.filterIndexed { j, _ -> j % n == i }.joinToString()
            }
        }
        find("""add doubt (.+)""")?.let { write("doubts", read("doubts") + it[1]); return "Doubt saved." }
        if (t == "pending doubts") return list(read("doubts"))
        if (t == "clear doubts") { write("doubts", emptyList()); return "Doubts cleared." }
        find("""$NUM marks out of $NUM""")?.let {
            val total = it[2].toDouble()
            return if (total > 0) "${f(it[1].toDouble() * 100 / total)} percent." else "Total must be more than zero."
        }

        // Diary and lending
        find("""(?:dear diary|diary) (.+)""")?.let { write("diary", read("diary") + "$today: ${it[1]}"); return "Written in your diary." }
        if (t == "read my diary") return list(read("diary").takeLast(5))
        find("""i lent (?:my )?(.+) to (.+)""")?.let { write("lent", read("lent") + "${it[1]} - ${it[2]}, $today"); return "I will remember that." }
        find("""got back (?:my )?(.+)""")?.let { m ->
            val left = read("lent").filterNot { it.startsWith("${m[1]} - ") }
            if (left.size < read("lent").size) { write("lent", left); return "Marked as returned." }
        }
        if (t == "what did i lend") return list(read("lent"))

        // Savings and money
        find("""set savings goal (\d+)""")?.let { m ->
            m[1].toLongOrNull()?.let { p.edit().putLong("goal", it).putLong("saved", 0).apply(); return "Savings goal set to $it." }
        }
        find("""i saved (\d+)(?: rupees)?""")?.let { m ->
            m[1].toLongOrNull()?.let { p.edit().putLong("saved", p.getLong("saved", 0) + it).apply(); return "Added $it to savings." }
        }
        if (t == "savings progress") {
            val goal = p.getLong("goal", 0)
            val saved = p.getLong("saved", 0)
            return if (goal == 0L) "No savings goal yet." else "$saved of $goal saved, ${saved * 100 / goal} percent."
        }
        if (t == "expense breakdown") {
            val rows = c.getSharedPreferences("extra_commands", 0).getString("expense", "").orEmpty().lines()
                .filter { it.startsWith(today.toString().take(7)) }.map { it.split("|", limit = 3) }.filter { it.size == 3 }
            return list(rows.groupBy { it[2].lowercase() }
                .mapValues { e -> e.value.sumOf { it[1].toDoubleOrNull() ?: 0.0 } }
                .entries.sortedByDescending { it.value }.map { "${it.key}: ${f(it.value)}" })
        }
        find("""sip (\d+) at $NUM ?(?:%|percent) for (\d{1,2}) years""")?.let {
            val monthly = it[1].toDouble(); val r = it[2].toDouble() / 1200; val n = it[3].toInt() * 12
            val total = if (r == 0.0) monthly * n else monthly * (Math.pow(1 + r, n.toDouble()) - 1) / r * (1 + r)
            return "Invested ${f(monthly * n)}, estimated value ${"%.0f".format(Locale.US, total)}. Returns are not guaranteed."
        }

        // Home and vehicle
        find("""mileage $NUM km $NUM lit(?:re|er)s?""")?.let {
            val litres = it[2].toDouble()
            return if (litres > 0) "${f(it[1].toDouble() / litres)} km per litre." else "Litres must be more than zero."
        }
        find("""trip cost $NUM km mileage $NUM price $NUM""")?.let {
            val mileage = it[2].toDouble()
            return if (mileage > 0) "Fuel will cost about ${f(it[1].toDouble() / mileage * it[3].toDouble())} rupees."
            else "Mileage must be more than zero."
        }
        find("""electricity $NUM units at $NUM""")?.let {
            return "About ${f(it[1].toDouble() * it[2].toDouble())} rupees, before fixed charges and taxes."
        }
        find("""(?!remind)(.+) expires on (\d{1,2}(?:st|nd|rd|th)? [a-z]+) (\d{4})""")?.let {
            val day = DailyTools.date(it[2]) ?: return null
            val name = it[1].removePrefix("my ")
            write("expiry", read("expiry").filterNot { r -> r.endsWith("|$name") } + "${day.atYear(it[3].toInt())}|$name")
            return "Saved expiry for $name."
        }
        if (t == "what is expiring") return list(read("expiry").sorted().map {
            val (date, name) = it.split("|", limit = 2)
            val left = ChronoUnit.DAYS.between(today, LocalDate.parse(date))
            "$name: " + if (left < 0) "expired" else "$left days left"
        })

        // Quick picks
        find("""choose between (.+) (?:and|or) (.+)""")?.let { return "I pick ${listOf(it[1], it[2]).random()}." }
        find("""random number (?:from |between )?(\d{1,9}) (?:to|and) (\d{1,9})""")?.let {
            val a = it[1].toInt(); val b = it[2].toInt()
            return "${(minOf(a, b)..maxOf(a, b)).random()}"
        }
        return null
    }
}

// --- Merged from CommandVoiceGuard.kt ---
/**
 * "Only my voice" for COMMANDS (the wake word is already checked by the wake service).
 * While the speech recognizer listens, this records the same audio in parallel, then compares it with the
 * enrolled voiceprint. If the phone does not allow parallel capture (audio comes back silent / too short),
 * [verify] returns null and the caller falls back to the old loudness check instead of blocking the owner.
 */
class CommandVoiceGuard(private val context: Context) {

    private class Session {
        val ring = FloatArray(SR * 8)
        @Volatile var pos = 0
        @Volatile var filled = 0
        @Volatile var run = true
    }

    @Volatile private var current: Session? = null

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start() {
        current?.run = false
        val s = Session()
        current = s
        Thread {
            val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return@Thread
            val rec = runCatching {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, max(minBuf * 2, SR))
            }.getOrNull() ?: return@Thread
            if (rec.state != AudioRecord.STATE_INITIALIZED) { runCatching { rec.release() }; return@Thread }
            val buf = ShortArray(512)
            val started = System.currentTimeMillis()
            try {
                rec.startRecording()
                // hard stop after 15 s so the mic is never held by accident
                while (s.run && System.currentTimeMillis() - started < 15_000L) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) break
                    var p = s.pos
                    for (i in 0 until n) { s.ring[p] = buf[i] / 32768f; p = (p + 1) % s.ring.size }
                    s.pos = p
                    s.filled = minOf(s.ring.size, s.filled + n)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }
        }.apply { isDaemon = true; start() }
    }

    /** true = owner, false = someone else, null = could not verify (fail open). */
    @Synchronized
    fun verify(enrolledCsv: String, threshold: Float = 0.75f): Boolean? {
        val s = current ?: return null
        s.run = false
        current = null
        if (s.filled < SR / 2) return null
        val n = s.filled
        val start = (s.pos - n + s.ring.size) % s.ring.size
        var pcm = FloatArray(n) { s.ring[(start + it) % s.ring.size] }
        // silent buffer => the OS gave the mic to the recognizer only
        var peak = 0f
        for (x in pcm) peak = max(peak, abs(x))
        if (peak < 0.002f) return null
        // trim leading silence
        val frame = 320
        var first = 0
        while (first + frame <= pcm.size) {
            var e = 0f
            for (i in first until first + frame) e += pcm[i] * pcm[i]
            if (sqrt(e / frame) > 0.004f) break
            first += frame
        }
        pcm = pcm.copyOfRange(first.coerceAtMost(pcm.size), pcm.size)
        if (pcm.size < SR / 2) return null
        val live = OwnerVoiceprintEngine.extractEmbedding(context, pcm, allowNetworkDownload = false) ?: return null
        // Commands are longer and noisier than the wake word, so a slightly lower bar than the wake gate.
        return OwnerVoiceprintEngine.scoreWithStyles(context, enrolledCsv, pcm, live, 0.34f) >= 0.34f
    }

    fun stop() { current?.run = false; current = null }

    private companion object { const val SR = 16_000 }
}

// --- Merged from DailyTools.kt ---
/** Offline everyday tools. Returns null when the sentence is not one of them. */
object DailyTools {
    private val birthday = Regex("""^(.+?)(?:'s)? birthday is (?:on )?(.+)$""")
    private val bill = Regex("""^(?:my )?(.+?) (?:bill )?is due on (?:the )?(\d{1,2})(?:st|nd|rd|th)?$""")
    private val paid = Regex("""^i (?:have )?paid (?:the |my )?(.+?)(?: bill)?$""")
    private val password = Regex("""^(?:generate|create|make) (?:a )?(?:strong )?password$""")

    fun date(text: String): MonthDay? {
        val clean = text.replace(Regex("""(\d)(st|nd|rd|th)\b"""), "$1").replace(" of ", " ").trim()
        return listOf("d MMMM", "MMMM d", "d MMM", "MMM d").firstNotNullOfOrNull { f ->
            runCatching {
                MonthDay.parse(clean, DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(f).toFormatter(java.util.Locale.ENGLISH))
            }.getOrNull()
        }
    }

    fun handle(c: Context, raw: String): String? {
        val t = raw.trim().lowercase().trimEnd('.', '!', '?')
        val p = c.getSharedPreferences("daily", 0)
        val today = LocalDate.now()

        if (t == "i drank water" || t == "drank water" || t == "water today") {
            var n = p.getInt("water_$today", 0)
            if (t != "water today") p.edit().putInt("water_$today", ++n).apply()
            return "$n glasses of water today."
        }
        birthday.find(t)?.let { m ->
            val who = m.groupValues[1]
            val d = if (who.startsWith("when")) null else date(m.groupValues[2])
            if (d != null) {
                p.edit().putString("bday:$who", d.toString()).apply()
                return "Saved $who's birthday."
            }
        }
        if (t == "upcoming birthdays") {
            val list = p.all.filterKeys { it.startsWith("bday:") }.map { (k, v) ->
                val d = MonthDay.parse(v as String)
                var next = d.atYear(today.year)
                if (next.isBefore(today)) next = d.atYear(today.year + 1)
                k.removePrefix("bday:") to ChronoUnit.DAYS.between(today, next)
            }.sortedBy { it.second }.take(5)
            return if (list.isEmpty()) "No birthdays saved yet."
            else list.joinToString("\n") { "${it.first}: ${if (it.second == 0L) "today" else "in ${it.second} days"}" }
        }
        bill.find(t)?.let { m ->
            val day = m.groupValues[2].toInt()
            if (day in 1..31) {
                p.edit().putInt("bill:${m.groupValues[1]}", day).apply()
                return "Saved. ${m.groupValues[1]} is due on day $day of each month."
            }
        }
        paid.find(t)?.let { m ->
            val name = m.groupValues[1]
            if (p.contains("bill:$name")) {
                p.edit().putString("paid:$name", today.toString().take(7)).apply()
                return "Marked $name as paid for this month."
            }
        }
        if (t == "bills due" || t == "pending bills") {
            val list = p.all.filterKeys { it.startsWith("bill:") }
                .filterKeys { p.getString("paid:" + it.removePrefix("bill:"), "") != today.toString().take(7) }
                .map { (k, v) -> val due = v as Int; "${k.removePrefix("bill:")}: day $due" + if (due < today.dayOfMonth) " (overdue)" else "" }
            return if (list.isEmpty()) "No pending bills this month." else list.joinToString("\n")
        }
        if (t == "how much storage is free" || t == "check storage") {
            val s = StatFs(c.filesDir.path)
            return "%.1f GB free of %.1f GB.".format(s.availableBytes / 1e9, s.totalBytes / 1e9)
        }
        if (t == "start stopwatch") {
            p.edit().putLong("watch", SystemClock.elapsedRealtime()).apply()
            return "Stopwatch started."
        }
        if (t == "stop stopwatch" || t == "check stopwatch") {
            val start = p.getLong("watch", 0L)
            if (start == 0L || start > SystemClock.elapsedRealtime()) return "The stopwatch isn't running."
            val s = (SystemClock.elapsedRealtime() - start) / 1000
            if (t.startsWith("stop")) p.edit().remove("watch").apply()
            return "${s / 60} minutes ${s % 60} seconds."
        }
        if (password.matches(t)) {
            val chars = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789@#%&*"
            val r = SecureRandom()
            val pw = (1..16).map { chars[r.nextInt(chars.length)] }.joinToString("")
            (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("password", pw))
            return "A 16 character password is copied. Paste it where you need it."
        }
        return null
    }
}

// --- Merged from PoliteWriter.kt ---
/** Polite mails, messages and replies. It only prepares drafts; the user always taps Send. */
object PoliteWriter {
    sealed class Ask {
        data class Mail(val to: String, val about: String) : Ask()
        data class Message(val to: String, val about: String, val whatsApp: Boolean) : Ask()
        data class MissedCall(val note: String) : Ask()
        data class ScreenReply(val note: String) : Ask()
    }

    private const val ABOUT = """(?:\s+(?:about|saying|that|regarding|for|asking)\s+(.+))?$"""
    private val mail = Regex("""^(?:write|draft|compose|send)\s+(?:an?\s+)?(?:polite\s+)?(?:e-?mail|mail)\s+to\s+(.+?)$ABOUT""", RegexOption.IGNORE_CASE)
    private val message = Regex("""^(?:write|send|draft)\s+(?:an?\s+)?polite\s+(message|text|sms|whatsapp)(?:\s+message)?\s+to\s+(.+?)$ABOUT""", RegexOption.IGNORE_CASE)
    private val missed = Regex("""^(?:reply|respond|send (?:a )?(?:message|text|sms))\s+(?:politely\s+)?(?:to\s+)?(?:the\s+|my\s+)?(?:last\s+)?missed\s+calls?(?:\s+politely)?$ABOUT""", RegexOption.IGNORE_CASE)
    private val screen = Regex("""^(?:reply|respond)\s+(?:to (?:this|him|her|them)\s+)?politely(?:\s+to (?:this|him|her|them))?$ABOUT""", RegexOption.IGNORE_CASE)

    fun parse(text: String): Ask? {
        val t = text.trim().trimEnd('.', '!', '?')
        missed.find(t)?.let { return Ask.MissedCall(it.groupValues[1]) }
        screen.find(t)?.let { return Ask.ScreenReply(it.groupValues[1]) }
        mail.find(t)?.let { return Ask.Mail(it.groupValues[1], it.groupValues[2]) }
        message.find(t)?.let { return Ask.Message(it.groupValues[2], it.groupValues[3], it.groupValues[1].equals("whatsapp", true)) }
        return null
    }

    /** Blocking. Returns null on any failure so the caller can fall back to a template. */
    fun draft(task: String, owner: String, apiKey: String, model: String): String? = runCatching {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val prompt = "Write as $owner, warm and very polite, short and natural. Do not invent dates, reasons or promises. " +
            "Output only the text to send.\n$task"
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 4_000
        c.readTimeout = 20_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Latest missed call as (number, name). Null if none or no permission. */
    fun lastMissed(c: Context): Pair<String, String>? = runCatching {
        c.contentResolver.query(
            CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME),
            "${CallLog.Calls.TYPE} = ?", arrayOf(CallLog.Calls.MISSED_TYPE.toString()), "${CallLog.Calls.DATE} DESC"
        )?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null }
    }.getOrNull()?.takeIf { it.first.isNotBlank() }

    fun emailOf(c: Context, name: String): String = if (name.contains("@")) name.replace(" ", "") else runCatching {
        c.contentResolver.query(
            Email.CONTENT_URI, arrayOf(Email.ADDRESS), "${Email.DISPLAY_NAME_PRIMARY} LIKE ?", arrayOf("%$name%"), null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull().orEmpty()

    fun openMail(c: Context, to: String, draft: String): Boolean {
        val subject = draft.lineSequence().first().removePrefix("Subject:").trim()
        val body = draft.substringAfter('\n', draft).trim()
        return start(c, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body))
    }

    /** Ten-digit numbers are treated as Indian (+91) for WhatsApp. */
    fun openWhatsApp(c: Context, phone: String, text: String): Boolean {
        var d = phone.filter { it.isDigit() }.trimStart('0')
        if (d.length == 10) d = "91$d"
        return start(c, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d?text=${Uri.encode(text)}")))
    }

    private fun start(c: Context, i: Intent): Boolean =
        runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

// --- Merged from ContactSpeech.kt ---
/** Reading out similar contacts like a person would, and understanding which one was chosen. */
object ContactSpeech {
    private val splitter = Regex("[^\\p{L}\\p{N}]+")

    private fun last4(number: String): String =
        number.filter { it.isDigit() }.takeLast(4).toCharArray().joinToString(" ")

    private fun list(items: List<String>): String = when (items.size) {
        0, 1 -> items.joinToString()
        2 -> "${items[0]}, or ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", or " + items.last()
    }

    /** "Option 1: Ravi. Option 2: Ravi Documents." Names only, never a long number. Same name twice: Mobile/Work, or last four digits. */
    fun chooserPrompt(query: String, matches: List<VoiceAndSystemController.ContactCandidate>): String {
        val shown = matches.take(5)
        val keys = shown.map { CallPhrases.speakable(it.displayName).lowercase() }
        val items = shown.mapIndexed { i, c ->
            val name = CallPhrases.speakable(c.displayName).ifBlank { "Contact ${i + 1}" }
            val text = if (keys.count { it == keys[i] } > 1) {
                val labelUnique = c.label.isNotBlank() && shown.indices.count { keys[it] == keys[i] && shown[it].label == c.label } == 1
                if (labelUnique) "$name, ${c.label}" else "$name, number ending ${last4(c.phoneNumber)}"
            } else name
            "Option ${i + 1}: $text."
        }
        val more = if (matches.size > shown.size) " There are ${matches.size - shown.size} more." else ""
        val q = CallPhrases.speakable(query)
        return "I found ${matches.size} contacts matching $q. ${items.joinToString(" ")}$more Which option should I call?"
    }

    private fun tokens(s: String) = s.lowercase().split(splitter).filter { it.isNotBlank() }

    private val numberWords = mapOf(
        "1" to 0, "one" to 0, "won" to 0, "first" to 0, "1st" to 0, "pehla" to 0, "pahla" to 0,
        "2" to 1, "two" to 1, "to" to 1, "too" to 1, "second" to 1, "2nd" to 1, "doosra" to 1, "dusra" to 1,
        "3" to 2, "three" to 2, "third" to 2, "3rd" to 2, "teesra" to 2,
        "4" to 3, "four" to 3, "for" to 3, "fourth" to 3, "4th" to 3,
        "5" to 4, "five" to 4, "fifth" to 4, "5th" to 4
    )

    /** Understands "option 2", "the first one", "the last one", "Ravi", "Ravi Documents", "the work one" or "ending 4321". */
    fun pick(utterance: String, choices: List<VoiceAndSystemController.ContactCandidate>): VoiceAndSystemController.ContactCandidate? {
        if (choices.isEmpty()) return null
        val said = tokens(utterance)
        val lower = utterance.lowercase()

        // 1) "last" / "option N" / "number N": spoken numbers are exact, even when misheard ("option won")
        if (said.any { it == "last" || it == "final" }) return choices.last()
        val at = said.indexOfFirst { it == "option" || it == "number" || it == "no" }
        if (at >= 0) said.drop(at + 1).firstNotNullOfOrNull { numberWords[it] }?.let { i -> choices.getOrNull(i)?.let { return it } }

        // 2) exactly the full name ("Ravi" picks the one called just Ravi, "Ravi Documents" the other)
        val spoken = said.joinToString(" ")
        val fullNames = choices.filter { tokens(it.displayName).joinToString(" ") == spoken }
        if (fullNames.size == 1) return fullNames[0]
        val contained = choices.filter { c -> tokens(c.displayName).joinToString(" ").let { it.isNotBlank() && " $spoken ".contains(" $it ") } }
        if (contained.isNotEmpty()) return contained.maxByOrNull { tokens(it.displayName).size }.takeIf { m -> contained.count { tokens(it.displayName).size == tokens(m!!.displayName).size } == 1 }

        // 3) "first one", "second one" (ordinal words only, so a name like "Two Wheeler" still works by name)
        said.firstOrNull { it in setOf("first", "second", "third", "fourth", "fifth", "1st", "2nd", "3rd", "4th", "5th", "pehla", "pahla", "doosra", "dusra", "teesra") }
            ?.let { w -> numberWords[w]?.let { i -> choices.getOrNull(i)?.let { return it } } }

        // 4) a word only one contact has
        val scores = choices.map { c -> val n = tokens(c.displayName); said.count { t -> t.length >= 2 && t in n } }
        val best = scores.maxOrNull() ?: 0
        if (best > 0 && scores.count { it == best } == 1) return choices[scores.indexOf(best)]

        // 5) Mobile / Work / Home
        val byLabel = choices.filter { it.label.isNotBlank() && lower.contains(it.label.lowercase()) }
        if (byLabel.size == 1) return byLabel[0]

        // 6) last digits of the number
        val digits = utterance.filter { it.isDigit() }
        if (digits.length in 2..6) {
            val byDigits = choices.filter { it.phoneNumber.filter { ch -> ch.isDigit() }.endsWith(digits) }
            if (byDigits.size == 1) return byDigits[0]
        }

        // 7) a bare "one" / "two" / "1" / "2"
        if (said.size <= 2) said.firstNotNullOfOrNull { numberWords[it] }?.let { i -> choices.getOrNull(i)?.let { return it } }
        return null
    }
}

// --- Merged from ProjectTools.kt ---
/** Offline shop-floor and project tracking. Returns null when the sentence is not one of these. */
object ProjectTools {
    private val downtime = Regex("""^log downtime (\d+) (?:minutes? )?(?:on |for )?(.+?)(?: (?:due to|because of) (.+))?$""", RegexOption.IGNORE_CASE)
    private val add = Regex("""^(?:add|log) (issue|action)(?: item)?[:,]? (.+)$""", RegexOption.IGNORE_CASE)
    private val close = Regex("""^close (issue|action)(?: item| number)? (\d+)$""", RegexOption.IGNORE_CASE)
    private val show = Regex("""^(?:show|list|read) (?:open )?(issues|actions|action items|milestones)$""", RegexOption.IGNORE_CASE)
    private val milestone = Regex("""^add milestone (.+?) (?:on|by) (\d{1,2})(?:st|nd|rd|th)? (?:of )?([a-z]{3,9})$""", RegexOption.IGNORE_CASE)
    private val oee = Regex("""^oee planned (\d+) downtime (\d+) cycle (\d+(?:\.\d+)?)(?: seconds?)? total (\d+) good (\d+)$""", RegexOption.IGNORE_CASE)
    private val report = Regex("""^(?:daily|shift) report$|^share (?:daily |shift )?report$""", RegexOption.IGNORE_CASE)

    fun handle(c: Context, raw: String): String? {
        val t = raw.trim().trimEnd('.', '!', '?')
        val p = c.getSharedPreferences("project", 0)
        fun read(k: String) = p.getString(k, "").orEmpty().lines().filter { it.isNotBlank() }
        fun write(k: String, v: List<String>) = p.edit().putString(k, v.takeLast(200).joinToString("\n")).apply()
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        fun numbered(k: String) = read(k).mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n").ifBlank { "None." }
        fun milestones() = read("milestones").map { it.split("|") }.sortedBy { it[0].toLong() }.joinToString("\n") {
            val left = Math.floorDiv(it[0].toLong() - System.currentTimeMillis(), 86_400_000L) + 1
            "${it[1]}: " + when { left < 0 -> "overdue by ${-left} days"; left == 0L -> "due today"; else -> "$left days left" }
        }.ifBlank { "None." }
        fun todayDowntime(): String {
            val rows = read("downtime").map { it.split("|") }.filter { it[0] == day }
            return "${rows.sumOf { it[1].toInt() }} minutes" + rows.joinToString("") { "\n- ${it[2]}: ${it[1]} min ${it[3]}" }
        }

        downtime.find(t)?.let {
            val (min, machine, why) = it.destructured
            write("downtime", read("downtime") + "$day|$min|${machine.replace("|", " ")}|${why.replace("|", " ")}")
            return "Logged $min minutes of downtime on $machine."
        }
        add.find(t)?.let {
            val k = it.groupValues[1].lowercase() + "s"
            write(k, read(k) + it.groupValues[2])
            return "Added as ${it.groupValues[1].lowercase()} ${read(k).size}."
        }
        close.find(t)?.let {
            val k = it.groupValues[1].lowercase() + "s"
            val list = read(k).toMutableList()
            val i = it.groupValues[2].toInt() - 1
            if (i !in list.indices) return "There is no such number."
            val gone = list.removeAt(i)
            write(k, list)
            return "Closed: $gone."
        }
        show.find(t)?.let {
            val w = it.groupValues[1].lowercase()
            return if (w == "milestones") milestones() else numbered(if (w == "issues") "issues" else "actions")
        }
        milestone.find(t)?.let {
            val month = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
                .indexOf(it.groupValues[3].take(3).lowercase())
            if (month < 0) return "I didn't catch the month."
            val d = Calendar.getInstance()
            val today = d.get(Calendar.DAY_OF_YEAR)
            d.set(d.get(Calendar.YEAR), month, it.groupValues[2].toInt(), 23, 59, 0)
            if (d.get(Calendar.DAY_OF_YEAR) < today || d.get(Calendar.MONTH) < Calendar.getInstance().get(Calendar.MONTH)) d.add(Calendar.YEAR, 1)
            write("milestones", read("milestones") + "${d.timeInMillis}|${it.groupValues[1].replace("|", " ")}")
            return "Milestone added."
        }
        oee.find(t)?.let {
            val v = it.groupValues.drop(1).map(String::toDouble)
            val (planned, down, cycle, total, good) = v
            val run = planned - down
            if (run <= 0 || total <= 0 || good > total) return "Those OEE numbers don't add up. Please check them."
            val a = run / planned
            val perf = cycle * total / (run * 60)
            val q = good / total
            fun pc(x: Double) = "%.1f%%".format(Locale.US, x * 100)
            return "OEE ${pc(a * perf * q)}. Availability ${pc(a)}, performance ${pc(perf)}, quality ${pc(q)}."
        }
        if (report.matches(t)) {
            val text = "Daily report $day\n\nDowntime today: ${todayDowntime()}\n\nOpen issues:\n${numbered("issues")}" +
                "\n\nOpen actions:\n${numbered("actions")}\n\nMilestones:\n${milestones()}"
            if (t.startsWith("share", true)) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                runCatching { c.startActivity(Intent.createChooser(send, "Share report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            return text
        }
        return null
    }
}

// --- Merged from VoiceEnrollState.kt ---
/** Steps shown by the "Teach me your voice" popup. */
enum class EnrollPhase { IDLE, MODEL, GET_READY, RECORDING, DONE, FAILED }

// --- Merged from MediaExtras.kt ---
/**
 * v17 media extras (all work offline, no network):
 *  - "what's playing" / "which song is this"
 *  - "restart song" / "play it again"
 *  - "go to 1:30" / "seek to 2 minutes 10 seconds"
 *  - "sleep timer 20 minutes" / "stop the music in 30 minutes" / "cancel sleep timer"
 *  - "are my earbuds connected"
 */
object MediaExtras {
    sealed class Cmd {
        object NowPlaying : Cmd()
        object Restart : Cmd()
        data class SeekTo(val ms: Long) : Cmd()
        data class Sleep(val minutes: Int) : Cmd()
        object CancelSleep : Cmd()
        object Earbuds : Cmd()
    }

    /** [speak] false = just do it (a soft blip), true = the answer is the point, so say it. */
    data class Result(val text: String, val speak: Boolean)

    private val NOW = Regex(
        """^(?:whats|what is)(?: this)? (?:song|track|music)(?: is this| is playing| is it)?$|""" +
            """^(?:whats|what is) playing(?: now| right now)?$|""" +
            """^which (?:song|track) is (?:this|playing)$|^song name$|^name of (?:this|the) (?:song|track)$|""" +
            """^what am i listening to$"""
    )
    private val RESTART = Regex(
        """^(?:restart|replay|start over|play from (?:the )?(?:start|beginning))(?: (?:this|the|that|it))?(?: (?:song|track|video|music))?$|""" +
            """^play (?:this|the|that|it)(?: (?:song|track|video))? again$"""
    )
    private val SEEK_COLON = Regex("""^(?:seek|go|jump|skip|move) to (\d{1,3}):(\d{2})$""")
    private val SEEK_WORDS = Regex(
        """^(?:seek|go|jump|skip|move) to (?:(\d{1,3}) (?:minutes?|mins?))?(?: ?(?:and )?(\d{1,3}) (?:seconds?|secs?))?$"""
    )
    private val SLEEP_A = Regex("""^(?:set (?:a )?)?sleep timer(?: (?:for|of))? (\d{1,3}) (minutes?|mins?|hours?)$""")
    private val SLEEP_B = Regex("""^(?:stop|pause) (?:the )?(?:music|song|video|playing|playback) (?:in|after) (\d{1,3}) (minutes?|mins?|hours?)$""")
    private val CANCEL_SLEEP = Regex("""^(?:cancel|stop|turn off|remove) (?:the |my )?sleep timer$""")
    private val EARBUDS = Regex(
        """^are my (?:earbuds|headphones|earphones|airpods|bluetooth(?: headset)?) connected$|""" +
            """^which (?:earbuds|headphones|bluetooth)(?: device)? (?:is|are) connected$|""" +
            """^(?:earbuds|headphones|bluetooth) status$"""
    )

    private fun normalise(raw: String): String = raw.lowercase()
        .replace("'", "").replace("\u2019", "")
        .replace(Regex("""[.,!?]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    /** Pure text -> command, so it can be unit-tested without Android. */
    fun parse(raw: String): Cmd? {
        val t = normalise(raw)
        if (t.isEmpty() || t.length > 60) return null
        if (NOW.matches(t)) return Cmd.NowPlaying
        if (RESTART.matches(t)) return Cmd.Restart
        SEEK_COLON.matchEntire(t)?.let {
            val sec = it.groupValues[2].toInt()
            if (sec < 60) return Cmd.SeekTo((it.groupValues[1].toLong() * 60L + sec) * 1000L)
        }
        SEEK_WORDS.matchEntire(t)?.let {
            val m = it.groupValues[1].toLongOrNull()
            val s = it.groupValues[2].toLongOrNull()
            if (m != null || s != null) return Cmd.SeekTo(((m ?: 0L) * 60L + (s ?: 0L)) * 1000L)
        }
        (SLEEP_A.matchEntire(t) ?: SLEEP_B.matchEntire(t))?.let {
            val n = it.groupValues[1].toInt()
            val minutes = if (it.groupValues[2].startsWith("hour")) n * 60 else n
            if (minutes in 1..600) return Cmd.Sleep(minutes)
        }
        if (CANCEL_SLEEP.matches(t)) return Cmd.CancelSleep
        if (EARBUDS.matches(t)) return Cmd.Earbuds
        return null
    }

    private val main = Handler(Looper.getMainLooper())
    private var sleepTask: Runnable? = null

    private fun cancelSleep(): Boolean {
        val had = sleepTask != null
        sleepTask?.let { main.removeCallbacks(it) }
        sleepTask = null
        return had
    }

    private fun connectedAudioNames(context: Context): List<String> = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == 26 // TYPE_BLE_HEADSET (API 31)
            }
            .map { it.productName?.toString()?.trim().orEmpty().ifBlank { "your earbuds" } }
            .distinct()
    }.getOrDefault(emptyList())

    /** Runs the command and returns what to say, or null when [raw] is not one of these commands. */
    fun handle(context: Context, raw: String): Result? {
        val cmd = parse(raw) ?: return null
        val app = context.applicationContext
        return when (cmd) {
            is Cmd.NowPlaying -> {
                val np = VegaMediaNotificationListener.nowPlaying(app)
                when {
                    np != null -> Result("Playing $np.", true)
                    !VegaMediaNotificationListener.isNotificationAccessEnabled(app) ->
                        Result("Please turn on Notification Access so I can see what is playing.", true)
                    else -> Result("I can't see a song playing right now.", true)
                }
            }
            is Cmd.Restart ->
                if (VegaMediaNotificationListener.seekToAbsolute(app, 0L)) Result("Restarted.", false)
                else Result("I couldn't restart it. Nothing seekable is playing.", true)
            is Cmd.SeekTo ->
                if (VegaMediaNotificationListener.seekToAbsolute(app, cmd.ms)) Result("Jumped.", false)
                else Result("I couldn't jump there. Nothing seekable is playing.", true)
            is Cmd.Sleep -> {
                cancelSleep()
                val task = Runnable {
                    sleepTask = null
                    VegaMediaNotificationListener.pausedByVega = false
                    runCatching { VegaMediaNotificationListener.dispatchMediaAction(app, "pause") }
                }
                sleepTask = task
                main.postDelayed(task, cmd.minutes * 60_000L)
                Result("Sleep timer set. Music will stop in ${cmd.minutes} minute${if (cmd.minutes == 1) "" else "s"}.", false)
            }
            is Cmd.CancelSleep ->
                if (cancelSleep()) Result("Sleep timer cancelled.", false) else Result("There is no sleep timer running.", true)
            is Cmd.Earbuds -> {
                val names = connectedAudioNames(app)
                if (names.isEmpty()) Result("No earbuds or headphones are connected. Sound is coming from the phone.", true)
                else Result("Connected: ${names.joinToString(", ")}.", true)
            }
        }
    }
}

// --- Merged from SelfSoundGuard.kt ---
/**
 * Stops the assistant from "hearing itself":
 *  - knows when its own TTS is playing (and for a short tail afterwards, while the speaker still rings),
 *  - remembers what it said so a transcript that just repeats it is dropped (Ring-style self-wake rejection),
 *  - tells the wake engine / voiceprint gate when music or video is playing out of the phone speaker.
 */
object SelfSoundGuard {

    @Volatile var speaking: Boolean = false
        private set
    @Volatile private var lastEndAt = 0L
    private val recent = ArrayDeque<Pair<Long, String>>()   // (elapsedRealtime, text spoken)

    fun onSpeakRequested(text: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(recent) {
            recent.addLast(now to text)
            while (recent.size > 8 || (recent.isNotEmpty() && now - recent.first().first > 30_000L)) recent.removeFirst()
        }
        speaking = true
    }

    fun onSpeechStarted() { speaking = true }

    fun onSpeechEnded() {
        speaking = false
        lastEndAt = SystemClock.elapsedRealtime()
    }

    /** true while the assistant is talking, and for [tailMs] after (room echo / speaker ring-down). */
    fun inSelfWindow(tailMs: Long = 700L): Boolean =
        speaking || SystemClock.elapsedRealtime() - lastEndAt < tailMs

    private val wordRegex = Regex("[\\p{L}\\p{N}]+")
    private fun tokens(t: String): List<String> = wordRegex.findAll(t.lowercase()).map { it.value }.toList()

    /** True when [heard] is (mostly) just the assistant's own recent speech coming back through the microphone. */
    fun isOwnEcho(heard: String): Boolean {
        val h = tokens(heard)
        if (h.isEmpty()) return false
        val now = SystemClock.elapsedRealtime()
        val spokenWords = HashSet<String>()
        synchronized(recent) {
            for ((at, text) in recent) if (now - at < 25_000L) spokenWords.addAll(tokens(text))
        }
        if (spokenWords.isEmpty()) return false
        val overlap = h.count { it in spokenWords }.toFloat() / h.size
        val near = inSelfWindow(2_500L)
        return when {
            h.size >= 4 -> overlap >= 0.75f && (near || now - lastEndAt < 10_000L)
            else -> near && overlap >= 0.99f
        }
    }

    /** True when sound goes to earbuds / headphones (nothing can leak back into the microphone). */
    fun outputIsPrivate(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return@runCatching false
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == 26
        }
    }.getOrDefault(false)

    /** Music / video playing out of the phone speaker right now. */
    fun musicOnSpeaker(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.isMusicActive && !outputIsPrivate(context)
    }.getOrDefault(false)
}

// --- Merged from LifeTools.kt ---
/** Offline daily-life tools. Returns null when the sentence is not one of them. */
object LifeTools {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private val habitEdit = rx("""^(add|remove) habit (.+)$""")
    private val done = rx("""^(?:done|completed|i did|i took|took) (?:my )?(.+)$""")
    private val medicine = rx("""^(add|remove) medicine (.+)$""")
    private val owes = rx("""^(.+?) owes me (\d+)(?: rupees)?$""")
    private val iOwe = rx("""^i owe (.+?) (\d+)(?: rupees)?$""")
    private val settle = rx("""^settle (?:up )?(?:with )?(.+)$""")
    private val budget = rx("""^set (?:monthly )?budget (?:to )?(\d+)(?: rupees)?$""")
    private val attend = rx("""^batch (.+?) present (\d+) (?:of|out of) (\d+)$""")
    private val focus = rx("""^(?:start )?focus(?: session| timer)?(?: (?:for )?(\d{1,3}) (?:minutes?|mins?))?$""")
    private val bmi = rx("""^bmi (\d+(?:\.\d+)?) ?(?:kg|kilos) (\d+(?:\.\d+)?) ?cm$""")
    private val age = rx("""^(?:my )?age (?:for|if born on) (.+?) (\d{4})$""")

    fun handle(c: Context, raw: String): String? {
        val t = raw.trim().lowercase().trimEnd('.', '!', '?')
        val p = c.getSharedPreferences("life", 0)
        val today = LocalDate.now()
        fun set(k: String) = p.getStringSet(k, emptySet()).orEmpty().toSet()
        fun save(k: String, v: Set<String>) = p.edit().putStringSet(k, v).apply()
        fun doneOn(name: String, d: LocalDate) = name in set("done_$d")
        fun streak(name: String): Int {
            var d = if (doneOn(name, today)) today else today.minusDays(1)
            var n = 0
            while (doneOn(name, d)) { n++; d = d.minusDays(1) }
            return n
        }
        fun habits() = set("habits").sorted().joinToString("\n") {
            "$it: ${if (doneOn(it, today)) "done" else "pending"}, ${streak(it)} day streak"
        }.ifBlank { "No habits yet. Say: add habit exercise." }
        fun medicines() = set("meds").sorted().joinToString("\n") {
            "$it: ${if (doneOn(it, today)) "taken" else "not taken"}"
        }.ifBlank { "No medicines added." }
        fun dues() = p.all.filterKeys { it.startsWith("due:") }.entries.joinToString("\n") {
            val v = it.value as Long
            val who = it.key.removePrefix("due:")
            if (v > 0) "$who owes you $v" else "You owe $who ${-v}"
        }.ifBlank { "No pending money." }
        fun budgetLeft(): String {
            val limit = p.getLong("budget", 0)
            if (limit == 0L) return "No budget set. Say: set budget 20000."
            val spent = c.getSharedPreferences("extra_commands", 0).getString("expense", "").orEmpty().lines()
                .filter { it.startsWith(today.toString().take(7)) }
                .sumOf { it.split("|").getOrNull(1)?.toDoubleOrNull() ?: 0.0 }
            val left = limit - spent
            if (left < 0) return "Over budget by ${(-left).toLong()} rupees."
            val days = today.lengthOfMonth() - today.dayOfMonth + 1
            return "${left.toLong()} rupees left, about ${(left / days).toLong()} a day."
        }

        habitEdit.find(t)?.let {
            val (act, name) = it.destructured
            save("habits", if (act == "add") set("habits") + name else set("habits") - name)
            return if (act == "add") "Habit added: $name." else "Habit removed."
        }
        medicine.find(t)?.let {
            val (act, name) = it.destructured
            save("meds", if (act == "add") set("meds") + name else set("meds") - name)
            return if (act == "add") "Medicine added: $name." else "Medicine removed."
        }
        done.find(t)?.let {
            val name = it.groupValues[1]
            // Unknown names fall through to the other commands.
            if (name in set("habits") || name in set("meds")) {
                save("done_$today", set("done_$today") + name)
                return "Marked $name for today."
            }
        }
        if (t == "my habits") return habits()
        if (t == "my medicines" || t == "medicine status") return medicines()
        fun money(who: String, amount: Long): String {
            val v = p.getLong("due:$who", 0) + amount
            if (v == 0L) p.edit().remove("due:$who").apply() else p.edit().putLong("due:$who", v).apply()
            return "Noted. " + if (v > 0) "$who owes you $v." else if (v < 0) "You owe $who ${-v}." else "All clear with $who."
        }
        owes.find(t)?.let { m -> m.groupValues[2].toLongOrNull()?.let { return money(m.groupValues[1], it) } }
        iOwe.find(t)?.let { m -> m.groupValues[2].toLongOrNull()?.let { return money(m.groupValues[1], -it) } }
        settle.find(t)?.let {
            val who = it.groupValues[1]
            if (p.contains("due:$who")) { p.edit().remove("due:$who").apply(); return "Settled with $who." }
        }
        if (t == "who owes me" || t == "my dues") return dues()
        budget.find(t)?.let { m ->
            m.groupValues[1].toLongOrNull()?.let { p.edit().putLong("budget", it).apply(); return "Monthly budget set to $it rupees." }
        }
        if (t == "budget left" || t == "check budget") return budgetLeft()
        attend.find(t)?.let {
            val (batch, present, total) = it.destructured
            val pr = present.toIntOrNull(); val all = total.toIntOrNull()
            if (pr == null || all == null || all == 0 || pr > all) return "Please check those numbers."
            save("attendance", set("attendance").filterNot { r -> r.startsWith("$today|$batch|") }.toSet() + "$today|$batch|$present/$total")
            return "Attendance saved for $batch."
        }
        if (t == "attendance report" || t == "share attendance report") {
            val text = set("attendance").sortedDescending().take(30)
                .joinToString("\n") { it.replace("|", "  ") }.ifBlank { "No attendance saved." }
            if (t.startsWith("share")) runCatching {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                c.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return text
        }
        focus.find(t)?.let {
            val min = it.groupValues[1].toIntOrNull() ?: 25
            if (min == 0) return "Choose at least one minute."
            val timer = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, min * 60)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Focus").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (runCatching { c.startActivity(timer) }.isSuccess) "Focus for $min minutes. Timer started."
            else "I could not start the timer."
        }
        bmi.find(t)?.let {
            val (kg, cm) = it.destructured
            val m = cm.toDouble() / 100
            if (m <= 0) return "Please check the height."
            return "BMI is ${"%.1f".format(Locale.US, kg.toDouble() / (m * m))}."
        }
        age.find(t)?.let {
            val day = DailyTools.date(it.groupValues[1]) ?: return null
            val a = Period.between(day.atYear(it.groupValues[2].toInt()), today)
            return if (a.isNegative) "That date is in the future." else "${a.years} years, ${a.months} months, ${a.days} days."
        }
        if (t == "my day summary") return "Habits:\n${habits()}\nMedicines:\n${medicines()}\nMoney:\n${dues()}\nBudget: ${budgetLeft()}"
        return null
    }
}

// --- Merged from VoiceCalculator.kt ---
/** Calculates spoken or typed maths. Returns null when the text is not a calculation. */
object VoiceCalculator {
    private val words = listOf(
        "square root of" to "√", "square root" to "√", "multiplied by" to "*", "multiply by" to "*",
        "divided by" to "/", "to the power of" to "^", "to the power" to "^", "power" to "^",
        "open bracket" to "(", "close bracket" to ")", "percentage" to "%", "percent of" to "%*", "percent" to "%",
        "squared" to "^2", "cubed" to "^3", "plus" to "+", "minus" to "-", "times" to "*", "into" to "*",
        "over" to "/", "modulo" to "m", "mod" to "m", "point" to ".", "pi" to "3.14159265358979",
        "sin" to "S", "cos" to "C", "tan" to "T", "log" to "L"
    )

    fun reply(text: String): String? {
        var e = text.lowercase().trim().removeSuffix("?").removeSuffix("=")
            .replace(Regex("""^(calculate|what is|what's|how much is)\s+"""), "")
            .replace(Regex("""(?<=\d),(?=\d)"""), "")
        for ((word, unit) in listOf("thousand" to "1000", "lakhs?" to "100000", "crores?" to "10000000"))
            e = e.replace(Regex("""(\d+(?:\.\d+)?)\s*$word\b"""), "($1*$unit)")
        for ((word, symbol) in words) e = e.replace(Regex("""(?<![a-z])$word(?![a-z])"""), symbol)
        e = e.replace(Regex("""(?<=[\d)])\s*[x×]\s*(?=[\d(√])"""), "*").replace("×", "*").replace("÷", "/")
            .replace("−", "-").replace(Regex("""\s*\.\s*(?=\d)"""), ".").replace(" ", "")
        // Anything left over, or no operator at all, means this is not a sum.
        if (!e.matches(Regex("""[0-9.+\-*/^%()√mSCTL]+""")) || !e.any { it in "+-*/^%√mSCTL" }) return null
        val value = runCatching { Parser(e).run() }.getOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return "That cannot be calculated."
        return "Answer: " + BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    private class Parser(private val s: String) {
        private var i = 0
        private var percent = false
        private fun eat(c: Char): Boolean = (i < s.length && s[i] == c).also { if (it) i++ }

        fun run(): Double = sum().also { require(i == s.length) }

        private fun sum(): Double {
            var v = product()
            while (true) {
                val sign = if (eat('+')) 1 else if (eat('-')) -1 else return v
                val next = product()
                // "200 + 10%" means add 10 percent of 200
                v += sign * (if (percent) v * next else next)
                percent = false
            }
        }

        private fun product(): Double {
            var v = signed()
            while (true) {
                if (eat('*')) { v *= signed(); percent = false }
                else if (eat('/')) { v /= signed(); percent = false }
                else if (eat('m')) { v %= signed(); percent = false }
                else return v
            }
        }

        private fun signed(): Double {
            if (eat('-')) return -signed()
            var v = primary()
            percent = eat('%')
            if (percent) v /= 100
            if (eat('^')) v = v.pow(signed())
            return v
        }

        private fun primary(): Double {
            if (eat('(')) return sum().also { require(eat(')')); percent = false }
            if (eat('√')) return sqrt(signed())
            if (eat('S')) return sin(Math.toRadians(signed()))
            if (eat('C')) return cos(Math.toRadians(signed()))
            if (eat('T')) return tan(Math.toRadians(signed()))
            if (eat('L')) return log10(signed())
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return s.substring(start, i).toDouble()
        }
    }
}


// --- v18: "listen to me only" -------------------------------------------------------------------------------------------
/**
 * While the speech recognizer is open, nothing but the owner's voice may reach it. A song, a video or a reel is stopped for
 * those few seconds (and brought back afterwards: [VegaMediaNotificationListener.pausedByVega] drives that), and with
 * Bluetooth earbuds the earbud microphone (right at the mouth, music is inside the ear) is used instead of the room.
 * "next", "previous", "pause" etc. still work: they find the paused player and start it again after skipping.
 */
object ListenIsolation {
    @Volatile private var pausedAt = 0L

    /** Call right before the recognizer opens. Safe to call when nothing plays. */
    fun begin(c: Context) {
        runCatching {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (!am.isMusicActive) return
            // Remember first: even if the pause below fails, the music is restored when she is done.
            VegaMediaNotificationListener.pausedByVega = true
            pausedAt = SystemClock.elapsedRealtime()
            VegaMediaNotificationListener.dispatchMediaAction(c, "pause")
            if (Build.VERSION.SDK_INT >= 31 && SelfSoundGuard.outputIsPrivate(c)) {
                val ear = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == 26 /* BLE headset */
                }
                if (ear != null) am.setCommunicationDevice(ear)
            }
        }
    }
}

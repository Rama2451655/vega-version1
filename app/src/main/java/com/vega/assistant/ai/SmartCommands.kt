package com.vega.assistant.ai

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * v15 "Smart pack": every feature here is pure Kotlin (no Android imports), works fully
 * offline and is covered by SmartCommandsTest. The ViewModel only performs the side effects.
 */
sealed class SmartIntent {
    /** Real reminder at an absolute time (fires through AlarmManager, even if the app is closed). */
    data class Reminder(val task: String, val at: LocalDateTime) : SmartIntent()
    data class Percent(val percent: Double, val base: Double, val mode: PercentMode, val label: String) : SmartIntent()
    data class Emi(val principal: Double, val annualRatePct: Double, val months: Int) : SmartIntent()
    data class DaysUntil(val target: LocalDate, val label: String) : SmartIntent()
    data class ReadList(val listType: String) : SmartIntent()
    data class ClearList(val listType: String) : SmartIntent()
    data class Navigate(val destination: String, val mode: String) : SmartIntent()
    data class SendSms(val contact: String, val message: String) : SmartIntent()
    object RepeatLast : SmartIntent()
    data class SpeechSpeed(val change: String) : SmartIntent() // "faster" | "slower" | "normal"
    data class Routine(val name: String) : SmartIntent()         // "morning" | "night"
    data class RingerMode(val mode: String) : SmartIntent()      // "dnd_on" | "dnd_off" | "silent" | "vibrate" | "normal"
    data class RingVolume(val spec: String) : SmartIntent()       // "max" | "min" | "half" | "up" | "down" | "70"
    object ReadNotifications : SmartIntent()
    object Help : SmartIntent()
}

enum class PercentMode { OF, ADD, SUBTRACT }

object SmartCommandParser {

    private val leadWake = Regex("""^(?:hey|ok|okay|hi)?\s*(?:vega|vegaa|veega|vaega|vegha|vaga|vaaga|veiga|vegah|vagha|wega|veaga|vigga)[,:\s]+""")

    fun parse(raw: String, now: LocalDateTime = LocalDateTime.now()): SmartIntent? {
        val text = raw.trim().trimEnd('.', '!', '?').trim()
        val lower = text.lowercase().replace(leadWake, "").replace(Regex("\\s+"), " ").trim()
        if (lower.isEmpty()) return null

        parseHelp(lower)?.let { return it }
        parseRepeat(lower)?.let { return it }
        parseSpeed(lower)?.let { return it }
        parseRoutine(lower)?.let { return it }
        parseRinger(lower)?.let { return it }
        parseNotifications(lower)?.let { return it }
        parseReminder(lower, now)?.let { return it }
        parseEmi(lower)?.let { return it }
        parsePercent(lower)?.let { return it }
        parseDaysUntil(lower, now.toLocalDate())?.let { return it }
        parseLists(lower)?.let { return it }
        parseNavigate(lower)?.let { return it }
        parseSms(lower)?.let { return it }
        return null
    }

    // ---------- help / repeat / speed ----------

    private fun parseHelp(l: String): SmartIntent? =
        if (l in setOf("help", "help me", "what can you do", "what all can you do", "what are your features",
                "show commands", "list commands", "what can i say", "what should i say")) SmartIntent.Help else null

    private fun parseRepeat(l: String): SmartIntent? =
        if (l in setOf("repeat", "repeat that", "repeat it", "say that again", "say it again", "come again",
                "what did you say", "pardon", "sorry what", "once more", "repeat please")) SmartIntent.RepeatLast else null

    private fun parseSpeed(l: String): SmartIntent? {
        if (!Regex("""\b(speak|talk|say|read)\b""").containsMatchIn(l) && !l.startsWith("slower") && !l.startsWith("faster")) return null
        return when {
            Regex("""\b(slower|slowly|slow down|more slowly)\b""").containsMatchIn(l) || l == "slower" -> SmartIntent.SpeechSpeed("slower")
            Regex("""\b(faster|quickly|speed up|more quickly|fast)\b""").containsMatchIn(l) || l == "faster" -> SmartIntent.SpeechSpeed("faster")
            Regex("""\b(normal|normally|normal speed|regular speed)\b""").containsMatchIn(l) -> SmartIntent.SpeechSpeed("normal")
            else -> null
        }
    }

    // ---------- routines & phone modes ----------

    private fun parseRoutine(l: String): SmartIntent? = when (l) {
        "good morning vega", "start my day", "morning briefing", "daily briefing", "brief me", "my briefing",
        "good morning routine", "morning routine", "what's my day", "what is my day", "how is my day" -> SmartIntent.Routine("morning")
        "good night", "goodnight", "good night vega", "night mode", "night routine", "bedtime", "i'm going to sleep",
        "i am going to sleep", "going to sleep" -> SmartIntent.Routine("night")
        else -> null
    }

    private fun parseRinger(l: String): SmartIntent? {
        val dnd = Regex("""\b(do not disturb|don't disturb|dnd)\b""").containsMatchIn(l)
        if (dnd) {
            return if (Regex("""\b(off|disable|stop|turn off|deactivate)\b""").containsMatchIn(l)) SmartIntent.RingerMode("dnd_off")
            else SmartIntent.RingerMode("dnd_on")
        }
        val t = l.replace(Regex("""[.,!?]"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (t.isEmpty() || t.split(" ").size > 9) return null

        // ring volume ("ring volume 70", "set ringtone volume to max", "increase ringer volume")
        Regex("""^(?:set |make |change |put )?(?:the |my )?ring(?:er|tone)? volume(?: to| at)?\s*(.*)$""").find(t)?.let { m ->
            val spec = m.groupValues[1].replace("percent", "").replace("%", "").trim()
            return SmartIntent.RingVolume(spec.ifBlank { "up" })
        }
        Regex("""^(increase|raise|turn up|lower|decrease|reduce|turn down)\s+(?:the |my )?ring(?:er|tone)?(?: volume)?$""").find(t)?.let { m ->
            return SmartIntent.RingVolume(if (m.groupValues[1] in setOf("increase", "raise", "turn up")) "up" else "down")
        }
        if (t.contains("volume")) return null

        // which mode am I in?
        if (Regex("""^(?:what(?:'s| is)?|which|check)\b.*\b(?:mode|ringer)\b.*$|^am i on (?:silent|vibrate)$""").matches(t) &&
            Regex("""\b(?:phone|ringer|sound|ring|my)\b""").containsMatchIn(t)) return SmartIntent.RingerMode("status")

        // back to ring: "ring mode", "normal mode", "turn off silent", "unsilence", "turn on the ringer"
        val toNormal = Regex(
            """^(?:please )?(?:(?:put|set|switch|turn|make|keep|go)\s+(?:(?:the|my)\s+)?(?:phone\s+|mobile\s+|it\s+)?(?:on |to |in |back to )?(?:the )?)?(?:ring(?:er|tone)?|normal|general|sound|loud)(?: mode| on)?(?: please)?$"""
        )
        if (toNormal.matches(t) ||
            Regex("""\b(?:turn off|disable|stop|switch off|remove|cancel)\s+(?:the |my )?(?:silent|vibrat\w*|silence)(?: mode)?\b|\b(?:silent|vibrat\w*)(?: mode)? off\b|\bunsilence\b|\bunmute (?:the |my )?(?:phone|ringer|ringtone)\b""").containsMatchIn(t) ||
            Regex("""^(?:turn on|enable|switch on)\s+(?:the |my )?ring(?:er|tone)?(?: mode)?$""").matches(t)
        ) return SmartIntent.RingerMode("normal")

        // vibrate
        if (Regex("""^(?:please )?(?:(?:put|set|switch|turn|make|keep|go|enable)\s+(?:(?:the|my)\s+)?(?:phone\s+|mobile\s+|it\s+)?(?:on |to |in )?(?:the )?)?vibrat(?:e|ion)(?: only)?(?: mode)?(?: on)?(?: please)?$""").matches(t))
            return SmartIntent.RingerMode("vibrate")

        // silent
        if (Regex("""^(?:please )?(?:(?:put|set|switch|turn|make|keep|go|enable)\s+(?:(?:the|my)\s+)?(?:phone\s+|mobile\s+|it\s+)?(?:on |to |in )?(?:the )?)?(?:silent|silence)(?: mode)?(?: on)?(?: please)?$""").matches(t) ||
            Regex("""^(?:silence|mute|quiet)\s+(?:the |my )?(?:phone|mobile|ringer|ringtone)$""").matches(t))
            return SmartIntent.RingerMode("silent")
        return null
    }

    private fun parseNotifications(l: String): SmartIntent? {
        val hit = Regex("""^(?:read|tell me|check|what are)\s+(?:out\s+)?(?:my\s+|the\s+)?(?:new\s+|latest\s+|recent\s+)?(?:notifications|messages|notification)""").containsMatchIn(l) ||
            l in setOf("any new messages", "any messages", "any notifications", "who messaged me", "who texted me",
                "did anyone message me", "what did i miss", "read notifications")
        return if (hit) SmartIntent.ReadNotifications else null
    }

    // ---------- reminders with natural time ----------

    private val unitRx = """(seconds?|secs?|minutes?|mins?|hours?|hrs?|days?)"""
    private val numWords = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30,
        "forty" to 40, "forty five" to 45, "half an" to -30
    )

    private fun parseReminder(l: String, now: LocalDateTime): SmartIntent? {
        if (!l.startsWith("remind me") && !Regex("""^(?:in|at|tomorrow)\b.*\bremind me\b""").containsMatchIn(l) &&
            !l.startsWith("set a reminder") && !l.startsWith("set reminder") && !l.startsWith("create a reminder")) return null

        var body = l
            .replace(Regex("""^(?:set|create)\s+(?:a\s+)?reminder\s*(?:to|for|that)?\s*"""), "")
            .replace(Regex("""\bremind me\b\s*(?:(?:to|that|about|of)\b)?\s*"""), " ")
            .replace(Regex("\\s+"), " ").trim()

        var at: LocalDateTime? = null

        // "in 10 minutes", "in 2 hours", "in half an hour", "in ten minutes"
        val rel = Regex("""\bin\s+(\d+|half an|an|a|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|forty five|forty)\s+$unitRx\b""").find(body)
        if (rel != null) {
            val qRaw = rel.groupValues[1]
            val unit = rel.groupValues[2]
            if (qRaw == "half an") {
                at = now.plusMinutes(30)
            } else {
                val q = qRaw.toLongOrNull() ?: numWords[qRaw]?.toLong() ?: 1L
                at = when {
                    unit.startsWith("s") -> now.plusSeconds(q)
                    unit.startsWith("m") -> now.plusMinutes(q)
                    unit.startsWith("h") -> now.plusHours(q)
                    else -> now.plusDays(q)
                }
            }
            body = body.removeRange(rel.range)
        }

        // "tomorrow", "tonight", "this evening", "at 5 pm", "at 17:30", "at 5:30"
        val tomorrow = Regex("""\btomorrow\b""").containsMatchIn(body)
        body = body.replace(Regex("""\btomorrow\b"""), " ")
        val clock = Regex("""\b(?:at|by)\s+(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?""").find(body)
        var time: LocalTime? = null
        if (clock != null) {
            var h = clock.groupValues[1].toInt()
            val m = clock.groupValues[2].ifBlank { "0" }.toInt()
            val mer = clock.groupValues[3].replace(".", "")
            if (h in 0..23 && m in 0..59) {
                if (mer == "pm" && h < 12) h += 12
                if (mer == "am" && h == 12) h = 0
                // "at 5" with no am/pm: pick the next upcoming 5 o'clock (5 am or 5 pm)
                if (mer.isEmpty() && h in 1..11 && !tomorrow) {
                    val cand = now.toLocalDate().atTime(h, m)
                    if (!cand.isAfter(now) && cand.plusHours(12).isAfter(now)) h += 12
                }
                time = LocalTime.of(h, m)
            }
            body = body.removeRange(clock.range)
        }
        val partOfDay = when {
            Regex("""\btonight\b""").containsMatchIn(body) -> LocalTime.of(21, 0)
            Regex("""\b(?:this )?evening\b""").containsMatchIn(body) -> LocalTime.of(18, 0)
            Regex("""\b(?:this )?afternoon\b""").containsMatchIn(body) -> LocalTime.of(14, 0)
            Regex("""\b(?:in the |this )?morning\b""").containsMatchIn(body) -> LocalTime.of(9, 0)
            else -> null
        }
        if (partOfDay != null) body = body.replace(Regex("""\b(?:tonight|(?:this )?evening|(?:this )?afternoon|(?:in the |this )?morning)\b"""), " ")

        if (at == null && (time != null || tomorrow || partOfDay != null)) {
            val t = time ?: partOfDay ?: LocalTime.of(9, 0)
            var cand = now.toLocalDate().atTime(t)
            if (tomorrow) cand = cand.plusDays(1) else if (!cand.isAfter(now)) cand = cand.plusDays(1)
            at = cand
        }
        if (at == null) at = now.plusMinutes(10)

        val task = body.replace(Regex("""^\s*(?:to|that|about)\s+"""), "")
            .replace(Regex("""\s+(?:to|at|by|on)\s*$"""), "")
            .replace(Regex("\\s+"), " ").trim()
        return SmartIntent.Reminder(task.ifBlank { "your reminder" }, at)
    }

    // ---------- money maths ----------

    /** "5 lakh", "2.5 lakhs", "1 crore", "50k", "50 thousand", "₹ 2,40,000", "rs 1200". */
    fun parseAmount(raw: String): Double? {
        val m = Regex("""(?:rs\.?|inr|₹)?\s*(\d[\d,]*(?:\.\d+)?)\s*(lakhs?|lacs?|l|crores?|cr|thousand|k)?\b""").find(raw.trim()) ?: return null
        val n = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val mult = when (m.groupValues[2]) {
            "lakh", "lakhs", "lac", "lacs", "l" -> 100_000.0
            "crore", "crores", "cr" -> 10_000_000.0
            "thousand", "k" -> 1_000.0
            else -> 1.0
        }
        return n * mult
    }

    private val amt = """(?:rs\.?\s*|inr\s*|₹\s*)?\d[\d,]*(?:\.\d+)?\s*(?:lakhs?|lacs?|crores?|cr|thousand|k)?"""
    private val pct = """(\d+(?:\.\d+)?)\s*(?:%|percent|per cent)"""

    private fun parseEmi(l: String): SmartIntent? {
        if (!Regex("""\bemi\b|\bloan\b|\binstall?ment\b""").containsMatchIn(l)) return null
        val p = Regex("""(?:for|of|on)\s+($amt)""").find(l)?.groupValues?.get(1) ?: return null
        val principal = parseAmount(p) ?: return null
        val rate = Regex("""(?:at|@|interest|rate)\s*(?:of\s*)?(\d+(?:\.\d+)?)\s*(?:%|percent|per cent)?""").find(l)
            ?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val tenure = Regex("""(?:for|over|tenure)\s+(\d+(?:\.\d+)?)\s*(years?|yrs?|months?)\b""").findAll(l).lastOrNull() ?: return null
        val n = tenure.groupValues[1].toDouble()
        val months = if (tenure.groupValues[2].startsWith("m")) n.roundToLong().toInt() else (n * 12).roundToLong().toInt()
        if (months <= 0 || principal <= 0) return null
        return SmartIntent.Emi(principal, rate, months)
    }

    private fun parsePercent(l: String): SmartIntent? {
        Regex("""$pct\s+(gst|tax|tip|vat|service charge)\s+(?:on|for|to)\s+($amt)""").find(l)?.let {
            return SmartIntent.Percent(it.groupValues[1].toDouble(), parseAmount(it.groupValues[3]) ?: return null, PercentMode.ADD, it.groupValues[2].uppercaseIfTax())
        }
        Regex("""add\s+$pct\s+(gst|tax|tip|vat)?\s*(?:on|to)\s+($amt)""").find(l)?.let {
            return SmartIntent.Percent(it.groupValues[1].toDouble(), parseAmount(it.groupValues[3]) ?: return null, PercentMode.ADD, it.groupValues[2].ifBlank { "extra" }.uppercaseIfTax())
        }
        Regex("""$pct\s+(?:off|discount)\s+(?:on\s+)?($amt)""").find(l)?.let {
            return SmartIntent.Percent(it.groupValues[1].toDouble(), parseAmount(it.groupValues[2]) ?: return null, PercentMode.SUBTRACT, "discount")
        }
        Regex("""$pct\s+of\s+($amt)""").find(l)?.let {
            return SmartIntent.Percent(it.groupValues[1].toDouble(), parseAmount(it.groupValues[2]) ?: return null, PercentMode.OF, "")
        }
        return null
    }

    private fun String.uppercaseIfTax() = if (this in setOf("gst", "vat")) uppercase() else this

    // ---------- countdowns ----------

    private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august",
        "september", "october", "november", "december")

    private fun monthIndex(w: String): Int? {
        val i = months.indexOfFirst { it == w || (w.length >= 3 && it.startsWith(w)) }
        return if (i >= 0) i + 1 else null
    }

    private fun parseDaysUntil(l: String, today: LocalDate): SmartIntent? {
        val m = Regex("""^(?:how many )?days?\s+(?:left\s+)?(?:until|till|to|for|before)\s+(.+)$""").find(l)
            ?: Regex("""^how (?:long|far) (?:is it )?(?:until|till|to)\s+(.+)$""").find(l)
            ?: return null
        val what = m.groupValues[1].replace(Regex("""^(?:the\s+)?"""), "").trim()
        fun next(month: Int, day: Int): LocalDate? = runCatching {
            val d = LocalDate.of(today.year, month, day)
            if (d.isBefore(today)) d.plusYears(1) else d
        }.getOrNull()
        val target: Pair<LocalDate, String>? = when {
            what.startsWith("christmas") -> next(12, 25)?.let { it to "Christmas" }
            what.startsWith("new year") -> LocalDate.of(today.year + 1, 1, 1) to "New Year"
            what.startsWith("republic day") -> next(1, 26)?.let { it to "Republic Day" }
            what.startsWith("independence day") -> next(8, 15)?.let { it to "Independence Day" }
            what.startsWith("valentine") -> next(2, 14)?.let { it to "Valentine's Day" }
            what.startsWith("weekend") || what.startsWith("saturday") -> {
                var d = today.plusDays(1); while (d.dayOfWeek.value != 6) d = d.plusDays(1); d to "Saturday"
            }
            else -> {
                val a = Regex("""^(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([a-z]+)""").find(what)
                val b = Regex("""^([a-z]+)\s+(\d{1,2})(?:st|nd|rd|th)?""").find(what)
                when {
                    a != null -> monthIndex(a.groupValues[2])?.let { mi -> next(mi, a.groupValues[1].toInt())?.let { it to "${a.groupValues[1]} ${months[mi - 1].replaceFirstChar(Char::uppercase)}" } }
                    b != null -> monthIndex(b.groupValues[1])?.let { mi -> next(mi, b.groupValues[2].toInt())?.let { it to "${months[mi - 1].replaceFirstChar(Char::uppercase)} ${b.groupValues[2]}" } }
                    else -> null
                }
            }
        }
        return target?.let { SmartIntent.DaysUntil(it.first, it.second) }
    }

    // ---------- lists ----------

    private fun listType(w: String): String? = when {
        w.startsWith("shopping") || w.startsWith("grocery") || w.startsWith("groceries") -> "shopping"
        w.startsWith("note") -> "note"
        w.startsWith("reminder") -> "reminder"
        else -> null
    }

    private fun parseLists(l: String): SmartIntent? {
        Regex("""^(?:clear|delete|empty|erase|remove all from)\s+(?:all\s+)?(?:my\s+|the\s+)?(shopping list|grocery list|groceries|notes|reminders)$""").find(l)?.let {
            return listType(it.groupValues[1])?.let { t -> SmartIntent.ClearList(t) }
        }
        Regex("""^(?:read|show|tell me|what(?:'s| is| are)(?: on| in)?)\s+(?:out\s+)?(?:my\s+|the\s+)?(shopping list|grocery list|groceries|notes|reminders)$""").find(l)?.let {
            return listType(it.groupValues[1])?.let { t -> SmartIntent.ReadList(t) }
        }
        if (l in setOf("what do i need to buy", "what should i buy", "what to buy")) return SmartIntent.ReadList("shopping")
        return null
    }

    // ---------- navigation & sms ----------

    private fun parseNavigate(l: String): SmartIntent? {
        val m = Regex("""^(?:navigate|directions|direction|route|take me|drive me|guide me|show (?:me )?(?:the )?(?:way|route|directions))\s+(?:to\s+|for\s+)?(.+)$""").find(l)
            ?: Regex("""^how (?:do i|can i|to) (?:get|go|reach) to\s+(.+)$""").find(l)
            ?: return null
        var dest = m.groupValues[1].trim()
        if (dest in setOf("home", "back") && l.startsWith("take me")) return null // "take me home" stays handled by Navigation parser if any
        var mode = "d"
        Regex("""\s+(?:by|on|via)\s+(walk|walking|foot|bike|two wheeler|scooter|motorcycle|car|driving|cycle|bicycle)$""").find(dest)?.let {
            mode = when (it.groupValues[1]) {
                "walk", "walking", "foot" -> "w"
                "bike", "two wheeler", "scooter", "motorcycle" -> "l"
                "cycle", "bicycle" -> "b"
                else -> "d"
            }
            dest = dest.removeRange(it.range).trim()
        }
        if (dest.endsWith(" walking")) { mode = "w"; dest = dest.removeSuffix(" walking").trim() }
        return if (dest.isBlank()) null else SmartIntent.Navigate(dest, mode)
    }

    private fun parseSms(l: String): SmartIntent? {
        val m = Regex("""^(?:send\s+(?:an?\s+)?(?:sms|text|message)\s+to|sms|text|message)\s+(.+?)\s+(?:saying|that|with message|message)\s+(.+)$""").find(l)
            ?: return null
        val who = m.groupValues[1].trim()
        if (who.isBlank() || who.contains("whatsapp")) return null
        return SmartIntent.SendSms(who, m.groupValues[2].trim().replaceFirstChar(Char::uppercase))
    }
}

/** Pure calculators / formatters used to build the spoken replies. */
object SmartTools {

    /** Indian digit grouping: 1234567.5 -> "12,34,567.50" (paise only when non-zero). */
    fun inr(x: Double): String {
        val neg = x < 0
        val totalPaise = kotlin.math.abs(x * 100).roundToLong()
        val rupees = totalPaise / 100
        val paise = totalPaise % 100
        val s = rupees.toString()
        val grouped = if (s.length <= 3) s else {
            val head = s.dropLast(3)
            val tail = s.takeLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + tail
        }
        val out = if (paise == 0L) grouped else "$grouped.${paise.toString().padStart(2, '0')}"
        return (if (neg) "-" else "") + "₹" + out
    }

    fun emi(principal: Double, annualRatePct: Double, months: Int): Double {
        if (annualRatePct <= 0.0) return principal / months
        val r = annualRatePct / 12.0 / 100.0
        val f = (1 + r).pow(months)
        return principal * r * f / (f - 1)
    }

    fun emiReply(i: SmartIntent.Emi): String {
        val e = emi(i.principal, i.annualRatePct, i.months)
        val total = e * i.months
        val interest = total - i.principal
        val years = if (i.months % 12 == 0) "${i.months / 12} years" else "${i.months} months"
        return "EMI for ${inr(i.principal)} at ${trim(i.annualRatePct)}% for $years is ${inr(roundRupee(e))} a month. " +
            "Total interest ${inr(roundRupee(interest))}, total payable ${inr(roundRupee(total))}."
    }

    fun percentReply(i: SmartIntent.Percent): String {
        val part = i.base * i.percent / 100.0
        return when (i.mode) {
            PercentMode.OF -> "${trim(i.percent)}% of ${inr(i.base)} is ${inr(part)}."
            PercentMode.ADD -> "${trim(i.percent)}% ${i.label} on ${inr(i.base)} is ${inr(part)}. Total ${inr(i.base + part)}."
            PercentMode.SUBTRACT -> "${trim(i.percent)}% off ${inr(i.base)} saves ${inr(part)}. You pay ${inr(i.base - part)}."
        }
    }

    fun daysUntilReply(i: SmartIntent.DaysUntil, today: LocalDate = LocalDate.now()): String {
        val d = ChronoUnit.DAYS.between(today, i.target)
        return when (d) {
            0L -> "${i.label} is today!"
            1L -> "${i.label} is tomorrow."
            else -> "$d days until ${i.label}."
        }
    }

    /** "5:30 PM today", "9:00 AM tomorrow", "in 10 minutes" — short spoken form. */
    fun whenSpoken(at: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): String {
        val mins = ChronoUnit.MINUTES.between(now, at)
        if (mins in 0..59 && at.toLocalDate() == now.toLocalDate()) {
            return if (mins <= 1) "in a minute" else "in $mins minutes"
        }
        val h12 = if (at.hour % 12 == 0) 12 else at.hour % 12
        val clock = "$h12:${at.minute.toString().padStart(2, '0')} ${if (at.hour < 12) "AM" else "PM"}"
        val day = when (ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate())) {
            0L -> "today"
            1L -> "tomorrow"
            else -> "on ${at.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase)}, ${at.dayOfMonth} ${at.month.name.lowercase().replaceFirstChar(Char::uppercase)}"
        }
        return "at $clock $day"
    }

    fun toEpochMillis(t: LocalDateTime): Long = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun listReply(type: String, items: List<String>): String {
        val name = when (type) { "shopping" -> "shopping list"; "note" -> "notes"; else -> "reminders" }
        if (items.isEmpty()) return "Your $name is empty."
        val shown = items.take(8)
        val more = if (items.size > shown.size) ", and ${items.size - shown.size} more" else ""
        return "You have ${items.size} in your $name: ${shown.joinToString(", ")}$more."
    }

    fun nextSpeechRate(current: Float, change: String): Float = when (change) {
        "slower" -> (current - 0.15f).coerceAtLeast(0.6f)
        "faster" -> (current + 0.15f).coerceAtMost(1.8f)
        else -> 1.0f
    }

    const val HELP_TEXT = "I can do a lot offline. Try: remind me to call Mom at 6 pm, read my shopping list, " +
        "navigate to Hanamkonda bus stand, text Ravi saying I'm on my way, EMI for 5 lakh at 9 percent for 5 years, " +
        "18 percent GST on 5000, days until Christmas, read my notifications, do not disturb on, good morning briefing, " +
        "speak slower, repeat that. Plus calls, WhatsApp, music, flashlight, volume, alarms and screenshots. The Guide tab lists everything."

    private fun roundRupee(x: Double) = kotlin.math.round(x)
    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
}

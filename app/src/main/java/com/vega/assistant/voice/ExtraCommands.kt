package com.vega.assistant.voice

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** SOS message, expense tracker and work log. Everything is stored on the phone. */
object ExtraCommands {
    private const val PREFS = "extra_commands"
    private val I = RegexOption.IGNORE_CASE
    private val SOS = Regex("""^(sos|send sos|help me|emergency)[.!]?$""", I)
    private val SET_SOS = Regex("""^set (?:sos|emergency) (?:number|contact)(?: to)? ([+\d][\d\s-]{5,})[.]?$""", I)
    private val ADD = Regex("""^(?:add expense|spent|i spent)\s+(?:rs\.?|rupees|₹)?\s*([\d,]+(?:\.\d+)?)\s*(?:rs\.?|rupees)?\s*(?:(?:for|on)\s+)?(.*)$""", I)
    private val TOTAL = Regex("""^(?:show |share )?(?:my )?expenses?(?: (today|this month))?$""", I)
    private val LOG = Regex("""^(?:log work|work log|add work)\s+(.+)$""", I)
    private val SHOW_LOG = Regex("""^(show|share) (?:my )?(?:work log|work report)$""", I)
    private val CHECK = Regex("""^check (in|out)$""", I)
    private val UNDO = Regex("""^delete last (expense|work log)$""", I)

    fun isSos(text: String) = SOS.matches(text.trim())

    private fun now(pattern: String) = SimpleDateFormat(pattern, Locale.US).format(Date())
    private fun read(c: Context, key: String) =
        c.getSharedPreferences(PREFS, 0).getString(key, "").orEmpty().lines().filter { it.isNotBlank() }
    private fun write(c: Context, key: String, rows: List<String>) =
        c.getSharedPreferences(PREFS, 0).edit().putString(key, rows.joinToString("\n")).apply()

    private fun open(c: Context, intent: Intent): Boolean =
        runCatching { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    private fun share(c: Context, text: String) = open(c, Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share"))

    /** Returns the spoken reply, or null when the text is not one of these commands. */
    fun handle(c: Context, raw: String): String? {
        val t = raw.trim().trimEnd('.', '!', '?')
        SET_SOS.find(t)?.let {
            write(c, "sos", listOf(it.groupValues[1].filter { ch -> ch.isDigit() || ch == '+' }))
            return "Emergency number saved."
        }
        if (isSos(t)) {
            val number = read(c, "sos").firstOrNull()
                ?: return "No emergency number yet. Say: set emergency number, then the number."
            val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number"))
                .putExtra("sms_body", "SOS! I need help. Please call me. Sent ${now("d MMM, h:mm a")}.")
            return if (open(c, sms)) "SOS message is ready. Tap send now." else "I could not open messages. Call for help directly."
        }
        ADD.find(t)?.let {
            val amount = it.groupValues[1].replace(",", "")
            val what = it.groupValues[2].ifBlank { "other" }
            write(c, "expense", read(c, "expense") + "${now("yyyy-MM-dd")}|$amount|$what")
            return "Added $amount rupees for $what."
        }
        TOTAL.find(t)?.let { m ->
            val month = m.groupValues[1].equals("this month", true)
            val prefix = now(if (month) "yyyy-MM" else "yyyy-MM-dd")
            val rows = read(c, "expense").filter { it.startsWith(prefix) }.map { it.split("|", limit = 3) }
            val total = "%.2f".format(Locale.US, rows.sumOf { it[1].toDoubleOrNull() ?: 0.0 })
            val summary = "${if (month) "This month" else "Today"}: $total rupees in ${rows.size} entries."
            if (t.startsWith("share", true)) share(c, summary + "\n" + rows.joinToString("\n") { "${it[0]}  ${it[1]}  ${it[2]}" })
            return summary
        }
        val entry = LOG.find(t)?.groupValues?.get(1) ?: CHECK.find(t)?.let { "Checked ${it.groupValues[1].lowercase()}" }
        if (entry != null) {
            write(c, "work", read(c, "work") + "${now("d MMM, h:mm a")} - $entry")
            return "Logged: $entry."
        }
        SHOW_LOG.find(t)?.let {
            val rows = read(c, "work")
            if (rows.isEmpty()) return "Your work log is empty."
            if (it.groupValues[1].equals("share", true)) { share(c, rows.joinToString("\n")); return "Choose where to share it." }
            return rows.takeLast(5).joinToString("\n")
        }
        UNDO.find(t)?.let {
            val key = if (it.groupValues[1].equals("expense", true)) "expense" else "work"
            write(c, key, read(c, key).dropLast(1))
            return "Deleted the last entry."
        }
        // Redial the last number dialled, or call back the last missed or received call
        Regex("""^(?:call again|call (?:the )?last number|redial|dial again|call (?:him|her|them|that number) again)$""", I).matches(t).let { redial ->
            if (redial) return callFromLog(c, outgoing = true)
        }
        if (Regex("""^(?:call (?:him |her |them )?back|return (?:the |my )?(?:missed )?call)$""", I).matches(t)) return callFromLog(c, outgoing = false)
        // To-do and shopping lists
        Regex("""^add (.+) to (?:my )?(to ?do|shopping) list$""", I).find(t)?.let {
            val key = listKey(it.groupValues[2])
            write(c, key, read(c, key) + it.groupValues[1])
            return "Added ${it.groupValues[1]}."
        }
        Regex("""^(show|share|clear) (?:my )?(to ?do|shopping) list$""", I).find(t)?.let {
            val (action, name) = it.destructured
            val key = listKey(name)
            val rows = read(c, key)
            if (action.equals("clear", true)) { write(c, key, emptyList()); return "List cleared." }
            if (rows.isEmpty()) return "That list is empty."
            if (action.equals("share", true)) { share(c, rows.joinToString("\n")); return "Choose where to share it." }
            return rows.joinToString("\n")
        }
        Regex("""^(?:done with|remove) (.+) from (?:my )?(to ?do|shopping) list$""", I).find(t)?.let {
            val key = listKey(it.groupValues[2])
            val rows = read(c, key)
            val left = rows.filterNot { r -> r.equals(it.groupValues[1], true) }
            write(c, key, left)
            return if (left.size < rows.size) "Removed." else "I did not find that in the list."
        }
        // Where did I keep it
        Regex("""^i (?:kept|put|parked) (?:the |my )?(.+?) (in|at|on|inside|under) (.+)$""", I).find(t)?.let {
            val (item, prep, place) = it.destructured
            val key = item.lowercase()
            write(c, "places", read(c, "places").filterNot { r -> r.startsWith("$key|") } + "$key|$prep $place")
            return "I will remember that."
        }
        Regex("""^where (?:is|are|did i (?:keep|put|park)) (?:the |my )?(.+)$""", I).find(t)?.let {
            val key = it.groupValues[1].lowercase()
            // Unknown items fall through, so normal "where is" questions still work.
            read(c, "places").firstOrNull { r -> r.startsWith("$key|") }
                ?.let { r -> return "Your $key: ${r.substringAfter('|')}." }
        }
        // One report for the day
        if (Regex("""^(show|share) (?:my )?daily report$""", I).matches(t)) {
            val work = read(c, "work").filter { it.startsWith(now("d MMM") + ",") }
            val spent = read(c, "expense").filter { it.startsWith(now("yyyy-MM-dd")) }
                .sumOf { it.split("|")[1].toDoubleOrNull() ?: 0.0 }
            val report = "Daily report ${now("d MMM yyyy")}\nWork:\n${work.joinToString("\n").ifBlank { "No entries" }}" +
                "\nPending:\n${read(c, "todo").joinToString("\n").ifBlank { "Nothing" }}\nSpent: ${money(spent)} rupees"
            if (t.startsWith("share", true)) { share(c, report); return "Choose where to share it." }
            return report
        }
        // Quick calculations
        Regex("""^(?:add )?gst (?:of )?(\d+(?:\.\d+)?) ?(?:%|percent) (?:on|to) (\d+(?:\.\d+)?)$""", I).find(t)?.let {
            val (rate, base) = it.destructured
            val tax = base.toDouble() * rate.toDouble() / 100
            return "GST ${money(tax)}, total ${money(base.toDouble() + tax)} rupees."
        }
        Regex("""^(?:convert )?(\d+(?:\.\d+)?) (feet|foot|meters?|metres?) (?:to|in) (feet|meters?|metres?)$""", I).find(t)?.let {
            val (value, from, to) = it.destructured
            val fromFeet = from.startsWith("f", true)
            if (fromFeet != to.startsWith("f", true)) {
                val out = if (fromFeet) value.toDouble() * 0.3048 else value.toDouble() / 0.3048
                return "${money(out)} $to."
            }
        }
        // Android only lets the user flip the switch, so open the panel
        if (Regex("""^(?:turn|switch) on (?:the |my )?internet$""", I).matches(t)) {
            val action = if (android.os.Build.VERSION.SDK_INT >= 29) android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                else android.provider.Settings.ACTION_WIRELESS_SETTINGS
            return if (open(c, Intent(action))) "Tap the switch to turn on internet." else "I could not open internet settings."
        }
        // Recharge: open a payment app only. The user picks the plan and pays.
        if (Regex("""^(?:do |open )?(?:a )?(?:mobile )?recharge(?: (?:to |for )?my (?:number|mobile|phone))?$""", I).matches(t)) {
            val pay = listOf("com.phonepe.app", "net.one97.paytm", "com.google.android.apps.nbu.paisa.user")
                .firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it) }
            return if (pay != null && open(c, pay)) "Opening your payment app. Choose Mobile recharge, check the offers, then pay."
            else "I could not open a payment app."
        }
        // "jio 299 plan" searches the web for current details
        Regex("""^(?:check )?jio (?:plan |recharge )?(?:rs\.? |rupees |₹ ?)?(\d{2,4})(?: (?:rupees )?(?:plan|recharge))?$""", I).find(t)?.let {
            val price = it.groupValues[1]
            val url = Uri.parse("https://www.google.com/search?q=Jio+$price+prepaid+plan+validity+data")
            return if (open(c, Intent(Intent.ACTION_VIEW, url))) "Showing the Jio $price plan. Confirm it in MyJio before paying."
            else "I could not open the browser."
        }
        Regex("""^emi (?:for |of )?(\d+) at (\d+(?:\.\d+)?) ?(?:%|percent) for (\d+) months$""", I).find(t)?.let {
            val (p, yearly, n) = it.destructured
            val amount = p.toDouble(); val months = n.toInt(); val r = yearly.toDouble() / 1200
            if (months > 0) {
                val emi = if (r == 0.0) amount / months else amount * r / (1 - Math.pow(1 + r, -months.toDouble()))
                return "EMI is about ${money(emi)} rupees a month, total ${money(emi * months)}."
            }
        }
        Regex("""^(?:how many )?days (?:until|till|to) (\d{1,2})(?:st|nd|rd|th)? (?:of )?([a-z]+)$""", I).find(t)?.let {
            val (day, month) = it.destructured
            val format = SimpleDateFormat("d MMMM yyyy", Locale.US).apply {
                isLenient = false
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            val year = now("yyyy").toInt()
            val today = format.parse(now("d MMMM yyyy"))?.time ?: return null
            val target = listOf(year, year + 1)
                .mapNotNull { y -> runCatching { format.parse("$day $month $y")?.time }.getOrNull() }
                .firstOrNull { d -> d >= today }
            if (target != null) return "${(target - today) / 86_400_000L} days."
        }
        if (Regex("""^(?:show )?my commands$""", I).matches(t)) return listOf(
            "send SOS", "call again", "call back", "spent 250 on lunch", "expenses today", "check in", "log work ...", "add ... to to do list",
            "I kept ... in ...", "show daily report", "GST 18 percent on 5000", "convert 12 feet to meters",
            "turn on internet", "recharge my number", "Jio 299 plan", "EMI for 500000 at 9 percent for 60 months",
            "days until 25 January", "toss a coin", "roll a dice", "convert 5 kg to pounds", "split 1200 among 4", "15 percent of 800", "convert 10 inches to cm"
        ).joinToString("\n")
        Regex("""^split (\d+(?:\.\d+)?) (?:among|between|by) (\d{1,3})(?: people)?$""", I).find(t)?.let {
            val (total, people) = it.destructured
            if (people.toInt() > 0) return "${money(total.toDouble() / people.toInt())} rupees each."
        }
        Regex("""^(?:what is )?(\d+(?:\.\d+)?) ?(?:%|percent) of (\d+(?:\.\d+)?)$""", I).find(t)?.let {
            val (rate, base) = it.destructured
            return money(base.toDouble() * rate.toDouble() / 100)
        }
        Regex("""^(?:convert )?(\d+(?:\.\d+)?) (inch|inches|cm|centimeters?) (?:to|in) (inch|inches|cm|centimeters?)$""", I).find(t)?.let {
            val (value, from, to) = it.destructured
            val fromInch = from.startsWith("i", true)
            if (fromInch != to.startsWith("i", true)) {
                return "${money(if (fromInch) value.toDouble() * 2.54 else value.toDouble() / 2.54)} $to."
            }
        }
        if (Regex("""^(?:flip|toss) (?:a )?coin$""", I).matches(t)) return listOf("Heads.", "Tails.").random()
        if (Regex("""^roll (?:a )?(?:dice|die)$""", I).matches(t)) return "You got ${(1..6).random()}."
        Regex("""^(?:convert )?(\d+(?:\.\d+)?) (kg|kilos?|pounds?|lbs?|km|kilometers?|miles?|celsius|fahrenheit) (?:to|in) (kg|kilos?|pounds?|lbs?|km|kilometers?|miles?|celsius|fahrenheit)$""", I).find(t)?.let {
            val (value, from, to) = it.destructured
            val v = value.toDouble()
            fun unit(u: String) = when (u.lowercase().first()) { 'p', 'l' -> "lb"; 'm' -> "mi"; 'c' -> "c"; 'f' -> "f"
                else -> if (u.lowercase().startsWith("km") || u.lowercase().startsWith("kilom")) "km" else "kg" }
            val out = when (unit(from) to unit(to)) {
                "kg" to "lb" -> v * 2.20462
                "lb" to "kg" -> v / 2.20462
                "km" to "mi" -> v * 0.621371
                "mi" to "km" -> v / 0.621371
                "c" to "f" -> v * 9 / 5 + 32
                "f" to "c" -> (v - 32) * 5 / 9
                else -> null
            }
            if (out != null) return "${money(out)} $to."
        }
        return VoiceCalculator.reply(t)
    }

    private fun callFromLog(c: Context, outgoing: Boolean): String {
        if (androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.READ_CALL_LOG) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return "Please allow call log permission for this app."
        if (androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.CALL_PHONE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return "Please allow phone call permission for this app."
        val type = if (outgoing) android.provider.CallLog.Calls.OUTGOING_TYPE else -1
        val found: Pair<String, String> = runCatching<Pair<String, String>?> {
            c.contentResolver.query(
                android.provider.CallLog.Calls.CONTENT_URI,
                arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME, android.provider.CallLog.Calls.TYPE),
                null, null, android.provider.CallLog.Calls.DATE + " DESC"
            )?.use { cursor ->
                var found: Pair<String, String>? = null
                var rows = 0
                while (found == null && rows < 100 && cursor.moveToNext()) {
                    rows++
                    val rowType = cursor.getInt(2)
                    val wanted = if (outgoing) rowType == type
                        else rowType == android.provider.CallLog.Calls.MISSED_TYPE || rowType == android.provider.CallLog.Calls.INCOMING_TYPE
                    val num = cursor.getString(0).orEmpty()
                    if (wanted && num.isNotBlank()) found = num to cursor.getString(1).orEmpty()
                }
                found
            }
        }.getOrNull() ?: return "I could not find a number to call."
        val (number, name) = found
        val who = name.ifBlank { number }
        return if (open(c, Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))))) "Calling $who." else "I could not start the call."
    }

    private fun money(v: Double) = "%.2f".format(Locale.US, v)
    private fun listKey(name: String) = if (name.startsWith("shop", true)) "shopping" else "todo"
}

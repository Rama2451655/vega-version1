package com.vega.assistant.companion

/**
 * Pure rules for the call controls (hang up, hold, conference). No Android here, so they are unit tested.
 */
object CompanionCall {
    const val MAX_GUESTS = 2

    private fun wordCount(t: String) = t.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    private val HANGUP = Regex(
        "(?i)\\b(bye|goodbye|good bye|hang up|end (the )?call|cut (the )?call|disconnect|talk (to you )?later|call you later|gotta go|got to go|have to go|ttyl|" +
            "rakhta|rakhti|rakh raha|rakh rahi|phone rakh|call kat|baad mein baat|pettestha|pettesta|pettestunna|tarvata matladata)\\b" +
            "|\u092C\u093E\u092F|\u092B\u094B\u0928 \u0930\u0916|\u092C\u093E\u0926 \u092E\u0947\u0902 \u092C\u093E\u0924|\u0C2C\u0C48|\u0C2B\u0C4B\u0C28\u0C4D \u0C2A\u0C46\u0C1F\u0C4D\u0C1F\u0C47\u0C38\u0C4D\u0C24\u0C3E|\u0BAA\u0BC8|\u0CAC\u0CBE\u0CAF\u0CCD|\u0D2C\u0D48"
    )

    private val HOLD = Regex(
        "(?i)\\b(hold on|hold the line|hang on|wait a (minute|moment|sec|second)|one (minute|min|moment|sec|second)|just a (minute|moment|sec|second)|" +
            "give me a (minute|moment|sec|second)|wait wait|ek minute|ek min|ek second|ek sec|ruko|ruk jao|thoda ruko|oka nimisham|agu)\\b" +
            "|\u090F\u0915 \u092E\u093F\u0928\u091F|\u0930\u0941\u0915\u094B|\u0920\u0939\u0930\u094B|\u0C12\u0C15\u0C4D\u0C15 \u0C28\u0C3F\u0C2E\u0C3F\u0C37\u0C02|\u0C12\u0C15 \u0C28\u0C3F\u0C2E\u0C3F\u0C37\u0C02|\u0C06\u0C17\u0C41|\u0B92\u0BB0\u0BC1 \u0BA8\u0BBF\u0BAE\u0BBF\u0B9F\u0BAE\u0BCD|\u0D12\u0D30\u0D41 \u0D2E\u0D3F\u0D28\u0D3F\u0D31\u0D4D\u0D31\u0D4D"
    )

    /** "okay bye", "I'll call you later", "phone rakhta hoon": a short farewell ends the call (a long sentence that merely contains "bye" does not). */
    fun isHangup(text: String): Boolean = wordCount(text) <= 7 && HANGUP.containsMatchIn(text)

    /** "hold on", "one minute", "ek minute": the user wants the line held. */
    fun isHoldRequest(text: String): Boolean = wordCount(text) <= 6 && HOLD.containsMatchIn(text)

    /** 00:07, 12:34, 1:02:03 */
    fun duration(ms: Long): String {
        val s = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    // ---------------- conference ----------------

    fun guestName(type: CompanionType): String = when (type) {
        CompanionType.AMMA -> "Amma"
        CompanionType.NANNA -> "Nanna"
        CompanionType.SISTER -> "Divya"
        CompanionType.BROTHER -> "Karthik"
        CompanionType.BEST_FRIEND -> "Sam"
        CompanionType.GIRLFRIEND -> "Anu"
        CompanionType.BOYFRIEND -> "Arjun"
    }

    /** "mother", "father", "sister"... for prompts and labels. */
    fun role(type: CompanionType): String = when (type) {
        CompanionType.AMMA -> "mother"
        CompanionType.NANNA -> "father"
        CompanionType.SISTER -> "sister"
        CompanionType.BROTHER -> "brother"
        CompanionType.BEST_FRIEND -> "best friend"
        CompanionType.GIRLFRIEND -> "girlfriend"
        CompanionType.BOYFRIEND -> "boyfriend"
    }

    /** Group calls are for family and friends only: never with a romantic character on either side. */
    fun canJoin(main: CompanionType, guest: CompanionType, current: List<CompanionType>): Boolean =
        !main.romantic && !guest.romantic && guest != main && guest !in current && current.size < MAX_GUESTS

    /** Everyone on the call, the main character first. Names are made unique. */
    fun names(main: CompanionProfile, guests: List<CompanionType>): List<String> {
        val out = ArrayList<String>()
        out.add(main.characterName)
        for (g in guests) {
            var n = guestName(g)
            while (out.any { it.equals(n, ignoreCase = true) }) n += "2"
            out.add(n)
        }
        return out
    }

    fun groupPrompt(main: CompanionProfile, guests: List<CompanionType>): String {
        if (guests.isEmpty()) return ""
        val names = names(main, guests)
        val u = main.userName
        val who = StringBuilder()
        who.append("${names[0]} (you, $u's ${role(main.type)})")
        guests.forEachIndexed { i, g -> who.append(", ${names[i + 1]} ($u's ${role(g)})") }
        return "GROUP VOICE CALL. On this call: $who and $u. Write your reply as separate lines, each starting with the speaker's name and a colon, for example \"${names.getOrElse(1) { names[0] }}: ...\". " +
            "Usually only one or two people speak in a turn, one short sentence each. They may react to each other lightly in their own style (tease, agree, add a thought), and each keeps their own voice and own relationship to $u. " +
            "Only write lines for ${names.joinToString(", ")}; never write $u's lines, never add stage directions."
    }

    /** Splits a group reply into (speaker, line). A line without a known name continues the previous speaker. */
    fun parseLines(raw: String, names: List<String>): List<Pair<String, String>> {
        if (names.isEmpty()) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        var current = names.first()
        val prefix = Regex("^([^:\\uFF1A]{1,24})[:\\uFF1A]\\s*(.+)$")
        for (part in raw.split("\n", "|||")) {
            var line = part.trim().trim('*', '_', '-')
            if (line.isEmpty()) continue
            val m = prefix.find(line)
            if (m != null) {
                val label = m.groupValues[1].trim().trim('*', '_', ' ')
                val who = names.firstOrNull { it.equals(label, ignoreCase = true) }
                if (who != null) { current = who; line = m.groupValues[2].trim() }
            }
            if (line.isNotEmpty()) out.add(current to line)
        }
        return out
    }
}

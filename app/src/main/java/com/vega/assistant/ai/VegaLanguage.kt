package com.vega.assistant.ai

/**
 * Telugu / English / Hindi language handling (Telugu is the default): tags, greetings, spoken-form mapping,
 * "continue in English/Telugu" parsing, and Telugu-script -> English command-word normalisation
 * (Google's te-IN recogniser writes English words like "open chrome" in Telugu script).
 */
object VegaLanguage {
    const val TELUGU = "te-IN"
    const val ENGLISH = "en-IN"
    const val HINDI = "hi-IN"

    private const val GREETING_TE = "Yes"
    private const val GREETING_EN = "Yes"
    const val SWITCHED_EN = "Okay, let's continue in English."
    const val SWITCHED_TE = "Sare, Telugu lo matladukundam."
    const val SWITCHED_HI = "ठीक है, अब हम हिंदी में बात करेंगे।"

    fun isTelugu(tag: String) = tag.lowercase().startsWith("te")

    fun isHindi(tag: String) = tag.lowercase().startsWith("hi")

    fun switchedMessage(tag: String) = when {
        isTelugu(tag) -> SWITCHED_TE
        isHindi(tag) -> SWITCHED_HI
        else -> SWITCHED_EN
    }

    fun greeting(tag: String) = if (isTelugu(tag)) GREETING_TE else GREETING_EN

    fun hasTeluguScript(s: String) = s.any { it in '\u0C00'..'\u0C7F' }

    fun hasDevanagariScript(s: String) = s.any { it in '\u0900'..'\u097F' }

    // Shown in Latin letters, spoken in Telugu script so the Telugu voice pronounces it correctly.
    private val spokenTelugu = mapOf(
        GREETING_TE to "Yes",
        SWITCHED_TE to "సరే, తెలుగులో మాట్లాడుకుందాం"
    )

    fun spokenForm(text: String, tag: String): String =
        if (isTelugu(tag)) spokenTelugu[text] ?: text else text

    // ---- "let's continue in English" ----
    private val noSwitchPrefix = Regex("""^(search|play|open|call|whatsapp|translate|type|write|dictate|weather|google|look up|convert|calculate|how|what|why|who|when|where|meaning|tell me|explain)\b""")
    private val switchVerb = Regex("""\b(continue|speak|talk|switch|change|use|reply|respond|answer|matladu|maatladu|mattladu|matladandi|cheppu|lets|let's|let us|lo|in|set|go|mein|me|mai|bolo|bol|baat|badlo|karo|chalo|kijiye)\b""")
    // "hindi songs", "play english movie" ... are not requests to change the assistant's language
    private val notASwitch = Regex("""\b(song|songs|gana|gaane|gaana|movie|movies|video|videos|news|play|search|channel|serial|subtitle|subtitles)\b""")

    fun parseSwitch(input: String): String? {
        val t = normalize(input).lowercase().replace(Regex("""[.,!?]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (t.isEmpty() || t.split(' ').size > 9) return null
        if (noSwitchPrefix.containsMatchIn(t)) return null
        if (notASwitch.containsMatchIn(t)) return null
        val en = t.contains("english") || t.contains("inglish") || t.contains("angrezi") || t.contains("angreji")
        val te = t.contains("telugu")
        val hi = t.contains("hindi") || t.contains("hindee")
        if (listOf(en, te, hi).count { it } != 1) return null
        if (!switchVerb.containsMatchIn(t)) return null
        return when { en -> ENGLISH; hi -> HINDI; else -> TELUGU }
    }

    // ---- Telugu script -> English command words ----
    private val map: List<Pair<String, String>> = listOf(
        "హిందీలోకి" to " hindi lo ", "హిందీలో" to " hindi lo ", "హిందీ" to " hindi ", "హింది" to " hindi ",
        "ఇంగ్లీషులోకి" to " english lo ", "ఇంగ్లిషులోకి" to " english lo ", "ఇంగ్లీష్‌లోకి" to " english lo ", "ఇంగ్లిష్‌లోకి" to " english lo ",
        "తెలుగులోకి" to " telugu lo ", "మారండి" to " change ", "మార్చండి" to " change ",
        "తెలుగులో" to " telugu lo ", "ఇంగ్లీషులో" to " english lo ", "ఇంగ్లీష్‌లో" to " english lo ", "ఇంగ్లిష్‌లో" to " english lo ",
        "ఇంగ్లీష్" to " english ", "ఇంగ్లీషు" to " english ", "ఇంగ్లిష్" to " english ", "తెలుగు" to " telugu ",
        "హే" to " hey ", "ఓకే" to " ok ", "హాయ్" to " hi ",
        "వేగా" to " vega ", "వేగ" to " vega ", "వీగా" to " vega ", "వెగా" to " vega ", "వేగాా" to " vega ",
        "మాట్లాడండి" to " matladandi ", "మాట్లాడు" to " matladu ", "చెప్పు" to " cheppu ", "మార్చు" to " change ",
        "కంటిన్యూ" to " continue ", "లెట్స్" to " let's ", "స్పీక్" to " speak ", "టాక్" to " talk ", "స్విచ్" to " switch ",
        "వెనక్కి వెళ్ళు" to " go back ", "వెనక్కి వెళ్లు" to " go back ", "హోమ్ కి వెళ్ళు" to " go home ", "హోమ్‌కి వెళ్ళు" to " go home ",
        "ఓపెన్" to " open ", "క్రోమ్" to " chrome ", "యూట్యూబ్" to " youtube ", "స్పాటిఫై" to " spotify ",
        "ఇన్స్టాగ్రామ్" to " instagram ", "ఇన్‌స్టాగ్రామ్" to " instagram ", "వాట్సాప్" to " whatsapp ", "వాట్సప్" to " whatsapp ",
        "బ్యాక్" to " back ", "హోమ్" to " home ", "గో" to " go ", "రిపీట్" to " repeat ", "రీప్లే" to " replay ",
        "నెక్స్ట్" to " next ", "ప్రివియస్" to " previous ", "ప్రీవియస్" to " previous ", "స్కిప్" to " skip ",
        "ప్లే" to " play ", "పాజ్" to " pause ", "రెజ్యూమ్" to " resume ", "రిజ్యూమ్" to " resume ", "స్టాప్" to " stop ",
        "సెర్చ్" to " search ", "సాంగ్" to " song ", "పాట" to " song ", "వీడియో" to " video ", "రీల్" to " reel ", "షార్ట్" to " short ",
        "లో" to " lo ", "లాక్" to " lock ", "కాల్" to " call ", "ఇన్" to " in "
    ).sortedByDescending { it.first.length }

    // ---- Hindi (Devanagari) -> English command words ----
    private val hindiPatterns: List<Pair<Regex, String>> = listOf(
        Regex("""^(.+?)\s*(?:को\s*)?(?:कॉल|काल|फोन|फ़ोन)\s*(?:करो|करें|कीजिए|लगाओ|लगाइए)$""") to "call $1",
        Regex("""^(.+?)\s*(?:खोलो|खोलिए|खोलें|ओपन\s*करो|ओपन\s*करें|खोल\s*दो)$""") to "open $1",
        Regex("""^(.+?)\s*(?:चलाओ|चलाइए|चला\s*दो|बजाओ|बजाइए|प्ले\s*करो)$""") to "play $1",
        Regex("""^(.+?)\s*(?:सर्च\s*करो|सर्च\s*करें|खोजो|ढूंढो|ढूँढो)$""") to "search $1",
        Regex("""^(?:आवाज़|आवाज|वॉल्यूम|वॉल्युम)\s*(?:बढ़ाओ|बढ़ाइए|बढ़ा\s*दो|ज़्यादा\s*करो|ज्यादा\s*करो)$""") to "volume up",
        Regex("""^(?:आवाज़|आवाज|वॉल्यूम|वॉल्युम)\s*(?:कम\s*करो|घटाओ|कम\s*कर\s*दो|धीरे\s*करो)$""") to "volume down",
        Regex("""^(?:टॉर्च|फ्लैशलाइट|फ़्लैशलाइट)\s*(?:चालू\s*करो|जलाओ|ऑन\s*करो|चालू\s*कर\s*दो)$""") to "turn on flashlight",
        Regex("""^(?:टॉर्च|फ्लैशलाइट|फ़्लैशलाइट)\s*(?:बंद\s*करो|बुझाओ|ऑफ\s*करो|बंद\s*कर\s*दो)$""") to "turn off flashlight",
        Regex("""^(?:वापस|पीछे)\s*(?:जाओ|चलो)$""") to "go back",
        Regex("""^होम\s*(?:पर\s*)?(?:जाओ|चलो)$""") to "go home",
        Regex("""^(?:अगला|नेक्स्ट)\s*(?:गाना|गाने|सॉन्ग|ट्रैक)?$""") to "next song",
        Regex("""^(?:पिछला|पिछले|प्रीवियस)\s*(?:गाना|गाने|सॉन्ग|ट्रैक)?$""") to "previous song",
        Regex("""^(?:रोको|रुको|पॉज़|पॉज)\s*(?:करो)?$""") to "pause",
        Regex("""^(?:चलाओ|चालू\s*करो|चालू|जारी\s*रखो|फिर\s*से\s*चालू\s*करो)$""") to "resume",
        Regex("""^(?:दोबारा|फिर\s*से|रिपीट|रीप्ले)\s*(?:चलाओ|करो|बजाओ)?$""") to "repeat",
        Regex("""^(?:अगली|अगला)\s*(?:रील|वीडियो|शॉर्ट)$""") to "next reel",
        Regex("""^(?:पिछली|पिछला)\s*(?:रील|वीडियो|शॉर्ट)$""") to "previous reel",
        Regex("""^स्क्रीनशॉट\s*(?:लो|ले\s*लो)$""") to "take screenshot"
    )

    private val hindiWords: List<Pair<Regex, String>> = listOf(
        "अंग्रेज़ी" to " english ", "अंग्रेजी" to " english ", "इंग्लिश" to " english ", "इंग्लीश" to " english ",
        "हिंदी" to " hindi ", "हिन्दी" to " hindi ", "तेलुगु" to " telugu ", "तेलुगू" to " telugu ", "तेलगु" to " telugu ",
        "में" to " in ", "बोलो" to " speak ", "बोलिए" to " speak ", "बोलें" to " speak ",
        "बात करो" to " talk ", "बात करें" to " talk ", "बात कीजिए" to " talk ",
        "बदलो" to " switch ", "बदलिए" to " switch ", "बदल दो" to " switch ",
        "स्विच" to " switch ", "टू" to " to ", "स्पीक" to " speak ", "टॉक" to " talk ", "कंटिन्यू" to " continue ",
        "यूट्यूब" to " youtube ", "व्हाट्सएप" to " whatsapp ", "वॉट्सएप" to " whatsapp ", "व्हाट्सऐप" to " whatsapp ", "वाट्सएप" to " whatsapp ",
        "क्रोम" to " chrome ", "स्पॉटिफाई" to " spotify ", "इंस्टाग्राम" to " instagram ",
        "ओपन" to " open ", "कॉल" to " call ", "प्ले" to " play ", "सर्च" to " search ", "पॉज़" to " pause ", "पॉज" to " pause ",
        "स्टॉप" to " stop ", "नेक्स्ट" to " next ", "बैक" to " back ", "होम" to " home ",
        "हे" to " hey ", "ओके" to " ok ", "हाय" to " hi ",
        "वेगा" to " vega ", "वेगा" to " vega ", "वीगा" to " vega ", "वेग" to " vega "
    ).sortedByDescending { it.first.length }
        .map { (hi, en) -> Regex("(?<![\\p{L}\\p{M}])" + Regex.escape(hi) + "(?![\\p{L}\\p{M}])") to en }

    private fun normalizeHindi(text: String): String {
        val t = text.trim().trimEnd('।', '.', '!', '?', ',').trim()
        var base = t
        for ((pattern, rep) in hindiPatterns) {
            if (pattern.matches(t)) { base = pattern.replace(t, rep).trim(); break }
        }
        var out = " $base "
        for ((re, en) in hindiWords) out = re.replace(out, en)
        return out.replace(Regex("""\s+"""), " ").trim()
    }

    fun normalize(text: String): String {
        var out = text
        if (hasDevanagariScript(out)) out = normalizeHindi(out)
        if (!hasTeluguScript(out)) return out
        for ((te, en) in map) out = out.replace(te, en)
        return out.replace(Regex("""\s+"""), " ").trim()
    }
}

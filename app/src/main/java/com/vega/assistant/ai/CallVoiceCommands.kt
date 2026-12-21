package com.vega.assistant.ai

/**
 * Voice commands for a real phone call (hang up, mute, hold, speaker, conference, video, add call, swap), in many ways of saying
 * them and in several languages. Pure Kotlin (no Android) so it is unit tested.
 *
 * Safety: during a call the assistant hears the whole conversation, so a command is only accepted when
 *  - the person used the assistant's name ([addressed]): natural sentences up to 8 words are accepted, or
 *  - it is a very short command (4 words or fewer) in a clear command form.
 * Negations ("don't hang up") and things said TO the caller ("you are on mute") are never commands.
 */
object CallVoiceCommands {
    class Match(val kind: String, val arg: String = "")

    private val NON_WORD = Regex("[^\\p{L}\\p{N}\\p{M}]+")

    fun norm(raw: String): String = raw.lowercase()
        .replace("\u200c", "").replace("\u200d", "")
        .replace("'", "").replace("\u2019", "")
        .replace(NON_WORD, " ").trim()

    private val STOP = setOf(
        "please", "pls", "plz", "kindly", "just", "now", "vega", "hey", "hi", "ok", "okay", "can", "could", "would", "will", "you", "me",
        "for", "the", "a", "an", "this", "that", "my", "it", "once", "thanks", "thank", "to", "and", "also", "then", "na", "ji", "ra", "anna",
        "bhai", "yaar", "zara", "thoda", "koncham", "konchem", "sir", "madam",
        "ఒకసారి", "దయచేసి", "కొంచెం", "ప్లీజ్", "जी", "ज़रा", "जरा", "प्लीज", "प्लीज़", "कृपया", "थोड़ा", "தயவுசெய்து", "ದಯವಿಟ್ಟು", "ദയവായി"
    )

    private val NEGATION = listOf(
        "dont", "do not", "never", "not now", "dont you", "mat", "nahi", "nahin", "nako", "nako",
        "వద్దు", "వద్ద", "venda", "vaddu", "vadhu", "beda", "bedi", "வேண்டாம்", "ಬೇಡ", "വേണ്ട", "नहीं", "मत", "नको"
    )

    /** Said to the other person, not to the assistant: "you are on mute", "your mic is off". */
    private val ABOUT_OTHERS = Regex("(you|he|she|they|u|youre|theyre|hes|shes) (re |s |are |is |r )?(on|in) (mute|hold)|your (mic|mute|phone)|aap mute|tum mute|mute mein ho|mute pe ho")

    private fun has(core: String, vararg kws: String): Boolean = kws.any { " $core ".contains(" $it ") }

    private val CALL_WORDS = arrayOf("call", "calls", "phone", "कॉल", "फोन", "కాల్", "ఫోన్", "கால்", "போன்", "ಕಾಲ್", "ಫೋನ್", "കോൾ", "ഫോൺ", "কল", "ফোন")

    private val REMOVE = arrayOf(
        "off", "remove", "cancel", "hatao", "hata", "hatado", "hata do", "nikalo", "teeseyyi", "tesey", "teeseyyandi", "theeseyyi", "teseyyi",
        "తీసేయ్", "తీసెయ్", "తీయ్", "తీసేయి", "తీసేయండి", "हटाओ", "हटा", "निकालो", "நீக்கு", "எடு", "ತೆಗೆ", "ತೆಗೆಯಿರಿ", "മാറ്റ്", "മാറ്റൂ"
    )

    private val MUTE_WORDS = arrayOf(
        "mute", "mic off", "mute mic", "mute microphone", "silence mic", "turn off mic", "mic band", "mute karo", "mute kar do", "mute kardo",
        "mute pannu", "mute pannunga", "mute madu", "mute maadi", "mute cheyyi", "mute cheyyandi", "mute chey", "mute cheyyu", "mute kara", "mute koro",
        "म्यूट", "మ్యూట్", "மியூட்", "ಮ್ಯೂಟ್", "മ്യൂട്ട്", "মিউট"
    )
    private val UNMUTE_WORDS = arrayOf(
        "unmute", "un mute", "mic on", "turn on mic", "unmute karo", "unmute kar do", "unmute cheyyi", "unmute cheyyandi", "unmute chey",
        "unmute pannu", "unmute madu", "अनम्यूट", "अन म्यूट", "అన్మ్యూట్", "అన్ మ్యూట్", "அன்மியூட்", "அன் மியூட்",
        "ಅನ್ಮ್ಯೂಟ್", "ಅನ್ ಮ್ಯೂಟ್", "അൺമ്യൂട്ട്", "അൺ മ്യൂട്ട്"
    )
    private val HOLD_WORDS = arrayOf(
        "hold", "hold call", "on hold", "put on hold", "hold karo", "hold pe rakho", "hold par rakho", "hold me rakho", "hold lo pettu",
        "hold lo pettandi", "hold chey", "hold cheyyi", "hold cheyyandi", "hold pannu", "hold madu",
        "होल्ड", "హోల్డ్", "ஹோல்ட்", "ಹೋಲ್ಡ್", "ഹോൾഡ്", "হোল্ড"
    )
    private val UNHOLD_WORDS = arrayOf(
        "unhold", "un hold", "resume", "resume call", "off hold", "take off hold", "come off hold", "continue call", "unhold karo", "unhold cheyyi",
        "unhold chey", "resume karo", "resume cheyyi", "अनहोल्ड", "अन होल्ड", "అన్హోల్డ్", "అన్ హోల్డ్", "அன்ஹோல்ட்", "ಅನ್ಹೋಲ್ಡ್", "അൺഹോൾഡ്"
    )
    private val SPEAKER_WORDS = arrayOf(
        "speaker", "speakerphone", "loudspeaker", "loud speaker", "स्पीकर", "స్పీకర్", "ஸ்பீக்கர்", "ಸ್ಪೀಕರ್", "സ്പീക്കർ", "স্পিকার"
    )
    private val SPEAKER_OFF = arrayOf(
        "off", "band", "bandh", "disable", "earpiece", "ear piece", "ear", "normal", "aaf", "ఆఫ్", "తీసేయ్", "తీసెయ్", "నార్మల్",
        "बंद", "बन्द", "ऑफ", "ஆஃப்", "ஆப்", "ಆಫ್", "ഓഫ്", "বন্ধ", "অফ"
    )
    private val SPEAKER_ON = arrayOf(
        "on", "chalu", "start", "enable", "laga", "lagao", "aan", "ఆన్", "పెట్టు", "चालू", "ऑन", "लगाओ", "ஆன்", "ಆನ್", "ഓൺ", "চালু", "অন"
    )
    private val MERGE_WORDS = arrayOf(
        "merge", "merge calls", "merge call", "conference", "conference call", "make conference", "add to conference", "combine calls",
        "join calls", "join call", "merge karo", "conference karo", "conference cheyyi", "merge cheyyi", "conference pannu", "conference madu",
        "conf call", "three way call", "3 way call", "कॉन्फ्रेंस", "कॉन्फ्रेन्स", "मर्ज", "మెర్జ్", "కాన్ఫరెన్స్", "கான்பரன்ஸ்", "கான்ஃபரன்ஸ்",
        "மெர்ஜ்", "ಕಾನ್ಫರೆನ್ಸ್", "ಮರ್ಜ್", "കോൺഫറൻസ്", "മെർജ്"
    )
    private val VIDEO_WORDS = arrayOf(
        "video call", "video", "switch to video", "start video", "video karo", "video cheyyi", "video pannu",
        "वीडियो कॉल", "वीडियो", "వీడియో కాల్", "వీడియో", "வீடியோ கால்", "வீடியோ", "ವಿಡಿಯೋ ಕಾಲ್", "ವೀಡಿಯೋ ಕಾಲ್", "ವಿಡಿಯೋ", "വീഡിയോ കോൾ", "വീഡിയോ", "ভিডিও কল"
    )
    private val ADD_CALL_WORDS = arrayOf(
        "add call", "add another call", "another call", "second call", "new call", "add person", "add participant", "add someone", "add one more call",
        "add call karo", "another call cheyyi", "ek aur call", "doosra call", "dusra call", "inkoka call", "kotha call",
        "ఇంకో కాల్", "ఇంకొక కాల్", "కొత్త కాల్", "एक और कॉल", "दूसरा कॉल", "மற்றொரு கால்", "ಇನ್ನೊಂದು ಕಾಲ್", "മറ്റൊരു കോൾ"
    )
    private val SWAP_WORDS = arrayOf(
        "swap", "swap calls", "swap call", "switch calls", "switch call", "switch to other call", "other call", "swap karo", "swap cheyyi",
        "call badlo", "call badal do", "calls badlo", "स्वैप", "कॉल बदलो", "స్వాప్", "கால்ஸ் மாற்று", "ಸ್ವಾಪ್", "സ്വാപ്പ്"
    )

    // hang up: "explicit" phrases name the call; "loose" ones ("cut", "end", "rakh do") are only taken while a call is going on
    private val END_EXPLICIT = arrayOf(
        "hang up", "hangup", "end call", "cut call", "disconnect", "drop call", "finish call", "kill call",
        "call kaat", "call kat", "call cut", "call band", "call end", "call khatam", "phone kaat", "phone kat", "phone rakh", "phone rakho", "call rakh", "call rakho",
        "phone pettey", "phone pettu", "కాల్ కట్", "కాల్ ఎండ్", "ఫోన్ పెట్టేయ్", "ఫోన్ పెట్టెయ్", "ఫోన్ పెట్టేయి",
        "कॉल काट", "कॉल कट", "फोन रख", "फोन काट", "कॉल बंद", "कॉल खत्म", "கால் கட்", "கால் முடி", "போன் வை", "போனை வை",
        "ಕಾಲ್ ಕಟ್", "ಫೋನ್ ಇಡು", "കോൾ കട്ട്", "ഫോൺ വെക്ക്", "ഫോൺ വെയ്ക്ക്", "फोन ठेव", "কল কাট", "ফোন রাখ"
    )
    private val END_LOOSE = arrayOf(
        "end", "cut", "end it", "cut it", "kaat do", "kat do", "rakh do", "rakho", "kaat", "kat karo", "cut karo", "cut kar do", "band karo", "khatam karo", "end karo",
        "cut cheyyi", "cut chey", "cut cheyandi", "cut cheyyandi", "cut cheyyu", "end cheyyi", "pettey", "pettesey",
        "కట్ చెయ్యి", "కట్ చేయి", "కట్ చేయండి", "కట్ చెయ్", "ఎండ్ చెయ్యి", "ఎండ్ చేయి", "పెట్టేయ్", "పెట్టేయి",
        "काट दो", "कट करो", "रख दो", "रखो", "खत्म करो", "बंद करो", "கட் பண்ணு", "கட் பண்ணுங்க", "ಕಟ್ ಮಾಡು", "ಕಟ್ ಮಾಡಿ",
        "കട്ട് ചെയ്യ്", "കട്ട് ചെയ്യൂ", "कट करा", "बंद करा", "কাট করো", "বন্ধ করো"
    )

    /**
     * [raw] is what was heard (wake name already removed). [inCall]: a call is dialing, active or on hold. [holding]: it is on hold.
     * Returns null when this is not a call command.
     */
    fun parse(raw: String, addressed: Boolean, inCall: Boolean, holding: Boolean = false): Match? {
        val n = norm(raw)
        if (n.isBlank()) return null
        val padded = " $n "
        if (NEGATION.any { padded.contains(" $it ") }) return null
        if (ABOUT_OTHERS.containsMatchIn(n)) return null

        val tokens = n.split(" ").filter { it.isNotBlank() && it !in STOP }
        if (tokens.isEmpty()) return null
        val maxTokens = if (addressed) 8 else 4
        if (tokens.size > maxTokens) return null
        val core = tokens.joinToString(" ")
        val explicitCall = has(core, *CALL_WORDS)

        // --- add a call to the conference ---
        if (inCall) {
            if (has(core, *ADD_CALL_WORDS)) {
                val name = if (tokens.size >= 3 && tokens[0] == "add" && tokens[1] == "call") tokens.drop(2).filter { it != "with" && it != "for" }.joinToString(" ") else ""
                return Match("add_call", name)
            }
        }

        // --- swap between two calls ---
        if (inCall && has(core, *SWAP_WORDS)) return Match("swap")

        val muteWord = has(core, *MUTE_WORDS)
        val unmuteWord = has(core, *UNMUTE_WORDS)
        val holdWord = has(core, *HOLD_WORDS)
        val unholdWord = has(core, *UNHOLD_WORDS)
        val removeWord = has(core, *REMOVE)

        // unmute / unhold are checked first: "unmute" must never be taken as "mute"
        if (unmuteWord || (muteWord && removeWord)) return if (inCall || explicitCall) Match("unmute") else null
        if (muteWord) return if (inCall || explicitCall) Match("mute") else null

        if (unholdWord || (holdWord && removeWord)) return if (inCall || explicitCall) Match("unhold") else null
        if (holdWord) {
            if (has(core, "hold on", "hold up")) return null   // said to the caller: "hold on a second"
            return if (inCall || explicitCall) Match("hold") else null
        }
        if (holding && inCall && core == "back") return Match("unhold")

        // --- speaker / earpiece ---
        if (has(core, *SPEAKER_WORDS)) {
            if (!inCall && !explicitCall) return null
            return when {
                has(core, *SPEAKER_OFF) -> Match("speaker_off")
                has(core, *SPEAKER_ON) -> Match("speaker_on")
                inCall -> Match("speaker_on")
                else -> null
            }
        }
        if (inCall && has(core, "earpiece", "ear piece")) return Match("speaker_off")

        // --- conference / merge ---
        if (inCall && has(core, *MERGE_WORDS)) return Match("merge")

        // --- video ---
        if (inCall && has(core, *VIDEO_WORDS) && tokens.size <= 3) return Match("video")

        // --- hang up ---
        if (has(core, *END_EXPLICIT) && (inCall || explicitCall)) return Match("end")
        if (inCall && has(core, *END_LOOSE)) return Match("end")

        // "call Ravi" said TO the assistant during a call: a second call (checked last, so "call cut" or "call back" never get here)
        if (inCall && addressed && tokens.size in 2..4 && tokens[0] == "call" && tokens[1] !in setOf("back", "me", "again", "waiting", "swap", "merge", "hold", "resume", "conference")) {
            return Match("add_call", tokens.drop(1).joinToString(" "))
        }
        return null
    }
}

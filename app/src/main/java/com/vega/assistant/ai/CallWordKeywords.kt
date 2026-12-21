package com.vega.assistant.ai

/**
 * In-call command words for the offline word spotter inside the wake-word service.
 *
 * Why this exists: during a phone call Android gives the microphone to the call and to Accessibility services only; an ordinary
 * app (and the phone's speech recogniser) receives silence (developer.android.com/media/platform/sharing-audio-input).
 * This app has an Accessibility service, so the word spotter running in it can keep listening during a call, while the
 * speech recogniser cannot. The spotter only knows a fixed list of words, so these are short English words and phrases that
 * people use even inside Hindi / Telugu / Tamil sentences ("mute karo", "call cut cheyyi", "hold the call").
 *
 * Pure Kotlin (no Android) so it is unit tested. Pronunciations are CMU-style phones, like the media words.
 */
object CallWordKeywords {
    private class W(val label: String, val kind: String, val prons: List<Pair<String, String>>)

    private val WORDS = listOf(
        W("CALL_HANGUP", "end", listOf(
            "HH AE1 NG AH1 P" to "0.20", "EH1 N D K AO1 L" to "0.20", "K AH1 T K AO1 L" to "0.20", "D IH2 S K AH0 N EH1 K T" to "0.20"
        )),
        W("CALL_MUTE", "mute", listOf("M Y UW1 T" to "0.30")),
        W("CALL_UNMUTE", "unmute", listOf("AH0 N M Y UW1 T" to "0.24")),
        // "hold" alone is not listed: "hold on a second" is said to the caller all the time
        W("CALL_HOLD", "hold", listOf("HH OW1 L D K AO1 L" to "0.20", "AA1 N HH OW1 L D" to "0.24")),
        W("CALL_UNHOLD", "unhold", listOf(
            "AH0 N HH OW1 L D" to "0.24", "R IH0 Z UW1 M K AO1 L" to "0.20", "AO1 F HH OW1 L D" to "0.24"
        )),
        W("CALL_SPEAKER_ON", "speaker_on", listOf(
            "S P IY1 K ER0 AA1 N" to "0.22", "S P IY1 K ER0 AO1 N" to "0.22", "S P IY1 K ER0 F OW2 N" to "0.22"
        )),
        W("CALL_SPEAKER_OFF", "speaker_off", listOf(
            "S P IY1 K ER0 AO1 F" to "0.22", "S P IY1 K ER0 AA1 F" to "0.22", "IH1 R P IY2 S" to "0.26"
        )),
        W("CALL_MERGE", "merge", listOf("K AA1 N F ER0 AH0 N S" to "0.22", "M ER1 JH K AO1 L Z" to "0.20")),
        W("CALL_SWAP", "swap", listOf("S W AA1 P K AO1 L Z" to "0.20")),
        W("CALL_VIDEO", "video", listOf("V IH1 D IY0 OW2 K AO1 L" to "0.20")),
        W("CALL_ADD", "add_call", listOf("AE1 D K AO1 L" to "0.22", "AH0 N AH1 DH ER0 K AO1 L" to "0.20"))
    )

    val labels: Set<String> = WORDS.map { it.label }.toSet()

    /** "CALL_MUTE" -> "mute" (the kind CallActions.byKind understands); null for anything else. */
    fun kindFor(label: String): String? = WORDS.firstOrNull { it.label == label.uppercase() }?.kind

    /** Lines for the spotter's keywords file. A line using a phone the model does not know is dropped (it would crash the spotter). */
    fun keywordsText(known: Set<String>): String {
        val sb = StringBuilder()
        for (w in WORDS) for ((pron, thr) in w.prons) {
            if (known.isNotEmpty() && !known.containsAll(pron.split(' '))) continue
            sb.append(pron).append(" :1.5 #").append(thr).append(" @").append(w.label).append('\n')
        }
        return sb.toString()
    }

    /**
     * The caller's voice comes out of the loudspeaker and back into this microphone. Without a voiceprint to tell the owner from
     * the caller, only the harmless "speaker off" is accepted while the loudspeaker is on.
     */
    fun acceptedOnLoudspeakerWithoutVoiceprint(kind: String): Boolean = kind == "speaker_off"
}

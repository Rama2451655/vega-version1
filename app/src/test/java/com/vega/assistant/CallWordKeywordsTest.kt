package com.vega.assistant

import com.vega.assistant.ai.CallWordKeywords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallWordKeywordsTest {
    @Test fun everyLabelMapsToACallAction() {
        val kinds = CallWordKeywords.labels.map { CallWordKeywords.kindFor(it) }.toSet()
        assertEquals(setOf("end", "mute", "unmute", "hold", "unhold", "speaker_on", "speaker_off", "merge", "swap", "video", "add_call"), kinds)
        assertEquals("mute", CallWordKeywords.kindFor("call_mute"))
        assertNull(CallWordKeywords.kindFor("MEDIA_NEXT"))
    }

    @Test fun keywordLinesHaveTheSpotterFormat() {
        val lines = CallWordKeywords.keywordsText(emptySet()).trim().lines()
        assertTrue(lines.size >= 20)
        val format = Regex("^[A-Z0-9]+( [A-Z0-9]+)* :1\\.5 #0\\.\\d+ @CALL_[A-Z_]+$")
        for (l in lines) assertTrue(l, format.matches(l))
        assertTrue(lines.any { it.endsWith("@CALL_HANGUP") })
    }

    @Test fun lineWithAnUnknownPhoneIsDroppedInsteadOfCrashingTheSpotter() {
        val all = CallWordKeywords.keywordsText(emptySet()).lines().filter { it.isNotBlank() }
            .flatMap { it.substringBefore(" :").split(" ") }.toSet()
        val withoutY = CallWordKeywords.keywordsText(all - "Y")
        assertFalse(withoutY.contains("@CALL_MUTE"))      // "mute" needs the phone Y
        assertTrue(withoutY.contains("@CALL_HANGUP"))
    }

    @Test fun loudspeakerWithoutVoiceprintOnlyAllowsSpeakerOff() {
        assertTrue(CallWordKeywords.acceptedOnLoudspeakerWithoutVoiceprint("speaker_off"))
        for (k in listOf("end", "mute", "hold", "merge", "swap", "video", "add_call", "unmute", "unhold", "speaker_on"))
            assertFalse(k, CallWordKeywords.acceptedOnLoudspeakerWithoutVoiceprint(k))
    }
}

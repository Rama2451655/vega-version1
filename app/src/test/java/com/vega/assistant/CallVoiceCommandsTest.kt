package com.vega.assistant

import com.vega.assistant.ai.CallVoiceCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallVoiceCommandsTest {
    private fun kind(text: String, addressed: Boolean = false, inCall: Boolean = true, holding: Boolean = false) =
        CallVoiceCommands.parse(text, addressed, inCall, holding)?.kind

    @Test fun holdAndUnholdInManyWays() {
        for (t in listOf("hold the call", "put the call on hold", "hold call", "hold karo", "hold pe rakho", "hold cheyyi", "\u0C39\u0C4B\u0C32\u0C4D\u0C21\u0C4D \u0C32\u0C4B \u0C2A\u0C46\u0C1F\u0C4D\u0C1F\u0C41", "\u0939\u094B\u0932\u094D\u0921 \u092A\u0930 \u0930\u0916\u094B"))
            assertEquals(t, "hold", kind(t))
        for (t in listOf("unhold", "resume the call", "take it off hold", "hold hatao", "hold teeseyyi", "unhold karo"))
            assertEquals(t, "unhold", kind(t))
        assertEquals("hold", kind("can you please put the call on hold", addressed = true))
    }

    @Test fun muteAndUnmute() {
        for (t in listOf("mute", "mute me", "mute karo", "mute cheyyi", "mic off", "\u092E\u094D\u092F\u0942\u091F \u0915\u0930\u094B", "\u0C2E\u0C4D\u0C2F\u0C42\u0C1F\u0C4D \u0C1A\u0C46\u0C2F\u0C4D\u0C2F\u0C3F"))
            assertEquals(t, "mute", kind(t))
        for (t in listOf("unmute", "unmute me", "mic on", "mute hatao", "mute teeseyyi", "\u0C05\u0C28\u0C4D\u200C\u0C2E\u0C4D\u0C2F\u0C42\u0C1F\u0C4D \u0C1A\u0C46\u0C2F\u0C4D\u0C2F\u0C3F"))
            assertEquals(t, "unmute", kind(t))
    }

    @Test fun speakerAndEarpiece() {
        assertEquals("speaker_on", kind("speaker on"))
        assertEquals("speaker_on", kind("put it on speaker"))
        assertEquals("speaker_on", kind("speakerphone"))
        assertEquals("speaker_off", kind("speaker off"))
        assertEquals("speaker_off", kind("speaker band karo"))
        assertEquals("speaker_off", kind("switch to earpiece"))
        assertEquals("speaker_on", kind("\u0938\u094D\u092A\u0940\u0915\u0930 \u091A\u093E\u0932\u0942 \u0915\u0930\u094B"))
    }

    @Test fun conferenceVideoSwapAndAddCall() {
        assertEquals("merge", kind("conference call"))
        assertEquals("merge", kind("merge the calls"))
        assertEquals("merge", kind("conference cheyyi"))
        assertEquals("video", kind("video call"))
        assertEquals("video", kind("switch to video"))
        assertEquals("swap", kind("swap calls"))
        assertEquals("add_call", kind("add call"))
        val m = CallVoiceCommands.parse("add call to Ravi", true, true)!!
        assertEquals("add_call", m.kind); assertEquals("ravi", m.arg)
        val m2 = CallVoiceCommands.parse("call Ravi", true, true)!!
        assertEquals("add_call", m2.kind); assertEquals("ravi", m2.arg)
        assertNull(CallVoiceCommands.parse("call Ravi", false, true))   // not addressed: could be said to the caller
    }

    @Test fun hangUpInManyWays() {
        for (t in listOf("hang up", "end call", "end the call", "cut the call", "disconnect", "call kaat do", "call cut cheyyi", "\u0C15\u0C3E\u0C32\u0C4D \u0C15\u0C1F\u0C4D \u0C1A\u0C46\u0C2F\u0C4D\u0C2F\u0C3F", "\u0915\u0949\u0932 \u0915\u093E\u091F \u0926\u094B"))
            assertEquals(t, "end", kind(t))
        assertEquals("end", kind("cut", inCall = true))
        assertNull(kind("cut", inCall = false))
    }

    @Test fun nothingHappensForConversationOrNegations() {
        assertNull(kind("don't hang up"))
        assertNull(kind("do not mute"))
        assertNull(kind("you are on mute"))
        assertNull(kind("hold on a second"))
        assertNull(kind("I will mute the speaker later when we start the meeting"))
        assertNull(kind("mute", inCall = false))           // could mean the volume
        assertNull(kind("speaker", inCall = false))
        assertNull(kind("how are you today"))
    }

    @Test fun commandsWorkWithoutACallOnlyWhenTheCallIsNamed() {
        assertEquals("mute", kind("mute the call", inCall = false))
        assertEquals("hold", kind("hold the call", inCall = false))
    }
}

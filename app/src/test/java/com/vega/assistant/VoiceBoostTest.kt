package com.vega.assistant

import com.vega.assistant.voice.VoiceBoost
import com.vega.assistant.voice.VoiceBoost.Level
import com.vega.assistant.voice.VoiceBoost.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceBoostTest {
    @Test
    fun earbudsGetSoftWarmthButThePhoneSpeakerGetsNoDeepBass() {
        assertTrue(VoiceBoost.eqDb(Route.BLUETOOTH, Level.LOUD, 60) in 1..3)
        assertTrue(VoiceBoost.eqDb(Route.WIRED, Level.MAX, 60) in 1..3)
        // a tiny speaker cannot play deep bass: boosting it would only crackle
        assertEquals(0, VoiceBoost.eqDb(Route.SPEAKER, Level.MAX, 60))
        assertTrue(VoiceBoost.eqDb(Route.SPEAKER, Level.LOUD, 200) in 1..3)
    }

    @Test
    fun maxIsStrongerThanLoud() {
        for (route in Route.values()) {
            assertTrue(VoiceBoost.eqDb(route, Level.MAX, 200) >= VoiceBoost.eqDb(route, Level.LOUD, 200))
        }
    }

    @Test
    fun voiceCommandsAreRecognisedAndOthersIgnored() {
        assertEquals(null, VoiceBoost.parseLevel("play some music"))
        assertEquals(Level.MAX, VoiceBoost.parseLevel("voice boost max"))
        assertEquals(Level.NORMAL, VoiceBoost.parseLevel("voice boost off"))
        assertEquals(Level.LOUD, VoiceBoost.parseLevel("louder voice"))
        assertEquals(null, VoiceBoost.parseLevel("open youtube"))
    }
}

package com.vega.assistant

import com.vega.assistant.companion.CompanionLang
import com.vega.assistant.companion.CompanionPolicy
import com.vega.assistant.companion.CompanionProfile
import com.vega.assistant.companion.CompanionText
import com.vega.assistant.companion.CompanionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionPolicyTest {
    private fun profile(age: Int, type: CompanionType, romantic: Boolean) = CompanionProfile(
        userName = "Ravi",
        characterName = "Meena",
        type = type,
        age = age,
        languages = listOf("Telugu", "English"),
        profession = "Student",
        romanticMode = romantic
    )

    @Test
    fun minorsNeverGetRomanticCharacters() {
        for (age in 13..17) {
            assertFalse(CompanionPolicy.typeAllowed(CompanionType.GIRLFRIEND, age))
            assertFalse(CompanionPolicy.typeAllowed(CompanionType.BOYFRIEND, age))
            assertTrue(CompanionPolicy.typeAllowed(CompanionType.AMMA, age))
        }
    }

    @Test
    fun sanitizeTurnsMinorRomanceIntoFriendship() {
        val safe = CompanionPolicy.sanitize(profile(16, CompanionType.GIRLFRIEND, true))
        assertEquals(CompanionType.BEST_FRIEND, safe.type)
        assertFalse(safe.romanticMode)
    }

    @Test
    fun flirtyModeOnlyForAdultPartners() {
        assertTrue(CompanionPolicy.sanitize(profile(25, CompanionType.BOYFRIEND, true)).romanticMode)
        assertFalse(CompanionPolicy.sanitize(profile(25, CompanionType.AMMA, true)).romanticMode)
        assertFalse(CompanionPolicy.sanitize(profile(17, CompanionType.BOYFRIEND, true)).romanticMode)
    }

    @Test
    fun voiceLanguageFollowsTheScriptOfTheReply() {
        val langs = listOf("Telugu", "English")
        assertEquals("te-IN", CompanionLang.detectTag("\u0C28\u0C41\u0C35\u0C4D\u0C35\u0C41 \u0C24\u0C3F\u0C28\u0C4D\u0C28\u0C3E\u0C35\u0C3E?", langs))
        assertEquals("en-IN", CompanionLang.detectTag("Did you eat, kanna?", langs))
    }

    @Test
    fun repliesSplitIntoShortChatBubbles() {
        assertEquals(listOf("arre!", "did you eat?"), CompanionText.splitBubbles("arre! ||| did you eat?"))
        assertEquals(listOf("just one"), CompanionText.splitBubbles("just one"))
        assertEquals(3, CompanionText.splitBubbles("a ||| b ||| c ||| d ||| e").size)
        assertTrue(CompanionText.splitBubbles(" ||| ").isEmpty())
    }

    @Test
    fun typingPauseGrowsWithLengthButStaysShort() {
        assertTrue(CompanionText.typingDelayMs("hi") >= 450L)
        assertTrue(CompanionText.typingDelayMs("x".repeat(500)) <= 1400L)
        assertTrue(CompanionText.typingDelayMs("x".repeat(80)) > CompanionText.typingDelayMs("x".repeat(10)))
    }

    @Test
    fun timeAwayIsDescribedInWords() {
        assertEquals("", CompanionText.gapWords(5 * 60_000L))
        assertEquals("about 3 hours", CompanionText.gapWords(3 * 60 * 60_000L))
        assertEquals("since yesterday", CompanionText.gapWords(30 * 60 * 60_000L))
        assertEquals("3 days", CompanionText.gapWords(3 * 24 * 60 * 60_000L))
    }

    @Test
    fun rememberedNotesNeverKeepLongNumbers() {
        val clean = CompanionText.cleanMemory("likes chai\ncard 4111111111111111\nsister is Meena")
        assertTrue(clean.contains("likes chai"))
        assertTrue(clean.contains("Meena"))
        assertFalse(clean.contains("4111"))
    }

    @Test
    fun promptKeepsSafetyRulesAndAddsMemory() {
        val p = profile(25, CompanionType.AMMA, false)
        val prompt = com.vega.assistant.companion.CompanionEngine.buildSystemPrompt(p, "Monday, 9:00 AM", "has an interview on Friday", "2 days")
        assertTrue(prompt.contains("has an interview on Friday"))
        assertTrue(prompt.contains("2 days"))
        assertTrue(prompt.contains("sincerely asks"))
        assertTrue(prompt.contains("never flirt"))
    }
}

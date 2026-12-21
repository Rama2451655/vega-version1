package com.vega.assistant

import com.vega.assistant.companion.CompanionMessage
import com.vega.assistant.companion.CompanionSafety
import com.vega.assistant.companion.CompanionSupport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionSupportTest {
    @Test fun crisisNetWorksInMoreLanguages() {
        assertTrue(CompanionSafety.looksLikeCrisis("I can't go on like this"))
        assertTrue(CompanionSafety.looksLikeCrisis("everyone would be better off without me"))
        assertTrue(CompanionSafety.looksLikeCrisis("mujhe marna chahta hoon"))
        assertTrue(CompanionSafety.looksLikeCrisis("nenu chachipovali anipistundi"))
        assertTrue(CompanionSafety.looksLikeCrisis("मुझे आत्महत्या के ख्याल आते हैं"))
        assertTrue(CompanionSafety.looksLikeCrisis("నాకు చచ్చిపోవాలని ఉంది"))
        assertFalse(CompanionSafety.looksLikeCrisis("there is no point in arguing about it"))
        assertFalse(CompanionSafety.looksLikeCrisis("I will end the meeting early"))
    }

    @Test fun listenModeStartsAndStops() {
        assertTrue(CompanionSupport.wantsListening("please just listen"))
        assertTrue(CompanionSupport.wantsListening("I don't want any advice"))
        assertTrue(CompanionSupport.wantsListening("bas sun lo"))
        assertFalse(CompanionSupport.wantsListening("what is the weather"))
        assertTrue(CompanionSupport.wantsAdviceAgain("what should I do now"))
    }

    @Test fun breakSuggestionIsRareAndOnlyAfterLongChats() {
        val now = 10_000_000_000L
        fun many(n: Int, ageMs: Long) = (1..n).map { CompanionMessage(fromUser = true, text = "hi", time = now - ageMs - it) }
        assertTrue(CompanionSupport.shouldSuggestBreak(many(45, 60_000L), now, 0L, 15))
        assertFalse(CompanionSupport.shouldSuggestBreak(many(10, 60_000L), now, 0L, 15))
        assertFalse(CompanionSupport.shouldSuggestBreak(many(45, 60_000L), now, now - 60_000L, 15))   // just suggested one
        assertTrue(CompanionSupport.shouldSuggestBreak(many(12, 60_000L), now, 0L, 2))               // very late at night
    }

    @Test fun noticesFeelingAloneInPlainWordsAndRomanHindiTelugu() {
        assertTrue(CompanionSupport.feelsAlone("I feel so alone today"))
        assertTrue(CompanionSupport.feelsAlone("nobody understands me"))
        assertTrue(CompanionSupport.feelsAlone("bahut akela feel ho raha hai"))
        assertTrue(CompanionSupport.feelsAlone("naaku evvaru ledu"))
        assertFalse(CompanionSupport.feelsAlone("I'm home alone watching a movie"))
        assertFalse(CompanionSupport.feelsAlone("nobody told me the shop was closed"))
    }

    @Test fun noticesAnxietyButNotNormalStress() {
        assertTrue(CompanionSupport.feelsOverwhelmed("I think I'm having a panic attack"))
        assertTrue(CompanionSupport.feelsOverwhelmed("I'm so overwhelmed right now"))
        assertTrue(CompanionSupport.feelsOverwhelmed("bahut tension ho rahi hai"))
        assertFalse(CompanionSupport.feelsOverwhelmed("the exam was stressful but fine"))
    }

    @Test fun stepAndEveningQuestionAreRare() {
        val now = 10_000_000_000L
        assertTrue(CompanionSupport.shouldOfferStep(now, 0L))
        assertFalse(CompanionSupport.shouldOfferStep(now, now - 60L * 60 * 1000))
        assertTrue(CompanionSupport.shouldReflect(21, now, 0L))
        assertFalse(CompanionSupport.shouldReflect(14, now, 0L))
        assertFalse(CompanionSupport.shouldReflect(21, now, now - 60L * 60 * 1000))
        assertTrue(CompanionSupport.isLateNight(2))
        assertFalse(CompanionSupport.isLateNight(9))
    }

    @Test fun rulesStaySafe() {
        assertTrue(CompanionSupport.calmRule("Sam").contains("medical help"))
        assertFalse(CompanionSupport.lonelyRule("Sam", false).contains("real-world step"))
        assertTrue(CompanionSupport.lonelyRule("Sam", true).contains("real-world step"))
        assertTrue(CompanionSupport.lonelyRule("Sam", true).contains("safety rules"))
    }

    @Test fun spokenLineIsShortAndHasNoEmojis() {
        val long = "Hey, how was your day? I was thinking about you. " + "Did you eat properly today, and did you drink some water as well? ".repeat(6)
        val line = com.vega.assistant.companion.CompanionSpeaker.shortLine(long)
        assertTrue(line.length <= 150)
        assertTrue(line.startsWith("Hey, how was your day?"))
        assertFalse(com.vega.assistant.companion.CompanionSpeaker.shortLine("Good morning \uD83D\uDE0A").contains("\uD83D"))
        assertTrue(com.vega.assistant.companion.CompanionSpeaker.shortLine("   ").isEmpty())
    }
}

package com.vega.assistant

import com.vega.assistant.companion.CharacterLife
import com.vega.assistant.companion.CompanionActions
import com.vega.assistant.companion.CompanionCall
import com.vega.assistant.companion.CompanionCloudVoice
import com.vega.assistant.companion.CompanionCare
import com.vega.assistant.companion.CompanionGender
import com.vega.assistant.companion.CompanionLang
import com.vega.assistant.companion.CompanionNudge
import com.vega.assistant.companion.CompanionPhrases
import com.vega.assistant.companion.CompanionNudge.Decision
import com.vega.assistant.companion.CompanionPolicy
import com.vega.assistant.companion.CompanionProfile
import com.vega.assistant.companion.CompanionText
import com.vega.assistant.companion.CompanionType
import com.vega.assistant.companion.CompanionVoices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionRealismTest {
    private fun p(type: CompanionType, user: CompanionGender?, friend: CompanionGender? = null) = CompanionProfile(
        userName = "Ravi", characterName = "Meena", type = type, age = 25, languages = listOf("Hindi"),
        profession = "", romanticMode = false, userGender = user, characterGender = friend
    )

    @Test fun fixedCharactersHaveFixedGender() {
        assertEquals(CompanionGender.FEMALE, CompanionPolicy.characterGenderOf(p(CompanionType.AMMA, CompanionGender.MALE)))
        assertEquals(CompanionGender.MALE, CompanionPolicy.characterGenderOf(p(CompanionType.NANNA, CompanionGender.FEMALE)))
        assertEquals(CompanionGender.FEMALE, CompanionPolicy.characterGenderOf(p(CompanionType.GIRLFRIEND, CompanionGender.FEMALE)))
    }

    @Test fun bestFriendTakesChosenGenderElseUsersOwn() {
        assertEquals(CompanionGender.MALE, CompanionPolicy.characterGenderOf(p(CompanionType.BEST_FRIEND, CompanionGender.FEMALE, CompanionGender.MALE)))
        assertEquals(CompanionGender.FEMALE, CompanionPolicy.characterGenderOf(p(CompanionType.BEST_FRIEND, CompanionGender.FEMALE)))
        assertNull(CompanionPolicy.characterGenderOf(p(CompanionType.BEST_FRIEND, null)))
    }

    @Test fun defaultPartnerIsTheOtherGender() {
        assertEquals(CompanionType.GIRLFRIEND, CompanionPolicy.defaultPartnerFor(CompanionGender.MALE))
        assertEquals(CompanionType.BOYFRIEND, CompanionPolicy.defaultPartnerFor(CompanionGender.FEMALE))
    }

    @Test fun voicePickFollowsCharacterGender() {
        val voices = listOf("en-in-x-a#male_1-local" to 300, "en-in-x-c#female_2-network" to 400)
        assertEquals("en-in-x-c#female_2-network", CompanionVoices.pick(voices, CompanionType.BEST_FRIEND, CompanionGender.FEMALE))
        assertEquals("en-in-x-a#male_1-local", CompanionVoices.pick(voices, CompanionType.BEST_FRIEND, CompanionGender.MALE))
        assertNull(CompanionVoices.pick(voices, CompanionType.BEST_FRIEND))
    }

    @Test fun reachOutIsOffByDefaultRule() {
        val d = CompanionNudge.decide(false, 19, 1_000_000_000L, 0, 0, 0, 1, 0)
        assertEquals(Decision.SKIP_OFF, d)
    }

    @Test fun neverAtNightOrRightAfterChatting() {
        val now = 1_700_000_000_000L
        assertEquals(Decision.SKIP_QUIET, CompanionNudge.decide(true, 23, now, 0, 0, 0, 1, 0))
        assertEquals(Decision.SKIP_QUIET, CompanionNudge.decide(true, 7, now, 0, 0, 0, 1, 0))
        assertEquals(Decision.SKIP_RECENT_CHAT, CompanionNudge.decide(true, 19, now, now - 30 * 60_000L, 0, 0, 1, 0))
        assertEquals(Decision.SEND, CompanionNudge.decide(true, 19, now, now - 6 * 3_600_000L, 0, 0, 1, 0))
    }

    @Test fun stopsWhenUnansweredAndRespectsDailyLimit() {
        val now = 1_700_000_000_000L
        assertEquals(Decision.SKIP_UNANSWERED, CompanionNudge.decide(true, 19, now, 0, 0, 0, 2, CompanionNudge.MAX_UNANSWERED))
        assertEquals(Decision.SKIP_LIMIT_TODAY, CompanionNudge.decide(true, 19, now, 0, 0, 1, 1, 0))
        assertEquals(Decision.SKIP_TOO_SOON, CompanionNudge.decide(true, 19, now, 0, now - 3_600_000L, 1, 2, 0))
    }

    @Test fun nextTriggerLandsInsideAWindowAndInTheFuture() {
        val day = 86_400_000L
        val midnight = { off: Int -> 10 * day + off * day }
        for (seed in 0 until 50) {
            val now = 10 * day + 5 * 3_600_000L
            val t = CompanionNudge.nextTrigger(now, 2, midnight, { n -> (seed * 37) % n })
            assertTrue(t > now)
            val minute = ((t % day) / 60_000L).toInt()
            assertTrue(minute in 9 * 60..11 * 60 || minute in 18 * 60 + 30..20 * 60 + 30)
            assertFalse(CompanionNudge.inQuietHours(minute / 60))
        }
    }

    @Test fun dailyLifeAndMoodAreStableForADay() {
        assertEquals(CharacterLife.moodOfDay("Meena", 20_000L), CharacterLife.moodOfDay("Meena", 20_000L))
        assertTrue(CharacterLife.activity(CompanionType.AMMA, 7, 2).contains("kitchen"))
        assertTrue(CharacterLife.activity(CompanionType.BROTHER, 2, 2).contains("night"))
    }

    @Test fun readPauseGrowsWithMessageLengthButStaysShort() {
        assertTrue(CompanionText.readDelayMs("hi") < CompanionText.readDelayMs("x".repeat(200)))
        assertTrue(CompanionText.readDelayMs("x".repeat(5000)) <= 1800L)
    }

    @Test fun laughterIsBrighterAndTenderWordsAreSofter() {
        val (lp, lr) = CompanionVoices.prosody("haha that is so funny", 0f)
        val (sp, sr) = CompanionVoices.prosody("oh no, I am so sorry", 0f)
        assertTrue(lp > 0f && lr > 1f)
        assertTrue(sp < 0f && sr < 1f)
        val (np, nr) = CompanionVoices.prosody("I went to the market", 0f)
        assertEquals(0f, np, 0.0001f); assertEquals(1f, nr, 0.0001f)
    }

    @Test fun writtenLaughterBecomesSpeakable() {
        assertEquals("ha ha", CompanionLang.forSpeech("hahaha"))
        assertEquals("that is ha ha funny", CompanionLang.forSpeech("that is hahaha funny"))
    }

    @Test fun everyLanguageHasFillersCheckInAndGoodbye() {
        for (l in listOf("English", "Hindi", "Telugu", "Tamil", "Kannada", "Malayalam", "Marathi", "Bengali", "French")) {
            assertTrue(CompanionPhrases.fillers(l).isNotEmpty())
            assertTrue(CompanionPhrases.areYouThere(l).isNotBlank())
            assertTrue(CompanionPhrases.goodbye(l).isNotBlank())
        }
        assertEquals("Okay, bye, take care!", CompanionPhrases.goodbye("French"))
    }

    @Test fun everyRoleHasCareQuestionsAtEveryHour() {
        for (type in CompanionType.values()) for (h in 0..23) for (d in 1..7) {
            assertTrue("$type $h $d", CompanionCare.candidates(type, h, d).isNotEmpty())
            assertTrue(CompanionCare.habits(type).isNotBlank())
        }
    }

    @Test fun mothersAskAboutFoodAndPartnersAskAboutSafety() {
        assertTrue(CompanionCare.candidates(CompanionType.AMMA, 13, 3).any { it.id == "amma_food" })
        assertTrue(CompanionCare.candidates(CompanionType.GIRLFRIEND, 19, 3).any { it.id == "pt_safe" })
        assertTrue(CompanionCare.candidates(CompanionType.BOYFRIEND, 22, 3).any { it.id == "pt_night" })
    }

    @Test fun careAvoidsWhatWasAskedLately() {
        val all = CompanionCare.candidates(CompanionType.AMMA, 13, 3)
        val recent = all.map { it.id }.dropLast(1)
        for (r in 0 until 30) assertEquals(all.last().id, CompanionCare.pick(CompanionType.AMMA, 13, 3, recent, r)!!.id)
        // when everything was asked, it still picks something
        assertTrue(CompanionCare.pick(CompanionType.AMMA, 13, 3, all.map { it.id }, 5) != null)
    }

    @Test fun offerTagIsParsedAndAlwaysHiddenFromTheUser() {
        val (clean, act) = CompanionActions.extract("Ni kosam biryani order cheyyana? ||| [[DO: food | chicken biryani]]", true)
        assertEquals("Ni kosam biryani order cheyyana?", clean)
        assertEquals(CompanionActions.Kind.FOOD, act!!.kind)
        assertEquals("chicken biryani", act.item)
        assertTrue(act.goal().contains("stop before payment"))
    }

    @Test fun tagIsStrippedEvenWhenOffersAreNotAllowed() {
        val (clean, act) = CompanionActions.extract("Eat well, okay? [[DO: grocery | milk]]", false)
        assertEquals("Eat well, okay?", clean)
        assertNull(act)
        assertEquals("hello", CompanionActions.extract("hello [[DO: food", true).first)
        assertNull(CompanionActions.extract("hi [[DO: money | 500]]", true).second)   // no money action exists
    }

    @Test fun yesAndNoAreUnderstoodInSeveralLanguages() {
        for (y in listOf("yes please", "okay do it", "haan kar do", "avunu", "\u0C38\u0C30\u0C47", "\u0939\u093E\u0901")) assertTrue(y, CompanionActions.isYes(y))
        for (n in listOf("no thanks", "not now", "nahi", "vaddu", "\u0C35\u0C26\u0C4D\u0C26\u0C41")) assertTrue(n, CompanionActions.isNo(n))
        assertFalse(CompanionActions.isYes("no, don't do it"))
        assertFalse(CompanionActions.isYes("what time is it"))
    }

    @Test fun phraseJsonIsValidatedAndInstalled() {
        val good = "{\"fillers\":[\"hmm\\u2026\",\"achha\\u2026\",\"dekho\\u2026\"],\"areYouThere\":\"hello? sun rahe ho?\",\"goodbye\":\"theek hai, bye, khayal rakhna\"}"
        val parsed = CompanionPhrases.parse("```json\n$good\n```")
        assertTrue(parsed != null && parsed.fillers.size == 3)
        assertNull(CompanionPhrases.parse("not json"))
        assertNull(CompanionPhrases.parse("{\"fillers\":[\"x\"],\"areYouThere\":\"hi there\",\"goodbye\":\"bye bye\"}"))   // too few fillers
        CompanionPhrases.install("Klingon", parsed!!.fillers, parsed.areYouThere, parsed.goodbye, "sure, waiting", null, null)
        assertEquals("hello? sun rahe ho?", CompanionPhrases.areYouThere("Klingon"))
        assertEquals("sure, waiting", CompanionPhrases.holdLine("Klingon"))
        assertNull(CompanionPhrases.backLine("Klingon"))
    }

    @Test fun everyCharacterHasItsOwnCloudVoiceMatchingItsGender() {
        val female = setOf("Sulafat", "Leda", "Achernar", "Callirhoe")
        val male = setOf("Charon", "Fenrir", "Algieba", "Achird")
        assertTrue(CompanionCloudVoice.voiceFor(CompanionType.AMMA, null) in female)
        assertTrue(CompanionCloudVoice.voiceFor(CompanionType.NANNA, null) in male)
        assertTrue(CompanionCloudVoice.voiceFor(CompanionType.BEST_FRIEND, CompanionGender.FEMALE) in female)
        assertTrue(CompanionCloudVoice.voiceFor(CompanionType.BEST_FRIEND, CompanionGender.MALE) in male)
        assertFalse(CompanionCloudVoice.styled(CompanionType.AMMA, "hello").isBlank())
    }

    @Test fun shortFarewellsHangUpButLongSentencesDoNot() {
        for (t in listOf("okay bye", "bye bye take care", "I'll call you later", "gotta go", "phone rakhta hoon", "\u092C\u093E\u092F")) assertTrue(t, CompanionCall.isHangup(t))
        assertFalse(CompanionCall.isHangup("I told my friend bye yesterday and then we talked for a very long time about work"))
        assertFalse(CompanionCall.isHangup("tell me about my day"))
    }

    @Test fun holdRequestsAreRecognised() {
        for (t in listOf("hold on", "one minute", "wait a second", "ek minute", "just a moment")) assertTrue(t, CompanionCall.isHoldRequest(t))
        assertFalse(CompanionCall.isHoldRequest("I will hold the meeting on Friday and discuss the plan"))
    }

    @Test fun callDurationIsFormatted() {
        assertEquals("00:07", CompanionCall.duration(7_000))
        assertEquals("12:34", CompanionCall.duration((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", CompanionCall.duration((3600 + 2 * 60 + 3) * 1000L))
        assertEquals("00:00", CompanionCall.duration(-5))
    }

    @Test fun groupCallsAreOnlyForNonRomanticCharacters() {
        assertTrue(CompanionCall.canJoin(CompanionType.AMMA, CompanionType.NANNA, emptyList()))
        assertFalse(CompanionCall.canJoin(CompanionType.AMMA, CompanionType.AMMA, emptyList()))
        assertFalse(CompanionCall.canJoin(CompanionType.GIRLFRIEND, CompanionType.NANNA, emptyList()))
        assertFalse(CompanionCall.canJoin(CompanionType.AMMA, CompanionType.GIRLFRIEND, emptyList()))
        assertFalse(CompanionCall.canJoin(CompanionType.AMMA, CompanionType.SISTER, listOf(CompanionType.NANNA, CompanionType.BROTHER)))
    }

    @Test fun groupReplyIsSplitBySpeaker() {
        val names = listOf("Meena", "Nanna", "Divya")
        val lines = CompanionCall.parseLines("Meena: Did you eat?\nNanna: Let him rest.\n|||Divya: haha he never eats\nstill talking", names)
        assertEquals(listOf("Meena", "Nanna", "Divya", "Divya"), lines.map { it.first })
        assertEquals("Did you eat?", lines[0].second)
        assertEquals("still talking", lines[3].second)
        // unknown prefix stays as text of the current speaker
        assertEquals("Meena", CompanionCall.parseLines("Note: hello", names)[0].first)
        val p = p(CompanionType.AMMA, CompanionGender.MALE)
        assertEquals(listOf("Meena", "Nanna"), CompanionCall.names(p, listOf(CompanionType.NANNA)))
        assertTrue(CompanionCall.groupPrompt(p, listOf(CompanionType.NANNA)).contains("Nanna"))
        assertEquals("", CompanionCall.groupPrompt(p, emptyList()))
    }
}

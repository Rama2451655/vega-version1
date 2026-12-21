# Companion (loneliness) upgrade: what changed and how to test

## Registration
- Asks only Male / Female for the user. Best friend also asks the friend's gender. Other characters have a fixed gender.
- Gender picks the voice (by voice name, else pitch shift) and is sent to the model so gendered grammar (Hindi, Telugu, ...) is right for both sides.

## Voice call (main way to talk)
- Opens straight into a call (switch in menu > Call and message settings). Ring, then the character picks up and speaks first.
- Short call answers (faster), patient end-of-speech detection, per-sentence prosody, native-language fillers / check-in / goodbye, goodbye on End.

## Real-life presence
- Daily life + mood of the day, reading pause, consistent personality.
- Role care routines (CompanionCare): Amma/Nanna/sister/brother/friend/partner ask what a real person asks, by time of day, never repeating lately-asked topics.

## Online actions (CompanionActions)
- The character can OFFER: order food, groceries, a named medicine, a gift, book a cab, set an alarm or reminder.
- Hidden tag [[DO: kind | item]] at the end of its message; tag is always stripped. Adults only, not in a crisis, at most one offer per 5 messages.
- Nothing runs until the user says yes (voice, typing or the dialog). The phone assistant (ScreenAgent) stops before pay / place order, so the user pays.
- No "send money" action exists: the character has no money.

## Reach out first (OFF by default)
- Menu > Call and message settings. 1 or 2 notifications a day, never 10 pm - 8 am, never right after a chat, stops after 2 unanswered, lock screen text hidden.

## Manual test checklist
1. Register as Male, pick Girlfriend, check a female voice; register as Female, pick Best friend > Male, check a male voice.
2. Open the chat: it should ring, then speak. Say "hmm..." slowly in the middle of a sentence: it should wait.
3. Tell it "I'm hungry": it may offer an order; say "yes" and check the assistant opens a delivery app and stops before payment.
4. Turn on reach out first, allow notifications, and check a message arrives in the evening window and the chat shows it.
5. Press End during a call: short goodbye, then it closes.

Note: this was written without a compiler available. Run `./gradlew testDebugUnitTest assembleDebug` first.

## Later additions
- Quiet hand-off: a task the character starts (order, alarm) runs through the phone assistant, but its final result is NOT spoken in the assistant's voice. It goes back to the character, who tells the user in its own voice (and by notification if the user is in another app). Questions the agent must ask ("shall I tap Send?") are still spoken by the assistant.
- Tapping a companion notification opens the companion chat directly (as a call when voice-first is on).
- Scheduled messages use short timeouts; if the network is too slow the message is retried about 20 minutes later (twice a day at most, never at night).

## Natural voice, native phrases, optional evening call
- Natural online voice (CompanionCloudVoice): Gemini speech with a different voice per character (Amma Sulafat, Nanna Charon, sister Leda, brother Fenrir, girlfriend Achernar, boyfriend Algieba, friend Callirhoe/Achird). Needs internet + the same Gemini key. If it fails (offline, quota, renamed model) the phone's own voice speaks instead, and after 3 failures it stays off for that screen. Switch: menu > Call and message settings > Natural online voice. Model names are in `MODELS` in CompanionCloudVoice.kt.
- Spoken phrases (fillers, "are you there?", goodbye): written once per language and gender by the model, saved on the phone, used before the built-in table. Covers every language, not only the 7 hand-written ones. Still worth a native speaker's check.
- "Ring me in the evening" (OFF by default, only under "reach out first"): a call-style notification instead of the evening text; Answer opens the call and the character greets like someone who phoned. It is a notification, not a real phone call.
- The character still cannot visit in person, and has no money to send.
- build.gradle.kts: added `testImplementation("org.json:json")` so JSON code can be unit tested.

## Call controls (voice call screen)
- Hang up: red button; plays a short goodbye in the character's voice, shows "Call ended - mm:ss". You can also just say a short farewell ("okay bye", "gotta go", "phone rakhta hoon") and the call ends.
- Mute / Unmute: the character keeps talking but cannot hear you; after ~25 s of silence it says "hello? are you on mute?" once.
- Hold / Resume: the character says "sure, I'll wait" and goes quiet, nobody listens. Saying "hold on / one minute / ek minute" puts the line on hold too. On resume it says "welcome back".
- Speaker / Earpiece: loudspeaker or earpiece (ignored when a headset or Bluetooth is connected).
- Video: an animated illustrated face (blinks, sways, mouth moves while it speaks). It is an AI character, not a real person's video, and the screen says so.
- Show: take a photo with the camera and show it; the character reacts to what it sees. The photo goes to the model once and is not saved.
- Add (conference): add family or friends (mother, father, sister, brother, best friend) to the call; each speaks in their own voice and they react to each other. Up to 2 guests. Not available with a girlfriend/boyfriend character, and romantic characters can never be guests.
- Call timer, and a participants row with the current speaker highlighted.
- Note: hold/mute/earpiece lines (and all spoken phrases) come from the per-language phrase cache; they are in English until the model has written them for your language (cache key v2_...).

## v18: Loneliness mode improvements
- **Safety net in more languages:** the crisis check (which forces the Tele-MANAS 14416 / 112 line into the reply) now also catches more English phrasings,
  Hindi and Telugu written in English letters, and the native scripts of Hindi, Telugu, Tamil, Kannada, Malayalam, Bengali, Gujarati, Punjabi and Urdu.
- **"Just listen" mode:** saying "just listen", "I need to vent", "no advice", "bas sun lo"... makes the character only listen and comfort (no advice, no fixing)
  for 20 minutes, or until the user asks for advice again ("what should I do"). Never active during a crisis message.
- **Healthy use:** after about 40 messages in 3 hours (or 10 in an hour between midnight and 5 am) the character, once and warmly, points toward rest, water,
  a walk or a real friend or family member. At most once every 3 hours. It never scolds and never blocks the chat.
- Tests: `CompanionSupportTest`. Not compiled here: run `./gradlew testDebugUnitTest assembleDebug`.

## v19: Loneliness mode improvements
- **Feeling-alone support:** when the user says they feel alone or that nobody understands them (English, Hindi and Telugu in English letters), the character first stays with the feeling, then (at most once a day, never when the user asked to just be listened to) offers ONE tiny real-world step and some light company right now.
- **Calm help:** when the user sounds anxious or overwhelmed, slow breathing together (in 4, out 6) or a "5 things you can see" grounding game, plus a kind pointer to medical help for chest pain or trouble breathing. Never pain, cold or shock tricks.
- **Late night:** between midnight and 5 am replies become shorter, softer and calmer.
- **Evening "one good thing":** once a day in the evening, the character lightly asks for one good thing from the day (or lets the user unload a heavy one).
- All new rules are switched off during a crisis message, and only one gentle nudge is added per reply. Home card text now starts with "Feeling alone?".
- Tests: `CompanionSupportTest`. Not compiled here: run `./gradlew testDebugUnitTest assembleDebug`.

## v20: The character speaks, not just a message
- **Spoken reach-out:** when the character reaches out first, it now SAYS the message out loud in its own voice (the phone's voice for that character and language) as well as posting the notification. Short (one or two sentences, 150 characters at most) so it finishes inside the short background window.
- **Polite:** it stays quiet when the phone is on silent or vibrate, in Do Not Disturb, in a call, or while music plays. Quiet hours (10 pm to 8 am) and the two-unanswered limit still apply.
- **Switch:** menu > Call and message settings > "Say it out loud" (ON by default, only matters when "Let the character message me first" is on).
- **Evening call now rings:** the call-style notification uses the phone's ringtone and a ring vibration (new notification channel `companion_calls_v2`). Tapping Answer opens the call and the character greets first.
- Limits: it is still a notification plus phone voice, not a real phone call, and speech uses the phone's own voice (not the online voice) so it works in the background. If the language's voice is not installed, only the notification is shown.
- Tests: `CompanionSupportTest.spokenLineIsShortAndHasNoEmojis`. Not compiled here: run `./gradlew testDebugUnitTest assembleDebug`.

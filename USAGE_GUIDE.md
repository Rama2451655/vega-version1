# Vega: new features and how to use them

The name below is "Vega" because that is the default. Whatever name you type in the Settings name box is the name she
answers to (spellings and mispronunciations are matched automatically).

---------------------------------------------------------------------------------------------------

## 1. Inactive mode (she only wakes when you call her name)

| You say                                              | What happens |
|------------------------------------------------------|--------------|
| "inactive"  (also: "go inactive", "be inactive", "inactive mode", "deactivate", "stand by", "silent", "sleep") | She says she is inactive, then **hears everything but answers nothing**. No replies, no popups, no commands run. |
| "Vega"  (or "Hey Vega" / "Ok Vega")      | An instant **"hmm?"** sound plays, she becomes active and listens. |
| "Vega open YouTube" (name + command in one go)   | "hmm", she wakes and runs the command straight away. |

Good to know
- Inactive is **remembered**: if you close the app or restart the phone she is still inactive until you say her name.
- Typing a command in the app also wakes her.
- The "hmm" is a short synthesized sound, so it plays in a few milliseconds with no internet.
- A ringing phone call is still handled ("answer" / "reject") so you do not miss calls.

---------------------------------------------------------------------------------------------------

## 2. Autopilot (she carries a whole task through by herself)

Update: she no longer stops with "I'm stuck, you can finish from here". When a screen does not respond she tries a ladder of other ways
(scroll, back, a screenshot with tap-by-position, going home and reopening the app, a different route) and keeps going until the goal is
done. The limits are now 150 steps / 25 min (500 steps / 90 min in autopilot). The only things she still hands to you on purpose are
money and safety steps: payment or banking apps, final Pay / Buy / Delete buttons (she asks out loud and taps only on a clear "yes"), and
passwords.

Autopilot was already in your project (screen agent with longer runs and fewer questions). I added one more way to turn it on.

1. Say: **"Vega, start autopilot"** (or just **"autopilot"**, "autopilot on", "turn on autopilot").
2. She answers "Autopilot is on" and keeps listening.
3. Tell her the goal, for example:
   - "Open YouTube and play lofi music"
   - "Open Chrome, search the weather in Hyderabad and read it to me"
   - "Open WhatsApp and find my chat with Ravi"
4. She reads the screen, taps, types and scrolls step by step until the goal is done.
5. To stop at any time say **"stop autopilot"** (or "autopilot off"). Saying "stop" also cancels the running task.

Safety: she stops and asks you before payments, deleting, sending or posting, and she never types passwords or
operates payment / banking apps. Needs Accessibility turned on and a Gemini key in Settings.

---------------------------------------------------------------------------------------------------

## 3. Draw, Circle and Ask anything (screen overlay)

### Open it (any one of these)
- Voice: **"Vega, circle to search"**, **"draw on screen"**, **"ask anything"**, **"ask about this screen"**
- Voice with the question in one sentence: **"Vega, circle this and tell me what it is"**
- Quick Settings: swipe down, edit tiles, add **"Draw and Ask"**, then tap it whenever you want

The screen is captured first, then a layer appears on top of it.

### The layer
Top bar: **⭕ Circle**, **✏️ Draw**, **↩ Undo**, **🗑 Clear**, **✕ Close** (the Back button also closes it).
Bottom: the **Ask anything about this...** box and the **➤** send button.

### Circle mode (default, like Circle to Search)
1. Draw a loop around something with your finger: a product, a word, a photo, a plant, a place.
2. Everything outside the loop dims, and the answer arrives right away at the bottom.
3. If you typed a question first (or said it in the voice command) that question is used, otherwise she explains what it is.

### Draw mode (scribble, underline, arrows)
1. Tap **✏️ Draw**.
2. Mark anything: underline a line of text, draw an arrow, circle several things.
3. Type your question in the box (for example "what does this word mean?") and tap **➤**.

### After the answer
- Tap **🔊 Read aloud** to hear it.
- Type another question and tap ➤ to ask more about the same marks.
- **↩** removes the last mark, **🗑** clears everything, **✕** closes the overlay.

### What you need
- "Display over other apps" permission (she opens the settings page if it is missing)
- Accessibility turned on (used only to take the screenshot)
- Android 11 or newer (needed for screenshots) and a Gemini key in Settings
- It never works in payment or banking apps.
- Only when you ask: the marked screenshot is sent to Gemini to get the answer.

---------------------------------------------------------------------------------------------------

## If Accessibility is ON but nothing works

1. **After installing an update, always switch Accessibility OFF and ON once.** Android keeps the toggle showing ON but does
   not reconnect the service after an app update. This is the most common cause. Settings > Accessibility > Vega > OFF, then ON.
2. Android 13 or newer and the toggle is greyed out: open Settings > Apps > Vega > three-dot menu > **Allow restricted settings**, then turn Accessibility on.
3. Also allow **Display over other apps** for Vega (Draw and Ask and the pop-up need it).
4. Draw and Ask now tells you exactly what is wrong in a message on screen:
   - "Accessibility shows ON but is not connected": do step 1.
   - "Turn on Vega in Accessibility settings": it also opens that page for you.
   - "Android allows one screenshot per second": wait a moment and try again (she also retries once by herself).
   - "I don't capture payment or banking apps" or "This screen is protected": expected, it is blocked on purpose.
5. Phone must be Android 11 or newer for Draw and Ask screenshots.

---------------------------------------------------------------------------------------------------

## Popup orb: glass bubble

The popup orb (small floating bubble and the popup card) is now a shiny glass sphere. It follows her state:
blue = idle, aqua = listening, violet = thinking, pink = speaking. It breathes, shows a ripple ring while listening or
speaking, and swirls faster while thinking. Tap works as before. The bottom tab bar centre button and the Gemini-style pill use the very same orb. The old dark socket, coloured ring and spinning rim are gone everywhere: it is only the glass sphere. The big orb in the middle of the home screen is unchanged.
Code: ui/components/GlassBubbleOrb.kt (used in VegaOverlayComponents.kt).

---------------------------------------------------------------------------------------------------

## What was changed in the code

| File | Change |
|------|--------|
| service/InactiveMode.kt | NEW: remembers inactive / active across restarts |
| ai/AiEngineRouter.kt | "inactive", "deactivate", "stand by" and friends added to the sleep command |
| ui/viewmodel/VegaViewModel.kt | inactive saved/cleared, wakes on the name, draw/circle voice command, "autopilot" phrase |
| ai/DrawAskCommand.kt | NEW: voice triggers for the overlay |
| service/DrawAskOverlayService.kt | NEW: the circle / draw / ask-anything overlay and the Gemini call |
| service/DrawAskTileService.kt | NEW: Quick Settings tile "Draw and Ask" |
| service/VegaAccessibilityService.kt | NEW: screenshotBitmap() and closeShade() |
| ui/components/GlassBubbleOrb.kt | NEW: glass bubble orb for the popup |
| ui/components/VegaOverlayComponents.kt | popup now uses GlassBubbleOrb |
| AndroidManifest.xml | declares the overlay service and the tile |
| test/.../InactiveAndDrawAskTest.kt | NEW: unit tests for the new voice commands |

IMPORTANT: these changes were written without being able to compile the project here. Build it with your GitHub Actions
workflow (see BUILD_APK.md). If the build shows a red error, copy the error text and send it to me and I will fix it.

---------------------------------------------------------------------------------------------------

# Build the Vega APK on GitHub (no PC needed)

1. Create a new GitHub repository (private is fine).
2. Upload EVERYTHING in this folder, including the hidden .github folder, gradle folder, gradle.properties,
   app folder, build.gradle.kts and settings.gradle.kts. (Easiest: on a PC, unzip and drag all files into the repo page;
   or push with git.)
3. Open the Actions tab > "Build Vega APK" > Run workflow.
4. After about 5-10 minutes, open the finished run and download "Vega-debug-apk". Unzip it and install app-debug.apk.
5. If the run fails, download "build-reports" from the same page, or copy the red error text and send it to Claude.

Notes
- This folder includes the AndroidManifest.xml (services, receivers, Quick Settings tile and permissions are already declared).
- Phone calls: "answer/end call, speaker, mute" only work if Vega is set as the default phone app.


---------------------------------------------------------------------------------------------------

## Wake answer: "Yes"

When her name is heard she now answers "Yes" (sound, pop-up text and greeting) instead of "Hmm". The spoken "Yes" is made once by
the phone's own text-to-speech the first time the app starts and kept in the app cache, so it plays instantly afterwards.
Until it is ready (first start only) the old soft hum plays. The microphone opens right after the "Yes" ends.
Calling her softly: the wake engine now keeps 0.6 s (was 0.3 s) of sound from before your voice, so a quiet start of the name is not lost.
If she answers only sometimes: check Settings > "Only my voice". A voice that scores below the limit is ignored on purpose, so turn it
off, or enroll your voice again in a quiet room.

---------------------------------------------------------------------------------------------------

## Calling a contact by name

If she says she can't find anyone: Settings > Apps > this app > Permissions > Contacts must be ON (she now opens that page for you
and says so when it is off). Contact names are now matched by sound as well as by spelling, so "Dwarka", "Dwaraka" and "Dvaraka"
all find the same contact, and words like "please" or "call" are ignored. Names saved only in Telugu letters cannot be matched
with English speech: save the contact with an English spelling too, or say the name in the same script.

---------------------------------------------------------------------------------------------------

## Autopilot: faster, and no more false "offline"

- An autopilot goal ("open YouTube and play lofi, then like it") now goes straight to the screen agent. Before, the first autopilot
  goal could go through a slow planning call and then lose its way after the first step.
- The internet check no longer says "offline" for a moment when Android switches networks or another app opens.
  If the AI service is really busy or the key is wrong, she now says that instead of "offline".
- Each step reuses the same connection to the AI (no new handshake per step), waits less for the screen to settle, and waits
  longer before retrying when the service is busy.
- Needs: Accessibility ON for the app, a Gemini key saved, and a phone with a steady connection. On the free Gemini plan, long
  runs can hit its per-minute limit; she pauses and retries, and says so if it stays busy.

---------------------------------------------------------------------------------------------------

## Autopilot: much faster execution

- "Open YouTube and search lofi", "search lofi on YouTube", the same for Chrome, Maps, Spotify, YouTube Music and Play Store:
  she jumps straight to the results page in one move. Before, this took 3 to 4 round trips to the AI (open, tap search, type, submit).
- Each AI reply can now carry up to 6 actions for the same screen (was 4), and a typed search can be submitted in the same batch.
- Shorter AI prompts and replies (less text sent, fewer words back), and the secure connection to Gemini is opened while she is
  still reading the first screen.
- Smaller pauses between actions (40 ms instead of 90 ms) and a shorter wait for the screen to settle (almost none after typing).

---------------------------------------------------------------------------------------------------

## Languages: Telugu (default), Hindi, English

- Telugu is the default. On the first start of this version the app sets Telugu once, even on an older install; after that your own
  choice is kept.
- Say "switch to English", "switch to Hindi" or "switch to Telugu". Other ways work too: "english mein bolo", "hindi lo matladu",
  "अंग्रेजी में बोलो", "हिंदी में बात करो", "ఇంగ్లీష్ లో మాట్లాడు", "తెలుగులో మాట్లాడు". She confirms in that language and listens in it from then on.
- Settings > Language has three buttons: తెలుగు, हिन्दी, English.
- Hindi commands in Hindi words work for the common ones: "यूट्यूब खोलो", "रवि को कॉल करो", "वापस जाओ", "आवाज़ बढ़ाओ", "टॉर्च चालू करो".
- Spoken answers use the right voice for the script of the answer (Telugu, Hindi or Indian English). Install the Telugu and Hindi voices in
  Android Settings > Text-to-speech if she sounds wrong, and download the offline speech pack for each language in Settings > Offline Voices.
- Not on the keyword/wake detector: the wake name itself is still matched by its sound, whichever language is chosen.

---------------------------------------------------------------------------------------------------

## WhatsApp, one spoken step at a time

While WhatsApp is on screen, each step works by itself, and she keeps listening between steps (no wake name needed):

1. "open WhatsApp"
2. "search for dwaraka"        (types the name in WhatsApp's search box)
3. "send message hi"          (opens the matching chat from the search results, types hi, taps Send)
4. "send message ela unnavu"  (the chat is open now, so she types it and taps Send)

Also: "open the first chat", "open chat with dwaraka", "type <text>", "reply <text>". She says "Sent." after each send.
She only opens a chat for you right after a search; if no chat is open and you did not search, she asks you to open one first,
so a message can never go to a random chat. "send hi to dwaraka on WhatsApp" still works in one go.
Needs Accessibility ON. The message is sent exactly as she hears it (in Telugu mode, Telugu words may come as Telugu letters).

---

## Only my voice: enrollment, daily learning and self-sound rejection (v18)

- **Enrollment popup**: on first launch (and until you enrol) a "Teach Vega your voice" popup opens. Tap Start, say the 8 phrases it
  shows (different volume / distance). A bad or different-sounding sample is repeated automatically. Settings > "Re-Enroll" opens
  the same popup. The first enrolment needs internet once (voice model download); after that everything is offline.
- **Gets better every day**: every clean, high-confidence wake ("Hey Vega" with no music and no assistant speech) is kept as an extra
  voice sample (max 3 new per day, newest 12 kept). Strangers cannot train it: only matches above 0.62 are learned.
- **Never hears itself**: her own speech is ignored by the wake word and by the command recognizer (including the echo of the last
  sentence), the mic reopens 0.3 s after she stops, and while music / video plays from the phone speaker the echo-cancelling mic
  source is used and the voice check is a little stricter. If music / video plays, commands are also checked against your voice.

---

## 3D sound and name-free media words (v19)

- **3D / spatial sound** (on by default): virtual surround, deeper bass, a clarity curve and a loudness lift on the whole phone output
  and on players that announce their audio session. Real Dolby Atmos is licensed into the phone itself and cannot be added by an app,
  so this is the closest built-in equivalent. Say "3D sound off", "3D sound on", "music mode", "cinema mode", or "open sound effects"
  (opens the phone's own Sound settings, where Dolby Atmos / Spatial audio lives on supported phones). Some phones block effects
  on the global output; then use the phone's own setting.
- **Say it without her name** while something is playing: "next", "previous", "pause" (also "pass"), "resume", "continue", "repeat".
  It runs at once from the always-on listener: no popup, no waiting. Works in music apps, YouTube, Instagram Reels and YouTube Shorts.
  With "Only my voice" enrolled, only your voice can do it. Without a voiceprint it is disabled while sound plays from the phone
  speaker (a video could say "next" itself); with earbuds it works anyway.


---

## Companion: someone who really knows you (v15.18, upgraded)

A **Your companion** switch sits at the top of the home screen.

- **First time**: turn it on and a popup asks for your name, age, who you want to talk to (Amma, Nanna, sister, brother, best friend,
  girlfriend, boyfriend), the character's name, your languages (pick several; the first is the main one) and your profession.
- **Ages**: 13 and older. Under 18 you get the family and friend characters only; girlfriend / boyfriend characters, flirting and any
  romantic talk are for adults (18+) and the adult sees a checkbox for "flirty and romantic talk". Explicit sexual content is never produced.
- **Feels like a real person**: replies come as a few short chat bubbles with a small typing pause, not one big block. Each character has
  a steady personality and a little life of their own, does not end every message with a question, jokes, teases, has opinions and
  never talks like a counsellor or a bot. The header shows "online" / "typing...".
- **Remembers you**: every few messages the character updates a short private notebook about you (people, plans, worries, wins, likes;
  never passwords, card or ID numbers) and brings things up later ("how did your interview go?"). It also notices how long you were away.
  The notebook is encrypted on the phone like the chat, and is erased by Clear chat / Delete all my data.
- **How she / he talks**: like the real person: Amma asks if you ate and slept, Nanna is calm and protective, a sibling teases and
  protects. They listen first, support you, and if you are wrong they say so kindly ("this was your mistake") and help you fix it.
- **Languages**: the reply comes in whatever language you speak or type (any of your chosen ones, in the same script you use).
  Tap the mic to talk (your phone's speech recognition) and replies are read out in that language when the phone has that voice installed.
- **Text mode and Voice mode**: two buttons under the name switch between them any time.
  - **Text**: type, or tap the mic for one spoken message. Replies can be read aloud (speaker icon).
  - **Voice**: a hands-free call. Tap Voice (the first time it asks for the microphone), then just talk. She listens, thinks, answers out loud, and
    listens again by herself. Tap the circle while she speaks to interrupt and talk; tap it while listening to pause; the keyboard button goes back
    to text; the red button ends the call. If it stays quiet for a while it pauses and waits for a tap. While Voice mode is open the "Vega" wake word
    is off so the two never fight over the microphone, and it resumes when you leave. Your words and her replies still appear in the text chat.
- **Quick feelings**: tap Happy, Sad, Stressed, Tired, Missing you or Need advice. The chat greets you when you open it.
- **Privacy**: profile and chat are stored only inside the app, encrypted with the phone's secure Keystore key, excluded from backups and
  never put in the assistant's long-term memory or reply cache. Screenshots are blocked on the chat and it never shows on the lock screen.
  Each reply is written by Gemini, so your latest messages are sent to Gemini with your own key; nothing else leaves the phone.
  Menu > Delete all my data erases it all, and "Wipe all data" in Settings erases it too.


---------------------------------------------------------------------------------------------------

## Louder, bass-rich voice (Bluetooth, earbuds, phone speaker)

Everything she SAYS (assistant replies, companion voice chat, reminders, caller names, Draw and Ask answers) now plays at full speech volume
with extra loudness, bass and clarity. The sound profile is picked automatically from where the audio is going:

| Output | What you get |
|--------|--------------|
| **Bluetooth** (earbuds, headphones, car, speaker) | Deep bass (strong BassBoost + low-end EQ), clear voice, about +6 dB louder |
| **Wired / USB earphones** | The same bass-rich sound, a little gentler (+5 dB) |
| **Phone speaker** | About +8 dB louder, warm 120-300 Hz and clear 2-5 kHz. Deep sub-bass is deliberately not boosted: a phone speaker cannot play it and it would only crackle |

Say **"voice boost max"** for the strongest setting (+9 to +12 dB; on the phone speaker it also lifts the media volume to about 80%),
**"voice boost loud"** (default) or **"voice boost off"** for normal sound.
Earbud and headphone boost is always kept lower than the speaker boost, because loud sound close to the ear can damage hearing.
This does not change your music or videos: those use the separate 3D sound feature ("3D sound on", "music mode").

## v18 – instant media commands & "listen to me only"

* **Next / previous / pause / resume / repeat** (with or without "Vega") now go straight to the player:
  cached media sessions (no lookup), the voiceprint check runs in parallel with the "is something playing" check,
  no main-thread hop for music/video players, and the command runs before any other parser or reply.
  Bare "next"/"previous" from speech-to-text fire 150 ms after the words stop changing (was 230 ms).
* **"Hey Vega" over music/video:** the player is paused only while Vega listens (and is restored afterwards, or skipped / paused by
  what you say), so only your voice reaches the recogniser. With Bluetooth earbuds (Android 12+) the earbud microphone is used.
* **Own voice:** the mic is never opened while Vega is still talking; the tail wait after her speech is longer on the phone speaker
  (480 ms) than on earbuds (300 ms); her echo is ignored by the instant-command matcher too.
* Needs Notification Access (media control) and, for Reels/Shorts, Accessibility – as before.

### Earbud-style sound (voice commands)
* "Signature sound" / "boAt sound" (default): punchy beat, soft smooth vocals, wide stage on earbuds, lower limiter ceiling so it is never harsh.
* "Bass boost", "vocal boost" / "soft vocals", "balanced sound", "treble boost", "equalizer" (lists them). "More beat" / "less beat" still work.
* "Gaming mode" / "low latency mode" (off: "gaming mode off"): turns off the effects that add delay. Bluetooth lag itself is set in the earbuds' app.
* "Noise cancellation", "transparency", "fit test", "firmware update", "tap controls": opens the earbuds' own app (or Bluetooth settings).
  Android does not let another app change those, they use the earbud maker's private protocol.

### Branded earbuds (Sony, boAt, JBL, Bose, Jabra, Sennheiser, Soundcore, Nothing, realme, OnePlus, Samsung)
Vega reads the name of the connected Bluetooth earbuds and opens that maker's app for ANC, transparency, fit test, tap controls and
firmware. Vega's EQ/3D sound runs on top of the earbuds' own tuning. If you prefer the maker's tuning alone (Sony 360 Reality, JBL Personi-Fi...),
say "3D sound off" or "balanced sound".

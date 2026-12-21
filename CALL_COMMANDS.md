# Voice commands for normal phone calls

These work during a real call (and, with the word "call" in them, also outside one so you get an honest "No active call" answer).
Say them with the assistant's name ("Vega, put the call on hold") or, for short commands of up to 4 words, without it.
Several ways of saying each are understood, plus Hindi / Hinglish, Telugu (script and English letters), Tamil, Kannada, Malayalam, Marathi and Bengali.

| Command | Examples |
|---|---|
| Hang up | hang up, end the call, cut the call, disconnect, call kaat do, call cut cheyyi, కాల్ కట్ చెయ్యి, कॉल काट दो |
| Mute / Unmute | mute, mute me, mic off, mute karo, మ్యూట్ చెయ్యి, म्यूट करो / unmute, mic on, mute hatao, mute teeseyyi |
| Hold / Resume | hold the call, put it on hold, hold karo, హోల్డ్ లో పెట్టు, होल्ड पर रखो / resume the call, take it off hold, unhold, hold hatao |
| Speaker / Earpiece | speaker on, put it on speaker, speaker off, switch to earpiece, स्पीकर चालू करो, స్పీకర్ ఆన్ చెయ్యి |
| Conference | conference call, merge the calls, conference karo, merge cheyyi |
| Add a call | add call, add another call, add call to Ravi, "Vega, call Ravi" (during a call) |
| Swap calls | swap calls, switch calls |
| Video | video call, switch to video (opens WhatsApp video for the caller's number) |

Safety rules: negations ("don't hang up") and things said to the caller ("you are on mute", "hold on a second") are ignored; long sentences without the assistant's name are ignored.
During a call the assistant stays silent (the caller would hear it): you get a short buzz (one = done, two = could not) and a message on the screen.
Hold, conference and swap need Vega to be the default phone app (or the phone's own call screen to be open for the Accessibility fallback); if not, the message says so.
The call screen also has a new Swap button, next to Add call, Conference and Video.

## When do call voice commands actually work? (researched)

Android rule (developer.android.com/media/platform/sharing-audio-input): during a voice call the call always gets the microphone;
an ordinary app, and the phone's speech recogniser, get silence; only an Accessibility service may keep capturing. Before this change
the app tried to hear commands with the phone's speech recogniser during calls, which on Android 10+ hears nothing.

What the app does now:
1. The offline word spotter inside the wake-word service (the same app that runs the Accessibility service) keeps listening during a call
   with the VOICE_RECOGNITION source (never VOICE_COMMUNICATION, which is silenced) and reacts to these words, with no wake name:
   hang up / end call / cut call / disconnect, mute, unmute, hold call / on hold, unhold / resume call / off hold,
   speaker on / speakerphone, speaker off / earpiece, conference / merge calls, swap calls, video call, add call / another call.
   Because it knows English words, it also works inside Hindi / Telugu / Tamil sentences ("mute karo", "call cut cheyyi").
2. The longer natural-language and multi-language parser (CallVoiceCommands) is used for typed commands, for commands after the wake name,
   and as a fallback when the spotter is being silenced (detected from the recording callback and from exact-zero audio).
3. During a call nothing is spoken (the caller would hear it): one buzz = done, two = could not, plus a message on the screen.

Conditions for it to work:
| Condition | Needed for |
|---|---|
| Accessibility service of this app switched ON | any voice command during a call (the call screen shows a hint if it is off) |
| Microphone permission + the wake-word service running | the word spotter |
| Vega is the default phone app | hold, resume, conference/merge, swap, speaker switching on most phones |
| Phone's own call screen open + Accessibility ON | same actions through button presses (fallback; labels are matched in English) |
| ANSWER_PHONE_CALLS permission | hang up / answer without being the phone app |
| Voiceprint enrolled ("Only my voice") | needed for any command except "speaker off" while the LOUDSPEAKER is on, because the caller's voice would reach the microphone |
| Earpiece / headset in use | commands work for the owner's voice without a voiceprint |

Known limits: "hold" alone is deliberately NOT a spotter word ("hold on a second" is said to the caller). Android ignores AudioManager's speaker switch
during cellular calls, so the speaker switch needs the phone-app role or the Accessibility fallback. Words in other languages that are not English loanwords
are not heard by the spotter during a call (only by the fallback parser, which Android may silence).

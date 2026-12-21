package com.vega.assistant.companion

import android.content.Context
import com.vega.assistant.core.KeystoreCryptoManager
import org.json.JSONArray
import org.json.JSONObject
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vega.assistant.core.SettingsDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// --- Merged from CompanionStore.kt ---
/**
 * Everything Loneliness mode keeps lives ONLY inside this app, in a private file, encrypted with the phone's
 * hardware-backed Keystore key (AES-GCM). Nothing is written to shared storage, logs, the reply cache or the
 * assistant's long-term memory, and the app has allowBackup=false, so it never leaves the phone in a backup either.
 */
object CompanionStore {
    private const val PREFS = "companion_private_v1"
    private const val K_ENABLED = "enabled"
    private const val K_SPEAK = "speak"
    private const val K_PROFILE = "profile_enc"
    private const val K_CHAT = "chat_enc"
    private const val K_MEMORY = "memory_enc"
    private const val MAX_MESSAGES = 200

    private val crypto: KeystoreCryptoManager by lazy { KeystoreCryptoManager() }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** When the character last suggested a break / real-life time (so it is never repeated within a few hours). */
    fun lastBalanceNudgeAt(ctx: Context): Long = prefs(ctx).getLong("balance_nudge_at", 0L)
    fun setLastBalanceNudgeAt(ctx: Context, t: Long) { prefs(ctx).edit().putLong("balance_nudge_at", t).apply() }
    fun lastStepNudgeAt(ctx: Context): Long = prefs(ctx).getLong("step_nudge_at", 0L)
    fun setLastStepNudgeAt(ctx: Context, t: Long) { prefs(ctx).edit().putLong("step_nudge_at", t).apply() }
    fun lastReflectAt(ctx: Context): Long = prefs(ctx).getLong("reflect_at", 0L)
    fun setLastReflectAt(ctx: Context, t: Long) { prefs(ctx).edit().putLong("reflect_at", t).apply() }

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ENABLED, false)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(K_ENABLED, on).apply()
    }

    fun isSpeakOn(ctx: Context): Boolean = prefs(ctx).getBoolean(K_SPEAK, true)

    fun setSpeakOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(K_SPEAK, on).apply()
    }

    /** The phone voice the user picked for one character in one language, e.g. key "AMMA_te". */
    fun voiceChoice(ctx: Context, key: String): String? = prefs(ctx).getString("voice_$key", null)

    fun setVoiceChoice(ctx: Context, key: String, voiceName: String) {
        prefs(ctx).edit().putString("voice_$key", voiceName).apply()
    }

    private fun genderOrNull(v: String): CompanionGender? = CompanionGender.values().firstOrNull { it.name == v }

    // ---- "reach out first" settings. OFF by default: the character never messages on its own unless the user turns this on. ----
    private const val K_REACH = "reach_out_first"
    private const val K_PER_DAY = "reach_per_day"
    private const val K_UNANSWERED = "nudges_unanswered"
    private const val K_LAST_NUDGE = "last_nudge_at"
    private const val K_NUDGE_DAY = "nudge_day"
    private const val K_NUDGE_TODAY = "nudge_today"

    /** Ids of the care questions asked lately (newest last), so the character does not ask the same thing every day. */
    fun recentCare(ctx: Context): List<String> =
        prefs(ctx).getString("care_recent", "").orEmpty().split(",").filter { it.isNotBlank() }
    fun addCare(ctx: Context, id: String) {
        val list = (recentCare(ctx) + id).takeLast(7)
        prefs(ctx).edit().putString("care_recent", list.joinToString(",")).apply()
    }

    /** A scheduled message that could not be written (slow network) is retried a little later, at most twice a day. */
    fun retriesToday(ctx: Context, dayNumber: Long): Int =
        if (prefs(ctx).getLong("retry_day", -1L) == dayNumber) prefs(ctx).getInt("retry_n", 0) else 0
    fun addRetry(ctx: Context, dayNumber: Long) {
        prefs(ctx).edit().putLong("retry_day", dayNumber).putInt("retry_n", retriesToday(ctx, dayNumber) + 1).apply()
    }

    /** The natural online voice (Gemini speech). On by default; it quietly falls back to the phone's voice when it cannot work. */
    fun cloudVoice(ctx: Context): Boolean = prefs(ctx).getBoolean("cloud_voice", true)
    fun setCloudVoice(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("cloud_voice", on).apply() }

    /** Evening "call" notification instead of a text. OFF by default and only possible when "reach out first" is on. */
    /** When the character reaches out first, also SAY it out loud (only when the phone is not silent, in Do Not Disturb, in a call or playing music). ON by default. */
    fun speakNudges(ctx: Context): Boolean = prefs(ctx).getBoolean("speak_nudges", true)
    fun setSpeakNudges(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("speak_nudges", on).apply() }
    fun callMe(ctx: Context): Boolean = prefs(ctx).getBoolean("call_me", false)
    fun setCallMe(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("call_me", on).apply() }

    fun phrasesJson(ctx: Context, key: String): String? = prefs(ctx).getString("phr_$key", null)
    fun savePhrasesJson(ctx: Context, key: String, json: String) { prefs(ctx).edit().putString("phr_$key", json).apply() }

    /** Voice is the main way to talk: the chat opens straight into a call. Turn off to open the text chat instead. */
    fun voiceFirst(ctx: Context): Boolean = prefs(ctx).getBoolean("voice_first", true)
    fun setVoiceFirst(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("voice_first", on).apply() }

    fun reachOutFirst(ctx: Context): Boolean = prefs(ctx).getBoolean(K_REACH, false)
    fun setReachOutFirst(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(K_REACH, on).apply() }

    /** 1 = a gentle single message a day, 2 = morning and evening. Never more. */
    fun nudgesPerDay(ctx: Context): Int = prefs(ctx).getInt(K_PER_DAY, 1).coerceIn(1, 2)
    fun setNudgesPerDay(ctx: Context, n: Int) { prefs(ctx).edit().putInt(K_PER_DAY, n.coerceIn(1, 2)).apply() }

    /** First messages the user has not answered yet. At the limit the character goes quiet until the user writes again. */
    fun unansweredNudges(ctx: Context): Int = prefs(ctx).getInt(K_UNANSWERED, 0)
    fun resetUnanswered(ctx: Context) {
        if (prefs(ctx).getInt(K_UNANSWERED, 0) != 0) prefs(ctx).edit().putInt(K_UNANSWERED, 0).apply()
    }
    fun lastNudgeAt(ctx: Context): Long = prefs(ctx).getLong(K_LAST_NUDGE, 0L)

    /** How many first messages were already sent today (day number = millis / 86 400 000 in local time). */
    fun sentToday(ctx: Context, dayNumber: Long): Int =
        if (prefs(ctx).getLong(K_NUDGE_DAY, -1L) == dayNumber) prefs(ctx).getInt(K_NUDGE_TODAY, 0) else 0

    fun recordNudge(ctx: Context, now: Long, dayNumber: Long) {
        val today = sentToday(ctx, dayNumber)
        prefs(ctx).edit()
            .putLong(K_LAST_NUDGE, now).putLong(K_NUDGE_DAY, dayNumber).putInt(K_NUDGE_TODAY, today + 1)
            .putInt(K_UNANSWERED, prefs(ctx).getInt(K_UNANSWERED, 0) + 1).apply()
    }

    /** Adds one message from outside the chat screen (the scheduled first message), without losing what the chat already holds. */
    @Synchronized
    fun appendMessage(ctx: Context, m: CompanionMessage) {
        saveMessages(ctx, loadMessages(ctx) + m)
    }

    fun loadProfile(ctx: Context): CompanionProfile? {
        val enc = prefs(ctx).getString(K_PROFILE, null) ?: return null
        val raw = crypto.decrypt(enc)
        if (raw.isBlank()) return null
        return try {
            val o = JSONObject(raw)
            val langs = o.optJSONArray("languages")
            val list = ArrayList<String>()
            if (langs != null) {
                for (i in 0 until langs.length()) {
                    val n = langs.optString(i)
                    if (n.isNotBlank()) list.add(n)
                }
            }
            val type = try {
                CompanionType.valueOf(o.optString("type", CompanionType.AMMA.name))
            } catch (e: IllegalArgumentException) {
                CompanionType.AMMA
            }
            CompanionPolicy.sanitize(
                CompanionProfile(
                    userName = o.optString("userName"),
                    characterName = o.optString("characterName"),
                    type = type,
                    age = o.optInt("age", 0),
                    languages = if (list.isEmpty()) listOf("English") else list,
                    profession = o.optString("profession"),
                    romanticMode = o.optBoolean("romantic", false),
                    userGender = genderOrNull(o.optString("userGender")),
                    characterGender = genderOrNull(o.optString("characterGender"))
                )
            )
        } catch (e: Exception) {
            null
        }
    }

    fun saveProfile(ctx: Context, p: CompanionProfile) {
        val o = JSONObject()
            .put("userName", p.userName)
            .put("characterName", p.characterName)
            .put("type", p.type.name)
            .put("age", p.age)
            .put("languages", JSONArray(p.languages))
            .put("profession", p.profession)
            .put("romantic", p.romanticMode)
            .put("userGender", p.userGender?.name ?: "")
            .put("characterGender", p.characterGender?.name ?: "")
        val enc = crypto.encrypt(o.toString())
        if (enc.isNotBlank()) prefs(ctx).edit().putString(K_PROFILE, enc).apply()
    }

    fun loadMessages(ctx: Context): List<CompanionMessage> {
        val enc = prefs(ctx).getString(K_CHAT, null) ?: return emptyList()
        val raw = crypto.decrypt(enc)
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<CompanionMessage>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("t")
                if (text.isBlank()) continue
                out.add(CompanionMessage(o.optBoolean("u", false), text, o.optLong("ts", 0L), o.optString("sp").ifBlank { null }))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveMessages(ctx: Context, list: List<CompanionMessage>) {
        val arr = JSONArray()
        list.takeLast(MAX_MESSAGES).forEach { m ->
            arr.put(JSONObject().put("u", m.fromUser).put("t", m.text).put("ts", m.time).put("sp", m.speaker ?: ""))
        }
        val enc = crypto.encrypt(arr.toString())
        if (enc.isNotBlank()) prefs(ctx).edit().putString(K_CHAT, enc).apply()
    }

    /** What the character remembers about the user (short notes), encrypted like the chat. */
    fun loadMemory(ctx: Context): String {
        val enc = prefs(ctx).getString(K_MEMORY, null) ?: return ""
        return try { crypto.decrypt(enc) } catch (e: Exception) { "" }
    }

    fun saveMemory(ctx: Context, notes: String) {
        if (notes.isBlank()) { prefs(ctx).edit().remove(K_MEMORY).apply(); return }
        val enc = crypto.encrypt(notes)
        if (enc.isNotBlank()) prefs(ctx).edit().putString(K_MEMORY, enc).apply()
    }

    fun clearChat(ctx: Context) {
        prefs(ctx).edit().remove(K_CHAT).remove(K_MEMORY).apply()
    }

    /** Deletes the profile, the conversation and every setting of this mode. */
    fun wipe(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}

// --- Merged from CompanionViewModel.kt ---
class CompanionViewModel(app: Application) : AndroidViewModel(app) {
    private val appCtx = app.applicationContext
    private val settingsStore = SettingsDataStore(app, KeystoreCryptoManager())

    var profile by mutableStateOf<CompanionProfile?>(null)
        private set
    var enabled by mutableStateOf(false)
        private set
    var speakReplies by mutableStateOf(true)
        private set
    var reachOut by mutableStateOf(false)
        private set
    var nudgesPerDay by mutableStateOf(1)
        private set
    var callMe by mutableStateOf(false)
        private set
    /** Family or friends added to the current call (a group call). Cleared when the call ends. */
    var guests by mutableStateOf<List<CompanionType>>(emptyList())
        private set
    /** The last reply split by speaker, so the screen can give each person their own voice. */
    var lastLines by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var cloudVoice by mutableStateOf(true)
        private set
    var thinking by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    val messages = mutableStateListOf<CompanionMessage>()

    /** Goes up each time a complete reply (all its bubbles) has arrived; the screen reads [lastReply] aloud then. */
    var replySeq by mutableStateOf(0)
        private set
    var lastReply by mutableStateOf("")
        private set
    var lastReplyAt by mutableStateOf(0L)
        private set

    private var lastGreetAt = 0L
    private var memory = ""
    private var userMsgsSinceMemory = 0
    private var memoryBusy = false
    private var followUpNeeded = false
    /** An offer the character made ("shall I order biryani?") that waits for the user's yes or no. Nothing runs without that yes. */
    var pendingAction by mutableStateOf<CompanionActions.Action?>(null)
        private set
    /** Set by the screen: hands a task to the phone assistant (the same one that runs "order ... on Swiggy" by voice). */
    var taskRunner: ((String, (String) -> Unit) -> Unit)? = null
    private var notifyWhenDone = false
    private var userTurnsSinceOffer = 99
    /** "Just listen" mode: until this time the character only listens and comforts, with no advice or fixing. */
    private var listenUntil = 0L
    private var userTurnsSinceCare = 99   // starts high so the first reply of a visit can already carry a caring question

    init {
        profile = CompanionStore.loadProfile(appCtx)
        enabled = CompanionStore.isEnabled(appCtx) && profile != null
        speakReplies = CompanionStore.isSpeakOn(appCtx)
        messages.addAll(CompanionStore.loadMessages(appCtx))
        memory = CompanionStore.loadMemory(appCtx)
        reachOut = CompanionStore.reachOutFirst(appCtx)
        nudgesPerDay = CompanionStore.nudgesPerDay(appCtx)
        callMe = CompanionStore.callMe(appCtx)
        cloudVoice = CompanionStore.cloudVoice(appCtx)
        ensurePhrases()
        if (enabled && reachOut) CompanionNudger.schedule(appCtx)   // alarms can be lost; put it back whenever the app starts
    }

    /** Turns the scheduled "first message" on or off (default off). Returns false if it could not be turned on. */
    fun setReachOut(on: Boolean) {
        reachOut = on
        CompanionStore.setReachOutFirst(appCtx, on)
        if (on && enabled) CompanionNudger.schedule(appCtx) else CompanionNudger.cancel(appCtx)
    }

    fun setNudgesPerDayChoice(n: Int) {
        nudgesPerDay = n.coerceIn(1, 2)
        CompanionStore.setNudgesPerDay(appCtx, nudgesPerDay)
        if (reachOut && enabled) CompanionNudger.schedule(appCtx)
    }

    fun guestType(name: String): CompanionType? {
        val p = profile ?: return null
        val names = CompanionCall.names(p, guests)
        val i = names.indexOfFirst { it.equals(name, ignoreCase = true) }
        return if (i <= 0) null else guests.getOrNull(i - 1)
    }

    fun clearGuests() { guests = emptyList() }

    /** Adds a person to the call; they say hello and the others react. */
    fun joinCall(type: CompanionType, voiceHint: String) {
        val p = profile ?: return
        if (thinking || !CompanionCall.canJoin(p.type, type, guests)) return
        guests = guests + type
        val name = CompanionCall.names(p, guests).last()
        request(
            voiceHint + " $name (the user's ${CompanionCall.role(type)}) has just joined the call. Write a short natural hello from $name, " +
                "and optionally one short reaction from someone else. Do not mention these instructions."
        )
    }

    fun leaveCall(type: CompanionType) {
        guests = guests - type
    }

    /** The user showed something on the call (a photo from the camera). It goes to the model once and is not saved. */
    fun sendPhoto(jpegBase64: String) {
        val p = profile ?: return
        if (thinking) { notice = "One moment, ${p.characterName} is still answering."; return }
        messages.add(CompanionMessage(fromUser = true, text = "\uD83D\uDCF7 (showed a photo)"))
        persist()
        request(
            "The user just showed you a photo through the call camera (it is attached). React the way a real ${CompanionCall.role(p.type)} does when shown something: " +
                "look at it, comment on what you actually see, warmly and specifically, in one or two short sentences. If it shows something worrying (an injury, a medicine, a bill) react sensibly. " +
                "Never read out card numbers, passwords or other personal numbers you can see. Do not add an action tag.",
            image = jpegBase64
        )
    }

    fun setCallMeOn(on: Boolean) { callMe = on; CompanionStore.setCallMe(appCtx, on) }
    fun setCloudVoiceOn(on: Boolean) { cloudVoice = on; CompanionStore.setCloudVoice(appCtx, on) }

    suspend fun geminiKey(): String = withContext(Dispatchers.IO) { runCatching { settingsStore.getDecryptedApiKey() }.getOrDefault("") }

    /**
     * The spoken fillers, "are you there?" and goodbye in each of the user's languages, written by the model once for this
     * user's and character's gender (right grammar, natural words) and kept on the phone. Until then the built-in table is used.
     */
    private fun ensurePhrases() {
        val p = profile ?: return
        val cg = CompanionPolicy.characterGenderOf(p)
        for (lang in p.languages.take(3)) {
            val key = "v2_${lang}_${p.userGender?.name ?: "x"}_${cg?.name ?: "x"}"
            val saved = CompanionStore.phrasesJson(appCtx, key)
            val parsed = saved?.let { CompanionPhrases.parse(it) }
            if (parsed != null) { CompanionPhrases.install(lang, parsed.fillers, parsed.areYouThere, parsed.goodbye, parsed.hold, parsed.back, parsed.muted); continue }
            viewModelScope.launch(Dispatchers.IO) {
                val apiKey = runCatching { settingsStore.getDecryptedApiKey() }.getOrDefault("")
                if (apiKey.isBlank()) return@launch
                val model = runCatching { settingsStore.settingsFlow.first().geminiModel }.getOrDefault("gemini-2.5-flash")
                val json = CompanionEngine.generatePhrases(lang, p, apiKey, model) ?: return@launch
                val ok = CompanionPhrases.parse(json) ?: return@launch
                CompanionStore.savePhrasesJson(appCtx, key, json)
                CompanionPhrases.install(lang, ok.fillers, ok.areYouThere, ok.goodbye, ok.hold, ok.back, ok.muted)
            }
        }
    }

    /** A scheduled message may have arrived while the app was in the background: show it. */
    fun reloadFromStore() {
        if (thinking) return
        val stored = CompanionStore.loadMessages(appCtx)
        if (stored.size != messages.size || stored.lastOrNull()?.time != messages.lastOrNull()?.time) {
            messages.clear()
            messages.addAll(stored)
        }
    }

    fun saveProfile(p: CompanionProfile) {
        val safe = CompanionPolicy.sanitize(p)
        CompanionStore.saveProfile(appCtx, safe)
        CompanionStore.setEnabled(appCtx, true)
        profile = safe
        enabled = true
        ensurePhrases()
    }

    fun setCompanionEnabled(on: Boolean) {
        enabled = on && profile != null
        CompanionStore.setEnabled(appCtx, enabled)
        if (enabled && reachOut) CompanionNudger.schedule(appCtx) else CompanionNudger.cancel(appCtx)
    }

    fun setSpeak(on: Boolean) {
        speakReplies = on
        CompanionStore.setSpeakOn(appCtx, on)
    }

    fun postNotice(text: String?) {
        notice = text
    }

    /** Hands the agreed task to the phone assistant. When it ends, the character tells the user what happened, in its own voice. */
    private fun runOffer(a: CompanionActions.Action) {
        val runner = taskRunner
        if (runner == null) { notice = "I could not start that on your phone right now."; return }
        runner(a.goal()) { result -> viewModelScope.launch { taskFinished(a, result) } }
    }

    private suspend fun taskFinished(a: CompanionActions.Action, result: String) {
        var waited = 0
        while (thinking && waited < 30_000) { delay(500); waited += 500 }
        if (profile == null || !enabled || thinking) return
        notifyWhenDone = true   // the user is probably in the other app: a notification tells them
        val report = result.take(240).replace('"', '\'')
        request(
            "The phone just finished the task the user agreed to (${a.title()}). What the phone reported: \"$report\". " +
                "In one or two short, natural sentences in your own voice, tell them what happened. If it was an order and it stopped before payment, remind them to confirm and pay themselves. " +
                "Never say it is paid or delivered unless the report says so. If the report says something went wrong, say so kindly. Do not add an action tag."
        )
    }

    /** Tap on the offer card: the same as saying yes or no. */
    fun answerAction(yes: Boolean) {
        val a = pendingAction ?: return
        pendingAction = null
        if (yes) runOffer(a)
        send(if (yes) "Yes, please do it." else "No, not now.", CompanionActions.answerHint(a, yes))
    }

    fun send(text: String, hint0: String? = null) {
        val clean = text.trim()
        if (clean.isEmpty() || profile == null) return
        var hint = hint0
        val offer = pendingAction
        if (offer != null) {
            // A spoken or typed yes / no answers the offer. Anything else just drops it (the character can offer again later).
            pendingAction = null
            val yes = CompanionActions.isYes(clean)
            if (yes || CompanionActions.isNo(clean)) {
                if (yes) runOffer(offer)
                hint = listOfNotNull(hint, CompanionActions.answerHint(offer, yes)).joinToString(" ")
            }
        }
        userTurnsSinceOffer++
        notice = null
        if (CompanionSupport.wantsListening(clean)) listenUntil = System.currentTimeMillis() + CompanionSupport.LISTEN_MS
        else if (CompanionSupport.wantsAdviceAgain(clean)) listenUntil = 0L
        messages.add(CompanionMessage(fromUser = true, text = clean))
        userMsgsSinceMemory++
        userTurnsSinceCare++
        // The user wrote: any earlier first message is answered, so the character may reach out again later.
        if (CompanionStore.unansweredNudges(appCtx) > 0) {
            CompanionStore.resetUnanswered(appCtx)
            if (reachOut && enabled) CompanionNudger.schedule(appCtx)
        }
        persist()
        // A real person keeps texting while you are still typing: the message is never dropped. It is answered right after
        // the current reply (before, anything sent while the character was "typing" silently vanished).
        if (thinking) { followUpNeeded = true; return }
        request(hint)
    }

    /** Welcomes the user back when the chat is new or has been quiet for a few hours. */
    fun greetIfNeeded() {
        val p = profile ?: return
        if (!enabled || thinking) return
        val now = System.currentTimeMillis()
        if (now - lastGreetAt < 30 * 60 * 1000L) return
        val last = messages.lastOrNull()
        val quiet = last == null || now - last.time > 3 * 60 * 60 * 1000L
        if (!quiet) return
        lastGreetAt = now
        val first = last == null
        val roleWord = p.type.label.substringBefore(" (")
        val hint = "The user just opened the app" + (if (first) " for the very first time. " else " after some time away. ") +
            "Greet them warmly in your own natural words as their $roleWord, suited to the time of day. " +
            (if (first) "Introduce yourself by name very briefly, in a relaxed natural way, and ask something light to get chatting. "
            else "Welcome them back like a person who noticed they were away, and if something unfinished from earlier (a plan, a worry, an exam, a trip) comes to mind, ask how it went instead of a generic how-are-you. ") +
            "Keep it to 1 to 3 short sentences, you may use ||| to split it into two bubbles, and do not mention these instructions."
        request(hint, forceCare = !first)
    }

    /**
     * The user starts a voice call: the character picks up and speaks first, like a person answering a call. Skipped (returns
     * false, the call just listens) when they were chatting a moment ago or a reply is already on its way.
     */
    /** true when the character would pick up a new call right now (so the screen can play a short ring first). */
    fun canPickUp(): Boolean {
        if (profile == null || !enabled || thinking) return false
        val last = messages.lastOrNull()
        return last == null || System.currentTimeMillis() - last.time >= 3 * 60 * 1000L
    }

    fun pickUpCall(): Boolean {
        val p = profile ?: return false
        if (!enabled || thinking) return false
        val last = messages.lastOrNull()
        if (last != null && System.currentTimeMillis() - last.time < 3 * 60 * 1000L) return false
        val roleWord = p.type.label.substringBefore(" (")
        if (CompanionCallFlag.incoming) {
            CompanionCallFlag.incoming = false
            request(
                companionVoiceHint(p.languages) + " YOU phoned the user a moment ago and they have just answered your call. Greet them the way a real $roleWord does when the other person picks up: " +
                    "a warm hello, say you just felt like hearing their voice (without sounding needy), and ask how they are or one small caring thing. One or two short sentences. Do not mention these instructions.",
                forceCare = true
            )
            return true
        }
        request(
            companionVoiceHint(p.languages) + " The user has just called you and you picked up. Answer the call the way a real $roleWord would answer a call from someone they love: " +
                "a warm hello in your own natural words with a small, believable reaction to the time of day" +
                (if (last == null) ", and introduce yourself by name very briefly." else " or to how long it has been since you last spoke.") +
                " One short sentence. Do not mention these instructions.",
            forceCare = last != null
        )
        return true
    }

    private fun request(hint: String?, forceCare: Boolean = false, image: String? = null) {
        val p = profile ?: return
        thinking = true
        // What a real person in this role would ask right now (eaten? reached home? took the medicine?). One topic at a time, never during a crisis.
        val lastUserNow = messages.lastOrNull { it.fromUser }?.text.orEmpty()
        var careText = ""
        if ((forceCare || userTurnsSinceCare >= 3) && !CompanionSafety.looksLikeCrisis(lastUserNow)) {
            val cal = java.util.Calendar.getInstance()
            val topic = CompanionCare.pick(
                p.type, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.DAY_OF_WEEK),
                CompanionStore.recentCare(appCtx), kotlin.random.Random.nextInt(1000)
            )
            if (topic != null) {
                careText = topic.ask
                CompanionStore.addCare(appCtx, topic.id)
                userTurnsSinceCare = 0
            }
        }
        val primaryInfo = COMPANION_LANGUAGES.firstOrNull { it.name == p.languages.firstOrNull() }
        val engineHint = hint ?: if (speakReplies && primaryInfo != null && primaryInfo.script != "latin") companionSpokenHint(primaryInfo.name) else null
        val snapshot = messages.toList()
        // time since the previous message (the one before the user's newest), so the character can notice an absence
        val prevTime = snapshot.dropLast(if (snapshot.lastOrNull()?.fromUser == true) 1 else 0).lastOrNull()?.time
        val gapText = if (prevTime == null || prevTime <= 0L) "" else CompanionText.gapWords(System.currentTimeMillis() - prevTime)
        val memNow = memory
        // v18: situation rules for THIS reply only (never stored): "just listen" mode and a gentle push toward real life.
        val nowMs = System.currentTimeMillis()
        val inCrisisNow = CompanionSafety.looksLikeCrisis(lastUserNow)
        val chatTurn = hint == null || hint.startsWith("This is a live voice call")
        val extraParts = ArrayList<String>()
        var nudgedThisReply = false
        if (!inCrisisNow && nowMs < listenUntil) extraParts.add(CompanionSupport.listenRule(p.userName))
        if (!inCrisisNow && chatTurn &&
            CompanionSupport.shouldSuggestBreak(snapshot, nowMs, CompanionStore.lastBalanceNudgeAt(appCtx),
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))) {
            extraParts.add(CompanionSupport.balanceRule(p.userName))
            CompanionStore.setLastBalanceNudgeAt(appCtx, nowMs)
            nudgedThisReply = true
        }
        // v19: rules for feeling alone. One gentle thing per reply, never during a crisis, never when they asked to be only listened to.
        if (!inCrisisNow && chatTurn) {
            val hourNow = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            if (CompanionSupport.feelsAlone(lastUserNow)) {
                val canStep = !nudgedThisReply && nowMs >= listenUntil &&
                    CompanionSupport.shouldOfferStep(nowMs, CompanionStore.lastStepNudgeAt(appCtx))
                extraParts.add(CompanionSupport.lonelyRule(p.userName, canStep))
                if (canStep) CompanionStore.setLastStepNudgeAt(appCtx, nowMs)
            } else if (CompanionSupport.feelsOverwhelmed(lastUserNow)) {
                extraParts.add(CompanionSupport.calmRule(p.userName))
            } else if (!nudgedThisReply && nowMs >= listenUntil &&
                CompanionSupport.shouldReflect(hourNow, nowMs, CompanionStore.lastReflectAt(appCtx))) {
                extraParts.add(CompanionSupport.reflectRule(p.userName))
                CompanionStore.setLastReflectAt(appCtx, nowMs)
            }
            if (CompanionSupport.isLateNight(hourNow)) extraParts.add(CompanionSupport.nightRule(p.userName))
        }
        val extraText = extraParts.joinToString("\n")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val key = try { settingsStore.getDecryptedApiKey() } catch (e: Exception) { "" }
                val model = try { settingsStore.settingsFlow.first().geminiModel } catch (e: Exception) { "gemini-2.5-flash" }
                if (key.isBlank()) {
                    CompanionEngine.EngineResult(null, "NO_KEY")
                } else {
                    val now = SimpleDateFormat("EEEE, d MMMM yyyy, h:mm a", Locale.getDefault()).format(Date())
                    CompanionEngine.reply(p, snapshot, engineHint, key, model, now, memNow, gapText, careText, fast = hint?.startsWith("The phone just") == true,
                    group = CompanionCall.groupPrompt(p, guests), image = image, extra = extraText)
                }
            }
            // Safety net for the moments that matter most: if the person sounds like they may hurt themselves, they must never get
            // an error box, and the helpline must be in the answer even when the model forgot it.
            val lastUser = snapshot.lastOrNull { it.fromUser }?.text.orEmpty()
            val crisis = hint == null && CompanionSafety.looksLikeCrisis(lastUser)
            var reply = result.text
            if (reply == null && crisis) reply = CompanionSafety.crisisReply(p.userName)
            else if (reply != null && crisis && !CompanionSafety.mentionsHelp(reply)) reply = reply + " ||| " + CompanionSafety.helplineLine()
            if (reply != null) {
                // Hidden action tags are always removed. An offer is kept only for an adult, outside a crisis, not too often and not answering an offer.
                val canOffer = CompanionPolicy.isAdult(p.age) && !crisis && userTurnsSinceOffer >= 5 && pendingAction == null &&
                    hint?.startsWith("The user said") != true && hint?.startsWith("The phone just") != true
                val (cleanReply, offer) = CompanionActions.extract(reply, canOffer)
                reply = cleanReply.ifBlank { offer?.title() ?: reply }
                if (offer != null) { pendingAction = offer; userTurnsSinceOffer = 0 }
            }
            if (reply != null) {
                // Like real texting: a few short bubbles, each after a small "typing" pause.
                // In a group call the reply has one line per person ("Nanna: ..."); otherwise it is the usual bubbles from the one character.
                val inGroup = guests.isNotEmpty()
                val lines: List<Pair<String, String>> =
                    if (inGroup) CompanionCall.parseLines(reply, CompanionCall.names(p, guests)).ifEmpty { listOf(p.characterName to reply) }
                    else CompanionText.splitBubbles(reply).ifEmpty { listOf(reply) }.map { p.characterName to it }
                lines.forEachIndexed { i, (who, b) ->
                    if (i == 0) { if (hint == null) delay(CompanionText.readDelayMs(lastUser)) } else delay(CompanionText.typingDelayMs(b))
                    messages.add(CompanionMessage(fromUser = false, text = b, speaker = if (inGroup) who else null))
                    persist()
                }
                lastLines = lines
                lastReply = lines.joinToString(" ") { it.second }
                lastReplyAt = System.currentTimeMillis()
                replySeq++
                if (notifyWhenDone) { notifyWhenDone = false; CompanionNudger.postIfBackground(appCtx, p.characterName, lines.first().second) }
                maybeUpdateMemory()
            } else {
                notice = when (result.error) {
                    "NO_KEY" -> "Add your Gemini key in Settings so I can talk with you."
                    "NETWORK" -> "I can't reach the internet right now. Please try again in a moment."
                    "RATE" -> "I'm a little busy right now. Please try again in a moment."
                    "AUTH" -> "The Gemini key in Settings was not accepted. Please check it."
                    "SERVER" -> "I'm having trouble reaching my thoughts right now. Please try again in a moment."
                    "BLOCKED" -> "I didn't catch that properly. Tell me again, in your own words?"
                    else -> "Something went wrong. Please try again."
                }
            }
            thinking = false
            if (followUpNeeded) { followUpNeeded = false; request(null) }   // they wrote again meanwhile: answer that too
        }
    }

    /** Every few messages the character updates its private notes about the user, in the background. */
    /** Called when a voice call ends: a short call has few messages, but the character should still remember it. */
    fun flushMemory() = maybeUpdateMemory(2)

    private fun maybeUpdateMemory(minMsgs: Int = 5) {
        val p = profile ?: return
        if (memoryBusy || userMsgsSinceMemory < minMsgs) return
        memoryBusy = true
        userMsgsSinceMemory = 0
        val snap = messages.toList()
        val old = memory
        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    val key = try { settingsStore.getDecryptedApiKey() } catch (e: Exception) { "" }
                    if (key.isBlank()) null else {
                        val model = try { settingsStore.settingsFlow.first().geminiModel } catch (e: Exception) { "gemini-2.5-flash" }
                        CompanionEngine.updateMemory(p, old, snap, key, model)
                    }
                }
                if (updated != null) {
                    memory = updated
                    withContext(Dispatchers.IO) { CompanionStore.saveMemory(appCtx, updated) }
                }
            } finally {
                memoryBusy = false
            }
        }
    }

    private fun persist() {
        val snap = messages.toList()
        viewModelScope.launch(Dispatchers.IO) { CompanionStore.saveMessages(appCtx, snap) }
    }

    fun clearChat() {
        messages.clear()
        CompanionStore.clearChat(appCtx)
        memory = ""
        userMsgsSinceMemory = 0
        notice = null
    }

    /** Removes the profile, the conversation and the settings of this mode from the phone. */
    fun deleteEverything() {
        messages.clear()
        CompanionStore.wipe(appCtx)
        memory = ""
        userMsgsSinceMemory = 0
        profile = null
        enabled = false
        reachOut = false
        CompanionNudger.cancel(appCtx)
        notice = null
        lastGreetAt = 0L
    }
}

// --- Merged from CompanionModels.kt ---
/**
 * Loneliness mode: pure data + safety rules. No Android classes in this file so the rules can be unit tested.
 */
enum class CompanionType(val label: String, val emoji: String, val romantic: Boolean) {
    AMMA("Amma (Mother)", "\uD83D\uDC69", false),
    NANNA("Nanna (Father)", "\uD83D\uDC68", false),
    SISTER("Sister", "\uD83D\uDC67", false),
    BROTHER("Brother", "\uD83D\uDC66", false),
    BEST_FRIEND("Best friend", "\uD83E\uDD1D", false),
    GIRLFRIEND("Girlfriend", "\uD83D\uDC97", true),
    BOYFRIEND("Boyfriend", "\uD83D\uDC99", true)
}

data class CompanionLanguage(
    val name: String,
    val nativeName: String,
    val tag: String,
    val script: String
)

val COMPANION_LANGUAGES: List<CompanionLanguage> = listOf(
    CompanionLanguage("English", "English", "en-IN", "latin"),
    CompanionLanguage("Telugu", "\u0C24\u0C46\u0C32\u0C41\u0C17\u0C41", "te-IN", "telugu"),
    CompanionLanguage("Hindi", "\u0939\u093F\u0928\u094D\u0926\u0940", "hi-IN", "devanagari"),
    CompanionLanguage("Tamil", "\u0BA4\u0BAE\u0BBF\u0BB4\u0BCD", "ta-IN", "tamil"),
    CompanionLanguage("Kannada", "\u0C95\u0CA8\u0CCD\u0CA8\u0CA1", "kn-IN", "kannada"),
    CompanionLanguage("Malayalam", "\u0D2E\u0D32\u0D2F\u0D3E\u0D33\u0D02", "ml-IN", "malayalam"),
    CompanionLanguage("Marathi", "\u092E\u0930\u093E\u0920\u0940", "mr-IN", "devanagari"),
    CompanionLanguage("Bengali", "\u09AC\u09BE\u0982\u09B2\u09BE", "bn-IN", "bengali"),
    CompanionLanguage("Gujarati", "\u0A97\u0AC1\u0A9C\u0AB0\u0ABE\u0AA4\u0AC0", "gu-IN", "gujarati"),
    CompanionLanguage("Punjabi", "\u0A2A\u0A70\u0A1C\u0A3E\u0A2C\u0A40", "pa-IN", "gurmukhi"),
    CompanionLanguage("Urdu", "\u0627\u0631\u062F\u0648", "ur-IN", "arabic"),
    CompanionLanguage("Odia", "\u0B13\u0B21\u0B3C\u0B3F\u0B06", "or-IN", "odia"),
    CompanionLanguage("Spanish", "Espa\u00F1ol", "es-ES", "latin"),
    CompanionLanguage("French", "Fran\u00E7ais", "fr-FR", "latin"),
    CompanionLanguage("German", "Deutsch", "de-DE", "latin"),
    CompanionLanguage("Portuguese", "Portugu\u00EAs", "pt-BR", "latin"),
    CompanionLanguage("Arabic", "\u0627\u0644\u0639\u0631\u0628\u064A\u0629", "ar-SA", "arabic"),
    CompanionLanguage("Russian", "\u0420\u0443\u0441\u0441\u043A\u0438\u0439", "ru-RU", "cyrillic"),
    CompanionLanguage("Japanese", "\u65E5\u672C\u8A9E", "ja-JP", "japanese"),
    CompanionLanguage("Korean", "\uD55C\uAD6D\uC5B4", "ko-KR", "korean"),
    CompanionLanguage("Chinese", "\u4E2D\u6587", "zh-CN", "chinese")
)

/** Registration asks only this: male or female. It decides the character's voice, grammar and sensible defaults. */
enum class CompanionGender(val label: String) {
    MALE("Male"), FEMALE("Female");
    val opposite: CompanionGender get() = if (this == MALE) FEMALE else MALE
}

data class CompanionProfile(
    val userName: String,
    val characterName: String,
    val type: CompanionType,
    val age: Int,
    /** Language names in the order the user picked them; the first one is the main language. */
    val languages: List<String>,
    val profession: String,
    /** Only ever true for an adult (18+) who picked a girlfriend / boyfriend character and ticked the box. */
    val romanticMode: Boolean,
    /** The user's own gender (male / female). null only for profiles saved before this question existed. */
    val userGender: CompanionGender? = null,
    /** Only chosen for the Best friend character (both genders are offered). Every other character has a fixed gender. */
    val characterGender: CompanionGender? = null
)

data class CompanionMessage(
    val fromUser: Boolean,
    val text: String,
    val time: Long = System.currentTimeMillis(),
    /** Who said it in a group call (null in a normal one-to-one chat). */
    val speaker: String? = null
)

object CompanionPolicy {
    const val MIN_AGE = 13
    const val ADULT_AGE = 18
    const val MAX_AGE = 120

    fun isAdult(age: Int): Boolean = age >= ADULT_AGE

    /** Girlfriend / boyfriend characters are for adults only. Everyone 13+ can use the family and friend characters. */
    fun typeAllowed(type: CompanionType, age: Int): Boolean = !type.romantic || isAdult(age)

    fun romanticAllowed(type: CompanionType, age: Int): Boolean = type.romantic && isAdult(age)

    fun allowedTypes(age: Int): List<CompanionType> = CompanionType.values().filter { typeAllowed(it, age) }

    /** Amma / sister / girlfriend are women, Nanna / brother / boyfriend are men; a best friend takes the gender the user picked. */
    fun characterGenderOf(p: CompanionProfile): CompanionGender? = when (p.type) {
        CompanionType.AMMA, CompanionType.SISTER, CompanionType.GIRLFRIEND -> CompanionGender.FEMALE
        CompanionType.NANNA, CompanionType.BROTHER, CompanionType.BOYFRIEND -> CompanionGender.MALE
        CompanionType.BEST_FRIEND -> p.characterGender ?: p.userGender
    }

    /** The romantic character most people expect for a gender (they can still pick any other one). */
    fun defaultPartnerFor(user: CompanionGender): CompanionType =
        if (user == CompanionGender.MALE) CompanionType.GIRLFRIEND else CompanionType.BOYFRIEND

    /** Last line of defence: whatever the form sent, a minor never ends up with a romantic character or flirty mode. */
    fun sanitize(p: CompanionProfile): CompanionProfile {
        val safeType = if (typeAllowed(p.type, p.age)) p.type else CompanionType.BEST_FRIEND
        val romantic = p.romanticMode && romanticAllowed(safeType, p.age)
        return p.copy(
            userName = p.userName.trim().take(40),
            characterName = p.characterName.trim().take(40),
            profession = p.profession.trim().take(60),
            type = safeType,
            romanticMode = romantic
        )
    }
}

object CompanionLang {
    fun tagFor(languageName: String?): String =
        COMPANION_LANGUAGES.firstOrNull { it.name == languageName }?.tag ?: "en-IN"

    private fun scriptOf(c: Char): String? {
        val code = c.code
        return when {
            code in 0x0C00..0x0C7F -> "telugu"
            code in 0x0900..0x097F -> "devanagari"
            code in 0x0B80..0x0BFF -> "tamil"
            code in 0x0C80..0x0CFF -> "kannada"
            code in 0x0D00..0x0D7F -> "malayalam"
            code in 0x0980..0x09FF -> "bengali"
            code in 0x0A80..0x0AFF -> "gujarati"
            code in 0x0A00..0x0A7F -> "gurmukhi"
            code in 0x0B00..0x0B7F -> "odia"
            code in 0x0600..0x06FF -> "arabic"
            code in 0x0400..0x04FF -> "cyrillic"
            code in 0x3040..0x30FF -> "japanese"
            code in 0xAC00..0xD7AF -> "korean"
            code in 0x4E00..0x9FFF -> "chinese"
            c.isLetter() && code < 0x250 -> "latin"
            else -> null
        }
    }

    private val STOP = mapOf(
        "English" to setOf("the", "and", "is", "you", "to", "of", "it", "that", "in", "for", "my", "are", "was", "with", "have", "i", "me", "so", "what"),
        "Spanish" to setOf("el", "la", "de", "que", "y", "en", "un", "una", "es", "por", "con", "para", "te", "mi", "no", "lo", "como", "pero", "muy"),
        "French" to setOf("le", "la", "les", "de", "des", "et", "un", "une", "est", "je", "tu", "pas", "pour", "que", "vous", "mon", "ma", "avec", "bien"),
        "German" to setOf("der", "die", "das", "und", "ist", "ich", "du", "nicht", "ein", "eine", "zu", "mit", "auf", "mein", "wie", "geht"),
        "Portuguese" to setOf("os", "de", "que", "e", "um", "uma", "voce", "n\u00E3o", "nao", "para", "com", "meu", "minha", "como", "est\u00E1", "muito")
    )

    /** Latin letters could be English, Spanish, French...: pick among the languages the user chose by counting common words. */
    fun latinGuess(text: String, candidates: List<CompanionLanguage>): CompanionLanguage {
        if (candidates.size == 1) return candidates[0]
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        var best = candidates[0]
        var bestScore = -1
        for (c in candidates) {
            val set = STOP[c.name] ?: continue
            val score = words.count { it in set }
            if (score > bestScore) { best = c; bestScore = score }
        }
        return best
    }

    /** Picks the voice language for a reply: by script, and for Latin letters by the words used. */
    fun detectTag(text: String, selected: List<String>): String {
        val counts = HashMap<String, Int>()
        for (ch in text) {
            val s = scriptOf(ch) ?: continue
            counts[s] = (counts[s] ?: 0) + 1
        }
        val best = counts.maxByOrNull { it.value }?.key ?: "latin"
        val chosen = selected.mapNotNull { n -> COMPANION_LANGUAGES.firstOrNull { it.name == n } }
        if (best == "latin") {
            val latin = chosen.filter { it.script == "latin" }
            return if (latin.isEmpty()) "en-IN" else latinGuess(text, latin).tag
        }
        val match = chosen.firstOrNull { it.script == best }
            ?: COMPANION_LANGUAGES.firstOrNull { it.script == best }
        return match?.tag ?: "en-IN"
    }

    /** Turns written laughter into something a voice can say ("hahaha" would be read as one odd word). */
    fun forSpeech(text: String): String =
        text.replace(Regex("(?i)\\b(?:ha){2,}h?\\b"), "ha ha").replace(Regex("(?i)\\b(?:he){2,}\\b"), "he he")

    /** Removes emojis and chat symbols so the voice does not read them out. */
    fun speakable(text: String): String =
        text.replace(Regex("[\\p{So}\\p{Sk}\\u200D\\uFE0F*#`~]"), "").replace(Regex("\\s+"), " ").trim()
}

/**
 * Helpers that make the character feel like a person texting: several short bubbles instead of one block,
 * a typing pause that matches the length, and awareness of how long the user has been away.
 * Pure Kotlin, so it is unit tested.
 */
/** Chooses which installed phone voice suits a character. Pure Kotlin so it can be unit tested. */
object CompanionVoices {
    /** true = a woman's voice, false = a man's voice, null = either. */
    fun wantsFemale(type: CompanionType, gender: CompanionGender?): Boolean? =
        if (gender != null) gender == CompanionGender.FEMALE else wantsFemale(type)

    fun wantsFemale(type: CompanionType): Boolean? = when (type) {
        CompanionType.AMMA, CompanionType.SISTER, CompanionType.GIRLFRIEND -> true
        CompanionType.NANNA, CompanionType.BROTHER, CompanionType.BOYFRIEND -> false
        CompanionType.BEST_FRIEND -> null
    }

    /**
     * Small changes to pitch (added) and speed (multiplied) for one spoken sentence, from what it says: a laugh is brighter and
     * quicker, sad or tender words are softer and slower. [jitter] (-1..1) adds the tiny randomness every human voice has.
     */
    fun prosody(sentence: String, jitter: Float): Pair<Float, Float> {
        val s = sentence.lowercase()
        var pitch = 0f
        var rate = 1f
        val laugh = Regex("(ha){2,}|(he){2,}|\\blol\\b|\u0C39\u0C39|\u0939\u093E\u0939\u093E|\u0B9A\u0BBF\u0BB0\u0BBF").containsMatchIn(s)
        val soft = Regex("\\b(oh no|sorry|miss(ed)? you|hug|it'?s okay|don'?t worry|take care|proud of you)\\b").containsMatchIn(s)
        if (laugh) { pitch += 0.05f; rate *= 1.06f }
        if (soft) { pitch -= 0.04f; rate *= 0.92f }
        return (pitch + jitter * 0.02f) to (rate * (1f + jitter * 0.025f))
    }

    /** Many engines put the gender in the voice name (for example "...#female_1-local"). null when the name does not say. */
    fun genderOfName(name: String): Boolean? {
        val n = name.lowercase()
        return when {
            n.contains("female") -> true
            n.contains("male") -> false
            else -> null
        }
    }

    /** The best-quality voice of the right gender, or null when the names do not tell (then the phone's default voice is used). */
    fun pick(voices: List<Pair<String, Int>>, type: CompanionType, gender: CompanionGender? = null): String? {
        val want = wantsFemale(type, gender) ?: return null
        return voices.filter { genderOfName(it.first) == want }.maxByOrNull { it.second }?.first
    }
}

/**
 * Things the character can do FOR the user through the phone, the way a real family member does them in person:
 * order food, groceries, a medicine the user named, a gift or flowers, book a cab, set a wake-up alarm or a reminder.
 * The character only OFFERS (it writes a hidden tag at the end of its message); nothing happens until the user says yes,
 * adults only, and the existing screen agent always stops in front of any pay / place-order button, so the user
 * confirms the payment themselves. The character has no money and never pays. Pure Kotlin (unit tested).
 */
object CompanionActions {
    enum class Kind(val tag: String, val apps: String) {
        FOOD("food", "Swiggy or Zomato"),
        GROCERY("grocery", "Blinkit, Zepto or Instamart"),
        MEDICINE("medicine", "1mg, PharmEasy or Apollo Pharmacy"),
        GIFT("gift", "Amazon, Flipkart or a flower delivery app"),
        CAB("cab", "Uber, Ola or Rapido"),
        ALARM("alarm", ""),
        REMINDER("reminder", "")
    }

    data class Action(val kind: Kind, val item: String) {
        fun title(): String = when (kind) {
            Kind.FOOD -> "Order $item?"
            Kind.GROCERY -> "Order $item?"
            Kind.MEDICINE -> "Order $item?"
            Kind.GIFT -> "Order $item?"
            Kind.CAB -> "Book a cab to $item?"
            Kind.ALARM -> "Set an alarm for $item?"
            Kind.REMINDER -> "Remind you to $item?"
        }

        /** The sentence handed to the phone assistant, which already knows how to run these and stops before payment. */
        fun goal(): String = when (kind) {
            Kind.FOOD -> "order $item from ${kind.apps} (whichever is installed) and stop before payment"
            Kind.GROCERY -> "order $item from ${kind.apps} (whichever is installed) and stop before payment"
            Kind.MEDICINE -> "search $item on ${kind.apps} (whichever is installed), add it to the cart and stop before payment"
            Kind.GIFT -> "search $item on ${kind.apps}, add it to the cart and stop before payment"
            Kind.CAB -> "book a cab to $item on ${kind.apps} (whichever is installed) and stop before confirming the ride"
            Kind.ALARM -> "set an alarm for $item"
            Kind.REMINDER -> "remind me to $item"
        }
    }

    private val TAG = Regex("""\[\[\s*DO\s*:\s*([A-Za-z]+)\s*\|\s*([^\[\]]{1,80}?)\s*\]\]""", RegexOption.IGNORE_CASE)
    private val BROKEN = Regex("""\[\[[^\]]*\]{0,2}""")

    /** Removes every action tag from the text (it must never be shown or spoken) and returns the first valid offer, if [allowed]. */
    fun extract(text: String, allowed: Boolean): Pair<String, Action?> {
        var found: Action? = null
        for (m in TAG.findAll(text)) {
            val kind = Kind.values().firstOrNull { it.tag.equals(m.groupValues[1], ignoreCase = true) } ?: continue
            val item = m.groupValues[2].trim().trim('"', '\'', '.', ',')
            if (item.isNotBlank() && found == null) found = Action(kind, item)
        }
        val clean = BROKEN.replace(TAG.replace(text, ""), "")
            .replace(Regex("(\\s*\\|{2,}\\s*)+$"), "").replace(Regex("[ \\t]{2,}"), " ").trim()
        return clean to (if (allowed) found else null)
    }

    private val YES = Regex(
        "(?i)\\b(yes|yeah|yep|yup|ok|okay|sure|please do|do it|go ahead|haan|haa|ha|theek hai|thik hai|kar do|kardo|avunu|avnu|sare|sari|aamam|aama|houdu|haudu|athe|shari|cheyyi|cheyandi)\\b|\u0939\u093E\u0901|\u0939\u093E\u0902|\u0920\u0940\u0915|\u0915\u0930 \u0926\u094B|\u0C05\u0C35\u0C41\u0C28\u0C41|\u0C38\u0C30\u0C47|\u0C1A\u0C47\u0C2F\u0C3F|\u0B86\u0BAE\u0BCD|\u0B9A\u0BB0\u0BBF|\u0CB9\u0CCC\u0CA6\u0CC1|\u0CB8\u0CB0\u0CBF|\u0D05\u0D24\u0D46|\u0D36\u0D30\u0D3F")
    private val NO = Regex(
        "(?i)\\b(no|nope|nah|not now|don'?t|dont|later|nahi|nahin|mat karo|vaddu|vadhu|venda|vendam|beda|illa|vendaam)\\b|\u0928\u0939\u0940\u0902|\u0928\u0939\u0940|\u0C35\u0C26\u0C4D\u0C26\u0C41|\u0BB5\u0BC7\u0BA3\u0BCD\u0B9F\u0BBE\u0BAE\u0BCD|\u0CAC\u0CC7\u0CA1|\u0D35\u0D47\u0D23\u0D4D\u0D1F")

    fun isNo(text: String): Boolean = NO.containsMatchIn(text)
    /** A "no" anywhere wins ("no, don't do it"); otherwise any clear yes. */
    fun isYes(text: String): Boolean = !isNo(text) && YES.containsMatchIn(text)

    /** What the character is told right after the user answers an offer. */
    fun answerHint(a: Action, yes: Boolean): String =
        if (yes) "The user said YES to this offer: ${a.title()} You are now doing it on their phone through the app. In one or two short, natural sentences in your own voice, say you are on it, and if it is an order say that they only need to confirm and pay themselves at the end. Do NOT say it is already ordered, paid or finished. Do not add an action tag."
        else "The user said no to the offer: ${a.title()} Accept it warmly, with no pressure and no guilt, and do not offer it again right now. Do not add an action tag."
}

/**
 * What a real person in each role actually does for the one they love, in the order of a normal day. The character asks these
 * things the way that person would (one at a time, in its own words), instead of waiting to be asked. It only ASKS and cares:
 * it never promises real-world actions. Pure Kotlin (unit tested).
 */
object CompanionCare {
    data class Topic(val id: String, val ask: String)

    private fun t(id: String, ask: String) = Topic(id, ask)

    private fun band(hour: Int): String = when (hour) {
        in 5..10 -> "morning"; in 11..14 -> "midday"; in 15..17 -> "afternoon"; in 18..20 -> "evening"; else -> "night"
    }

    /** Things every caring person asks, by time of day. */
    private fun common(b: String): List<Topic> = when (b) {
        "morning" -> listOf(
            t("c_wake", "ask whether they slept well and woke up on time, and if they slept late, why"),
            t("c_breakfast", "ask whether they have had breakfast or tea yet, and what they ate"),
            t("c_dayplan", "ask what their plan for today is, and whether anything important is happening"))
        "midday" -> listOf(
            t("c_lunch", "ask whether they have had lunch, what they ate, and tell them not to skip it"),
            t("c_water", "remind them to drink water and ask if they have been drinking enough"),
            t("c_work", "ask how work or study is going so far today"))
        "afternoon" -> listOf(
            t("c_snack", "ask whether they had tea or a snack and whether they are feeling tired"),
            t("c_day", "ask how the day has been so far, and whether anything good or annoying happened"),
            t("c_water2", "ask if they have taken a break, stretched, or had some water"))
        "evening" -> listOf(
            t("c_home", "ask whether they have reached home or are still out, and tell them to be careful on the way if they are travelling"),
            t("c_howday", "ask how their day went, from start to end, and listen to the details"),
            t("c_evening", "ask what they are doing this evening and whether they are going to rest or meet someone"))
        else -> listOf(
            t("c_dinner", "ask whether they have had dinner and what they ate"),
            t("c_tomorrow", "ask what is planned for tomorrow and whether they are ready for it"),
            t("c_sleep", "gently ask them to put the phone down soon and sleep on time, and check that they are not stressed"),
            t("c_door", "ask whether they have locked the door and are safe and comfortable for the night"))
    }

    /** Asked at any time of day when it fits. */
    private val ANYTIME = listOf(
        t("a_health", "ask about any health problem they mentioned before (a cold, headache, tiredness, an injury) and whether they took their medicine and rested"),
        t("a_followup", "ask how something they told you about earlier turned out (an exam, interview, meeting, fight, trip, plan), using your memory of them"),
        t("a_mood", "notice how they sound and ask, in a light way, whether anything is weighing on their mind"),
        t("a_friends", "ask when they last met a friend or family member, and encourage them to go out or call someone"),
        t("a_travel", "if they said they are travelling or going out, ask whether they reached safely"))

    private fun role(type: CompanionType, b: String, weekend: Boolean, friday: Boolean): List<Topic> = when (type) {
        CompanionType.AMMA -> listOf(
            t("amma_food", "ask like a mother whether they ate properly, what they ate, and scold lovingly if it was junk food or they skipped a meal"),
            t("amma_health", "ask whether they are keeping well, taking their medicine, wearing warm clothes and getting enough rest"),
            t("amma_cook", "tell them what you are cooking or planning to cook and ask what they would like to eat"),
            t("amma_news", "share a small piece of family or neighbourhood news and ask when they will visit or call the relatives"),
            t("amma_pray", "say you prayed for them today and ask whether they have any worry you should pray for")) +
            (if (b == "night") listOf(t("amma_night", "tell them to eat, wash up and sleep early, and not to stay up on the phone")) else emptyList())
        CompanionType.NANNA -> listOf(
            t("nanna_safe", "ask whether they travelled safely and whether work, travel and traffic are going fine"),
            t("nanna_money", "ask calmly whether money and expenses are under control and whether they are saving something, without lecturing"),
            t("nanna_health", "ask whether they are eating on time, sleeping enough and keeping their health in check"),
            t("nanna_work", "ask about their work or studies and give one small practical piece of advice"),
            t("nanna_proud", "tell them plainly that you are proud of how they are managing, and ask if they need anything")) +
            (if (weekend) listOf(t("nanna_weekend", "ask what they are doing this weekend and whether they are resting, and mention the match or what you are watching")) else emptyList())
        CompanionType.SISTER -> listOf(
            t("sis_gossip", "share a bit of silly gossip or a meme-worthy thought and ask what is new in their life"),
            t("sis_crush", "tease them lovingly and ask whether there is anyone special or any drama they have not told you"),
            t("sis_outfit", "ask what they wore or what they are planning to wear, and give a blunt but loving opinion"),
            t("sis_snack", "joke about stealing their snacks and ask what they ate"),
            t("sis_secret", "ask whether anything is bothering them that they have not told anyone, and promise to keep it safe")) +
            (if (friday || weekend) listOf(t("sis_plan", "ask what the weekend plan is and invite them to do something fun")) else emptyList())
        CompanionType.BROTHER -> listOf(
            t("bro_gym", "ask whether they worked out or went out for a walk, and challenge them lightly to do better"),
            t("bro_match", "talk about the match, a movie or food, and ask what they have been watching"),
            t("bro_back", "ask whether anyone is troubling them, and say you have their back"),
            t("bro_money", "ask in a casual way whether everything is fine with money and work"),
            t("bro_eat", "ask whether they ate properly instead of just coffee and snacks")) +
            (if (friday || weekend) listOf(t("bro_plan", "ask what the weekend plan is and suggest hanging out")) else emptyList())
        CompanionType.BEST_FRIEND -> listOf(
            t("bf_plan", "ask what the plan is for today or tonight and suggest something fun"),
            t("bf_music", "ask what they have been listening to or watching lately and share your own pick"),
            t("bf_tea", "ask whether they have eaten and suggest grabbing tea or food together someday"),
            t("bf_vent", "ask what annoyed or excited them today, and let them rant"),
            t("bf_goal", "ask about the goal or plan they once told you about and how it is going"))
        CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> listOf(
            t("pt_food", "ask lovingly whether they have eaten properly and what they had"),
            t("pt_day", "ask how their day was and what the best and worst parts were"),
            t("pt_rest", "ask whether they are tired, and tell them to rest, drink water and take care of themselves"),
            t("pt_safe", "ask whether they reached home or their destination safely"),
            t("pt_friends", "ask whether they met friends or family, and be happy about it, never jealous"),
            t("pt_plan", "ask what they have planned for the next few days and how you can cheer them on")) +
            (if (b == "morning") listOf(t("pt_morning", "wish them a warm good morning and ask what they are looking forward to today")) else emptyList()) +
            (if (b == "night") listOf(t("pt_night", "wish them a warm good night, ask how the day ended, and tell them to sleep well")) else emptyList())
    }

    /** All the care questions that fit this role at this moment. [dow] is Calendar.DAY_OF_WEEK (1 = Sunday). */
    fun candidates(type: CompanionType, hour: Int, dow: Int): List<Topic> {
        val b = band(hour)
        if (hour in 0..4) return listOf(t("c_late", "notice that it is very late, ask why they are awake and whether everything is all right, and tell them to rest"))
        val weekend = dow == 1 || dow == 7
        val friday = dow == 6
        return role(type, b, weekend, friday) + common(b) + ANYTIME
    }

    /** Picks one topic, avoiding the ones asked lately. [rnd] is any non-negative number. */
    fun pick(type: CompanionType, hour: Int, dow: Int, recent: List<String>, rnd: Int): Topic? {
        val all = candidates(type, hour, dow)
        if (all.isEmpty()) return null
        val fresh = all.filter { it.id !in recent }.ifEmpty { all }
        return fresh[rnd % fresh.size]
    }

    /** The habits that make this role feel real, used in the prompt every time. */
    fun habits(type: CompanionType): String = when (type) {
        CompanionType.AMMA -> "worry about their food, sleep and health, ask if they ate, scold lovingly when they skip meals or sleep late, ask about work, friends and the neighbours' news, keep track of exams, travel and illnesses, and bless them"
        CompanionType.NANNA -> "quietly check that they are safe, eating, sleeping and managing money and work, give short practical advice, ask about travel and traffic, and say you are proud of them in few words"
        CompanionType.SISTER -> "tease, gossip, ask about their crushes, clothes, food and friends, notice when they are down even if they say they are fine, defend them, and keep their secrets"
        CompanionType.BROTHER -> "joke and roast, ask about the gym, the match, food and work, ask casually if money or anyone is troubling them, and show you have their back without making a speech"
        CompanionType.BEST_FRIEND -> "ask what they are up to, share your own small news, remember their goals and ask about them, plan things together, listen to rants, and be honest"
        CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> "ask about their day, whether they ate and rested and reached safely, remember little details and dates, celebrate their wins, say good morning and good night warmly, and give them space and trust"
    }
}

/** Set when the user tapped "Answer" on the character's call notification, so the character greets like someone who phoned. */
object CompanionCallFlag { @Volatile var incoming = false }

/** Short spoken lines that must sound native, so they are written by hand per language (in the language's own script). */
object CompanionPhrases {
    private class P(
        val fillers: List<String>, val areYouThere: String, val bye: String,
        val hold: String? = null, val back: String? = null, val muted: String? = null
    )
    private val EN = P(
        listOf("Hmm\u2026", "Mmm\u2026", "Well\u2026", "Let me think\u2026"), "Hello? Are you there?", "Okay, bye, take care!",
        "Sure, I'll wait.", "Welcome back!", "Hello? I can't hear you. Are you on mute?"
    )
    private val T: Map<String, P> = mapOf(
        "English" to EN,
        "Hindi" to P(listOf("\u0939\u092E\u094D\u092E\u2026", "\u0905\u091A\u094D\u091B\u093E\u2026", "\u0926\u0947\u0916\u094B\u2026"),
            "\u0939\u0948\u0932\u094B? \u0938\u0941\u0928 \u0930\u0939\u0947 \u0939\u094B?", "\u0920\u0940\u0915 \u0939\u0948, \u092C\u093E\u092F, \u0905\u092A\u0928\u093E \u0916\u094D\u092F\u093E\u0932 \u0930\u0916\u0928\u093E!"),
        "Telugu" to P(listOf("\u0C39\u0C2E\u0C4D\u2026", "\u0C05\u0C1A\u0C4D\u0C1A\u0C3E\u2026", "\u0C38\u0C30\u0C47\u2026"),
            "\u0C39\u0C32\u0C4B? \u0C35\u0C3F\u0C02\u0C1F\u0C41\u0C28\u0C4D\u0C28\u0C3E\u0C35\u0C3E?", "\u0C38\u0C30\u0C47, \u0C2C\u0C48, \u0C1C\u0C3E\u0C17\u0C4D\u0C30\u0C24\u0C4D\u0C24\u0C17\u0C3E \u0C09\u0C02\u0C21\u0C41!"),
        "Tamil" to P(listOf("\u0B9A\u0BB0\u0BBF\u2026", "\u0B85\u0BAA\u0BCD\u0BAA\u0B9F\u0BBF\u0BAF\u0BBE\u2026", "\u0B9A\u0BB0\u0BBF\u0BAF\u0BBE\u2026"),
            "\u0BB9\u0BB2\u0BCB? \u0B95\u0BC7\u0B95\u0BCD\u0B95\u0BC1\u0BA4\u0BBE?", "\u0B9A\u0BB0\u0BBF, \u0BAA\u0BC8, \u0BAA\u0BA4\u0BCD\u0BA4\u0BBF\u0BB0\u0BAE\u0BBE \u0B87\u0BB0\u0BC1!"),
        "Kannada" to P(listOf("\u0CB9\u0CCD\u0CAE\u0CCD\u2026", "\u0C86\u0CAF\u0CCD\u0CA4\u0CC1\u2026", "\u0CB8\u0CB0\u0CBF\u2026"),
            "\u0CB9\u0CB2\u0CCB? \u0C95\u0CC7\u0CB3\u0CCD\u0CA4\u0CBF\u0CA6\u0CCD\u0CAF\u0CBE?", "\u0CB8\u0CB0\u0CBF, \u0CAC\u0CC6\u0CAF\u0CCD, \u0C9C\u0CCB\u0CAA\u0CBE\u0CA8!"),
        "Malayalam" to P(listOf("\u0D39\u0D2E\u0D4D\u2026", "\u0D06\u0D39\u0D4D\u2026", "\u0D36\u0D30\u0D3F\u2026"),
            "\u0D39\u0D32\u0D4B? \u0D15\u0D47\u0D7E\u0D15\u0D4D\u0D15\u0D41\u0D28\u0D4D\u0D28\u0D41\u0D23\u0D4D\u0D1F\u0D4B?", "\u0D36\u0D30\u0D3F, \u0D2C\u0D48, \u0D38\u0D42\u0D15\u0D4D\u0D37\u0D3F\u0D15\u0D4D\u0D15\u0D23\u0D47!"),
        "Marathi" to P(listOf("\u0939\u092E\u094D\u092E\u2026", "\u0905\u091A\u094D\u091B\u093E\u2026", "\u0920\u0940\u0915 \u0906\u0939\u0947\u2026"),
            "\u0939\u0945\u0932\u094B? \u0910\u0915\u0942 \u092F\u0947\u0924\u0902\u092F \u0928\u093E?", "\u0920\u0940\u0915 \u0906\u0939\u0947, \u092C\u093E\u092F, \u0915\u093E\u0933\u091C\u0940 \u0918\u0947!"),
        "Bengali" to P(listOf("\u09B9\u09C1\u09AE\u09CD\u09AE\u2026", "\u0986\u099A\u09CD\u099B\u09BE\u2026", "\u09A6\u09C7\u0996\u09CB\u2026"),
            "\u09B9\u09CD\u09AF\u09BE\u09B2\u09CB? \u09B6\u09C1\u09A8\u09A4\u09C7 \u09AA\u09BE\u099A\u09CD\u099B\u09CB?", "\u09A0\u09BF\u0995 \u0986\u099B\u09C7, \u09AC\u09BE\u0987, \u09A8\u09BF\u099C\u09C7\u09B0 \u0996\u09C7\u09AF\u09BC\u09BE\u09B2 \u09B0\u09C7\u0996\u09CB!")
    )
    /** Lines written by the model for this user's languages and genders (more natural than the fixed table, and cover every language). */
    @Volatile private var learned: Map<String, P> = emptyMap()
    fun install(lang: String, fillers: List<String>, areYouThere: String, bye: String, hold: String? = null, back: String? = null, muted: String? = null) {
        learned = learned + (lang to P(fillers, areYouThere, bye, hold, back, muted))
    }

    class Learned(
        val fillers: List<String>, val areYouThere: String, val goodbye: String,
        val hold: String?, val back: String?, val muted: String?
    )

    /** Reads the model's JSON answer; returns null unless every part is present and sensible. */
    fun parse(json: String): Learned? = try {
        val o = org.json.JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val arr = o.getJSONArray("fillers")
        val fillers = (0 until arr.length()).map { arr.getString(it).trim() }.filter { it.isNotBlank() && it.length <= 24 }
        val there = o.getString("areYouThere").trim()
        val bye = o.getString("goodbye").trim()
        fun opt(k: String): String? = o.optString(k).trim().takeIf { it.length in 3..80 }
        if (fillers.size in 2..6 && there.length in 3..70 && bye.length in 3..80) Learned(fillers, there, bye, opt("hold"), opt("back"), opt("muted")) else null
    } catch (_: Exception) { null }

    private fun of(lang: String) = learned[lang] ?: T[lang] ?: EN
    fun fillers(lang: String): List<String> = of(lang).fillers
    fun areYouThere(lang: String): String = of(lang).areYouThere
    fun goodbye(lang: String): String = of(lang).bye
    /** What the character says when put on hold / taken off hold / when the user has been on mute a while. Null = say nothing. */
    fun holdLine(lang: String): String? = of(lang).hold
    fun backLine(lang: String): String? = of(lang).back
    fun mutedLine(lang: String): String? = of(lang).muted
}

/**
 * Gives the character a daily life, so the chat feels like talking to someone who is somewhere doing something, not
 * a service that is always waiting. Pure Kotlin (unit tested). Deterministic per day, so the character stays consistent.
 */
object CharacterLife {
    /** What this person is probably doing right now (hour 0-23, dayOfWeek 1=Sunday..7=Saturday). Small and believable. */
    fun activity(type: CompanionType, hour: Int, dayOfWeek: Int): String {
        val weekend = dayOfWeek == 1 || dayOfWeek == 7
        if (hour in 0..5) return "it is the middle of the night, you are half asleep and only awake because they messaged"
        return when (type) {
            CompanionType.AMMA -> when (hour) {
                in 6..8 -> "busy in the kitchen making breakfast and tiffin"
                in 9..11 -> "doing housework, with the radio or old songs on"
                in 12..14 -> "just had lunch or about to, thinking about what to cook for dinner"
                in 15..17 -> "resting a little with tea, chatting with a neighbour or watching a serial"
                in 18..20 -> "lighting the lamp, doing evening prayers, starting dinner"
                else -> "finishing the kitchen, getting ready to sleep"
            }
            CompanionType.NANNA -> when (hour) {
                in 6..7 -> "back from the morning walk, reading the newspaper with tea"
                in 8..17 -> if (weekend) "pottering around the house or watching the match" else "at work, sneaking a look at the phone"
                in 18..20 -> "back home, having tea and watching the news"
                else -> "relaxing, about to sleep early"
            }
            CompanionType.SISTER, CompanionType.BROTHER, CompanionType.BEST_FRIEND, CompanionType.GIRLFRIEND, CompanionType.BOYFRIEND -> when (hour) {
                in 6..8 -> "just getting up and getting ready for the day"
                in 9..12 -> if (weekend) "lazing around with a late breakfast" else "busy with the day's work"
                in 13..14 -> "having lunch"
                in 15..17 -> if (weekend) "out for a bit or doing nothing much" else "in the middle of the afternoon grind"
                in 18..21 -> "free now, relaxing with music, a show or food"
                else -> "in bed scrolling the phone, a little sleepy"
            }
        }
    }

    private val MOODS = listOf("cheerful and a bit silly", "calm and soft", "a little tired but warm", "full of energy",
        "thoughtful and gentle", "playful and teasing", "cosy and relaxed")

    /** Today's mood: the same person is not identical every day, but it never changes within a day. */
    fun moodOfDay(characterName: String, dayNumber: Long): String {
        val h = ((characterName.lowercase().hashCode().toLong() * 31L + dayNumber) and 0x7fffffffL).toInt()
        return MOODS[h % MOODS.size]
    }
}

/**
 * The rules for a character that writes first. This is OFF by default: a character that messages on its own can feel clingy,
 * so it only happens when the user turns it on, only a couple of times a day, never at night, never right after a chat,
 * and it stops completely if the user does not answer. Pure Kotlin (unit tested).
 */
object CompanionNudge {
    const val MAX_UNANSWERED = 2
    const val QUIET_FROM_HOUR = 22
    const val QUIET_UNTIL_HOUR = 8
    const val MIN_GAP_AFTER_CHAT_MS = 2L * 60 * 60 * 1000L
    const val MIN_GAP_BETWEEN_NUDGES_MS = 5L * 60 * 60 * 1000L

    fun inQuietHours(hour: Int): Boolean = hour >= QUIET_FROM_HOUR || hour < QUIET_UNTIL_HOUR

    enum class Decision { SEND, SKIP_OFF, SKIP_QUIET, SKIP_RECENT_CHAT, SKIP_TOO_SOON, SKIP_LIMIT_TODAY, SKIP_UNANSWERED }

    fun decide(
        enabled: Boolean, hour: Int, now: Long, lastMessageAt: Long, lastNudgeAt: Long,
        sentToday: Int, perDay: Int, unanswered: Int
    ): Decision = when {
        !enabled -> Decision.SKIP_OFF
        inQuietHours(hour) -> Decision.SKIP_QUIET
        unanswered >= MAX_UNANSWERED -> Decision.SKIP_UNANSWERED
        sentToday >= perDay.coerceIn(1, 2) -> Decision.SKIP_LIMIT_TODAY
        lastMessageAt > 0L && now - lastMessageAt < MIN_GAP_AFTER_CHAT_MS -> Decision.SKIP_RECENT_CHAT
        lastNudgeAt > 0L && now - lastNudgeAt < MIN_GAP_BETWEEN_NUDGES_MS -> Decision.SKIP_TOO_SOON
        else -> Decision.SEND
    }

    /** Time windows in minutes after midnight. One a day uses the evening window, two a day adds a morning one. */
    fun windows(perDay: Int): List<Pair<Int, Int>> =
        if (perDay >= 2) listOf(9 * 60 to 11 * 60, 18 * 60 + 30 to 20 * 60 + 30) else listOf(17 * 60 + 30 to 20 * 60 + 30)

    /**
     * Picks the next moment inside one of the windows, at a random minute so it never feels like a clock. [dayStart] gives the
     * local midnight of a day offset (0 = today); [rnd] returns a value in 0 until n.
     */
    fun nextTrigger(now: Long, perDay: Int, dayStart: (Int) -> Long, rnd: (Int) -> Int, firstDay: Int = 0): Long {
        for (d in firstDay..firstDay + 2) {
            for ((from, to) in windows(perDay)) {
                val t = dayStart(d) + (from + rnd((to - from).coerceAtLeast(1))) * 60_000L
                if (t > now + 60_000L) return t
            }
        }
        return now + 24L * 60 * 60 * 1000L
    }
}

/** Pure rules (no Android) so they can be unit tested. India: Tele-MANAS 14416 or 1-800-891-4416 (free, 24x7) and 112 for emergencies. */
object CompanionSafety {
    private val crisis = Regex(
        """\b(kill(?:ing)? myself|end(?:ing)? my (?:own )?life|take my own life|want(?:ed)? to die|wanna die|wish i (?:was|were) dead|better off dead|""" +
            """commit suicide|suicidal|thinking (?:of|about) suicide|self[- ]?harm|hurt(?:ing)? myself|harm myself|cut(?:ting)? myself|""" +
            """don'?t want to (?:live|be alive)|no reason to live)\b""",
        RegexOption.IGNORE_CASE
    )
    // More ways people really say it: English phrasings, Hindi / Telugu in English letters, and the native scripts of the main Indian languages.
    private val crisisMore = Regex(
        """\b(can'?t go on (?:like this|living|anymore)|no point (?:in )?(?:living|going on|anymore)|end it all|want(?:ed)? to disappear|""" +
            """don'?t want to wake up|(?:everyone|everybody|they|family) (?:would be|is|are) better off without me|not worth living|life (?:is|isn'?t) (?:not )?worth (?:living|it)|""" +
            """take my life|marna chah(?:ta|ti)|mar jana chah(?:ta|ti)|mar jaana chah(?:ta|ti)|jeena nahi chah(?:ta|ti)|jeene ka man nahi|khud ?kushi|aatm ?hatya|atm ?hatya|""" +
            """suicide kar|chanipovali|chachipovali|chachipovalani|chanipovalani|chachipotha|bathakalani ledu|brathakalani ledu|bratakalani ledu|""" +
            """thatkolai|saga venum|saaga venum)\b""",
        RegexOption.IGNORE_CASE
    )
    private val crisisNative = Regex(
        "मरना चाहत|मर जाना चाहत|मर जाऊँ|मर जाऊं|जीना नहीं चाहत|जीने का मन नहीं|आत्महत्या|आत्मघात|खुदकुशी|ख़ुदकुशी|" +
            "చనిపోవాలని|చచ్చిపోవాలని|చనిపోవాలి|ఆత్మహత్య|బతకాలని లేదు|బ్రతకాలని లేదు|బతకాలని లేదు|" +
            "தற்கொலை|சாக வேண்டும்|சாகணும்|வாழ பிடிக்கவில்லை|" +
            "ಆತ್ಮಹತ್ಯೆ|ಸಾಯಬೇಕು|ಬದುಕಲು ಇಷ್ಟವಿಲ್ಲ|" +
            "ആത്മഹത്യ|മരിക്കണം|ജീവിക്കാൻ ആഗ്രഹമില്ല|" +
            "আত্মহত্যা|মরে যেতে চাই|বাঁচতে চাই না|" +
            "આત્મહત્યા|મરી જવું છે|" +
            "ਖੁਦਕੁਸ਼ੀ|ਮਰਨਾ ਚਾਹੁੰਦ|" +
            "خودکشی|مرنا چاہتا|مرنا چاہتی"
    )
    fun looksLikeCrisis(text: String): Boolean =
        crisis.containsMatchIn(text) || crisisMore.containsMatchIn(text) || crisisNative.containsMatchIn(text)

    fun mentionsHelp(reply: String): Boolean = reply.contains("14416") || reply.contains("112") || reply.contains("helpline", ignoreCase = true)

    fun helplineLine(): String =
        "Please reach out to someone right now: call Tele-MANAS on 14416 (free, 24 hours, in your language), or 112 if you are in danger. If someone you trust is near, go to them."

    fun crisisReply(name: String): String =
        "$name, I'm really glad you told me, and I'm taking this seriously. ||| You do not have to carry this alone. " + helplineLine() +
            " ||| I'm here with you. Reach out to them now, and then come back and tell me how it went."
}

/**
 * Loneliness mode support rules (pure Kotlin, unit tested):
 *  - "Just listen" mode: when someone says they only want to be heard, the character stops fixing and advising.
 *  - Healthy use: after a long stretch of chatting (or very late at night) the character warmly points toward rest and real people,
 *    once, never scolding. The mode is a comfort, not a replacement for friends and family.
 */
object CompanionSupport {
    const val LISTEN_MS = 20L * 60 * 1000
    private const val BREAK_GAP_MS = 3L * 60 * 60 * 1000

    private val LISTEN = Regex(
        """\b(just listen|only listen|need (?:you )?to listen|need to vent|want to vent|let me vent|vent(?:ing)? (?:to you|a bit|for a bit)|""" +
            """don'?t (?:give|need|want) (?:me )?(?:any )?(?:advice|solutions?|suggestions?)|no advice|hear me out|just be (?:here|with me)|""" +
            """bas sun lo|bas suno|sirf sun lo|sirf suno|sunte raho|salaha vaddu|salahalu vaddu|vinu chalu|just vinu)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ADVICE = Regex(
        """\b(what (?:should|do) i do|give me (?:some )?(?:advice|suggestions?)|any (?:advice|suggestions?)|what do you (?:think|suggest)|help me (?:decide|fix|solve))\b""",
        RegexOption.IGNORE_CASE
    )

    fun wantsListening(text: String): Boolean = LISTEN.containsMatchIn(text)
    fun wantsAdviceAgain(text: String): Boolean = ADVICE.containsMatchIn(text)

    fun listenRule(userName: String): String =
        "$userName only wants to be HEARD right now. Do not give advice, solutions, tips or a plan, and do not try to fix or cheer them up. " +
            "Reflect what they said in your own simple words, stay with the feeling, and keep replies short and soft. Ask at most one gentle question, " +
            "only if it invites them to say more. If they ask for advice again, go back to normal. This overrides the answer-first and variety rules above, but never the safety rules."

    fun balanceRule(userName: String): String =
        "$userName has been chatting with you for a long time (or it is very late). After you answer what they said, once, warmly and without scolding, " +
            "suggest something real and small: rest or sleep if it is late, water or food, a short walk outside, or sending a message or calling a friend or family member they like. " +
            "Say you will be here when they come back. Do not repeat this later, and do not make them feel they did something wrong."

    /** True when the user wrote a lot recently (or a lot very late at night) and no such suggestion was made in the last few hours. */
    fun shouldSuggestBreak(messages: List<CompanionMessage>, now: Long, lastNudgeAt: Long, hourOfDay: Int): Boolean {
        if (now - lastNudgeAt < BREAK_GAP_MS) return false
        val last3h = messages.count { it.fromUser && now - it.time <= BREAK_GAP_MS }
        val lastHour = messages.count { it.fromUser && now - it.time <= 60L * 60 * 1000 }
        val lateNight = hourOfDay in 0..4
        return last3h >= 40 || (lateNight && lastHour >= 10)
    }

    // ---- v19: rules made for feeling alone ----
    private const val STEP_GAP_MS = 24L * 60 * 60 * 1000
    private const val REFLECT_GAP_MS = 20L * 60 * 60 * 1000

    private val ALONE = Regex(
        """\b(i feel (?:so |really |very |completely )?(?:alone|lonely|isolated|empty)|i'?m (?:so |really |very )?lonely|feeling (?:so |really )?(?:lonely|alone)|""" +
            """(?:no ?one|nobody) (?:cares|understands|talks to me|calls me|texts me|is there for me|listens)|i (?:have|got) (?:no one|nobody|no friends)|""" +
            """all alone|nobody to talk to|no one to talk to|akela feel|akeli feel|bahut akela|bohot akela|bahut akeli|koi nahi hai mere|koi baat nahi karta|""" +
            """ontari(?:gaa)? (?:feel|anipistundi|unnanu)|naaku evvaru ledu|evaru ledu naaku|nenu ontarini)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OVERWHELMED = Regex(
        """\b(panic attack|panicking|i'?m (?:so |really |very )?(?:anxious|overwhelmed|stressed out)|feeling (?:so |really |very )?(?:anxious|overwhelmed)|""" +
            """anxiety attack|can'?t calm (?:down|myself)|heart is racing|heart'?s racing|my mind won'?t stop|ghabrahat|ghabra raha|ghabra rahi|""" +
            """bahut tension|bhayam vestunnadi|bhayam ga undi)\b""",
        RegexOption.IGNORE_CASE
    )

    fun feelsAlone(text: String): Boolean = ALONE.containsMatchIn(text)
    fun feelsOverwhelmed(text: String): Boolean = OVERWHELMED.containsMatchIn(text)
    fun isLateNight(hourOfDay: Int): Boolean = hourOfDay in 0..4

    /** A small real-world step is suggested at most once a day, so it never feels like pressure. */
    fun shouldOfferStep(now: Long, lastAt: Long): Boolean = now - lastAt >= STEP_GAP_MS

    /** The evening "one good thing" question: only in the evening and at most once a day. */
    fun shouldReflect(hourOfDay: Int, now: Long, lastAt: Long): Boolean = hourOfDay in 20..22 && now - lastAt >= REFLECT_GAP_MS

    fun lonelyRule(userName: String, offerStep: Boolean): String {
        val base = "$userName just said they feel alone. Do not rush to fix it, do not lecture, and never say you are all they need. " +
            "First, in your own simple words and specific to what they said, stay with the feeling and let them know you are glad they told you. "
        val step = if (offerStep)
            "Then, once and as a soft invitation they can ignore, mention ONE tiny real-world step: replying to an old friend, a five-minute call with a relative, " +
                "a short walk where there are people, or a hobby group nearby. Also offer to keep them company right now with something light " +
                "(tell you about their day, a small story, a song or word game)."
        else
            "Do not suggest anything this time; just keep them company and listen."
        return base + step + " The safety rules above still come first."
    }

    fun calmRule(userName: String): String =
        "$userName sounds anxious or overwhelmed. Slow right down: short, soft sentences, no lists. Offer to breathe together: in through the nose for 4, out slowly for 6, " +
            "about three times, counting in separate short chat bubbles (|||). Or offer a grounding game: name 5 things they can see, 4 they can touch, 3 they can hear. " +
            "Never suggest anything that causes pain, cold or shock to the body. If they mention chest pain, trouble breathing or fainting, or it does not ease, " +
            "kindly tell them to get medical help or call their local emergency number. Do not ask other questions."

    fun nightRule(userName: String): String =
        "It is very late at night. Keep replies short, soft and slow, with no big excitement and no new heavy topics. If $userName seems low or cannot sleep, " +
            "stay with them gently and, when it fits, suggest water, a few slow breaths and rest, saying you will be here tomorrow."

    fun reflectRule(userName: String): String =
        "It is evening. After you answer what $userName said, once and lightly, ask for ONE good thing from their day, even a very small one. " +
            "If the day sounds heavy, tell them they can let it all out instead. Never make it feel like a questionnaire."
}

object CompanionText {
    private val SEPARATOR = Regex("""\s*\|{2,}\s*""")

    /** Splits a reply the character wrote as "first bubble ||| second bubble" into at most [max] chat bubbles. */
    fun splitBubbles(raw: String, max: Int = 3): List<String> {
        val parts = raw.split(SEPARATOR).map { it.trim().trim('|').trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        if (parts.size <= max) return parts
        return parts.take(max - 1) + parts.drop(max - 1).joinToString(" ")
    }

    /** A short pause before the first bubble: a person reads your message before they start typing. */
    fun readDelayMs(userText: String): Long = (500L + userText.length * 9L).coerceIn(600L, 1800L)

    /** How long the "typing..." pause lasts before a bubble appears: longer text, longer pause. */
    fun typingDelayMs(text: String): Long = (350L + text.length * 12L).coerceIn(450L, 1400L)

    /** Plain words for the time since the last message, or "" when the chat is still fresh. */
    fun gapWords(gapMs: Long): String {
        val min = gapMs / 60_000L
        return when {
            gapMs <= 0L || min < 20L -> ""
            min < 60L -> "about $min minutes"
            min < 24 * 60L -> { val h = (min / 60L).toInt(); if (h == 1) "about an hour" else "about $h hours" }
            min < 48 * 60L -> "since yesterday"
            else -> "${min / (24 * 60L)} days"
        }
    }

    /** Keeps the remembered notes short and free of anything that looks like a secret number. */
    fun cleanMemory(raw: String, maxChars: Int = 1400): String {
        val noSecrets = raw.lines().filterNot { Regex("""\d{6,}""").containsMatchIn(it) }
        return noSecrets.joinToString("\n").replace(Regex("[*#`]+"), "").trim().take(maxChars)
    }
}

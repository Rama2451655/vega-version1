package com.vega.assistant.ai

import android.content.Context
import org.json.JSONArray

/**
 * Long-term memory: facts the owner asked the assistant to keep ("remember that my sister's name is Anu").
 * Stored on the phone only; the saved facts are added to every Gemini prompt so replies are personal.
 *
 * Voice commands: "remember that ...", "what do you remember", "forget <word>", "forget everything".
 */
object AssistantMemory {
    private const val PREFS = "vega_assistant_memory"
    private const val KEY = "facts"
    private const val MAX_FACTS = 40
    private const val MAX_LEN = 200

    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun load(): MutableList<String> {
        val prefs = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return mutableListOf()
        val raw = prefs.getString(KEY, null) ?: return mutableListOf()
        return runCatching {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    private fun save(facts: List<String>) {
        val prefs = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return
        val arr = JSONArray()
        facts.forEach { arr.put(it) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    fun add(fact: String): Boolean {
        val clean = fact.trim().trimEnd('.', '!', '?').take(MAX_LEN)
        if (clean.length < 3) return false
        val facts = load()
        if (facts.any { it.equals(clean, ignoreCase = true) }) return true
        facts.add(clean)
        while (facts.size > MAX_FACTS) facts.removeAt(0)
        save(facts)
        return true
    }

    @Synchronized
    fun all(): List<String> = load()

    @Synchronized
    fun forget(keyword: String): Int {
        val k = keyword.trim().lowercase()
        if (k.length < 2) return 0
        val facts = load()
        val keep = facts.filterNot { it.lowercase().contains(k) }
        save(keep)
        return facts.size - keep.size
    }

    @Synchronized
    fun clear() = save(emptyList())

    /** Text block added to the Gemini system prompt (empty when nothing is saved). */
    fun promptBlock(): String {
        val facts = all()
        if (facts.isEmpty()) return ""
        return "Things the owner asked you to remember (use them naturally when relevant, never recite them unprompted): " +
            facts.joinToString("; ") + ". "
    }

    private val rememberRx = Regex(
        """^(?:please\s+)?(?:remember|keep in mind|save in memory|note down in memory)\s+(?:that\s+)?((?:my|i|i'm|i am|we|our|his|her|their|the)\b.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val listRx = Regex(
        """^(?:what (?:do|did) you (?:remember|know) about me|what (?:do|did) you remember|what have i told you|show (?:my )?memory)\b.*$""",
        RegexOption.IGNORE_CASE
    )
    private val forgetAllRx = Regex("""^forget (?:everything|all(?: of it| that)?|all memory|my memory)\b.*$""", RegexOption.IGNORE_CASE)
    private val forgetRx = Regex("""^forget (?:that |about |what i said about )?(.{2,60})$""", RegexOption.IGNORE_CASE)

    /** Returns a spoken reply when [input] was a memory command, otherwise null. */
    fun handleVoiceCommand(input: String): String? {
        val t = input.trim().replace(Regex("""[.!?]+$"""), "").trim()
        if (t.isEmpty()) return null
        rememberRx.find(t)?.let { m ->
            return if (add(m.groupValues[1])) "Got it, I'll remember that." else "Sorry, I couldn't save that."
        }
        if (listRx.matches(t)) {
            val facts = all()
            return if (facts.isEmpty()) "I don't have anything saved yet. Say remember that, followed by the fact."
            else "I remember ${facts.size} thing${if (facts.size == 1) "" else "s"}. " + facts.takeLast(6).joinToString(". ") + "."
        }
        if (forgetAllRx.matches(t)) {
            clear()
            return "Done, I've cleared everything I remembered."
        }
        forgetRx.find(t)?.let { m ->
            val what = m.groupValues[1].trim()
            if (what.lowercase() in setOf("it", "that", "this", "me", "them", "him", "her")) return null
            val n = forget(what)
            return if (n > 0) "Okay, I've forgotten that." else "I didn't have anything saved about $what."
        }
        return null
    }
}

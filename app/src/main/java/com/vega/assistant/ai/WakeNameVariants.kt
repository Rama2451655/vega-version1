package com.vega.assistant.ai

/**
 * Turns any assistant name into 10 spoken/misspelled variants (offline, deterministic, same result every time),
 * and gives rough English pronunciations so the background wake-word engine can listen for the new name too.
 */
object WakeNameVariants {

    fun clean(name: String): String =
        name.trim().lowercase().filter { it.isLetter() || it == ' ' }.replace(Regex("\\s+"), " ").trim()

    /** Very common words that must never become wake spellings (they would wake her all the time). */
    private val commonWords = setOf(
        "the", "and", "for", "you", "are", "was", "not", "but", "can", "her", "his", "she", "him", "who", "why", "how", "now",
        "new", "one", "our", "out", "say", "see", "try", "use", "way", "yes", "mega", "mean", "main", "more", "name", "make",
        "many", "mind", "mine", "moon", "most", "much", "must", "meet", "mail", "need", "next", "nine", "none", "note", "once",
        "only", "over", "same", "some", "such", "take", "talk", "tell", "than", "that", "them", "then", "they", "this", "time",
        "very", "want", "well", "were", "what", "when", "will", "with", "word", "work", "year", "your", "hello", "today",
        "magic", "major", "money", "music", "movie", "market", "morning", "machine", "manage", "message", "minute", "moment",
        "maybe", "mango", "mother", "method", "game", "gain", "gone", "good", "gave", "give", "keep", "kind", "know", "king"
    )

    /** spelling <-> sound swaps (both directions). How people and speech recognizers spell the same sound. */
    private val swaps = listOf(
        "gh" to "g", "g" to "gh", "kh" to "k", "k" to "kh", "ph" to "f", "f" to "ph", "ck" to "k", "k" to "c", "c" to "k",
        "c" to "s", "s" to "c", "w" to "v", "v" to "w", "b" to "v", "v" to "b", "th" to "t", "t" to "th", "dh" to "d",
        "d" to "dh", "d" to "t", "t" to "d", "sh" to "s", "s" to "sh", "ch" to "c", "ee" to "i", "i" to "ee", "ee" to "ea",
        "oo" to "u", "u" to "oo", "y" to "i", "i" to "y", "z" to "s", "s" to "z", "x" to "ks", "ai" to "ay", "ay" to "ai",
        "ey" to "ay", "ou" to "ow", "aa" to "a", "a" to "aa", "nn" to "n", "n" to "nn", "ll" to "l", "l" to "ll",
        "rr" to "r", "r" to "rr", "mm" to "m", "h" to "", "j" to "z", "q" to "k", "ie" to "i", "ie" to "y", "ya" to "ia", "ia" to "ya"
    )
    private val vowelSwap = mapOf(
        'a' to listOf("e", "u", "o", "aa", "ah"), 'e' to listOf("a", "i", "ee", "ae"), 'i' to listOf("e", "ee", "y", "ay"),
        'o' to listOf("u", "oo", "a", "au"), 'u' to listOf("o", "oo", "a")
    )

    /** Candidate spellings of [w], each with a "how unnatural is this kind of change" cost (lower = more likely heard). */
    private fun edits(w: String, allowSplit: Boolean): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        for ((a, b) in swaps) {
            var i = w.indexOf(a)
            while (i >= 0) { out.add(w.replaceRange(i, i + a.length, b) to (if (a == "h" && b.isEmpty()) -1 else 0)); i = w.indexOf(a, i + 1) }
        }
        w.forEachIndexed { i, ch -> vowelSwap[ch]?.forEach { out.add(w.replaceRange(i, i + 1, it) to 1) } }
        w.forEachIndexed { i, ch -> if (ch in "aeiou" && i > 0 && i < w.length - 1) out.add(w.removeRange(i, i + 1) to -1) }   // vega -> vga
        if (w.last() in "aeiou") { out.add(w.dropLast(1) to 1); out.add((w + w.last()) to 2); out.add((w + "h") to 1) }
        else { out.add((w + "a") to 1); out.add((w + "ah") to 2); out.add((w + "i") to 1); out.add((w + "e") to 2) }
        for (i in 1 until w.length) if (w[i - 1] !in "aeiou h" && w[i] != 'h') out.add((w.substring(0, i) + "h" + w.substring(i)) to 2)   // vega -> vegha
        w.forEachIndexed { i, ch -> if (ch.isLetter() && ch !in "aeiou") out.add((w.substring(0, i + 1) + ch + w.substring(i + 1)) to 6) }
        w.forEachIndexed { i, ch -> if (ch in "aeiou") out.add((w.substring(0, i + 1) + ch + w.substring(i + 1)) to 5) }
        if (w.length >= 6) { out.add(w.dropLast(2) to -4); out.add(w.dropLast(3) to -2) }                                         // vega -> veg, ve
        for (i in w.indices) out.add(w.removeRange(i, i + 1) to (if (i > 0) 5 else 8))
        for (i in 0 until w.length - 1) if (w[i] != w[i + 1]) out.add((w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2)) to 8)
        if (allowSplit && !w.contains(' ') && w.length >= 6) for (i in 3..w.length - 3) out.add((w.substring(0, i) + " " + w.substring(i)) to 3)   // meg hana
        if (w.contains(' ')) out.add(w.replace(" ", "") to 0)
        return out
    }

    private fun isV(c: Char) = c in "aeiou"
    private fun cSub(x: Char, y: Char): Int = when {
        x == y -> 0
        isV(x) && isV(y) -> 1
        (x == 'k' && y == 'c') || (x == 'c' && y == 'k') || (x == 'v' && y == 'w') || (x == 'w' && y == 'v') ||
            (x == 's' && y == 'z') || (x == 'z' && y == 's') || (x == 'g' && y == 'k') || (x == 'k' && y == 'g') -> 1
        else -> 3
    }
    private fun cDel(x: Char): Int = if (isV(x) || x == 'h') 1 else 3

    /** Edit distance where vowel changes and a dropped "h" are cheap, and consonant changes are expensive. */
    private fun wdist(a: String, b: String): Int {
        var prev = IntArray(b.length + 1)
        for (j in 1..b.length) prev[j] = prev[j - 1] + cDel(b[j - 1])
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = prev[0] + cDel(a[i - 1])
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + cDel(a[i - 1]), cur[j - 1] + cDel(b[j - 1]), prev[j - 1] + cSub(a[i - 1], b[j - 1]))
            }
            prev = cur
        }
        return prev[b.length]
    }

    private val fullCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val matchCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /** Forget cached lists (called when new spellings were learned for a name). */
    fun invalidate() { fullCache.clear(); matchCache.clear() }

    /** Up to ~200 ranked spellings of [name]: those that sound the same come first. Works for any name. */
    private fun full(base: String): List<String> = fullCache.getOrPut(base) {
        val baseCompact = base.replace(" ", "")
        val baseSk = WakeFuzzy.skeleton(baseCompact)
        val first = baseCompact[0]
        val pool = HashMap<String, Int>()

        fun accept(v: String): Boolean {
            val compact = v.replace(" ", "")
            if (v == base || compact.length < 3 || compact[0] != first) return false
            if (v.any { !it.isLetter() && it != ' ' }) return false
            if (compact in commonWords && compact != baseCompact) return false
            val sk = WakeFuzzy.skeleton(compact)
            if (sk == baseSk) return baseSk.length >= 2 || wdist(compact, baseCompact) <= 3   // names like "Vega" have a 1-letter skeleton
            // dropped last syllable ("veg" for "vega"), like the text matcher
            return baseSk.length >= 3 && sk.length >= baseSk.length - 1 && baseSk.startsWith(sk) && compact.length >= 5
        }
        fun score(v: String, fam: Int, extra: Int): Int {
            val compact = v.replace(" ", "")
            var sc = wdist(compact, baseCompact) + fam + extra
            if (WakeFuzzy.skeleton(compact) != baseSk) sc += 2
            return maxOf(sc, 0)
        }
        fun addAll(list: List<Pair<String, Int>>, extra: Int) {
            for ((raw, fam) in list) {
                val v = raw.trim().replace(Regex("\\s+"), " ")
                if (v.isEmpty() || !accept(v)) continue
                val sc = score(v, fam, extra)
                val old = pool[v]
                if (old == null || sc < old) pool[v] = sc
            }
        }
        addAll(edits(base, true), 0)
        for (level in 1..2) {      // combinations of 2 and 3 changes, e.g. "magna" = vowel change + dropped h + dropped vowel
            val top = pool.entries.filter { ' ' !in it.key }.sortedBy { it.value }.take(40).map { it.key }
            for (w in top) addAll(edits(w, false), 2 * level)
        }
        pool.entries.sortedWith(compareBy({ it.value }, { it.key.length }, { it.key })).map { it.key }.take(200)
    }

    /** The best [count] generated spellings (no learned ones). */
    fun generate(name: String, count: Int = 10): List<String> {
        val base = clean(name)
        if (base.length < 2) return emptyList()
        return full(base).take(count)
    }

    /** Generated spellings + the ones learned from Gemini (also in Telugu / Hindi script), best first. */
    fun all(name: String, count: Int = 60): List<String> {
        val base = clean(name)
        if (base.length < 2) return emptyList()
        val local = full(base)
        val learned = WakeVariantStore.load(name)
        val out = LinkedHashSet<String>()
        local.take(20).forEach { out.add(it) }
        learned.forEach { out.add(it) }
        local.drop(20).forEach { out.add(it) }
        out.remove(base)
        return out.take(count)
    }

    /** Letters-only forms (spaces removed) of every spelling: used by the text matcher. */
    fun matchSet(name: String): Set<String> {
        val base = clean(name)
        if (base.length < 2) return emptySet()
        return matchCache.getOrPut(base) {
            all(name, 400).map { v -> v.lowercase().filter { it.isLetter() } }.filter { it.isNotEmpty() }.toSet() + base.replace(" ", "")
        }
    }
}

/** Spellings of the current name that Gemini suggested (including Telugu / Hindi script), kept on the phone. */
object WakeVariantStore {
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: android.content.Context) {
        prefs = ctx.applicationContext.getSharedPreferences("wake_variants", android.content.Context.MODE_PRIVATE)
    }

    private fun key(name: String) = "v_" + WakeNameVariants.clean(name)

    fun save(name: String, variants: Collection<String>) {
        prefs?.edit()?.putString(key(name), variants.distinct().joinToString("|"))?.apply()
        WakeNameVariants.invalidate()
    }

    fun load(name: String): List<String> =
        prefs?.getString(key(name), null)?.split("|")?.map { it.trim() }?.filter { it.length >= 2 }.orEmpty()
}

/** Very rough letters -> ARPAbet (the phone set the wake-word model uses). Several vowel guesses per word. */
object SimpleG2P {
    private val stressed = mapOf(
        'a' to listOf("AA1", "AE1", "EY1"), 'e' to listOf("EH1", "IY1"), 'i' to listOf("IY1", "IH1", "AY1"),
        'o' to listOf("OW1", "AO1"), 'u' to listOf("UW1", "AH1")
    )
    private val unstressed = mapOf('a' to "AH0", 'e' to "AH0", 'i' to "IH0", 'o' to "OW0", 'u' to "UW0")

    private fun consonant(c: Char, next: Char): List<String> = when (c) {
        'b' -> listOf("B"); 'c' -> listOf(if (next in "eiy") "S" else "K"); 'd' -> listOf("D"); 'f' -> listOf("F")
        'g' -> listOf("G"); 'h' -> listOf("HH"); 'j' -> listOf("JH"); 'k' -> listOf("K"); 'l' -> listOf("L")
        'm' -> listOf("M"); 'n' -> listOf("N"); 'p' -> listOf("P"); 'q' -> listOf("K"); 'r' -> listOf("R")
        's' -> listOf("S"); 't' -> listOf("T"); 'v' -> listOf("V"); 'w' -> listOf("W"); 'x' -> listOf("K", "S")
        'z' -> listOf("Z"); else -> emptyList()
    }

    fun pronunciations(word: String, max: Int = 2): List<String> {
        val w = word.lowercase().filter { it.isLetter() }
        if (w.isEmpty()) return emptyList()
        val seg = mutableListOf<String>()   // phones, or "V:x" vowel markers
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val n = if (i + 1 < w.length) w[i + 1] else ' '
            when ("$c$n") {
                "sh" -> { seg += "SH"; i += 2; continue }
                "ch" -> { seg += "CH"; i += 2; continue }
                "th" -> { seg += "TH"; i += 2; continue }
                "ph" -> { seg += "F"; i += 2; continue }
                "gh" -> { seg += "G"; i += 2; continue }
                "kh" -> { seg += "K"; i += 2; continue }
                "ck" -> { seg += "K"; i += 2; continue }
                "ng" -> { seg += "NG"; i += 2; continue }
                "qu" -> { seg += "K"; seg += "W"; i += 2; continue }
                "ee" -> { seg += "V:i"; i += 2; continue }
                "oo" -> { seg += "V:u"; i += 2; continue }
            }
            when {
                c in "aeiou" -> {
                    val silentFinalE = c == 'e' && i == w.length - 1 && w.length > 3 && seg.any { it.startsWith("V:") }
                    if (!silentFinalE) seg += "V:$c"
                }
                // "y" before a vowel is a consonant ("Vega", "PVEGA_X", "Maya"), otherwise it sounds like "i"
                c == 'y' -> seg += if (i == 0 || n in "aeiou") "Y" else "V:i"
                else -> consonant(c, n).forEach { p -> if (seg.lastOrNull() != p) seg += p }
            }
            i++
        }
        val firstV = seg.indexOfFirst { it.startsWith("V:") }
        val options = if (firstV >= 0) stressed[seg[firstV][2]] ?: listOf("AH1") else listOf("")
        return options.take(max).map { opt ->
            seg.mapIndexed { idx, s ->
                if (!s.startsWith("V:")) s
                else if (idx == firstV) opt
                else unstressed[s[2]] ?: "AH0"
            }.joinToString(" ")
        }.distinct()
    }
}

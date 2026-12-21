package com.vega.assistant.voice

import android.content.Context
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.provider.Settings
import android.util.Log

/**
 * 3D / spatial sound for music and videos.
 *
 * Real "Dolby Atmos" is licensed and built into the phone's own sound system, so an app cannot install it. This gives the
 * same kind of result with Android's built-in audio effects, applied to the whole phone output (and to any player that
 * announces its audio session): a virtual surround stage (Virtualizer), deep clean bass (BassBoost), a clarity / cinema
 * equaliser curve and a loudness lift. If the phone blocks global effects, the Sound settings screen (where Dolby Atmos /
 * Spatial audio lives on supported phones) can be opened with [openSystemSoundSettings].
 */
object SoundEnhancer {
    private const val TAG = "VegaSound"
    private const val PREFS = "vega_sound_v1"

    enum class Mode { OFF, AUTO, CINEMA, MUSIC, GAMING }

    /** Equaliser character, added on top of the automatic tuning. SIGNATURE = punchy bass, soft smooth vocals (the "branded earbuds" sound). */
    enum class Preset(val low: Int, val mid: Int, val pres: Int, val high: Int, val bass: Int, val label: String) {
        SIGNATURE(2, 0, -1, 0, 100, "Signature sound: punchy beat with soft, smooth vocals"),
        BASS(3, -1, -1, -1, 200, "Bass boost: deep, heavy beat"),
        VOCAL(-1, 1, 1, 0, -100, "Vocal boost: soft, clear voices"),
        BALANCED(-2, 0, 0, 0, -100, "Balanced sound"),
        TREBLE(0, 0, 1, 2, 0, "Treble boost: bright and detailed")
    }

    fun preset(c: Context): Preset = runCatching {
        Preset.valueOf(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("preset", Preset.SIGNATURE.name)!!)
    }.getOrDefault(Preset.SIGNATURE)

    fun setPreset(c: Context, p: Preset) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("preset", p.name).apply()
        if (mode(c) == Mode.OFF || mode(c) == Mode.GAMING) setMode(c, Mode.AUTO) else { lastKey = ""; applyAll(c) }
    }

    private class Chain(val session: Int) {
        var virt: Virtualizer? = null
        var bass: BassBoost? = null
        var loud: LoudnessEnhancer? = null
        var eq: Equalizer? = null
        var dp: DynamicsProcessing? = null
        fun release() {
            runCatching { dp?.release() }; dp = null
            runCatching { virt?.release() }; runCatching { bass?.release() }
            runCatching { loud?.release() }; runCatching { eq?.release() }
            virt = null; bass = null; loud = null; eq = null
        }
    }

    /** Beat level 0..3 (default 1 = soft). Each step adds a little bass; the limiter keeps even level 3 from getting hard. */
    fun beat(c: Context): Int = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("beat", 1).coerceIn(0, 3)
    fun setBeat(c: Context, level: Int) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("beat", level.coerceIn(0, 3)).apply()
        lastKey = ""; applyAll(c)
    }

    private val chains = HashMap<Int, Chain>()   // audio session id -> effects (0 = whole phone output)

    fun mode(c: Context): Mode = runCatching {
        Mode.valueOf(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", Mode.AUTO.name)!!)
    }.getOrDefault(Mode.AUTO)

    fun setMode(c: Context, m: Mode) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode", m.name).apply()
        applyAll(c)
    }

    private class Profile(val virt: Int, val bass: Int, val liftDb: Float, val low: Int, val mid: Int, val presence: Int, val high: Int,
                          val fx: Boolean = true, val limitDb: Float = -3f)

    private val VIDEO_APPS = listOf("youtube", "netflix", "instagram", "facebook", "primevideo", "hotstar", "mxtech", "vlc",
        "tiktok", "sonyliv", "zee5", "jio", "video", "movie", "player", "snapchat", "whatsapp")
    private var lastKey = ""

    /** What is playing (video / music) and where it goes (speaker / earbuds), turned into one tuned profile. */
    private fun resolve(c: Context, m: Mode): Pair<Profile, String> {
        val route = runCatching { VoiceBoost.route(c) }.getOrDefault(VoiceBoost.Route.SPEAKER)
        val pkg = if (m == Mode.AUTO) runCatching {
            com.vega.assistant.service.VegaMediaNotificationListener.activePackage(c)
        }.getOrNull().orEmpty().lowercase() else ""
        val gaming = m == Mode.GAMING
        val video = when (m) {
            Mode.CINEMA -> true
            Mode.MUSIC, Mode.GAMING -> false
            else -> pkg.isNotEmpty() && VIDEO_APPS.any { pkg.contains(it) } && !pkg.contains("music")
        }
        val pr = preset(c)
        // base: video = clear dialogue + wide stage; music = warm low end, smooth mids, a little air; then the chosen preset on top
        var virt = if (video) 800 else 700
        val beat = beat(c)
        var bass = ((if (video) 200 else 300) + beat * 100 + pr.bass).coerceIn(0, 1000)
        var lift = 5f
        var low = ((if (video) 2 else 2) + beat + pr.low).coerceIn(-3, 7)   // warm 60 to 250 Hz
        val mid = pr.mid
        var presence = ((if (video) 2 else -1) + pr.pres).coerceIn(-3, 4)   // 2 to 5 kHz: voices clear in video, music stays smooth
        var high = ((if (video) 1 else 2) + pr.high).coerceIn(-3, 4)
        var limit = -3f
        when (route) {
            VoiceBoost.Route.SPEAKER -> { bass = bass * 6 / 10; low = (low - 1).coerceAtLeast(1); lift = 6f }   // a tiny speaker cannot play deep bass
            else -> {
                // earbuds: wide virtual stage so the sound sits around the head instead of drilling into the ears, a smaller lift,
                // eased 2 to 5 kHz and a lower limiter ceiling so peaks (the hard, tiring part of loud music) are caught early
                virt += 100; lift = 3f
                presence = presence.coerceAtMost(1); high = high.coerceAtMost(2)
                bass = bass.coerceAtMost(800); limit = -5f
            }
        }
        // gaming / low-latency: no virtualizer and no limiter (they add processing delay); only the light EQ and bass stay
        if (gaming) { virt = 0; lift = 0f }
        return Profile(virt.coerceAtMost(1000), bass, lift, low.coerceAtMost(7), mid, presence, high, fx = !gaming, limitDb = limit) to "$video/$route/$beat/${pr.name}/$gaming"
    }

    @Synchronized
    fun applyAll(c: Context) {
        val m = mode(c)
        if (m == Mode.OFF) { chains.values.forEach { it.release() }; chains.clear(); lastKey = ""; return }
        if (!chains.containsKey(0)) chains[0] = Chain(0)
        val (p, key) = resolve(c, m)
        lastKey = key
        chains.values.forEach { configure(it, p) }
    }

    /** Cheap check, called now and then: re-tunes only when video/music or speaker/earbuds actually changed. */
    @Synchronized
    fun refreshIfChanged(c: Context) {
        val m = mode(c)
        if (m != Mode.AUTO) return
        val (p, key) = resolve(c, m)
        if (key == lastKey) return
        lastKey = key
        chains.values.forEach { configure(it, p) }
    }

    /** Called when a player announces its audio session (OPEN_AUDIO_EFFECT_CONTROL_SESSION). */
    @Synchronized
    fun attachSession(c: Context, session: Int) {
        if (session <= 0 || mode(c) == Mode.OFF) return
        val ch = chains.getOrPut(session) { Chain(session) }
        configure(ch, resolve(c, mode(c)).first)
    }

    @Synchronized
    fun detachSession(session: Int) { if (session > 0) chains.remove(session)?.release() }

    /**
     * "Earbuds + Atmos" feel: wide virtual stage, round soft low end, smooth mids, and HIGH volume without hardness.
     * Loud AND soft is only possible with a limiter: the volume is lifted about +5 dB, then a limiter (DynamicsProcessing,
     * Android 9+) catches the peaks before they clip, so the beat stays smooth instead of harsh. Older phones fall back
     * to a small loudness boost.
     */
    private fun configure(ch: Chain, p: Profile) {
        val virtStrength = p.virt; val bassStrength = p.bass; val liftDb = p.liftDb
        val low = p.low; val mid = p.mid; val high = p.high
        runCatching {
            if (!p.fx) { ch.virt?.release(); ch.virt = null; return@runCatching }
            if (ch.virt == null) ch.virt = Virtualizer(0, ch.session)
            ch.virt?.let { if (it.strengthSupported) it.setStrength(virtStrength.toShort()); it.enabled = true }
        }.onFailure { Log.w(TAG, "virtualizer(${ch.session}) unavailable") }
        runCatching {
            if (ch.bass == null) ch.bass = BassBoost(0, ch.session)
            ch.bass?.let { if (it.strengthSupported) it.setStrength(bassStrength.toShort()); it.enabled = true }
        }.onFailure { Log.w(TAG, "bassboost(${ch.session}) unavailable") }
        runCatching {
            if (ch.eq == null) ch.eq = Equalizer(0, ch.session)
            ch.eq?.let { eq ->
                val range = eq.bandLevelRange   // millibel
                val bands = eq.numberOfBands.toInt()
                for (b in 0 until bands) {
                    val centerHz = eq.getCenterFreq(b.toShort()) / 1000
                    // tuned curve: warm lows, flat mids, 2-5 kHz clear for video voices or eased for smooth music
                    val db = when { centerHz < 250 -> low; centerHz < 2000 -> mid; centerHz < 5000 -> p.presence; else -> high }
                    eq.setBandLevel(b.toShort(), (db * 100).coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
                eq.enabled = true
            }
        }.onFailure { Log.w(TAG, "equalizer(${ch.session}) unavailable") }
        // Volume lift + limiter = loud but soft
        var limiterOn = false
        if (!p.fx) {
            runCatching { ch.dp?.release() }; ch.dp = null
        } else if (Build.VERSION.SDK_INT >= 28) {
            limiterOn = runCatching {
                if (ch.dp == null) {
                    val cfg = DynamicsProcessing.Config.Builder(
                        // only the limiter is used (no equaliser / multiband stage), so the time-resolution variant is enough: lower delay, less CPU and battery
                        DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2, false, 0, false, 0, false, 0, true
                    ).build()
                    ch.dp = DynamicsProcessing(0, ch.session, cfg)
                }
                ch.dp?.let { dp ->
                    for (c in 0 until 2) {
                        dp.setInputGainbyChannel(c, liftDb)
                        dp.setLimiterByChannelIndex(c, DynamicsProcessing.Limiter(true, true, 0, 4f, 120f, 12f, p.limitDb, 0f))
                    }
                    dp.enabled = true
                }
                true
            }.onFailure { Log.w(TAG, "limiter(${ch.session}) unavailable") }.getOrDefault(false)
        }
        runCatching {
            if (!p.fx) { ch.loud?.release(); ch.loud = null }
            else if (!limiterOn) {   // fallback: small boost only, no limiter to protect the peaks
                if (ch.loud == null) ch.loud = LoudnessEnhancer(ch.session)
                ch.loud?.let { it.setTargetGain(300); it.enabled = true }
            } else { ch.loud?.release(); ch.loud = null }
        }.onFailure { Log.w(TAG, "loudness(${ch.session}) unavailable") }
    }

    /** Is the phone's OWN spatial audio (Dolby Atmos / Spatial audio) available and on? Apps cannot switch it on, only the user can. */
    fun systemSpatialStatus(c: Context): String {
        if (Build.VERSION.SDK_INT < 32) return "This phone has no system spatial audio. Vega's own 3D sound is doing the work."
        return runCatching {
            val sp = (c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).spatializer
            when {
                !sp.isAvailable -> "Your phone has no system spatial audio. Vega's own 3D sound is doing the work."
                sp.isEnabled -> "Your phone's spatial audio is on, and Vega's 3D sound adds to it."
                else -> "Your phone supports spatial audio but it is off. Turn it on in Sound settings."
            }
        }.getOrDefault("I could not read the phone's spatial audio status.")
    }

    fun openSystemSoundSettings(c: Context) {
        runCatching {
            c.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Voice control: "3D sound on/off", "spatial audio", "surround", "dolby", "cinema mode", "music mode", "bass boost".
     * Returns the spoken reply, or null if the sentence is not about sound effects.
     */
    /**
     * Earbud-app features a phone app cannot reach: ANC / transparency strength, ear-tip fit test, tap-gesture remapping and
     * firmware updates live inside the earbuds' own app and are sent over the maker's private Bluetooth protocol. Vega opens
     * that app (or Bluetooth settings) and says so plainly.
     */
    private val EARBUD_APP_WORDS = listOf("hearables", "boat", "sound connect", "headphones connect", "sony", "jbl", "harman", "soundcore",
        "jabra", "sennheiser", "bose", "realme link", "heymelody", "nothing x", "wearable", "noise", "mivi", "buds")

    /** Product name of the Bluetooth earbuds / headphones the sound goes to right now ("WF-1000XM5", "JBL Tune 230NC"), or null. */
    fun connectedEarbudName(c: Context): String? = runCatching {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26
        }?.productName?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** The maker's app words for the connected product, first in the search (Sony, boAt, JBL, Bose, Jabra, Sennheiser, Nothing...). */
    private fun brandWords(name: String?): List<String> {
        val n = name.orEmpty().lowercase()
        return when {
            Regex("\\b(wf|wh|linkbuds)[- ]?\\w*|sony").containsMatchIn(n) -> listOf("sound connect", "headphones connect", "sony")
            Regex("boat|airdopes|rockerz|nirvana|immortal|bassheads|stone").containsMatchIn(n) -> listOf("hearables", "boat")
            Regex("jbl|harman|tune|live |wave |endurance").containsMatchIn(n) -> listOf("jbl", "harman")
            n.contains("bose") -> listOf("bose")
            n.contains("jabra") -> listOf("jabra")
            n.contains("sennheiser") || n.contains("momentum") -> listOf("sennheiser")
            n.contains("soundcore") || n.contains("anker") || n.contains("liberty") -> listOf("soundcore")
            n.contains("nothing") || n.contains("ear (") -> listOf("nothing x")
            n.contains("realme") -> listOf("realme link")
            n.contains("oneplus") || n.contains("oppo") || n.contains("enco") -> listOf("heymelody", "oneplus", "oppo")
            n.contains("galaxy") || n.contains("buds") -> listOf("wearable")
            n.contains("noise") -> listOf("noise")
            else -> emptyList()
        }
    }

    fun openEarbudApp(c: Context): String {
        val pm = c.packageManager
        val connected = connectedEarbudName(c)
        val preferred = brandWords(connected)
        val launch = runCatching {
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(q, 0).filter { it.activityInfo.packageName != c.packageName }
                .map { it to it.loadLabel(pm).toString().lowercase() }
            // the connected product's own app first, then any known earbud app
            (preferred.firstNotNullOfOrNull { w -> apps.firstOrNull { it.second.contains(w) } }
                ?: apps.firstOrNull { (_, label) -> EARBUD_APP_WORDS.any { label.contains(it) } })
                ?.let { (ri, _) -> ri.loadLabel(pm).toString() to pm.getLaunchIntentForPackage(ri.activityInfo.packageName) }
        }.getOrNull()
        val who = if (connected != null) "Connected: $connected. " else ""
        val what = "Noise cancelling, transparency, ear-tip fit test, tap controls and firmware updates are set in your earbuds' own app. " +
            "Android does not let another app change them."
        val intent = launch?.second
        return if (launch != null && intent != null) {
            runCatching { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "${who}Opening ${launch.first}. $what"
        } else {
            runCatching { c.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "${who}I could not find your earbuds' app, so I opened Bluetooth settings. $what Install the maker's app (Sony Sound Connect, boAt Hearables, JBL Headphones...) to use them."
        }
    }

    /** Presets, gaming mode and earbud-app requests. Returns null when the sentence is none of these. */
    private fun handleEarbudCommand(c: Context, t: String): String? {
        fun has(re: String) = Regex(re).containsMatchIn(t)
        if (has("\\b(anc|noise cancel\\w*|transparency|ambient (mode|sound)|fit test|ear ?tip|firmware|earbuds? app|tap gestures?|touch controls?)\\b") &&
            has("\\b(open|turn|switch|enable|disable|set|change|adjust|start|update|run|check|test|remap|mode|on|off)\\b")) {
            return openEarbudApp(c)
        }
        val off = has("\\b(off|disable|stop|exit)\\b")
        if (has("\\b(gaming|game|low[- ]latency)( mode)?\\b") && has("\\b(mode|latency)\\b")) {
            return if (off) { setMode(c, Mode.AUTO); "Gaming mode off." }
            else { setMode(c, Mode.GAMING); "Gaming mode on. The effects that add delay are off. For the lowest Bluetooth delay also switch on low latency in your earbuds' app." }
        }
        if (has("\\bvoice\\b") && has("\\b(boost|bass|loud\\w*)\\b")) return null   // that is the spoken-voice boost, not music EQ
        val pr = when {
            has("\\b(boat|signature|party|punchy)\\b") && has("\\b(sound|mode|preset|beat)\\b") -> Preset.SIGNATURE
            has("\\b(soft )?vocals?\\b") && has("\\b(boost|mode|preset|soft|clear|on)\\b") -> Preset.VOCAL
            has("\\bless bass\\b") || (has("\\b(balanced|flat)\\b") && has("\\b(sound|equali[sz]er|eq|mode|preset)\\b")) -> Preset.BALANCED
            has("\\btreble\\b") && has("\\b(boost|more|mode|preset|on)\\b") -> Preset.TREBLE
            has("\\b(more bass|bass boost|bass mode|bass preset|heavy bass|extra bass)\\b") && !off -> Preset.BASS
            else -> null
        }
        if (pr != null) { setPreset(c, pr); return "${pr.label}." }
        if (has("\\b(equalizer|equaliser|eq)\\b")) {
            return "Say signature sound, bass boost, vocal boost, balanced or treble boost. Say gaming mode for the lowest delay."
        }
        return null
    }

    fun handleCommand(c: Context, raw: String): String? {
        var t = raw.lowercase().replace(Regex("[.,!?]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.split(" ").size > 9) return null
        handleEarbudCommand(c, t)?.let { return it }
        if (!Regex("\\b(3d|three d|spatial|surround|dolby|atmos|sound effects?|sound enhancer|bass boost|cinema mode|music mode|beat)\\b").containsMatchIn(t)) return null
        val hasOn = Regex("\\b(on|enable|turn|switch|activate|boost|mode|more|less|soft|status|supported)\\b").containsMatchIn(t)
        val hasOff = Regex("\\b(off|disable|stop|normal|remove)\\b").containsMatchIn(t)
        val wantsSettings = Regex("\\b(open|show)\\b").containsMatchIn(t) && t.contains("sound effect")
        if (!hasOn && !hasOff && !wantsSettings) return null   // e.g. "play dolby atmos songs" is not a sound command
        if (t.contains("beat")) {
            // only clear beat-level commands; "play soft beat music" is a request for songs, not a sound setting
            if (Regex("\\b(play|song|songs|video|videos|search|open)\\b").containsMatchIn(t) ||
                !Regex("\\b(more|less|softer|soft|increase|reduce|off|on|level)\\b").containsMatchIn(t)) return null
            val cur = beat(c)
            return when {
                hasOff -> { setBeat(c, 0); "Beat is off." }
                t.contains("less") || t.contains("soft") -> { setBeat(c, (cur - 1).coerceAtLeast(0)); "Softer beat." }
                else -> { setBeat(c, (cur + 1).coerceAtMost(3)); if (cur >= 3) "Beat is already at the maximum." else "More beat." }
            }
        }
        if (t.contains("status") || t.contains("supported")) return systemSpatialStatus(c)
        return when {
            wantsSettings && !hasOff -> { openSystemSoundSettings(c); "Opening sound settings." }
            hasOff -> { setMode(c, Mode.OFF); "3D sound off." }
            t.contains("music") -> { setMode(c, Mode.MUSIC); "Music sound on." }
            t.contains("cinema") || t.contains("video") -> { setMode(c, Mode.CINEMA); "3D cinema sound on." }
            else -> { setMode(c, Mode.AUTO); "Best sound on. It adjusts for music, video, speaker or earbuds." }
        }
    }
}

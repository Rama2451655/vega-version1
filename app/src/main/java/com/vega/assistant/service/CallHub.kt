package com.vega.assistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.Call
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import com.vega.assistant.ui.call.CallActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CallPhase { NONE, RINGING, DIALING, ACTIVE, HOLDING, ENDED }

data class CallUi(
    val phase: CallPhase = CallPhase.NONE,
    val incoming: Boolean = true,
    val name: String = "",
    val number: String = "",
    val otherNames: List<String> = emptyList(),
    val startedAt: Long = 0L,
    val connectedAt: Long = 0L,
    val durationMs: Long = 0L,
    val speaker: Boolean = false,
    val muted: Boolean = false,
    val hasService: Boolean = false,   // true when the app is the phone app: hold, conference and video need it
    val canHold: Boolean = false,
    val canMerge: Boolean = false,
    val callCount: Int = 0
)

/** Everything known about a caller: every contact name saved for the number (can be more than one). */
data class CallerInfo(val names: List<String>, val number: String) {
    val primary: String get() = names.firstOrNull().orEmpty()
}

/** One shared place that knows the state of the current call. The call screen and the voice both read it. */
object CallHub {
    private const val CHANNEL = "vega_call_screen"
    private const val NOTIFICATION_ID = 4711
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(CallUi())
    val state: StateFlow<CallUi> = _state.asStateFlow()

    fun update(change: (CallUi) -> CallUi) { _state.value = change(_state.value) }

    fun lookup(context: Context, raw: String): CallerInfo {
        val clean = raw.filter { it.isDigit() || it == '+' }
        if (clean.isBlank()) return CallerInfo(emptyList(), "")
        val names = LinkedHashSet<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            runCatching {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(clean))
                context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                    while (c.moveToNext()) c.getString(0)?.trim()?.takeIf { it.isNotBlank() }?.let { names.add(it) }
                }
            }
        }
        return CallerInfo(names.toList(), clean)
    }

    fun ringing(context: Context, info: CallerInfo) {
        update {
            CallUi(
                phase = CallPhase.RINGING, incoming = true, name = info.primary, number = info.number,
                otherNames = info.names.drop(1), startedAt = System.currentTimeMillis()
            )
        }
        launchScreen(context)
    }

    /** The assistant (or the phone) is placing a call: show the outgoing call screen on top of the dialer. */
    fun beginOutgoing(context: Context, name: String, number: String) {
        val info = if (name.isBlank()) lookup(context, number) else CallerInfo(listOf(name), number)
        update {
            CallUi(
                phase = CallPhase.DIALING, incoming = false, name = info.primary, number = number,
                otherNames = info.names.drop(1), startedAt = System.currentTimeMillis()
            )
        }
        main.postDelayed({ if (_state.value.phase == CallPhase.DIALING) launchScreen(context) }, 900L)
    }

    /** From the phone-state broadcast. */
    fun onPhoneState(context: Context, offHook: Boolean) {
        val s = _state.value
        if (offHook) {
            if (s.phase == CallPhase.RINGING) {
                update { it.copy(phase = CallPhase.ACTIVE, connectedAt = System.currentTimeMillis()) }
            }
            return
        }
        // Ignore a late "idle" from the previous call right after we started a new outgoing one.
        if (s.phase == CallPhase.DIALING && System.currentTimeMillis() - s.startedAt < 2_500L) return
        ended(context)
    }

    fun fromTelecom(context: Context, call: Call) {
        val handle = call.details?.handle?.schemeSpecificPart.orEmpty()
        val s = _state.value
        val idle = s.phase == CallPhase.NONE || s.phase == CallPhase.ENDED
        when (call.state) {
            Call.STATE_RINGING -> if (s.phase != CallPhase.RINGING) ringing(context, lookup(context, handle))
            Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW ->
                if (idle) beginOutgoing(context, "", handle) else update { it.copy(phase = CallPhase.DIALING) }
            Call.STATE_ACTIVE -> {
                if (idle) ringing(context, lookup(context, handle))
                update { it.copy(phase = CallPhase.ACTIVE, connectedAt = if (it.connectedAt == 0L) System.currentTimeMillis() else it.connectedAt) }
            }
            Call.STATE_HOLDING -> update { it.copy(phase = CallPhase.HOLDING) }
            else -> {}
        }
    }

    /** Reads every live call from the phone-app service: hold / conference possibilities and the true foreground state. */
    fun refresh(svc: android.telecom.InCallService) {
        val calls = svc.calls
        val live = calls.firstOrNull { it.state == Call.STATE_ACTIVE } ?: calls.firstOrNull { it.state == Call.STATE_HOLDING }
        val canHold = live?.details?.let { it.can(Call.Details.CAPABILITY_HOLD) || it.can(Call.Details.CAPABILITY_SUPPORT_HOLD) } == true
        val canMerge = calls.any { it.conferenceableCalls.isNotEmpty() || it.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) }
        update {
            val phase = when {
                it.phase != CallPhase.ACTIVE && it.phase != CallPhase.HOLDING -> it.phase
                calls.any { c -> c.state == Call.STATE_ACTIVE } -> CallPhase.ACTIVE
                calls.any { c -> c.state == Call.STATE_HOLDING } -> CallPhase.HOLDING
                else -> it.phase
            }
            it.copy(phase = phase, hasService = true, canHold = canHold, canMerge = canMerge, callCount = calls.size)
        }
    }

    fun ended(context: Context) {
        val s = _state.value
        if (s.phase == CallPhase.NONE || s.phase == CallPhase.ENDED) return
        val now = System.currentTimeMillis()
        update { it.copy(phase = CallPhase.ENDED, durationMs = if (it.connectedAt > 0) now - it.connectedAt else 0L) }
        runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID) }
        main.postDelayed({ if (_state.value.phase == CallPhase.ENDED) clear() }, 4_000L)
    }

    fun clear() { _state.value = CallUi() }

    fun launchScreen(context: Context) {
        val app = context.applicationContext
        val intent = Intent(app, CallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        // Works even when the phone is locked or another app is open: a full-screen notification.
        runCatching {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Call screen", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) }
                )
            }
            val pi = PendingIntent.getActivity(app, 7, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val st = _state.value
            val title = st.name.ifBlank { st.number.ifBlank { "Unknown caller" } }
            nm.notify(
                NOTIFICATION_ID,
                NotificationCompat.Builder(app, CHANNEL)
                    .setSmallIcon(android.R.drawable.sym_call_incoming)
                    .setContentTitle(title)
                    .setContentText(if (st.incoming) "Incoming call" else "Calling")
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setOngoing(true)
                    .setSilent(true)
                    .setContentIntent(pi)
                    .setFullScreenIntent(pi, true)
                    .build()
            )
        }
        if (Settings.canDrawOverlays(app)) runCatching { app.startActivity(intent) }
    }
}

/** What the assistant says about a call. Short, natural sentences, like "announce calls". */
object CallPhrases {
    fun speakable(name: String): String =
        name.replace("&", " and ").replace("_", " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s.'-]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    /** 9876543210 becomes "98765, 43210": commas make the voice pause like a person reading a number. */
    fun digits(number: String): String {
        val d = number.filter { it.isDigit() }
        val core = if (d.length > 10) d.takeLast(10) else d
        val prefix = if (d.length > 10) "plus ${d.dropLast(10).toCharArray().joinToString(" ")}, " else ""
        val groups = if (core.length == 10) listOf(core.take(5), core.drop(5)) else core.chunked(3)
        val body = groups.joinToString(", ") { g -> g.toCharArray().joinToString(" ") }
        return prefix + body
    }

    private fun who(info: CallerInfo): String = when {
        info.names.isNotEmpty() -> speakable(info.primary).ifBlank { "Someone" }
        info.number.isBlank() -> "Unknown caller"
        else -> "An unknown number, ${digits(info.number)},"
    }

    private fun join(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
    }

    fun first(info: CallerInfo): String {
        val extra = if (info.names.size > 1)
            " This number is also saved as ${join(info.names.drop(1).take(2).map { speakable(it) })}." else ""
        return "${who(info)} is calling.$extra"
    }

    fun repeats(info: CallerInfo): List<String> {
        val w = if (info.names.isEmpty() && info.number.isNotBlank()) "That number" else who(info)
        return listOf(
            "$w is still calling. Say answer, or decline.",
            "$w is calling again. Would you like to answer?",
            "Still $w. Answer, or decline?"
        )
    }
}

/** Answer, hang up, speaker and mute: through the phone-app service when the app is the phone app, otherwise the plain Android calls. */
object CallActions {
    private fun telecom(c: Context) = c.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager
    private fun granted(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    fun answer(c: Context): Boolean {
        if (VegaInCallService.instance?.answerRingingCallNow() == true) return true
        return runCatching { if (!granted(c)) false else { telecom(c).acceptRingingCall(); true } }.getOrDefault(false)
    }

    /** True while a call is dialing, active or on hold. Mute / hold / merge are meaningless (and mute is harmful) otherwise. */
    fun inCall(): Boolean = CallHub.state.value.phase.let { it == CallPhase.DIALING || it == CallPhase.ACTIVE || it == CallPhase.HOLDING } ||
        VegaInCallService.instance?.hasLiveCall() == true

    fun hangUp(c: Context): Boolean {
        if (VegaInCallService.instance?.endCurrentCallNow() == true) return true
        @Suppress("DEPRECATION")
        val ok = runCatching { Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && granted(c) && telecom(c).endCall() }.getOrDefault(false)
        return ok || pressDialerButton("^(end call|end|hang up|disconnect|end the call)$")
    }

    /**
     * Android gives hold / conference only to the default phone app. When Vega is not that app, the same buttons are pressed
     * on the phone's own call screen through Accessibility (works while that screen is open).
     */
    private fun pressDialerButton(labelRegex: String, onlyIfChecked: Boolean = false): Boolean {
        val a11y = VegaAccessibilityService.instance ?: return false
        val re = Regex(labelRegex, RegexOption.IGNORE_CASE)
        val line = Regex("""^\[(\d+)] button "(.*?)"(.*)$""")
        val id = a11y.agentSnapshot(120).lines().firstNotNullOfOrNull { l ->
            val m = line.find(l.trim()) ?: return@firstNotNullOfOrNull null
            if (re.matches(m.groupValues[2].trim()) && (!onlyIfChecked || m.groupValues[3].contains("(checked)"))) m.groupValues[1].toIntOrNull() else null
        } ?: return false
        return a11y.agentClick(id)
    }

    /** Hold, resume and conference: the phone-app service first, then the phone's own call screen. */
    fun hold(): Boolean = VegaInCallService.instance?.holdNow() == true || pressDialerButton("^(hold|hold call|put on hold|put call on hold)$")
    fun unhold(): Boolean = VegaInCallService.instance?.unholdNow() == true ||
        pressDialerButton("^(unhold|un-hold|resume|resume call|take off hold|hold|hold call)$")
    fun merge(): Boolean = VegaInCallService.instance?.mergeNow() == true ||
        pressDialerButton("^(merge|merge calls?|merge call|conference|conference call|add to conference|add to call|join calls?|combine calls?)$")

    /** Switch between two calls. */
    fun swap(): Boolean = VegaInCallService.instance?.swapNow() == true ||
        pressDialerButton("^(swap|swap calls?|switch calls?|switch call|swap call)$")

    /** Opens the dialer so a second call can be placed (the first one is held by the phone automatically). */
    fun addCall(c: Context): Boolean = runCatching {
        c.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    /**
     * During a call the caller can hear the assistant, so nothing is spoken: a short buzz (one for done, two for "could not") and a
     * message on the screen tell the person what happened.
     */
    fun feedback(c: Context, kind: String, ok: Boolean, reason: String?) {
        val app = c.applicationContext
        val text = if (ok) when (kind) {
            "end" -> "Call ended"; "speaker_on" -> "Speaker on"; "speaker_off" -> "Earpiece"; "mute" -> "Muted"; "unmute" -> "Unmuted"
            "hold" -> "Call on hold"; "unhold" -> "Call resumed"; "merge" -> "Calls merged"; "video" -> "Opening video call"
            "add_call" -> "Add a call"; "swap" -> "Calls swapped"; else -> "Done"
        } else (reason ?: "I could not do that")
        Handler(Looper.getMainLooper()).post {
            runCatching {
                @Suppress("DEPRECATION")
                val v = app.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(
                        if (ok) android.os.VibrationEffect.createOneShot(45, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
                        else android.os.VibrationEffect.createWaveform(longArrayOf(0, 40, 80, 40), -1)
                    )
                } else {
                    @Suppress("DEPRECATION") v?.vibrate(if (ok) longArrayOf(0, 45) else longArrayOf(0, 40, 80, 40), -1)
                }
            }
            runCatching { android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    /** The honest reason a call command did not work, in a few words. */
    fun whyNot(c: Context, kind: String): String {
        val s = CallHub.state.value
        return when {
            kind != "end" && kind != "video" && !inCall() -> "No active call"
            (kind == "merge" || kind == "swap") && s.callCount < 2 -> "You need a second call first"
            kind in setOf("hold", "unhold", "merge", "mute", "unmute", "swap") && !isDefaultPhone(c) ->
                "Open the call screen, or make ${com.vega.assistant.core.AppName.current} your phone app"
            kind == "video" -> "Video needs the number and WhatsApp"
            else -> "That is not possible right now"
        }
    }

    fun isDefaultPhone(c: Context): Boolean = runCatching { telecom(c).defaultDialerPackage == c.packageName }.getOrDefault(false)

    /** The system screen that asks the person to make this app the phone app; null when it already is. */
    fun defaultPhoneIntent(c: Context): Intent? {
        if (isDefaultPhone(c)) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = c.getSystemService(android.app.role.RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_DIALER)) rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER) else null
        } else {
            Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, c.packageName)
        }
    }

    /** Video: opens the person's WhatsApp chat and taps its "Video call" button, then confirms the "Start video call?" box (needs Accessibility). */
    fun video(c: Context, number: String): Boolean {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return false
        val phone = if (digits.length == 10) "91$digits" else digits
        val pm = c.packageManager
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { p -> runCatching { pm.getPackageInfo(p, 0); true }.getOrDefault(false) } ?: return false
        val opened = runCatching {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$phone")).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (!opened) return false
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            val line = Regex("""^\[(\d+)] button "(.*?)".*$""")
            fun find(re: Regex): Int? = VegaAccessibilityService.instance?.agentSnapshot(120)?.lines()?.firstNotNullOfOrNull { l ->
                line.find(l.trim())?.takeIf { re.containsMatchIn(it.groupValues[2]) }?.groupValues?.get(1)?.toIntOrNull()
            }
            var clicked = false
            repeat(7) {
                if (clicked) return@repeat
                delay(1_000)
                val a11y = VegaAccessibilityService.instance ?: return@launch
                val id = find(Regex("^video call$", RegexOption.IGNORE_CASE))
                if (id != null && a11y.agentClick(id)) clicked = true
            }
            if (!clicked) return@launch
            // WhatsApp may ask "Start video call?": press its confirm button (the one next to Cancel).
            repeat(3) {
                delay(900)
                val a11y = VegaAccessibilityService.instance ?: return@launch
                if (find(Regex("^cancel$", RegexOption.IGNORE_CASE)) != null) {
                    val ok = find(Regex("^(video call|call|start|ok)$", RegexOption.IGNORE_CASE))
                    if (ok != null && a11y.agentClick(ok)) return@launch
                }
            }
        }
        return true
    }

    /** Voice commands and buttons share this. Returns true only when the action really happened. */
    fun byKind(c: Context, kind: String): Boolean = when (kind) {
        "end" -> hangUp(c)
        "speaker_on" -> inCall() && setSpeaker(c, true)
        "speaker_off" -> inCall() && setSpeaker(c, false)
        "mute" -> inCall() && setMute(c, true)
        "unmute" -> inCall() && setMute(c, false)
        "hold" -> inCall() && hold()
        "unhold" -> inCall() && unhold()
        "merge" -> inCall() && merge()
        "swap" -> inCall() && swap()
        "add_call" -> inCall() && addCall(c)
        "video" -> video(c, CallHub.state.value.number)
        else -> false
    }

    fun setSpeaker(c: Context, on: Boolean): Boolean {
        val viaService = VegaInCallService.instance?.setSpeakerNow(on) == true
        if (!viaService) {
            // Android ignores AudioManager's speaker switch during a cellular call (the phone app's own route request wins), so the result is
            // checked, and the phone's own Speaker button is pressed through Accessibility when it did not change.
            val changed = runCatching {
                val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                @Suppress("DEPRECATION") run { am.isSpeakerphoneOn = on }
                @Suppress("DEPRECATION") am.isSpeakerphoneOn == on
            }.getOrDefault(false)
            if (!changed && !pressDialerButton(if (on) "^(speaker|speakerphone|loudspeaker|speaker on)$" else "^(speaker|speakerphone|loudspeaker|speaker off|earpiece|phone)$")) return false
        }
        CallHub.update { it.copy(speaker = on) }
        return true
    }

    fun setMute(c: Context, on: Boolean): Boolean {
        if (!inCall()) return false   // never mute the microphone outside a call: it would silence the assistant itself
        val viaService = VegaInCallService.instance?.setMuteNow(on) == true
        val done = viaService ||
            (if (on) pressDialerButton("^mute$") else pressDialerButton("^unmute$") || pressDialerButton("^mute$", onlyIfChecked = true)) ||
            runCatching {
                val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                am.isMicrophoneMute = on
                am.isMicrophoneMute == on
            }.getOrDefault(false)
        if (done) CallHub.update { it.copy(muted = on) }
        return done
    }
}

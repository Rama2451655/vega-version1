package com.vega.assistant.service

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.telecom.Call
import android.telecom.InCallService
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.vega.assistant.core.AppName
import com.vega.assistant.core.AssistantState
import com.vega.assistant.core.KeystoreCryptoManager
import com.vega.assistant.core.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ---- from VegaPauseTileService.kt ----
/** Quick Settings tile: tap to turn Vega off for a payment, tap again to turn it back on. */
class VegaPauseTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        val action = if (PaymentPause.isActive(this)) VegaVoiceForegroundService.ACTION_RESUME_PAYMENT
        else VegaVoiceForegroundService.ACTION_PAUSE_PAYMENT
        runCatching { startService(Intent(this, VegaVoiceForegroundService::class.java).setAction(action)) }
        qsTile?.let {
            it.state = if (action == VegaVoiceForegroundService.ACTION_PAUSE_PAYMENT) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            it.updateTile()
        }
    }

    private fun refresh() {
        val t = qsTile ?: return
        val active = PaymentPause.isActive(this)
        t.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "${AppName.current} pause"
        t.icon = Icon.createWithResource(this, android.R.drawable.ic_media_pause)
        t.updateTile()
    }
}

// ---- from DrawAskTileService.kt ----
/** Quick Settings tile "Draw and Ask": swipe down, tap it, then circle or draw on whatever you were looking at. */
class DrawAskTileService : TileService() {
    override fun onStartListening() {
        val t = qsTile ?: return
        t.state = Tile.STATE_INACTIVE
        t.label = "Draw and Ask"
        t.icon = Icon.createWithResource(this, android.R.drawable.ic_menu_edit)
        t.updateTile()
    }

    override fun onClick() {
        // The service closes the shade and waits, so the screenshot shows the app underneath.
        DrawAskOverlayService.start(this, "")
    }
}

// ---- from VegaBootReceiver.kt ----
class VegaBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        AutoWish.schedule(context)
        AutoWish.armLater(context)
        runCatching { com.vega.assistant.companion.CompanionNudger.schedule(context.applicationContext) }   // alarms are wiped on reboot; only re-set if the user turned "reach out first" on
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val micOk = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    // v15: system alarms are wiped on reboot, so put pending reminders back.
                    runCatching { ReminderScheduler.rescheduleAll(context.applicationContext) }
                    val s = SettingsDataStore(context.applicationContext, KeystoreCryptoManager()).settingsFlow.first()
                    if (micOk && s.wakeWordEnabled) {
                        ContextCompat.startForegroundService(
                            context.applicationContext,
                            Intent(context.applicationContext, VegaVoiceForegroundService::class.java)
                        )
                    }
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }
        }
    }
}

// ---- from InactiveMode.kt ----
/**
 * "Inactive" mode. After you say "inactive" the assistant keeps the microphone open for the wake name only:
 * it hears everything, answers nothing, and stays inactive (even after the app or phone restarts)
 * until you say her name. The name is whatever is typed in Settings (AppName.current).
 */
object InactiveMode {
    private const val PREFS = "vega_inactive_mode"
    private const val KEY = "inactive"
    @Volatile private var cached: Boolean? = null

    fun isInactive(context: Context): Boolean {
        cached?.let { return it }
        val v = runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        }.getOrDefault(false)
        cached = v
        return v
    }

    fun set(context: Context, inactive: Boolean) {
        cached = inactive
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, inactive).apply()
        }
    }
}

// ---- from WakeBridge.kt ----
/**
 * Small process-wide bridge between the wake-word service and the ViewModel.
 * The service only listens for the wake name; everything after that is handled by the app.
 */
object WakeBridge {
    /** Set by the ViewModel while it is alive. Receives the full heard text (e.g. "Vega open YouTube"). */
    @Volatile
    var handler: ((String) -> Unit)? = null

    /** Set by the ViewModel: true while the assistant is listening, thinking or speaking. */
    @Volatile
    var busyProvider: (() -> Boolean)? = null

    /** True while the companion's live voice chat is using the microphone: the wake word stays off so the two never fight over it. */
    @Volatile
    var companionVoiceActive: Boolean = false

    /** Set by the wake service: lets the app free the microphone before it starts its own listening. */
    @Volatile
    var pauseCallback: (() -> Unit)? = null

    /** v15.5: set by the ViewModel; the pop-up orb calls it (tap while she speaks = stop and listen, tap while listening = cancel). */
    @Volatile
    var interruptHandler: (() -> Unit)? = null

    /** v15.5: set by the wake service; true while its microphone stream is open. */
    @Volatile
    var capturingProvider: (() -> Boolean)? = null

    /** Set by the ViewModel: a call started ringing / stopped ringing (answered, rejected, missed). */
    @Volatile var ringingHandler: (() -> Unit)? = null
    @Volatile var ringEndedHandler: (() -> Unit)? = null
    fun callRinging() { ringingHandler?.invoke() }
    fun callEnded() { ringEndedHandler?.invoke() }

    /** True while Android hands this app's microphone only silence (a call is going on and the app is not allowed to share it). */
    @Volatile var captureSilenced: Boolean = false

    /** Set by the ViewModel: true when a call was answered (listen for "hang up"), false when it ended. */
    @Volatile var callActiveHandler: ((Boolean) -> Unit)? = null
    fun callActive(on: Boolean) { callActiveHandler?.invoke(on) }

    /** Master switch for saying "Vega" to interrupt her while she is speaking. */
    const val BARGE_IN_ENABLED = true

    fun interrupt() {
        interruptHandler?.invoke()
    }

    fun pauseWakeListening() {
        pauseCallback?.invoke()
    }
}

// ---- from IncomingCallReceiver.kt ----
class IncomingCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        if (state != TelephonyManager.EXTRA_STATE_RINGING) {
            CallVoice.stop()
            CallVoice.restoreRinger(context)
            val offHook = state == TelephonyManager.EXTRA_STATE_OFFHOOK
            WakeBridge.callActive(offHook)
            WakeBridge.callEnded()   // answered, rejected, missed or hung up: stop listening for "answer / reject"
            CallHub.onPhoneState(context, offHook)
            return
        }
        WakeBridge.callRinging()     // start listening for "answer" / "reject" right now (no wake name needed)

        @Suppress("DEPRECATION")
        val rawNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()
        if (rawNumber.isBlank() && ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED && intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).not()
        ) return

        val info = CallHub.lookup(context, rawNumber)
        CallHub.ringing(context, info)   // opens the call screen
        CallVoice.announce(context, CallPhrases.first(info), CallPhrases.repeats(info))
    }
}

// ---- from VegaInCallService.kt ----
class VegaInCallService : InCallService() {

    companion object {
        @Volatile
        var instance: VegaInCallService? = null
            private set

        @Volatile
        var ringingCall: Call? = null
            private set
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_RINGING) {
                ringingCall = call
            } else if (ringingCall === call) {
                ringingCall = null
                CallVoice.stop()
                CallVoice.restoreRinger(this@VegaInCallService)
                WakeBridge.callEnded()
            }
            CallHub.fromTelecom(this@VegaInCallService, call)
            CallHub.refresh(this@VegaInCallService)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) = CallHub.refresh(this@VegaInCallService)
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) = CallHub.refresh(this@VegaInCallService)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        if (call.state == Call.STATE_RINGING) {
            ringingCall = call
        }
        call.registerCallback(callCallback)
        CallHub.fromTelecom(this, call)
        CallHub.refresh(this)
    }

    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: android.telecom.CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        audioState ?: return
        CallHub.update { it.copy(speaker = audioState.route == android.telecom.CallAudioState.ROUTE_SPEAKER, muted = audioState.isMuted) }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callCallback)
        if (ringingCall === call) {
            ringingCall = null
        }
        super.onCallRemoved(call)
        if (calls.isEmpty()) CallHub.ended(this) else CallHub.refresh(this)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        ringingCall = null
        super.onDestroy()
    }

    fun answerRingingCallNow(): Boolean {
        val target = ringingCall ?: calls.firstOrNull { it.state == Call.STATE_RINGING } ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                target.answer(0)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    /** Ends the current call (active, dialing or on hold); a ringing call is rejected. */
    /** Calls that can be controlled: conference children (they have a parent) are managed through the conference call itself. */
    private val topCalls: List<Call> get() = calls.filter { it.parent == null }

    fun endCurrentCallNow(): Boolean {
        val all = topCalls.ifEmpty { calls }
        val target = all.firstOrNull { it.state == Call.STATE_ACTIVE }
            ?: all.firstOrNull { it.state == Call.STATE_DIALING || it.state == Call.STATE_CONNECTING }
            ?: all.firstOrNull { it.state == Call.STATE_HOLDING }
            ?: all.firstOrNull { it.state == Call.STATE_RINGING }
            ?: return false
        return runCatching {
            if (target.state == Call.STATE_RINGING) target.reject(false, null) else target.disconnect()
            true
        }.getOrDefault(false)
    }

    fun hasLiveCall(): Boolean = calls.isNotEmpty()

    fun holdNow(): Boolean {
        if (topCalls.any { it.state == Call.STATE_HOLDING } && topCalls.none { it.state == Call.STATE_ACTIVE }) return true   // already on hold
        val target = topCalls.firstOrNull { it.state == Call.STATE_ACTIVE } ?: return false
        return runCatching { target.hold(); true }.getOrDefault(false)
    }

    fun unholdNow(): Boolean {
        if (topCalls.any { it.state == Call.STATE_ACTIVE } && topCalls.none { it.state == Call.STATE_HOLDING }) return true   // already live
        val target = topCalls.firstOrNull { it.state == Call.STATE_HOLDING } ?: return false
        return runCatching { target.unhold(); true }.getOrDefault(false)
    }

    /** Switches between two calls: the one on hold becomes live (the live one is put on hold by the phone). */
    fun swapNow(): Boolean {
        if (topCalls.size < 2) return false
        val held = topCalls.firstOrNull { it.state == Call.STATE_HOLDING } ?: return false
        return runCatching { held.unhold(); true }.getOrDefault(false)
    }

    /** Joins two calls into one conference. */
    fun mergeNow(): Boolean {
        topCalls.firstOrNull { it.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) }
            ?.let { return runCatching { it.mergeConference(); true }.getOrDefault(false) }
        val first = topCalls.firstOrNull { it.conferenceableCalls.isNotEmpty() } ?: return false
        return runCatching { first.conference(first.conferenceableCalls[0]); true }.getOrDefault(false)
    }

    fun setSpeakerNow(on: Boolean): Boolean {
        if (calls.isEmpty()) return false
        return runCatching {
            @Suppress("DEPRECATION")
            setAudioRoute(if (on) android.telecom.CallAudioState.ROUTE_SPEAKER else android.telecom.CallAudioState.ROUTE_EARPIECE)
            true
        }.getOrDefault(false)
    }

    fun setMuteNow(mute: Boolean): Boolean {
        if (calls.isEmpty()) return false
        return runCatching { setMuted(mute); true }.getOrDefault(false)
    }

    fun rejectRingingCallNow(): Boolean {
        val target = ringingCall ?: calls.firstOrNull { it.state == Call.STATE_RINGING } ?: return false
        return runCatching {
            target.reject(false, null)
            true
        }.getOrDefault(false)
    }
}

// ---- from SuperSaver.kt ----
/**
 * Super power saving mode for Vega, plus the one-time "do not optimise my battery" request that keeps the
 * wake word alive when the phone's own Battery Saver / Ultra power saving is on.
 */
object SuperSaver {
    private const val PREFS = "vega_super_saver"
    private const val K_ON = "on"
    private const val K_ASKED = "asked_battery_exemption"

    fun isOn(c: Context): Boolean =
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(K_ON, false)

    fun set(c: Context, on: Boolean) {
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_ON, on).apply()
    }

    fun isBatteryExempt(c: Context): Boolean = runCatching {
        (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(c.packageName)
    }.getOrDefault(false)

    /**
     * Asks Android (once) to let Vega run in the background without being put to sleep. This is what makes the wake
     * word keep working in Battery Saver / Ultra power saving and with the screen off.
     */
    fun requestBatteryExemptionOnce(activity: Activity) {
        val prefs = activity.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (isBatteryExempt(activity) || prefs.getBoolean(K_ASKED, false)) return
        prefs.edit().putBoolean(K_ASKED, true).apply()
        runCatching {
            @Suppress("BatteryLife")
            activity.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))
            )
        }
    }

    /** Turns the phone's own Battery Saver on/off when the WRITE_SECURE_SETTINGS permission was granted; else false. */
    fun setSystemBatterySaver(c: Context, on: Boolean): Boolean {
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            Settings.Global.putInt(c.contentResolver, "low_power", if (on) 1 else 0)
            true
        }.getOrDefault(false)
    }
}

// ---- from PaymentGuard.kt ----
/**
 * Keeps Vega out of the way of payment and banking apps.
 *
 * Those apps refuse to work (or block taps, or show "screen overlay detected") when another app draws over them,
 * reads their screen or injects touches. While one of them is on screen, Vega therefore:
 *  - removes and never shows its pop-up / glow overlay,
 *  - does not read the screen, tap, swipe, scroll or take screenshots,
 *  - ignores the wake word (nothing is listened to or acted on during a payment),
 *  - and the screen agent flatly refuses to operate them.
 * Switch off in Settings > Payment apps if you really want the old behaviour.
 */
object PaymentGuard {
    private const val PREFS = "vega_payment_guard"
    private const val KEY_SAFE_MODE = "safe_mode"

    /** Set by the accessibility service from real window changes: true while a payment/banking app is in front. */
    @Volatile
    var paymentOnScreen: Boolean = false

    /** Set while the user has tapped "Pause for payment" (see [PaymentPause]). */
    @Volatile
    var manualPause: Boolean = false

    fun isEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SAFE_MODE, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SAFE_MODE, enabled).apply()
        if (!enabled) paymentOnScreen = false
    }

    /** True when Vega must stay completely hands-off right now. */
    fun blocked(context: Context): Boolean = manualPause || (paymentOnScreen && isEnabled(context))

    private val known = setOf(
        // UPI and wallets
        "com.google.android.apps.nbu.paisa.user",   // Google Pay
        "com.phonepe.app", "com.phonepe.simulator",
        "net.one97.paytm", "in.org.npci.upiapp",      // Paytm, BHIM
        "com.dreamplug.androidapp",                   // CRED
        "com.freecharge.android", "com.mobikwik_new",
        "in.amazon.mShop.android.shopping.pay", "com.amazon.pay",
        "com.truecaller", // UPI inside Truecaller
        "com.whatsapp.payments",
        "com.google.android.apps.walletnfcrel",        // Google Wallet
        "com.samsung.android.spay",
        "com.paypal.android.p2pmobile", "com.venmo", "com.squareup.cash",
        // Banks (the pattern below catches most others)
        "com.sbi.lotusintouch", "com.sbi.SBIFreedomPlus", "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile", "com.axis.mobile", "com.msf.kbank.mobile"
    )

    private val pattern = Regex(
        """(^|\.)(upi|bhim|phonepe|paytm|paisa|npci|mobikwik|freecharge|netbanking|mobilebanking|banking)(\.|$)|bank|wallet|\.pay(\.|$)|\.payments?(\.|$)""",
        RegexOption.IGNORE_CASE
    )

    fun isPaymentPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (pkg in known) return true
        return pattern.containsMatchIn(pkg)
    }
}

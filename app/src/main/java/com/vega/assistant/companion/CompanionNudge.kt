package com.vega.assistant.companion

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vega.assistant.MainActivity
import com.vega.assistant.core.AppForeground
import com.vega.assistant.core.KeystoreCryptoManager
import com.vega.assistant.core.SettingsDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * Scheduled "first messages" from the companion. The whole feature is OFF by default (CompanionStore.reachOutFirst):
 * a character that texts first can feel clingy, so it only happens after the user switches it on in the companion menu.
 *
 * It only ever sends a notification-style text message. The character never calls on its own.
 * The alarm is IVEGACT_X on purpose (no exact-alarm permission) and its time is random inside a calm window.
 */
object CompanionNudger {
    private const val REQ = 7731
    private const val NOTIF_ID = 7731
    const val CHANNEL = "companion_messages"
    private const val CALL_CHANNEL = "companion_calls_v2"   // new id: a channel keeps its old sound settings, so the ringing one needs a fresh id

    private fun dayStart(offset: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, offset)
        return c.timeInMillis
    }

    /** Whole local days since 1970, so "today" means the user's today. */
    private fun localDayNumber(now: Long): Long = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, REQ, Intent(ctx, CompanionNudgeReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pending(app)) }
    }

    /** Sets (or moves) the single pending alarm. Does nothing, and clears any alarm, unless the user turned the feature on. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        if (!CompanionStore.isEnabled(app) || !CompanionStore.reachOutFirst(app) ||
            CompanionStore.unansweredNudges(app) >= CompanionNudge.MAX_UNANSWERED
        ) { cancel(app); return }
        val now = System.currentTimeMillis()
        val perDay = CompanionStore.nudgesPerDay(app)
        val firstDay = if (CompanionStore.sentToday(app, localDayNumber(now)) >= perDay) 1 else 0
        val at = CompanionNudge.nextTrigger(now, perDay, ::dayStart, { Random.nextInt(it) }, firstDay)
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC, at, pending(app)) }
    }

    private fun notificationsAllowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Messages from your companion", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "An occasional message from your companion. You can turn this off inside the companion menu."
                }
            )
        }
    }

    /** Runs when the alarm fires (on a background thread). Always safe to call: every rule is checked again here. */
    fun fire(app: Context): Boolean {
        val profile = CompanionStore.loadProfile(app) ?: return false
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        val msgs = CompanionStore.loadMessages(app)
        val decision = CompanionNudge.decide(
            enabled = CompanionStore.isEnabled(app) && CompanionStore.reachOutFirst(app),
            hour = cal.get(Calendar.HOUR_OF_DAY),
            now = now,
            lastMessageAt = msgs.lastOrNull()?.time ?: 0L,
            lastNudgeAt = CompanionStore.lastNudgeAt(app),
            sentToday = CompanionStore.sentToday(app, localDayNumber(now)),
            perDay = CompanionStore.nudgesPerDay(app),
            unanswered = CompanionStore.unansweredNudges(app)
        )
        if (decision != CompanionNudge.Decision.SEND) return false
        if (AppForeground.visible || !notificationsAllowed(app)) return false   // they are in the app right now, or did not allow notifications

        // Optional (off by default): in the evening the character "rings" instead of texting. It is only a call-style notification.
        if (CompanionStore.callMe(app) && cal.get(Calendar.HOUR_OF_DAY) >= 17) {
            CompanionStore.recordNudge(app, now, localDayNumber(now))
            postIncomingCall(app, profile.characterName)
            return false
        }
        val unanswered = CompanionStore.unansweredNudges(app)
        val topic = CompanionCare.pick(profile.type, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.DAY_OF_WEEK), CompanionStore.recentCare(app), Random.nextInt(1000))
        var failed = false
        val text = runBlocking {
            val store = SettingsDataStore(app, KeystoreCryptoManager())
            val key = runCatching { store.getDecryptedApiKey() }.getOrDefault("")
            if (key.isBlank()) return@runBlocking null
            val model = runCatching { store.settingsFlow.first().geminiModel }.getOrDefault("gemini-2.5-flash")
            val nowText = SimpleDateFormat("EEEE, d MMMM yyyy, h:mm a", Locale.getDefault()).format(Date(now))
            val gap = msgs.lastOrNull()?.let { CompanionText.gapWords(now - it.time) }.orEmpty()
            CompanionEngine.reply(profile, msgs, CompanionEngine.nudgeHint(unanswered, topic?.ask.orEmpty()), key, model, nowText, CompanionStore.loadMemory(app), gap, "", true)
                .also { if (it.text == null) failed = true }.text
        } ?: return failed
        val one = CompanionText.splitBubbles(CompanionActions.extract(text, false).first, 1).firstOrNull()?.trim().orEmpty()
        if (one.isBlank()) return false

        CompanionStore.appendMessage(app, CompanionMessage(fromUser = false, text = one, time = now))
        CompanionStore.recordNudge(app, now, localDayNumber(now))
        if (topic != null) CompanionStore.addCare(app, topic.id)
        notify(app, profile.characterName, one)
        // v20: the character also SAYS it, like a person who speaks up, not only a silent notification.
        if (CompanionStore.speakNudges(app) && CompanionSpeaker.canSpeakNow(app)) {
            runCatching { CompanionSpeaker.speak(app, profile, one) }
        }
        return false
    }

    private fun postIncomingCall(app: Context, name: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(CALL_CHANNEL) == null) {
                nm?.createNotificationChannel(
                    NotificationChannel(CALL_CHANNEL, "Calls from your companion", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "An optional evening call from your companion. It rings like a call. Turn it off inside the companion menu."
                        setSound(
                            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                        )
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 700, 500, 700, 500, 700)
                    }
                )
            }
        }
        val answer = PendingIntent.getActivity(
            app, NOTIF_ID + 1,
            Intent(app, MainActivity::class.java).putExtra("open_companion", true).putExtra("companion_call", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hidden = NotificationCompat.Builder(app, CALL_CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("Incoming call").build()
        val n = NotificationCompat.Builder(app, CALL_CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(name)
            .setContentText("Incoming voice call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setTimeoutAfter(45_000L)
            .setAutoCancel(true)
            .setContentIntent(answer)
            .addAction(android.R.drawable.sym_action_call, "Answer", answer)
            .build()
        runCatching { app.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID + 1, n) }
    }

    /** Retry a failed message in about 20 minutes (twice a day at most, and not in the evening or at night). */
    fun scheduleRetry(app: Context) {
        val now = System.currentTimeMillis()
        val day = localDayNumber(now)
        if (CompanionStore.retriesToday(app, day) >= 2 || CompanionNudge.inQuietHours(Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1)) return
        CompanionStore.addRetry(app, day)
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC, now + 20 * 60_000L, pending(app)) }
    }

    /** For a message the character writes while the user is in another app (for example after finishing an order for them). */
    fun postIfBackground(app: Context, name: String, text: String) {
        if (AppForeground.visible || !notificationsAllowed(app) || text.isBlank()) return
        notify(app, name, text)
    }

    private fun notify(app: Context, name: String, text: String) {
        ensureChannel(app)
        val open = PendingIntent.getActivity(
            app, NOTIF_ID, Intent(app, MainActivity::class.java).putExtra("open_companion", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // The chat is private: the lock screen only shows that a message arrived, never what it says.
        val hidden = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(name).setContentText("New message").build()
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(name)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { app.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, n) }
    }
}

class CompanionNudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        CompanionNudger.schedule(app)          // the next one is set first, so a slow network can never stop the chain
        val pending = goAsync()
        val worker = Thread {
            var retry = false
            try { retry = CompanionNudger.fire(app) } catch (_: Throwable) { }
            finally {
                if (retry) runCatching { CompanionNudger.scheduleRetry(app) }   // slow network: try again soon instead of losing the day's message
                runCatching { pending.finish() }
            }
        }
        worker.start()
    }
}

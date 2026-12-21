package com.vega.assistant.voice

import com.vega.assistant.core.AppName
import android.Manifest
import android.app.SearchManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.vega.assistant.service.VegaAccessibilityService

/**
 * Everything in here runs fully on the device: no network, no cloud.
 * Each function returns a short sentence that Vega speaks back.
 */
class OfflineDeviceActions(private val context: Context) {

    private val app = context.applicationContext
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val camera = app.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    @Volatile private var torchOn = false
    private var torchCallbackRegistered = false

    private fun startActivitySafe(i: Intent): Boolean =
        runCatching { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)

    @Volatile private var lastOnlineAt = 0L

    /**
     * True when the phone can probably reach the internet. It used to say "offline" for a moment whenever Android
     * switched networks or another app came to the front, which stopped the agent half way. Now it checks every
     * network, and stays "online" for 45 s after the last time it saw one. A real outage still shows up at once,
     * because the actual request then fails.
     */
    fun isOnline(): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        fun usable(n: android.net.Network): Boolean =
            cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val now = System.currentTimeMillis()
        val seen = runCatching {
            val active = cm.activeNetwork
            (active != null && usable(active)) || cm.allNetworks.any { usable(it) }
        }.getOrDefault(true)
        if (seen) { lastOnlineAt = now; return true }
        return now - lastOnlineAt < 45_000L
    }

    // ---------------------------------------------------------------- Flashlight
    private fun torchCameraId(): String? {
        val cm = camera ?: return null
        return runCatching {
            cm.cameraIdList.firstOrNull { id ->
                val c = cm.getCameraCharacteristics(id)
                c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    private fun trackTorchState() {
        if (torchCallbackRegistered) return
        torchCallbackRegistered = true
        runCatching {
            camera?.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torchOn = enabled }
            }, null)
        }
    }

    fun flashlight(mode: String): String {
        val id = torchCameraId() ?: return "This phone has no flashlight."
        trackTorchState()
        val target = when (mode) {
            "on" -> true
            "off" -> false
            else -> !torchOn
        }
        return try {
            camera?.setTorchMode(id, target)
            torchOn = target
            if (target) "Flashlight on." else "Flashlight off."
        } catch (e: CameraAccessException) {
            "I couldn't reach the flashlight. Another app may be using the camera."
        } catch (e: Exception) {
            "Flashlight failed: ${e.localizedMessage ?: "error"}."
        }
    }

    // ---------------------------------------------------------------- Volume
    fun volume(action: String, percent: Int = -1): String {
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        return runCatching {
            when (action) {
                "up" -> { audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); "Volume up." }
                "down" -> { audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); "Volume down." }
                "mute" -> { audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); "Muted." }
                "unmute" -> { audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI); "Unmuted." }
                "max" -> { audio.setStreamVolume(stream, max, AudioManager.FLAG_SHOW_UI); "Volume at maximum." }
                "min" -> { audio.setStreamVolume(stream, 1, AudioManager.FLAG_SHOW_UI); "Volume at minimum." }
                "set" -> {
                    val p = percent.coerceIn(0, 100)
                    audio.setStreamVolume(stream, (max * p / 100f).toInt().coerceIn(0, max), AudioManager.FLAG_SHOW_UI)
                    "Volume set to $p percent."
                }
                else -> "Okay."
            }
        }.getOrElse { "I couldn't change the volume: ${it.localizedMessage ?: "error"}." }
    }

    // ---------------------------------------------------------------- Brightness
    fun brightness(action: String, percent: Int = -1): String {
        if (!Settings.System.canWrite(app)) {
            startActivitySafe(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${app.packageName}"))
            )
            return "Please allow 'Modify system settings' for ${AppName.current}, then ask me again."
        }
        return runCatching {
            val cr = app.contentResolver
            val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            val next = when (action) {
                "up" -> cur + 51
                "down" -> cur - 51
                "max" -> 255
                "min" -> 8
                "set" -> (percent.coerceIn(0, 100) * 255 / 100)
                else -> cur
            }.coerceIn(5, 255)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, next)
            "Brightness ${next * 100 / 255} percent."
        }.getOrElse { "I couldn't change brightness: ${it.localizedMessage ?: "error"}." }
    }

    // ---------------------------------------------------------------- Settings panels
    fun panel(kind: String): String {
        val (intents, label) = when (kind) {
            "wifi" -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_WIFI) else null,
                Intent(Settings.ACTION_WIFI_SETTINGS)
            ) to "Wi-Fi"
            "bluetooth" -> listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) to "Bluetooth"
            "hotspot" -> listOf(Intent("android.settings.TETHER_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS)) to "hotspot"
            "airplane" -> listOf(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) to "airplane mode"
            "location" -> listOf(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) to "location"
            "data" -> listOf(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)) to "mobile data"
            "dnd" -> listOf(Intent("android.settings.ZEN_MODE_SETTINGS"), Intent(Settings.ACTION_SOUND_SETTINGS)) to "Do Not Disturb"
            "nfc" -> listOf(Intent(Settings.ACTION_NFC_SETTINGS)) to "NFC"
            else -> return "I can't open that setting."
        }
        for (i in intents) if (startActivitySafe(i)) {
            return "Opening $label. Android only lets you flip it yourself."
        }
        return "I couldn't open $label settings."
    }

    /** "Turn on super power saving mode": Vega's own saver, plus the phone's Battery Saver when allowed. */
    fun powerSaver(on: Boolean): String {
        com.vega.assistant.service.SuperSaver.set(app, on)
        val system = com.vega.assistant.service.SuperSaver.setSystemBatterySaver(app, on)
        if (system) {
            return if (on) "Super power saving is on. The phone's Battery Saver is on too."
            else "Super power saving is off."
        }
        if (on) {
            val opened = startActivitySafe(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            return if (opened) "Super power saving is on in ${AppName.current}. Switch on Battery Saver or Ultra power saving in the screen that just opened. I will keep listening for my name."
            else "Super power saving is on in ${AppName.current}. I will keep listening for my name."
        }
        return "Super power saving is off."
    }

    fun openSettings(): String =
        if (startActivitySafe(Intent(Settings.ACTION_SETTINGS))) "Opening Settings." else "I couldn't open Settings."

    fun openCamera(): String =
        if (startActivitySafe(Intent(MediaStore.ACTION_IMAGE_CAPTURE)) ||
            startActivitySafe(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        ) "Opening the camera." else "I couldn't open the camera."

    // ---------------------------------------------------------------- Accessibility global actions
    fun global(kind: String): String {
        val a11y = VegaAccessibilityService.instance
            ?: return "Turn on ${AppName.current} in Accessibility settings first."
        val ok = when (kind) {
            "recents" -> a11y.openRecents()
            "notifications" -> a11y.openNotifications()
            "quick_settings" -> a11y.openQuickSettings()
            "power" -> a11y.openPowerMenu()
            else -> false
        }
        return if (ok) "Done." else "Android did not allow that action."
    }

    // ---------------------------------------------------------------- Close all background apps
    suspend fun closeAllBackgroundApps(): String {
        var killed = 0
        runCatching {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            app.packageManager.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName }.distinct()
                .filter { it != app.packageName }
                .forEach { pkg -> runCatching { am.killBackgroundProcesses(pkg); killed++ } }
        }
        val cleared = VegaAccessibilityService.instance?.closeAllRecentApps() == true
        return when {
            cleared -> "Closed all background apps."
            killed > 0 -> "Cleared background processes. Turn on ${AppName.current} in Accessibility settings so I can also clear the recent apps screen."
            else -> "Turn on ${AppName.current} in Accessibility settings first."
        }
    }

    // ---------------------------------------------------------------- Alarms and timers (system clock app, offline)
    fun setAlarm(hour24: Int, minute: Int, label: String): Boolean {
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour24)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return startActivitySafe(i)
    }

    fun setTimer(seconds: Long, label: String): Boolean {
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1L, 86_399L).toInt())
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return startActivitySafe(i)
    }

    // ---------------------------------------------------------------- Local music (MediaStore, no internet)
    fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(app, perm) == PackageManager.PERMISSION_GRANTED
    }

    private data class Track(val id: Long, val title: String, val artist: String)

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun queryTracks(): List<Track> {
        val out = ArrayList<Track>()
        val proj = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        runCatching {
            app.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iT = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iA = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while (c.moveToNext() && out.size < 20_000) {
                    out.add(Track(c.getLong(iId), c.getString(iT).orEmpty(), c.getString(iA).orEmpty()))
                }
            }
        }
        return out
    }

    private fun bestMatch(tracks: List<Track>, query: String): Track? {
        val q = norm(query)
        if (q.isEmpty()) return tracks.randomOrNull()
        tracks.firstOrNull { norm(it.title) == q }?.let { return it }
        tracks.firstOrNull { norm(it.title).contains(q) }?.let { return it }
        tracks.firstOrNull { norm(it.artist).contains(q) || q.contains(norm(it.artist)).and(norm(it.artist).length > 3) }?.let { return it }
        // word-overlap score
        val words = query.lowercase().split(" ").filter { it.length > 1 }
        return tracks.map { t ->
            val hay = (t.title + " " + t.artist).lowercase()
            t to words.count { hay.contains(it) }
        }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    fun playMusic(query: String): String {
        if (hasAudioPermission()) {
            val tracks = queryTracks()
            val t = bestMatch(tracks, query)
            if (t != null) {
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, t.id)
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "audio/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (startActivitySafe(view)) {
                    return if (t.artist.isNotBlank() && !t.artist.contains("unknown", true)) "Playing ${t.title} by ${t.artist}."
                    else "Playing ${t.title}."
                }
            } else if (tracks.isEmpty() && query.isBlank()) {
                return "I couldn't find any songs stored on this phone."
            }
        }
        // Ask the default music app to search / start playing by itself.
        val search = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, query)
        }
        if (startActivitySafe(search)) {
            return if (query.isBlank()) "Opening your music player." else "Looking for $query in your music player."
        }
        val musicApp = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        if (startActivitySafe(musicApp)) return "Opening your music player."
        return if (!hasAudioPermission()) "Allow music access for ${AppName.current} so I can play songs stored on your phone."
        else "I couldn't find a music player or matching song on this phone."
    }

    // ---------------- v15 smart pack ----------------

    /** Turn-by-turn navigation in Google Maps (mode d=drive, w=walk, l=two-wheeler, b=bicycle). */
    fun navigate(destination: String, mode: String): String {
        val q = Uri.encode(destination)
        val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q&mode=$mode"))
            .setPackage("com.google.android.apps.maps")
        if (startActivitySafe(maps)) {
            val how = when (mode) { "w" -> "walking "; "l" -> "two-wheeler "; "b" -> "cycling "; else -> "" }
            return "Starting ${how}navigation to $destination."
        }
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q"))
        return if (startActivitySafe(geo)) "Opening $destination in your maps app." else "I couldn't find a maps app."
    }

    /** Opens the SMS app with number + message filled in; you tap Send (no SMS permission needed). */
    fun composeSms(phone: String, message: String): Boolean {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)))
            .putExtra("sms_body", message)
        return startActivitySafe(i)
    }

    fun hasDndAccess(): Boolean {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    /** Answers the ringing call even when Vega is not the default phone app (needs the "answer calls" permission). */
    fun answerCallFallback(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        (app.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager).acceptRingingCall()
        true
    }.getOrDefault(false)

    /** Ends the current call without the default-phone role (Android 9+). */
    @Suppress("DEPRECATION")
    fun endCallFallback(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        (app.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager).endCall()
    }.getOrDefault(false)

    /** Rejects the ringing call without the default-phone role (Android 9+). */
    @Suppress("DEPRECATION")
    fun rejectCallFallback(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        (app.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager).endCall()
    }.getOrDefault(false)

    /** spec: max | min | half | up | down | a number (percent). */
    fun setRingVolume(spec: String): String {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_RING)
        val cur = audio.getStreamVolume(AudioManager.STREAM_RING)
        val step = maxOf(1, max / 5)
        val s = spec.trim().lowercase()
        val pct = Regex("""(\d{1,3})""").find(s)?.groupValues?.get(1)?.toIntOrNull()
        val target = when {
            s in setOf("max", "maximum", "full", "loud", "highest") -> max
            s in setOf("min", "minimum", "low", "lowest") -> 1
            s == "half" -> max / 2
            s == "up" -> cur + step
            s == "down" -> cur - step
            pct != null -> pct.coerceIn(0, 100) * max / 100
            else -> return "Tell me a ring volume, like seventy percent, max, up or down."
        }.coerceIn(0, max)
        return runCatching {
            audio.setStreamVolume(AudioManager.STREAM_RING, target, 0)
            "Ring volume is ${if (max == 0) 0 else target * 100 / max} percent."
        }.getOrElse { "Android didn't let me change the ring volume." }
    }

    /** mode: dnd_on | dnd_off | silent | vibrate | normal | status */
    fun ringerMode(mode: String): String {
        if (mode == "status") {
            return when (audio.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> "Your phone is on silent."
                AudioManager.RINGER_MODE_VIBRATE -> "Your phone is on vibrate."
                else -> "Your phone is in ring mode."
            }
        }
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        val needsDnd = mode != "vibrate" && mode != "normal"
        if ((needsDnd || audio.ringerMode == AudioManager.RINGER_MODE_SILENT) && !hasDndAccess()) {
            startActivitySafe(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "Allow ${AppName.current} under Do Not Disturb access once, then say it again."
        }
        return runCatching {
            when (mode) {
                "dnd_on" -> { nm?.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY); "Do not disturb is on." }
                "dnd_off" -> { nm?.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL); "Do not disturb is off." }
                "silent" -> { audio.ringerMode = AudioManager.RINGER_MODE_SILENT; "Phone is on silent." }
                "vibrate" -> { audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "Phone is on vibrate." }
                else -> {
                    if (hasDndAccess()) nm?.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; "Ringer is back on."
                }
            }
        }.getOrElse { "Android didn't let me change the sound mode." }
    }
}

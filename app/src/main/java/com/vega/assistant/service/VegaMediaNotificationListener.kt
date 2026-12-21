package com.vega.assistant.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

class VegaMediaNotificationListener : NotificationListenerService() {

    enum class MediaResult { SESSION, MEDIA_KEY, NO_PLAYER }

    companion object {
        @Volatile
        var pausedByVega: Boolean = false

        /** Set while Android has the listener bound (Notification Access granted). */
        @Volatile
        var instance: VegaMediaNotificationListener? = null

        /**
         * v15: "read my notifications". Returns a short spoken summary of the newest
         * message-like notifications, or null if Notification Access is off.
         */
        fun readRecentForSpeech(context: Context, max: Int = 5): String? {
            val svc = instance ?: return null
            val pm = context.packageManager
            val items = runCatching { svc.activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
                .asSequence()
                .filter { it.packageName != context.packageName }
                .filter { !it.isOngoing }
                .filter { (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0 }
                .sortedByDescending { it.postTime }
                .mapNotNull { sbn ->
                    val ex = sbn.notification.extras
                    val title = ex?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                    val body = ex?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                    if (title.isBlank() && body.isBlank()) return@mapNotNull null
                    val appLabel = runCatching {
                        pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
                    }.getOrDefault("an app")
                    val shortBody = if (body.length > 120) body.take(117) + "..." else body
                    listOf(appLabel, title, shortBody).filter { it.isNotBlank() }.distinct().joinToString(", ")
                }
                .distinct()
                .take(max)
                .toList()
            if (items.isEmpty()) return "You have no new notifications."
            return "You have ${items.size} notification${if (items.size == 1) "" else "s"}. " +
                items.mapIndexed { i, t -> "${i + 1}: $t" }.joinToString(". ") + "."
        }

        fun resumeIfPausedByVega(context: Context): Boolean {
            if (!pausedByVega) return false
            pausedByVega = false
            // Something is already playing again (the player resumed by itself when we gave the audio focus back).
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.isMusicActive) return true
            val res = dispatchMediaAction(context, "play")
            return res != MediaResult.NO_PLAYER
        }

        /** Seek the active media by deltaMs (negative = back). Returns false if no player or seeking is unsupported. */
        fun seekBy(context: Context, deltaMs: Long): Boolean = runCatching {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(context, VegaMediaNotificationListener::class.java)
            val controllers = msm.getActiveSessions(component)
            val target = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: controllers.firstOrNull() ?: return@runCatching false
            val state = target.playbackState ?: return@runCatching false
            val elapsed = if (state.state == PlaybackState.STATE_PLAYING) {
                (android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed.toLong().coerceAtLeast(1L)
            } else 0L
            val now = state.position + elapsed
            val duration = target.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            var pos = (now + deltaMs).coerceAtLeast(0L)
            if (duration > 0L) pos = pos.coerceAtMost(duration - 500L).coerceAtLeast(0L)
            target.transportControls.seekTo(pos)
            true
        }.getOrDefault(false)

        // v18: the list of active media sessions is kept up to date by Android itself (listener below), so a command does not
        // pay for a getActiveSessions() Binder round trip first. Falls back to a live lookup when the cache is empty.
        @Volatile private var cachedControllers: List<MediaController> = emptyList()
        @Volatile private var cachedAt = 0L
        private const val CACHE_MAX_AGE_MS = 60_000L

        private fun liveControllers(context: Context): List<MediaController> = runCatching {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.getActiveSessions(ComponentName(context, VegaMediaNotificationListener::class.java)).also {
                cachedControllers = it; cachedAt = SystemClock.elapsedRealtime()
            }
        }.getOrDefault(emptyList())

        /** Active sessions: from the cache when fresh, otherwise a live lookup. */
        fun controllersFast(context: Context): List<MediaController> {
            val c = cachedControllers
            if (c.isNotEmpty() && SystemClock.elapsedRealtime() - cachedAt < CACHE_MAX_AGE_MS) return c
            return liveControllers(context)
        }

        /** Call once at start-up (and again after Notification Access is granted) so the first command is already fast. */
        fun warmUp(context: Context) { liveControllers(context.applicationContext) }

        /** Canonical commands: next, previous, play, pause, toggle. */
        fun dispatchMediaAction(context: Context, command: String): MediaResult {
            if (command == "repeat") {   // play the current song / video again from the start
                return if (seekToAbsolute(context, 0L)) MediaResult.SESSION else dispatchMediaAction(context, "previous")
            }
            val keyCode = when (command) {
                "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }

            // 1) Direct session control (needs Notification Access). Works for Spotify,
            //    YT Music, Chrome/YouTube, any app that publishes a MediaSession.
            fun trySession(controllers: List<MediaController>): Boolean = runCatching {
                val target = pickTarget(controllers, command) ?: return@runCatching false
                val tc = target.transportControls
                val st = target.playbackState?.state
                val playing = st == PlaybackState.STATE_PLAYING
                when (command) {
                    "next" -> { tc.skipToNext(); if (!playing) playSoon(tc) }
                    "previous" -> {
                        // Like the headset button: a second into the song restarts it, otherwise go to the previous song.
                        tc.skipToPrevious(); if (!playing) playSoon(tc)
                    }
                    // Already paused (for example the player paused itself when the microphone opened): that is success.
                    "pause" -> if (playing || st == PlaybackState.STATE_BUFFERING) tc.pause()
                    "play" -> if (!playing) tc.play()
                    else -> if (playing) tc.pause() else tc.play()
                }
                true
            }.getOrDefault(false)
            // Cached sessions first (no Binder lookup); if that session is gone or refuses, one live lookup.
            val viaSession = trySession(controllersFast(context)) ||
                trySession(liveControllers(context))
            if (viaSession) return MediaResult.SESSION

            // 2) Fallback: system media key (no permission needed). Only claim success
            //    if something is audibly playing, or we were asked to start playback.
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val canStart = command == "play" || command == "toggle" || command == "next" || command == "previous"
            if (!canStart && !am.isMusicActive) return MediaResult.NO_PLAYER
            val sent = runCatching {
                val now = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
                am.dispatchMediaKeyEvent(KeyEvent(now, now + 20, KeyEvent.ACTION_UP, keyCode, 0))
                true
            }.getOrDefault(false)
            return if (sent) MediaResult.MEDIA_KEY else MediaResult.NO_PLAYER
        }

        private fun activeController(context: Context): MediaController? = runCatching {
            val controllers = controllersFast(context)
            controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: controllers.firstOrNull()
        }.getOrNull()

        /** Package name of the app that is playing right now (used to tune sound for video vs music), or null. */
        fun activePackage(context: Context): String? {
            val c = activeController(context) ?: return null
            return if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.packageName else null
        }

        /** "Title by Artist on App" for the active player, or null when nothing readable is playing. */
        fun nowPlaying(context: Context): String? {
            val c = activeController(context) ?: return null
            val md = c.metadata ?: return null
            val title = md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            if (title.isBlank()) return null
            val artist = (md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
                ?: md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST))?.trim().orEmpty()
            val app = runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
            }.getOrDefault("")
            return buildString {
                append(title)
                if (artist.isNotBlank()) append(" by ").append(artist)
                if (app.isNotBlank()) append(" on ").append(app)
            }
        }

        /** Jump to an exact position (0 = restart the song). False when there is no player or it cannot seek. */
        fun seekToAbsolute(context: Context, posMs: Long): Boolean = runCatching {
            val c = activeController(context) ?: return@runCatching false
            val duration = c.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            var pos = posMs.coerceAtLeast(0L)
            if (duration > 0L) pos = pos.coerceAtMost((duration - 500L).coerceAtLeast(0L))
            c.transportControls.seekTo(pos)
            if (c.playbackState?.state != PlaybackState.STATE_PLAYING) playSoon(c.transportControls)
            true
        }.getOrDefault(false)

        private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

        /** play() sent in the same instant as a skip is often ignored; a short delay lets the skip finish first. */
        private fun playSoon(tc: MediaController.TransportControls) {
            mainHandler.postDelayed({ runCatching { tc.play() } }, 120L)
        }

        private fun pickTarget(controllers: List<MediaController>, command: String): MediaController? {
            if (controllers.isEmpty()) return null
            fun state(c: MediaController) = c.playbackState?.state
            fun supports(c: MediaController): Boolean {
                val actions = c.playbackState?.actions ?: return true
                val flag = when (command) {
                    "next" -> PlaybackState.ACTION_SKIP_TO_NEXT
                    "previous" -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    else -> return true
                }
                return actions == 0L || (actions and flag) != 0L
            }
            val playing = controllers.filter { state(it) == PlaybackState.STATE_PLAYING }
            // A player that paused itself because we took the audio focus to listen is still the one the user means.
            val paused = controllers.filter { state(it) == PlaybackState.STATE_PAUSED || state(it) == PlaybackState.STATE_BUFFERING }
            return when (command) {
                "next", "previous" ->
                    playing.firstOrNull { supports(it) } ?: playing.firstOrNull()
                        ?: paused.firstOrNull { supports(it) } ?: paused.firstOrNull()
                        ?: controllers.firstOrNull { supports(it) }
                "pause" -> playing.firstOrNull()
                    ?: controllers.firstOrNull { state(it) == PlaybackState.STATE_BUFFERING }
                    ?: paused.firstOrNull()
                // play / toggle: prefer the playing one, then the most recent paused one.
                else -> playing.firstOrNull()
                    ?: controllers.firstOrNull { state(it) == PlaybackState.STATE_PAUSED }
                    ?: controllers.firstOrNull()
            }
        }

        fun isNotificationAccessEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            return flat.split(":").any {
                ComponentName.unflattenFromString(it)?.packageName == context.packageName
            }
        }

        fun openNotificationAccessSettings(context: Context) {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        sbn?.let { AutoWish.onNotification(this, it) }
    }

    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        // Keep the session cache current: Android calls this the moment a player starts, stops or changes.
        runCatching {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val l = MediaSessionManager.OnActiveSessionsChangedListener { list ->
                cachedControllers = list?.toList().orEmpty(); cachedAt = SystemClock.elapsedRealtime()
            }
            sessionsListener = l
            msm.addOnActiveSessionsChangedListener(l, ComponentName(this, VegaMediaNotificationListener::class.java),
                android.os.Handler(android.os.Looper.getMainLooper()))
            warmUp(this)
        }
    }

    private fun dropSessionsListener() {
        runCatching {
            val l = sessionsListener ?: return
            (getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).removeOnActiveSessionsChangedListener(l)
        }
        sessionsListener = null
        cachedControllers = emptyList()
    }

    override fun onListenerDisconnected() {
        dropSessionsListener()
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        dropSessionsListener()
        if (instance === this) instance = null
        super.onDestroy()
    }
}

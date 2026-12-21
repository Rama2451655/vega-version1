package com.vega.assistant.service

import com.vega.assistant.core.AppName
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay

class VegaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: VegaAccessibilityService? = null
            private set

        @Volatile
        var currentForegroundPackage: String = ""
            private set

        // Apps where the whole feed is swipe-based.
        private val REELS_PACKAGES = setOf(
            "com.instagram.android",
            "com.facebook.katana",
            "com.snapchat.android"
        )
        private const val YOUTUBE_PACKAGE = "com.google.android.youtube"

        /**
         * True when a vertical swipe is the right "next/previous":
         * Instagram/Facebook/Snapchat, or YouTube *only while Shorts is on screen*.
         * Normal YouTube videos use the media session instead.
         */
        fun isReelsAppActive(): Boolean {
            val pkg = instance?.livePackage() ?: currentForegroundPackage
            if (pkg in REELS_PACKAGES) return true
            if (pkg == YOUTUBE_PACKAGE) return instance?.isShortsOnScreen() == true
            return false
        }

        fun isYoutubeForeground(): Boolean = (instance?.livePackage() ?: currentForegroundPackage) == YOUTUBE_PACKAGE

        /** Apps where a single centre tap toggles play/pause on the current reel/short. */
        fun isTapPauseAppActive(): Boolean {
            val pkg = instance?.livePackage() ?: currentForegroundPackage
            if (pkg == "com.instagram.android" || pkg == "com.facebook.katana") return true
            if (pkg == YOUTUBE_PACKAGE) return instance?.isShortsOnScreen() == true
            return false
        }

        private fun isIgnoredPackage(pkg: String): Boolean =
            pkg.contains("systemui") || pkg.contains("inputmethod") || pkg.contains("keyboard")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }


    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Only a real window change counts as "the foreground app changed";
        // background content updates (notifications, keyboard, other apps) must not overwrite it.
        runCatching {
            if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && pkg != packageName && !isIgnoredPackage(pkg)) {
                currentForegroundPackage = pkg
                liveAt = 0L; shortsAt = 0L   // app changed: forget the cached screen answers
                val pay = PaymentGuard.isPaymentPackage(pkg)
                PaymentGuard.paymentOnScreen = pay
                // Payment apps block touches / refuse to run under an overlay, so take ours down immediately.
                if (pay && PaymentGuard.isEnabled(this) && VegaOverlayService.isShowing) VegaOverlayService.hidePopup(this)
            } else if (pkg == packageName && event.className?.toString()?.endsWith("MainActivity") == true) {
                PaymentGuard.paymentOnScreen = false   // user came back to Vega itself
            }
        }
    }

    /** Package of the app actually on screen right now (ignores Vega, system UI and keyboards). */
    @Volatile private var liveAt = 0L
    @Volatile private var liveCached = ""
    fun livePackage(): String {
        if (PaymentGuard.blocked(this)) return currentForegroundPackage
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - liveAt < 700L && liveCached.isNotEmpty()) return liveCached   // rootInActiveWindow is a slow Binder call
        val live = rootInActiveWindow?.packageName?.toString().orEmpty()
        val out = if (live.isBlank() || live == packageName || isIgnoredPackage(live)) currentForegroundPackage else live
        liveCached = out; liveAt = now
        return out
    }

    fun tapScreenCenter(): Boolean {
        val dm = resources.displayMetrics
        val path = Path().apply { moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.45f) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        return safeGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    override fun onInterrupt() {}

    /** Window tree of the front app, or null while a payment/banking app is on screen (Vega stays hands-off). */
    private val safeRoot: AccessibilityNodeInfo?
        get() = if (PaymentGuard.blocked(this)) null else rootInActiveWindow

    private fun safeGesture(
        g: GestureDescription,
        cb: GestureResultCallback?,
        h: android.os.Handler?
    ): Boolean = if (PaymentGuard.blocked(this)) false else dispatchGesture(g, cb, h)

    fun captureScreenNow(onResult: (Boolean, String) -> Unit) {
        if (PaymentGuard.blocked(this)) {
            onResult(false, "I don't take screenshots in payment or banking apps.")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                takeScreenshot(
                    android.view.Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            runCatching {
                                val hwBuffer = screenshot.hardwareBuffer
                                val bitmap = android.graphics.Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                    ?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                hwBuffer.close()
                                if (bitmap != null) {
                                    val savedPath = saveScreenshotToPictures(bitmap)
                                    bitmap.recycle()
                                    if (savedPath != null) {
                                        onResult(true, "Screenshot saved.")
                                    } else {
                                        onResult(false, "Captured screenshot, but could not save image.")
                                    }
                                } else {
                                    onResult(false, "Could not decode screenshot image.")
                                }
                            }.onFailure {
                                onResult(false, "Screenshot failed: ${it.localizedMessage ?: "error"}")
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                            if (ok) onResult(true, "Taking screenshot.")
                            else onResult(false, "Screenshot failed (code $errorCode).")
                        }
                    }
                )
            }.onFailure {
                val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                onResult(ok, if (ok) "Taking screenshot." else "Enable ${AppName.current} Accessibility service to take screenshots.")
            }
        } else {
            val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            onResult(ok, if (ok) "Taking screenshot." else "Enable ${AppName.current} Accessibility service to take screenshots.")
        }
    }

    private fun saveScreenshotToPictures(bitmap: android.graphics.Bitmap): String? {
        return runCatching {
            val filename = "Vega_Screenshot_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/VegaScreenshots")
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } else {
                @Suppress("DEPRECATION")
                val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "VegaScreenshots")
                if (!dir.exists()) dir.mkdirs()
                val file = java.io.File(dir, filename)
                java.io.FileOutputStream(file).use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                file.absolutePath
            }
        }.getOrNull()
    }


    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Best-effort Shorts detection via view ids (YouTube ids contain "reel" / "shorts"). */
    @Volatile private var shortsAt = 0L
    @Volatile private var shortsCached = false
    fun isShortsOnScreen(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - shortsAt < 1200L) return shortsCached   // the tree walk is slow; one answer per 1.2 s is plenty
        shortsCached = computeShortsOnScreen(); shortsAt = now
        return shortsCached
    }

    private fun computeShortsOnScreen(): Boolean {
        val root = safeRoot ?: return false
        var visited = 0
        fun walk(node: AccessibilityNodeInfo?, depth: Int): Boolean {
            if (node == null || depth > 14 || visited++ > 600) return false
            val id = node.viewIdResourceName.orEmpty().lowercase()
            if (id.contains("reel_player") || id.contains("shorts") || id.contains("reel_watch")) return true
            for (i in 0 until node.childCount) {
                if (walk(node.getChild(i), depth + 1)) return true
            }
            return false
        }
        return walk(root, 0)
    }

    // ---- System navigation (works in ANY app) ----
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun openPowerMenu(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    /**
     * Opens Recents and taps "Clear all" / "Close all" (label differs per phone brand).
     * If the button isn't exposed, flings each card away instead. Returns true if something was cleared.
     */
    suspend fun closeAllRecentApps(): Boolean {
        if (!performGlobalAction(GLOBAL_ACTION_RECENTS)) return false
        delay(1100)
        val labels = Regex("(clear all|close all|dismiss all|clear everything|remove all|clean all)")
        var clicked = false
        val root = safeRoot
        if (root != null) {
            bfs(root, limit = 1500) { n ->
                val t = ((n.text?.toString().orEmpty()) + " " + (n.contentDescription?.toString().orEmpty())).lowercase().trim()
                val id = n.viewIdResourceName.orEmpty().lowercase()
                if ((t.isNotEmpty() && labels.containsMatchIn(t)) || id.contains("clear_all") || id.contains("clearall") || id.contains("close_all")) {
                    var cur: AccessibilityNodeInfo? = n
                    while (cur != null) {
                        if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { clicked = true; break }
                        cur = cur.parent
                    }
                    if (!clicked) {
                        val r = android.graphics.Rect()
                        n.getBoundsInScreen(r)
                        if (!r.isEmpty) {
                            val tap = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
                            clicked = safeGesture(
                                GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(tap, 0L, 90L)).build(),
                                null, null
                            )
                        }
                    }
                    clicked
                } else false
            }
        }
        if (!clicked) {
            val dm = resources.displayMetrics
            repeat(10) {
                val path = Path().apply {
                    moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.55f)
                    lineTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.08f)
                }
                safeGesture(
                    GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 120L)).build(),
                    null, null
                )
                delay(330)
            }
            clicked = true
        }
        delay(500)
        performGlobalAction(GLOBAL_ACTION_HOME)
        return clicked
    }

    /** "Close this app": open recents, fling the current card away, then go home. Never closes Vega itself. */
    suspend fun closeCurrentApp(): Boolean {
        val pkg = livePackage() ?: currentForegroundPackage
        if (pkg == packageName) return false
        if (!performGlobalAction(GLOBAL_ACTION_RECENTS)) return false
        delay(900)
        val dm = resources.displayMetrics
        val path = Path().apply {
            moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.55f)
            lineTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.08f)
        }
        val flung = safeGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 160L)).build(),
            null, null
        )
        delay(500)
        performGlobalAction(GLOBAL_ACTION_HOME)
        return flung
    }

    /** Edit the focused text field: select_all, copy, cut, paste. */
    fun editFocusedText(kind: String): Boolean {
        val node = rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return when (kind) {
            "copy" -> node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_COPY)
            "cut" -> node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CUT)
            "paste" -> node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_PASTE)
            "select_all" -> {
                val args = android.os.Bundle().apply {
                    putInt(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, node.text?.length ?: 0)
                }
                node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
            }
            else -> false
        }
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /** "home page": taps the Home tab / button inside the app that is open (not the phone's home screen). */
    fun clickAppHomeTab(): Boolean {
        val root = safeRoot ?: return false
        for (label in listOf("home", "home tab", "homepage", "home page", "main", "feed")) {
            if (hasLabel(root, label) && clickKey(root, label)) return true
        }
        return false
    }

    private fun hasLabel(root: AccessibilityNodeInfo, label: String): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.isVisibleToUser && keyLabel(n) == label) return true
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return false
    }

    // ---- Search inside whatever app is open ----
    private fun nodeText(n: AccessibilityNodeInfo): String = buildString {
        append(n.text?.toString().orEmpty()).append(' ')
        append(n.contentDescription?.toString().orEmpty()).append(' ')
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) append(n.hintText?.toString().orEmpty()).append(' ')
        append(n.viewIdResourceName.orEmpty())
    }.lowercase()

    private inline fun bfs(root: AccessibilityNodeInfo, limit: Int = 900, visit: (AccessibilityNodeInfo) -> Boolean) {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < limit) {
            val n = queue.removeFirst()
            if (visit(n)) return
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
    }

    /** An editable field that looks like a search box (hint/id/text mentions search/query). */
    private fun findSearchField(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        bfs(root) { n ->
            if (n.isEditable && n.isVisibleToUser) {
                val t = nodeText(n)
                var score = 0
                if (t.contains("search") || t.contains("query")) score += 3
                if (t.contains("url_bar") || t.contains("omnibox")) score += 3
                if (n.isFocused && score > 0) score += 1
                if (score > bestScore) { best = n; bestScore = score }
            }
            false
        }
        return best
    }

    /** A tappable search icon / bar that opens the real search field. */
    private fun findSearchOpener(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        bfs(root) { n ->
            if (!n.isEditable && n.isVisibleToUser && nodeText(n).contains("search")) {
                var cur: AccessibilityNodeInfo? = n
                while (cur != null) {
                    if (cur.isClickable && cur.isEnabled) { found = cur; return@bfs true }
                    cur = cur.parent
                }
            }
            false
        }
        return found
    }

    private fun clickSearchSubmit(root: AccessibilityNodeInfo): Boolean {
        var clicked = false
        bfs(root) { n ->
            val t = nodeText(n)
            if (!n.isEditable && n.isVisibleToUser && (t.contains("search") || t.contains("go ") || t.endsWith(" go")) && !t.contains("history")) {
                var cur: AccessibilityNodeInfo? = n
                while (cur != null) {
                    if (cur.isClickable && cur.isEnabled) {
                        clicked = cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        return@bfs true
                    }
                    cur = cur.parent
                }
            }
            false
        }
        return clicked
    }

    /**
     * Types [query] into the search box of the foreground app and submits it.
     * Waits for the app to finish loading and taps a search icon first if needed.
     */
    suspend fun searchInCurrentApp(query: String): Boolean {
        for (attempt in 0 until 10) {
            val root = safeRoot
            if (root != null && root.packageName?.toString() != packageName) {
                val field = findSearchField(root)
                if (field != null) {
                    field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    delay(300)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
                    }
                    val typed = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    if (!typed) { delay(400); continue }
                    delay(450)
                    var submitted = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        submitted = field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    }
                    if (!submitted) safeRoot?.let { submitted = clickSearchSubmit(it) }
                    return true
                }
                if (attempt < 8) findSearchOpener(root)?.let {
                    it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    delay(800)
                    return@let
                }
            }
            delay(500)
        }
        return false
    }

    fun swipeNextReel(): Boolean = performVerticalSwipe(upward = true)

    fun swipePreviousReel(): Boolean = performVerticalSwipe(upward = false)

    /** Voice "scroll down / swipe up": fingerUp = true swipes the finger upward. */
    fun scrollScreen(fingerUp: Boolean): Boolean = performVerticalSwipe(upward = fingerUp)

    private fun performVerticalSwipe(upward: Boolean): Boolean {
        val dm = resources.displayMetrics
        val centerX = dm.widthPixels * 0.5f
        val startY = if (upward) dm.heightPixels * 0.78f else dm.heightPixels * 0.30f
        val endY = if (upward) dm.heightPixels * 0.25f else dm.heightPixels * 0.75f

        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 110L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return safeGesture(gesture, null, null)
    }

    fun lockDeviceScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun typeTextInActiveApp(spokenText: String, append: Boolean = true): Boolean {
        val root = safeRoot ?: return false
        val targetInput = findFocusedOrFirstEditableNode(root) ?: return false

        if (!targetInput.isFocused) {
            targetInput.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            targetInput.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }

        val existing = targetInput.text?.toString().orEmpty()
        val hint = targetInput.hintText?.toString().orEmpty()
        val cleanExisting = if (existing == hint) "" else existing

        val finalText = if (append && cleanExisting.isNotBlank()) {
            val sep = if (cleanExisting.last().isWhitespace()) "" else " "
            "$cleanExisting$sep${spokenText.trimStart()}"
        } else {
            spokenText.trimStart()
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        return targetInput.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Best-effort: swipe up to reveal the PIN pad, then tap each digit. Needs a numeric PIN. */
    suspend fun unlockWithPin(pin: String): Boolean {
        if (pin.isEmpty() || !pin.all { it.isDigit() }) return false
        var keypad = findKeypadRoot()          // some phones already show the PIN pad after waking: no swipe needed
        if (keypad == null) {
            val dm = resources.displayMetrics
            val path = Path().apply {
                moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.85f)
                lineTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.25f)
            }
            safeGesture(
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0L, 120L)).build(),
                null, null
            )
            // Poll for the PIN pad instead of a fixed 900 ms + retries: it is used the moment it appears.
            val deadline = System.currentTimeMillis() + 2_500L
            while (keypad == null && System.currentTimeMillis() < deadline) {
                delay(50)
                keypad = findKeypadRoot()
            }
        }
        if (keypad == null) return false

        // Read the keys once, then press them back to back (was: re-scan the whole screen and wait 180 ms per digit).
        val keys = digitKeys(keypad)
        for (digit in pin) {
            val pressed = keys[digit]?.let { pressNode(it) } ?: false
            if (!pressed) {
                val root = findKeypadRoot() ?: return false
                if (!clickKey(root, digit.toString())) return false
            }
            delay(25)
        }
        // Many devices auto-submit; tap Enter if it exists.
        findKeypadRoot()?.let { clickKey(it, "enter") }
        return true
    }

    private fun digitKeys(root: AccessibilityNodeInfo): Map<Char, AccessibilityNodeInfo> {
        val out = HashMap<Char, AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val label = keyLabel(n)
            if (label.length == 1 && label[0].isDigit() && label[0] !in out) out[label[0]] = n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return out
    }

    /** Clicks the node (or its clickable parent); falls back to a quick tap on its centre. */
    private fun pressNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        val rect = android.graphics.Rect()
        n.getBoundsInScreen(rect)
        if (rect.isEmpty) return false
        val tapPath = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
        safeGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(tapPath, 0L, 60L)).build(),
            null, null
        )
        return true
    }

    private fun findKeypadRoot(): AccessibilityNodeInfo? {
        val candidates = buildList {
            safeRoot?.let { add(it) }
            if (!PaymentGuard.blocked(this@VegaAccessibilityService)) windows.forEach { w -> w.root?.let { add(it) } }
        }
        return candidates.firstOrNull { hasDigitKeys(it) }
    }

    private fun hasDigitKeys(root: AccessibilityNodeInfo): Boolean {
        var found = 0
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val label = keyLabel(n)
            if (label.length == 1 && label[0].isDigit()) found++
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return found >= 9
    }

    private fun keyLabel(n: AccessibilityNodeInfo): String =
        (n.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
            ?: n.contentDescription?.toString()?.trim().orEmpty()).lowercase()

    private fun clickKey(root: AccessibilityNodeInfo, label: String): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val l = keyLabel(n)
            val viewId = n.viewIdResourceName?.lowercase().orEmpty()
            val match = l == label || (label == "enter" && (viewId.endsWith("key_enter") || l == "confirm" || l == "ok"))
            if (match) {
                var cur: AccessibilityNodeInfo? = n
                while (cur != null) {
                    if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                    cur = cur.parent
                }
                val rect = android.graphics.Rect()
                n.getBoundsInScreen(rect)
                if (!rect.isEmpty) {
                    val tapPath = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
                    safeGesture(
                        GestureDescription.Builder()
                            .addStroke(GestureDescription.StrokeDescription(tapPath, 0L, 90L)).build(),
                        null, null
                    )
                    return true
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return label == "enter" // Enter is optional
    }

    /** Text currently in the focused text box ("" if it only shows its hint), or null when there is no text box. */
    fun readActiveInputText(): String? {
        val root = safeRoot ?: return null
        val n = findFocusedOrFirstEditableNode(root) ?: return null
        val hint = n.hintText?.toString().orEmpty()
        val t = n.text?.toString().orEmpty()
        return if (t == hint) "" else t
    }

    /** Replaces the whole text of the focused text box. */
    fun setActiveInputText(text: String): Boolean {
        val root = safeRoot ?: return false
        val n = findFocusedOrFirstEditableNode(root) ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun clearActiveInputText(): Boolean {
        val root = safeRoot ?: return false
        val targetInput = findFocusedOrFirstEditableNode(root) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        return targetInput.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun clickSendButtonInActiveApp(): Boolean {
        val root = safeRoot ?: return false
        val sendNode = findSendButtonNode(root) ?: return false

        var current: AccessibilityNodeInfo? = sendNode
        while (current != null) {
            if (current.isClickable && current.isEnabled) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        return false
    }

    private fun findFocusedOrFirstEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            if (focused.isEditable) return focused
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isEditable && node.isVisibleToUser) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findSendButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val sendKeywords = listOf("send", "submit", "post")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var fallbackCandidate: AccessibilityNodeInfo? = null

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser && node.isEnabled) {
                val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
                val text = node.text?.toString()?.lowercase().orEmpty()
                val viewId = node.viewIdResourceName?.lowercase().orEmpty()

                val isExactSend = desc == "send" || text == "send" ||
                    viewId.endsWith(":id/send") || viewId.endsWith(":id/send_button") ||
                    viewId.contains("send_btn") || viewId.contains("button_send")

                if (isExactSend) return node

                if (fallbackCandidate == null && sendKeywords.any { kw ->
                        desc.contains(kw) || text == kw || viewId.contains(kw)
                    }
                ) {
                    fallbackCandidate = node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return fallbackCandidate
    }

    /**
     * v15.5: visible text of the current screen in reading order (for "what's on my screen").
     * Password fields are never read. Returns "" when nothing readable is on screen.
     */
    fun readScreenText(maxChars: Int = 7000): String {
        val root = safeRoot ?: return ""
        val out = StringBuilder()
        val seen = HashSet<String>()
        var visited = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (out.length >= maxChars || visited++ > 2500 || depth > 45) return
            if (!n.isVisibleToUser || n.isPassword) return
            val t = (n.text?.toString() ?: n.contentDescription?.toString()).orEmpty().replace(Regex("\\s+"), " ").trim()
            if (t.isNotBlank() && seen.add(t)) {
                if (out.length + t.length + 1 > maxChars) { out.append(t.take(maxChars - out.length)); return }
                out.append(t).append('\n')
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return out.toString().trim()
    }

    // ---------------------------------------------------------------------------------------------
    // v16 screen agent: a numbered snapshot of what is on screen, and actions on those numbers.
    // Password fields are never listed or typed into.
    // ---------------------------------------------------------------------------------------------
    private val agentNodes = HashMap<Int, AccessibilityNodeInfo>()
    private val agentLabels = HashMap<Int, String>()

    fun agentLabel(id: Int): String = agentLabels[id].orEmpty()

    /** One line per useful element: [id] kind "label". The ids are only valid until the next snapshot. */
    fun agentSnapshot(maxNodes: Int = 70): String {
        agentNodes.clear(); agentLabels.clear()
        val root = safeRoot ?: return ""
        val out = StringBuilder()
        val seen = HashSet<String>()
        var nextId = 1
        var visited = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (nextId > maxNodes || visited++ > 2500 || depth > 45) return
            if (!n.isVisibleToUser || n.isPassword) return
            val text = n.text?.toString().orEmpty().replace(Regex("\\s+"), " ").trim()
            val desc = n.contentDescription?.toString().orEmpty().replace(Regex("\\s+"), " ").trim()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.hintText?.toString().orEmpty().trim() else ""
            val label = (text.ifBlank { desc }.ifBlank { hint }).take(80)
            val kind = when {
                n.isEditable -> "field"
                n.isClickable || n.isCheckable -> "button"
                n.isScrollable -> "scroll"
                else -> "text"
            }
            if (label.isNotBlank() || n.isEditable || kind == "scroll") {
                val key = "$kind|$label"
                if (seen.add(key)) {
                    val id = nextId++
                    agentNodes[id] = n
                    agentLabels[id] = label
                    out.append('[').append(id).append("] ").append(kind)
                    if (label.isNotBlank()) out.append(" \"").append(label).append('"')
                    if (n.isEditable && text.isNotBlank() && text != hint) out.append(" (contains: \"").append(text.take(40)).append("\")")
                    if (n.isChecked) out.append(" (checked)")
                    out.append('\n')
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return out.toString().trim()
    }

    private fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 60L)).build()
        return safeGesture(g, null, null)
    }

    /** Draws a ring around an element for a few seconds. Touches pass through it. */
    fun agentHighlight(id: Int): Boolean {
        val n = agentNodes[id] ?: return false
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        if (r.isEmpty) return false
        r.inset(-24, -24)
        return runCatching {
            val wm = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
            val ring = android.view.View(this)
            ring.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 48f
                setStroke(10, android.graphics.Color.rgb(255, 60, 90))
            }
            val lp = android.view.WindowManager.LayoutParams(
                r.width(), r.height(), r.left, r.top,
                android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT
            )
            lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
            wm.addView(ring, lp)
            ring.postDelayed({ runCatching { wm.removeView(ring) } }, 5_000L)
        }.isSuccess
    }

    fun agentClick(id: Int): Boolean {
        val n = agentNodes[id] ?: return false
        var cur: AccessibilityNodeInfo? = n
        var hops = 0
        while (cur != null && hops++ < 6) {
            if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        return if (r.isEmpty) false else tapAt(r.exactCenterX(), r.exactCenterY())
    }

    fun agentType(id: Int, text: String, submit: Boolean): Boolean {
        val n = agentNodes[id] ?: return false
        if (!n.isEditable || n.isPassword) return false
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    /**
     * "Live screen feed" for the agent: a small JPEG (base64) of what is on screen right now, so Gemini can SEE apps whose
     * buttons are not in the accessibility tree (games, video, canvas, Flutter). Null in payment/banking apps or on failure.
     */
    suspend fun agentScreenshotJpeg(maxEdge: Int = 720): String? {
        if (PaymentGuard.blocked(this) || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                runCatching {
                    takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val out = runCatching {
                                val hw = screenshot.hardwareBuffer
                                val bmp = android.graphics.Bitmap.wrapHardwareBuffer(hw, screenshot.colorSpace)
                                    ?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                hw.close()
                                if (bmp == null) null else {
                                    val scale = maxEdge.toFloat() / maxOf(bmp.width, bmp.height)
                                    val small = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(
                                        bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true
                                    ) else bmp
                                    val bos = java.io.ByteArrayOutputStream()
                                    small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, bos)
                                    if (small !== bmp) small.recycle()
                                    bmp.recycle()
                                    android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
                                }
                            }.getOrNull()
                            if (cont.isActive) cont.resumeWith(Result.success(out))
                        }
                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resumeWith(Result.success(null))
                        }
                    })
                }.onFailure { if (cont.isActive) cont.resumeWith(Result.success(null)) }
            }
        }
    }

    /** Why the last screenshotBitmap() returned null: 0 none, -1 payment/banking app, -2 Android older than 11, -3 timeout/exception, else Android's own error code. */
    @Volatile var lastScreenshotError = 0

    /** Full-size screenshot of the screen right now (for Draw and Ask). Null in payment apps, below Android 11, or on failure (see lastScreenshotError). */
    suspend fun screenshotBitmap(): android.graphics.Bitmap? {
        lastScreenshotError = 0
        if (PaymentGuard.blocked(this)) { lastScreenshotError = -1; return null }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) { lastScreenshotError = -2; return null }
        val bmp = kotlinx.coroutines.withTimeoutOrNull(3_000L) {
            kotlinx.coroutines.suspendCancellableCoroutine<android.graphics.Bitmap?> { cont ->
                runCatching {
                    takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val b = runCatching {
                                val hw = screenshot.hardwareBuffer
                                val x = android.graphics.Bitmap.wrapHardwareBuffer(hw, screenshot.colorSpace)
                                    ?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                hw.close()
                                x
                            }.getOrNull()
                            if (b == null) lastScreenshotError = -3
                            if (cont.isActive) cont.resumeWith(Result.success(b))
                        }
                        override fun onFailure(errorCode: Int) {
                            lastScreenshotError = errorCode
                            if (cont.isActive) cont.resumeWith(Result.success(null))
                        }
                    })
                }.onFailure { lastScreenshotError = -3; if (cont.isActive) cont.resumeWith(Result.success(null)) }
            }
        }
        if (bmp == null && lastScreenshotError == 0) lastScreenshotError = -3
        return bmp
    }

    /** Closes the notification shade / Quick Settings panel so a screenshot shows the app underneath (Android 12+). */
    fun closeShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }
    }

    /** Tap a point given in thousandths of the screen (0..1000 each way), as seen in the screenshot. */
    fun agentTapXY(xPermille: Int, yPermille: Int): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * (xPermille.coerceIn(0, 1000) / 1000f)
        val y = dm.heightPixels * (yPermille.coerceIn(0, 1000) / 1000f)
        return tapAt(x, y)
    }

    /** down = reveal content further down the page (finger swipes up). */
    fun agentScroll(down: Boolean): Boolean = performVerticalSwipe(upward = down)

    /** Sideways swipe across the middle of the screen (carousels, stories, tabs, "previous"/"next" pages). left = finger moves left. */
    fun agentSwipeSide(left: Boolean): Boolean {
        val dm = resources.displayMetrics
        val y = dm.heightPixels * 0.5f
        val a = dm.widthPixels * (if (left) 0.82f else 0.18f)
        val b = dm.widthPixels * (if (left) 0.18f else 0.82f)
        val path = Path().apply { moveTo(a, y); lineTo(b, y) }
        return safeGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 220L)).build(), null, null)
    }

    /** Press and hold at a point (thousandths of the screen): opens context menus, selects text, picks up icons. */
    fun agentLongPressXY(xPermille: Int, yPermille: Int): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * (xPermille.coerceIn(0, 1000) / 1000f)
        val y = dm.heightPixels * (yPermille.coerceIn(0, 1000) / 1000f)
        val path = Path().apply { moveTo(x, y) }
        return safeGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 700L)).build(), null, null)
    }

    /** Notification shade and recent apps, so the agent can reach what apps do not show on their own screen. */
    fun agentNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun agentRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
}

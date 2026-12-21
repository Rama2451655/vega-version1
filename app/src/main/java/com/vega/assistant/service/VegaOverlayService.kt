package com.vega.assistant.service

import com.vega.assistant.core.AppName
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.vega.assistant.MainActivity
import com.vega.assistant.core.AssistantState
import com.vega.assistant.ui.components.GeminiEdgeGlow
import com.vega.assistant.ui.components.GeminiStylePill
import com.vega.assistant.ui.components.VegaMini3DCircleBubble
import com.vega.assistant.ui.components.VegaRoamingParrotsAroundPopup
import com.vega.assistant.ui.components.VegaParrotPerchedFrame
import com.vega.assistant.ui.components.VegaBottomCaption
import com.vega.assistant.ui.theme.VegaTheme
import kotlin.math.roundToInt

class VegaOverlayService : Service() {

    companion object {
        const val ACTION_SHOW = "com.vega.assistant.overlay.SHOW"
        const val ACTION_UPDATE = "com.vega.assistant.overlay.UPDATE"
        const val ACTION_SHRINK_CIRCLE = "com.vega.assistant.overlay.SHRINK_CIRCLE"
        const val ACTION_HIDE = "com.vega.assistant.overlay.HIDE"
        const val EXTRA_STATE = "extra_state"
        const val EXTRA_HEADLINE = "extra_headline"
        const val EXTRA_SUBTEXT = "extra_subtext"
        const val EXTRA_HEARD = "extra_heard"
        const val EXTRA_REPLY = "extra_reply"
        const val EXTRA_COMPACT_CIRCLE = "extra_compact_circle"

        fun canDrawOverlay(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

        fun openOverlayPermissionSettings(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
            }
        }

        /** True while the pop-up/glow windows are on screen (read by the accessibility service). */
        @Volatile
        var isShowing: Boolean = false

        fun showPopup(
            context: Context,
            state: AssistantState = AssistantState.LISTENING,
            headline: String = "Yes",
            subText: String = "Say \"${AppName.current}\", \"Hey ${AppName.current}\", or \"Ok ${AppName.current}\"",
            compactCircle: Boolean? = null,   // null = keep whatever the pop-up is now (full or tiny orb)
            heard: String? = null,   // what the user said (null = leave as is, "" = clear)
            reply: String? = null    // what Vega answers (null = leave as is, "" = clear)
        ) {
            if (!canDrawOverlay(context)) return
            if (PaymentGuard.blocked(context)) return   // never draw over payment / banking apps
            val intent = Intent(context, VegaOverlayService::class.java).apply {
                action = ACTION_SHOW
                if (heard != null) putExtra(EXTRA_HEARD, heard)
                if (reply != null) putExtra(EXTRA_REPLY, reply)
                putExtra(EXTRA_STATE, state.name)
                putExtra(EXTRA_HEADLINE, headline)
                putExtra(EXTRA_SUBTEXT, subText)
                if (compactCircle != null) putExtra(EXTRA_COMPACT_CIRCLE, compactCircle)
            }
            runCatching { context.startService(intent) }
        }

        fun shrinkToCircle(context: Context) {
            if (!canDrawOverlay(context)) return
            val intent = Intent(context, VegaOverlayService::class.java).apply {
                action = ACTION_SHRINK_CIRCLE
            }
            runCatching { context.startService(intent) }
        }

        fun hidePopup(context: Context) {
            val intent = Intent(context, VegaOverlayService::class.java).apply {
                action = ACTION_HIDE
            }
            runCatching { context.startService(intent) }
        }
    }

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var glowView: ComposeView? = null
    private var glowAdded = false
    private var captionView: ComposeView? = null
    private var captionAdded = false
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAdded = false

    private var uiState by mutableStateOf(AssistantState.LISTENING)
    private var headline by mutableStateOf("Yes")
    private var subText by mutableStateOf("${AppName.current} Pop-Up Ready")
    private var heardText by mutableStateOf("")
    private var replyText by mutableStateOf("")
    private var isCompactCircle by mutableStateOf(false)

    private val serviceOwner = ServiceComposeOwner()

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        serviceOwner.onCreate()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlayView()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHRINK_CIRCLE -> {
                if (!isCompactCircle) {
                    isCompactCircle = true
                    updateWindowLayoutForMode()
                }
            }
            ACTION_SHOW, ACTION_UPDATE -> {
                if (PaymentGuard.blocked(this)) {
                    removeOverlayView()
                    stopSelf()
                    return START_NOT_STICKY
                }
                intent.getStringExtra(EXTRA_STATE)?.let { name ->
                    uiState = runCatching { AssistantState.valueOf(name) }.getOrDefault(AssistantState.LISTENING)
                }
                intent.getStringExtra(EXTRA_HEADLINE)?.let { headline = it }
                intent.getStringExtra(EXTRA_SUBTEXT)?.let { subText = it }
                if (intent.hasExtra(EXTRA_HEARD)) heardText = intent.getStringExtra(EXTRA_HEARD).orEmpty()
                if (intent.hasExtra(EXTRA_REPLY)) replyText = intent.getStringExtra(EXTRA_REPLY).orEmpty()
                if (intent.hasExtra(EXTRA_COMPACT_CIRCLE)) {
                    isCompactCircle = intent.getBooleanExtra(EXTRA_COMPACT_CIRCLE, false)
                }
                // v15.5: the Gemini-style pill is slim and shows the answer, so it no longer collapses while speaking.
                // It still shrinks to the tiny circle the moment you touch anything outside it (see the touch listener).
                serviceOwner.onResume()
                attachOverlayViewIfNeeded()
                updateWindowLayoutForMode()
            }
        }
        return START_STICKY
    }

    private fun updateWindowLayoutForMode() {
        val wm = windowManager ?: return
        val view = composeView ?: return
        val params = layoutParams ?: return
        if (!isAdded) return

        if (isCompactCircle) {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.gravity = Gravity.BOTTOM or Gravity.END
            if (params.x == 0) params.x = 28
            if (params.y == 0) params.y = 140
        } else {
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            params.x = 0
            params.y = 20
        }
        runCatching { wm.updateViewLayout(view, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlayViewIfNeeded() {
        if (!canDrawOverlay(this)) return
        val wm = windowManager ?: return

        // v15.5: touch-through glowing screen edge (added first so the pill sits above it)
        if (glowView == null) {
            glowView = ComposeView(this).apply {
                setViewTreeLifecycleOwner(serviceOwner)
                setViewTreeViewModelStoreOwner(serviceOwner)
                setViewTreeSavedStateRegistryOwner(serviceOwner)
                setContent { VegaTheme { GeminiEdgeGlow(state = uiState) } }
            }
        }
        if (!glowAdded && glowView != null) {
            val glowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val glowParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                glowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            runCatching {
                wm.addView(glowView, glowParams)
                glowAdded = true
            }
        }

        // Bottom caption: only drawn while the pop-up is the tiny orb; touch-through, so it never blocks the screen.
        if (captionView == null) {
            captionView = ComposeView(this).apply {
                setViewTreeLifecycleOwner(serviceOwner)
                setViewTreeViewModelStoreOwner(serviceOwner)
                setViewTreeSavedStateRegistryOwner(serviceOwner)
                setContent {
                    VegaTheme {
                        if (isCompactCircle) VegaBottomCaption(heard = heardText, reply = replyText, state = uiState)
                    }
                }
            }
        }
        if (!captionAdded && captionView != null) {
            val capType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val capParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                capType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = 28 }
            runCatching {
                wm.addView(captionView, capParams)
                captionAdded = true
            }
        }

        if (composeView == null) {
            val view = ComposeView(this).apply {
                setViewTreeLifecycleOwner(serviceOwner)
                setViewTreeViewModelStoreOwner(serviceOwner)
                setViewTreeSavedStateRegistryOwner(serviceOwner)
                // When user touches anywhere outside the card while using their phone, shrink into compact 3D circle!
                setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_OUTSIDE && !isCompactCircle) {
                        isCompactCircle = true
                        updateWindowLayoutForMode()
                    }
                    false
                }
                setContent {
                    VegaTheme {
                        if (isCompactCircle) {
                            Box(
                                modifier = Modifier
                                    .wrapContentSize()
                                    .padding(6.dp)
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, dragAmount: Offset ->
                                            change.consume()
                                            val (dx, dy) = dragAmount
                                            val p: WindowManager.LayoutParams =
                                                this@VegaOverlayService.layoutParams ?: return@detectDragGestures
                                            p.x = (p.x - dx.roundToInt()).coerceAtLeast(8)
                                            p.y = (p.y - dy.roundToInt()).coerceAtLeast(24)
                                            runCatching { wm.updateViewLayout(this@apply, p) }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier.size(128.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    VegaRoamingParrotsAroundPopup(
                                        reducedMotion = false,
                                        lowPerformance = false,
                                        modifier = Modifier.matchParentSize()
                                    )
                                    VegaMini3DCircleBubble(
                                        state = uiState,
                                        reducedMotion = false,
                                        onTapBubble = {
                                            isCompactCircle = false
                                            updateWindowLayoutForMode()
                                        }
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                VegaParrotPerchedFrame(reducedMotion = false) {
                                GeminiStylePill(
                                    state = uiState,
                                    headlineText = headline,
                                    heardText = heardText,
                                    replyText = replyText,
                                    onOrbClick = { WakeBridge.interrupt() },
                                    onMinimize = {
                                        isCompactCircle = true
                                        updateWindowLayoutForMode()
                                    },
                                    onOpenApp = {
                                        val openApp = Intent(this@VegaOverlayService, MainActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        }
                                        runCatching { startActivity(openApp) }
                                        hidePopup(this@VegaOverlayService)
                                    },
                                    onDismiss = { hidePopup(this@VegaOverlayService) }
                                )
                                }
                            }
                        }
                    }
                }
            }
            composeView = view
        }

        isShowing = true
        if (!isAdded && composeView != null) {
            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                if (isCompactCircle) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = if (isCompactCircle) (Gravity.BOTTOM or Gravity.END) else (Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                x = if (isCompactCircle) 28 else 0
                y = if (isCompactCircle) 140 else 20
            }
            layoutParams = params

            runCatching {
                wm.addView(composeView, params)
                isAdded = true
            }
        }
    }

    private fun removeOverlayView() {
        isShowing = false
        serviceOwner.onPause()
        if (isAdded && composeView != null) {
            runCatching { windowManager?.removeView(composeView) }
            isAdded = false
        }
        composeView = null
        layoutParams = null
        if (glowAdded && glowView != null) {
            runCatching { windowManager?.removeView(glowView) }
            glowAdded = false
        }
        glowView = null
        if (captionAdded && captionView != null) {
            runCatching { windowManager?.removeView(captionView) }
            captionAdded = false
        }
        captionView = null
    }

    override fun onDestroy() {
        removeOverlayView()
        serviceOwner.onDestroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private class ServiceComposeOwner : SavedStateRegistryOwner, ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
        override val viewModelStore: ViewModelStore get() = store

        fun onCreate() {
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }

        fun onResume() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun onPause() {
            if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
        }

        fun onDestroy() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            store.clear()
        }
    }
}

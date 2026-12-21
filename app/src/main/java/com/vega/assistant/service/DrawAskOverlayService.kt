package com.vega.assistant.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.text.method.ScrollingMovementMethod
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.vega.assistant.core.AppName
import com.vega.assistant.core.KeystoreCryptoManager
import com.vega.assistant.core.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * "Draw, circle and ask anything" screen overlay.
 *
 * 1. A screenshot of the current screen is taken first (Accessibility screenshot, so the overlay is not in it).
 * 2. A full-screen layer appears: CIRCLE mode (circle something and the answer comes at once, like Circle to Search),
 *    DRAW mode (scribble / underline / arrows on anything, then type a question and press send).
 * 3. The marked screenshot, plus a clean crop of the marked area, goes to Gemini with the question; the answer is shown
 *    in a panel and can be read aloud.
 *
 * Start it with [start] (voice command, Quick Settings tile or anything else). Never runs in payment / banking apps.
 */
class DrawAskOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.vega.assistant.drawask.START"
        const val ACTION_STOP = "com.vega.assistant.drawask.STOP"
        const val EXTRA_QUESTION = "extra_question"

        fun start(context: Context, question: String = "") {
            val i = Intent(context, DrawAskOverlayService::class.java).setAction(ACTION_START).putExtra(EXTRA_QUESTION, question)
            runCatching { context.startService(i) }
        }

        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, DrawAskOverlayService::class.java).setAction(ACTION_STOP)) }
        }

        private const val DEFAULT_QUESTION =
            "What is this? Explain it briefly. If it is a product, place, person's work, plant, animal, food or text, say what it is and one useful fact."
    }

    private enum class Mode { CIRCLE, DRAW }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var startJob: Job? = null
    private var askJob: Job? = null

    private var wm: WindowManager? = null
    private var root: FrameLayout? = null
    private var drawView: DrawView? = null
    private var input: EditText? = null
    private var answerView: TextView? = null
    private var statusView: TextView? = null
    private var readBtn: TextView? = null
    private var circleBtn: TextView? = null
    private var drawBtn: TextView? = null
    private var screenshot: Bitmap? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastAnswer = ""
    private var mode = Mode.CIRCLE

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> closeOverlay()
            else -> begin(intent?.getStringExtra(EXTRA_QUESTION).orEmpty())
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        removeViews()
        tts?.let { runCatching { it.stop(); it.shutdown() } }
        tts = null
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------------------------------ start / stop

    private fun begin(presetQuestion: String) {
        if (!VegaOverlayService.canDrawOverlay(this)) {
            VegaOverlayService.openOverlayPermissionSettings(this)
            stopSelf()
            return
        }
        startJob?.cancel()
        askJob?.cancel()
        removeViews()
        toast("Opening Draw and Ask…")
        startJob = scope.launch {
            val a11y = VegaAccessibilityService.instance
            if (a11y == null) {
                if (accessibilityListedAsOn()) {
                    toast("Accessibility shows ON but is not connected (this happens after an app update). Turn ${AppName.current} OFF, then ON again, then try once more.")
                } else {
                    toast("Turn on ${AppName.current} in Accessibility settings first.")
                }
                openAccessibilitySettings()
                stopSelf()
                return@launch
            }
            a11y.closeShade()            // if it was started from the Quick Settings tile, the shade must be gone first
            delay(650L)                  // pop-up / shade / keyboard animations finish, so the screenshot is clean
            var shot = a11y.screenshotBitmap()
            if (shot == null && a11y.lastScreenshotError == 3) {   // Android allows one screenshot per second: wait and retry once
                delay(1_300L)
                shot = a11y.screenshotBitmap()
            }
            if (shot == null) {
                toast(screenshotErrorText(a11y.lastScreenshotError))
                stopSelf()
                return@launch
            }
            screenshot = shot
            lastAnswer = ""
            mode = Mode.CIRCLE
            showOverlay(presetQuestion)
        }
    }

    /** True when Android's own list says our Accessibility service is switched on (even if it has not connected yet). */
    private fun accessibilityListedAsOn(): Boolean = runCatching {
        val list = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val cn = android.content.ComponentName(this, VegaAccessibilityService::class.java)
        list.split(':').any { it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true) }
    }.getOrDefault(false)

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun screenshotErrorText(code: Int): String = when (code) {
        -1 -> "I don't capture payment or banking apps."
        -2 -> "Draw and Ask needs Android 11 or newer."
        2 -> "Android did not allow screenshots. Turn ${AppName.current} Accessibility OFF and ON again."
        3 -> "Android allows one screenshot per second. Wait a moment and try again."
        6 -> "This screen is protected, so it cannot be captured."
        else -> "Could not capture the screen (code $code). Turn Accessibility OFF and ON once, then try again."
    }

    private fun closeOverlay() {
        startJob?.cancel()
        askJob?.cancel()
        tts?.let { runCatching { it.stop() } }
        removeViews()
        stopSelf()
    }

    private fun removeViews() {
        runCatching { hideKeyboard() }
        root?.let { v -> runCatching { wm?.removeViewImmediate(v) } }
        root = null
        drawView = null
        input = null
        answerView = null
        statusView = null
        readBtn = null
        circleBtn = null
        drawBtn = null
        screenshot?.let { runCatching { if (!it.isRecycled) it.recycle() } }
        screenshot = null
    }

    // ------------------------------------------------------------------------------------------ UI

    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun roundBg(color: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

    private fun chip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        background = roundBg(0x33FFFFFF, 18f)
        setOnClickListener { onClick() }
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(28f)
    }

    private fun showOverlay(presetQuestion: String) {
        val manager = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = manager
        val dm = resources.displayMetrics

        val frame = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closeOverlay(); return true
                }
                return super.dispatchKeyEvent(event)
            }
        }

        // drawing layer: always exactly as tall as the screen, so marks stay where they are when the keyboard opens
        val dv = DrawView(this) { circled -> onStrokeFinished(circled) }
        drawView = dv
        frame.addView(dv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dm.heightPixels, Gravity.TOP))

        // top bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            background = roundBg(0xCC10131A.toInt(), 24f)
        }
        val circleChip = chip("⭕ Circle") { setMode(Mode.CIRCLE) }
        val drawChip = chip("✏️ Draw") { setMode(Mode.DRAW) }
        circleBtn = circleChip; drawBtn = drawChip
        val undo = chip("↩") { drawView?.undo() }
        val clear = chip("🗑") { drawView?.clearAll(); answerView?.visibility = View.GONE; readBtn?.visibility = View.GONE; statusView?.text = hintText() }
        val close = chip("✕") { closeOverlay() }
        val lp = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6f) } }
        bar.addView(circleChip, lp()); bar.addView(drawChip, lp()); bar.addView(undo, lp()); bar.addView(clear, lp()); bar.addView(close, lp())
        frame.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = statusBarHeight() + dp(8f)
        })

        // bottom panel: status, answer, input
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = roundBg(0xE610131A.toInt(), 22f)
        }
        val status = TextView(this).apply {
            setTextColor(0xFFB8C0D0.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        statusView = status
        val answer = TextView(this).apply {
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 10
            movementMethod = ScrollingMovementMethod()
            visibility = View.GONE
            setPadding(0, dp(6f), 0, dp(6f))
        }
        answerView = answer
        val read = chip("🔊 Read aloud") { speak(lastAnswer) }.apply { visibility = View.GONE }
        readBtn = read

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val et = EditText(this).apply {
            hint = "Ask anything about this…"
            setHintTextColor(0x99FFFFFF.toInt())
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            maxLines = 3
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = roundBg(0x26FFFFFF, 20f)
            setText(presetQuestion)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) { ask(); true } else false
            }
        }
        input = et
        val send = TextView(this).apply {
            text = "➤"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            background = roundBg(0xFF5B6CFF.toInt(), 22f)
            setOnClickListener { ask() }
        }
        row.addView(et, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(send, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(8f) })

        panel.addView(status)
        panel.addView(answer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        panel.addView(read, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
        panel.addView(row)
        frame.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(10f), 0, dp(10f), dp(12f))
        })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        root = frame
        runCatching { manager.addView(frame, params) }.onFailure {
            toast("Could not draw over the screen. Check the 'Display over other apps' permission.")
            closeOverlay()
            return
        }
        setMode(Mode.CIRCLE)
    }

    private fun hintText(): String =
        if (mode == Mode.CIRCLE) "Circle what you want to know about" else "Draw on anything, then type a question and press ➤"

    private fun setMode(m: Mode) {
        mode = m
        drawView?.circleMode = (m == Mode.CIRCLE)
        circleBtn?.background = roundBg(if (m == Mode.CIRCLE) 0xFF5B6CFF.toInt() else 0x33FFFFFF, 18f)
        drawBtn?.background = roundBg(if (m == Mode.DRAW) 0xFF5B6CFF.toInt() else 0x33FFFFFF, 18f)
        if (askJob?.isActive != true) statusView?.text = hintText()
    }

    private fun hideKeyboard() {
        val v = input ?: return
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun toast(msg: String) = Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------------------------------------ asking

    /** Circle mode answers the moment the finger lifts (Circle to Search); Draw mode waits for the send button. */
    private fun onStrokeFinished(circled: Boolean) {
        if (circled && mode == Mode.CIRCLE) ask()
    }

    private fun ask() {
        val dv = drawView ?: return
        val shot = screenshot ?: return
        hideKeyboard()
        val typed = input?.text?.toString()?.trim().orEmpty()
        val question = typed.ifBlank { DEFAULT_QUESTION }
        val hasMarks = dv.hasMarks()
        statusView?.text = "Thinking…"
        answerView?.visibility = View.GONE
        readBtn?.visibility = View.GONE
        askJob?.cancel()

        // image work happens on the main thread only for the (cheap) marking; the rest runs on IO
        val images: List<String> = runCatching { dv.renderForModel(shot) }.getOrDefault(emptyList())
        if (images.isEmpty()) {
            statusView?.text = "Could not read the screen. Try again."
            return
        }
        askJob = scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { callGemini(question, images, hasMarks) } }
            val text = result.getOrElse { "I couldn't get an answer (${it.message ?: "network problem"}). Check your internet and Gemini key." }
            lastAnswer = text
            statusView?.text = if (hasMarks) "Answer about the marked area" else "Answer about the screen"
            answerView?.text = text
            answerView?.scrollTo(0, 0)
            answerView?.visibility = View.VISIBLE
            readBtn?.visibility = View.VISIBLE
        }
    }

    private fun callGemini(question: String, images: List<String>, hasMarks: Boolean): String {
        val store = SettingsDataStore(applicationContext, KeystoreCryptoManager())
        val (apiKey, settings) = kotlinx.coroutines.runBlocking { store.getDecryptedApiKey() to store.settingsFlow.first() }
        if (apiKey.isBlank()) return "Add your Gemini API key in ${AppName.current} Settings first."
        val model = settings.geminiModel.ifBlank { "gemini-2.5-flash" }

        val sys = "You are ${AppName.current}, a friendly phone assistant. The user is looking at their phone screen. " +
            (if (hasMarks) "Image 1 is the full screen with the user's own marks (circles or drawing) on it. Image 2, if present, is a clean close-up of the marked area. Answer about what the user marked. "
            else "Image 1 is the full screen. ") +
            "Answer the user's question directly in plain text, no markdown, no bullet symbols, at most about 110 words. " +
            "If the marked area is text, read or explain it. If you are unsure, say so briefly. Never reveal passwords, OTPs or card numbers you can see."

        val parts = JSONArray().put(JSONObject().put("text", question))
        images.forEach { parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", it))) }
        val payload = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().apply {
                put("temperature", 0.3)
                put("maxOutputTokens", 700)
                if (model.contains("2.5")) put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            })

        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connectTimeout = 8_000
            readTimeout = 25_000
            doOutput = true
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()); it.flush() }
            val code = conn.responseCode
            if (code !in 200..299) return "Gemini said error $code. Check the API key in Settings."
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val ps = JSONObject(body).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val sb = StringBuilder()
            if (ps != null) for (i in 0 until ps.length()) sb.append(ps.optJSONObject(i)?.optString("text").orEmpty())
            return sb.toString().replace("**", "").replace("* ", "• ").trim().ifBlank { "I couldn't tell from that. Try circling it again." }
        } finally {
            conn.disconnect()
        }
    }

    private fun speak(text: String) {
        if (text.isBlank()) return
        val t = tts
        if (t != null && ttsReady) {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, com.vega.assistant.voice.VoiceBoost.prepare(applicationContext), "drawask")
            return
        }
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = Locale.getDefault()
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, com.vega.assistant.voice.VoiceBoost.prepare(applicationContext), "drawask")
            }
        }
    }

    // ------------------------------------------------------------------------------------------ drawing layer

    /** Finger drawing. Circle mode: one glowing loop, everything outside it dims. Draw mode: any number of strokes. */
    private class DrawView(context: Context, private val onStrokeEnd: (circled: Boolean) -> Unit) : View(context) {

        var circleMode = true
            set(value) {
                if (field != value) { field = value; clearAll() }
            }

        private val strokes = ArrayList<Path>()
        private var current: Path? = null
        private var lastX = 0f
        private var lastY = 0f

        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            strokeWidth = 14f; color = 0x885B6CFF.toInt(); maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL)
        }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            strokeWidth = 7f; color = Color.WHITE
        }
        private val scrim = 0x99000000.toInt()

        init { setLayerType(LAYER_TYPE_SOFTWARE, null) }   // BlurMaskFilter needs software rendering

        fun hasMarks() = strokes.isNotEmpty() || current != null
        fun clearAll() { strokes.clear(); current = null; invalidate() }
        fun undo() { if (strokes.isNotEmpty()) strokes.removeAt(strokes.size - 1); invalidate() }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (circleMode) strokes.clear()
                    current = Path().apply { moveTo(e.x, e.y) }
                    lastX = e.x; lastY = e.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val p = current ?: return true
                    p.quadTo(lastX, lastY, (e.x + lastX) / 2f, (e.y + lastY) / 2f)
                    lastX = e.x; lastY = e.y
                }
                MotionEvent.ACTION_UP -> {
                    val p = current
                    current = null
                    if (p != null) {
                        p.lineTo(e.x, e.y)
                        val b = RectF(); p.computeBounds(b, true)
                        val big = b.width() > 60f || b.height() > 60f          // ignore accidental taps
                        if (big) {
                            if (circleMode) p.close()
                            strokes.add(p)
                        }
                        invalidate()
                        if (big) onStrokeEnd(circleMode)
                    }
                }
                MotionEvent.ACTION_CANCEL -> { current = null; invalidate() }
            }
            invalidate()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val all = ArrayList<Path>(strokes).also { l -> current?.let { l.add(it) } }
            if (circleMode && all.isNotEmpty()) {
                // dim everything except the circled area
                canvas.save()
                val hole = Path()
                all.forEach { hole.addPath(it) }
                canvas.clipOutPath(hole)
                canvas.drawColor(scrim)
                canvas.restore()
            } else if (!circleMode) {
                canvas.drawColor(0x22000000)
            } else {
                canvas.drawColor(0x33000000)
            }
            all.forEach { canvas.drawPath(it, glow); canvas.drawPath(it, line) }
        }

        /** Union of all marks, in view pixels (null when nothing is drawn). */
        private fun markBounds(): RectF? {
            if (strokes.isEmpty()) return null
            val u = RectF(); var first = true
            for (p in strokes) {
                val b = RectF(); p.computeBounds(b, true)
                if (first) { u.set(b); first = false } else u.union(b)
            }
            return u
        }

        /**
         * Builds the images sent to Gemini (base64 JPEG): 1) full screenshot with the marks drawn on it,
         * 2) a clean, padded crop of the marked area (only when something is marked).
         */
        fun renderForModel(shot: Bitmap): List<String> {
            val vw = width.toFloat().coerceAtLeast(1f)
            val vh = height.toFloat().coerceAtLeast(1f)
            val sx = shot.width / vw
            val sy = shot.height / vh
            val out = ArrayList<String>()

            val annotated = shot.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(annotated)
            if (strokes.isNotEmpty()) {
                c.scale(sx, sy)
                val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                    strokeWidth = 8f; color = 0xFFFF2D55.toInt()
                }
                strokes.forEach { c.drawPath(it, markPaint) }
            }
            out += toJpegBase64(annotated, 1280)
            annotated.recycle()

            markBounds()?.let { b ->
                val padX = b.width() * 0.15f + 24f
                val padY = b.height() * 0.15f + 24f
                val l = ((b.left - padX) * sx).toInt().coerceIn(0, shot.width - 2)
                val t = ((b.top - padY) * sy).toInt().coerceIn(0, shot.height - 2)
                val r = ((b.right + padX) * sx).toInt().coerceIn(l + 1, shot.width)
                val btm = ((b.bottom + padY) * sy).toInt().coerceIn(t + 1, shot.height)
                if (r - l > 8 && btm - t > 8) {
                    val crop = Bitmap.createBitmap(shot, l, t, r - l, btm - t)
                    out += toJpegBase64(crop, 1024)
                    crop.recycle()
                }
            }
            return out
        }

        private fun toJpegBase64(bmp: Bitmap, maxEdge: Int): String {
            val scale = maxEdge.toFloat() / maxOf(bmp.width, bmp.height)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
            val bos = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 80, bos)
            if (small !== bmp) small.recycle()
            return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
        }
    }
}

package ai.freefall.android.overlay

import ai.freefall.android.FreefallApplication
import ai.freefall.android.R
import ai.freefall.android.core.BuddyState
import ai.freefall.android.core.KillSwitch
import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class InkShape(
    val id: String,
    val verb: String,
    val x1: Float,
    val y1: Float,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val label: String? = null,
    val colorHex: Int = 0xFFFF6233.toInt(),
    val keep: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class OverlayConfirmPrompt(
    val command: String,
    val reason: String,
    val secondsLeft: Int,
)

class FloatingCompanionService : Service() {
    private var wm: WindowManager? = null
    private var inkCanvasView: GuideInkCanvasView? = null
    private var companionWidget: LinearLayout? = null
    private var stateTextView: TextView? = null
    private var confirmCard: LinearLayout? = null
    private var confirmReasonView: TextView? = null
    private var stopActionView: TextView? = null
    private var companionParams: WindowManager.LayoutParams? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fadeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }

        wm = getSystemService(WindowManager::class.java)
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // 1. Non-touchable full-screen Guide Ink Canvas
        val canvasView = GuideInkCanvasView(this)
        inkCanvasView = canvasView
        val canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        runCatching { wm?.addView(canvasView, canvasParams) }

        // 2. Interactive draggable Canopy Drop Pill + Stop button + Confirmation prompt
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                setColor(0xEB1D1F26.toInt())
                cornerRadius = dp(30f).toFloat()
                setStroke(dp(1f), 0x2DFFFFFF)
            }
            elevation = dp(10f).toFloat()
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dropBadge = CompanionDropView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36f), dp(36f))
            contentDescription = "Freefall Drop. Tap to talk or drag to move."
            isClickable = true
            isFocusable = true
        }
        val label = TextView(this).apply {
            text = "Tap Drop to talk"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(8f), 0, dp(10f), 0)
        }
        stateTextView = label

        val stopBtn = pillAction("Stop", 0xFFE3365A.toInt()) { KillSwitch.triggerPanicStop() }.apply {
            visibility = View.GONE
        }
        stopActionView = stopBtn

        topRow.addView(dropBadge)
        topRow.addView(label)
        topRow.addView(stopBtn)
        root.addView(topRow)

        val confBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 12, 0, 0)
        }
        val confReason = TextView(this).apply {
            setTextColor(0xFFF2A600.toInt())
            textSize = 12f
        }
        confirmReasonView = confReason
        val confButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 0)
        }
        val cancelBtn = Button(this).apply {
            text = "Cancel"
            textSize = 11f
            setOnClickListener { onConfirmReplyListener?.invoke(false) }
        }
        val allowBtn = Button(this).apply {
            text = "Allow"
            textSize = 11f
            setBackgroundColor(0xFF1FA971.toInt())
            setTextColor(Color.WHITE)
            setOnClickListener { onConfirmReplyListener?.invoke(true) }
        }
        confButtons.addView(cancelBtn)
        confButtons.addView(allowBtn)
        confBox.addView(confReason)
        confBox.addView(confButtons)
        confirmCard = confBox
        root.addView(confBox)

        val widgetParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 140
        }
        companionParams = widgetParams
        companionWidget = root

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        // The Drop is both the touch target and the drag handle: tap to talk,
        // move beyond touch slop to reposition it. The label can also drag.
        val dragListener = View.OnTouchListener { view, ev ->
            val p = companionParams ?: return@OnTouchListener false
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = p.x
                    initialY = p.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - touchX
                    val dy = ev.rawY - touchY
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) moved = true
                    if (moved) {
                        p.x = initialX + dx.toInt()
                        p.y = initialY + dy.toInt()
                        runCatching { wm?.updateViewLayout(root, p) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (view === dropBadge && !moved) onMicTapListener?.invoke()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
        dropBadge.setOnTouchListener(dragListener)
        label.setOnTouchListener(dragListener)

        val overlayAdded = runCatching {
            val manager = wm ?: error("WindowManager unavailable")
            manager.addView(root, widgetParams)
            true
        }.getOrDefault(false)
        _overlayActive.value = overlayAdded

        observeStateFlows()
    }

    private fun observeStateFlows() {
        serviceScope.launch {
            buddyState.collect { st ->
                stateTextView?.text = "Freefall · ${st.name.lowercase().replaceFirstChar(Char::uppercase)}"
                inkCanvasView?.invalidate()
            }
        }
        serviceScope.launch {
            inkShapes.collect { list ->
                inkCanvasView?.invalidate()
                scheduleFadeCheck(list)
            }
        }
        serviceScope.launch {
            confirmPrompt.collect { prompt ->
                if (prompt == null) {
                    confirmCard?.visibility = View.GONE
                } else {
                    confirmReasonView?.text = "${prompt.secondsLeft}s · ${prompt.reason}"
                    confirmCard?.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun scheduleFadeCheck(shapes: List<InkShape>) {
        fadeJob?.cancel()
        val unkept = shapes.filterNot { it.keep }
        if (unkept.isEmpty()) return
        fadeJob = serviceScope.launch {
            delay(6000L)
            val now = System.currentTimeMillis()
            val remaining = _inkShapes.value.filter { it.keep || (now - it.createdAtMs) < 6000L }
            if (remaining.size != _inkShapes.value.size) {
                _inkShapes.value = remaining
            }
        }
    }

    override fun onDestroy() {
        _overlayActive.value = false
        fadeJob?.cancel()
        serviceScope.cancel()
        inkCanvasView?.let { runCatching { wm?.removeView(it) } }
        companionWidget?.let { runCatching { wm?.removeView(it) } }
        super.onDestroy()
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, FreefallApplication.CHANNEL_COMPANION)
            .setContentTitle("Freefall Canopy Drop")
            .setContentText("Companion overlay and Guide ink canvas ready")
            .setSmallIcon(R.drawable.ic_freefall_drop)
            .setOngoing(true)
            .build()

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun pillAction(label: String, color: Int, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(24f).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32f)).apply {
                marginStart = dp(5f)
            }
        }

    private inner class CompanionDropView(context: android.content.Context) : View(context) {
        private var phase = 0.0
        private var animator: ValueAnimator? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 3600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = (it.animatedValue as Float).toDouble()
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            animator?.cancel()
            animator = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawFreefallDrop(
                canvas,
                width / 2f,
                height / 2f,
                minOf(width, height) * 0.78f,
                _buddyState.value,
                phase * 3.6,
            )
        }
    }

    /**
     * Faithful Android rendering of Freefall's macOS DropShape/BuddyView:
     * round canopy, small tangent tip, orange state gradient, highlight,
     * thin white edge, and state-specific accent rings/glyphs.
     */
    private fun drawFreefallDrop(canvas: Canvas, cx: Float, cy: Float, size: Float, state: BuddyState, time: Double) {
        val k = size / 28f
        val left = cx - size / 2f
        val top = cy - size / 2f
        val path = Path().apply {
            moveTo(left + 3f * k, top + 3f * k)
            lineTo(left + 18.43f * k, top + 7.34f * k)
            arcTo(
                RectF(left + 7f * k, top + 7f * k, left + 25f * k, top + 25f * k),
                -74.33f,
                238.66f,
                false,
            )
            close()
        }

        val canopy = when (state) {
            BuddyState.WAITING, BuddyState.CONFIRMING -> intArrayOf(0xFFFFC247.toInt(), 0xFFF2A600.toInt(), 0xFFD48A00.toInt())
            BuddyState.ERROR -> intArrayOf(0xFFFF7890.toInt(), 0xFFE3365A.toInt(), 0xFFB61F43.toInt())
            else -> intArrayOf(0xFFFF8F61.toInt(), 0xFFFF6233.toInt(), 0xFFE34A1C.toInt())
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(left, top, left + size, top + size, canopy, null, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(path, fill)

        if (state == BuddyState.LISTENING) {
            val pulse = (0.5 + 0.5 * sin(time * 2.0 * Math.PI / 1.2)).toFloat()
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.4f * k
                color = 0xCCFF6233.toInt()
                alpha = (95 + 100 * pulse).toInt()
            }
            canvas.drawCircle(cx, cy, 12f * k, ring)
            canvas.drawCircle(cx, cy, (15f + 2f * pulse) * k, ring.apply { alpha = 75 })
        }

        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x59FFFFFF
            style = Paint.Style.FILL
        }
        canvas.save()
        canvas.rotate(-45f, left + 12.5f * k, top + 12.5f * k)
        canvas.drawOval(RectF(left + 8f * k, top + 9.5f * k, left + 17f * k, top + 15.5f * k), highlightPaint)
        canvas.restore()

        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF2FFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * k
        }
        canvas.drawPath(path, outline)

        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 2.3f * k
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            textSize = 10f * k
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
        }
        when (state) {
            BuddyState.WAITING, BuddyState.CONFIRMING -> {
                canvas.drawRoundRect(RectF(cx - 3.7f * k, cy - 3.4f * k, cx - 1.4f * k, cy + 3.4f * k), 0.8f * k, 0.8f * k, glyph)
                canvas.drawRoundRect(RectF(cx + 1.4f * k, cy - 3.4f * k, cx + 3.7f * k, cy + 3.4f * k), 0.8f * k, 0.8f * k, glyph)
            }
            BuddyState.ERROR -> {
                glyph.style = Paint.Style.FILL
                canvas.drawText("!", cx - 1.8f * k, cy + 3.5f * k, glyph)
            }
            BuddyState.DONE -> {
                val check = Path().apply {
                    moveTo(cx - 3.5f * k, cy)
                    lineTo(cx - 0.8f * k, cy + 2.7f * k)
                    lineTo(cx + 4f * k, cy - 3f * k)
                }
                canvas.drawPath(check, glyph)
            }
            else -> Unit
        }
    }

    private class GuideInkCanvasView(private val owner: FloatingCompanionService) : View(owner) {
        private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for (shape in _inkShapes.value) {
                inkPaint.color = shape.colorHex
                val px1 = shape.x1 * width
                val py1 = shape.y1 * height
                val px2 = shape.x2 * width
                val py2 = shape.y2 * height
                when (shape.verb) {
                    "circle" -> canvas.drawCircle(px1, py1, 70f, inkPaint)
                    "point" -> canvas.drawCircle(px1, py1, 16f, inkPaint)
                    "box", "highlight" -> {
                        val l = minOf(px1, px2)
                        val t = minOf(py1, py2)
                        val r = maxOf(px1, px2).coerceAtLeast(l + 64f)
                        val b = maxOf(py1, py2).coerceAtLeast(t + 48f)
                        canvas.drawRoundRect(RectF(l, t, r, b), 18f, 18f, inkPaint)
                    }
                    "ellipse" -> {
                        val l = minOf(px1, px2)
                        val t = minOf(py1, py2)
                        val r = maxOf(px1, px2).coerceAtLeast(l + 80f)
                        val b = maxOf(py1, py2).coerceAtLeast(t + 60f)
                        canvas.drawOval(RectF(l, t, r, b), inkPaint)
                    }
                    "line", "arrow", "stroke", "pen", "marker" -> {
                        canvas.drawLine(px1, py1, px2, py2, inkPaint)
                        if (shape.verb == "arrow") {
                            val angle = atan2((py2 - py1).toDouble(), (px2 - px1).toDouble())
                            val head = 28.0
                            canvas.drawLine(
                                px2, py2,
                                (px2 - head * cos(angle - 0.5)).toFloat(),
                                (py2 - head * sin(angle - 0.5)).toFloat(),
                                inkPaint
                            )
                            canvas.drawLine(
                                px2, py2,
                                (px2 - head * cos(angle + 0.5)).toFloat(),
                                (py2 - head * sin(angle + 0.5)).toFloat(),
                                inkPaint
                            )
                        }
                    }
                    "step", "label", "card", "answer", "text" -> {
                        val msg = shape.label ?: continue
                        val pad = 18f
                        val tw = textPaint.measureText(msg).coerceAtMost(width * 0.78f)
                        val box = RectF(px1 - pad, py1 - 44f, px1 + tw + pad, py1 + 16f)
                        fillPaint.color = 0xE60E1222.toInt()
                        canvas.drawRoundRect(box, 14f, 14f, fillPaint)
                        canvas.drawRoundRect(box, 14f, 14f, inkPaint)
                        canvas.drawText(msg, px1, py1 - 4f, textPaint)
                    }
                }
            }

            // The Freefall Drop is the same 28pt circle-and-tip mark used on macOS.
            val cx = _dropNormX.value * width
            val cy = _dropNormY.value * height
            owner.drawFreefallDrop(canvas, cx, cy, owner.dp(28f).toFloat(), _buddyState.value, System.currentTimeMillis() / 1000.0)
        }
    }

    companion object {
        const val NOTIF_ID = 4101
        var onMicTapListener: (() -> Unit)? = null
        var onConfirmReplyListener: ((Boolean) -> Unit)? = null

        private val _buddyState = MutableStateFlow(BuddyState.IDLE)
        val buddyState: StateFlow<BuddyState> = _buddyState.asStateFlow()

        private val _overlayActive = MutableStateFlow(false)
        val overlayActive: StateFlow<Boolean> = _overlayActive.asStateFlow()

        private val _dropNormX = MutableStateFlow(0.84f)
        private val _dropNormY = MutableStateFlow(0.76f)

        private val _inkShapes = MutableStateFlow<List<InkShape>>(emptyList())
        val inkShapes: StateFlow<List<InkShape>> = _inkShapes.asStateFlow()

        private val _confirmPrompt = MutableStateFlow<OverlayConfirmPrompt?>(null)
        val confirmPrompt: StateFlow<OverlayConfirmPrompt?> = _confirmPrompt.asStateFlow()

        fun updateState(state: BuddyState, nx: Float? = null, ny: Float? = null) {
            _buddyState.value = state
            if (nx != null) _dropNormX.value = nx.coerceIn(0.06f, 0.94f)
            if (ny != null) _dropNormY.value = ny.coerceIn(0.06f, 0.94f)
        }

        fun setInkShapes(shapes: List<InkShape>) {
            // Keep at most 8 kept shapes and 24 total shapes (mirror protocol/x-draw)
            val kept = shapes.filter { it.keep }.takeLast(8)
            val unkept = shapes.filterNot { it.keep }.takeLast((24 - kept.size).coerceAtLeast(0))
            _inkShapes.value = kept + unkept
        }

        fun setConfirmPrompt(prompt: OverlayConfirmPrompt?) {
            _confirmPrompt.value = prompt
        }

        fun clearInk() {
            _inkShapes.value = emptyList()
        }
    }
}

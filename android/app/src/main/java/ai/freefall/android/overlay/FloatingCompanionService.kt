package ai.freefall.android.overlay

import ai.freefall.android.FreefallApplication
import ai.freefall.android.R
import ai.freefall.android.core.BuddyState
import ai.freefall.android.core.KillSwitch
import android.annotation.SuppressLint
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
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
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
            setPadding(20, 14, 20, 14)
            setBackgroundColor(0xEB0E1222.toInt())
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dropBadge = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(36, 36)
        }
        val label = TextView(this).apply {
            text = "Freefall · Idle"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(12, 0, 14, 0)
        }
        stateTextView = label

        val listenBtn = Button(this).apply {
            text = "Mic"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFFFF6233.toInt())
            setOnClickListener { onMicTapListener?.invoke() }
        }
        val stopBtn = Button(this).apply {
            text = "Stop"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFFE3365A.toInt())
            setOnClickListener { KillSwitch.triggerPanicStop() }
        }

        topRow.addView(dropBadge)
        topRow.addView(label)
        topRow.addView(listenBtn)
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
        root.setOnTouchListener { _, ev ->
            val p = companionParams ?: return@setOnTouchListener false
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = p.x
                    initialY = p.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = initialX + (ev.rawX - touchX).toInt()
                    p.y = initialY + (ev.rawY - touchY).toInt()
                    runCatching { wm?.updateViewLayout(root, p) }
                    true
                }
                else -> false
            }
        }

        runCatching { wm?.addView(root, widgetParams) }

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

    private class GuideInkCanvasView(service: FloatingCompanionService) : View(service) {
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
                    "line", "arrow" -> {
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

            // Render live Canopy Drop pointer
            val cx = _dropNormX.value * width
            val cy = _dropNormY.value * height
            dropPaint.color = when (_buddyState.value) {
                BuddyState.THINKING, BuddyState.WORKING -> 0xFF5E9BFF.toInt()
                BuddyState.WAITING, BuddyState.CONFIRMING -> 0xFFF2A600.toInt()
                BuddyState.ERROR -> 0xFFE3365A.toInt()
                BuddyState.DONE -> 0xFF1FA971.toInt()
                BuddyState.OFFLINE -> 0xFF64748B.toInt()
                else -> 0xFFFF6233.toInt()
            }
            val path = Path().apply {
                moveTo(cx, cy - 34f)
                cubicTo(cx + 26f, cy - 4f, cx + 24f, cy + 26f, cx, cy + 30f)
                cubicTo(cx - 24f, cy + 26f, cx - 26f, cy - 4f, cx, cy - 34f)
                close()
            }
            canvas.drawPath(path, dropPaint)
        }
    }

    companion object {
        const val NOTIF_ID = 4101
        var onMicTapListener: (() -> Unit)? = null
        var onConfirmReplyListener: ((Boolean) -> Unit)? = null

        private val _buddyState = MutableStateFlow(BuddyState.IDLE)
        val buddyState: StateFlow<BuddyState> = _buddyState.asStateFlow()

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

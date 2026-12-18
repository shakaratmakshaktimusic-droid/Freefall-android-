package ai.freefall.android.capture

import ai.freefall.android.FreefallApplication
import ai.freefall.android.accessibility.FreefallAccessibilityService
import ai.freefall.android.core.FrameGuard
import ai.freefall.android.core.PrivacyPolicy
import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

data class CapturedFrame(
    val seq: Int,
    val width: Int,
    val height: Int,
    val jpegBytes: ByteArray,
    val base64Jpeg: String,
    val timestampMs: Long,
    val diffScore: Double,
)

/**
 * Observation & Privacy-Masked Screen Capture Engine.
 * - Uses MediaProjection + VirtualDisplay + ImageReader
 * - Downscales efficiently (max edge 1080px), compresses JPEG q=70, recycles bitmaps promptly
 * - Applies ChangeGate (96x60 luma mean diff >= 1.5 or 2.0s heartbeat)
 * - Blacks out Accessibility `passwordRects` before encoding
 * - Enforces Private Mode single-app masking & FrameGuard fail-closed check
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var lastThumb96x60: ByteArray? = null
    private var lastKeptAtMs: Long = 0L
    private val seqCounter = AtomicInteger(0)
    private val frameGuard = FrameGuard(limit = 0.005)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }

        instance = this
        privateTargetPackage = intent?.getStringExtra(EXTRA_PRIVATE_PACKAGE)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == Activity.RESULT_OK && data != null) {
            val mgr = getSystemService(MediaProjectionManager::class.java)
            projection?.stop()
            projection = mgr?.getMediaProjection(resultCode, data)
            setupVirtualDisplay()
            _isActive.value = true
        }
        return START_NOT_STICKY
    }

    private fun setupVirtualDisplay() {
        virtualDisplay?.release()
        imageReader?.close()

        val dm = resources.displayMetrics
        val longEdge = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
        val scale = if (longEdge > 1080) 1080.0 / longEdge else 1.0
        val width = ((dm.widthPixels * scale).toInt() and 0xFFFE).coerceAtLeast(360)
        val height = ((dm.heightPixels * scale).toInt() and 0xFFFE).coerceAtLeast(640)

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection?.createVirtualDisplay(
            "FreefallCapture",
            width,
            height,
            dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    fun captureGuardedFrame(privateMode: Boolean, forceHeartbeat: Boolean = false): CapturedFrame? {
        val activePkg = FreefallAccessibilityService.activePackage.value
        val lockedPkg = privateTargetPackage
        if (!PrivacyPolicy.canCaptureApp(privateMode, lockedPkg, activePkg)) {
            return null // Private mode blocks capturing foreign apps
        }

        val image = imageReader?.acquireLatestImage() ?: return null
        var rawBitmap: Bitmap? = null
        var cropped: Bitmap? = null
        try {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            rawBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(plane.buffer)
            cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
            rawBitmap.recycle()
            rawBitmap = null

            val dm = resources.displayMetrics
            val sx = cropped.width.toFloat() / dm.widthPixels.coerceAtLeast(1)
            val sy = cropped.height.toFloat() / dm.heightPixels.coerceAtLeast(1)

            // Mask everything outside target window rects when Private Mode is on
            if (privateMode) {
                val winRects = FreefallAccessibilityService.windowRects.value.map { r ->
                    ai.freefall.android.core.PixelRect(
                        (r.x * sx).toInt(),
                        (r.y * sy).toInt(),
                        (r.w * sx).toInt().coerceAtLeast(1),
                        (r.h * sy).toInt().coerceAtLeast(1)
                    )
                }
                if (winRects.isEmpty()) return null
                frameGuard.learn(cropped.width, cropped.height, winRects)
                // Reject suspicious frames first, then black out every pixel outside the
                // selected app windows. The guard's small tolerance is never allowed to
                // become a data leak.
                if (!frameGuard.checkBitmap(cropped)) return null

                val allowedPath = Path().apply {
                    winRects.forEach { rect ->
                        addRect(
                            RectF(
                                rect.x.toFloat(),
                                rect.y.toFloat(),
                                (rect.x + rect.w).toFloat(),
                                (rect.y + rect.h).toFloat(),
                            ),
                            Path.Direction.CW,
                        )
                    }
                }
                val maskCanvas = Canvas(cropped)
                maskCanvas.save()
                maskCanvas.clipOutPath(allowedPath)
                maskCanvas.drawColor(Color.BLACK)
                maskCanvas.restore()
            }

            // Always mask detected password / PIN rectangles with solid black
            val pwRects = FreefallAccessibilityService.passwordRects.value
            if (pwRects.isNotEmpty()) {
                val canvas = Canvas(cropped)
                val paint = Paint().apply {
                    color = Color.BLACK
                    style = Paint.Style.FILL
                }
                for (r in pwRects) {
                    canvas.drawRect(r.left * sx, r.top * sy, r.right * sx, r.bottom * sy, paint)
                }
            }

            // ChangeGate (96x60 luma thumbnail diff >= 1.5 or 2000ms heartbeat)
            val thumb = Bitmap.createScaledBitmap(cropped, 96, 60, true)
            val luma = ByteArray(96 * 60)
            var idx = 0
            for (y in 0 until 60) {
                for (x in 0 until 96) {
                    val px = thumb.getPixel(x, y)
                    luma[idx++] = (((Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100) and 0xFF).toByte()
                }
            }
            thumb.recycle()

            val now = System.currentTimeMillis()
            val diff = PrivacyPolicy.grayMeanAbsDiff(lastThumb96x60, luma)
            val heartbeat = (now - lastKeptAtMs) >= 2000L
            if (!forceHeartbeat && diff < 1.5 && !heartbeat) {
                return null
            }
            lastThumb96x60 = luma
            lastKeptAtMs = now

            val out = ByteArrayOutputStream()
            cropped.compress(Bitmap.CompressFormat.JPEG, 70, out)
            val bytes = out.toByteArray()
            val seq = seqCounter.incrementAndGet()
            _latestFrameSeq.value = seq

            return CapturedFrame(
                seq = seq,
                width = cropped.width,
                height = cropped.height,
                jpegBytes = bytes,
                base64Jpeg = Base64.encodeToString(bytes, Base64.NO_WRAP),
                timestampMs = now,
                diffScore = diff,
            )
        } finally {
            rawBitmap?.recycle()
            cropped?.recycle()
            image.close()
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        _isActive.value = false
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        super.onDestroy()
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, FreefallApplication.CHANNEL_CAPTURE)
            .setContentTitle("Freefall Screen Guard Active")
            .setContentText("Password blackout and Private Mode protection enabled")
            .setSmallIcon(ai.freefall.android.R.drawable.ic_freefall_drop)
            .setOngoing(true)
            .build()

    companion object {
        const val NOTIF_ID = 4102
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_PRIVATE_PACKAGE = "private_package"

        @Volatile
        var instance: ScreenCaptureService? = null

        @Volatile
        var privateTargetPackage: String? = null

        private val _isActive = MutableStateFlow(false)
        val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

        private val _latestFrameSeq = MutableStateFlow(0)
        val latestFrameSeq: StateFlow<Int> = _latestFrameSeq.asStateFlow()
    }
}

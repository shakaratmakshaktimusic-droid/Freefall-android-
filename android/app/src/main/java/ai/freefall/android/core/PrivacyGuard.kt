package ai.freefall.android.core

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * Port of src/freefall/privacy.py (FrameGuard & litOutsideRects) + Android Private Mode policy.
 * Enforces fail-closed frame isolation so non-target apps never leak pixels or AX trees,
 * blocks screenshots from external cloud calls when Private Mode is enabled, and redacts sensitive fields.
 */
data class PixelRect(val x: Int, val y: Int, val w: Int, val h: Int)

class FrameGuard(
    private val limit: Double = 0.005,
    private val litThreshold: Int = 24,
) {
    private val rectsBySize = mutableMapOf<Pair<Int, Int>, List<PixelRect>>()
    var passed: Int = 0
        private set
    var blocked: Int = 0
        private set
    var trippedReason: String? = null
        private set

    fun learn(width: Int, height: Int, rects: List<PixelRect>) {
        val valid = rects.filter { it.w > 0 && it.h > 0 }
        if (valid.isNotEmpty()) {
            rectsBySize[width to height] = valid
        }
    }

    fun reset() {
        trippedReason = null
        passed = 0
        blocked = 0
        rectsBySize.clear()
    }

    /**
     * Fails closed: if the frame size has no learned allowed rects or > limit lit pixels
     * appear outside allowed rects, trips the guard and refuses all subsequent frames.
     */
    fun checkBitmap(bitmap: Bitmap): Boolean {
        if (trippedReason != null) {
            blocked++
            return false
        }
        val rects = rectsBySize[bitmap.width to bitmap.height]
        if (rects.isNullOrEmpty()) {
            blocked++
            trippedReason = "FrameGuard fail-closed: no learned target window rects for ${bitmap.width}x${bitmap.height}"
            return false
        }
        val frac = litOutsideRects(bitmap, rects, pad = 6, litThreshold = litThreshold)
        return if (frac <= limit) {
            passed++
            true
        } else {
            blocked++
            trippedReason = "FrameGuard tripped: ${"%.2f".format(frac * 100)}% lit outside private target bounds"
            false
        }
    }

    companion object {
        fun litOutsideRects(bitmap: Bitmap, rects: List<PixelRect>, pad: Int = 6, litThreshold: Int = 24): Double {
            val w = bitmap.width
            val h = bitmap.height
            var outsideTotal = 0
            var outsideLit = 0
            // Sample stride=2 for fast low-CPU inspection on mobile devices
            val step = 2
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val inside = rects.any { r ->
                        x >= (r.x - pad) && x <= (r.x + r.w + pad) && y >= (r.y - pad) && y <= (r.y + r.h + pad)
                    }
                    if (!inside) {
                        outsideTotal++
                        val px = bitmap.getPixel(x, y)
                        val luma = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
                        if (luma > litThreshold) outsideLit++
                    }
                    x += step
                }
                y += step
            }
            return if (outsideTotal == 0) 0.0 else outsideLit.toDouble() / outsideTotal.toDouble()
        }
    }
}

/**
 * Pure policy verifying what may leave the device or enter local storage in Private Mode.
 */
object PrivacyPolicy {
    private val sensitiveDataRegex = Regex(
        """\b(password|passcode|otp|one[- ]time|upi pin|cvv|card number|secret key|private key|\d{4,6}\s*(?:otp|pin))\b""",
        RegexOption.IGNORE_CASE
    )

    fun canCaptureApp(privateMode: Boolean, allowedPackage: String?, activePackage: String): Boolean {
        if (!privateMode) return true
        if (allowedPackage.isNullOrBlank()) return false // Fail closed: Private Mode requires a bound target app
        return activePackage == allowedPackage
    }

    fun canTransmitScreenshotToCloud(privateMode: Boolean): Boolean {
        // Explicit user requirement: Do NOT transmit screenshots externally when Private Mode is enabled
        return !privateMode
    }

    fun canPersistInMemoryOrLogs(text: String): Boolean = !sensitiveDataRegex.containsMatchIn(text)

    fun safeLogMessage(raw: String, privateMode: Boolean): String {
        val redacted = Redact.scrub(raw)
        if (!privateMode && canPersistInMemoryOrLogs(redacted)) return redacted
        return if (!canPersistInMemoryOrLogs(redacted)) "[PRIVATE SENSITIVE CONTENT OMITTED]" else redacted
    }

    fun grayMeanAbsDiff(a: ByteArray?, b: ByteArray): Double {
        if (a == null || a.size != b.size || b.isEmpty()) return 255.0
        var sum = 0L
        for (i in b.indices) {
            sum += abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF))
        }
        return sum.toDouble() / b.size
    }
}

package ai.freefall.android.core

import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class FreefallMode(val wire: String) {
    DRY_RUN("dry-run"),
    BACKGROUND("background"),
    DRIVE("drive"),
    GUIDE("guide");

    companion object {
        fun fromWire(value: String): FreefallMode =
            entries.firstOrNull { it.wire == value || it.wire.replace('-', '_') == value } ?: DRY_RUN
    }
}

enum class BuddyState {
    IDLE,
    LISTENING,
    THINKING,
    WORKING,
    WAITING,
    CONFIRMING,
    DONE,
    ERROR,
    OFFLINE,
}

@Serializable
data class AxElement(
    val id: Int,
    val role: String,
    val label: String,
    val bounds: List<Int>, // [x, y, w, h] in frame pixels or 0..1000 norm
    val value: String? = null,
    val placeholder: String? = null,
    val help: String? = null,
    val ancestor: String? = null,
    val dialog: String? = null,
    val layer: String? = null, // menu | popover | sheet | dialog
    val secure: Boolean = false,
    val enabled: Boolean = true,
) {
    val cx: Int get() = if (bounds.size >= 4) bounds[0] + bounds[2] / 2 else 0
    val cy: Int get() = if (bounds.size >= 4) bounds[1] + bounds[3] / 2 else 0

    fun allReadableNames(): List<String> =
        listOfNotNull(label, placeholder, help, ancestor, dialog)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}

@Serializable
data class ElementTableSnapshot(
    val tableId: String,
    val frameSeq: Int,
    val width: Int,
    val height: Int,
    val packageName: String,
    val elements: List<AxElement>,
    val truncated: Boolean = false,
)

@Serializable
data class ClockReport(
    val command: String,
    val obsMs: Long,
    val netMs: Long,
    val infMs: Long,
    val lineMs: Long,
    val dispMs: Long,
    val appMs: Long,
    val fbMs: Long,
    val totalMs: Long,
    val path: String = "planner",
) {
    fun formatCompact(): String =
        "obs=$obsMs net=$netMs inf=$infMs line=$lineMs disp=$dispMs app=$appMs fb=$fbMs total=$totalMs ms"
}

/**
 * Freefall Protocol v1 13-byte binary header:
 * Exact match to server/session.py: `struct.Struct(">BdI")` (Big-Endian)
 * [kind: uint8][ts: float64 BE][seq: uint32 BE]
 */
object BinaryCodec {
    const val KIND_IMAGE: Byte = 0x01
    const val KIND_AUDIO: Byte = 0x02
    const val KIND_META: Byte = 0x03

    fun encodeFrame(kind: Byte, tsSeconds: Double, seq: Int, payload: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(13 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buffer.put(kind)
        buffer.putDouble(tsSeconds)
        buffer.putInt(seq)
        buffer.put(payload)
        return buffer.array()
    }

    fun decodeHeader(packet: ByteArray): Triple<Byte, Double, Int> {
        require(packet.size >= 13) { "Frame smaller than 13 bytes" }
        val buffer = ByteBuffer.wrap(packet, 0, 13).order(ByteOrder.BIG_ENDIAN)
        val kind = buffer.get()
        val ts = buffer.getDouble()
        val seq = buffer.getInt()
        return Triple(kind, ts, seq)
    }

    fun signOwnerProof(ownerToken: String, ownerNonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(ownerToken.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal("freefall owner brain\n$ownerNonce".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

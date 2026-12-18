package ai.freefall.android.brain

/**
 * Port of src/freefall/brain/stream_guard.py
 * Stops runaway streaming models that repeat identical commands or restart mid-stream.
 */
class StreamGuard(private val maxRepeats: Int = 4) {
    private val seen = mutableMapOf<String, Int>()
    var divergedReason: String? = null
        private set

    fun acceptLine(rawLine: String): Boolean {
        if (divergedReason != null) return false
        val normalized = rawLine.trim()
        if (normalized.isEmpty()) return true
        if (normalized.startsWith("wait ", ignoreCase = true) || normalized == "done") {
            return true
        }
        val count = (seen[normalized] ?: 0) + 1
        seen[normalized] = count
        if (count > maxRepeats) {
            divergedReason = "Model repeated '$normalized' $count times; stopping turn."
            return false
        }
        return true
    }

    fun reset() {
        seen.clear()
        divergedReason = null
    }
}

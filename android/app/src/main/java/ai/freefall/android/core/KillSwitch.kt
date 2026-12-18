package ai.freefall.android.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Global emergency stop controller triggered by double-press Volume Down,
 * floating Stop pill, or double-Escape key event.
 */
object KillSwitch {
    private val _killedAt = MutableStateFlow<Long?>(null)
    val killedAt: StateFlow<Long?> = _killedAt.asStateFlow()

    private var lastKeyDownMs = 0L
    private var stopListener: (() -> Unit)? = null

    fun setStopListener(listener: () -> Unit) {
        stopListener = listener
    }

    fun onHardwareCancelKey(nowMs: Long = System.currentTimeMillis()): Boolean {
        val triggered = (nowMs - lastKeyDownMs) <= 1000L
        lastKeyDownMs = nowMs
        if (triggered) {
            triggerPanicStop()
        }
        return triggered
    }

    fun triggerPanicStop() {
        _killedAt.value = System.currentTimeMillis()
        stopListener?.invoke()
    }

    fun clear() {
        _killedAt.value = null
    }
}

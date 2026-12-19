package com.freefall.agent

enum class ControlMode(val title: String, val explanation: String) {
    PREVIEW("Preview", "Plan against the visible app. No actions are sent."),
    BACKGROUND("Background", "Use semantic controls in the visible target app."),
    DRIVE("Drive", "Operate the visible app. Your touch always takes priority."),
    GUIDE("Guide", "Point and annotate. Never tap, type or navigate.")
}

enum class SessionPhase {
    IDLE, STARTING, LISTENING, THINKING, ACTING, VERIFYING, WAITING_FOR_APPROVAL, PAUSED, STOPPED, FAILED
}

data class SessionSnapshot(
    val phase: SessionPhase = SessionPhase.IDLE,
    val mode: ControlMode = ControlMode.PREVIEW,
    val targetApp: String? = null,
    val instruction: String = "",
    val partialTranscript: String = "",
    val steps: List<SessionStep> = emptyList(),
    val stopReason: String? = null
)

data class SessionStep(
    val id: Long,
    val label: String,
    val status: StepStatus,
    val detail: String? = null
)

enum class StepStatus { PROPOSED, CHECKING, APPROVAL, RUNNING, VERIFYING, COMPLETE, BLOCKED }

class SessionReducer {
    fun reduce(state: SessionSnapshot, event: SessionEvent): SessionSnapshot = when (event) {
        SessionEvent.Start -> if (state.phase == SessionPhase.IDLE || state.phase == SessionPhase.STOPPED)
            state.copy(phase = SessionPhase.STARTING, stopReason = null) else state
        SessionEvent.MicReady -> if (state.phase == SessionPhase.STARTING) state.copy(phase = SessionPhase.LISTENING) else state
        is SessionEvent.Transcript -> if (state.phase == SessionPhase.LISTENING)
            state.copy(partialTranscript = event.text) else state
        SessionEvent.Stop -> state.copy(phase = SessionPhase.STOPPED, partialTranscript = "", stopReason = "Stopped by user.")
        SessionEvent.Takeover -> state.copy(phase = SessionPhase.PAUSED, partialTranscript = "", stopReason = "User input took control.")
        is SessionEvent.ChangeMode -> if (state.phase == SessionPhase.IDLE || state.phase == SessionPhase.STOPPED)
            state.copy(mode = event.mode) else state
        is SessionEvent.Failure -> state.copy(phase = SessionPhase.FAILED, stopReason = event.reason)
    }
}

sealed interface SessionEvent {
    data object Start : SessionEvent
    data object MicReady : SessionEvent
    data class Transcript(val text: String) : SessionEvent
    data object Stop : SessionEvent
    data object Takeover : SessionEvent
    data class ChangeMode(val mode: ControlMode) : SessionEvent
    data class Failure(val reason: String) : SessionEvent
}

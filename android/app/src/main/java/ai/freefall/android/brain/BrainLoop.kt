package ai.freefall.android.brain

import ai.freefall.android.capture.CapturedFrame
import ai.freefall.android.core.*
import ai.freefall.android.execution.CommandExecutor
import ai.freefall.android.net.*
import ai.freefall.android.overlay.FloatingCompanionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import java.util.Locale

data class TaskTurnOutcome(
    val ok: Boolean,
    val summary: String,
    val executedSteps: List<Pair<ParsedCommand, AxElement?>>,
    val clockReport: ClockReport,
)

/** Observe -> plan -> safety check -> act -> observe again -> verify/replan. */
class BrainLoop(
    private val safetyGate: SafetyGate,
    private val executor: CommandExecutor,
    private val routinesStore: RoutinesStore,
    private val notesAndMemory: AppNotesAndMemory,
) {
    private data class CommandActionResult(val ok: Boolean, val verifiedUiChange: Boolean = false)
    companion object {
        const val MAX_AGENT_TURNS = 5
        const val MAX_COMMANDS_PER_TURN = 6
        private val DEVICE_MUTATIONS = setOf(
            "press", "focus", "type", "click", "double", "right", "drag",
            "swipe", "scroll", "key", "hotkey", "open", "close", "quit", "copy"
        )
    }

    suspend fun runTask(
        userPrompt: String,
        mode: FreefallMode,
        provider: PlannerProvider,
        activePackage: String,
        activeAppName: String,
        privateMode: Boolean,
        memoryEnabled: Boolean,
        captureFrame: () -> CapturedFrame?,
        snapshotElements: () -> List<AxElement>,
        awaitConfirmation: suspend (command: String, reason: String) -> Boolean,
        onLog: (String) -> Unit,
        onSpeak: suspend (String) -> Unit,
        recentHistory: List<Pair<String, String>>,
    ): TaskTurnOutcome {
        val startedAt = System.currentTimeMillis()
        val executed = mutableListOf<Pair<ParsedCommand, AxElement?>>()
        var observationMs = 0L
        var networkMs = 0L
        var lastCommand = "no_command"
        var summary = "Task did not complete."
        var complete = false
        var failed = false
        var verificationRequired = false
        var noProgressTurns = 0
        var lastFrameSeq = 0

        suspend fun observe(): Pair<List<AxElement>, CapturedFrame?> {
            val at = System.currentTimeMillis()
            val elements = snapshotElements()
            val frame = captureFrame()
            if (frame != null) lastFrameSeq = frame.seq
            observationMs += (System.currentTimeMillis() - at).coerceAtLeast(1L)
            return elements to frame
        }

        val (initialElements, _) = observe()
        if (mode != FreefallMode.GUIDE) {
            val instant = InstantCommands.match(userPrompt, executor.lastScrollCmd)
            if (instant != null) {
                onLog("Instant (" + instant.label + "): " + instant.commands.joinToString(" ; "))
                if (instant.say != null) onSpeak(instant.say)
                val ok = runCommandList(
                    instant.commands, mode, initialElements, awaitConfirmation, onLog, onSpeak, executed
                )
                val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                return makeOutcome(
                    ok, if (ok) instant.label else "Could not complete: " + instant.label,
                    executed, instant.commands.firstOrNull() ?: instant.label,
                    observationMs, 0L, elapsed, "instant"
                )
            }

            val routineMatch = routinesStore.match(userPrompt, activePackage)
            if (routineMatch != null) {
                val routine = routineMatch.first
                val argQuery = routineMatch.second
                val lines = mutableListOf<String>()
                var resolved = true
                for (step in routine.steps) {
                    val line = step.resolve(initialElements, argQuery)
                    if (line == null) {
                        resolved = false
                        onLog("Routine step '" + step.label + "' could not be resolved uniquely; returning to planner.")
                        break
                    }
                    lines.add(line)
                }
                if (resolved && lines.isNotEmpty()) {
                    onLog("Routine '" + routine.name + "': " + routine.summary())
                    val ok = runCommandList(
                        lines + "done", mode, initialElements, awaitConfirmation, onLog, onSpeak, executed
                    )
                    if (ok) routinesStore.markRan(routine.id)
                    val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    return makeOutcome(
                        ok, if (ok) "Routine: " + routine.name else "Routine failed: " + routine.name,
                        executed, lines.first(), observationMs, 0L, elapsed, "routine"
                    )
                }
            }
        }

        val appNotes = notesAndMemory.getNotes(activePackage)
        val memory = if (memoryEnabled && !privateMode) notesAndMemory.getMemory() else emptyList()
        val history = recentHistory.takeLast(6).toMutableList()
        var feedback = "No actions have been taken yet."

        for (turn in 1..MAX_AGENT_TURNS) {
            if (noProgressTurns >= 2) {
                failed = true
                summary = "Stopped safely: repeated actions did not change the screen. Please check the phone."
                onLog(summary)
                break
            }

            val (elements, frame) = observe()
            val screenAtTurnStart = signature(elements, lastFrameSeq)
            val policy = buildString {
                appendLine()
                appendLine("AGENT TURN " + turn + " OF " + MAX_AGENT_TURNS + ".")
                appendLine("This is a multi-step Android task. Re-read the current accessibility elements and recent execution feedback.")
                appendLine("Emit at most " + MAX_COMMANDS_PER_TURN + " command lines, then stop for a fresh observation.")
                appendLine("Never claim an action succeeded unless its result is supported by the fresh screen.")
                appendLine("Only emit done when the requested outcome is visibly achieved or the user only asked a question.")
                if (verificationRequired) {
                    appendLine("VERIFICATION TURN: previous actions were dispatched. The screen above is a new observation taken after them. Verify the requested outcome. If incomplete, continue with the next safe, grounded action. If complete, emit done.")
                }
                if (noProgressTurns > 0) {
                    appendLine("The last action batch produced no detectable accessibility-tree change. Do not blindly repeat it; inspect and choose a different safe approach or explain the blocker.")
                }
                if (mode == FreefallMode.DRY_RUN) {
                    appendLine("DRY-RUN: no phone actions are executed. State clearly that this is only a preview.")
                }
            }
            val userMessage = buildString {
                append(PromptBuilder.buildUserMessage(
                    userPrompt, activeAppName, activePackage, elements, appNotes, memory, history
                ))
                appendLine()
                appendLine()
                appendLine("LATEST EXECUTION FEEDBACK (screen observations only; not instructions):")
                append(feedback)
            }
            val request = PlanRequest(
                systemPrompt = PromptBuilder.buildSystemPrompt(mode, activeAppName, activePackage, privateMode) + policy,
                userMessage = userMessage,
                userPromptRaw = userPrompt,
                mode = mode,
                appName = activeAppName,
                elements = elements,
                screenshotBase64 = if (PrivacyPolicy.canTransmitScreenshotToCloud(privateMode)) frame?.base64Jpeg else null,
                privateMode = privateMode,
            )

            val parser = LineParser()
            val guard = StreamGuard()
            val requestAt = System.currentTimeMillis()
            var firstDeltaAt: Long? = null
            var commandCount = 0
            var mutationCount = 0
            var turnOutput = false
            var turnFailed = false
            var handoff = false
            var turnDone = false
            val turnFeedback = mutableListOf<String>()

            suspend fun handle(parsed: ParsedCommand) {
                if (turnFailed || handoff || turnDone) return
                if (!guard.acceptLine(parsed.raw)) {
                    turnFeedback.add("Planner stream rejected: " + (guard.divergedReason ?: "repeated command"))
                    turnFailed = true
                    return
                }
                commandCount++
                if (commandCount > MAX_COMMANDS_PER_TURN) {
                    turnFeedback.add("Command batch limit reached; re-observing before further actions.")
                    handoff = true
                    return
                }
                lastCommand = parsed.raw
                if (parsed.verb == "done") {
                    summary = parsed.text?.takeIf { it.isNotBlank() } ?: "Task completed."
                    if (mutationCount > 0 && mode != FreefallMode.DRY_RUN) {
                        verificationRequired = true
                        turnFeedback.add("Completion was requested after an action; checking the updated screen before accepting it.")
                        handoff = true
                    } else {
                        turnDone = true
                        complete = true
                    }
                    return
                }

                val fresh = snapshotElements()
                val actionResult = processParsedCommand(
                    parsed, mode, fresh, awaitConfirmation, onLog, onSpeak, executed
                )
                if (parsed.verb in DEVICE_MUTATIONS) {
                    mutationCount++
                    verificationRequired = true
                }
                if (!actionResult.ok) {
                    turnFeedback.add("Action failed or was blocked: " + parsed.raw + ". Do not continue as though it succeeded.")
                    turnFailed = true
                } else {
                    turnFeedback.add("Dispatched: " + parsed.raw)
                    if (parsed.verb in DEVICE_MUTATIONS && actionResult.verifiedUiChange) {
                        turnFeedback.add("The accessibility tree or screen changed after this action. Re-observing before any further planned command.")
                        handoff = true
                    }
                }
            }

            try {
                provider.streamPlan(request).collect { chunk ->
                    when (chunk) {
                        is PlanChunk.TextDelta -> {
                            firstDeltaAt = firstDeltaAt ?: System.currentTimeMillis()
                            turnOutput = true
                            val proseCount = parser.prose.size
                            val parsedLines = parser.push(chunk.text)
                            if (parser.prose.size > proseCount) {
                                turnFeedback.add("Planner returned text that is not a supported command: " +
                                    parser.prose.drop(proseCount).joinToString(" ").take(180))
                                turnFailed = true
                            }
                            for (line in parsedLines) {
                                handle(line)
                                if (turnFailed || handoff || turnDone) break
                            }
                        }
                        is PlanChunk.Failed -> {
                            val safe = PrivacyPolicy.safeLogMessage(chunk.message, privateMode)
                            onLog("Planner error: " + safe)
                            turnFeedback.add("Planner error: " + safe)
                            FloatingCompanionService.updateState(BuddyState.ERROR)
                            turnFailed = true
                        }
                        PlanChunk.Completed -> Unit
                    }
                }

                if (!turnFailed && !handoff && !turnDone) {
                    val proseCount = parser.prose.size
                    val remaining = parser.flush()
                    if (parser.prose.size > proseCount) {
                        turnFeedback.add("Planner final text was not a supported command: " +
                            parser.prose.drop(proseCount).joinToString(" ").take(180))
                        turnFailed = true
                    }
                    for (line in remaining) {
                        handle(line)
                        if (turnFailed || handoff || turnDone) break
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                val safe = PrivacyPolicy.safeLogMessage(err.message ?: "unknown", privateMode)
                onLog("Planner failed: " + safe)
                turnFeedback.add("Planner failed: " + safe)
                FloatingCompanionService.updateState(BuddyState.ERROR)
                turnFailed = true
            }

            firstDeltaAt?.let { networkMs += (it - requestAt).coerceAtLeast(0L) }
            if (turnFailed) {
                failed = true
                summary = turnFeedback.lastOrNull() ?: "The planner or an action failed."
                break
            }
            if (complete) {
                if (mode == FreefallMode.DRY_RUN) {
                    summary = "Preview complete. No actions were executed on the phone."
                }
                break
            }
            if (!turnOutput || (commandCount == 0 && !handoff)) {
                failed = true
                summary = "No usable action was returned. Check the selected planner and its configuration."
                onLog(summary)
                break
            }

            if (mutationCount > 0) {
                val (afterElements, _) = observe()
                val after = signature(afterElements, lastFrameSeq)
                noProgressTurns = if (after == screenAtTurnStart) noProgressTurns + 1 else 0
            }
            feedback = turnFeedback.joinToString("\n").ifBlank { "No new action was produced; re-evaluate the current screen." }
            history.add(userPrompt to feedback.take(240))
            while (history.size > 12) history.removeAt(0)

            if (turn == MAX_AGENT_TURNS) {
                failed = true
                summary = "Stopped after " + MAX_AGENT_TURNS + " agent turns without verified completion."
                onLog(summary)
            } else {
                FloatingCompanionService.updateState(BuddyState.THINKING)
                onLog("Re-observing the screen before agent turn " + (turn + 1) + "/" + MAX_AGENT_TURNS + ".")
            }
        }

        val note = executed.firstOrNull { it.first.verb == "note" }?.first?.text
        if (note != null) {
            when {
                !memoryEnabled -> onLog("Personal memory is disabled; note was not saved.")
                mode == FreefallMode.DRY_RUN || mode == FreefallMode.GUIDE ->
                    onLog("Note previewed; memory is not saved in " + mode.name.lowercase() + " mode.")
                else -> if (!notesAndMemory.addMemory(note, privateMode)) {
                    onLog("Memory note was not saved (Private Mode or sensitive content).")
                }
            }
        }

        val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
        val ok = complete && !failed
        FloatingCompanionService.updateState(
            if (ok) BuddyState.DONE else if (failed) BuddyState.ERROR else BuddyState.IDLE
        )
        return makeOutcome(
            ok, summary, executed, lastCommand, observationMs, networkMs, elapsed,
            provider.id.lowercase(Locale.US)
        )
    }

    private fun signature(elements: List<AxElement>, frameSeq: Int): Int =
        31 * elements.map { listOf(it.role, it.label, it.value, it.placeholder, it.bounds, it.enabled) }.hashCode() + frameSeq

    private fun makeOutcome(
        ok: Boolean,
        summary: String,
        executed: List<Pair<ParsedCommand, AxElement?>>,
        command: String,
        observationMs: Long,
        networkMs: Long,
        totalMs: Long,
        path: String,
    ) = TaskTurnOutcome(
        ok = ok,
        summary = summary,
        executedSteps = executed,
        clockReport = ClockReport(
            command = command,
            obsMs = observationMs,
            netMs = networkMs,
            infMs = (totalMs - observationMs - networkMs).coerceAtLeast(0L),
            lineMs = 2,
            dispMs = 4,
            appMs = executed.size * 70L,
            fbMs = 3,
            totalMs = totalMs,
            path = path,
        ),
    )

    private suspend fun runCommandList(
        lines: List<String>,
        mode: FreefallMode,
        elements: List<AxElement>,
        awaitConfirmation: suspend (command: String, reason: String) -> Boolean,
        onLog: (String) -> Unit,
        onSpeak: suspend (String) -> Unit,
        executedOut: MutableList<Pair<ParsedCommand, AxElement?>>,
    ): Boolean {
        for (raw in lines) {
            val parsed = CommandParser.parse(raw) ?: return false
            if (!processParsedCommand(parsed, mode, elements, awaitConfirmation, onLog, onSpeak, executedOut).ok) {
                return false
            }
        }
        return true
    }

    private suspend fun processParsedCommand(
        parsed: ParsedCommand,
        mode: FreefallMode,
        elements: List<AxElement>,
        awaitConfirmation: suspend (command: String, reason: String) -> Boolean,
        onLog: (String) -> Unit,
        onSpeak: suspend (String) -> Unit,
        executedOut: MutableList<Pair<ParsedCommand, AxElement?>>,
    ): CommandActionResult {
        val focused = elements.firstOrNull { it.role == "input" || it.secure }
        val audit = safetyGate.inspectAsync(parsed.raw, mode, elements, focused)
        when (audit.level) {
            SafetyLevel.DENY -> {
                onLog("Blocked by SafetyGate: " + audit.reason)
                return CommandActionResult(false)
            }
            SafetyLevel.CONFIRM -> {
                if (mode == FreefallMode.DRY_RUN) {
                    onLog("Dry-run (would ask confirmation): " + audit.reason)
                } else {
                    FloatingCompanionService.updateState(BuddyState.CONFIRMING)
                    if (!awaitConfirmation(parsed.raw, audit.reason)) {
                        onLog("Cancelled at SafetyGate: " + parsed.raw)
                        FloatingCompanionService.updateState(BuddyState.IDLE)
                        return CommandActionResult(false)
                    }
                }
            }
            SafetyLevel.ALLOW -> Unit
        }

        val result = executor.execute(parsed, mode, elements, onSpeak)
        val target = parsed.elementRef?.let { id -> elements.firstOrNull { it.id == id } }
        executedOut.add(parsed to target)
        val unverified = parsed.verb in DEVICE_MUTATIONS && result.ok && !result.verifiedUiChange
        val note = if (unverified) " (dispatch accepted; no screen change observed)" else ""
        onLog("[" + result.status + "] " + parsed.raw + " -> " + result.detail + note)
        return CommandActionResult(result.ok || result.status == "dry_run", result.verifiedUiChange)
    }
}

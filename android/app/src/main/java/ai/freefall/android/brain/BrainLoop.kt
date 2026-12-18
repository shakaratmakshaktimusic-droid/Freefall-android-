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

/**
 * Port of src/freefall/brain/loop.py
 * Orchestrates the full modular pipeline:
 *   Observe (AX + guarded screenshot) -> Context (PromptBuilder + Notes + Memory)
 *   -> Plan (Instant -> Saved Routine -> Selected PlannerProvider + StreamGuard)
 *   -> SafetyGate + User Confirm -> CommandExecutor + ExecutionVerifier
 *   -> Six-Clocks Telemetry + Routine Candidate extraction
 */
class BrainLoop(
    private val safetyGate: SafetyGate,
    private val executor: CommandExecutor,
    private val routinesStore: RoutinesStore,
    private val notesAndMemory: AppNotesAndMemory,
) {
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
        val turnStartMs = System.currentTimeMillis()
        val executedPairs = mutableListOf<Pair<ParsedCommand, AxElement?>>()

        val obsStartMs = System.currentTimeMillis()
        val initialElements = snapshotElements()
        val initialFrame = captureFrame()
        val obsMs = (System.currentTimeMillis() - obsStartMs).coerceAtLeast(1L)

        // 1. Instant zero-network command check (~1ms)
        if (mode != FreefallMode.GUIDE) {
            InstantCommands.match(userPrompt, executor.lastScrollCmd)?.let { instant ->
                onLog("Instant (${instant.label}): ${instant.commands.joinToString(" ; ")}")
                instant.say?.let { onSpeak(it) }
                val ok = runCommandList(
                    lines = instant.commands,
                    mode = mode,
                    elements = initialElements,
                    awaitConfirmation = awaitConfirmation,
                    onLog = onLog,
                    onSpeak = onSpeak,
                    executedOut = executedPairs,
                )
                val total = (System.currentTimeMillis() - turnStartMs).coerceAtLeast(1L)
                return TaskTurnOutcome(
                    ok = ok,
                    summary = instant.label,
                    executedSteps = executedPairs,
                    clockReport = ClockReport(
                        command = instant.commands.firstOrNull() ?: instant.label,
                        obsMs = obsMs, netMs = 0, infMs = 0, lineMs = 1, dispMs = 2,
                        appMs = (total - obsMs).coerceAtLeast(1L), fbMs = 2, totalMs = total, path = "instant"
                    ),
                )
            }
        }

        // 2. Context-aware Saved Routine match
        if (mode != FreefallMode.GUIDE) {
            routinesStore.match(userPrompt, activePackage)?.let { (routine, argQuery) ->
                onLog("Routine '${routine.name}': ${routine.summary()}")
                routinesStore.markRan(routine.id)
                val resolvedLines = mutableListOf<String>()
                for (step in routine.steps) {
                    val line = step.resolve(initialElements, argQuery)
                    if (line != null) {
                        resolvedLines.add(line)
                    } else {
                        onLog("Routine step '${step.label}' could not resolve uniquely; handing back to planner.")
                        break
                    }
                }
                if (resolvedLines.size == routine.steps.count { it.action != "plan" } && resolvedLines.isNotEmpty()) {
                    val ok = runCommandList(
                        lines = resolvedLines + "done",
                        mode = mode,
                        elements = initialElements,
                        awaitConfirmation = awaitConfirmation,
                        onLog = onLog,
                        onSpeak = onSpeak,
                        executedOut = executedPairs,
                    )
                    val total = (System.currentTimeMillis() - turnStartMs).coerceAtLeast(1L)
                    return TaskTurnOutcome(
                        ok = ok,
                        summary = "Routine: ${routine.name}",
                        executedSteps = executedPairs,
                        clockReport = ClockReport(
                            command = resolvedLines.first(),
                            obsMs = obsMs, netMs = 0, infMs = 0, lineMs = 1, dispMs = 2,
                            appMs = (total - obsMs).coerceAtLeast(1L), fbMs = 2, totalMs = total, path = "routine"
                        ),
                    )
                }
            }
        }

        // 3. Planner streaming execution
        FloatingCompanionService.updateState(BuddyState.THINKING)
        val appNotes = notesAndMemory.getNotes(activePackage)
        val memory = if (memoryEnabled && !privateMode) notesAndMemory.getMemory() else emptyList()
        val sysPrompt = PromptBuilder.buildSystemPrompt(mode, activeAppName, activePackage, privateMode)
        val userMsg = PromptBuilder.buildUserMessage(
            userPrompt = userPrompt,
            appName = activeAppName,
            appPackage = activePackage,
            elements = initialElements,
            notes = appNotes,
            memory = memory,
            history = recentHistory,
        )

        val request = PlanRequest(
            systemPrompt = sysPrompt,
            userMessage = userMsg,
            userPromptRaw = userPrompt,
            mode = mode,
            appName = activeAppName,
            elements = initialElements,
            screenshotBase64 = if (PrivacyPolicy.canTransmitScreenshotToCloud(privateMode)) initialFrame?.base64Jpeg else null,
            privateMode = privateMode,
        )

        val parser = LineParser()
        val guard = StreamGuard()
        val reqStartMs = System.currentTimeMillis()
        var firstDeltaAt: Long? = null
        var stoppedEarly = false
        var lastCommandText = "done"

        try {
            provider.streamPlan(request).collect { chunk ->
                when (chunk) {
                    is PlanChunk.TextDelta -> {
                        if (firstDeltaAt == null) firstDeltaAt = System.currentTimeMillis()
                        val cmds = parser.push(chunk.text)
                        for (parsed in cmds) {
                            if (!guard.acceptLine(parsed.raw)) {
                                onLog("StreamGuard: ${guard.divergedReason}")
                                stoppedEarly = true
                                break
                            }
                            lastCommandText = parsed.raw
                            val ok = processParsedCommand(
                                parsed = parsed,
                                mode = mode,
                                elements = snapshotElements(),
                                awaitConfirmation = awaitConfirmation,
                                onLog = onLog,
                                onSpeak = onSpeak,
                                executedOut = executedPairs,
                            )
                            if (!ok) {
                                stoppedEarly = true
                                break
                            }
                        }
                    }
                    is PlanChunk.Failed -> {
                        onLog("Planner error: ${PrivacyPolicy.safeLogMessage(chunk.message, privateMode)}")
                        FloatingCompanionService.updateState(BuddyState.ERROR)
                        stoppedEarly = true
                    }
                    PlanChunk.Completed -> {
                        if (!stoppedEarly) {
                            for (parsed in parser.flush()) {
                                if (guard.acceptLine(parsed.raw)) {
                                    lastCommandText = parsed.raw
                                    processParsedCommand(
                                        parsed = parsed,
                                        mode = mode,
                                        elements = snapshotElements(),
                                        awaitConfirmation = awaitConfirmation,
                                        onLog = onLog,
                                        onSpeak = onSpeak,
                                        executedOut = executedPairs,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            onLog("Planner failed: ${PrivacyPolicy.safeLogMessage(err.message ?: "unknown", privateMode)}")
            FloatingCompanionService.updateState(BuddyState.ERROR)
        }

        val totalMs = (System.currentTimeMillis() - turnStartMs).coerceAtLeast(1L)
        val netMs = firstDeltaAt?.let { (it - reqStartMs).coerceAtLeast(0L) } ?: 0L
        val infMs = (totalMs - obsMs - netMs).coerceAtLeast(0L)

        // Check post-run note command to save safe preferences
        val memoryNote = executedPairs.firstOrNull { it.first.verb == "note" }?.first?.text
        if (memoryNote != null) {
            when {
                !memoryEnabled -> onLog("Personal memory is disabled; note was not saved.")
                mode == FreefallMode.DRY_RUN || mode == FreefallMode.GUIDE ->
                    onLog("Note previewed; memory is not saved in ${mode.name.lowercase()} mode.")
                else -> {
                    val saved = notesAndMemory.addMemory(memoryNote, privateMode)
                    if (!saved) onLog("Memory note was not saved (Private Mode or sensitive content).")
                }
            }
        }

        val outcomeSummary = executedPairs.lastOrNull()?.first?.text ?: lastCommandText
        FloatingCompanionService.updateState(if (stoppedEarly) BuddyState.IDLE else BuddyState.DONE)

        return TaskTurnOutcome(
            ok = !stoppedEarly,
            summary = outcomeSummary,
            executedSteps = executedPairs,
            clockReport = ClockReport(
                command = lastCommandText,
                obsMs = obsMs,
                netMs = netMs,
                infMs = infMs,
                lineMs = 2,
                dispMs = 4,
                appMs = executedPairs.size * 70L,
                fbMs = 3,
                totalMs = totalMs,
                path = provider.id.lowercase(Locale.US),
            ),
        )
    }

    private suspend fun runCommandList(
        lines: List<String>,
        mode: FreefallMode,
        elements: List<AxElement>,
        awaitConfirmation: suspend (String, String) -> Boolean,
        onLog: (String) -> Unit,
        onSpeak: suspend (String) -> Unit,
        executedOut: MutableList<Pair<ParsedCommand, AxElement?>>,
    ): Boolean {
        for (raw in lines) {
            val parsed = CommandParser.parse(raw) ?: continue
            val ok = processParsedCommand(parsed, mode, elements, awaitConfirmation, onLog, onSpeak, executedOut)
            if (!ok) return false
        }
        return true
    }

    private suspend fun processParsedCommand(
        parsed: ParsedCommand,
        mode: FreefallMode,
        elements: List<AxElement>,
        awaitConfirmation: suspend (String, String) -> Boolean,
        onLog: (String) -> Unit,
        onSpeak: suspend (String) -> Unit,
        executedOut: MutableList<Pair<ParsedCommand, AxElement?>>,
    ): Boolean {
        val focusedEl = elements.firstOrNull { it.role == "input" || it.secure }
        val audit = safetyGate.inspectAsync(parsed.raw, mode, elements, focusedEl)

        when (audit.level) {
            SafetyLevel.DENY -> {
                onLog("Blocked by SafetyGate: ${audit.reason}")
                return true
            }
            SafetyLevel.CONFIRM -> {
                if (mode == FreefallMode.DRY_RUN) {
                    onLog("Dry-run (would ask confirmation): ${audit.reason}")
                } else {
                    FloatingCompanionService.updateState(BuddyState.CONFIRMING)
                    val allowed = awaitConfirmation(parsed.raw, audit.reason)
                    if (!allowed) {
                        onLog("Cancelled at SafetyGate: ${parsed.raw}")
                        FloatingCompanionService.updateState(BuddyState.IDLE)
                        return false
                    }
                }
            }
            SafetyLevel.ALLOW -> Unit
        }

        val res = executor.execute(parsed, mode, elements, onSpeak)
        val targetEl = parsed.elementRef?.let { ref -> elements.firstOrNull { it.id == ref } }
        executedOut.add(parsed to targetEl)
        onLog("[${res.status}] ${parsed.raw} -> ${res.detail}")
        return res.ok || res.status == "dry_run"
    }
}

package ai.freefall.android

import ai.freefall.android.brain.BrainLoop
import ai.freefall.android.capture.CapturedFrame
import ai.freefall.android.core.*
import ai.freefall.android.execution.AutomationBackend
import ai.freefall.android.execution.CommandExecutor
import ai.freefall.android.net.PlanChunk
import ai.freefall.android.net.PlanRequest
import ai.freefall.android.net.PlannerProvider
import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

private class FakeAutomationBackend(
    private val ready: Boolean = true,
) : AutomationBackend {
    val actions = mutableListOf<String>()
    var hash = 1

    override fun isReady(): Boolean = ready
    override fun currentHierarchyHash(): Int = hash
    override fun snapshotElements(privatePackage: String?): List<AxElement> = emptyList()

    override fun pressElement(elementId: Int, expectedElement: AxElement?): Pair<Boolean, String> {
        if (expectedElement?.label == "STALE") return false to "stale_target:moved_or_gone"
        actions.add("press:$elementId")
        hash++
        return true to "ok"
    }

    override fun focusElement(elementId: Int, expectedElement: AxElement?): Pair<Boolean, String> {
        actions.add("focus:$elementId")
        hash++
        return true to "ok"
    }

    override fun typeIntoElement(elementId: Int?, expectedElement: AxElement?, text: String): Pair<Boolean, String> {
        actions.add("type:$elementId:$text")
        hash++
        return true to "ok"
    }

    override fun tapNorm(normX: Int, normY: Int, doubleTap: Boolean, longPress: Boolean): Boolean {
        actions.add("tap:$normX,$normY")
        hash++
        return true
    }

    override fun swipeNorm(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        actions.add("swipe:$x1,$y1->$x2,$y2")
        hash++
        return true
    }

    override fun performGlobalKey(keyName: String): Boolean {
        actions.add("key:$keyName")
        hash++
        return true
    }

    override fun openApp(appNameOrPackage: String): Pair<Boolean, String> {
        actions.add("open:$appNameOrPackage")
        hash++
        return true to "launched"
    }
}

private class RecordingPlannerProvider(
    private val lines: List<String>,
) : PlannerProvider {
    override val id: String = "fake:planner"
    override val supportsVision: Boolean = true
    var capturedRequest: PlanRequest? = null

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        capturedRequest = request
        lines.forEach { emit(PlanChunk.TextDelta("$it\n")) }
        emit(PlanChunk.Completed)
    }
}

class FreefallIntegrationTests {
    private val dummyContext: Context = ContextWrapper(null)

    @Test
    fun dryRunModeNeverExecutesRealActionsOrMutations() = runTest {
        val backend = FakeAutomationBackend()
        val inkDrawn = mutableListOf<String>()
        val executor = CommandExecutor(dummyContext, backend, onInkDraw = { inkDrawn.add(it.verb) })
        val loop = BrainLoop(
            safetyGate = SafetyGate(),
            executor = executor,
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = RecordingPlannerProvider(listOf("press #1", "click 500 500", "say \"Preview complete\"", "done"))
        val btn = AxElement(id = 1, role = "button", label = "Continue", bounds = listOf(200, 500, 600, 80))

        val outcome = loop.runTask(
            userPrompt = "tap continue",
            mode = FreefallMode.DRY_RUN,
            provider = provider,
            activePackage = "com.example.app",
            activeAppName = "Example",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { listOf(btn) },
            awaitConfirmation = { _, _ -> fail("Dry-run should not block awaiting interactive confirmation") as Boolean },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertTrue(outcome.ok)
        assertTrue("DRY_RUN must never dispatch real actions", backend.actions.isEmpty())
    }

    @Test
    fun guideModeBlocksActionsWhileAllowingInkDrawings() = runTest {
        val backend = FakeAutomationBackend()
        val inkDrawn = mutableListOf<String>()
        val executor = CommandExecutor(dummyContext, backend, onInkDraw = { inkDrawn.add(it.verb) })
        val loop = BrainLoop(
            safetyGate = SafetyGate(),
            executor = executor,
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = RecordingPlannerProvider(
            listOf(
                "circle #1 color=orange keep",
                "press #1", // should be blocked in GUIDE mode!
                "say \"Tap the highlighted button.\"",
                "done"
            )
        )
        val btn = AxElement(id = 1, role = "button", label = "Submit", bounds = listOf(200, 500, 600, 80))

        loop.runTask(
            userPrompt = "show me how to submit",
            mode = FreefallMode.GUIDE,
            provider = provider,
            activePackage = "com.example.app",
            activeAppName = "Example",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { listOf(btn) },
            awaitConfirmation = { _, _ -> false },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertTrue("GUIDE mode must never inject presses or taps", backend.actions.isEmpty())
        assertEquals(listOf("circle"), inkDrawn)
    }

    @Test
    fun privateModeOmitsScreenshotsFromExternalPlanner() = runTest {
        val backend = FakeAutomationBackend()
        val executor = CommandExecutor(dummyContext, backend)
        val loop = BrainLoop(
            safetyGate = SafetyGate(),
            executor = executor,
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = RecordingPlannerProvider(listOf("say \"Done privately\"", "done"))
        val fakeFrame = CapturedFrame(
            seq = 1,
            width = 540,
            height = 1080,
            jpegBytes = byteArrayOf(1, 2, 3),
            base64Jpeg = "SUPER_PRIVATE_SCREENSHOT_BASE64",
            timestampMs = 1000L,
            diffScore = 5.0,
        )

        loop.runTask(
            userPrompt = "summarize status",
            mode = FreefallMode.DRIVE,
            provider = provider,
            activePackage = "com.bank.app",
            activeAppName = "Bank",
            privateMode = true,
            memoryEnabled = true,
            captureFrame = { fakeFrame },
            snapshotElements = { emptyList() },
            awaitConfirmation = { _, _ -> false },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertNotNull(provider.capturedRequest)
        assertNull("Private Mode must NEVER include screenshotBase64 in cloud requests", provider.capturedRequest?.screenshotBase64)
        assertTrue(provider.capturedRequest?.privateMode == true)
    }

    @Test
    fun malformedDeciderFailsClosedAndCancellationAbortsExecution() = runTest {
        val brokenDecider = object : Decider {
            override val name = "broken"
            override suspend fun decide(questions: List<Question>, text: String, elements: List<AxElement>): List<Answer> {
                throw MalformedDecision("garbled json")
            }
        }
        val gate = SafetyGate(confirmBeforeCommit = false, decider = brokenDecider)
        val btn = AxElement(id = 1, role = "button", label = "Proceed", bounds = listOf(10, 10, 100, 50))
        val decision = gate.inspectAsync("press #1", FreefallMode.DRIVE, listOf(btn))
        assertEquals(SafetyLevel.CONFIRM, decision.level)
        assertEquals("decider_fail_closed", decision.confirmKind)

        // Confirm user denial halts BrainLoop before executing risky press
        val backend = FakeAutomationBackend()
        val executor = CommandExecutor(dummyContext, backend)
        val loop = BrainLoop(
            safetyGate = SafetyGate(confirmBeforeCommit = true),
            executor = executor,
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val payBtn = AxElement(id = 2, role = "button", label = "Send Money Now", bounds = listOf(100, 700, 800, 90))
        val provider = RecordingPlannerProvider(listOf("press #2", "say \"Sent!\""))

        val outcome = loop.runTask(
            userPrompt = "send payment",
            mode = FreefallMode.DRIVE,
            provider = provider,
            activePackage = "com.pay.app",
            activeAppName = "Pay",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { listOf(payBtn) },
            awaitConfirmation = { _, _ -> false },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertFalse("Cancelled confirmation should terminate pipeline", outcome.ok)
        assertTrue("Cancelled action must not reach automation backend", backend.actions.isEmpty())
    }

    @Test
    fun agentReobservesAndVerifiesBeforeAcceptingCompletion() = runTest {
        val backend = FakeAutomationBackend()
        val executor = CommandExecutor(dummyContext, backend)
        val loop = BrainLoop(
            safetyGate = SafetyGate(confirmBeforeCommit = false),
            executor = executor,
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = MultiTurnPlannerProvider(
            listOf(
                listOf("click 500 500", "done \"Opened the requested screen.\""),
                listOf("done \"Verified the screen after the click.\""),
            )
        )

        val outcome = loop.runTask(
            userPrompt = "open the requested screen",
            mode = FreefallMode.DRIVE,
            provider = provider,
            activePackage = "com.example.app",
            activeAppName = "Example",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { emptyList() },
            awaitConfirmation = { _, _ -> true },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertTrue(outcome.ok)
        assertEquals(2, provider.calls)
        assertEquals(listOf("tap:500,500"), backend.actions)
    }

    @Test
    fun plannerProseCannotBeTreatedAsSuccessfulCompletion() = runTest {
        val backend = FakeAutomationBackend()
        val loop = BrainLoop(
            safetyGate = SafetyGate(),
            executor = CommandExecutor(dummyContext, backend),
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = MultiTurnPlannerProvider(listOf(listOf("I will handle that now.")))

        val outcome = loop.runTask(
            userPrompt = "do something useful",
            mode = FreefallMode.DRIVE,
            provider = provider,
            activePackage = "com.example.app",
            activeAppName = "Example",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { emptyList() },
            awaitConfirmation = { _, _ -> true },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertFalse(outcome.ok)
        assertTrue(outcome.summary.contains("not a supported command"))
        assertTrue(backend.actions.isEmpty())
    }

    @Test
    fun unterminatedFinalCommandIsExecutedAndItsFailureIsPropagated() = runTest {
        val backend = FakeAutomationBackend(ready = false)
        val loop = BrainLoop(
            safetyGate = SafetyGate(confirmBeforeCommit = false),
            executor = CommandExecutor(dummyContext, backend),
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = object : PlannerProvider {
            override val id: String = "fake:unterminated"
            override val supportsVision: Boolean = false
            override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
                emit(PlanChunk.TextDelta("press #1"))
                emit(PlanChunk.Completed)
            }
        }

        val outcome = loop.runTask(
            userPrompt = "press the button",
            mode = FreefallMode.DRIVE,
            provider = provider,
            activePackage = "com.example.app",
            activeAppName = "Example",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { emptyList() },
            awaitConfirmation = { _, _ -> true },
            onLog = { },
            onSpeak = { },
            recentHistory = emptyList(),
        )

        assertFalse(outcome.ok)
        assertTrue(outcome.summary.contains("Action failed"))
    }

    @Test
    fun deniedGuideCommandStopsTheRestOfItsPlannedBatch() = runTest {
        val backend = FakeAutomationBackend()
        val spoken = mutableListOf<String>()
        val loop = BrainLoop(
            safetyGate = SafetyGate(),
            executor = CommandExecutor(dummyContext, backend),
            routinesStore = RoutinesStore(InMemoryRoutineRepository()),
            notesAndMemory = AppNotesAndMemory(InMemoryNotesMemoryRepository()),
        )
        val provider = MultiTurnPlannerProvider(
            listOf(listOf("press #1", "say \"This must not run.\"", "done"))
        )

        val outcome = loop.runTask(
            userPrompt = "show me how to use this screen",
            mode = FreefallMode.GUIDE,
            provider = provider,
            activePackage = "com.example.app",
            activeAppName = "Example",
            privateMode = false,
            memoryEnabled = false,
            captureFrame = { null },
            snapshotElements = { emptyList() },
            awaitConfirmation = { _, _ -> true },
            onLog = { },
            onSpeak = { spoken.add(it) },
            recentHistory = emptyList(),
        )

        assertFalse(outcome.ok)
        assertTrue(spoken.isEmpty())
        assertTrue(backend.actions.isEmpty())
    }

private class MultiTurnPlannerProvider(
    private val responses: List<List<String>>,
) : PlannerProvider {
    override val id: String = "fake:multi_turn"
    override val supportsVision: Boolean = true
    var calls: Int = 0
        private set

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        val response = responses.getOrNull(calls) ?: listOf("say \"No further plan available.\"")
        calls++
        response.forEach { line -> emit(PlanChunk.TextDelta(line + "\n")) }
        emit(PlanChunk.Completed)
    }
}

}

private class MultiTurnPlannerProvider(
    private val responses: List<List<String>>,
) : PlannerProvider {
    override val id: String = "fake:multi_turn"
    override val supportsVision: Boolean = true
    var calls: Int = 0
        private set

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        val response = responses.getOrNull(calls) ?: listOf("say \"No further plan available.\"")
        calls++
        response.forEach { line -> emit(PlanChunk.TextDelta(line + "\n")) }
        emit(PlanChunk.Completed)
    }
}

}
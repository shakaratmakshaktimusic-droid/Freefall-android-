package ai.freefall.android.ui

import ai.freefall.android.accessibility.FreefallAccessibilityService
import ai.freefall.android.audio.VoiceEngine
import ai.freefall.android.audio.VoiceStatus
import ai.freefall.android.brain.BrainLoop
import ai.freefall.android.capture.ScreenCaptureService
import ai.freefall.android.core.*
import ai.freefall.android.execution.CommandExecutor
import ai.freefall.android.net.*
import ai.freefall.android.overlay.FloatingCompanionService
import ai.freefall.android.overlay.OverlayConfirmPrompt
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PendingConfirmation(
    val command: String,
    val reason: String,
    val secondsLeft: Int,
)

class FreefallViewModel(app: Application) : AndroidViewModel(app) {
    private val safetyGate = SafetyGate()
    private val executor = CommandExecutor(app)
    private val routinesStore = RoutinesStore(app)
    private val notesMemory = AppNotesAndMemory(app)
    private val brainLoop = BrainLoop(safetyGate, executor, routinesStore, notesMemory)

    val vault = CredentialVault(app)
    private val settingsPrefs = app.getSharedPreferences("freefall_settings", android.content.Context.MODE_PRIVATE)
    private val historyPrefs = app.getSharedPreferences("freefall_history", android.content.Context.MODE_PRIVATE)
    val voiceEngine = VoiceEngine(app)
    val brainClient = BrainClient()

    val oemProfile: OemProfile = DeviceCompatibility.detectOem()
    val oemSteps: List<CompatibilityStep> = DeviceCompatibility.stepsFor(oemProfile)

    private val restoredPrivateMode = settingsPrefs.getBoolean("private_mode", false)
    private fun restoredMode(): FreefallMode =
        runCatching { FreefallMode.valueOf(settingsPrefs.getString("mode", "DRY_RUN") ?: "DRY_RUN") }
            .getOrDefault(FreefallMode.DRY_RUN)
    private fun restoredProvider(): ProviderType {
        if (restoredPrivateMode) return ProviderType.OFFLINE
        val fallback = when {
            vault.getGeminiKey().isNotBlank() -> ProviderType.GEMINI
            vault.getAnthropicKey().isNotBlank() -> ProviderType.ANTHROPIC
            else -> ProviderType.OFFLINE
        }
        return runCatching { ProviderType.valueOf(settingsPrefs.getString("provider_type", fallback.name) ?: fallback.name) }
            .getOrDefault(fallback)
    }

    private val _mode = MutableStateFlow(restoredMode())
    val mode: StateFlow<FreefallMode> = _mode.asStateFlow()

    private val _providerType = MutableStateFlow(restoredProvider())
    val providerType: StateFlow<ProviderType> = _providerType.asStateFlow()

    private val _privateMode = MutableStateFlow(restoredPrivateMode)
    val privateMode: StateFlow<Boolean> = _privateMode.asStateFlow()

    private val _privateTargetPackage = MutableStateFlow(settingsPrefs.getString("private_target_package", "").orEmpty())
    val privateTargetPackage: StateFlow<String> = _privateTargetPackage.asStateFlow()

    private val _confirmBeforeCommit = MutableStateFlow(settingsPrefs.getBoolean("confirm_before_commit", true))
    val confirmBeforeCommit: StateFlow<Boolean> = _confirmBeforeCommit.asStateFlow()

    private val _speakReplies = MutableStateFlow(settingsPrefs.getBoolean("speak_replies", true))
    val speakReplies: StateFlow<Boolean> = _speakReplies.asStateFlow()

    private val _speechRate = MutableStateFlow(settingsPrefs.getFloat("speech_rate", 1.0f).coerceIn(0.6f, 1.8f))
    val speechRate: StateFlow<Float> = _speechRate.asStateFlow()

    private val _memoryEnabled = MutableStateFlow(settingsPrefs.getBoolean("memory_enabled", true))
    val memoryEnabled: StateFlow<Boolean> = _memoryEnabled.asStateFlow()

    private val _onboardingDone = MutableStateFlow(settingsPrefs.getBoolean("onboarding_done", false))
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    private val _brainUrl = MutableStateFlow(settingsPrefs.getString("brain_url", "ws://10.0.2.2:8765/v1/session").orEmpty())
    val brainUrl: StateFlow<String> = _brainUrl.asStateFlow()

    private val _transcriptLog = MutableStateFlow(loadPersistedHistory())
    val transcriptLog: StateFlow<List<String>> = _transcriptLog.asStateFlow()

    private val _clocks = MutableStateFlow<List<ClockReport>>(emptyList())
    val clocks: StateFlow<List<ClockReport>> = _clocks.asStateFlow()

    private val _pendingConfirm = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirm: StateFlow<PendingConfirmation?> = _pendingConfirm.asStateFlow()

    private val _savedRoutines = MutableStateFlow(routinesStore.loadAll())
    val savedRoutines: StateFlow<List<SavedRoutine>> = _savedRoutines.asStateFlow()

    private val _candidateRoutine = MutableStateFlow<RoutineCandidate?>(null)
    val candidateRoutine: StateFlow<RoutineCandidate?> = _candidateRoutine.asStateFlow()

    private val _notesBuckets = MutableStateFlow(notesMemory.allNoteBuckets())
    val notesBuckets: StateFlow<List<AppNoteBucket>> = _notesBuckets.asStateFlow()

    private val _memoryFacts = MutableStateFlow(notesMemory.getMemory())
    val memoryFacts: StateFlow<List<String>> = _memoryFacts.asStateFlow()

    val voiceStatus: StateFlow<VoiceStatus> = voiceEngine.status
    val partialTranscript: StateFlow<String> = voiceEngine.partialTranscript
    val voiceError: StateFlow<String?> = voiceEngine.voiceError
    val brainConnectionState: StateFlow<BrainConnectionState> = brainClient.connectionState
    val brainError: StateFlow<String?> = brainClient.lastError

    private val recentHistory = mutableListOf<Pair<String, String>>()
    private var activeTaskJob: Job? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private var brainTableCounter = 0

    init {
        KillSwitch.setStopListener {
            activeTaskJob?.cancel()
            activeTaskJob = null
            confirmDeferred?.complete(false)
            confirmDeferred = null
            _pendingConfirm.value = null
            FloatingCompanionService.setConfirmPrompt(null)
            FloatingCompanionService.clearInk()
            FloatingCompanionService.updateState(BuddyState.IDLE)
            voiceEngine.cancelListening()
            voiceEngine.stopSpeaking()
            if (brainClient.connected.value) {
                brainClient.sendInputNack("escape")
                brainClient.disconnect()
            }
            appendLog("KillSwitch triggered — cancelled active task, stopped speech, disconnected Brain & cleared ink.")
        }

        FloatingCompanionService.onMicTapListener = { toggleVoiceListening() }
        FloatingCompanionService.onConfirmReplyListener = { allow -> approveConfirmation(allow) }

        safetyGate.confirmBeforeCommit = _confirmBeforeCommit.value
        syncPrivateTargetToServices()
        if (_privateMode.value) {
            _providerType.value = ProviderType.OFFLINE
            brainClient.disconnect()
        }
        observeVoiceFlows()
        observeBrainEvents()
    }

    private fun observeVoiceFlows() {
        viewModelScope.launch {
            voiceEngine.finalTranscripts.collect { spoken ->
                submitPrompt(spoken)
            }
        }
        viewModelScope.launch {
            voiceEngine.stopCommands.collect {
                KillSwitch.triggerPanicStop()
            }
        }
    }

    private fun observeBrainEvents() {
        viewModelScope.launch {
            brainClient.events.collect { ev ->
                if (brainClient.connectionState.value == BrainConnectionState.DISCONNECTED && ev !is BrainServerEvent.SessionCreated) return@collect
                if (_privateMode.value && ev !is BrainServerEvent.SessionCreated) return@collect
                when (ev) {
                    is BrainServerEvent.SessionCreated -> {
                        appendLog("Brain session ready (${ev.sessionId.take(8)}).")
                    }
                    is BrainServerEvent.AxQuery -> {
                        val a11y = FreefallAccessibilityService.instance
                        val els = a11y?.snapshotHierarchy(activePrivateScope()) ?: emptyList()
                        val dm = getApplication<Application>().resources.displayMetrics
                        brainClient.sendAxElements(
                            ElementTableSnapshot(
                                tableId = ev.tableId ?: "t${++brainTableCounter}",
                                frameSeq = ScreenCaptureService.latestFrameSeq.value,
                                width = dm.widthPixels,
                                height = dm.heightPixels,
                                packageName = activePrivateScope()
                                    ?: FreefallAccessibilityService.activePackage.value.ifBlank { "android.launcher" },
                                elements = els,
                            )
                        )
                    }
                    is BrainServerEvent.Say -> {
                        appendLog("Brain: ${ev.text}")
                        if (_speakReplies.value) voiceEngine.speak(ev.text, rate = _speechRate.value)
                    }
                    is BrainServerEvent.InkDraw -> {
                        val els = FreefallAccessibilityService.instance?.snapshotHierarchy(activePrivateScope()) ?: emptyList()
                        for (line in ev.lines) {
                            val parsed = CommandParser.parse(line) ?: continue
                            if (parsed.category == CommandCategory.DRAW) {
                                executor.execute(parsed, _mode.value, els) { }
                            }
                        }
                    }
                    is BrainServerEvent.ConfirmRequest -> {
                        viewModelScope.launch {
                            val allow = awaitUserConfirmation(ev.command, ev.reason, ev.timeoutSec.coerceIn(5, 120))
                            brainClient.sendConfirmReply(ev.id, allow)
                        }
                    }
                    is BrainServerEvent.Commands -> {
                        executeBrainServerLines(ev.lines)
                    }
                    is BrainServerEvent.TaskUpdated -> {
                        appendLog("Brain task [${ev.status}]: ${ev.summary ?: ev.id}")
                    }
                    is BrainServerEvent.ProtocolError -> {
                        appendLog("Brain error (${ev.code}): ${ev.message}")
                        FloatingCompanionService.updateState(BuddyState.ERROR)
                    }
                    is BrainServerEvent.ClockReportEvent -> {
                        appendLog("Brain clocks: ${ev.line}")
                    }
                }
            }
        }
    }

    private fun executeBrainServerLines(lines: List<String>) {
        if (!brainClient.connected.value) {
            appendLog("Ignored remote Brain commands after WebSocket disconnect.")
            return
        }
        if (_privateMode.value) {
            appendLog("Ignored remote Brain commands while Private Mode is active.")
            return
        }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            val a11y = FreefallAccessibilityService.instance
            val results = mutableListOf<Pair<String, String>>()
            try {
                for (raw in lines) {
                    val parsed = CommandParser.parse(raw)
                    if (parsed == null) {
                        appendLog("Rejected unsupported Brain command.")
                        results.add(raw to "rejected")
                        break
                    }
                    val els = a11y?.snapshotHierarchy(activePrivateScope()) ?: emptyList()
                    val focused = els.firstOrNull { it.role == "input" || it.secure }
                    val audit = safetyGate.inspectAsync(parsed.raw, _mode.value, els, focused)

                    when (audit.level) {
                        SafetyLevel.DENY -> {
                            appendLog("Blocked: ${audit.reason}")
                            results.add(parsed.raw to "denied")
                            break
                        }
                        SafetyLevel.CONFIRM -> {
                            if (_mode.value == FreefallMode.DRY_RUN) {
                                appendLog("Dry-run confirm preview: ${audit.reason}")
                                results.add(parsed.raw to "dry_run")
                                continue
                            }
                            FloatingCompanionService.updateState(BuddyState.CONFIRMING)
                            val ok = awaitUserConfirmation(parsed.raw, audit.reason)
                            if (!ok) {
                                results.add(parsed.raw to "cancelled")
                                FloatingCompanionService.updateState(BuddyState.IDLE)
                                break
                            }
                        }
                        SafetyLevel.ALLOW -> Unit
                    }

                    val res = executor.execute(parsed, _mode.value, els) { txt ->
                        appendLog("Freefall: $txt")
                        if (_speakReplies.value) voiceEngine.speak(txt, rate = _speechRate.value)
                    }
                    results.add(parsed.raw to res.status)
                    appendLog("[${res.status}] ${parsed.raw}")
                    if (!res.ok) break
                    if (res.verifiedUiChange) {
                        appendLog("Screen changed. Returning to Brain for a fresh observation before the next action.")
                        results.add("replan" to "ui_changed")
                        break
                    }
                }
                brainClient.sendCommandResults(results)
            } finally {
                FloatingCompanionService.updateState(BuddyState.IDLE)
            }
        }
    }

    fun setMode(newMode: FreefallMode) {
        _mode.value = newMode
        settingsPrefs.edit().putString("mode", newMode.name).apply()
        if (newMode != FreefallMode.GUIDE) FloatingCompanionService.clearInk()
        if (brainClient.connected.value) {
            brainClient.sendClientState(newMode, activePrivateScope() ?: FreefallAccessibilityService.activePackage.value, _privateMode.value)
        }
    }

    fun setProviderType(type: ProviderType) {
        if (_privateMode.value && type != ProviderType.OFFLINE) {
            appendLog("Remote providers are disabled while Private Mode is active.")
            return
        }
        _providerType.value = type
        settingsPrefs.edit().putString("provider_type", type.name).apply()
    }

    fun togglePrivateMode(enabled: Boolean) {
        if (enabled) {
            _transcriptLog.value = emptyList()
            _clocks.value = emptyList()
            recentHistory.clear()
            activeTaskJob?.cancel()
            activeTaskJob = null
            confirmDeferred?.complete(false)
            confirmDeferred = null
            _pendingConfirm.value = null
            FloatingCompanionService.setConfirmPrompt(null)
            FloatingCompanionService.clearInk()
            brainClient.disconnect()
            if (_providerType.value != ProviderType.OFFLINE) {
                _providerType.value = ProviderType.OFFLINE
                settingsPrefs.edit().putString("provider_type", ProviderType.OFFLINE.name).apply()
            }
        }
        _privateMode.value = enabled
        if (!enabled) {
            // Private-session activity must never be carried into the normal persisted history.
            _transcriptLog.value = emptyList()
            _clocks.value = emptyList()
            recentHistory.clear()
        }
        settingsPrefs.edit().putBoolean("private_mode", enabled).apply()
        if (enabled && _privateTargetPackage.value.isBlank()) {
            val activePkg = FreefallAccessibilityService.activePackage.value
            if (activePkg.isNotBlank() && activePkg != getApplication<Application>().packageName) {
                _privateTargetPackage.value = activePkg
            }
        }
        syncPrivateTargetToServices()
        if (brainClient.connected.value) {
            brainClient.sendClientState(_mode.value, activePrivateScope(), enabled)
        }
    }

    fun setPrivateTargetPackage(pkg: String) {
        _privateTargetPackage.value = pkg.trim()
        settingsPrefs.edit().putString("private_target_package", pkg.trim()).apply()
        syncPrivateTargetToServices()
    }

    private fun activePrivateScope(): String? =
        if (_privateMode.value) _privateTargetPackage.value.ifBlank { FreefallAccessibilityService.activePackage.value.ifBlank { null } }
        else null

    private fun syncPrivateTargetToServices() {
        val target = if (_privateMode.value) activePrivateScope() else null
        FreefallAccessibilityService.privateBoundPackage = target
        ScreenCaptureService.privateTargetPackage = target
    }

    fun toggleConfirmBeforeCommit(enabled: Boolean) {
        _confirmBeforeCommit.value = enabled
        settingsPrefs.edit().putBoolean("confirm_before_commit", enabled).apply()
        safetyGate.confirmBeforeCommit = enabled
    }

    fun toggleSpeakReplies(enabled: Boolean) {
        _speakReplies.value = enabled
        settingsPrefs.edit().putBoolean("speak_replies", enabled).apply()
        if (!enabled) voiceEngine.stopSpeaking()
    }

    fun toggleMemoryEnabled(enabled: Boolean) {
        _memoryEnabled.value = enabled
        settingsPrefs.edit().putBoolean("memory_enabled", enabled).apply()
    }

    fun setSpeechRate(rate: Float) {
        val clean = rate.coerceIn(0.6f, 1.8f)
        _speechRate.value = clean
        settingsPrefs.edit().putFloat("speech_rate", clean).apply()
    }

    fun clearHistory() {
        _transcriptLog.value = emptyList()
        historyPrefs.edit().remove("entries_json").apply()
        recentHistory.clear()
        _clocks.value = emptyList()
    }

    private fun loadPersistedHistory(): List<String> {
        val raw = historyPrefs.getString("entries_json", null) ?: return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf(String::isNotBlank)
            }.take(50)
        }.getOrDefault(emptyList())
    }

    fun completeOnboarding() {
        _onboardingDone.value = true
        settingsPrefs.edit().putBoolean("onboarding_done", true).apply()
    }

    fun saveGeminiKey(key: String) {
        vault.saveGeminiKey(key)
        if (key.isNotBlank() && _providerType.value == ProviderType.OFFLINE) {
            setProviderType(ProviderType.GEMINI)
        }
    }

    fun hasGeminiKey(): Boolean = vault.getGeminiKey().isNotBlank()

    fun hasAnthropicKey(): Boolean = vault.getAnthropicKey().isNotBlank()

    fun saveGeminiModel(model: String) {
        vault.saveGeminiModel(model)
    }

    fun saveAnthropicConfig(model: String, key: String) {
        vault.saveAnthropicConfig(model, key)
        if (key.isNotBlank() && _providerType.value == ProviderType.OFFLINE) {
            setProviderType(ProviderType.ANTHROPIC)
        }
    }

    fun saveOpenAiConfig(endpoint: String, model: String, key: String) {
        vault.saveOpenAiConfig(endpoint, model, key)
    }

    fun saveBrainConfig(url: String, ownerToken: String) {
        _brainUrl.value = url.trim()
        settingsPrefs.edit().putString("brain_url", url.trim()).apply()
        vault.saveBrainOwnerToken(ownerToken)
    }

    fun connectBrain() {
        if (_privateMode.value) {
            appendLog("Brain WebSocket is disabled while Private Mode is active.")
            return
        }
        brainClient.connect(_brainUrl.value, vault.getBrainOwnerToken(), _mode.value)
    }

    fun disconnectBrain() {
        brainClient.disconnect()
    }

    fun testSelectedProvider() {
        if (_privateMode.value) {
            appendLog("Provider test blocked: Private Mode allows local-only processing.")
            return
        }
        if (_providerType.value == ProviderType.BRAIN_WS) {
            if (brainClient.connected.value) appendLog("Freefall Brain WebSocket is already connected.")
            else connectBrain()
            return
        }
        val provider: PlannerProvider = when (_providerType.value) {
            ProviderType.GEMINI -> GeminiPlannerProvider(vault)
            ProviderType.ANTHROPIC -> AnthropicPlannerProvider(vault)
            ProviderType.OPENAI_COMPATIBLE -> OpenAICompatiblePlannerProvider(vault)
            ProviderType.OFFLINE -> OfflineRulePlannerProvider()
            ProviderType.BRAIN_WS -> return
        }
        val request = PlanRequest(
            systemPrompt = "You are running a connectivity test. Reply with exactly: Freefall connection successful.",
            userMessage = "Return exactly: Freefall connection successful.",
            userPromptRaw = "Return exactly: Freefall connection successful.",
            mode = FreefallMode.DRY_RUN,
            appName = "Freefall",
            elements = emptyList(),
            screenshotBase64 = null,
            privateMode = false,
        )
        viewModelScope.launch {
            appendLog("Testing ${_providerType.value.label}…")
            val response = StringBuilder()
            var failed = false
            try {
                provider.streamPlan(request).collect { chunk ->
                    when (chunk) {
                        is PlanChunk.TextDelta -> response.append(chunk.text)
                        is PlanChunk.Failed -> {
                            failed = true
                            appendLog("Provider test failed: ${chunk.message}")
                        }
                        PlanChunk.Completed -> Unit
                    }
                }
                if (!failed) {
                    if (response.isNotEmpty()) appendLog("Provider test response: ${response.toString().take(180)}")
                    else appendLog("Provider test completed without a text response.")
                }
            } catch (err: Exception) {
                appendLog("Provider test failed: ${Redact.scrub(err.message ?: "unknown error")}")
            }
        }
    }

    fun toggleVoiceListening() {
        if (voiceEngine.status.value == VoiceStatus.LISTENING || voiceEngine.status.value == VoiceStatus.PROCESSING) {
            voiceEngine.cancelListening()
            FloatingCompanionService.updateState(BuddyState.IDLE)
        } else {
            FloatingCompanionService.updateState(BuddyState.LISTENING)
            voiceEngine.startListening(requireOnDevice = _privateMode.value)
        }
    }

    fun approveConfirmation(allow: Boolean) {
        confirmDeferred?.complete(allow)
        confirmDeferred = null
        _pendingConfirm.value = null
        FloatingCompanionService.setConfirmPrompt(null)
    }

    fun submitPrompt(prompt: String) {
        if (_privateMode.value) {
            // Defense in depth: Private Mode never uses a network planner or a connected remote brain.
            if (brainClient.connected.value) brainClient.disconnect()
            if (_providerType.value != ProviderType.OFFLINE) {
                _providerType.value = ProviderType.OFFLINE
                settingsPrefs.edit().putString("provider_type", ProviderType.OFFLINE.name).apply()
            }
        }
        val trimmed = Redact.scrub(prompt.trim())
        if (trimmed.isEmpty()) return
        if ((_mode.value == FreefallMode.DRIVE || _mode.value == FreefallMode.BACKGROUND) &&
            FreefallAccessibilityService.instance == null
        ) {
            val message = "Cannot start this task: Android Accessibility is not enabled. Enable Freefall in Android Accessibility settings, then try again."
            appendLog(message)
            FloatingCompanionService.updateState(BuddyState.ERROR)
            return
        }
        if (!_privateMode.value) {
            val providerProblem = when (_providerType.value) {
                ProviderType.GEMINI -> if (!hasGeminiKey()) "Gemini is selected, but its API key is missing. Add it in Settings → Models." else null
                ProviderType.ANTHROPIC -> if (!hasAnthropicKey()) "Anthropic is selected, but its API key is missing. Add it in Settings → Models." else null
                ProviderType.OPENAI_COMPATIBLE -> {
                    val endpoint = vault.getOpenAiEndpoint()
                    if (vault.getOpenAiKey().isBlank() && !isLocalLoopbackEndpoint(endpoint)) {
                        "The selected OpenAI-compatible endpoint needs an API key, unless it is a local endpoint such as Ollama."
                    } else null
                }
                else -> null
            }
            if (providerProblem != null) {
                appendLog(providerProblem)
                FloatingCompanionService.updateState(BuddyState.ERROR)
                return
            }
        }
        appendLog("You: $trimmed")
        FloatingCompanionService.updateState(BuddyState.THINKING)
        _candidateRoutine.value = null

        val activePkg = FreefallAccessibilityService.activePackage.value.ifEmpty { "android.launcher" }
        val activeName = FreefallAccessibilityService.activeAppName.value.ifEmpty { "Launcher" }

        // If Brain WebSocket is explicitly selected and connected, stream via Freefall Protocol v1
        if (_providerType.value == ProviderType.BRAIN_WS) {
            if (!brainClient.connected.value) {
                appendLog("Brain WebSocket not connected — connect in Providers tab or switch to Gemini/Offline.")
                FloatingCompanionService.updateState(BuddyState.ERROR)
                return
            }
            val a11y = FreefallAccessibilityService.instance
            val els = a11y?.snapshotHierarchy(activePrivateScope()) ?: emptyList()
            val dm = getApplication<Application>().resources.displayMetrics
            brainClient.sendClientState(_mode.value, activePkg, _privateMode.value)
            brainClient.sendAxElements(
                ElementTableSnapshot(
                    tableId = "t${++brainTableCounter}",
                    frameSeq = ScreenCaptureService.latestFrameSeq.value,
                    width = dm.widthPixels,
                    height = dm.heightPixels,
                    packageName = activePkg,
                    elements = els,
                )
            )
            if (PrivacyPolicy.canTransmitScreenshotToCloud(_privateMode.value)) {
                ScreenCaptureService.instance?.captureGuardedFrame(_privateMode.value)?.let { frame ->
                    brainClient.sendMediaFrame(BinaryCodec.KIND_IMAGE, frame.width, frame.height, frame.jpegBytes, _privateMode.value)
                }
            }
            brainClient.sendTextPrompt(trimmed)
            FloatingCompanionService.updateState(BuddyState.THINKING)
            return
        }

        val provider: PlannerProvider = when (_providerType.value) {
            ProviderType.GEMINI -> GeminiPlannerProvider(vault)
            ProviderType.ANTHROPIC -> AnthropicPlannerProvider(vault)
            ProviderType.OPENAI_COMPATIBLE -> OpenAICompatiblePlannerProvider(vault)
            ProviderType.OFFLINE, ProviderType.BRAIN_WS -> OfflineRulePlannerProvider()
        }

        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            try {
                val a11y = FreefallAccessibilityService.instance
                val outcome = brainLoop.runTask(
                    userPrompt = trimmed,
                    mode = _mode.value,
                    provider = provider,
                    activePackage = activePkg,
                    activeAppName = activeName,
                    privateMode = _privateMode.value,
                    memoryEnabled = _memoryEnabled.value,
                    captureFrame = { ScreenCaptureService.instance?.captureGuardedFrame(_privateMode.value) },
                    snapshotElements = { a11y?.snapshotHierarchy(activePrivateScope()) ?: emptyList() },
                    awaitConfirmation = { cmd, reason -> awaitUserConfirmation(cmd, reason) },
                    onLog = { line -> appendLog(line) },
                    onSpeak = { txt ->
                        appendLog("Freefall: $txt")
                        if (_speakReplies.value) voiceEngine.speak(txt)
                    },
                    recentHistory = recentHistory.takeLast(6),
                )

                val alreadySpoke = outcome.executedSteps.any { it.first.verb == "say" }
                if (outcome.ok) {
                    appendLog("Freefall: " + outcome.summary)
                } else {
                    appendLog("Task incomplete: " + outcome.summary)
                }
                if (!alreadySpoke && _speakReplies.value && outcome.summary.isNotBlank()) {
                    voiceEngine.speak(outcome.summary, rate = _speechRate.value)
                }

                recentHistory.add(trimmed to outcome.summary)
                while (recentHistory.size > 12) recentHistory.removeAt(0)

                _clocks.value = (listOf(outcome.clockReport) + _clocks.value).take(20)
                _memoryFacts.value = notesMemory.getMemory()

                if (outcome.ok && _privateMode.value && _mode.value != FreefallMode.DRY_RUN && _mode.value != FreefallMode.GUIDE) {
                    _candidateRoutine.value = routinesStore.buildCandidate(
                        prompt = trimmed,
                        appPackage = activePkg,
                        appName = activeName,
                        executedSteps = outcome.executedSteps,
                        privateMode = _privateMode.value,
                    )
                }
            } catch (_: CancellationException) {
                appendLog("Task cancelled.")
            }
        }
    }

    fun saveCandidateRoutine(customName: String) {
        val cand = _candidateRoutine.value ?: return
        val clean = customName.trim().ifEmpty { cand.suggestedName }
        routinesStore.save(
            SavedRoutine(
                id = cand.id,
                name = clean,
                appPackage = cand.appPackage,
                appName = cand.appName,
                steps = cand.steps,
            )
        )
        _savedRoutines.value = routinesStore.loadAll()
        _candidateRoutine.value = null
        appendLog("Saved routine '$clean' (${cand.steps.size} steps).")
    }

    fun dismissCandidateRoutine() {
        _candidateRoutine.value = null
    }

    fun renameRoutine(id: String, newName: String) {
        routinesStore.rename(id, newName)
        _savedRoutines.value = routinesStore.loadAll()
    }

    fun deleteRoutine(id: String) {
        routinesStore.delete(id)
        _savedRoutines.value = routinesStore.loadAll()
    }

    fun runRoutine(routine: SavedRoutine) {
        submitPrompt("run ${routine.name}")
    }

    fun addAppNote(noteText: String) {
        val pkg = FreefallAccessibilityService.activePackage.value.ifEmpty { "android.launcher" }
        val appName = FreefallAccessibilityService.activeAppName.value.ifEmpty { "Launcher" }
        if (notesMemory.addNote(pkg, appName, noteText)) {
            _notesBuckets.value = notesMemory.allNoteBuckets()
            appendLog("Saved note for $appName.")
        } else {
            appendLog("Skipped note (empty or contains blocked credential text).")
        }
    }

    fun removeAppNote(appPackage: String, index: Int) {
        notesMemory.removeNote(appPackage, index)
        _notesBuckets.value = notesMemory.allNoteBuckets()
    }

    fun clearMemory() {
        notesMemory.clearMemory()
        _memoryFacts.value = emptyList()
        appendLog("Cleared saved Freefall memory.")
    }

    private suspend fun awaitUserConfirmation(cmd: String, reason: String, timeoutSec: Int = 60): Boolean {
        confirmDeferred?.cancel()
        val deferred = CompletableDeferred<Boolean>()
        confirmDeferred = deferred

        var approved = false
        for (sec in timeoutSec downTo 1) {
            if (deferred.isCompleted) {
                approved = deferred.await()
                break
            }
            _pendingConfirm.value = PendingConfirmation(cmd, reason, sec)
            FloatingCompanionService.setConfirmPrompt(OverlayConfirmPrompt(cmd, reason, sec))
            delay(1000L)
        }
        if (deferred.isCompleted) {
            approved = deferred.await()
        }
        _pendingConfirm.value = null
        FloatingCompanionService.setConfirmPrompt(null)
        confirmDeferred = null
        return approved
    }

    private fun appendLog(entry: String) {
        val safe = PrivacyPolicy.safeLogMessage(entry, _privateMode.value)
        val updated = (listOf(safe) + _transcriptLog.value).take(50)
        _transcriptLog.value = updated
        if (!_privateMode.value) {
            val json = org.json.JSONArray()
            updated.forEach(json::put)
            historyPrefs.edit().putString("entries_json", json.toString()).apply()
        }
    }

    override fun onCleared() {
        FloatingCompanionService.onMicTapListener = null
        FloatingCompanionService.onConfirmReplyListener = null
        voiceEngine.release()
        brainClient.release()
        super.onCleared()
    }
}

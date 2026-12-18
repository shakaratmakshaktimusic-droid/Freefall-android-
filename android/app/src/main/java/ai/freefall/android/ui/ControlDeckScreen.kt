package ai.freefall.android.ui

import ai.freefall.android.audio.VoiceStatus
import ai.freefall.android.core.DeviceCompatibility
import ai.freefall.android.core.FreefallMode
import ai.freefall.android.core.KillSwitch
import ai.freefall.android.net.BrainConnectionState
import ai.freefall.android.net.ProviderType
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

private enum class DeckTab(val label: String) {
    TASK("Task"),
    PROVIDERS("Providers"),
    ROUTINES("Routines"),
    PRIVACY("Privacy"),
}

@Composable
fun ControlDeckScreen(
    vm: FreefallViewModel,
    accessibilityGranted: Boolean,
    overlayGranted: Boolean,
    captureActive: Boolean,
    ignoringBatteryOpt: Boolean,
    onStartOverlayService: () -> Unit,
    onRequestProjection: () -> Unit,
    onRequestMic: () -> Unit,
) {
    val ctx = LocalContext.current
    var selectedTab by remember { mutableStateOf(DeckTab.TASK) }

    val mode by vm.mode.collectAsState()
    val providerType by vm.providerType.collectAsState()
    val privateMode by vm.privateMode.collectAsState()
    val privatePkg by vm.privateTargetPackage.collectAsState()
    val confirmBeforeCommit by vm.confirmBeforeCommit.collectAsState()
    val speakReplies by vm.speakReplies.collectAsState()
    val memoryEnabled by vm.memoryEnabled.collectAsState()
    val logs by vm.transcriptLog.collectAsState()
    val clocks by vm.clocks.collectAsState()
    val pending by vm.pendingConfirm.collectAsState()
    val voiceStatus by vm.voiceStatus.collectAsState()
    val partialTranscript by vm.partialTranscript.collectAsState()
    val voiceError by vm.voiceError.collectAsState()
    val brainState by vm.brainConnectionState.collectAsState()
    val brainError by vm.brainError.collectAsState()
    val savedRoutines by vm.savedRoutines.collectAsState()
    val candidate by vm.candidateRoutine.collectAsState()
    val notesBuckets by vm.notesBuckets.collectAsState()
    val memoryFacts by vm.memoryFacts.collectAsState()

    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header + Canopy Drop + Stop
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Freefall", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "AX:${if (accessibilityGranted) "On" else "Off"} · Vision:${if (captureActive) "On" else "Off"} · ${providerType.name.lowercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onStartOverlayService) {
                    Text(if (overlayGranted) "Drop" else "Overlay")
                }
                Button(
                    onClick = { KillSwitch.triggerPanicStop() },
                    colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Cutaway),
                ) {
                    Text("Stop")
                }
            }
        }

        // Primary Deck Tabs
        TabRow(selectedTabIndex = selectedTab.ordinal) {
            DeckTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = { Text(tab.label) },
                )
            }
        }

        // Safety Gate 60s confirmation banner (visible across all tabs)
        pending?.let { conf ->
            Surface(
                color = FreefallColors.Hold.copy(alpha = 0.20f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Safety Gate (${conf.secondsLeft}s): ${conf.reason}", fontWeight = FontWeight.SemiBold)
                    Text(conf.command, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.approveConfirmation(false) }) { Text("Cancel") }
                        Button(onClick = { vm.approveConfirmation(true) }) { Text("Allow Now") }
                    }
                }
            }
        }

        when (selectedTab) {
            DeckTab.TASK -> {
                // 4 Execution Modes
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FreefallMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { vm.setMode(m) },
                            label = { Text(m.name.lowercase().replace('_', '-')) },
                        )
                    }
                }

                // Quick Toggles + Screen Share
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = privateMode, onCheckedChange = vm::togglePrivateMode)
                        Text("Private")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = speakReplies, onCheckedChange = vm::toggleSpeakReplies)
                        Text("Speak")
                    }
                    OutlinedButton(onClick = onRequestProjection) {
                        Text(if (captureActive) "Re-share" else "Share Screen")
                    }
                }

                // Voice Partial / Error Feedback
                if (voiceStatus == VoiceStatus.LISTENING || voiceStatus == VoiceStatus.PROCESSING || partialTranscript.isNotBlank()) {
                    Surface(
                        color = FreefallColors.Sky.copy(alpha = 0.16f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (partialTranscript.isNotBlank()) "Hearing: \"$partialTranscript\"" else "Listening for voice command (say \"stop\" to cancel)...",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                voiceError?.let { vErr ->
                    Text(vErr, color = FreefallColors.Cutaway, style = MaterialTheme.typography.bodySmall)
                }

                // Routine Candidate Prompt after successful Private Mode task
                candidate?.let { cand ->
                    var candName by remember(cand.id) { mutableStateOf(cand.suggestedName) }
                    Surface(
                        color = FreefallColors.Landed.copy(alpha = 0.16f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Save shortcut for ${cand.appName}?", fontWeight = FontWeight.SemiBold)
                            OutlinedTextField(
                                value = candName,
                                onValueChange = { candName = it },
                                label = { Text("Routine Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = vm::dismissCandidateRoutine) { Text("Dismiss") }
                                Button(onClick = { vm.saveCandidateRoutine(candName) }) { Text("Save Routine") }
                            }
                        }
                    }
                }

                // Prompt + Voice Mic + Run
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Ask Freefall (scroll, back, open Wallet)...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    OutlinedButton(onClick = {
                        if (!vm.voiceEngine.hasRecordPermission()) {
                            onRequestMic()
                        } else {
                            vm.toggleVoiceListening()
                        }
                    }) {
                        Text(if (voiceStatus == VoiceStatus.LISTENING) "Mute" else "Mic")
                    }
                    Button(onClick = {
                        vm.submitPrompt(input)
                        input = ""
                    }) {
                        Text("Run")
                    }
                }

                if (clocks.isNotEmpty()) {
                    val latest = clocks.first()
                    Text(
                        "Six-Clocks (${latest.path}): obs ${latest.obsMs}ms · net ${latest.netMs}ms · inf ${latest.infMs}ms · app ${latest.appMs}ms · total ${latest.totalMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }

                HorizontalDivider()

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(logs) { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            DeckTab.PROVIDERS -> {
                ProvidersPanel(
                    vm = vm,
                    providerType = providerType,
                    brainState = brainState,
                    brainError = brainError,
                )
            }

            DeckTab.ROUTINES -> {
                RoutinesAndNotesPanel(
                    vm = vm,
                    savedRoutines = savedRoutines,
                    notesBuckets = notesBuckets,
                    memoryFacts = memoryFacts,
                    memoryEnabled = memoryEnabled,
                )
            }

            DeckTab.PRIVACY -> {
                PrivacyAndHealthPanel(
                    vm = vm,
                    privateMode = privateMode,
                    privatePkg = privatePkg,
                    confirmBeforeCommit = confirmBeforeCommit,
                    accessibilityGranted = accessibilityGranted,
                    overlayGranted = overlayGranted,
                    captureActive = captureActive,
                    ignoringBatteryOpt = ignoringBatteryOpt,
                    onRequestMic = onRequestMic,
                    onRequestProjection = onRequestProjection,
                    onOpenAppInfo = { ctx.startActivity(DeviceCompatibility.openAppInfoIntent(ctx)) },
                    onOpenA11y = { ctx.startActivity(DeviceCompatibility.openAccessibilitySettingsIntent()) },
                    onOpenOverlay = { ctx.startActivity(DeviceCompatibility.openOverlayPermissionIntent(ctx)) },
                    onOpenBattery = { ctx.startActivity(DeviceCompatibility.requestIgnoreBatteryOptimizationIntent(ctx)) },
                )
            }
        }
    }
}

@Composable
private fun ProvidersPanel(
    vm: FreefallViewModel,
    providerType: ProviderType,
    brainState: BrainConnectionState,
    brainError: String?,
) {
    val brainUrlState by vm.brainUrl.collectAsState()
    var geminiKey by remember { mutableStateOf("") }
    var openAiEndpoint by remember { mutableStateOf(vm.vault.getOpenAiEndpoint()) }
    var openAiModel by remember { mutableStateOf(vm.vault.getOpenAiModel()) }
    var openAiKey by remember { mutableStateOf("") }
    var brainUrl by remember(brainUrlState) { mutableStateOf(brainUrlState) }
    var brainToken by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Planner Backend", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        ProviderType.entries.forEach { pt ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = providerType == pt, onClick = { vm.setProviderType(pt) })
                Text(pt.label, style = MaterialTheme.typography.bodyMedium)
            }
        }

        HorizontalDivider()

        Text("Gemini Direct SSE", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = geminiKey,
            onValueChange = { geminiKey = it },
            label = { Text(if (vm.hasGeminiKey()) "Replace Gemini Key (Saved)" else "Gemini API Key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            if (geminiKey.isNotBlank()) {
                vm.saveGeminiKey(geminiKey)
                geminiKey = ""
            }
        }) { Text("Save Gemini Key") }

        HorizontalDivider()

        Text("OpenAI-Compatible (OpenAI / OpenRouter / Local Ollama)", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = openAiEndpoint,
            onValueChange = { openAiEndpoint = it },
            label = { Text("Endpoint URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = openAiModel,
            onValueChange = { openAiModel = it },
            label = { Text("Model ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = openAiKey,
            onValueChange = { openAiKey = it },
            label = { Text("API Key (optional for localhost/Ollama)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { vm.saveOpenAiConfig(openAiEndpoint, openAiModel, openAiKey) }) {
            Text("Save OpenAI Config")
        }

        HorizontalDivider()

        Text("Freefall Brain WebSocket (Protocol v1)", fontWeight = FontWeight.SemiBold)
        Text("Status: $brainState", color = MaterialTheme.colorScheme.secondary)
        brainError?.let { Text(it, color = FreefallColors.Cutaway, style = MaterialTheme.typography.bodySmall) }
        OutlinedTextField(
            value = brainUrl,
            onValueChange = { brainUrl = it },
            label = { Text("WebSocket URL (e.g. ws://192.168.x.x:8765/v1/session)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = brainToken,
            onValueChange = { brainToken = it },
            label = { Text("Owner Proof Secret Token (optional)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                vm.saveBrainConfig(brainUrl, brainToken)
                vm.connectBrain()
            }) { Text("Connect") }
            OutlinedButton(onClick = vm::disconnectBrain) { Text("Disconnect") }
        }
    }
}

@Composable
private fun RoutinesAndNotesPanel(
    vm: FreefallViewModel,
    savedRoutines: List<ai.freefall.android.core.SavedRoutine>,
    notesBuckets: List<ai.freefall.android.core.AppNoteBucket>,
    memoryFacts: List<String>,
    memoryEnabled: Boolean,
) {
    var noteInput by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Saved Routines (${savedRoutines.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (savedRoutines.isEmpty()) {
            Text("Run a task cleanly in Private Mode to save a parameterized UI routine.", style = MaterialTheme.typography.bodySmall)
        } else {
            savedRoutines.forEach { routine ->
                var editName by remember(routine.id) { mutableStateOf(routine.name) }
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${routine.appName} · ran ${routine.runCount}x", style = MaterialTheme.typography.labelSmall)
                        Text(routine.summary(), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text("Routine Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { vm.runRoutine(routine) }) { Text("Run") }
                            OutlinedButton(onClick = { vm.renameRoutine(routine.id, editName) }) { Text("Rename") }
                            TextButton(onClick = { vm.deleteRoutine(routine.id) }) { Text("Delete") }
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        Text("App Notes (Injected into Planner Prompt)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = noteInput,
                onValueChange = { noteInput = it },
                label = { Text("Add tip for active app") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                vm.addAppNote(noteInput)
                noteInput = ""
            }) { Text("Add") }
        }
        notesBuckets.forEach { bucket ->
            Text("${bucket.appName} (${bucket.appPackage})", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
            bucket.notes.forEachIndexed { idx, txt ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("• $txt", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { vm.removeAppNote(bucket.appPackage, idx) }) { Text("Remove") }
                }
            }
        }

        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = memoryEnabled, onCheckedChange = vm::toggleMemoryEnabled)
                Text("Personal Memory (${memoryFacts.size})")
            }
            TextButton(onClick = vm::clearMemory) { Text("Clear Memory") }
        }
        memoryFacts.forEach { fact ->
            Text("• $fact", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PrivacyAndHealthPanel(
    vm: FreefallViewModel,
    privateMode: Boolean,
    privatePkg: String,
    confirmBeforeCommit: Boolean,
    accessibilityGranted: Boolean,
    overlayGranted: Boolean,
    captureActive: Boolean,
    ignoringBatteryOpt: Boolean,
    onRequestMic: () -> Unit,
    onRequestProjection: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenA11y: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Privacy & Safety Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = privateMode, onCheckedChange = vm::togglePrivateMode)
            Text("Private Mode (No cloud screenshots, locked target app)")
        }
        OutlinedTextField(
            value = privatePkg,
            onValueChange = vm::setPrivateTargetPackage,
            label = { Text("Locked App Package in Private Mode") },
            placeholder = { Text("e.g. com.android.chrome or empty = current app") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = confirmBeforeCommit, onCheckedChange = vm::toggleConfirmBeforeCommit)
            Text("Ask Before Send / Pay / Delete / Credentials")
        }

        HorizontalDivider()
        Text("Device Readiness (${vm.oemProfile.label})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("• Accessibility Service: ${if (accessibilityGranted) "Connected" else "Disabled"}")
        Text("• Canopy Drop Overlay: ${if (overlayGranted) "Granted" else "Missing"}")
        Text("• Screen Capture (MediaProjection): ${if (captureActive) "Active" else "Idle"}")
        Text("• Battery Optimization Exempt: ${if (ignoringBatteryOpt) "Yes" else "No"}")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenA11y) { Text("Accessibility") }
            OutlinedButton(onClick = onOpenOverlay) { Text("Overlay") }
            OutlinedButton(onClick = onOpenBattery) { Text("Battery") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenAppInfo) { Text("Restricted Settings") }
            OutlinedButton(onClick = onRequestMic) { Text("Mic Permission") }
            Button(onClick = onRequestProjection) { Text("Screen Share") }
        }

        vm.oemSteps.forEach { step ->
            Text("• ${step.title}: ${step.detail}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

package ai.freefall.android.ui

import ai.freefall.android.R
import ai.freefall.android.audio.VoiceStatus
import ai.freefall.android.core.BuddyState
import ai.freefall.android.core.DeviceCompatibility
import ai.freefall.android.core.FreefallMode
import ai.freefall.android.core.KillSwitch
import ai.freefall.android.net.BrainConnectionState
import ai.freefall.android.net.ProviderType
import ai.freefall.android.overlay.FloatingCompanionService
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

private enum class DeckTab { HOME, HISTORY, SETTINGS }
private enum class SettingsTab(val label: String) { GENERAL("General"), MODELS("Models"), ROUTINES("Routines"), PRIVACY("Privacy") }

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
    var selectedTab by remember { mutableStateOf(DeckTab.HOME) }
    var settingsTab by remember { mutableStateOf(SettingsTab.GENERAL) }
    var input by remember { mutableStateOf("") }
    var historyQuery by remember { mutableStateOf("") }

    val mode by vm.mode.collectAsState()
    val providerType by vm.providerType.collectAsState()
    val privateMode by vm.privateMode.collectAsState()
    val privatePkg by vm.privateTargetPackage.collectAsState()
    val confirmBeforeCommit by vm.confirmBeforeCommit.collectAsState()
    val speakReplies by vm.speakReplies.collectAsState()
    val speechRate by vm.speechRate.collectAsState()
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
    val buddyState by FloatingCompanionService.buddyState.collectAsState()

    val statusLabel = when (providerType) {
        ProviderType.GEMINI -> if (vm.hasGeminiKey()) "Ready · Gemini" else "Set up Gemini"
        ProviderType.ANTHROPIC -> if (vm.hasAnthropicKey()) "Ready · Anthropic" else "Set up Anthropic"
        ProviderType.OPENAI_COMPATIBLE -> "OpenAI-compatible"
        ProviderType.OFFLINE -> "Offline rules"
        ProviderType.BRAIN_WS -> when (brainState) {
            BrainConnectionState.CONNECTED -> "Connected"
            BrainConnectionState.CONNECTING, BrainConnectionState.RECONNECTING -> "Connecting"
            BrainConnectionState.ERROR -> "Not reachable"
            BrainConnectionState.DISCONNECTED -> "Not connected"
        }
    }
    val statusColor = when {
        providerType == ProviderType.BRAIN_WS && brainState == BrainConnectionState.CONNECTED -> FreefallColors.Landed
        providerType == ProviderType.BRAIN_WS && brainState == BrainConnectionState.ERROR -> FreefallColors.Cutaway
        providerType == ProviderType.GEMINI && !vm.hasGeminiKey() -> FreefallColors.Hold
        else -> FreefallColors.Canopy
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            when (selectedTab) {
                DeckTab.HOME -> {
                    FreefallHeader(
                        status = statusLabel,
                        statusColor = statusColor,
                        onSettings = { selectedTab = DeckTab.SETTINGS; settingsTab = SettingsTab.GENERAL },
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (brainError != null && providerType == ProviderType.BRAIN_WS) {
                            FreefallNotice(brainError!!, FreefallColors.Cutaway)
                        }
                        pending?.let { conf ->
                            FreefallCard(border = FreefallColors.Hold.copy(alpha = 0.55f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Safety Gate", fontWeight = FontWeight.SemiBold, color = FreefallColors.Hold)
                                    Spacer(Modifier.weight(1f))
                                    Text("${conf.secondsLeft}s", style = MaterialTheme.typography.labelMedium, color = FreefallColors.Hold)
                                }
                                Text(conf.reason, style = MaterialTheme.typography.bodyMedium)
                                Text(conf.command, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { vm.approveConfirmation(false) }) { Text("Cancel") }
                                    Button(
                                        onClick = { vm.approveConfirmation(true) },
                                        colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy),
                                    ) { Text("Now") }
                                }
                            }
                        }

                        // The command field is the centre of Freefall on macOS and Android.
                        Surface(
                            color = FreefallColors.surfaceSunken(),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, FreefallColors.hairline()),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.heightIn(min = 48.dp).padding(start = 5.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        if (!vm.voiceEngine.hasRecordPermission()) onRequestMic()
                                        else vm.toggleVoiceListening()
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.Mic,
                                        contentDescription = if (voiceStatus == VoiceStatus.LISTENING) "Stop listening" else "Talk to Freefall",
                                        tint = if (voiceStatus == VoiceStatus.LISTENING) FreefallColors.Canopy else FreefallColors.Canopy,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (input.isEmpty()) {
                                        Text("Ask Freefall to do something", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                                    }
                                    BasicTextField(
                                        value = input,
                                        onValueChange = { input = it },
                                        singleLine = true,
                                        textStyle = TextStyle(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                        ),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = {
                                            if (input.isNotBlank()) {
                                                vm.submitPrompt(input)
                                                input = ""
                                            }
                                        }),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (input.isNotBlank()) {
                                            vm.submitPrompt(input)
                                            input = ""
                                        }
                                    },
                                    enabled = input.isNotBlank(),
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Filled.Send, contentDescription = "Send command", tint = FreefallColors.Canopy)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (voiceStatus == VoiceStatus.LISTENING) "Listening…" else "Tap the microphone to talk",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            Text("Instant: “scroll down”", style = MaterialTheme.typography.labelSmall, color = FreefallColors.Ink3)
                        }
                        partialTranscript.takeIf { it.isNotBlank() }?.let {
                            FreefallNotice("Hearing: “$it”", FreefallColors.Sky)
                        }
                        voiceError?.let { FreefallNotice(it, FreefallColors.Cutaway) }

                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Mode", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.weight(1f))
                                Text(providerType.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FreefallMode.entries.forEach { item ->
                                    val selected = mode == item
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(if (selected) FreefallColors.Canopy else FreefallColors.surfaceSunken())
                                            .clickable { vm.setMode(item) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            modeLabel(item),
                                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                            Text(modeDescription(mode), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        candidate?.let { cand ->
                            var candidateName by remember(cand.id) { mutableStateOf(cand.suggestedName) }
                            FreefallCard(border = FreefallColors.Landed.copy(alpha = 0.55f)) {
                                Text("Save this shortcut?", fontWeight = FontWeight.SemiBold)
                                Text(cand.appName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedTextField(
                                    value = candidateName,
                                    onValueChange = { candidateName = it },
                                    label = { Text("Routine name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = vm::dismissCandidateRoutine) { Text("Dismiss") }
                                    Button(onClick = { vm.saveCandidateRoutine(candidateName) }) { Text("Save") }
                                }
                            }
                        }

                        if (buddyState != BuddyState.IDLE && buddyState != BuddyState.DONE) {
                            FreefallCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FreefallStatusDot(statusColorFor(buddyState))
                                    Spacer(Modifier.width(7.dp))
                                    Text("Now · ${buddyState.name.lowercase().replace('_', ' ')}", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { KillSwitch.triggerPanicStop() }) {
                                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Stop")
                                    }
                                }
                                logs.firstOrNull()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }

                        val latestAnswer = logs.firstOrNull {
                            it.startsWith("Freefall:") || it.startsWith("Planner error:") || it.startsWith("Planner failed:")
                        }
                        latestAnswer?.let { answer ->
                            FreefallCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (answer.startsWith("Freefall:")) "Answer" else "What happened", fontWeight = FontWeight.SemiBold)
                                }
                                Text(
                                    answer.substringAfter(':').trim(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 6,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        clocks.firstOrNull()?.let { latest ->
                            Text(
                                "Six clocks  ·  obs ${latest.obsMs} ms  ·  net ${latest.netMs} ms  ·  think ${latest.infMs} ms  ·  total ${latest.totalMs} ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Recent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { selectedTab = DeckTab.HISTORY }) { Text("See all") }
                            }
                            if (logs.isEmpty()) {
                                Text("Nothing yet. Ask for something above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                logs.take(5).forEach { line -> ActivityRow(line) }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    FreefallFooter(
                        onHistory = { selectedTab = DeckTab.HISTORY },
                        onSettings = { selectedTab = DeckTab.SETTINGS; settingsTab = SettingsTab.GENERAL },
                        onDrop = onStartOverlayService,
                        overlayGranted = overlayGranted,
                    )
                }
                DeckTab.HISTORY -> {
                    FreefallSubHeader("History", onBack = { selectedTab = DeckTab.HOME })
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = historyQuery,
                            onValueChange = { historyQuery = it },
                            label = { Text("Search tasks and activity") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = vm::clearHistory, enabled = logs.isNotEmpty()) { Text("Clear history") }
                        }
                        val filtered = logs.filter { historyQuery.isBlank() || it.contains(historyQuery, ignoreCase = true) }
                        if (filtered.isEmpty()) {
                            Text(if (logs.isEmpty()) "No tasks yet" else "No activity matches your search", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Text("Activity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            filtered.forEach { ActivityRow(it) }
                        }
                        clocks.forEachIndexed { index, clock ->
                            FreefallCard {
                                Text(if (index == 0) "Latest timing" else "Timing", fontWeight = FontWeight.SemiBold)
                                Text("${clock.path} · observation ${clock.obsMs} ms · network ${clock.netMs} ms · inference ${clock.infMs} ms · total ${clock.totalMs} ms", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    FreefallFooter(
                        onHistory = { selectedTab = DeckTab.HOME },
                        onSettings = { selectedTab = DeckTab.SETTINGS; settingsTab = SettingsTab.GENERAL },
                        onDrop = onStartOverlayService,
                        overlayGranted = overlayGranted,
                    )
                }
                DeckTab.SETTINGS -> {
                    FreefallSubHeader("Settings", onBack = { selectedTab = DeckTab.HOME })
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SettingsTab.entries.forEach { item ->
                            val chosen = settingsTab == item
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(7.dp))
                                    .background(if (chosen) FreefallColors.Canopy else FreefallColors.surfaceSunken())
                                    .clickable { settingsTab = item }
                                    .padding(horizontal = 13.dp, vertical = 8.dp),
                            ) {
                                Text(item.label, color = if (chosen) Color.White else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    when (settingsTab) {
                        SettingsTab.GENERAL -> {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FreefallCard {
                                    Text("Behaviour", fontWeight = FontWeight.SemiBold)
                                    Text("Choose how Freefall carries out actions.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = speakReplies, onCheckedChange = vm::toggleSpeakReplies)
                                        Column {
                                            Text("Speak replies")
                                            Text("Read answers aloud.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Speech rate")
                                            Spacer(Modifier.weight(1f))
                                            Text("${"%.1f".format(speechRate)}×", style = MaterialTheme.typography.labelMedium)
                                        }
                                        Slider(
                                            value = speechRate,
                                            onValueChange = vm::setSpeechRate,
                                            valueRange = 0.6f..1.8f,
                                            enabled = speakReplies,
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = confirmBeforeCommit, onCheckedChange = vm::toggleConfirmBeforeCommit)
                                        Column {
                                            Text("Confirm risky actions")
                                            Text("Pause before sending, deleting, paying or entering credentials.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = memoryEnabled, onCheckedChange = vm::toggleMemoryEnabled)
                                        Column {
                                            Text("Personal memory")
                                            Text("Use saved non-private preferences in planning.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                FreefallCard {
                                    Text("Android capabilities", fontWeight = FontWeight.SemiBold)
                                    Text("These system permissions replace the macOS Accessibility and Screen Recording prompts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = onRequestProjection) { Text(if (captureActive) "Screen shared" else "Share screen") }
                                        OutlinedButton(onClick = onRequestMic) { Text("Microphone") }
                                    }
                                    Text("Accessibility: ${if (accessibilityGranted) "Allowed" else "Not allowed"}  ·  Overlay: ${if (overlayGranted) "Allowed" else "Not allowed"}  ·  Battery: ${if (ignoringBatteryOpt) "Unrestricted" else "Restricted"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        SettingsTab.MODELS -> Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
                            ProvidersPanel(vm, providerType, brainState, brainError)
                        }
                        SettingsTab.ROUTINES -> Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
                            RoutinesAndNotesPanel(vm, savedRoutines, notesBuckets, memoryFacts, memoryEnabled)
                        }
                        SettingsTab.PRIVACY -> Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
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
                    FreefallFooter(
                        onHistory = { selectedTab = DeckTab.HISTORY },
                        onSettings = { selectedTab = DeckTab.HOME },
                        onDrop = onStartOverlayService,
                        overlayGranted = overlayGranted,
                    )
                }
            }
        }
    }
}

@Composable
private fun FreefallHeader(status: String, statusColor: Color, onSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(painterResource(R.drawable.ic_freefall_drop), contentDescription = null, modifier = Modifier.size(24.dp))
        Text("Freefall", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        FreefallStatusDot(statusColor)
        Text(status, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onSettings, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings", modifier = Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FreefallSubHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun FreefallStatusDot(color: Color) {
    Box(Modifier.size(6.dp).clip(CircleShape).background(color))
}

@Composable
private fun FreefallCard(
    border: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, border ?: FreefallColors.hairline()),
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
    }
}

@Composable
private fun FreefallNotice(message: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
            .background(accent.copy(alpha = 0.10f)).padding(10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        FreefallStatusDot(accent)
        Text(message, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ActivityRow(line: String) {
    val accent = when {
        line.contains("blocked", true) || line.contains("denied", true) || line.contains("error", true) -> FreefallColors.Cutaway
        line.contains("done", true) || line.contains("success", true) -> FreefallColors.Landed
        line.startsWith("You:") -> FreefallColors.Sky
        else -> FreefallColors.Canopy
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        FreefallStatusDot(accent)
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FreefallFooter(
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onDrop: () -> Unit,
    overlayGranted: Boolean,
) {
    HorizontalDivider(color = FreefallColors.hairline())
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        TextButton(onClick = onHistory, contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("History", fontSize = 12.sp)
        }
        TextButton(onClick = onSettings, contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("Settings", fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onDrop, contentPadding = PaddingValues(0.dp)) {
            Text(if (overlayGranted) "Show Drop" else "Enable Drop", fontSize = 12.sp, color = FreefallColors.Canopy)
        }
    }
}

@Composable
private fun modeLabel(mode: FreefallMode): String = when (mode) {
    FreefallMode.DRY_RUN -> "Dry-run"
    FreefallMode.BACKGROUND -> "Background"
    FreefallMode.DRIVE -> "Drive"
    FreefallMode.GUIDE -> "Guide"
}

@Composable
private fun modeDescription(mode: FreefallMode): String = when (mode) {
    FreefallMode.DRY_RUN -> "Preview every planned action before it touches an app."
    FreefallMode.BACKGROUND -> "Keep Drop quiet while acting on accessible app content; Android may require the app to remain visible."
    FreefallMode.DRIVE -> "Carry out actions in the foreground after safety checks."
    FreefallMode.GUIDE -> "Show guidance and drawings without taking control."
}

@Composable
private fun statusColorFor(state: BuddyState): Color = when (state) {
    BuddyState.WAITING, BuddyState.CONFIRMING -> FreefallColors.Hold
    BuddyState.ERROR -> FreefallColors.Cutaway
    BuddyState.DONE -> FreefallColors.Landed
    BuddyState.OFFLINE -> FreefallColors.Ink3
    else -> FreefallColors.Canopy
}

@Composable
private fun ProvidersPanel(
    vm: FreefallViewModel,
    providerType: ProviderType,
    brainState: BrainConnectionState,
    brainError: String?,
) {
    val privateMode by vm.privateMode.collectAsState()
    val brainUrlState by vm.brainUrl.collectAsState()
    var geminiKey by remember { mutableStateOf("") }
    var geminiModel by remember { mutableStateOf(vm.vault.getGeminiModel()) }
    var anthropicKey by remember { mutableStateOf("") }
    var anthropicModel by remember { mutableStateOf(vm.vault.getAnthropicModel()) }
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
            val blockedByPrivateMode = privateMode && pt != ProviderType.OFFLINE
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = providerType == pt,
                    enabled = !blockedByPrivateMode,
                    onClick = { vm.setProviderType(pt) },
                )
                Text(
                    pt.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (blockedByPrivateMode) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (privateMode) {
            FreefallNotice(
                "Private Mode is local-only. Remote planners and Brain WebSocket are disabled; type requests if on-device speech recognition is unavailable.",
                FreefallColors.Hold,
            )
        }
        Text(
            "Not yet ported from desktop Freefall: Codex sign-in, MCP server, Realtime/Live voice, local Whisper STT, and benchmark-based automatic model selection.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()

        Text("Gemini Direct SSE", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = geminiModel,
            onValueChange = { geminiModel = it },
            label = { Text("Gemini Model ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = geminiKey,
            onValueChange = { geminiKey = it },
            label = { Text(if (vm.hasGeminiKey()) "Replace Gemini Key (Saved)" else "Gemini API Key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            vm.saveGeminiModel(geminiModel)
            if (geminiKey.isNotBlank()) {
                vm.saveGeminiKey(geminiKey)
                geminiKey = ""
            }
        }) { Text("Save Gemini Settings") }

        HorizontalDivider()

        Text("Anthropic Direct SSE", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = anthropicModel,
            onValueChange = { anthropicModel = it },
            label = { Text("Anthropic Model ID (e.g. claude-sonnet-5-5)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = anthropicKey,
            onValueChange = { anthropicKey = it },
            label = { Text(if (vm.hasAnthropicKey()) "Replace Anthropic Key (Saved)" else "Anthropic API Key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            vm.saveAnthropicConfig(anthropicModel, anthropicKey)
            anthropicKey = ""
        }) { Text("Save Anthropic Settings") }

        HorizontalDivider()

        Text("OpenAI-Compatible (OpenAI / OpenRouter / Ollama / LM Studio / vLLM)", fontWeight = FontWeight.SemiBold)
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

        Text("Offline is deterministic local rules, not a downloadable local LLM.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Provider test sends one short prompt; cloud providers may bill it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(
            onClick = vm::testSelectedProvider,
            enabled = !privateMode,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Test selected provider") }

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
            Text("Private Mode (local-only, no cloud prompts or screen data)")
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

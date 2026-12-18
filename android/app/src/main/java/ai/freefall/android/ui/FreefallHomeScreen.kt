package ai.freefall.android.ui

import ai.freefall.android.audio.VoiceStatus
import ai.freefall.android.core.BuddyState
import ai.freefall.android.core.FreefallMode
import ai.freefall.android.core.KillSwitch
import ai.freefall.android.net.ProviderType
import ai.freefall.android.overlay.FloatingCompanionService
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Touch-first Android translation of Freefall's native macOS popover.
 * Reflows for a phone viewport while keeping the original palette, mode
 * selector, status language, Drop silhouette and motion vocabulary.
 */
@Composable
fun FreefallHomeScreen(
    vm: FreefallViewModel,
    connectionLabel: String,
    connectionColor: Color,
    accessibilityGranted: Boolean,
    captureActive: Boolean,
    overlayGranted: Boolean,
    overlayActive: Boolean,
    onToggleOverlay: () -> Unit,
    onRequestMic: () -> Unit,
    onSettings: () -> Unit,
    onHistory: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var fieldFocused by remember { mutableStateOf(false) }
    val mode by vm.mode.collectAsState()
    val provider by vm.providerType.collectAsState()
    val logs by vm.transcriptLog.collectAsState()
    val clocks by vm.clocks.collectAsState()
    val pending by vm.pendingConfirm.collectAsState()
    val voiceStatus by vm.voiceStatus.collectAsState()
    val partialTranscript by vm.partialTranscript.collectAsState()
    val voiceError by vm.voiceError.collectAsState()
    val candidate by vm.candidateRoutine.collectAsState()
    val buddyState by FloatingCompanionService.buddyState.collectAsState()
    val latestAnswer = logs.firstOrNull {
        it.startsWith("Freefall:") || it.startsWith("Task incomplete:") ||
            it.startsWith("Planner error:") || it.startsWith("Planner failed:") ||
            it.startsWith("Cannot start this task:")
    }
    val isWorking = buddyState != BuddyState.IDLE &&
        buddyState != BuddyState.DONE && buddyState != BuddyState.OFFLINE

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedDrop(buddyState, Modifier.size(34.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Freefall", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.45).sp)
                Text("A little help, right when you need it", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(6.dp).background(connectionColor, CircleShape))
                Text(connectionLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // The Drop lives inside the app by default. The separate system
            // overlay is explicit and can be enabled or hidden with one tap.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, FreefallColors.hairline()),
                shadowElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier.size(64.dp).clip(CircleShape)
                            .background(FreefallColors.Canopy.copy(alpha = 0.09f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedDrop(buddyState, Modifier.size(52.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(dropHeadline(buddyState), style = MaterialTheme.typography.titleMedium)
                        Text(dropDetail(buddyState), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(
                            onClick = onToggleOverlay,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 42.dp)
                        ) {
                            Text(
                                when {
                                    overlayActive -> "Hide floating Drop"
                                    overlayGranted -> "Show floating Drop"
                                    else -> "Enable floating Drop"
                                },
                                color = FreefallColors.Canopy,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What can I help with?", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.55).sp)
                Text("Describe a task in your own words.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    modifier = Modifier.fillMaxWidth().shadow(if (fieldFocused) 4.dp else 1.dp, RoundedCornerShape(15.dp)),
                    shape = RoundedCornerShape(15.dp),
                    color = FreefallColors.surfaceSunken(),
                    border = BorderStroke(
                        if (fieldFocused) 1.5.dp else 0.7.dp,
                        if (fieldFocused) FreefallColors.Canopy.copy(alpha = 0.55f) else FreefallColors.hairline()
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 62.dp)
                            .padding(horizontal = 7.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (!vm.voiceEngine.hasRecordPermission()) onRequestMic()
                                else vm.toggleVoiceListening()
                            },
                            modifier = Modifier.size(48.dp).clip(CircleShape)
                                .background(if (voiceStatus == VoiceStatus.LISTENING) FreefallColors.Canopy else Color.Transparent)
                        ) {
                            Icon(
                                Icons.Filled.Mic,
                                contentDescription = if (voiceStatus == VoiceStatus.LISTENING) "Stop listening" else "Talk to Freefall",
                                tint = if (voiceStatus == VoiceStatus.LISTENING) Color.White else FreefallColors.Canopy,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (draft.isEmpty()) Text("Ask Freefall to do something…", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                singleLine = false,
                                minLines = 1,
                                maxLines = 4,
                                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, lineHeight = 20.sp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = {
                                    if (draft.isNotBlank()) {
                                        vm.submitPrompt(draft.trim())
                                        draft = ""
                                    }
                                }),
                                modifier = Modifier.fillMaxWidth().onFocusChanged { fieldFocused = it.isFocused }
                            )
                        }
                        IconButton(
                            onClick = {
                                if (draft.isNotBlank()) {
                                    vm.submitPrompt(draft.trim())
                                    draft = ""
                                }
                            },
                            enabled = draft.isNotBlank(),
                            modifier = Modifier.size(48.dp).clip(CircleShape)
                                .background(if (draft.isNotBlank()) FreefallColors.Canopy else FreefallColors.Canopy.copy(alpha = 0.22f))
                        ) {
                            Icon(Icons.Filled.Send, contentDescription = "Send task", tint = Color.White, modifier = Modifier.size(19.dp))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (voiceStatus == VoiceStatus.LISTENING) "Listening…" else "Tap the microphone to talk",
                        fontSize = 11.sp,
                        color = if (voiceStatus == VoiceStatus.LISTENING) FreefallColors.Canopy else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text("Instant: “scroll down”", fontSize = 11.sp, color = FreefallColors.Ink3)
                }
                if (partialTranscript.isNotBlank()) InlineNotice("Hearing: “" + partialTranscript + "”", FreefallColors.Sky)
                voiceError?.let { InlineNotice(it, FreefallColors.Cutaway) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mode", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    Text(provider.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ModeSelector(mode = mode, onSelect = vm::setMode)
                Text(modeDescription(mode), fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mode == FreefallMode.DRY_RUN) {
                    InlineNotice("Preview mode is active. Freefall will plan actions but will not operate the phone. Choose Drive or Background when you are ready to act.", FreefallColors.Hold)
                }
                if (provider == ProviderType.OFFLINE) {
                    InlineNotice("Offline Rules is limited to simple, clearly matched controls. It is not a general-purpose AI agent. Configure an AI planner in Settings → Models for natural-language tasks.", FreefallColors.Hold)
                }
                if (mode == FreefallMode.BACKGROUND) {
                    InlineNotice("Android limitation: this mode does not provide desktop Freefall's true background-app control. Actions may affect the app currently on screen; keep the target app visible.", FreefallColors.Hold)
                }
                if ((mode == FreefallMode.DRIVE || mode == FreefallMode.BACKGROUND || mode == FreefallMode.GUIDE) && !accessibilityGranted) {
                    InlineNotice("Android Accessibility is not enabled. Freefall cannot read controls or perform actions until you enable it in Settings.", FreefallColors.Cutaway)
                } else if ((mode == FreefallMode.DRIVE || mode == FreefallMode.BACKGROUND) && !captureActive) {
                    InlineNotice("Screen sharing is off. Freefall can use accessible labels, but visual screen understanding is limited until you grant screen sharing.", FreefallColors.Hold)
                }
                if (provider == ProviderType.GEMINI && !vm.hasGeminiKey()) {
                    InlineNotice("Gemini is selected but no API key is saved. Add a key in Settings → Models before submitting a task.", FreefallColors.Cutaway)
                }
                if (provider == ProviderType.ANTHROPIC && !vm.hasAnthropicKey()) {
                    InlineNotice("Anthropic is selected but no API key is saved. Add a key in Settings → Models before submitting a task.", FreefallColors.Cutaway)
                }
            }

            pending?.let { confirm ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, FreefallColors.Hold.copy(alpha = 0.6f)),
                    shadowElevation = 1.dp
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Freefall needs your approval", fontWeight = FontWeight.SemiBold, color = FreefallColors.Hold)
                            Spacer(Modifier.weight(1f))
                            Text(confirm.secondsLeft.toString() + "s", fontFamily = FontFamily.Monospace, color = FreefallColors.Hold)
                        }
                        Text(confirm.reason, style = MaterialTheme.typography.bodyMedium)
                        Text(confirm.command, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { vm.approveConfirmation(false) }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                            Button(
                                onClick = { vm.approveConfirmation(true) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy)
                            ) { Text("Allow now") }
                        }
                    }
                }
            }

            candidate?.let { cand ->
                var candidateName by remember(cand.id) { mutableStateOf(cand.suggestedName) }
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Save this shortcut?", fontWeight = FontWeight.SemiBold)
                        Text(cand.appName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(value = candidateName, onValueChange = { candidateName = it }, label = { Text("Routine name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = vm::dismissCandidateRoutine) { Text("Dismiss") }
                            Button(onClick = { vm.saveCandidateRoutine(candidateName) }, colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy)) { Text("Save") }
                        }
                    }
                }
            }

            AnimatedContent(targetState = isWorking, label = "working-state") { active ->
                if (active) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, FreefallColors.Canopy.copy(alpha = 0.30f))
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusDot(buddyState)
                                Spacer(Modifier.width(8.dp))
                                Text("Now · " + buddyState.name.lowercase().replace('_', ' '), fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { KillSwitch.triggerPanicStop() }, modifier = Modifier.heightIn(min = 44.dp)) {
                                    Icon(Icons.Filled.Stop, contentDescription = null, tint = FreefallColors.Cutaway)
                                    Text("Stop", color = FreefallColors.Cutaway)
                                }
                            }
                            logs.firstOrNull()?.let {
                                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            latestAnswer?.let { answer ->
                ContentCard {
                    Text(if (answer.startsWith("Freefall:")) "Answer" else "What happened", fontWeight = FontWeight.SemiBold)
                    Text(answer.substringAfter(':').trim(), fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            clocks.firstOrNull()?.let { clock ->
                Text(
                    "Timing · " + clock.path + " · obs " + clock.obsMs + " ms · network " + clock.netMs + " ms · total " + clock.totalMs + " ms",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onHistory, modifier = Modifier.heightIn(min = 44.dp)) { Text("See all") }
                }
                if (logs.isEmpty()) {
                    Text("Nothing yet. Ask for something above.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    logs.take(4).forEachIndexed { index, item -> ActivityItem(item, index == 0) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavigationAction({ Icon(Icons.Filled.History, contentDescription = null) }, "History", onHistory)
            NavigationAction(null, "Settings", onSettings)
        }
    }
}

@Composable
private fun ModeSelector(mode: FreefallMode, onSelect: (FreefallMode) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
            .background(FreefallColors.surfaceSunken()).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        FreefallMode.entries.forEach { item ->
            val selected = mode == item
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp)).clickable { onSelect(item) },
                shape = RoundedCornerShape(9.dp),
                color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                shadowElevation = if (selected) 1.dp else 0.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        modeTitle(item), fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun modeTitle(mode: FreefallMode): String = when (mode) {
    FreefallMode.DRY_RUN -> "Dry-run"
    FreefallMode.BACKGROUND -> "Background"
    FreefallMode.DRIVE -> "Drive"
    FreefallMode.GUIDE -> "Guide"
}

private fun modeDescription(mode: FreefallMode): String = when (mode) {
    FreefallMode.DRY_RUN -> "Shows what it would do. Nothing is clicked."
    FreefallMode.BACKGROUND -> "Works in your apps while you keep using your phone."
    FreefallMode.DRIVE -> "Uses direct screen interaction. Tap Stop or move to take over."
    FreefallMode.GUIDE -> "Explains and points things out. You do the clicking."
}

private fun dropHeadline(state: BuddyState): String = when (state) {
    BuddyState.LISTENING -> "I'm listening"
    BuddyState.THINKING -> "Thinking it through"
    BuddyState.WORKING -> "Working on it"
    BuddyState.WAITING, BuddyState.CONFIRMING -> "Need your approval"
    BuddyState.ERROR -> "Something needs attention"
    BuddyState.DONE -> "Task complete"
    BuddyState.OFFLINE -> "Offline"
    else -> "Ready when you are"
}

private fun dropDetail(state: BuddyState): String = when (state) {
    BuddyState.LISTENING -> "Speak naturally. Tap the microphone to finish."
    BuddyState.THINKING -> "Preparing the next safe step."
    BuddyState.WORKING -> "You can stop the task at any time."
    BuddyState.WAITING, BuddyState.CONFIRMING -> "Review the action before it continues."
    BuddyState.ERROR -> "Read the latest activity below."
    BuddyState.DONE -> "Your latest task has finished."
    BuddyState.OFFLINE -> "Using the selected offline mode."
    else -> "Ask, talk, or choose a mode below."
}

@Composable
private fun AnimatedDrop(state: BuddyState, modifier: Modifier = Modifier) {
    val motion = rememberInfiniteTransition(label = "freefall-drop-motion")
    val breath by motion.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath"
    )
    val pulse by motion.animateFloat(
        initialValue = 0.25f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(modifier) {
        val side = size.minDimension
        val k = side / 28f
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val center = Offset(left + 16f * k, top + 16f * k)
        val dropPath = Path().apply {
            moveTo(left + 3f * k, top + 3f * k)
            lineTo(left + 18.43f * k, top + 7.34f * k)
            arcTo(Rect(left + 7f * k, top + 7f * k, left + 25f * k, top + 25f * k), -74.33f, 238.66f, false)
            close()
        }
        val gradient = when (state) {
            BuddyState.WAITING, BuddyState.CONFIRMING -> listOf(Color(0xFFFFC247), FreefallColors.Hold, FreefallColors.HoldDeep)
            BuddyState.ERROR -> listOf(Color(0xFFFF7890), FreefallColors.Cutaway, Color(0xFFB61F43))
            else -> listOf(FreefallColors.CanopyHi, FreefallColors.Canopy, FreefallColors.CanopyDeep)
        }
        withTransform({
            scale(0.965f + 0.035f * breath, 0.965f + 0.035f * breath, center)
            translate(top = -1.2f * breath)
        }) {
            if (state == BuddyState.LISTENING) {
                drawCircle(FreefallColors.Canopy.copy(alpha = 0.20f + pulse * 0.12f), 14f * k * (1f + pulse * 0.28f), center, style = Stroke(1.1f * k))
                drawCircle(FreefallColors.Canopy.copy(alpha = 0.12f), 18f * k * (1f + pulse * 0.18f), center, style = Stroke(0.9f * k))
            }
            drawCircle(FreefallColors.Canopy.copy(alpha = 0.12f), 13f * k, center)
            drawPath(dropPath, Brush.linearGradient(gradient, Offset(left, top), Offset(left + side, top + side)))
            drawOval(
                brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.48f), Color.White.copy(alpha = 0.05f))),
                topLeft = Offset(left + 8f * k, top + 9.5f * k),
                size = Size(9f * k, 6f * k)
            )
            if (state == BuddyState.THINKING) {
                clipPath(dropPath) {
                    val x = left - 12f * k + (side + 24f * k) * breath
                    drawLine(
                        Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.62f), FreefallColors.Sky.copy(alpha = 0.34f), Color.Transparent)),
                        Offset(x, top + 29f * k), Offset(x + 14f * k, top - 2f * k), strokeWidth = 5f * k
                    )
                }
            }
            drawPath(dropPath, Color.White.copy(alpha = 0.95f), style = Stroke(1.6f * k))
            when (state) {
                BuddyState.WAITING, BuddyState.CONFIRMING -> {
                    drawRoundRect(Color.White, Offset(center.x - 3.7f * k, center.y - 3.4f * k), Size(2.3f * k, 6.8f * k), CornerRadius(0.8f * k))
                    drawRoundRect(Color.White, Offset(center.x + 1.4f * k, center.y - 3.4f * k), Size(2.3f * k, 6.8f * k), CornerRadius(0.8f * k))
                }
                BuddyState.ERROR -> {
                    drawLine(Color.White, Offset(center.x, center.y - 4f * k), Offset(center.x, center.y + 1.8f * k), strokeWidth = 2f * k)
                    drawCircle(Color.White, 1.1f * k, Offset(center.x, center.y + 4.4f * k))
                }
                BuddyState.DONE -> {
                    val check = Path().apply {
                        moveTo(center.x - 4f * k, center.y)
                        lineTo(center.x - 1f * k, center.y + 3.2f * k)
                        lineTo(center.x + 4.5f * k, center.y - 3.5f * k)
                    }
                    drawPath(check, Color.White, style = Stroke(2f * k))
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun InlineNotice(message: String, accent: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Text(message, Modifier.padding(11.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, lineHeight = 16.sp)
    }
}

@Composable
private fun ContentCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, FreefallColors.hairline())
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun ActivityItem(text: String, highlight: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (highlight) FreefallColors.Canopy.copy(alpha = 0.07f) else Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = if (text.contains("failed", true) || text.contains("error", true)) FreefallColors.Cutaway else FreefallColors.Landed
        Box(Modifier.size(7.dp).background(tint, CircleShape))
        Spacer(Modifier.width(9.dp))
        Text(text, Modifier.weight(1f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun StatusDot(state: BuddyState) {
    val tint = when (state) {
        BuddyState.WAITING, BuddyState.CONFIRMING -> FreefallColors.Hold
        BuddyState.ERROR -> FreefallColors.Cutaway
        BuddyState.DONE -> FreefallColors.Landed
        else -> FreefallColors.Canopy
    }
    Box(Modifier.size(8.dp).background(tint, CircleShape))
}

@Composable
private fun NavigationAction(icon: @Composable (() -> Unit)?, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(6.dp))
        }
        Text(label)
    }
}

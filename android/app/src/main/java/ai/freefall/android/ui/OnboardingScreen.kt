package ai.freefall.android.ui

import ai.freefall.android.R
import ai.freefall.android.core.DeviceCompatibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

@Composable
fun OnboardingScreen(
    vm: FreefallViewModel,
    overlayGranted: Boolean,
    accessibilityGranted: Boolean,
    ignoringBatteryOpt: Boolean,
    captureActive: Boolean,
    onRequestMic: () -> Unit,
    onRequestProjection: () -> Unit,
    onFinished: () -> Unit,
) {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var apiKeyInput by remember { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(vm.hasGeminiKey()) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(R.drawable.ic_freefall_drop), contentDescription = null, modifier = Modifier.size(34.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Freefall", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text("A careful companion for Android", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(shape = RoundedCornerShape(50), color = FreefallColors.surfaceSunken()) {
                    Text("SETUP  ${step + 1}/6", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelSmall, color = FreefallColors.Canopy)
                }
            }

            LinearProgressIndicator(
                progress = { (step + 1) / 6f },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = FreefallColors.Canopy,
                trackColor = FreefallColors.hairline(),
            )
            Text("Detected device · ${vm.oemProfile.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, FreefallColors.hairline()),
                shadowElevation = 1.dp,
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    when (step) {
                        0 -> {
                            Text("Meet Freefall", style = MaterialTheme.typography.headlineSmall)
                            Text("Freefall brings its screen-aware assistant and floating Canopy Drop to Android. The command box, voice, Guide drawings and task history follow the same Freefall experience.", style = MaterialTheme.typography.bodyMedium)
                            FreefallOnboardingNote("Safe by default", "Freefall starts in Dry-run. You can preview the plan before allowing actions in other apps.", FreefallColors.Landed)
                        }
                        1 -> {
                            Text("Let Freefall see and act", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                if (accessibilityGranted) "Accessibility is enabled." else "Accessibility lets Freefall read visible interface labels and perform permitted gestures. It does not bypass secure screens.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            vm.oemSteps.forEach { s ->
                                Text("• ${s.title}: ${s.detail}", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Accessibility", fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                Text(if (accessibilityGranted) "Allowed" else "Not allowed", color = if (accessibilityGranted) FreefallColors.Landed else FreefallColors.Hold, style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = { ctx.startActivity(DeviceCompatibility.openAccessibilitySettingsIntent()) },
                                colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy),
                            ) { Text("Open Accessibility settings") }
                            OutlinedButton(onClick = { ctx.startActivity(DeviceCompatibility.openAppInfoIntent(ctx)) }, modifier = Modifier.fillMaxWidth()) {
                                Text("App info · restricted settings")
                            }
                        }
                        2 -> {
                            Text("Keep the Drop available", style = MaterialTheme.typography.headlineSmall)
                            Text("The floating companion and Guide ink need permission to appear above other apps. Some Android manufacturers also limit background services.", style = MaterialTheme.typography.bodyMedium)
                            FreefallOnboardingNote("Overlay", if (overlayGranted) "Allowed" else "Permission not yet granted", if (overlayGranted) FreefallColors.Landed else FreefallColors.Hold)
                            FreefallOnboardingNote("Battery", if (ignoringBatteryOpt) "Unrestricted" else "Unrestricted background use is recommended on this device", if (ignoringBatteryOpt) FreefallColors.Landed else FreefallColors.Hold)
                            Button(
                                onClick = { ctx.startActivity(DeviceCompatibility.openOverlayPermissionIntent(ctx)) },
                                colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Allow display over other apps") }
                            OutlinedButton(onClick = { ctx.startActivity(DeviceCompatibility.requestIgnoreBatteryOptimizationIntent(ctx)) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Battery settings")
                            }
                        }
                        3 -> {
                            Text("Voice and screen sharing", style = MaterialTheme.typography.headlineSmall)
                            Text("Android asks for microphone access and a separate screen-sharing approval for each capture session. Freefall respects protected windows and hides password fields before a frame is sent.", style = MaterialTheme.typography.bodyMedium)
                            FreefallOnboardingNote("Screen sharing", if (captureActive) "Active for this session" else "Not started · Android will ask when you begin", if (captureActive) FreefallColors.Landed else FreefallColors.Hold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onRequestMic,
                                    colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Microphone") }
                                OutlinedButton(onClick = onRequestProjection, modifier = Modifier.weight(1f)) { Text("Share screen") }
                            }
                        }
                        4 -> {
                            Text("Choose an agent", style = MaterialTheme.typography.headlineSmall)
                            Text("Use the Gemini planner, an OpenAI-compatible endpoint, your own Freefall Brain, or the offline rules. Store your Gemini key in Android's encrypted preference store.", style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                value = apiKeyInput,
                                onValueChange = { apiKeyInput = it },
                                label = { Text(if (vm.hasGeminiKey()) "Replace saved Gemini key" else "Gemini API key") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            Button(
                                onClick = {
                                    if (apiKeyInput.isNotBlank()) {
                                        vm.saveGeminiKey(apiKeyInput)
                                        apiKeyInput = ""
                                        keySaved = true
                                    }
                                },
                                enabled = apiKeyInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy),
                            ) { Text("Save key securely") }
                            if (keySaved) Text("Gemini key is saved on this device.", style = MaterialTheme.typography.labelSmall, color = FreefallColors.Landed)
                        }
                        5 -> {
                            Text("Ready when you are", style = MaterialTheme.typography.headlineSmall)
                            Text("Risky actions pause for your confirmation. You can stop a task at any time with the Canopy Drop, the Stop control, or the device's Volume Down panic shortcut.", style = MaterialTheme.typography.bodyMedium)
                            FreefallOnboardingNote("Private mode", "Prevents cloud screenshot transmission and confines interface reads to the selected app.", FreefallColors.Sky)
                            FreefallOnboardingNote("Your control", "Start with Dry-run. Switch to Drive only when you are ready and understand what it can do.", FreefallColors.Hold)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onFinished) { Text("Skip setup", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.weight(1f))
                if (step > 0) {
                    OutlinedButton(onClick = { step -= 1 }) { Text("Back") }
                }
                Button(
                    onClick = { if (step < 5) step += 1 else onFinished() },
                    colors = ButtonDefaults.buttonColors(containerColor = FreefallColors.Canopy),
                ) { Text(if (step < 5) "Continue" else "Open Freefall") }
            }
        }
    }
}

@Composable
private fun FreefallOnboardingNote(title: String, detail: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(8.dp).background(accent, RoundedCornerShape(6.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

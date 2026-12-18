package ai.freefall.android.ui

import ai.freefall.android.core.DeviceCompatibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Freefall Setup (${step + 1} / 6)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Detected device profile: ${vm.oemProfile.label}", color = MaterialTheme.colorScheme.secondary)

        LinearProgressIndicator(
            progress = { (step + 1) / 6f },
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider()

        when (step) {
            0 -> {
                Text("1. Welcome to Freefall for Android", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Freefall combines screen vision, live Accessibility #N control, Voice & TTS, Safety Gate confirmations, and non-touchable Guide ink overlays.")
                Text("Starts in safe dry-run mode by default so you can preview every action before switching to Drive, Background, or Guide.")
            }
            1 -> {
                Text("2. Accessibility & Restricted Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Status: ${if (accessibilityGranted) "Enabled" else "Needs enabling"}",
                    color = if (accessibilityGranted) FreefallColors.Landed else FreefallColors.Hold,
                    fontWeight = FontWeight.Medium,
                )
                vm.oemSteps.forEach { s ->
                    Text("• ${s.title}: ${s.detail}", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { ctx.startActivity(DeviceCompatibility.openAppInfoIntent(ctx)) }) {
                        Text("App Info (Restricted)")
                    }
                    Button(onClick = { ctx.startActivity(DeviceCompatibility.openAccessibilitySettingsIntent()) }) {
                        Text("Accessibility")
                    }
                }
            }
            2 -> {
                Text("3. Overlay & Background Battery", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Overlay Permission: ${if (overlayGranted) "Granted" else "Needs permission"}",
                    color = if (overlayGranted) FreefallColors.Landed else FreefallColors.Hold,
                )
                Text(
                    "Unrestricted Battery: ${if (ignoringBatteryOpt) "Enabled" else "Recommended for Vivo/OEM background service"}",
                    color = if (ignoringBatteryOpt) FreefallColors.Landed else FreefallColors.Hold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { ctx.startActivity(DeviceCompatibility.openOverlayPermissionIntent(ctx)) }) {
                        Text("Allow Overlay")
                    }
                    OutlinedButton(onClick = { ctx.startActivity(DeviceCompatibility.requestIgnoreBatteryOptimizationIntent(ctx)) }) {
                        Text("Disable Battery Opt")
                    }
                }
            }
            3 -> {
                Text("4. Microphone & MediaProjection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Freefall speaks replies aloud, listens via SpeechRecognizer + 24kHz PCM, and blacks out password fields automatically before encoding.")
                Text(
                    "Screen Capture: ${if (captureActive) "Active" else "Not started (Android requires per-session consent)"}",
                    color = if (captureActive) FreefallColors.Landed else MaterialTheme.colorScheme.secondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRequestMic) { Text("Grant Mic + Notif") }
                    OutlinedButton(onClick = onRequestProjection) { Text("Start Screen Share") }
                }
            }
            4 -> {
                Text("5. Connect AI Planner (Encrypted Vault)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Store a Gemini key securely in Android Keystore, or configure OpenAI-Compatible / Brain WebSocket / Offline rules inside Control Deck.")
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Gemini API Key (EncryptedSharedPreferences)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Button(onClick = {
                    if (apiKeyInput.isNotBlank()) {
                        vm.saveGeminiKey(apiKeyInput)
                        apiKeyInput = ""
                        keySaved = true
                    }
                }) {
                    Text(if (keySaved) "Gemini Key Saved in Keystore" else "Save Key")
                }
            }
            5 -> {
                Text("6. Safety Gate & Kill Switch Ready", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Send, Delete, Pay/UPI, Credentials, and Close/Quit always trigger a 60s confirmation banner on both Control Deck and Canopy Drop.")
                Text("Private Mode never transmits screenshots to cloud planners and confines reads to your selected app package. Press Volume Down twice anytime for Panic Stop.")
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onFinished) { Text("Skip Setup") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step > 0) {
                    OutlinedButton(onClick = { step -= 1 }) { Text("Back") }
                }
                Button(onClick = {
                    if (step < 5) step += 1 else onFinished()
                }) {
                    Text(if (step < 5) "Next" else "Open Control Deck")
                }
            }
        }
    }
}

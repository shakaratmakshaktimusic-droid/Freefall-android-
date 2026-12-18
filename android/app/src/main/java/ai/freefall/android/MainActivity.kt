package ai.freefall.android

import ai.freefall.android.accessibility.FreefallAccessibilityService
import ai.freefall.android.capture.ScreenCaptureService
import ai.freefall.android.core.DeviceCompatibility
import ai.freefall.android.core.KillSwitch
import ai.freefall.android.overlay.FloatingCompanionService
import ai.freefall.android.ui.ControlDeckScreen
import ai.freefall.android.ui.FreefallTheme
import ai.freefall.android.ui.FreefallViewModel
import ai.freefall.android.ui.OnboardingScreen
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

class MainActivity : ComponentActivity() {
    private val vm: FreefallViewModel by viewModels()

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (KillSwitch.onHardwareCancelKey()) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FreefallTheme {
                val onboardingDone by vm.onboardingDone.collectAsState()
                val a11yGranted by FreefallAccessibilityService.isConnected.collectAsState()
                val captureActive by ScreenCaptureService.isActive.collectAsState()
                val overlayActive by FloatingCompanionService.overlayActive.collectAsState()

                var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(this)) }
                var ignoringBatteryOpt by remember { mutableStateOf(DeviceCompatibility.isIgnoringBatteryOptimizations(this)) }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            overlayGranted = Settings.canDrawOverlays(this@MainActivity)
                            ignoringBatteryOpt = DeviceCompatibility.isIgnoringBatteryOptimizations(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { }

                val projectionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                        val svcIntent = Intent(this, ScreenCaptureService::class.java).apply {
                            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
                            if (vm.privateMode.value && vm.privateTargetPackage.value.isNotBlank()) {
                                putExtra(ScreenCaptureService.EXTRA_PRIVATE_PACKAGE, vm.privateTargetPackage.value)
                            }
                        }
                        startForegroundService(svcIntent)
                    }
                }

                val requestPermissionsAction = {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }.toTypedArray()
                    micLauncher.launch(perms)
                }

                val requestProjectionAction: () -> Unit = {
                    val mgr = getSystemService(MediaProjectionManager::class.java)
                    if (mgr != null) {
                        projectionLauncher.launch(mgr.createScreenCaptureIntent())
                    }
                }

                val startOverlayAction: () -> Unit = {
                    if (overlayActive) {
                        stopService(Intent(this, FloatingCompanionService::class.java))
                    } else if (Settings.canDrawOverlays(this)) {
                        startForegroundService(Intent(this, FloatingCompanionService::class.java))
                    } else {
                        startActivity(DeviceCompatibility.openOverlayPermissionIntent(this))
                    }
                    Unit
                }

                Surface {
                    if (!onboardingDone) {
                        OnboardingScreen(
                            vm = vm,
                            overlayGranted = overlayGranted,
                            accessibilityGranted = a11yGranted,
                            ignoringBatteryOpt = ignoringBatteryOpt,
                            captureActive = captureActive,
                            onRequestMic = requestPermissionsAction,
                            onRequestProjection = requestProjectionAction,
                            onFinished = { vm.completeOnboarding() },
                        )
                    } else {
                        ControlDeckScreen(
                            vm = vm,
                            accessibilityGranted = a11yGranted,
                            overlayGranted = overlayGranted,
                            captureActive = captureActive,
                            ignoringBatteryOpt = ignoringBatteryOpt,
                            onStartOverlayService = startOverlayAction,
                            onRequestProjection = requestProjectionAction,
                            onRequestMic = requestPermissionsAction,
                        )
                    }
                }
            }
        }
    }
}

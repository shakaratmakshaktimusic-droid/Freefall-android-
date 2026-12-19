package com.freefall.mobile

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.freefall.mobile.capture.ScreenCaptureService
import com.freefall.mobile.ui.FreefallApp
import com.freefall.mobile.ui.FreefallViewModel

class MainActivity : ComponentActivity() {
    private val vm: FreefallViewModel by viewModels()
    private var recognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = android.graphics.Color.rgb(19, 20, 25)
        window.navigationBarColor = android.graphics.Color.rgb(19, 20, 25)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0

        setContent {
            val state by vm.state.collectAsState()
            val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) startVoiceCapture()
                else vm.showError("Microphone permission was not granted. Freefall can still be used by typing a task.")
            }
            val shareLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                    runCatching { ScreenCaptureService.start(this, result.resultCode, result.data!!) }
                        .onFailure { vm.showError("Could not start screen sharing: " + (it.message ?: "Android refused the session.")) }
                } else {
                    vm.refreshPermissions(hasMicrophonePermission())
                }
            }

            vm.refreshPermissions(hasMicrophonePermission())

            FreefallApp(
                vm = vm,
                onRequestTalk = {
                    if (state.companion.name == "LISTENING") stopVoiceCapture()
                    else if (hasMicrophonePermission()) startVoiceCapture()
                    else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onStopTalk = ::stopVoiceCapture,
                onRequestScreenShare = {
                    val manager = getSystemService(MediaProjectionManager::class.java)
                    if (manager == null) vm.showError("Android screen sharing is unavailable on this device.")
                    else shareLauncher.launch(manager.createScreenCaptureIntent())
                },
                onOpenAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onMicGranted = ::startVoiceCapture,
                onMicRevoked = ::stopVoiceCapture
            )
        }
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startVoiceCapture() {
        if (!hasMicrophonePermission()) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            vm.showError("Speech recognition is not available on this Android device. You can still type your request.")
            return
        }
        stopVoiceCapture()
        val speech = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = speech
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { vm.setListening(true) }
            override fun onBeginningOfSpeech() { vm.setListening(true) }
            override fun onRmsChanged(rmsdB: Float) { }
            override fun onBufferReceived(buffer: ByteArray?) { }
            override fun onEndOfSpeech() { vm.setListening(false) }
            override fun onError(error: Int) {
                vm.setListening(false)
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    vm.showError("Speech recognition stopped (code " + error + "). Check the microphone permission or try typing.")
                }
                stopVoiceCapture()
            }
            override fun onResults(results: Bundle?) {
                vm.setListening(false)
                val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                stopVoiceCapture()
                if (words.isNotBlank()) vm.submit(words)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!partial.isNullOrBlank()) vm.setPrompt(partial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) { }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        vm.setListening(true)
        speech.startListening(intent)
    }

    private fun stopVoiceCapture() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        vm.setListening(false)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions(hasMicrophonePermission())
    }

    override fun onStop() {
        stopVoiceCapture()
        super.onStop()
    }

    override fun onDestroy() {
        stopVoiceCapture()
        super.onDestroy()
    }
}

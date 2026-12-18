package ai.freefall.android.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.sqrt

enum class VoiceStatus {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    PERMISSION_MISSING,
    UNAVAILABLE,
    ERROR,
}

/**
 * Full Android VoiceEngine connecting:
 * - SpeechRecognizer (partial & final transcripts + stop-word detection)
 * - 24kHz PCM16 AudioRecord + RMS energy VAD for Brain audio streaming
 * - TextToSpeech with barge-in cancellation
 * - Permission and Android 14/15 background mic checks
 */
class VoiceEngine(private val context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var audioRecord: AudioRecord? = null

    private val _status = MutableStateFlow(VoiceStatus.IDLE)
    val status: StateFlow<VoiceStatus> = _status.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private val _finalTranscripts = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val finalTranscripts: SharedFlow<String> = _finalTranscripts.asSharedFlow()

    private val _stopCommands = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val stopCommands: SharedFlow<Unit> = _stopCommands.asSharedFlow()

    init {
        tts = TextToSpeech(appContext) { initStatus ->
            if (initStatus == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                ttsReady = true
            }
        }
    }

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun isSpeechRecognitionSupported(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext)

    fun isOnDeviceSpeechRecognitionAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

    fun startListening(requireOnDevice: Boolean = false) {
        if (!hasRecordPermission()) {
            _status.value = VoiceStatus.PERMISSION_MISSING
            _voiceError.value = "Microphone permission is required for voice commands."
            return
        }
        if (requireOnDevice && !isOnDeviceSpeechRecognitionAvailable()) {
            _status.value = VoiceStatus.UNAVAILABLE
            _voiceError.value = "Private Mode requires Android on-device speech recognition on this device. Type the request instead."
            return
        }
        if (!isSpeechRecognitionSupported()) {
            _status.value = VoiceStatus.UNAVAILABLE
            _voiceError.value = "System SpeechRecognizer is not available on this device."
            return
        }

        stopSpeaking()
        _voiceError.value = null
        _partialTranscript.value = ""

        mainHandler.post {
            runCatching {
                speechRecognizer?.destroy()
                val sr = if (isOnDeviceSpeechRecognitionAvailable()) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(appContext)
                }
                speechRecognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _status.value = VoiceStatus.LISTENING
                    }

                    override fun onBeginningOfSpeech() {
                        _status.value = VoiceStatus.LISTENING
                    }

                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        _status.value = VoiceStatus.PROCESSING
                    }

                    override fun onError(error: Int) {
                        val msg = mapRecognizerError(error)
                        _voiceError.value = msg
                        _status.value = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            VoiceStatus.PERMISSION_MISSING
                        } else {
                            VoiceStatus.ERROR
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull().orEmpty().trim()
                        if (text.isNotEmpty()) {
                            _partialTranscript.value = text
                            if (isStopUtterance(text)) {
                                _stopCommands.tryEmit(Unit)
                                cancelListening()
                            }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = cleanUtterance(matches?.firstOrNull().orEmpty())
                        _partialTranscript.value = ""
                        _status.value = VoiceStatus.IDLE
                        if (text.isNotEmpty()) {
                            if (isStopUtterance(text)) {
                                _stopCommands.tryEmit(Unit)
                            } else {
                                _finalTranscripts.tryEmit(text)
                            }
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                sr.startListening(intent)
            }.onFailure { err ->
                _voiceError.value = err.message ?: "Failed to start SpeechRecognizer"
                _status.value = VoiceStatus.ERROR
            }
        }
    }

    fun cancelListening() {
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
        }
        _partialTranscript.value = ""
        if (_status.value == VoiceStatus.LISTENING || _status.value == VoiceStatus.PROCESSING) {
            _status.value = VoiceStatus.IDLE
        }
    }

    fun speak(text: String, rate: Float = 1.0f) {
        if (!ttsReady || text.isBlank()) return
        _status.value = VoiceStatus.SPEAKING
        tts?.setSpeechRate(rate.coerceIn(0.6f, 1.8f))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "freefall_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        tts?.stop()
        if (_status.value == VoiceStatus.SPEAKING) {
            _status.value = VoiceStatus.IDLE
        }
    }

    @SuppressLint("MissingPermission")
    fun startPcm24kStream(onFrame: (ByteArray, Double) -> Unit): Boolean {
        if (!hasRecordPermission()) {
            _status.value = VoiceStatus.PERMISSION_MISSING
            return false
        }
        val sampleRate = 24000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1920)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) return false
        audioRecord = recorder
        recorder.startRecording()
        _status.value = VoiceStatus.LISTENING

        Thread {
            val shorts = ShortArray(960) // 40ms @ 24kHz
            while (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val read = recorder.read(shorts, 0, shorts.size)
                if (read > 0) {
                    val rms = computeRms(shorts, read)
                    val bytes = ByteArray(read * 2)
                    for (i in 0 until read) {
                        bytes[i * 2] = (shorts[i].toInt() and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((shorts[i].toInt() shr 8) and 0xFF).toByte()
                    }
                    onFrame(bytes, rms)
                }
            }
        }.start()
        return true
    }

    fun stopPcm24kStream() {
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        if (_status.value == VoiceStatus.LISTENING) _status.value = VoiceStatus.IDLE
    }

    fun release() {
        cancelListening()
        stopPcm24kStream()
        tts?.shutdown()
    }

    companion object {
        private val stopWords = setOf("stop", "cancel", "never mind", "nevermind", "abort", "halt", "freefall stop")

        fun isStopUtterance(raw: String): Boolean {
            val clean = raw.trim().lowercase().trimEnd('.', '!', '?')
            return clean in stopWords
        }

        fun cleanUtterance(raw: String): String =
            raw.trim().replace(Regex("\\s+"), " ")

        fun computeRms(pcm16: ShortArray, length: Int): Double {
            if (length <= 0) return 0.0
            var sum = 0.0
            for (i in 0 until length) {
                val s = pcm16[i].toDouble()
                sum += s * s
            }
            return sqrt(sum / length)
        }

        private fun mapRecognizerError(code: Int): String = when (code) {
            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
            SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer cancelled."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission missing."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network error."
            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch speech—try again or type."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy."
            SpeechRecognizer.ERROR_SERVER -> "Speech recognition service unavailable."
            else -> "Speech recognition failed ($code)."
        }
    }
}

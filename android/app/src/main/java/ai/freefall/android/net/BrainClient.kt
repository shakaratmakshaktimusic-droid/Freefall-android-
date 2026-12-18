package ai.freefall.android.net

import ai.freefall.android.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class BrainConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR,
}

sealed interface BrainServerEvent {
    data class SessionCreated(val sessionId: String, val supportsRoutines: Boolean, val ownerNonce: String?) : BrainServerEvent
    data class Commands(val taskId: String?, val lines: List<String>) : BrainServerEvent
    data class ConfirmRequest(val id: String, val reason: String, val command: String, val timeoutSec: Int) : BrainServerEvent
    data class InkDraw(val lines: List<String>) : BrainServerEvent
    data class Say(val text: String) : BrainServerEvent
    data class TaskUpdated(val id: String, val status: String, val summary: String?) : BrainServerEvent
    data class ClockReportEvent(val line: String) : BrainServerEvent
    data class AxQuery(val tableId: String?) : BrainServerEvent
    data class ProtocolError(val code: String, val message: String) : BrainServerEvent
}

/**
 * Full Freefall Protocol v1 WebSocket client (`ws://<host>:8765/v1/session`).
 * Mirrors protocol/freefall-protocol.v1.json:
 * - Handshake (`session.create` with `platform`, `capabilities`, HMAC-SHA256 `owner_proof`)
 * - 13-byte Big-Endian binary frames (`BinaryCodec.encodeFrame`)
 * - Exponential backoff reconnect & clean teardown
 */
class BrainClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
) {
    private var ws: WebSocket? = null
    private val seq = AtomicInteger(0)
    private var sessionId: String? = null
    private var lastUrl: String = ""
    private var lastToken: String = ""
    private var lastMode: FreefallMode = FreefallMode.DRY_RUN
    private var shouldReconnect = false
    private var reconnectAttempt = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var reconnectJob: Job? = null

    private val _connectionState = MutableStateFlow(BrainConnectionState.DISCONNECTED)
    val connectionState: StateFlow<BrainConnectionState> = _connectionState.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _events = MutableSharedFlow<BrainServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<BrainServerEvent> = _events.asSharedFlow()

    fun connect(url: String, ownerToken: String = "", mode: FreefallMode = FreefallMode.DRY_RUN) {
        shouldReconnect = true
        lastUrl = url.trim()
        lastToken = ownerToken
        lastMode = mode
        reconnectAttempt = 0
        openSocket()
    }

    private fun openSocket() {
        ws?.close(1000, "Reconnecting")
        ws = null
        if (lastUrl.isBlank()) {
            _connectionState.value = BrainConnectionState.ERROR
            _lastError.value = "Brain WebSocket URL is empty."
            return
        }
        _connectionState.value = if (reconnectAttempt == 0) BrainConnectionState.CONNECTING else BrainConnectionState.RECONNECTING
        _lastError.value = null

        val req = runCatching { Request.Builder().url(lastUrl).build() }.getOrElse { err ->
            _connectionState.value = BrainConnectionState.ERROR
            _lastError.value = Redact.scrub(err.message ?: "Invalid WebSocket URL")
            return
        }

        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
                _connected.value = true
                _connectionState.value = BrainConnectionState.CONNECTED
                sendSessionCreate(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerText(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // Brain primarily sends JSON text envelopes; ignore binary echoes safely
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _connected.value = false
                sessionId = null
                if (shouldReconnect && code != 1000) scheduleReconnect()
                else _connectionState.value = BrainConnectionState.DISCONNECTED
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _connected.value = false
                sessionId = null
                _lastError.value = Redact.scrub(t.message ?: "WebSocket connection failed")
                if (shouldReconnect) scheduleReconnect()
                else _connectionState.value = BrainConnectionState.ERROR
            }
        })
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        if (!shouldReconnect) return
        val attempt = (++reconnectAttempt).coerceAtMost(6)
        val delayMs = (500L shl attempt).coerceAtMost(30_000L)
        _connectionState.value = BrainConnectionState.RECONNECTING
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldReconnect) openSocket()
        }
    }

    private fun sendSessionCreate(socket: WebSocket) {
        val caps = JSONArray(listOf("ax", "draw", "routines", "confirm", "audio"))
        val data = JSONObject().apply {
            put("platform", "android")
            put("mode", lastMode.wire)
            put("capabilities", caps)
            if (lastToken.isNotBlank()) {
                put("owner_proof", BinaryCodec.signOwnerProof(lastToken, "android_v1"))
            }
        }
        val env = JSONObject().apply {
            put("type", "session.create")
            put("ts", System.currentTimeMillis() / 1000.0)
            put("data", data)
        }
        socket.send(env.toString())
    }

    private fun handleServerText(raw: String) {
        val env = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val type = env.optString("type")
        val data = env.optJSONObject("data") ?: JSONObject()

        when (type) {
            "session.created" -> {
                sessionId = env.optString("session").ifBlank { data.optString("session_id") }
                _events.tryEmit(
                    BrainServerEvent.SessionCreated(
                        sessionId = sessionId.orEmpty(),
                        supportsRoutines = data.optBoolean("routines", true),
                        ownerNonce = data.optString("owner_nonce").ifBlank { null },
                    )
                )
            }
            "computer.commands" -> {
                val arr = data.optJSONArray("lines") ?: data.optJSONArray("commands") ?: JSONArray()
                val lines = (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf(String::isNotBlank) }
                _events.tryEmit(BrainServerEvent.Commands(data.optString("task_id").ifBlank { null }, lines))
            }
            "confirm.request" -> {
                _events.tryEmit(
                    BrainServerEvent.ConfirmRequest(
                        id = data.optString("id"),
                        reason = data.optString("reason", "Confirm action"),
                        command = data.optString("command"),
                        timeoutSec = data.optInt("timeout_s", 60),
                    )
                )
            }
            "ink.draw" -> {
                val arr = data.optJSONArray("lines") ?: JSONArray()
                val lines = (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf(String::isNotBlank) }
                _events.tryEmit(BrainServerEvent.InkDraw(lines))
            }
            "say" -> {
                data.optString("text").takeIf { it.isNotBlank() }?.let { _events.tryEmit(BrainServerEvent.Say(it)) }
            }
            "task.updated" -> {
                _events.tryEmit(
                    BrainServerEvent.TaskUpdated(
                        id = data.optString("id"),
                        status = data.optString("status"),
                        summary = data.optString("summary").ifBlank { null },
                    )
                )
            }
            "clock.report" -> {
                _events.tryEmit(BrainServerEvent.ClockReportEvent(data.toString()))
            }
            "ax.query" -> {
                _events.tryEmit(BrainServerEvent.AxQuery(data.optString("table").ifBlank { null }))
            }
            "error" -> {
                _events.tryEmit(
                    BrainServerEvent.ProtocolError(
                        code = data.optString("code", "brain_error"),
                        message = Redact.scrub(data.optString("message", "Unknown Brain error")),
                    )
                )
            }
        }
    }

    fun sendEnvelope(type: String, data: JSONObject) {
        val env = JSONObject().apply {
            put("type", type)
            sessionId?.let { put("session", it) }
            put("ts", System.currentTimeMillis() / 1000.0)
            put("data", data)
        }
        ws?.send(env.toString())
    }

    fun sendTextPrompt(text: String, routineOnly: Boolean = false) {
        sendEnvelope(
            "input.text.append",
            JSONObject().apply {
                put("text", text)
                if (routineOnly) put("routine_only", true)
            }
        )
    }

    fun sendClientState(mode: FreefallMode, frontmostApp: String?, privateMode: Boolean) {
        sendEnvelope(
            "client.state",
            JSONObject().apply {
                put("mode", mode.wire)
                put("frontmost_app", if (privateMode && frontmostApp == null) JSONObject.NULL else (frontmostApp ?: JSONObject.NULL))
                put("private", privateMode)
            }
        )
    }

    fun sendAxElements(snapshot: ElementTableSnapshot) {
        val arr = JSONArray()
        snapshot.elements.forEach { el ->
            arr.put(JSONObject().apply {
                put("n", el.id)
                put("role", el.role)
                put("title", el.label)
                put("x", el.bounds.getOrElse(0) { 0 })
                put("y", el.bounds.getOrElse(1) { 0 })
                put("w", el.bounds.getOrElse(2) { 1 })
                put("h", el.bounds.getOrElse(3) { 1 })
                if (!el.secure && el.value != null) put("value", el.value)
                put("enabled", el.enabled)
            })
        }
        sendEnvelope(
            "ax.elements",
            JSONObject().apply {
                put("table", snapshot.tableId)
                put("frame_seq", snapshot.frameSeq)
                put("frame", JSONArray(listOf(snapshot.width, snapshot.height)))
                put("elements", arr)
                if (snapshot.truncated) put("truncated", true)
            }
        )
    }

    fun sendConfirmReply(id: String, allow: Boolean) {
        sendEnvelope(
            "confirm.reply",
            JSONObject().apply {
                put("id", id)
                put("allow", allow)
            }
        )
    }

    fun sendInputNack(scopeName: String = "escape") {
        sendEnvelope("computer.input.nack", JSONObject().put("scope", scopeName))
    }

    fun sendCommandResults(results: List<Pair<String, String>>) {
        val arr = JSONArray()
        results.forEach { (cmd, status) ->
            arr.put(JSONObject().apply {
                put("command", cmd)
                put("status", status)
            })
        }
        sendEnvelope("computer.command.results", JSONObject().put("results", arr))
    }

    fun sendMediaFrame(kind: Byte, width: Int, height: Int, payload: ByteArray, privateMode: Boolean): Int? {
        if (privateMode && kind == BinaryCodec.KIND_IMAGE && !PrivacyPolicy.canTransmitScreenshotToCloud(true)) {
            return null // Respect Private Mode screenshot restriction when routing through external brains
        }
        val frameSeq = seq.incrementAndGet()
        sendEnvelope(
            "media.frame.meta",
            JSONObject().apply {
                put("seq", frameSeq)
                put("width", width)
                put("height", height)
                put("format", if (kind == BinaryCodec.KIND_IMAGE) "jpeg" else "pcm16")
            }
        )
        val packet = BinaryCodec.encodeFrame(kind, System.currentTimeMillis() / 1000.0, frameSeq, payload)
        ws?.send(packet.toByteString())
        return frameSeq
    }

    fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        ws?.close(1000, "Client closing")
        ws = null
        sessionId = null
        _connected.value = false
        _connectionState.value = BrainConnectionState.DISCONNECTED
    }

    fun release() {
        disconnect()
        scope.cancel()
    }
}

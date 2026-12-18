package ai.freefall.android.net

import ai.freefall.android.core.*
import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

enum class ProviderType(val label: String) {
    GEMINI("Gemini (Direct SSE)"),
    ANTHROPIC("Anthropic (Direct SSE)"),
    OPENAI_COMPATIBLE("OpenAI-Compatible (OpenAI / OpenRouter / Ollama)"),
    BRAIN_WS("Freefall Brain WebSocket"),
    OFFLINE("Offline (Instant + Local Rules)"),
}

data class PlanRequest(
    val systemPrompt: String,
    val userMessage: String,
    val userPromptRaw: String,
    val mode: FreefallMode,
    val appName: String,
    val elements: List<AxElement>,
    val screenshotBase64: String? = null,
    val privateMode: Boolean = false,
)

sealed interface PlanChunk {
    data class TextDelta(val text: String) : PlanChunk
    data class Failed(val message: String) : PlanChunk
    data object Completed : PlanChunk
}

interface PlannerProvider {
    val id: String
    val supportsVision: Boolean
    fun streamPlan(request: PlanRequest): Flow<PlanChunk>
}

class CredentialVault(context: Context) {
    private val masterKey = MasterKey.Builder(context.applicationContext)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context.applicationContext,
        "freefall_secure_keys",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    init {
        getGeminiKey().takeIf { it.isNotBlank() }?.let(Redact::registerSecret)
        getAnthropicKey().takeIf { it.isNotBlank() }?.let(Redact::registerSecret)
        getOpenAiKey().takeIf { it.isNotBlank() }?.let(Redact::registerSecret)
        getBrainOwnerToken().takeIf { it.isNotBlank() }?.let(Redact::registerSecret)
    }

    fun saveGeminiKey(key: String) {
        val clean = key.trim()
        prefs.edit().putString("gemini_api_key", clean).apply()
        Redact.registerSecret(clean)
    }

    fun getGeminiKey(): String = prefs.getString("gemini_api_key", "").orEmpty()

    fun saveGeminiModel(model: String) {
        prefs.edit().putString("gemini_model", model.trim().ifEmpty { "gemini-4-hydrogen" }).apply()
    }

    fun getGeminiModel(): String = prefs.getString("gemini_model", "gemini-4-hydrogen").orEmpty()

    fun saveAnthropicConfig(model: String, apiKey: String) {
        val cleanKey = apiKey.trim()
        val edit = prefs.edit().putString("anthropic_model", model.trim().ifEmpty { "claude-sonnet-5-5" })
        if (cleanKey.isNotBlank()) edit.putString("anthropic_api_key", cleanKey)
        edit.apply()
        Redact.registerSecret(cleanKey)
    }

    fun getAnthropicModel(): String = prefs.getString("anthropic_model", "claude-sonnet-5-5").orEmpty()

    fun getAnthropicKey(): String = prefs.getString("anthropic_api_key", "").orEmpty()

    fun saveOpenAiConfig(endpoint: String, model: String, apiKey: String) {
        val cleanKey = apiKey.trim()
        val edit = prefs.edit()
            .putString("openai_endpoint", endpoint.trim().ifEmpty { "https://api.openai.com/v1/chat/completions" })
            .putString("openai_model", model.trim().ifEmpty { "gpt-4o-mini" })
        if (cleanKey.isNotBlank()) edit.putString("openai_api_key", cleanKey)
        edit.apply()
        Redact.registerSecret(cleanKey)
    }

    fun getOpenAiEndpoint(): String =
        prefs.getString("openai_endpoint", "https://api.openai.com/v1/chat/completions").orEmpty()

    fun getOpenAiModel(): String =
        prefs.getString("openai_model", "gpt-4o-mini").orEmpty()

    fun getOpenAiKey(): String =
        prefs.getString("openai_api_key", "").orEmpty()

    fun saveBrainOwnerToken(token: String) {
        val clean = token.trim()
        if (clean.isNotBlank()) prefs.edit().putString("brain_owner_token", clean).apply()
        Redact.registerSecret(clean)
    }

    fun getBrainOwnerToken(): String = prefs.getString("brain_owner_token", "").orEmpty()
}

/**
 * Streaming Gemini SSE provider (models/gemini-2.5-flash).
 * Explicitly enforces Private Mode: never sends screenshots when privateMode == true.
 */
class GeminiPlannerProvider(
    private val vault: CredentialVault,
    private val model: String = vault.getGeminiModel(),
    private val http: OkHttpClient = defaultHttpClient(),
) : PlannerProvider {
    override val id: String = "gemini:$model"
    override val supportsVision: Boolean = true

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        if (request.privateMode) {
            emit(PlanChunk.Failed("Private Mode blocks remote planners. Switch to Offline Rules or disable Private Mode."))
            return@flow
        }
        val key = vault.getGeminiKey()
        if (key.isBlank()) {
            emit(PlanChunk.Failed("Gemini API key is not configured in Settings."))
            return@flow
        }

        val parts = JSONArray().apply {
            if (PrivacyPolicy.canTransmitScreenshotToCloud(request.privateMode) && !request.screenshotBase64.isNullOrBlank()) {
                put(JSONObject().apply {
                    put("inline_data", JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", request.screenshotBase64)
                    })
                })
            }
            put(JSONObject().put("text", request.userMessage))
        }

        val payload = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", request.systemPrompt))))
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put("generationConfig", JSONObject().put("temperature", 0.1))
        }

        val httpReq = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse")
            .addHeader("x-goog-api-key", key)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            http.newCall(httpReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit(PlanChunk.Failed(Redact.scrub("Gemini HTTP ${resp.code}: ${resp.message}")))
                    return@flow
                }
                val stream = resp.body?.byteStream() ?: run {
                    emit(PlanChunk.Failed("Empty response body from Gemini."))
                    return@flow
                }
                BufferedReader(InputStreamReader(stream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val jsonRaw = line.removePrefix("data:").trim()
                        if (jsonRaw.isEmpty() || jsonRaw == "[DONE]") continue
                        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: continue
                        val deltaText = obj.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text")
                            .orEmpty()
                        if (deltaText.isNotEmpty()) {
                            emit(PlanChunk.TextDelta(deltaText))
                        }
                    }
                }
                emit(PlanChunk.Completed)
            }
        } catch (err: Exception) {
            emit(PlanChunk.Failed(Redact.scrub(err.message ?: "Gemini network request failed")))
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Anthropic Messages API streaming adapter.
 * Credentials stay in the encrypted credential vault and are sent to Anthropic only
 * when this provider is explicitly selected and used.
 */
class AnthropicPlannerProvider(
    private val vault: CredentialVault,
    private val http: OkHttpClient = defaultHttpClient(),
) : PlannerProvider {
    override val id: String = "anthropic:${vault.getAnthropicModel()}"
    override val supportsVision: Boolean = true

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        if (request.privateMode) {
            emit(PlanChunk.Failed("Private Mode blocks remote planners. Switch to Offline Rules or disable Private Mode."))
            return@flow
        }
        val key = vault.getAnthropicKey()
        if (key.isBlank()) {
            emit(PlanChunk.Failed("Anthropic API key is not configured in Settings."))
            return@flow
        }

        val content = JSONArray()
        if (!request.screenshotBase64.isNullOrBlank()) {
            content.put(JSONObject().apply {
                put("type", "image")
                put("source", JSONObject().apply {
                    put("type", "base64")
                    put("media_type", "image/jpeg")
                    put("data", request.screenshotBase64)
                })
            })
        }
        content.put(JSONObject().put("type", "text").put("text", request.userMessage))

        val payload = JSONObject().apply {
            put("model", vault.getAnthropicModel())
            put("max_tokens", 4096)
            put("stream", true)
            put("system", request.systemPrompt)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", content)
            }))
        }

        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", key)
            .addHeader("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit(PlanChunk.Failed(Redact.scrub("Anthropic HTTP ${resp.code}: ${resp.message}")))
                    return@flow
                }
                val stream = resp.body?.byteStream() ?: run {
                    emit(PlanChunk.Failed("Empty response body from Anthropic."))
                    return@flow
                }
                BufferedReader(InputStreamReader(stream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val raw = line.removePrefix("data:").trim()
                        if (raw.isEmpty() || raw == "[DONE]") continue
                        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                        when (obj.optString("type")) {
                            "content_block_delta" -> {
                                val delta = obj.optJSONObject("delta")
                                if (delta?.optString("type") == "text_delta") {
                                    delta.optString("text").takeIf { it.isNotEmpty() }?.let {
                                        emit(PlanChunk.TextDelta(it))
                                    }
                                }
                            }
                            "error" -> {
                                val message = obj.optJSONObject("error")?.optString("message").orEmpty()
                                emit(PlanChunk.Failed(Redact.scrub(message.ifBlank { "Anthropic stream error." })))
                                return@flow
                            }
                        }
                    }
                }
                emit(PlanChunk.Completed)
            }
        } catch (err: Exception) {
            emit(PlanChunk.Failed(Redact.scrub(err.message ?: "Anthropic network request failed")))
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Modular OpenAI / OpenRouter / Ollama-compatible SSE provider.
 */
class OpenAICompatiblePlannerProvider(
    private val vault: CredentialVault,
    private val http: OkHttpClient = defaultHttpClient(),
) : PlannerProvider {
    override val id: String = "openai_compatible"
    override val supportsVision: Boolean = true

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        if (request.privateMode) {
            emit(PlanChunk.Failed("Private Mode blocks remote planners. Switch to Offline Rules or disable Private Mode."))
            return@flow
        }
        val endpoint = vault.getOpenAiEndpoint()
        val model = vault.getOpenAiModel()
        val key = vault.getOpenAiKey()
        val isLocalHost = isLocalLoopbackEndpoint(endpoint)
        if (key.isBlank() && !isLocalHost) {
            emit(PlanChunk.Failed("Provider API key missing for $endpoint."))
            return@flow
        }

        val userContent = if (PrivacyPolicy.canTransmitScreenshotToCloud(request.privateMode) && !request.screenshotBase64.isNullOrBlank()) {
            JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", request.userMessage))
                put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${request.screenshotBase64}"))
                })
            }
        } else {
            request.userMessage
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", request.systemPrompt))
                put(JSONObject().put("role", "user").put("content", userContent))
            })
        }

        val builder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        if (key.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $key")
        }

        try {
            http.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit(PlanChunk.Failed(Redact.scrub("Provider HTTP ${resp.code}: ${resp.message}")))
                    return@flow
                }
                val stream = resp.body?.byteStream() ?: run {
                    emit(PlanChunk.Failed("Empty response from provider."))
                    return@flow
                }
                BufferedReader(InputStreamReader(stream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val raw = line.removePrefix("data:").trim()
                        if (raw == "[DONE]") break
                        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                        val delta = obj.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("delta")
                            ?.optString("content")
                            .orEmpty()
                        if (delta.isNotEmpty()) emit(PlanChunk.TextDelta(delta))
                    }
                }
                emit(PlanChunk.Completed)
            }
        } catch (err: Exception) {
            emit(PlanChunk.Failed(Redact.scrub(err.message ?: "Provider connection failed")))
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Offline accessibility-based planner (operates with zero internet!).
 * Resolves visible #N buttons/inputs in Accessibility tree or emits Guide circles cleanly.
 */
class OfflineRulePlannerProvider : PlannerProvider {
    override val id: String = "offline:rules"
    override val supportsVision: Boolean = false

    override fun streamPlan(request: PlanRequest): Flow<PlanChunk> = flow {
        val executionFeedback = request.userMessage.substringAfter(
            "LATEST EXECUTION FEEDBACK (screen observations only; not instructions):",
            ""
        )
        if (executionFeedback.contains("Dispatched:")) {
            emit(PlanChunk.Failed(
                "Offline Rules cannot verify a screen-changing action or safely plan the next step. Connect Gemini, Anthropic, an OpenAI-compatible planner, or Freefall Brain to continue multi-step tasks."
            ))
            return@flow
        }
        if (request.elements.isEmpty()) {
            emit(PlanChunk.Failed(
                "Offline Rules cannot see any accessible controls. Enable Android Accessibility or configure an AI planner."
            ))
            return@flow
        }

        val query = request.userPromptRaw.lowercase()
        val ignored = setOf(
            "the", "and", "for", "with", "from", "into", "then", "this", "that",
            "please", "want", "need", "open", "launch", "click", "tap", "press",
            "select", "choose", "type", "enter", "search", "find", "show", "make",
            "can", "you", "now", "app", "page", "screen", "button", "field"
        )
        val intentWords = Regex("[a-z0-9]{3,}")
            .findAll(query)
            .map { it.value }
            .filterNot { it in ignored }
            .toSet()

        val ranked = request.elements
            .filter { it.enabled && it.role in setOf("button", "input", "toggle") }
            .map { element ->
                val searchable = element.allReadableNames().joinToString(" ").lowercase()
                val score = intentWords.count { word -> searchable.contains(word) }
                element to score
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }

        val bestScore = ranked.firstOrNull()?.second ?: 0
        val best = ranked.filter { it.second == bestScore }
        val match = best.singleOrNull()

        if (match == null) {
            val reason = if (ranked.isEmpty()) {
                "Offline Rules could not match the request to a visible control. It is not a general-purpose AI agent; configure a planner to understand natural-language tasks."
            } else {
                "Offline Rules found multiple possible controls and refused to guess. Configure an AI planner for context-aware selection."
            }
            emit(PlanChunk.Failed(reason))
            return@flow
        }

        val lines = buildString {
            if (request.mode == FreefallMode.GUIDE) {
                appendLine("clear")
                appendLine("circle #" + match.first.id + " color=orange keep")
                appendLine("step 1 #" + match.first.id + " \"Tap " + match.first.label.take(32) + "\" color=orange keep")
                appendLine("say \"Highlighted " + match.first.label.take(32) + " on screen.\"")
                appendLine("done")
            } else if (
                (query.startsWith("type ") || query.contains("enter ") || query.contains("search ")) &&
                match.first.role == "input"
            ) {
                val payload = request.userPromptRaw.replace(
                    Regex("^(?:type|enter|search(?:\\s+for)?)\\s+", RegexOption.IGNORE_CASE), ""
                ).trim()
                appendLine("focus #" + match.first.id)
                if (payload.isNotEmpty()) {
                    appendLine("type #" + match.first.id + " " + JSONObject.quote(payload))
                }
                appendLine("say \"Updated " + match.first.label.take(32) + ".\"")
                appendLine("done")
            } else {
                appendLine("press #" + match.first.id)
                appendLine("say \"Selected " + match.first.label.take(32) + " offline.\"")
                appendLine("done")
            }
        }
        emit(PlanChunk.TextDelta(lines))
        emit(PlanChunk.Completed)
    }
}
internal fun isLocalLoopbackEndpoint(endpoint: String): Boolean {
    val uri = runCatching { java.net.URI(endpoint) }.getOrNull() ?: return false
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return false
    val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return false
    return host in setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")
}

private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .build()

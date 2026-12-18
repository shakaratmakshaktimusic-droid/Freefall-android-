package ai.freefall.android.core

import java.util.Collections

/**
 * Port of src/freefall/redact.py
 * Scrubs API keys, Authorization headers, signed URL parameters, JWTs,
 * and registered runtime secrets from logs, transcripts, and error messages.
 */
object Redact {
    private const val MARK = "[REDACTED]"
    private val runtimeSecrets = Collections.synchronizedSet(mutableSetOf<String>())

    private val authSchemes = "Bearer|Basic|Token|ApiKey|OAuth|Digest|Negotiate|AWS4-HMAC-SHA256"

    private val patterns: List<Pair<Regex, String>> = listOf(
        // Authorization: Bearer / Basic ...
        Regex("""(\b(?:$authSchemes)\s+)[A-Za-z0-9\-._~+/]+=*""", RegexOption.IGNORE_CASE) to "$1$MARK",
        // Query string secrets and signed URLs
        Regex(
            """([?&;](?:key|api[_-]?key|apikey|access[_-]?token|token|secret|sig|signature|x-amz-signature|x-amz-security-token|x-amz-credential|x-goog-signature|x-goog-credential)=)[^&\s"'<>]+""",
            RegexOption.IGNORE_CASE
        ) to "$1$MARK",
        // Header/JSON secrets
        Regex(
            """((?:x-goog-api-key|x-api-key|api[_-]?key|access[_-]?token|authorization)"?\s*[:=]\s*"?)(?!Bearer\b|Basic\b)[^\s"',;&}]{6,}""",
            RegexOption.IGNORE_CASE
        ) to "$1$MARK",
        // Provider token prefixes
        Regex("""\bsk-[A-Za-z0-9_\-]{8,}""") to MARK,
        Regex("""\bxox[abposr]-[A-Za-z0-9\-]{8,}""") to MARK,
        Regex("""\bvck_[A-Za-z0-9_\-]{16,}""") to MARK,
        Regex("""\bAIza[0-9A-Za-z_\-]{30,}""") to MARK,
        Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}""") to MARK,
    )

    fun registerSecret(secret: String) {
        val trimmed = secret.trim()
        if (trimmed.length >= 6) {
            runtimeSecrets.add(trimmed)
        }
    }

    fun clearRegisteredSecrets() {
        runtimeSecrets.clear()
    }

    fun scrub(text: String): String {
        if (text.isEmpty()) return text
        var out = text
        val sortedSecrets = synchronized(runtimeSecrets) {
            runtimeSecrets.sortedByDescending { it.length }
        }
        for (sec in sortedSecrets) {
            if (out.contains(sec)) {
                out = out.replace(sec, MARK)
            }
        }
        for ((re, repl) in patterns) {
            out = re.replace(out, repl)
        }
        return out
    }
}

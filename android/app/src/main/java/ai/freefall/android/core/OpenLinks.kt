package ai.freefall.android.core

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Port of src/freefall/open_links.py
 * Pure URL & mailto validation for `open` commands without network calls.
 */
object OpenLinks {
    private val schemeRegex = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*:""")
    private val domainRegex = Regex("""^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$""", RegexOption.IGNORE_CASE)
    private val badUrlChars = Regex("""[\s\\"<>]|%(?![0-9a-fA-F]{2})""")
    private val mailtoRecipientRegex = Regex("""^[^@/:,;?&%]+@[\w.-]+$""")

    private val commonTlds = setOf(
        "com", "org", "net", "edu", "gov", "io", "ai", "dev", "app", "co", "me",
        "uk", "us", "ca", "de", "fr", "jp", "in", "au", "eu", "info", "biz", "xyz", "tv", "fm"
    )

    const val REFUSED = "open_scheme_refused: use an HTTP or HTTPS link or a mailto draft"
    const val INVALID = "open_invalid_url: check the address and encode spaces as %20"

    fun hasExplicitScheme(name: String): Boolean = schemeRegex.containsMatchIn(name.trim())

    fun instantLink(rawName: String): String? {
        val name = rawName.trim()
        if (name.isEmpty()) return null
        val host = name.split(Regex("[/#?]"), limit = 2)[0]
        val colonIdx = host.indexOf(':')
        val domain = if (colonIdx >= 0) host.substring(0, colonIdx) else host
        val port = if (colonIdx >= 0) host.substring(colonIdx + 1) else ""

        val lower = domain.lowercase()
        val isPackageOrLocalFile = (
            (lower.startsWith("com.") || lower.startsWith("org.") || lower.startsWith("net.") || lower.startsWith("io.")) &&
                domain.count { it == '.' } >= 2
            ) || lower.endsWith(".apk") || lower.endsWith(".txt") || lower.endsWith(".md") ||
            lower.endsWith(".pdf") || lower.endsWith(".docx") || lower.endsWith(".xlsx") || lower.endsWith(".csv")

        val tld = domain.substringAfterLast('.', "").lowercase()
        if (!isPackageOrLocalFile && tld in commonTlds && domainRegex.matches(domain) && (port.isEmpty() || port.all(Char::isDigit))) {
            return "https://$name"
        }
        if (schemeRegex.containsMatchIn(name)) {
            return name
        }
        return null
    }

    fun linkError(rawName: String): String? {
        val name = rawName.trim()
        if (!schemeRegex.containsMatchIn(name)) return null
        val scheme = name.substringBefore(':').lowercase()
        if (scheme !in setOf("http", "https", "mailto")) return REFUSED
        if (badUrlChars.containsMatchIn(name)) return INVALID
        val decodedPrintable = runCatching {
            URLDecoder.decode(name, StandardCharsets.UTF_8.name())
        }.getOrNull() ?: return INVALID
        if (decodedPrintable.any { it.isISOControl() }) return INVALID

        return runCatching {
            val uri = URI(name)
            if (scheme == "mailto") {
                if (name.substring(7).startsWith("//") || '#' in name) return@runCatching INVALID
                val ssp = uri.schemeSpecificPart.orEmpty()
                val recipient = ssp.substringBefore('?')
                if (!mailtoRecipientRegex.matches(recipient)) return@runCatching INVALID
                val query = uri.rawQuery
                if (!query.isNullOrEmpty()) {
                    val allowed = query.split('&').all { field ->
                        val k = field.substringBefore('=').lowercase()
                        '=' in field && k in setOf("subject", "body")
                    }
                    if (!allowed) return@runCatching INVALID
                }
                null
            } else {
                val host = uri.host
                val rawAuth = uri.rawAuthority.orEmpty()
                if (host.isNullOrBlank() || '@' in rawAuth || '%' in rawAuth || rawAuth.endsWith(':')) {
                    INVALID
                } else {
                    null
                }
            }
        }.getOrElse { INVALID }
    }
}

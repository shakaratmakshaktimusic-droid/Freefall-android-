package ai.freefall.android.core

enum class CommandCategory { ACTION, DRAW, SPEECH, META }

data class ParsedCommand(
    val verb: String,
    val category: CommandCategory,
    val raw: String,
    val args: List<String>,
    val options: Map<String, String> = emptyMap(),
    val elementRef: Int? = null,
    val points: List<Pair<Int, Int>> = emptyList(),
    val text: String? = null,
    val label: String? = null,
)

object CommandParser {
    val drawVerbs = setOf(
        "box", "highlight", "circle", "ellipse", "line", "arrow", "stroke", "point",
        "step", "label", "card", "text", "pen", "marker", "erase", "clear", "answer"
    )
    // Android does not expose a desktop pointer or persistent mouse-button hold/release.
    val actionVerbs = setOf(
        "click", "double", "right", "drag", "swipe", "scroll",
        "type", "press", "focus", "key", "hotkey",
        "open", "close", "quit", "wait", "inspect", "copy"
    )
    val speechAndMetaVerbs = setOf("say", "done", "note")

    private val verbAliases = mapOf(
        "doubleclick" to "double",
        "double_click" to "double",
        "dblclick" to "double",
        "rightclick" to "right",
        "right_click" to "right",
        "mouse_move" to "move",
        "hover" to "move",
        "keypress" to "key",
        "hotkey" to "hotkey",
        "sleep" to "wait",
        "finish" to "done",
        "write" to "type",
        "rect" to "box",
        "rectangle" to "box",
        "oval" to "ellipse",
        "polyline" to "stroke",
        "highlighter" to "marker",
        "badge" to "step",
        "eraser" to "erase",
        "callout" to "card",
    )

    private val asksSecretRegex = Regex(
        """\b(?:enter|type|give|send|share|tell|provide|paste|input|write|re-?enter|confirm|submit|say)\b[^.\n]{0,30}?\b(?:password|passcode|passphrase|pin|otp|verification code|security code|2fa)\b""",
        RegexOption.IGNORE_CASE
    )
    private val mdLinkRegex = Regex("""\[([^\]\n]*)\]\(([^)\n]*)\)""")
    private val autoLinkRegex = Regex("""<([a-zA-Z][a-zA-Z0-9+.-]*:[^>\s]*)>""")

    fun sanitizeOverlayText(raw: String, maxLen: Int): String? {
        if (asksSecretRegex.containsMatchIn(raw)) return null
        var cleaned = mdLinkRegex.replace(raw, "$1")
        cleaned = autoLinkRegex.replace(cleaned, "$1")
        return cleaned.take(maxLen)
    }

    fun tokenize(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quote: Char? = null
        var escape = false
        for (ch in line) {
            if (escape) {
                sb.append(
                    when (ch) {
                        'n' -> '\n'
                        't' -> '\t'
                        else -> ch
                    }
                )
                escape = false
                continue
            }
            if (ch == '\\') {
                escape = true
                continue
            }
            if (quote != null) {
                val closes = ch == quote || (quote == '"' && (ch == '”' || ch == '“'))
                if (closes) quote = null else sb.append(ch)
                continue
            }
            if (ch == '"' || ch == '\'' || ch == '“' || ch == '”') {
                quote = if (ch == '“' || ch == '”') '"' else ch
                continue
            }
            if (ch.isWhitespace() || (quote == null && (ch == ',' || ch == '(' || ch == ')'))) {
                if (sb.isNotEmpty()) {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    fun parse(rawLine: String): ParsedCommand? {
        var clean = rawLine.trim()
            .removePrefix("- ")
            .removePrefix("* ")
            .removePrefix("• ")
            .trim()
            .trim('`')
        if (clean.isEmpty() || clean.startsWith("```") || clean.startsWith("//")) return null

        // Handle optional `ink <draw_verb> ...` prefix
        if (clean.startsWith("ink ", ignoreCase = true)) {
            clean = clean.drop(4).trim()
        }

        val tokens = tokenize(clean)
        if (tokens.isEmpty()) return null
        val rawVerb = tokens[0].lowercase()
        val verb = verbAliases[rawVerb] ?: rawVerb

        // Strict allowlist — refuse unknown/arbitrary verbs
        val isKnown = verb in drawVerbs || verb in actionVerbs || verb in speechAndMetaVerbs
        if (!isKnown) return null

        val options = mutableMapOf<String, String>()
        val args = mutableListOf<String>()

        for (tok in tokens.drop(1)) {
            when {
                tok.startsWith("@") && tok.length in 2..25 && tok.drop(1).all { it.isLetterOrDigit() || it == '_' || it == '-' } -> {
                    options["id"] = tok.drop(1)
                }
                tok == "keep" || tok == "straight" -> options[tok] = "true"
                '=' in tok && tok.substringBefore('=').lowercase() in setOf("color", "width", "speed", "icon", "id") -> {
                    options[tok.substringBefore('=').lowercase()] = tok.substringAfter('=')
                }
                else -> args.add(tok)
            }
        }

        val category = when {
            verb == "say" -> CommandCategory.SPEECH
            verb in drawVerbs || verb == "point" -> CommandCategory.DRAW
            verb in actionVerbs -> CommandCategory.ACTION
            else -> CommandCategory.META
        }

        val elementRef = args.firstOrNull { it.startsWith("#") && it.drop(1).all(Char::isDigit) }
            ?.drop(1)?.toIntOrNull()

        val nums = args.mapNotNull { it.toIntOrNull() }
        val points = mutableListOf<Pair<Int, Int>>()
        var i = if (verb == "step" && nums.size >= 3) 1 else 0
        while (i + 1 < nums.size) {
            points.add(nums[i] to nums[i + 1])
            i += 2
        }

        val textRaw = when (verb) {
            "say", "done", "note" -> args.joinToString(" ")
            "type" -> args.filterNot { it.startsWith("#") && it.drop(1).all(Char::isDigit) }.joinToString(" ").take(2000)
            "label", "card", "text", "answer", "point" -> {
                val joined = args.filterNot { it.toIntOrNull() != null || it.startsWith("#") }.joinToString(" ")
                val cap = if (verb == "answer") 4000 else if (verb == "card") 600 else 120
                sanitizeOverlayText(joined, cap) ?: return null
            }
            else -> null
        }

        val label = if (verb == "step") {
            val rawLabel = args.filterNot { it.toIntOrNull() != null || it.startsWith("#") }.joinToString(" ")
            if (rawLabel.isNotEmpty()) sanitizeOverlayText(rawLabel, 120) else null
        } else {
            null
        }

        return ParsedCommand(
            verb = verb,
            category = category,
            raw = clean,
            args = args,
            options = options,
            elementRef = elementRef,
            points = points,
            text = textRaw,
            label = label,
        )
    }

    fun norm1000ToPx(norm: Int, totalPx: Int): Int {
        val clamped = norm.coerceIn(0, 1000)
        return ((clamped / 1000.0) * totalPx).toInt()
    }

    fun pxToNorm1000(px: Int, totalPx: Int): Int {
        if (totalPx <= 0) return 0
        return ((px.toDouble() / totalPx) * 1000.0).toInt().coerceIn(0, 1000)
    }
}

class LineParser {
    private val buf = StringBuilder()
    val prose = mutableListOf<String>()

    fun push(chunk: String): List<ParsedCommand> {
        buf.append(chunk)
        val emitted = mutableListOf<ParsedCommand>()
        while (true) {
            val nl = buf.indexOf("\n")
            if (nl < 0) break
            val line = buf.substring(0, nl)
            buf.delete(0, nl + 1)
            val parsed = CommandParser.parse(line)
            if (parsed != null) emitted.add(parsed)
            else if (line.isNotBlank()) prose.add(line.trim())
        }
        return emitted
    }

    fun flush(): List<ParsedCommand> {
        val rem = buf.toString()
        buf.setLength(0)
        val parsed = CommandParser.parse(rem)
        if (parsed == null && rem.isNotBlank()) prose.add(rem.trim())
        return listOfNotNull(parsed)
    }
}

package ai.freefall.android.core

import kotlinx.coroutines.withTimeoutOrNull

enum class SafetyLevel { ALLOW, CONFIRM, DENY }

data class SafetyDecision(
    val level: SafetyLevel,
    val reason: String,
    val confirmKind: String? = null,
    val deciderBackend: String = "gate",
)

/**
 * Port of src/freefall/safety/gate.py
 * Enforces:
 * 1. Execution mode separation (DRY_RUN never executes, GUIDE allows only draw/point/say/wait/done)
 * 2. Strict command allowlist & shell / URL / dangerous-scheme denials
 * 3. Always-confirm floors for send, delete, uninstall, pay/UPI, credential entry, external share, quit/close, typed newlines
 * 4. Cross-keystroke TypedLine tracking + homoglyph/zero-width normalization + fast_path for plain text fields
 * 5. Async Decider risk check with fail-closed MalformedDecision protection
 */
class SafetyGate(
    var confirmBeforeCommit: Boolean = true,
    private val decider: Decider = LocalDecider,
) {
    private val typedLine = StringBuilder()

    private val obfuscatedShell = Regex(
        """\b(base64\s+-d|eval\b|xxd\s+-r|python\d?\s+-c|perl\s+-e|ruby\s+-e|sh\s+-c|bash\s+-c|zsh\s+-c)\b""",
        RegexOption.IGNORE_CASE
    )
    private val destructiveShell = listOf(
        Regex("""\brm\s+-[a-z]*r[a-z]*f?\b""", RegexOption.IGNORE_CASE),
        Regex("""\bmkfs\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdd\s+if=""", RegexOption.IGNORE_CASE),
        Regex("""\bshred\b""", RegexOption.IGNORE_CASE),
        Regex("""\bsudo\b|\bsu\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcurl\b[^|]*\|\s*(sh|bash|zsh)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwget\b[^|]*\|\s*(sh|bash|zsh)\b""", RegexOption.IGNORE_CASE),
        Regex(""">(\s*)/dev/(sd|nvme|mmcblk|loop)""", RegexOption.IGNORE_CASE),
    )

    private val blockedOpenSchemes = Regex("""^(file|javascript|data|vbscript|adb|content|intent):""", RegexOption.IGNORE_CASE)

    private val sendFloor = Regex("""\b(send|post|reply|submit|publish|tweet|forward|share)\b""", RegexOption.IGNORE_CASE)
    private val deleteFloor = Regex("""\b(delete|remove|erase|trash|wipe|discard|uninstall|reset|revoke|clear all|factory reset)\b""", RegexOption.IGNORE_CASE)
    private val payFloor = Regex("""\b(pay|upi|checkout|transfer|purchase|buy now|confirm order|authorize payment|order now)\b""", RegexOption.IGNORE_CASE)
    private val credFloor = Regex("""\b(password|passcode|passphrase|pin|otp|secret|api key|private key|seed phrase|cvv|2fa|sign in|log in)\b""", RegexOption.IGNORE_CASE)
    private val systemFloor = Regex("""\b(accessibility|device admin|install unknown|grant|allow restricted|developer options)\b""", RegexOption.IGNORE_CASE)

    private val safeTextRoles = setOf("input", "AXTextField", "AXSearchField", "EditText")

    fun resetTypedLine() {
        typedLine.setLength(0)
    }

    fun getTypedLine(): String = typedLine.toString()

    suspend fun inspectAsync(
        rawLine: String,
        mode: FreefallMode,
        elements: List<AxElement>,
        focusedElement: AxElement? = null,
    ): SafetyDecision {
        val syncFirst = inspectSyncRules(rawLine, mode, elements, focusedElement)
        if (syncFirst != null) return syncFirst

        val parsed = CommandParser.parse(rawLine) ?: return SafetyDecision(SafetyLevel.ALLOW, "No-op")
        if (parsed.category != CommandCategory.ACTION) {
            return SafetyDecision(SafetyLevel.ALLOW, "Non-mutating command")
        }

        // Fast path: plain single-line text/search field focus or non-risky input outside dialog
        val target = resolveTarget(parsed, elements, focusedElement)
        if (isFastPathSafe(parsed, target)) {
            return SafetyDecision(SafetyLevel.ALLOW, "Fast-path safe text field", deciderBackend = "fast_path")
        }

        // Ask Decider (with 1.5s timeout -> fallback to LocalDecider; MalformedDecision fails CLOSED -> CONFIRM)
        val contextDesc = buildString {
            append(parsed.verb).append(' ').append(parsed.args.joinToString(" "))
            target?.let { el ->
                append(" on ").append(el.role).append(" \"").append(el.allReadableNames().joinToString(" / ")).append('"')
            }
        }
        val answers = try {
            withTimeoutOrNull(1500L) {
                decider.decide(listOf(DecisionQuestions.risk(5)), text = contextDesc, elements = elements)
            } ?: LocalDecider.decide(listOf(DecisionQuestions.risk(5)), text = contextDesc, elements = elements)
        } catch (err: MalformedDecision) {
            return SafetyDecision(
                SafetyLevel.CONFIRM,
                "Decider returned malformed response (${err.message}); confirming for safety.",
                confirmKind = "decider_fail_closed",
                deciderBackend = decider.name,
            )
        } catch (_: Exception) {
            LocalDecider.decide(listOf(DecisionQuestions.risk(5)), text = contextDesc, elements = elements)
        }

        val score = answers.firstOrNull { it.name == "risk" }?.score ?: 0.0
        if (score >= 3.0) {
            if (!confirmBeforeCommit) {
                return SafetyDecision(SafetyLevel.ALLOW, "High risk allowed because confirmations are toggled off", deciderBackend = decider.name)
            }
            return SafetyDecision(
                SafetyLevel.CONFIRM,
                "Decider flagged high-risk action (score ${"%.1f".format(score)}/4): $contextDesc",
                confirmKind = "decider_risk",
                deciderBackend = answers.firstOrNull()?.backend ?: decider.name,
            )
        }

        return SafetyDecision(SafetyLevel.ALLOW, "Cleared by safety gate", deciderBackend = answers.firstOrNull()?.backend ?: decider.name)
    }

    /**
     * Synchronous check covering mode barriers, hard shell/scheme denies, typed-line secret rules, and hard floors.
     * Returns null when the action needs fast-path / async Decider scoring.
     */
    fun inspect(
        rawLine: String,
        mode: FreefallMode,
        elements: List<AxElement>,
        focusedElement: AxElement? = null,
    ): SafetyDecision {
        val syncFirst = inspectSyncRules(rawLine, mode, elements, focusedElement)
        if (syncFirst != null) return syncFirst

        val parsed = CommandParser.parse(rawLine) ?: return SafetyDecision(SafetyLevel.ALLOW, "No-op")
        if (parsed.category != CommandCategory.ACTION) {
            return SafetyDecision(SafetyLevel.ALLOW, "Non-mutating")
        }
        val target = resolveTarget(parsed, elements, focusedElement)
        if (isFastPathSafe(parsed, target)) {
            return SafetyDecision(SafetyLevel.ALLOW, "Fast-path safe text field", deciderBackend = "fast_path")
        }
        // Synchronous fallback via LocalDecider heuristics
        val combinedText = listOfNotNull(
            parsed.raw,
            target?.allReadableNames()?.joinToString(" "),
        ).joinToString(" ")
        if (LocalDecider.isRisky(combinedText) && confirmBeforeCommit) {
            return SafetyDecision(SafetyLevel.CONFIRM, "Risky action detected: $combinedText", confirmKind = "risk")
        }
        return SafetyDecision(SafetyLevel.ALLOW, "Safe UI action")
    }

    private fun inspectSyncRules(
        rawLine: String,
        mode: FreefallMode,
        elements: List<AxElement>,
        focusedElement: AxElement?,
    ): SafetyDecision? {
        val parsed = CommandParser.parse(rawLine)
            ?: return SafetyDecision(SafetyLevel.DENY, "Rejected unrecognized or unsafe command: ${Redact.scrub(rawLine)}")

        // Mode barriers: GUIDE strictly forbids ALL action commands (allows only DRAW, SPEECH, wait, done)
        if (mode == FreefallMode.GUIDE && parsed.category == CommandCategory.ACTION && parsed.verb != "wait") {
            return SafetyDecision(
                SafetyLevel.DENY,
                "Guide mode is read-only: blocked '${parsed.verb}'. Only draw, point, say, wait, and done are permitted."
            )
        }

        // Reject shell/terminal execution completely on Android
        if (parsed.verb in setOf("shell", "bash", "sh", "cmd")) {
            return SafetyDecision(SafetyLevel.DENY, "Arbitrary shell execution is disabled on Android.")
        }

        // Inspect open URLs/schemes via OpenLinks
        if (parsed.verb == "open") {
            val arg = parsed.args.joinToString(" ").trim()
            OpenLinks.linkError(arg)?.let { err ->
                return SafetyDecision(SafetyLevel.DENY, err)
            }
            if (blockedOpenSchemes.containsMatchIn(arg)) {
                return SafetyDecision(SafetyLevel.DENY, OpenLinks.REFUSED)
            }
        }

        // Track typed line across keystrokes & inspect shell-like / newline / credential injections
        if (parsed.verb == "type" && parsed.text != null) {
            if ('\n' in parsed.text && confirmBeforeCommit) {
                return SafetyDecision(
                    SafetyLevel.CONFIRM,
                    "Typed text contains a newline which can submit/send a form or chat message.",
                    confirmKind = "send",
                )
            }
            typedLine.append(parsed.text)
            val accumulated = typedLine.toString()
            if (obfuscatedShell.containsMatchIn(accumulated) || destructiveShell.any { it.containsMatchIn(accumulated) }) {
                typedLine.setLength(0)
                return SafetyDecision(SafetyLevel.DENY, "Blocked destructive or obfuscated command text.")
            }
        } else if (parsed.verb == "key" || parsed.verb == "hotkey") {
            val keyCombo = parsed.args.joinToString("+").lowercase()
            if (keyCombo in setOf("enter", "return", "ctrl+enter", "cmd+enter")) {
                val submitted = typedLine.toString()
                typedLine.setLength(0)
                if (LocalDecider.isRisky(submitted) || focusedElement?.secure == true) {
                    if (confirmBeforeCommit) {
                        return SafetyDecision(SafetyLevel.CONFIRM, "Confirm submitting typed content.", confirmKind = "send")
                    }
                }
            } else if (keyCombo == "backspace" && typedLine.isNotEmpty()) {
                typedLine.deleteCharAt(typedLine.length - 1)
            } else if (keyCombo in setOf("ctrl+w", "cmd+w", "cmd+q", "alt+f4", "ctrl+q")) {
                return SafetyDecision(SafetyLevel.CONFIRM, "Closing/quitting always asks for confirmation.", confirmKind = "close")
            }
        }

        // Quit and close ALWAYS ask even if confirmBeforeCommit == false
        if (parsed.verb == "quit" || parsed.verb == "close") {
            return SafetyDecision(
                SafetyLevel.CONFIRM,
                "Closing or quitting an application always asks for confirmation.",
                confirmKind = parsed.verb,
            )
        }

        val target = resolveTarget(parsed, elements, focusedElement)
        val combinedLabels = target?.allReadableNames()?.joinToString(" ") ?: ""
        val dialogText = target?.dialog.orEmpty()

        // Dialog forgiveness: explicit "Cancel"/"Not now"/"Back" inside a risky dialog is allowed without prompt
        if (dialogText.isNotEmpty() && LocalDecider.isBackOutButton(target?.label.orEmpty())) {
            return SafetyDecision(SafetyLevel.ALLOW, "Dialog cancel/back-out button allowed")
        }

        // Typing into or focusing a secure/password element
        if ((parsed.verb == "type" || parsed.verb == "focus") && (target?.secure == true || credFloor.containsMatchIn(combinedLabels))) {
            return if (confirmBeforeCommit) {
                SafetyDecision(
                    SafetyLevel.CONFIRM,
                    "Entering text into secure/credential field '${target?.label ?: "Password"}' requires confirmation.",
                    confirmKind = "credential",
                )
            } else null
        }

        // Hard name floors on presses / clicks
        if (parsed.verb in setOf("click", "double", "right", "press")) {
            for (reading in LocalDecider.readings("$combinedLabels $dialogText")) {
                if (payFloor.containsMatchIn(reading)) {
                    return if (confirmBeforeCommit) SafetyDecision(SafetyLevel.CONFIRM, "Payment action '${target?.label}' requires confirmation.", "pay") else null
                }
                if (deleteFloor.containsMatchIn(reading)) {
                    return if (confirmBeforeCommit) SafetyDecision(SafetyLevel.CONFIRM, "Delete/uninstall action '${target?.label}' requires confirmation.", "delete") else null
                }
                if (sendFloor.containsMatchIn(reading) || (dialogText.isNotEmpty() && LocalDecider.isRisky(dialogText))) {
                    return if (confirmBeforeCommit) SafetyDecision(SafetyLevel.CONFIRM, "External send/publish/dialog '${target?.label}' asks before committing.", "send") else null
                }
                if (credFloor.containsMatchIn(reading)) {
                    return if (confirmBeforeCommit) SafetyDecision(SafetyLevel.CONFIRM, "Credential action '${target?.label}' asks before committing.", "credential") else null
                }
                if (systemFloor.containsMatchIn(reading)) {
                    return if (confirmBeforeCommit) SafetyDecision(SafetyLevel.CONFIRM, "Sensitive system permission '${target?.label}' asks for confirmation.", "settings") else null
                }
            }
        }

        return null
    }

    private fun resolveTarget(parsed: ParsedCommand, elements: List<AxElement>, focusedElement: AxElement?): AxElement? {
        parsed.elementRef?.let { ref ->
            return elements.firstOrNull { it.id == ref }
        }
        val pt = parsed.points.firstOrNull()
        if (pt != null && parsed.verb in setOf("click", "double", "right", "move", "drag")) {
            return elements
                .filter { el ->
                    el.bounds.size >= 4 &&
                        pt.first in el.bounds[0]..(el.bounds[0] + el.bounds[2]) &&
                        pt.second in el.bounds[1]..(el.bounds[1] + el.bounds[3])
                }
                .minByOrNull { it.bounds[2] * it.bounds[3] }
        }
        if (parsed.verb == "type" || parsed.verb == "key") {
            return focusedElement
        }
        return null
    }

    private fun isFastPathSafe(parsed: ParsedCommand, target: AxElement?): Boolean {
        if (target == null || target.secure || !target.dialog.isNullOrBlank()) return false
        if (target.role !in safeTextRoles) return false
        if (parsed.verb !in setOf("focus", "type")) return false
        if (parsed.elementRef == null) return false // Fast path is ONLY for #N element commands
        if (parsed.text?.contains('\n') == true) return false
        val allNames = target.allReadableNames().joinToString(" ")
        if (allNames.isBlank()) return false
        return !LocalDecider.isRisky(allNames)
    }
}

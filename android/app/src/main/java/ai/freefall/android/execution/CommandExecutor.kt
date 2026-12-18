package ai.freefall.android.execution

import ai.freefall.android.accessibility.FreefallAccessibilityService
import ai.freefall.android.capture.ScreenCaptureService
import ai.freefall.android.core.*
import ai.freefall.android.overlay.FloatingCompanionService
import ai.freefall.android.overlay.InkShape
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.delay

data class ExecutionResult(
    val ok: Boolean,
    val status: String, // "ok" | "dry_run" | "blocked" | "stale_target" | "no_accessibility" | "unsupported"
    val detail: String,
    val verifiedUiChange: Boolean = false,
    val appResponseMs: Long = 0L,
)

interface AutomationBackend {
    fun isReady(): Boolean
    fun currentHierarchyHash(): Int
    fun snapshotElements(privatePackage: String?): List<AxElement>
    fun pressElement(elementId: Int, expectedElement: AxElement?): Pair<Boolean, String>
    fun focusElement(elementId: Int, expectedElement: AxElement?): Pair<Boolean, String>
    fun typeIntoElement(elementId: Int?, expectedElement: AxElement?, text: String): Pair<Boolean, String>
    fun tapNorm(normX: Int, normY: Int, doubleTap: Boolean = false, longPress: Boolean = false): Boolean
    fun swipeNorm(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 280L): Boolean
    fun performGlobalKey(keyName: String): Boolean
    fun openApp(appNameOrPackage: String): Pair<Boolean, String>
}

class AccessibilityAutomationBackend(private val context: Context) : AutomationBackend {
    private fun svc(): FreefallAccessibilityService? = FreefallAccessibilityService.instance

    override fun isReady(): Boolean = svc() != null

    override fun currentHierarchyHash(): Int =
        FreefallAccessibilityService.elements.value.hashCode()

    override fun snapshotElements(privatePackage: String?): List<AxElement> =
        svc()?.snapshotHierarchy(privatePackage) ?: emptyList()

    override fun pressElement(elementId: Int, expectedElement: AxElement?): Pair<Boolean, String> =
        svc()?.pressNode(elementId, expectedElement) ?: (false to "no_accessibility")

    override fun focusElement(elementId: Int, expectedElement: AxElement?): Pair<Boolean, String> =
        svc()?.focusNode(elementId, expectedElement) ?: (false to "no_accessibility")

    override fun typeIntoElement(elementId: Int?, expectedElement: AxElement?, text: String): Pair<Boolean, String> =
        svc()?.typeIntoNode(elementId, expectedElement, text) ?: (false to "no_accessibility")

    override fun tapNorm(normX: Int, normY: Int, doubleTap: Boolean, longPress: Boolean): Boolean =
        svc()?.tapNorm(normX, normY, doubleTap, longPress) == true

    override fun swipeNorm(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean =
        svc()?.swipeNorm(x1, y1, x2, y2, durationMs) == true

    override fun performGlobalKey(keyName: String): Boolean =
        svc()?.performGlobalKey(keyName) == true

    override fun openApp(appNameOrPackage: String): Pair<Boolean, String> =
        svc()?.launchApp(context, appNameOrPackage) ?: (false to "no_accessibility")
}

/**
 * Modular Command Execution & Verification Engine.
 * Guarantees mode isolation (DRY_RUN never executes real actions; GUIDE never injects input)
 * and verifies UI/screen changes after mutating actions.
 */
class CommandExecutor(
    private val context: Context,
    private val backend: AutomationBackend = AccessibilityAutomationBackend(context),
    private val onInkDraw: (InkShape) -> Unit = { shape ->
        val next = FloatingCompanionService.inkShapes.value.filterNot { it.id == shape.id && shape.id.isNotEmpty() } + shape
        FloatingCompanionService.setInkShapes(next.takeLast(24))
    },
    private val onInkClear: () -> Unit = { FloatingCompanionService.clearInk() },
    private val onInkErase: (String) -> Unit = { id ->
        FloatingCompanionService.setInkShapes(FloatingCompanionService.inkShapes.value.filterNot { it.id == id })
    },
) {
    var lastScrollCmd: String? = null
        private set

    suspend fun execute(
        parsed: ParsedCommand,
        mode: FreefallMode,
        elements: List<AxElement>,
        onSpeak: suspend (String) -> Unit,
    ): ExecutionResult {
        // 1. Speech & non-mutating visual updates
        if (parsed.verb == "say") {
            val txt = parsed.text.orEmpty()
            onSpeak(txt)
            return ExecutionResult(true, "ok", "Spoke reply")
        }
        if (parsed.verb == "wait") {
            val ms = (parsed.args.firstOrNull()?.toLongOrNull() ?: 250L).coerceIn(50L, 10_000L)
            delay(ms)
            return ExecutionResult(true, "ok", "Waited ${ms}ms")
        }
        if (parsed.verb == "done") {
            FloatingCompanionService.updateState(BuddyState.DONE)
            return ExecutionResult(true, "ok", parsed.text ?: "Done")
        }
        if (parsed.verb == "inspect") {
            val visible = elements.asSequence()
                .filter { it.label.isNotBlank() }
                .take(12)
                .joinToString("; ") { "${it.role}: ${it.label.take(48)}" }
            val summary = if (visible.isBlank()) "No accessible controls are visible in the current app."
                else "Visible controls: $visible"
            onSpeak(summary)
            return ExecutionResult(true, "ok", summary)
        }
        if (parsed.verb == "note") {
            return when (mode) {
                FreefallMode.GUIDE -> ExecutionResult(false, "blocked", "Guide mode does not save personal memory")
                FreefallMode.DRY_RUN -> ExecutionResult(true, "dry_run", "Dry-run preview (note not saved)")
                else -> ExecutionResult(true, "ok", "Personal memory note accepted")
            }
        }

        // 2. Guide Ink verbs (allowed in GUIDE, DRY_RUN, DRIVE)
        if (parsed.category == CommandCategory.DRAW) {
            return handleDraw(parsed, elements)
        }

        // 3. Strict mode barrier: GUIDE never executes actions; DRY_RUN never mutates device state
        if (mode == FreefallMode.GUIDE) {
            return ExecutionResult(false, "blocked", "Guide mode blocks '${parsed.verb}' execution")
        }
        if (mode == FreefallMode.DRY_RUN) {
            return ExecutionResult(true, "dry_run", "Dry-run preview (not executed): ${parsed.raw}")
        }

        // 4. Real Android Accessibility execution (BACKGROUND & DRIVE)
        if (!backend.isReady()) {
            return ExecutionResult(false, "no_accessibility", "Accessibility Service is not enabled")
        }

        val beforeHash = backend.currentHierarchyHash()
        val beforeFrameSeq = ScreenCaptureService.latestFrameSeq.value
        val startAppMs = System.currentTimeMillis()

        // Move Canopy Drop visually in DRIVE mode (quiet in BACKGROUND mode)
        if (mode == FreefallMode.DRIVE) {
            val targetEl = parsed.elementRef?.let { ref -> elements.firstOrNull { it.id == ref } }
            val nx = targetEl?.let { it.cx / 1000f } ?: parsed.points.firstOrNull()?.let { it.first / 1000f }
            val ny = targetEl?.let { it.cy / 1000f } ?: parsed.points.firstOrNull()?.let { it.second / 1000f }
            if (nx != null && ny != null) {
                FloatingCompanionService.updateState(BuddyState.WORKING, nx, ny)
            }
        }

        val (dispatchedOk, dispatchMsg) = dispatchAction(parsed, elements)
        if (!dispatchedOk) {
            return ExecutionResult(false, dispatchMsg, "Action failed: $dispatchMsg")
        }

        // 5. Execution Verification: wait up to 420ms for UI hierarchy or screen frame change
        var changed = false
        for (attempt in 0..5) {
            delay(70L)
            if (backend.currentHierarchyHash() != beforeHash || ScreenCaptureService.latestFrameSeq.value != beforeFrameSeq) {
                changed = true
                break
            }
        }
        val appMs = (System.currentTimeMillis() - startAppMs).coerceAtLeast(1L)

        return ExecutionResult(
            ok = true,
            status = "ok",
            detail = "Executed ${parsed.verb} ($dispatchMsg)",
            verifiedUiChange = changed,
            appResponseMs = appMs,
        )
    }

    private fun dispatchAction(parsed: ParsedCommand, elements: List<AxElement>): Pair<Boolean, String> {
        val target = parsed.elementRef?.let { ref -> elements.firstOrNull { it.id == ref } }
        return when (parsed.verb) {
            "press" -> {
                val id = parsed.elementRef ?: return false to "missing_element_id"
                backend.pressElement(id, target)
            }
            "focus" -> {
                val id = parsed.elementRef ?: return false to "missing_element_id"
                backend.focusElement(id, target)
            }
            "type" -> {
                val text = parsed.text.orEmpty()
                if (parsed.elementRef != null) {
                    backend.typeIntoElement(parsed.elementRef, target, text)
                } else {
                    backend.typeIntoElement(null, null, text)
                }
            }
            "click", "double", "right" -> {
                val pt = parsed.points.firstOrNull()
                    ?: target?.let { it.cx to it.cy }
                    ?: return false to "missing_coordinates"
                val ok = backend.tapNorm(pt.first, pt.second, doubleTap = parsed.verb == "double", longPress = parsed.verb == "right")
                ok to if (ok) "ok" else "gesture_rejected"
            }
            "drag", "swipe" -> {
                if (parsed.points.size < 2) return false to "missing_endpoints"
                val ok = backend.swipeNorm(
                    parsed.points[0].first, parsed.points[0].second,
                    parsed.points[1].first, parsed.points[1].second
                )
                ok to if (ok) "ok" else "gesture_rejected"
            }
            "scroll" -> {
                lastScrollCmd = parsed.raw
                val dy = parsed.args.getOrNull(1)?.toIntOrNull()
                    ?: parsed.args.firstOrNull()?.toIntOrNull()
                    ?: -400
                val ok = if (dy < 0) {
                    backend.swipeNorm(500, 740, 500, 260, 260L)
                } else {
                    backend.swipeNorm(500, 260, 500, 740, 260L)
                }
                ok to if (ok) "ok" else "scroll_rejected"
            }
            "key", "hotkey" -> {
                val combo = parsed.args.joinToString("+").lowercase()
                when {
                    combo in setOf("android_back", "back", "escape") -> backend.performGlobalKey("android_back") to "ok"
                    combo in setOf("android_home", "home") -> backend.performGlobalKey("android_home") to "ok"
                    combo in setOf("android_recents", "recents", "alt+tab") -> backend.performGlobalKey("android_recents") to "ok"
                    combo in setOf("android_notifications", "notifications") -> backend.performGlobalKey("android_notifications") to "ok"
                    combo == "ctrl+v" -> {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        val clipText = cm?.primaryClip?.getItemAt(0)?.text?.toString()
                        if (!clipText.isNullOrEmpty()) backend.typeIntoElement(null, null, clipText)
                        else false to "clipboard_empty"
                    }
                    else -> false to "unsupported_key_combo:$combo"
                }
            }
            "open" -> {
                val targetName = parsed.args.joinToString(" ").trim()
                if (targetName.isEmpty()) false to "missing_app_name"
                else backend.openApp(targetName)
            }
            "close" -> {
                val ok = backend.performGlobalKey("android_back")
                ok to if (ok) "ok" else "global_back_failed"
            }
            "quit" -> {
                val ok = backend.performGlobalKey("android_home")
                ok to if (ok) "ok" else "global_home_failed"
            }
            "copy" -> {
                val text = parsed.text
                if (!text.isNullOrBlank()) {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Freefall", text))
                    true to "copied"
                } else {
                    false to "nothing_to_copy"
                }
            }
            else -> false to "unsupported:${parsed.verb}"
        }
    }

    private fun handleDraw(parsed: ParsedCommand, elements: List<AxElement>): ExecutionResult {
        when (parsed.verb) {
            "clear" -> {
                onInkClear()
                return ExecutionResult(true, "ok", "Cleared ink canvas")
            }
            "erase" -> {
                val id = parsed.options["id"] ?: FloatingCompanionService.inkShapes.value.lastOrNull()?.id
                if (id != null) {
                    onInkErase(id)
                    return ExecutionResult(true, "ok", "Erased drawing")
                }
                return ExecutionResult(false, "unsupported", "No drawing is available to erase")
            }
        }
        val refEl = parsed.elementRef?.let { ref -> elements.firstOrNull { it.id == ref } }
        val x1 = refEl?.let { it.cx / 1000f } ?: parsed.points.firstOrNull()?.let { it.first / 1000f } ?: 0.5f
        val y1 = refEl?.let { it.cy / 1000f } ?: parsed.points.firstOrNull()?.let { it.second / 1000f } ?: 0.5f
        val x2 = parsed.points.getOrNull(1)?.let { it.first / 1000f } ?: (refEl?.let { (it.bounds[0] + it.bounds[2]) / 1000f } ?: (x1 + 0.14f))
        val y2 = parsed.points.getOrNull(1)?.let { it.second / 1000f } ?: (refEl?.let { (it.bounds[1] + it.bounds[3]) / 1000f } ?: (y1 + 0.08f))

        // Enforce draw privacy: never draw directly over a secure password field
        if (refEl?.secure == true) {
            return ExecutionResult(false, "blocked", "Refused draw over secure password field")
        }

        val shape = InkShape(
            id = parsed.options["id"] ?: "ink_${System.nanoTime()}",
            verb = parsed.verb,
            x1 = x1.coerceIn(0.02f, 0.98f),
            y1 = y1.coerceIn(0.02f, 0.98f),
            x2 = x2.coerceIn(0.02f, 0.98f),
            y2 = y2.coerceIn(0.02f, 0.98f),
            label = parsed.label ?: parsed.text,
            colorHex = parseColorName(parsed.options["color"]),
            keep = parsed.options["keep"] == "true",
        )
        onInkDraw(shape)
        return ExecutionResult(true, "ok", "Drew ${parsed.verb}")
    }

    private fun parseColorName(name: String?): Int = when (name?.lowercase()) {
        "blue", "sky" -> 0xFF5E9BFF.toInt()
        "green", "mint" -> 0xFF1FA971.toInt()
        "red", "cutaway" -> 0xFFE3365A.toInt()
        "yellow", "amber", "hold" -> 0xFFF2A600.toInt()
        else -> 0xFFFF6233.toInt()
    }
}

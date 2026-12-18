package ai.freefall.android.accessibility

import ai.freefall.android.core.*
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Android Accessibility engine matching src/freefall/elements.py + Mac/Windows AX drivers:
 * - Traverses active window into up to 150 numbered #N AxElements (0..1000 normalized grid)
 * - Does NOT retain AccessibilityNodeInfo references indefinitely (walks fresh on demand & clears stale refs)
 * - Automatically strips secure/password fields from element values and records password blackout Rects
 * - Verifies `stale_target` before executing `press #N`, `focus #N`, or `type #N`
 * - Resolves installed Android apps cleanly by label or package via PackageManager
 */
class FreefallAccessibilityService : AccessibilityService() {

    private var cachedTargetPaths: Map<Int, NodeFingerprint> = emptyMap()

    private data class NodeFingerprint(
        val id: Int,
        val role: String,
        val label: String,
        val normBounds: List<Int>,
        val packageName: String,
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        _isConnected.value = false
        cachedTargetPaths = emptyMap()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank() && pkg != packageName) {
            _activePackage.value = pkg
            _activeAppName.value = resolveAppLabel(pkg)
        }
        snapshotHierarchy(privateBoundPackage)
    }

    private fun resolveAppLabel(pkg: String): String = runCatching {
        val ai = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(ai).toString()
    }.getOrDefault(pkg)

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_ESCAPE)
        ) {
            if (KillSwitch.onHardwareCancelKey()) {
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onInterrupt() {
        KillSwitch.triggerPanicStop()
    }

    fun snapshotHierarchy(privatePackage: String? = null): List<AxElement> {
        val root = rootInActiveWindow ?: return emptyList()
        val rootPkg = root.packageName?.toString().orEmpty()
        if (!PrivacyPolicy.canCaptureApp(privatePackage != null, privatePackage, rootPkg)) {
            cachedTargetPaths = emptyMap()
            _elements.value = emptyList()
            _passwordRects.value = emptyList()
            _windowRects.value = emptyList()
            return emptyList()
        }

        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(1)
        val sh = dm.heightPixels.coerceAtLeast(1)

        val rootBounds = Rect().also { root.getBoundsInScreen(it) }
        _windowRects.value = if (!rootBounds.isEmpty) {
            listOf(PixelRect(rootBounds.left, rootBounds.top, rootBounds.width(), rootBounds.height()))
        } else {
            emptyList()
        }

        val collected = mutableListOf<AxElement>()
        val fingerprints = mutableMapOf<Int, NodeFingerprint>()
        val blackoutRects = mutableListOf<Rect>()
        var nextId = 1

        val windowTitle = runCatching { root.window?.title?.toString()?.take(60) }.getOrNull()
        val isDialogWindow = runCatching {
            root.window?.type == AccessibilityWindowInfo.TYPE_SYSTEM ||
                root.className?.toString()?.contains("Dialog", ignoreCase = true) == true
        }.getOrDefault(false)

        fun traverse(node: AccessibilityNodeInfo, ancestorLabel: String?, dialogBanner: String?) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val isSecure = node.isPassword
            if (isSecure && !rect.isEmpty) {
                blackoutRects.add(rect)
            }

            val clsName = node.className?.toString().orEmpty()
            val interactive = node.isClickable || node.isEditable || node.isCheckable || node.isScrollable
            val rawLabel = listOfNotNull(
                node.contentDescription?.toString(),
                node.text?.toString(),
                node.hintText?.toString(),
            ).firstOrNull { it.isNotBlank() }?.take(80)

            val nextDialog = dialogBanner
                ?: if (clsName.contains("Dialog", ignoreCase = true) || clsName.contains("Alert", ignoreCase = true)) {
                    rawLabel ?: windowTitle ?: "dialog"
                } else if (isDialogWindow && rawLabel != null && !interactive) {
                    rawLabel
                } else {
                    null
                }

            val role = when {
                isSecure -> "password"
                node.isEditable -> "input"
                node.isCheckable -> "toggle"
                node.isClickable -> "button"
                else -> "text"
            }

            val cleanLabel = if (isSecure) "Password Field" else (rawLabel ?: role)

            if ((interactive || rawLabel != null) && !rect.isEmpty && nextId <= 150) {
                val id = nextId++
                val nx = CommandParser.pxToNorm1000(rect.left, sw)
                val ny = CommandParser.pxToNorm1000(rect.top, sh)
                val nw = CommandParser.pxToNorm1000(rect.width(), sw).coerceAtLeast(1)
                val nh = CommandParser.pxToNorm1000(rect.height(), sh).coerceAtLeast(1)
                val boundsList = listOf(nx, ny, nw, nh)

                collected.add(
                    AxElement(
                        id = id,
                        role = role,
                        label = cleanLabel,
                        bounds = boundsList,
                        value = if (isSecure) null else node.text?.toString()?.take(60),
                        placeholder = node.hintText?.toString()?.take(60),
                        ancestor = ancestorLabel,
                        dialog = nextDialog,
                        secure = isSecure,
                        enabled = node.isEnabled,
                    )
                )
                fingerprints[id] = NodeFingerprint(id, role, cleanLabel, boundsList, rootPkg)
            }

            val nextAncestor = if (rawLabel != null && !isSecure) rawLabel else ancestorLabel
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                traverse(child, nextAncestor, nextDialog)
            }
        }

        traverse(root, null, if (isDialogWindow) windowTitle else null)
        cachedTargetPaths = fingerprints
        _elements.value = collected
        _passwordRects.value = blackoutRects
        return collected
    }

    private fun resolveFreshNode(id: Int, expected: AxElement?): Result<AccessibilityNodeInfo> {
        val fp = cachedTargetPaths[id] ?: return Result.failure(IllegalStateException("stale_target:unknown_id"))
        if (expected != null && (expected.role != fp.role || expected.label != fp.label)) {
            return Result.failure(IllegalStateException("stale_target:label_changed"))
        }

        val root = rootInActiveWindow ?: return Result.failure(IllegalStateException("no_active_window"))
        val rootPkg = root.packageName?.toString().orEmpty()
        if (rootPkg != fp.packageName) {
            return Result.failure(IllegalStateException("stale_target:app_changed"))
        }
        if (privateBoundPackage != null && rootPkg != privateBoundPackage) {
            return Result.failure(IllegalStateException("stale_target:private_scope_changed"))
        }
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(1)
        val sh = dm.heightPixels.coerceAtLeast(1)

        var match: AccessibilityNodeInfo? = null
        fun findNode(node: AccessibilityNodeInfo) {
            if (match != null) return
            val rect = Rect().also { node.getBoundsInScreen(it) }
            val nx = CommandParser.pxToNorm1000(rect.left, sw)
            val ny = CommandParser.pxToNorm1000(rect.top, sh)
            val nw = CommandParser.pxToNorm1000(rect.width(), sw).coerceAtLeast(1)
            val nh = CommandParser.pxToNorm1000(rect.height(), sh).coerceAtLeast(1)

            val label = if (node.isPassword) "Password Field" else listOfNotNull(
                node.contentDescription?.toString(),
                node.text?.toString(),
                node.hintText?.toString(),
            ).firstOrNull { it.isNotBlank() }?.take(80)

            val boundsClose = abs(nx - fp.normBounds[0]) <= 35 &&
                abs(ny - fp.normBounds[1]) <= 35 &&
                abs(nw - fp.normBounds[2]) <= 40 &&
                abs(nh - fp.normBounds[3]) <= 40

            if (boundsClose && (label == fp.label || fp.label in setOf("button", "input", "toggle", "text", "password"))) {
                match = node
                return
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                findNode(child)
            }
        }
        findNode(root)
        return match?.let { Result.success(it) } ?: Result.failure(IllegalStateException("stale_target:moved_or_gone"))
    }

    fun pressNode(id: Int, expected: AxElement? = null): Pair<Boolean, String> {
        val res = resolveFreshNode(id, expected)
        val node = res.getOrElse { return false to (it.message ?: "stale_target") }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return ok to if (ok) "ok" else "click_failed"
    }

    fun focusNode(id: Int, expected: AxElement? = null): Pair<Boolean, String> {
        val res = resolveFreshNode(id, expected)
        val node = res.getOrElse { return false to (it.message ?: "stale_target") }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) || node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return ok to if (ok) "ok" else "focus_failed"
    }

    fun typeIntoNode(id: Int?, expected: AxElement?, text: String): Pair<Boolean, String> {
        val node = if (id != null) {
            resolveFreshNode(id, expected).getOrElse { return false to (it.message ?: "stale_target") }
        } else {
            rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: return false to "no_focused_input"
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return ok to if (ok) "ok" else "set_text_failed"
    }

    fun tapNorm(normX: Int, normY: Int, doubleTap: Boolean = false, longPress: Boolean = false): Boolean {
        val dm = resources.displayMetrics
        val x = CommandParser.norm1000ToPx(normX, dm.widthPixels).toFloat().coerceAtLeast(1f)
        val y = CommandParser.norm1000ToPx(normY, dm.heightPixels).toFloat().coerceAtLeast(1f)
        val duration = if (longPress) 650L else 60L
        val path = Path().apply { moveTo(x, y) }
        val builder = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
        if (doubleTap) {
            builder.addStroke(GestureDescription.StrokeDescription(path, 120L, 60L))
        }
        return dispatchGesture(builder.build(), null, null)
    }

    fun swipeNorm(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 280L): Boolean {
        val dm = resources.displayMetrics
        val px1 = CommandParser.norm1000ToPx(x1, dm.widthPixels).toFloat().coerceAtLeast(1f)
        val py1 = CommandParser.norm1000ToPx(y1, dm.heightPixels).toFloat().coerceAtLeast(1f)
        val px2 = CommandParser.norm1000ToPx(x2, dm.widthPixels).toFloat().coerceAtLeast(1f)
        val py2 = CommandParser.norm1000ToPx(y2, dm.heightPixels).toFloat().coerceAtLeast(1f)
        val path = Path().apply {
            moveTo(px1, py1)
            lineTo(px2, py2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(50L, 2500L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performGlobalKey(keyName: String): Boolean = when (keyName.lowercase()) {
        "android_back", "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "android_home", "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "android_recents", "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "android_notifications", "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        else -> false
    }

    fun launchApp(context: Context, query: String): Pair<Boolean, String> {
        val raw = query.trim()
        // 0. Validated web / mailto links via ACTION_VIEW
        val candidateUrl = OpenLinks.instantLink(raw)
        if (candidateUrl != null) {
            OpenLinks.linkError(candidateUrl)?.let { err -> return false to err }
            return runCatching {
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(candidateUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(viewIntent)
                true to "opened_url"
            }.getOrElse { false to "url_open_failed:${it.message}" }
        }

        val pm = context.packageManager
        val clean = raw.lowercase()
        // 1. Direct package match
        pm.getLaunchIntentForPackage(raw)?.let { intent ->
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true to "launched_pkg"
        }
        // 2. Installed launcher app name lookup
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val matched = apps.firstOrNull { ri ->
            val label = ri.loadLabel(pm).toString().lowercase()
            label == clean || label.contains(clean)
        }
        return if (matched != null) {
            pm.getLaunchIntentForPackage(matched.activityInfo.packageName)?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true to "launched:${matched.activityInfo.packageName}"
            } ?: (false to "no_launch_intent")
        } else {
            false to "app_not_found:$query"
        }
    }

    companion object {
        @Volatile
        var instance: FreefallAccessibilityService? = null

        @Volatile
        var privateBoundPackage: String? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activePackage = MutableStateFlow("")
        val activePackage: StateFlow<String> = _activePackage.asStateFlow()

        private val _activeAppName = MutableStateFlow("Launcher")
        val activeAppName: StateFlow<String> = _activeAppName.asStateFlow()

        private val _elements = MutableStateFlow<List<AxElement>>(emptyList())
        val elements: StateFlow<List<AxElement>> = _elements.asStateFlow()

        private val _passwordRects = MutableStateFlow<List<Rect>>(emptyList())
        val passwordRects: StateFlow<List<Rect>> = _passwordRects.asStateFlow()

        private val _windowRects = MutableStateFlow<List<PixelRect>>(emptyList())
        val windowRects: StateFlow<List<PixelRect>> = _windowRects.asStateFlow()
    }
}

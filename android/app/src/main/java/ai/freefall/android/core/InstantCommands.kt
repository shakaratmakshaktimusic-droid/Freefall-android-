package ai.freefall.android.core

data class InstantResult(
    val commands: List<String>,
    val say: String? = null,
    val label: String,
)

object InstantCommands {
    fun match(prompt: String, lastScrollCmd: String? = null): InstantResult? {
        val clean = prompt.trim().lowercase().trimEnd('.', '!', '?').trim()
        if (clean.isEmpty()) return null

        return when (clean) {
            "back", "go back" -> InstantResult(listOf("key android_back", "done"), "Going back.", "Android Back")
            "home", "go home" -> InstantResult(listOf("key android_home", "done"), "Going home.", "Android Home")
            "recents", "recent apps" -> InstantResult(listOf("key android_recents", "done"), "Opening recents.", "Android Recents")
            "notifications", "notification shade" -> InstantResult(listOf("key android_notifications", "done"), "Opening notifications.", "Notifications")
            "scroll down", "page down", "down" -> InstantResult(listOf("scroll 0 -420", "done"), null, "Scroll down")
            "scroll up", "page up", "up" -> InstantResult(listOf("scroll 0 420", "done"), null, "Scroll up")
            "again", "more" -> lastScrollCmd?.let { InstantResult(listOf(it, "done"), null, "Repeat scroll") }
            "click", "tap" -> InstantResult(listOf("click 500 500", "done"), null, "Tap")
            "double tap", "double click" -> InstantResult(listOf("double 500 500", "done"), null, "Double tap")
            "long press" -> InstantResult(listOf("right 500 500", "done"), null, "Long press")
            "close", "close app" -> InstantResult(listOf("close", "done"), null, "Close app")
            "quit", "quit app" -> InstantResult(listOf("quit", "done"), null, "Quit app")
            else -> {
                val openMatch = Regex("^(?:open|launch)\\s+(.+)$").find(clean)
                if (openMatch != null) {
                    val target = openMatch.groupValues[1].trim()
                    val resolved = OpenLinks.instantLink(target) ?: target
                    InstantResult(listOf("""open "$resolved"""", "done"), "Opening $target.", "Open $target")
                } else {
                    null
                }
            }
        }
    }
}

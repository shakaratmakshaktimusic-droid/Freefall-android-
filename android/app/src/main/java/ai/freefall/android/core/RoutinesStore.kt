package ai.freefall.android.core

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Port of src/freefall/tasks/routines.py
 * - Routines are structured steps (`press`, `focus`, `type`, `plan`) referencing (role, label) —
 *   NEVER raw #N IDs, pixel coordinates, or sensitive text!
 * - Learned ONLY from successful Private Mode runs and never containing secrets.
 * - Replay resolves a unique, enabled, non-dialog target in the live AX table.
 */
@Serializable
data class RoutineStep(
    val action: String, // "press" | "focus" | "type" | "plan"
    val role: String = "",
    val label: String = "",
    val wordIndex: Int? = null, // 1-based word index in request for type steps
) {
    fun resolve(elements: List<AxElement>, request: String): String? {
        if (action == "plan") return null
        val matches = elements.filter { el ->
            el.role == role && el.label == label && el.enabled && el.dialog.isNullOrBlank() && !el.secure
        }
        if (matches.size != 1) return null
        val target = matches.first()
        return when (action) {
            "press", "focus" -> "$action #${target.id}"
            "type" -> {
                val words = request.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                val typed = wordIndex?.let { idx -> words.getOrNull(idx - 1) } ?: words.lastOrNull() ?: return null
                "type #${target.id} \"${typed.replace("\"", "\\\"")}\""
            }
            else -> null
        }
    }
}

@Serializable
data class SavedRoutine(
    val id: String,
    val name: String,
    val appPackage: String,
    val appName: String,
    val steps: List<RoutineStep>,
    val runCount: Int = 0,
) {
    fun summary(): String = steps.joinToString(" -> ") { s ->
        if (s.action == "plan") "plan" else "${s.action} ${s.role} \"${s.label}\""
    }
}

@Serializable
data class RoutineCandidate(
    val id: String,
    val suggestedName: String,
    val appPackage: String,
    val appName: String,
    val steps: List<RoutineStep>,
    val originalPrompt: String,
)

interface RoutineRepository {
    fun loadAll(): List<SavedRoutine>
    fun save(routine: SavedRoutine)
    fun rename(id: String, newName: String)
    fun delete(id: String)
    fun incrementRunCount(id: String)
}

class InMemoryRoutineRepository : RoutineRepository {
    private val items = mutableListOf<SavedRoutine>()
    override fun loadAll(): List<SavedRoutine> = items.toList()
    override fun save(routine: SavedRoutine) {
        items.removeAll { it.id == routine.id }
        items.add(routine)
    }
    override fun rename(id: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) items[idx] = items[idx].copy(name = clean)
    }
    override fun delete(id: String) {
        items.removeAll { it.id == id }
    }
    override fun incrementRunCount(id: String) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) items[idx] = items[idx].copy(runCount = items[idx].runCount + 1)
    }
}

class SharedPrefsRoutineRepository(context: Context) : RoutineRepository {
    private val prefs = context.getSharedPreferences("freefall_routines", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun loadAll(): List<SavedRoutine> {
        val raw = prefs.getString("routines_v2_json", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedRoutine>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(routine: SavedRoutine) {
        val updated = loadAll().filterNot { it.id == routine.id } + routine
        prefs.edit().putString("routines_v2_json", json.encodeToString(updated)).apply()
    }

    override fun rename(id: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val updated = loadAll().map { if (it.id == id) it.copy(name = clean) else it }
        prefs.edit().putString("routines_v2_json", json.encodeToString(updated)).apply()
    }

    override fun delete(id: String) {
        val updated = loadAll().filterNot { it.id == id }
        prefs.edit().putString("routines_v2_json", json.encodeToString(updated)).apply()
    }

    override fun incrementRunCount(id: String) {
        val updated = loadAll().map { if (it.id == id) it.copy(runCount = it.runCount + 1) else it }
        prefs.edit().putString("routines_v2_json", json.encodeToString(updated)).apply()
    }
}

class RoutinesStore(private val repo: RoutineRepository) {
    constructor(context: Context) : this(SharedPrefsRoutineRepository(context))

    fun loadAll(): List<SavedRoutine> = repo.loadAll()

    fun save(routine: SavedRoutine) {
        if (!PrivacyPolicy.canPersistInMemoryOrLogs(routine.name)) return
        repo.save(routine)
    }

    fun rename(id: String, newName: String) = repo.rename(id, newName)

    fun delete(id: String) = repo.delete(id)

    fun markRan(id: String) = repo.incrementRunCount(id)

    fun match(prompt: String, activePackage: String): Pair<SavedRoutine, String>? {
        val raw = prompt.trim()
        val hasRunPrefix = raw.lowercase().startsWith("run ")
        val query = (if (hasRunPrefix) raw.drop(4) else raw).trim().lowercase()
        if (query.isEmpty()) return null

        val sorted = loadAll().sortedByDescending { if (it.appPackage == activePackage) 1 else 0 }
        for (r in sorted) {
            if (r.appPackage != activePackage) continue
            val nl = r.name.lowercase()
            if (query == nl || query.startsWith("$nl ")) {
                val tail = query.removePrefix(nl).trim()
                return r to tail.ifEmpty { raw }
            }
        }
        return null
    }

    fun buildCandidate(
        prompt: String,
        appPackage: String,
        appName: String,
        executedSteps: List<Pair<ParsedCommand, AxElement?>>,
        privateMode: Boolean,
    ): RoutineCandidate? {
        if (!privateMode) return null
        if (!PrivacyPolicy.canPersistInMemoryOrLogs(prompt)) return null

        val promptWords = prompt.trim().split(Regex("\\s+"))
        val builtSteps = mutableListOf<RoutineStep>()

        for ((cmd, el) in executedSteps) {
            if (el == null || el.secure || !el.dialog.isNullOrBlank()) continue
            if (!PrivacyPolicy.canPersistInMemoryOrLogs(el.label)) continue
            when (cmd.verb) {
                "press", "focus" -> builtSteps.add(RoutineStep(cmd.verb, el.role, el.label))
                "type" -> {
                    val wordText = cmd.text?.trim().orEmpty()
                    val idx = promptWords.indexOfFirst { it.equals(wordText, ignoreCase = true) }
                    if (idx >= 0) {
                        builtSteps.add(RoutineStep("type", el.role, el.label, wordIndex = idx + 1))
                    } else {
                        builtSteps.add(RoutineStep("plan"))
                    }
                }
            }
        }

        if (builtSteps.isEmpty()) return null
        val slug = prompt.lowercase().replace(Regex("[^a-z0-9\\s]"), " ").trim()
            .split(Regex("\\s+")).take(3).joinToString(" ")
        return RoutineCandidate(
            id = "cand_${System.currentTimeMillis()}",
            suggestedName = slug.ifEmpty { "${appName.lowercase()} shortcut" },
            appPackage = appPackage,
            appName = appName,
            steps = builtSteps,
            originalPrompt = prompt,
        )
    }
}

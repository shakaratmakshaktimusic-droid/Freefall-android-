package ai.freefall.android.core

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class AppNoteBucket(
    val appPackage: String,
    val appName: String,
    val notes: List<String>,
)

interface NotesMemoryRepository {
    fun loadNotes(): List<AppNoteBucket>
    fun saveNotes(buckets: List<AppNoteBucket>)
    fun loadMemory(): List<String>
    fun saveMemory(facts: List<String>)
    fun clearMemory()
}

class InMemoryNotesMemoryRepository : NotesMemoryRepository {
    private var notes: List<AppNoteBucket> = emptyList()
    private var memory: List<String> = emptyList()

    override fun loadNotes(): List<AppNoteBucket> = notes
    override fun saveNotes(buckets: List<AppNoteBucket>) {
        notes = buckets
    }

    override fun loadMemory(): List<String> = memory
    override fun saveMemory(facts: List<String>) {
        memory = facts
    }

    override fun clearMemory() {
        memory = emptyList()
    }
}

class SharedPrefsNotesMemoryRepository(context: Context) : NotesMemoryRepository {
    private val prefs = context.getSharedPreferences("freefall_notes_memory", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun loadNotes(): List<AppNoteBucket> {
        val raw = prefs.getString("notes_json", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<AppNoteBucket>>(raw) }.getOrDefault(emptyList())
    }

    override fun saveNotes(buckets: List<AppNoteBucket>) {
        prefs.edit().putString("notes_json", json.encodeToString(buckets)).apply()
    }

    override fun loadMemory(): List<String> {
        val raw = prefs.getString("memory_json", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    override fun saveMemory(facts: List<String>) {
        prefs.edit().putString("memory_json", json.encodeToString(facts)).apply()
    }

    override fun clearMemory() {
        prefs.edit().remove("memory_json").apply()
    }
}

/**
 * Port of src/freefall/app_notes.py + user memory storage.
 * Enforces max 10 apps x 5 notes x 200 chars, printable plain text only,
 * and refuses persisting sensitive OTP/PIN/password/payment strings.
 */
class AppNotesAndMemory(private val repo: NotesMemoryRepository) {
    constructor(context: Context) : this(SharedPrefsNotesMemoryRepository(context))

    fun getNotes(appPackage: String): List<String> =
        allNoteBuckets().firstOrNull { it.appPackage == appPackage }?.notes.orEmpty()

    fun allNoteBuckets(): List<AppNoteBucket> = repo.loadNotes()

    fun addNote(appPackage: String, appName: String, rawNote: String): Boolean {
        val trimmed = Redact.scrub(rawNote).trim().take(200)
        if (trimmed.isEmpty() || !PrivacyPolicy.canPersistInMemoryOrLogs(trimmed)) return false

        val existing = allNoteBuckets().toMutableList()
        val idx = existing.indexOfFirst { it.appPackage == appPackage }
        if (idx >= 0) {
            val merged = (existing[idx].notes.filterNot { it == trimmed } + trimmed).takeLast(5)
            existing[idx] = existing[idx].copy(appName = appName, notes = merged)
        } else {
            existing.add(AppNoteBucket(appPackage, appName, listOf(trimmed)))
        }
        repo.saveNotes(existing.takeLast(10))
        return true
    }

    fun removeNote(appPackage: String, index: Int) {
        val existing = allNoteBuckets().toMutableList()
        val idx = existing.indexOfFirst { it.appPackage == appPackage }
        if (idx < 0) return
        val updated = existing[idx].notes.filterIndexed { i, _ -> i != index }
        if (updated.isEmpty()) existing.removeAt(idx)
        else existing[idx] = existing[idx].copy(notes = updated)
        repo.saveNotes(existing)
    }

    fun getMemory(): List<String> = repo.loadMemory()

    fun addMemory(rawFact: String, privateMode: Boolean): Boolean {
        if (privateMode) return false // Never silently learn or save memory during Private Mode
        val trimmed = Redact.scrub(rawFact).trim().take(200)
        if (trimmed.isEmpty() || !PrivacyPolicy.canPersistInMemoryOrLogs(trimmed)) return false
        val next = (getMemory().filterNot { it == trimmed } + trimmed).takeLast(25)
        repo.saveMemory(next)
        return true
    }

    fun clearMemory() {
        repo.clearMemory()
    }
}

package com.han.linka

/** One mini-notepad note. [id] is stable across edits. */
data class Note(val id: Long, val text: String, val updatedAt: Long)

/**
 * Pure note-list rules for the mini notepad (Han): newest first,
 * editing moves a note to the top, blank notes are never stored,
 * the list is capped. Persistence lives in NoteStore (Stores.kt).
 */
object NotepadLogic {

    const val MAX_NOTES = 100
    const val MAX_LENGTH = 5000

    fun sorted(notes: List<Note>): List<Note> =
        notes.sortedByDescending { it.updatedAt }

    /**
     * Inserts or updates a note. [id] null (or unknown) creates a
     * new note; a known [id] replaces its text. Blank/oversized
     * text leaves the list unchanged. Returns the new list,
     * newest first, capped at [MAX_NOTES].
     */
    fun upsert(notes: List<Note>, id: Long?, text: String, now: Long): List<Note> {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_LENGTH) return sorted(notes)
        val existing = id?.let { wanted -> notes.firstOrNull { it.id == wanted } }
        val note = if (existing != null) {
            existing.copy(text = trimmed, updatedAt = now)
        } else {
            // Ids are timestamps; a same-millisecond create must not
            // collide with (and later overwrite) another note.
            var newId = now
            val used = notes.mapTo(HashSet()) { it.id }
            while (newId in used) newId++
            Note(newId, trimmed, now)
        }
        return sorted(listOf(note) + notes.filter { it.id != note.id })
            .take(MAX_NOTES)
    }

    fun delete(notes: List<Note>, id: Long): List<Note> =
        sorted(notes.filter { it.id != id })
}

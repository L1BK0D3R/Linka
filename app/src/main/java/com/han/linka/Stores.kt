package com.han.linka

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One clipboard-history entry. */
data class ClipEntry(val text: String, val pinned: Boolean, val time: Long, val imageUri: String? = null)

/**
 * Local clipboard history (max 50 entries, pinned first).
 * Everything stays on-device in private SharedPreferences.
 */
class ClipboardStore(context: Context) {
    private val sp = context.getSharedPreferences("linka_clipboard", Context.MODE_PRIVATE)

    fun all(): List<ClipEntry> {
        val raw = sp.getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = ArrayList<ClipEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("t")
            val img = o.optString("img").ifEmpty { null }
            if (text.isNotEmpty() || img != null) {
                out.add(ClipEntry(text, o.optBoolean("p"), o.optLong("ts"), img))
            }
        }
        return out.sortedWith(
            compareByDescending<ClipEntry> { it.pinned }.thenByDescending { it.time }
        )
    }

    /** Adds [text]; duplicates move to the top instead of repeating. */
    fun add(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 5000) return
        val existing = all()
        val wasPinned = existing.firstOrNull { it.text == trimmed }?.pinned ?: false
        val next = ArrayList<ClipEntry>()
        next.add(ClipEntry(trimmed, wasPinned, System.currentTimeMillis()))
        next.addAll(existing.filter { it.text != trimmed })
        save(next.take(MAX_ENTRIES))
    }

    /** Adds/moves an image entry to the top, keeping its pin state. */
    fun addImage(uri: String) {
        val existing = all()
        val wasPinned = existing.firstOrNull { it.imageUri == uri }?.pinned ?: false
        val next = ArrayList<ClipEntry>()
        next.add(ClipEntry("", wasPinned, System.currentTimeMillis(), uri))
        next.addAll(existing.filter { it.imageUri != uri })
        save(next.take(MAX_ENTRIES))
    }

    fun togglePin(text: String) {
        save(all().map { if (it.text == text) it.copy(pinned = !it.pinned) else it })
    }

    /** Pin/unpin one exact entry (image entries all share empty text,
     *  so text alone cannot identify them). Identity ignores the
     *  timestamp: captureClipboard refreshes the top entry's time
     *  on every keyboard open/recheck, so matching it made pin
     *  and delete of the top item silently do nothing (v1.86). */
    fun togglePinEntry(entry: ClipEntry) = save(all().map {
        if (PastePhotoLogic.sameClipEntry(
                it.text, it.imageUri, entry.text, entry.imageUri))
            it.copy(pinned = !it.pinned) else it
    })

    fun remove(text: String) = save(all().filter { it.text != text })

    /** Deletes one exact entry, pinned or not. Timestamp is not
     *  part of identity (see togglePinEntry, v1.86). */
    fun removeEntry(entry: ClipEntry) = save(all().filterNot {
        PastePhotoLogic.sameClipEntry(
            it.text, it.imageUri, entry.text, entry.imageUri)
    })

    fun clearUnpinned() = save(all().filter { it.pinned })

    /** Expire only unpinned entries; pinned clips are always retained. */
    fun expireUnpinned(maxAgeMs: Long) {
        if (maxAgeMs <= 0L) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        val current = all()
        val kept = current.filter { it.pinned || it.time >= cutoff }
        if (kept.size != current.size) save(kept)
    }

    /** Restore a just-cleared clipboard snapshot for the one-tap Undo. */
    fun restore(entries: List<ClipEntry>) = save(entries.take(MAX_ENTRIES))

    fun clearAll() = save(emptyList())

    // --- Deleted-current-clip suppression ---------------------------------
    // Deleting (or clearing) the entry that is still the system clipboard
    // used to resurrect it instantly: rebuilding the panel re-captures the
    // current clip. Remember what was deleted so capture skips it until
    // the clipboard actually changes (or the user copies it again, which
    // arrives via the clipboard listener and clears the suppression).
    fun suppressedText(): String? = sp.getString(KEY_SUPPRESSED_TEXT, null)
    fun suppressedImage(): String? = sp.getString(KEY_SUPPRESSED_IMG, null)
    /** When suppression was set; 0 for legacy entries (expired). */
    fun suppressedAt(): Long = sp.getLong(KEY_SUPPRESSED_AT, 0L)
    fun suppress(text: String?, imageUri: String?) {
        sp.edit()
            .putString(KEY_SUPPRESSED_TEXT, text?.trim()?.ifEmpty { null })
            .putString(KEY_SUPPRESSED_IMG, imageUri)
            .putLong(KEY_SUPPRESSED_AT, System.currentTimeMillis())
            .apply()
    }
    fun clearSuppression() {
        sp.edit().remove(KEY_SUPPRESSED_TEXT).remove(KEY_SUPPRESSED_IMG)
            .remove(KEY_SUPPRESSED_AT).apply()
    }

    private fun save(entries: List<ClipEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().put("t", e.text).put("p", e.pinned).put("ts", e.time).put("img", e.imageUri ?: ""))
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object {
        private const val KEY = "clips"
        private const val KEY_SUPPRESSED_TEXT = "suppressed_text"
        private const val KEY_SUPPRESSED_IMG = "suppressed_img"
        private const val KEY_SUPPRESSED_AT = "suppressed_at"
        private const val MAX_ENTRIES = 50
    }
}

/** Recently typed words, used to boost suggestions. Stored locally only.
 *  Words the user added on purpose in Settings -> Personal dictionary
 *  are flagged custom and always rank ahead of auto-learned words. */
class RecentWords(context: Context) {
    private val sp = context.getSharedPreferences("linka_words", Context.MODE_PRIVATE)

    private fun readList(key: String): List<String> {
        val raw = sp.getString(key, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optString(it).ifEmpty { null } }
    }

    private fun writeList(key: String, words: List<String>) {
        val arr = JSONArray()
        words.distinctBy { it.lowercase() }.take(MAX_WORDS).forEach { arr.put(it) }
        sp.edit().putString(key, arr.toString()).apply()
    }

    /** Custom words first, then learned, de-duplicated. */
    fun all(): List<String> =
        PersonalDictionaryLogic.entries(readList(KEY), customWords())
            .map { it.word }

    fun customWords(): List<String> = readList(KEY_CUSTOM)

    fun isCustom(word: String): Boolean =
        customWords().any { it.equals(word, ignoreCase = true) }

    fun learn(word: String) {
        val w = word.trim()
        if (w.length < 2 || w.length > 40) return
        // Typing a custom word must not demote it into the learned list.
        if (isCustom(w)) return
        writeList(KEY, listOf(w) + readList(KEY).filter {
            !it.equals(w, ignoreCase = true)
        })
    }

    /** Add a word on purpose; it ranks ahead of learned words. */
    fun addCustom(word: String): Boolean {
        val w = PersonalDictionaryLogic.validate(word) ?: return false
        writeList(KEY_CUSTOM, listOf(w) + customWords().filter {
            !it.equals(w, ignoreCase = true)
        })
        writeList(KEY, readList(KEY).filter {
            !it.equals(w, ignoreCase = true)
        })
        return true
    }

    /** Edit a word in place, keeping its custom/learned status. */
    fun rename(old: String, new: String): Boolean {
        val w = PersonalDictionaryLogic.validate(new) ?: return false
        return if (isCustom(old)) {
            writeList(KEY_CUSTOM,
                PersonalDictionaryLogic.renamed(customWords(), old, w))
            writeList(KEY, readList(KEY).filter {
                !it.equals(w, ignoreCase = true)
            })
            true
        } else if (readList(KEY).any { it.equals(old, ignoreCase = true) }) {
            writeList(KEY,
                PersonalDictionaryLogic.renamed(readList(KEY), old, w))
            true
        } else false
    }

    fun clear() = sp.edit().remove(KEY).remove(KEY_CUSTOM).apply()

    /** Forget one learned word (MBoard: hold a suggestion to forget it). */
    fun forget(word: String): Boolean {
        val before = all()
        writeList(KEY, readList(KEY).filter {
            !it.equals(word, ignoreCase = true)
        })
        writeList(KEY_CUSTOM, customWords().filter {
            !it.equals(word, ignoreCase = true)
        })
        return all().size != before.size
    }

    fun replaceAll(words: List<String>) {
        // Keep the custom flag only for words still present.
        val kept = words.map { it.lowercase() }.toSet()
        writeList(KEY_CUSTOM, customWords().filter {
            it.lowercase() in kept
        })
        writeList(KEY, words)
    }

    fun replaceCustom(words: List<String>) {
        val valid = words.mapNotNull { PersonalDictionaryLogic.validate(it) }
        writeList(KEY_CUSTOM, valid)
        val custom = valid.map { it.lowercase() }.toSet()
        writeList(KEY, readList(KEY).filter { it.lowercase() !in custom })
    }

    companion object {
        private const val KEY = "recent_words"
        private const val KEY_CUSTOM = "custom_words"
        private const val MAX_WORDS = 300
    }
}

/**
 * Saved Text: reusable snippets (replies, address, links) the user keeps
 * on purpose, separate from clipboard history. Inspired by MBoard's
 * Saved Text; implemented independently. Stored locally only.
 */
class SavedTextStore(context: Context) {
    private val sp = context.getSharedPreferences("linka_saved", Context.MODE_PRIVATE)

    fun all(): List<ClipEntry> {
        val raw = sp.getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = ArrayList<ClipEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("t")
            if (text.isNotEmpty()) out.add(ClipEntry(text, o.optBoolean("p"), o.optLong("ts")))
        }
        return out.sortedWith(
            compareByDescending<ClipEntry> { it.pinned }.thenByDescending { it.time }
        )
    }

    fun add(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 5000) return
        if (all().any { it.text == trimmed }) return
        save((listOf(ClipEntry(trimmed, false, System.currentTimeMillis())) + all()).take(100))
    }

    fun togglePin(text: String) =
        save(all().map { if (it.text == text) it.copy(pinned = !it.pinned) else it })

    fun remove(text: String) = save(all().filter { it.text != text })

    fun replaceAll(entries: List<ClipEntry>) = save(entries.distinctBy { it.text }.take(200))

    private fun save(entries: List<ClipEntry>) {
        val arr = JSONArray()
        for (e in entries) arr.put(JSONObject().put("t", e.text).put("p", e.pinned).put("ts", e.time))
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object { private const val KEY = "saved_text" }
}

/** Learned word pairs for next-word suggestions. Local only. */
class BigramStore(context: Context) {
    private val sp = context.getSharedPreferences("linka_bigrams", Context.MODE_PRIVATE)
    fun learn(prev: String, next: String) {
        val key = prev.lowercase()
        val cur = nextFor(key).toMutableList()
        cur.remove(next); cur.add(0, next)
        val arr = JSONArray(); cur.take(6).forEach { arr.put(it) }
        sp.edit().putString(key, arr.toString()).apply()
    }
    fun nextFor(prev: String): List<String> {
        val raw = sp.getString(prev.lowercase(), "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optString(it).ifEmpty { null } }
    }
    fun clear() = sp.edit().clear().apply()
    fun allMap(): Map<String, List<String>> =
        sp.all.keys.associateWith { nextFor(it) }.filterValues { it.isNotEmpty() }
}

/** Recently used emoji, most recent first. */
class EmojiRecents(context: Context) {
    private val sp = context.getSharedPreferences("linka_emoji", Context.MODE_PRIVATE)
    fun all(): List<String> {
        val raw = sp.getString("recent", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optString(it).ifEmpty { null } }
    }
    fun add(emoji: String) {
        val next = (listOf(emoji) + all().filter { it != emoji }).take(40)
        val arr = JSONArray(); next.forEach { arr.put(it) }
        sp.edit().putString("recent", arr.toString()).apply()
    }
    fun replaceAll(emojis: List<String>) {
        val arr = JSONArray()
        emojis.distinct().take(40).forEach { arr.put(it) }
        sp.edit().putString("recent", arr.toString()).apply()
    }
}

/** Recently inserted GIFs, newest first; saved locally so the tab works offline. */
class GifRecents(context: Context) {
    private val sp = context.getSharedPreferences("linka_gif_recents", Context.MODE_PRIVATE)

    fun all(): List<GifClient.GifItem> {
        val raw = sp.getString("recent", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { index ->
            val o = arr.optJSONObject(index) ?: return@mapNotNull null
            val id = o.optString("id")
            val title = o.optString("title")
            val preview = o.optString("preview")
            val full = o.optString("full")
            val page = o.optString("page")
            if (id.isBlank() || preview.isBlank() || full.isBlank()) return@mapNotNull null
            val alt = o.optJSONArray("alt")?.let { values ->
                (0 until values.length()).mapNotNull { values.optString(it).ifBlank { null } }
            }.orEmpty()
            GifClient.GifItem(id, title, preview, full, alt, page,
                o.optInt("w"), o.optInt("h"))
        }
    }

    fun add(item: GifClient.GifItem) {
        val next = (listOf(item) + all().filterNot { it.id == item.id }).take(30)
        val arr = JSONArray()
        next.forEach { gif ->
            arr.put(JSONObject().apply {
                put("id", gif.id)
                put("title", gif.title)
                put("preview", gif.previewUrl)
                put("full", gif.fullUrl)
                put("alt", JSONArray().apply { gif.altUrls.forEach { put(it) } })
                put("page", gif.pageUrl)
                put("w", gif.width)
                put("h", gif.height)
            })
        }
        sp.edit().putString("recent", arr.toString()).apply()
    }
}

/**
 * Text shortcuts: type the trigger + Space to expand. Case-sensitive
 * (Samsung-style, via GboardSamsung): "Omw" and "omw" can differ;
 * an exact-case match wins, with a lowercase fallback so shortcuts
 * saved before v1.54 (stored lowercase) keep working.
 */
class ShortcutStore(context: Context) {
    private val sp = context.getSharedPreferences("linka_shortcuts", Context.MODE_PRIVATE)
    fun all(): Map<String, String> =
        sp.all.entries.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    fun get(trigger: String): String? =
        sp.getString(trigger, null) ?: sp.getString(trigger.lowercase(), null)
    fun put(trigger: String, expansion: String) =
        sp.edit().putString(trigger.trim(), expansion).apply()
    fun remove(trigger: String) = sp.edit().remove(trigger).apply()
}

/**
 * Mini-notepad notes : written inside the keyboard, kept
 * on-device, available in every app. Rules in NotepadLogic.
 */
class NoteStore(context: Context) {
    private val sp = context.getSharedPreferences("linka_notes", Context.MODE_PRIVATE)

    fun all(): List<Note> {
        val raw = sp.getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = ArrayList<Note>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("t")
            if (text.isNotEmpty()) {
                out.add(Note(o.optLong("id"), text, o.optLong("ts")))
            }
        }
        return NotepadLogic.sorted(out)
    }

    /** Creates ([id] null) or updates a note; returns the saved list. */
    fun upsert(id: Long?, text: String): List<Note> {
        val next = NotepadLogic.upsert(all(), id, text, System.currentTimeMillis())
        save(next)
        return next
    }

    fun remove(id: Long) = save(NotepadLogic.delete(all(), id))

    fun replaceAll(notes: List<Note>) =
        save(NotepadLogic.sorted(notes).take(NotepadLogic.MAX_NOTES))

    private fun save(notes: List<Note>) {
        val arr = JSONArray()
        for (n in notes) {
            arr.put(JSONObject().put("id", n.id).put("t", n.text).put("ts", n.updatedAt))
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object { private const val KEY = "notes" }
}

/** Plain-text snippets (title + body), on-device only. */
class SnippetStore(context: Context) {
    private val sp = context.getSharedPreferences("linka_snippets", Context.MODE_PRIVATE)

    fun all(): List<Snippet> {
        val raw = sp.getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = ArrayList<Snippet>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val body = o.optString("b")
            if (body.isNotEmpty()) {
                out.add(Snippet(o.optLong("id"),
                    SnippetLogic.titleFor(o.optString("t"), body),
                    body, o.optLong("ts")))
            }
        }
        return SnippetLogic.sorted(out)
    }

    fun upsert(id: Long?, title: String, body: String): List<Snippet> {
        val next = SnippetLogic.upsert(
            all(), id, title, body, System.currentTimeMillis())
        save(next)
        return next
    }

    fun remove(id: Long) = save(SnippetLogic.delete(all(), id))

    fun replaceAll(snippets: List<Snippet>) =
        save(SnippetLogic.sorted(snippets).take(SnippetLogic.MAX_SNIPPETS))

    private fun save(snippets: List<Snippet>) {
        val arr = JSONArray()
        for (s in snippets) {
            arr.put(JSONObject().put("id", s.id).put("t", s.title)
                .put("b", s.body).put("ts", s.updatedAt))
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object { private const val KEY = "snippets" }
}

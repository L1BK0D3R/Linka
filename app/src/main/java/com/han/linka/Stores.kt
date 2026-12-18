package com.han.linka

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One clipboard-history entry. */
data class ClipEntry(val text: String, val pinned: Boolean, val time: Long)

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
            if (text.isNotEmpty()) {
                out.add(ClipEntry(text, o.optBoolean("p"), o.optLong("ts")))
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

    fun togglePin(text: String) {
        save(all().map { if (it.text == text) it.copy(pinned = !it.pinned) else it })
    }

    fun remove(text: String) = save(all().filter { it.text != text })

    fun clearUnpinned() = save(all().filter { it.pinned })

    private fun save(entries: List<ClipEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().put("t", e.text).put("p", e.pinned).put("ts", e.time))
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object {
        private const val KEY = "clips"
        private const val MAX_ENTRIES = 50
    }
}

/** Recently typed words, used to boost suggestions. Stored locally only. */
class RecentWords(context: Context) {
    private val sp = context.getSharedPreferences("linka_words", Context.MODE_PRIVATE)

    fun all(): List<String> {
        val raw = sp.getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optString(it).ifEmpty { null } }
    }

    fun learn(word: String) {
        val w = word.trim()
        if (w.length < 2 || w.length > 40) return
        val next = ArrayList<String>()
        next.add(w)
        next.addAll(all().filter { !it.equals(w, ignoreCase = true) })
        val arr = JSONArray()
        next.take(MAX_WORDS).forEach { arr.put(it) }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    fun clear() = sp.edit().remove(KEY).apply()

    companion object {
        private const val KEY = "recent_words"
        private const val MAX_WORDS = 200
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

    private fun save(entries: List<ClipEntry>) {
        val arr = JSONArray()
        for (e in entries) arr.put(JSONObject().put("t", e.text).put("p", e.pinned).put("ts", e.time))
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object { private const val KEY = "saved_text" }
}

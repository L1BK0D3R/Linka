package com.han.linka

/**
 * Clipboard panel search (v2.73): filter history entries as the
 * user types in the panel's search field. Pure logic so the
 * matching rules are unit-tested without Android.
 *
 * Rules: blank query matches everything; otherwise every
 * whitespace-separated token must appear in the entry
 * (case-insensitive substring, so Myanmar text matches as typed
 * and multi-word queries narrow instead of widening). Photo
 * entries have no text, so they match the words a user would
 * type for them ("photo", "image", "picture").
 */
object ClipboardSearchLogic {

    private val PHOTO_WORDS = "photo image picture"

    fun matches(text: String, imageUri: String?, query: String): Boolean {
        val tokens = query.trim().lowercase()
            .split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        val haystack = buildString {
            append(text.lowercase())
            if (imageUri != null) {
                append(' ')
                append(PHOTO_WORDS)
            }
        }
        return tokens.all { it in haystack }
    }

    /** Entries matching [query], order (pinned first) preserved. */
    fun <T> filter(
        entries: List<T>, query: String,
        text: (T) -> String, imageUri: (T) -> String?
    ): List<T> =
        if (query.isBlank()) entries
        else entries.filter { matches(text(it), imageUri(it), query) }
}

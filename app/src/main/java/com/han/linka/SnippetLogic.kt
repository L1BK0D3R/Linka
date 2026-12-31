package com.han.linka

/** One plain-text snippet. [id] is stable across edits. */
data class Snippet(
    val id: Long, val title: String, val body: String, val updatedAt: Long
)

/**
 * Pure snippet rules (v2.35), modelled on WMKeyboard's snippets:
 * named reusable text blocks, tap to insert. Variables expand
 * on insert (Han asked for WMKeyboard-style snippet variables,
 * overriding the v2.07 removal for snippets only): {date}
 * {time} {day} {datetime} {year} {clipboard}/{clip}.
 * {date} is DD-MM-YYYY (01-01-2027); {datetime} adds HH:mm. Unknown
 * {tokens} stay literal; {{date}} escapes to {date}.
 * Distinct from Saved text (unnamed one-liners) and Notepad
 * (drafts): snippets have a title + body and their own store.
 * Persistence lives in SnippetStore (Stores.kt).
 */
object SnippetLogic {

    const val MAX_SNIPPETS = 100
    const val MAX_TITLE_LENGTH = 60
    const val MAX_BODY_LENGTH = 5000

    fun sorted(snippets: List<Snippet>): List<Snippet> =
        snippets.sortedByDescending { it.updatedAt }

    /** Title fallback: first line/words of the body. */
    fun titleFor(title: String, body: String): String {
        val t = title.trim().replace(Regex("\\s+"), " ")
        if (t.isNotEmpty()) return t.take(MAX_TITLE_LENGTH)
        val first = body.trim().lineSequence().firstOrNull()?.trim().orEmpty()
        return first.take(MAX_TITLE_LENGTH).ifBlank { "Snippet" }
    }

    /**
     * Inserts or updates a snippet. [id] null/unknown creates;
     * known [id] replaces title/body and moves it to the top.
     * Blank/oversized body leaves the list unchanged.
     */
    fun upsert(
        snippets: List<Snippet>, id: Long?,
        title: String, body: String, now: Long
    ): List<Snippet> {
        val trimmedBody = body.trim()
        if (trimmedBody.isEmpty() || trimmedBody.length > MAX_BODY_LENGTH) {
            return sorted(snippets)
        }
        val cleanTitle = titleFor(title, trimmedBody)
        val existing = id?.let { wanted ->
            snippets.firstOrNull { it.id == wanted }
        }
        val snippet = if (existing != null) {
            existing.copy(title = cleanTitle, body = trimmedBody,
                updatedAt = now)
        } else {
            var newId = now
            val used = snippets.mapTo(HashSet()) { it.id }
            while (newId in used) newId++
            Snippet(newId, cleanTitle, trimmedBody, now)
        }
        return sorted(listOf(snippet) +
            snippets.filter { it.id != snippet.id }).take(MAX_SNIPPETS)
    }

    fun delete(snippets: List<Snippet>, id: Long): List<Snippet> =
        sorted(snippets.filter { it.id != id })

    /** Variables offered in the snippet editor picker. */
    val VARIABLES: List<String> = listOf(
        "{date}", "{time}", "{day}", "{datetime}", "{year}",
        "{clipboard}")

    /**
     * Expand snippet variables at insert time. [clipboard] is the
     * current clipboard text ("" if none). Unknown tokens and
     * escaped {{token}} stay literal.
     */
    fun expand(
        body: String, nowMillis: Long, clipboard: String,
        timeZone: java.util.TimeZone = java.util.TimeZone.getDefault()
    ): String {
        fun fmt(pattern: String): String =
            java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                .apply { this.timeZone = timeZone }
                .format(java.util.Date(nowMillis))
        val values = mapOf(
            "date" to fmt("dd-MM-yyyy"),
            "time" to fmt("HH:mm"),
            "day" to fmt("EEEE"),
            "datetime" to fmt("dd-MM-yyyy HH:mm"),
            "year" to fmt("yyyy"),
            "clipboard" to clipboard,
            "clip" to clipboard
        )
        val placeholder = "\u0000"
        var out = body.replace("{{", placeholder)
        out = Regex("\\{([A-Za-z]+)\\}").replace(out) { m ->
            values[m.groupValues[1].lowercase()] ?: m.value
        }
        return out.replace(placeholder, "{")
            .replace("}}", "}")
    }
}

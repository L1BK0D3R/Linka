package com.han.linka

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Variables inside shortcut expansions (Han): a shortcut like
 * "gm -> Good morning! {date} {time}" or "call -> Call me {phone}"
 * is expanded when the shortcut fires. Built-ins: {date}, {time},
 * {day}, {clipboard}. Custom variables are defined in Settings.
 *
 * Expansion is a single left-to-right pass: a value that itself
 * contains "{...}" is inserted verbatim and never re-expanded, so
 * self-referential values cannot loop. Unknown names are left
 * exactly as typed.
 */
object TextVariables {

    val BUILT_INS: Set<String> = setOf("date", "time", "day", "clipboard")

    private val PLACEHOLDER = Regex("""\{([A-Za-z][A-Za-z0-9_]*)\}""")
    private val VALID_NAME = Regex("""[a-z][a-z0-9_]{0,31}""")

    /**
     * Normalizes a user-typed variable name (" Phone ", "{phone}")
     * to its stored form, or null when it cannot be used: empty,
     * starts with a digit, has spaces/symbols, too long, or clashes
     * with a built-in name.
     */
    fun normalizeName(raw: String): String? {
        val name = raw.trim().removeSurrounding("{", "}").trim().lowercase()
        if (!VALID_NAME.matches(name)) return null
        if (name in BUILT_INS) return null
        return name
    }

    /** True when [raw] names a built-in (any case, braces optional). */
    fun isBuiltIn(raw: String): Boolean =
        raw.trim().removeSurrounding("{", "}").trim().lowercase() in BUILT_INS

    /**
     * Expands [template] once. [custom] keys are normalized names;
     * lookup is case-insensitive ("{Phone}" finds "phone").
     * Built-ins win over a custom entry of the same name (Settings
     * refuses to create one, this is belt-and-braces for imports).
     */
    fun expand(
        template: String,
        custom: Map<String, String>,
        builtIns: Map<String, String>
    ): String {
        if ('{' !in template) return template
        val customByLower = HashMap<String, String>(custom.size)
        for ((k, v) in custom) customByLower[k.lowercase()] = v
        return PLACEHOLDER.replace(template) { match ->
            val key = match.groupValues[1].lowercase()
            builtIns[key] ?: customByLower[key] ?: match.value
        }
    }

    /** Built-in values for [nowMs]; clipboard may be empty. */
    fun builtInValues(
        nowMs: Long,
        clipboard: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Map<String, String> {
        fun fmt(pattern: String): String =
            SimpleDateFormat(pattern, Locale.ENGLISH)
                .apply { this.timeZone = timeZone }
                .format(Date(nowMs))
        return mapOf(
            "date" to fmt("d MMM yyyy"),
            "time" to fmt("h:mm a"),
            "day" to fmt("EEEE"),
            "clipboard" to clipboard
        )
    }
}

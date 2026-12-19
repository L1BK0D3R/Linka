package com.han.linka

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Extension system (trial, FlorisBoard-inspired): an extension is a
 * .zip (or single .json) file the user imports in Settings — no code,
 * just data:
 *
 *   extension.json   manifest: id, name, version, author, description
 *   theme.json       optional colors (hex): background, keyBackground,
 *                    specialKeyBackground, keyText, mutedText, accent,
 *                    accentContainer, onAccentContainer, outline, dark.
 *                    Light/dark variants: { "light": {colors...},
 *                    "dark": {colors...} } — the variant matching the
 *                    current theme mode (System/Light/Dark/AMOLED)
 *                    applies automatically. Top-level colors are
 *                    shared by both variants; a flat theme (no
 *                    light/dark keys) applies in both modes.
 *   layout.json      optional { "name": ..., "rows": [[key, ...], ...] }
 *                    where a key is "q" or
 *                    {"label":"q","output":"q","weight":1,
 *                     "secondary":"1","hold":["á"],
 *                     "type":"char|shift|backspace|space|enter|
 *                             symbols|letters|emoji|switch_lang"}
 *   dictionary.json  optional ["word", ...] or {"words":[...]}
 *   dictionary.txt   optional one word per line
 *
 * A single .json file with {manifest/theme/layout/dictionary} keys
 * (or manifest fields at top level) works too.
 *
 * Imported extensions live as one normalized JSON per extension in
 * filesDir/extensions/. Enabled ones apply: theme colors override
 * the palette, a layout replaces the English layout, dictionary
 * words join suggestions/autocorrect. Everything is validated and
 * size-capped; extensions can never run code.
 */
object ExtensionStore {

    data class Ext(
        val id: String, val name: String, val version: String,
        val author: String, val description: String,
        val hasTheme: Boolean, val hasLayout: Boolean,
        val themeKind: String = "Theme",
        val dictionaryWords: Int, val enabled: Boolean
    ) {
        val kinds: String get() = listOfNotNull(
            if (hasTheme) themeKind else null,
            if (hasLayout) "Layout" else null,
            if (dictionaryWords > 0) "Dictionary ($dictionaryWords)" else null
        ).joinToString(" • ").ifEmpty { "Empty" }
    }

    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_WORDS = 20_000
    private val ID_RE = Regex("[a-z0-9][a-z0-9._-]{1,63}")

    private fun dir(context: Context): File =
        File(context.filesDir, "extensions").apply { mkdirs() }

    private fun enabledIds(context: Context): Set<String> =
        context.getSharedPreferences("linka_extensions", Context.MODE_PRIVATE)
            .getStringSet("enabled", emptySet()) ?: emptySet()

    fun setEnabled(context: Context, id: String, on: Boolean) {
        val next = enabledIds(context).toMutableSet()
        if (on) next.add(id) else next.remove(id)
        context.getSharedPreferences("linka_extensions", Context.MODE_PRIVATE)
            .edit().putStringSet("enabled", next).apply()
    }

    fun delete(context: Context, id: String) {
        File(dir(context), "$id.json").delete()
        setEnabled(context, id, false)
    }

    private fun readAll(context: Context): List<JSONObject> =
        (dir(context).listFiles { f -> f.extension == "json" } ?: emptyArray())
            .mapNotNull { f ->
                try { JSONObject(f.readText()) } catch (e: Exception) { null }
            }

    fun list(context: Context): List<Ext> {
        val enabled = enabledIds(context)
        return readAll(context).mapNotNull { root ->
            val m = root.optJSONObject("manifest") ?: return@mapNotNull null
            val id = m.optString("id")
            if (id.isEmpty()) return@mapNotNull null
            Ext(
                id = id,
                name = m.optString("name", id),
                version = m.optString("version", "1.0"),
                author = m.optString("author"),
                description = m.optString("description"),
                hasTheme = root.has("theme"),
                themeKind = root.optJSONObject("theme")?.let { t ->
                    val l = t.optJSONObject("light") != null
                    val d = t.optJSONObject("dark") != null
                    when {
                        l && d -> "Theme (light+dark)"
                        l -> "Theme (light)"
                        d -> "Theme (dark)"
                        else -> "Theme"
                    }
                } ?: "Theme",
                hasLayout = root.has("layout"),
                dictionaryWords = root.optJSONArray("dictionary")?.length() ?: 0,
                enabled = id in enabled
            )
        }.sortedBy { it.name.lowercase() }
    }

    /**
     * Imports [bytes] (.zip or .json), validates, stores normalized.
     * Returns a user-facing summary. Throws with a readable message.
     */
    fun import(context: Context, bytes: ByteArray): String {
        require(bytes.isNotEmpty()) { "Empty file" }
        require(bytes.size <= MAX_BYTES) { "File too large (max 2 MB)" }
        val root = if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() &&
            bytes[1] == 'K'.code.toByte()) parseZip(bytes)
            else normalize(JSONObject(String(bytes, Charsets.UTF_8)))
        val manifest = root.getJSONObject("manifest")
        val id = manifest.getString("id").lowercase()
        require(ID_RE.matches(id)) {
            "Manifest id must be lowercase letters/digits/._- (2-64 chars)"
        }
        manifest.put("id", id)
        require(root.has("theme") || root.has("layout") ||
            (root.optJSONArray("dictionary")?.length() ?: 0) > 0) {
            "Extension has no theme, layout or dictionary"
        }
        File(dir(context), "$id.json").writeText(root.toString())
        setEnabled(context, id, true)
        val ext = list(context).first { it.id == id }
        return "Extension \"${ext.name}\" imported & enabled (${ext.kinds})"
    }

    private fun parseZip(bytes: ByteArray): JSONObject {
        var manifest: JSONObject? = null
        var theme: JSONObject? = null
        var layout: JSONObject? = null
        var dictionary: JSONArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            var total = 0
            while (entry != null) {
                val name = entry.name.substringAfterLast('/').lowercase()
                val data = zip.readBytes()
                total += data.size
                require(total <= MAX_BYTES) { "Extension too large (max 2 MB)" }
                when (name) {
                    "extension.json", "manifest.json" ->
                        manifest = JSONObject(String(data, Charsets.UTF_8))
                    "theme.json" -> theme = JSONObject(String(data, Charsets.UTF_8))
                    "layout.json" -> layout = JSONObject(String(data, Charsets.UTF_8))
                    "dictionary.json" -> dictionary =
                        wordsFromJson(String(data, Charsets.UTF_8))
                    "dictionary.txt" -> dictionary = JSONArray().apply {
                        String(data, Charsets.UTF_8).lines()
                            .map { it.trim() }.filter { it.isNotEmpty() }
                            .take(MAX_WORDS).forEach { put(it) }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val m = manifest ?: throw IllegalArgumentException(
            "Zip needs extension.json (manifest with id + name)")
        return normalize(JSONObject().apply {
            put("manifest", m)
            theme?.let { put("theme", it) }
            layout?.let { put("layout", it) }
            dictionary?.let { put("dictionary", it) }
        })
    }

    private fun wordsFromJson(text: String): JSONArray {
        val trimmed = text.trim()
        if (trimmed.startsWith("[")) return JSONArray(trimmed)
        val obj = JSONObject(trimmed)
        return obj.optJSONArray("words") ?: JSONArray()
    }

    /** Accepts {manifest,theme,layout,dictionary} or flat manifest +
     *  theme/layout/dictionary keys; validates + caps everything. */
    private fun normalize(input: JSONObject): JSONObject {
        val manifest = input.optJSONObject("manifest") ?: JSONObject().apply {
            for (k in listOf("id", "name", "version", "author", "description"))
                if (input.has(k)) put(k, input.get(k))
        }
        require(manifest.optString("id").isNotEmpty()) {
            "Manifest needs an \"id\""
        }
        if (manifest.optString("name").isEmpty())
            manifest.put("name", manifest.getString("id"))
        val out = JSONObject().put("manifest", manifest)
        input.optJSONObject("theme")?.let { out.put("theme", cleanTheme(it)) }
        input.optJSONObject("layout")?.let { out.put("layout", cleanLayout(it)) }
        val dict = when (val d = input.opt("dictionary")) {
            is JSONArray -> d
            is JSONObject -> d.optJSONArray("words") ?: JSONArray()
            else -> null
        }
        if (dict != null) {
            val words = JSONArray()
            val seen = HashSet<String>()
            for (i in 0 until minOf(dict.length(), MAX_WORDS)) {
                val w = dict.optString(i).trim()
                if (w.length in 1..40 && seen.add(w.lowercase())) words.put(w)
            }
            if (words.length() > 0) out.put("dictionary", words)
        }
        return out
    }

    private val THEME_COLORS = listOf(
        "background", "keyBackground", "specialKeyBackground", "keyText",
        "mutedText", "accent", "accentContainer", "onAccentContainer",
        "outline", "onAccent")

    private fun cleanThemeColors(theme: JSONObject): JSONObject {
        val out = JSONObject()
        for (k in THEME_COLORS) {
            val v = theme.optString(k)
            if (v.isNotEmpty()) {
                parseColor(v) // validate; throws readable error
                out.put(k, v)
            }
        }
        return out
    }

    /**
     * Flat theme: colors at top level (+ optional "dark" boolean).
     * Variant theme: "light"/"dark" objects of colors; top-level
     * colors are shared and each variant overrides them.
     */
    private fun cleanTheme(theme: JSONObject): JSONObject {
        val out = cleanThemeColors(theme)
        var variants = 0
        for (mode in listOf("light", "dark")) {
            val variant = theme.optJSONObject(mode) ?: continue
            val cleaned = cleanThemeColors(variant)
            require(cleaned.length() > 0) {
                "theme.json \"$mode\" variant has no valid colors"
            }
            out.put(mode, cleaned)
            variants++
        }
        if (variants == 0 && theme.has("dark"))
            out.put("dark", theme.optBoolean("dark"))
        require(out.length() > 0) { "theme.json has no valid colors" }
        return out
    }

    fun parseColor(value: String): Int = try {
        Color.parseColor(value.trim())
    } catch (e: Exception) {
        throw IllegalArgumentException("Bad color \"$value\" (use #RRGGBB)")
    }

    private val KEY_TYPES = mapOf(
        "char" to KeyType.CHAR, "shift" to KeyType.SHIFT,
        "backspace" to KeyType.BACKSPACE, "space" to KeyType.SPACE,
        "enter" to KeyType.ENTER, "symbols" to KeyType.SYMBOLS,
        "more_symbols" to KeyType.MORE_SYMBOLS, "letters" to KeyType.LETTERS,
        "emoji" to KeyType.EMOJI, "switch_lang" to KeyType.SWITCH_LANG)

    private fun cleanLayout(layout: JSONObject): JSONObject {
        val rows = layout.optJSONArray("rows")
            ?: throw IllegalArgumentException("layout.json needs \"rows\"")
        require(rows.length() in 1..8) { "Layout must have 1-8 rows" }
        for (r in 0 until rows.length()) {
            val row = rows.optJSONArray(r)
                ?: throw IllegalArgumentException("Layout row ${r + 1} is not a list")
            require(row.length() in 1..15) {
                "Layout row ${r + 1} must have 1-15 keys"
            }
            for (c in 0 until row.length()) {
                val key = row.opt(c)
                require(key is String || key is JSONObject) {
                    "Layout key must be a string or object"
                }
                if (key is JSONObject) {
                    val type = key.optString("type", "char").lowercase()
                    require(type in KEY_TYPES) { "Unknown key type \"$type\"" }
                    require(key.optString("label").isNotEmpty() ||
                        type != "char") { "Char key needs a label" }
                }
            }
        }
        return layout
    }

    // ------------------------------------------------------------ apply

    private fun enabledRoots(context: Context): List<JSONObject> {
        val enabled = enabledIds(context)
        return readAll(context).filter {
            it.optJSONObject("manifest")?.optString("id") in enabled
        }
    }

    /**
     * Theme color overrides from the first enabled theme extension.
     * [dark] is the current resolved mode: a theme with light/dark
     * variants auto-switches to the matching one (shared top-level
     * colors underneath); a single-variant or flat theme applies
     * as-is in both modes.
     */
    fun activeTheme(
        context: Context, dark: Boolean
    ): Pair<Map<String, Int>, Boolean?>? {
        val theme = enabledRoots(context)
            .firstNotNullOfOrNull { it.optJSONObject("theme") } ?: return null
        val variantName = if (dark) "dark" else "light"
        val variant = theme.optJSONObject(variantName)
            ?: theme.optJSONObject(if (dark) "light" else "dark")
        val colors = HashMap<String, Int>()
        for (k in THEME_COLORS) {
            val v = theme.optString(k)
            if (v.isNotEmpty()) colors[k] = parseColor(v)
        }
        if (variant != null) for (k in THEME_COLORS) {
            val v = variant.optString(k)
            if (v.isNotEmpty()) colors[k] = parseColor(v)
        }
        val darkFlag = when {
            variant != null && theme.has(variantName) -> dark
            variant != null -> !dark // only the other variant exists
            theme.has("dark") -> theme.optBoolean("dark")
            else -> null
        }
        return colors to darkFlag
    }

    /**
     * Rows from the first enabled layout extension, or null. Replaces
     * the English layout; single letters follow Shift. A standard
     * bottom row is appended when the layout has no Space key.
     */
    fun activeLayout(context: Context, shifted: Boolean): List<List<KeyDef>>? {
        val layout = enabledRoots(context)
            .firstNotNullOfOrNull { it.optJSONObject("layout") } ?: return null
        val rowsJson = layout.optJSONArray("rows") ?: return null
        var hasSpace = false
        val rows = ArrayList<List<KeyDef>>()
        for (r in 0 until rowsJson.length()) {
            val rowJson = rowsJson.optJSONArray(r) ?: continue
            val row = ArrayList<KeyDef>()
            for (c in 0 until rowJson.length()) {
                val key = when (val raw = rowJson.opt(c)) {
                    is String -> KeyDef(shiftLabel(raw, shifted),
                        output = shiftLabel(raw, shifted))
                    is JSONObject -> {
                        val type = KEY_TYPES[raw.optString("type", "char")
                            .lowercase()] ?: KeyType.CHAR
                        val label = raw.optString("label")
                        val output = raw.optString("output", label)
                        KeyDef(
                            label = if (type == KeyType.CHAR)
                                shiftLabel(label, shifted) else label,
                            type = type,
                            output = if (type == KeyType.CHAR)
                                shiftLabel(output, shifted) else output,
                            weight = raw.optDouble("weight", 1.0)
                                .toFloat().coerceIn(0.4f, 6f),
                            secondary = raw.optString("secondary")
                                .ifEmpty { null },
                            hold = raw.optJSONArray("hold")?.let { h ->
                                (0 until h.length()).map { h.optString(it) }
                                    .filter { it.isNotEmpty() }
                            } ?: emptyList()
                        )
                    }
                    else -> continue
                }
                if (key.type == KeyType.SPACE) hasSpace = true
                row.add(key)
            }
            if (row.isNotEmpty()) rows.add(row)
        }
        if (rows.isEmpty()) return null
        if (!hasSpace) rows.add(listOf(
            KeyDef("?123", KeyType.SYMBOLS, weight = 1.4f),
            KeyDef("😀", KeyType.EMOJI, weight = 0.9f),
            KeyDef(",", weight = 0.8f),
            KeyDef("🌐", KeyType.SWITCH_LANG, weight = 1.0f),
            KeyDef("English", KeyType.SPACE, weight = 3.2f),
            KeyDef(".", weight = 0.9f),
            KeyDef("⏎", KeyType.ENTER, weight = 1.4f)
        ))
        return rows
    }

    private fun shiftLabel(s: String, shifted: Boolean): String =
        if (shifted && s.length == 1 && s[0].isLetter())
            s.uppercase() else s

    /** All words from enabled dictionary extensions. */
    fun dictionaryWords(context: Context): List<String> {
        val out = LinkedHashSet<String>()
        for (root in enabledRoots(context)) {
            val arr = root.optJSONArray("dictionary") ?: continue
            for (i in 0 until arr.length()) {
                val w = arr.optString(i)
                if (w.isNotEmpty()) out.add(w)
            }
        }
        return out.toList()
    }

    // ------------------------------------------------------------ sample

    /** A working sample extension (.zip bytes) users can export,
     *  unzip, edit and re-import: teal theme + Dvorak-ish layout +
     *  a few dictionary words. */
    fun sampleZip(): ByteArray {
        val manifest = JSONObject()
            .put("id", "sample.teal-dvorak")
            .put("name", "Sample: Teal (light+dark) + Dvorak")
            .put("version", "1.0")
            .put("author", "Linka")
            .put("description",
                "Trial extension — edit the JSON files and re-import.")
        // Light + dark variants: auto-switches with the theme mode.
        // Top-level colors (accent here) are shared by both.
        val theme = JSONObject()
            .put("accent", "#0D9488")
            .put("light", JSONObject()
                .put("background", "#E6F4F1").put("keyBackground", "#FFFFFF")
                .put("specialKeyBackground", "#CFE8E2")
                .put("keyText", "#0B2027").put("mutedText", "#5B7A74")
                .put("accentContainer", "#99F6E4")
                .put("onAccentContainer", "#134E4A")
                .put("outline", "#B7D8D1"))
            .put("dark", JSONObject()
                .put("background", "#0B2027").put("keyBackground", "#173A45")
                .put("specialKeyBackground", "#102E38")
                .put("keyText", "#E6F4F1").put("mutedText", "#8FB8B2")
                .put("accent", "#2DD4BF").put("accentContainer", "#134E4A")
                .put("onAccentContainer", "#CCFBF1")
                .put("outline", "#1E4A56"))
        fun key(label: String, type: String = "char", weight: Double = 1.0,
                secondary: String? = null) = JSONObject()
            .put("label", label).put("type", type).put("weight", weight)
            .apply { secondary?.let { put("secondary", it) } }
        fun rowOf(s: String) = JSONArray().apply {
            s.forEach { put(it.toString()) }
        }
        val layout = JSONObject().put("name", "Dvorak").put("rows", JSONArray()
            .put(rowOf("',.pyfgcrl"))
            .put(rowOf("aoeuidhtns"))
            .put(JSONArray()
                .put(key("⇧", "shift", 1.5))
                .apply { ";qjkxbmwvz".forEach { put(it.toString()) } }
                .put(key("⌫", "backspace", 1.5))))
        val dictionary = JSONArray(listOf(
            "linka", "extension", "dvorak", "teal", "keyboard",
            "myanmar", "yangon", "doha"))
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun add(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            add("extension.json", manifest.toString(2))
            add("theme.json", theme.toString(2))
            add("layout.json", layout.toString(2))
            add("dictionary.json", dictionary.toString(2))
        }
        return out.toByteArray()
    }
}

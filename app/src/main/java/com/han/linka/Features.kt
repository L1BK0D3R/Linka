package com.han.linka

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Export/import of user data: saved text, shortcuts, learned words. */
object Backup {
    fun export(context: Context): String {
        val root = JSONObject()
        root.put("app", "keyboard-backup")
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())
        val saved = JSONArray()
        for (e in SavedTextStore(context).all()) {
            saved.put(JSONObject().put("t", e.text).put("p", e.pinned).put("ts", e.time))
        }
        root.put("savedText", saved)
        val shortcuts = JSONObject()
        for ((k, v) in ShortcutStore(context).all()) shortcuts.put(k, v)
        root.put("shortcuts", shortcuts)
        val variables = JSONObject()
        for ((k, v) in VariableStore(context).all()) variables.put(k, v)
        root.put("variables", variables)
        val notes = JSONArray()
        for (n in NoteStore(context).all()) {
            notes.put(JSONObject().put("id", n.id).put("t", n.text).put("ts", n.updatedAt))
        }
        root.put("notes", notes)
        val words = JSONArray()
        RecentWords(context).all().forEach { words.put(it) }
        root.put("learnedWords", words)
        val bigrams = JSONObject()
        for ((k, v) in BigramStore(context).allMap()) {
            val arr = JSONArray(); v.forEach { arr.put(it) }
            bigrams.put(k, arr)
        }
        root.put("nextWords", bigrams)
        return root.toString(2)
    }

    /** Merges a backup into current data. Returns a summary line. */
    fun import(context: Context, json: String): String {
        val root = JSONObject(json)
        if (root.optString("app") != "keyboard-backup" &&
            !root.has("savedText") && !root.has("shortcuts")) {
            throw IllegalArgumentException("Not a keyboard backup file")
        }
        var savedCount = 0
        val savedStore = SavedTextStore(context)
        val existingSaved = savedStore.all().map { it.text }.toSet()
        val savedArr = root.optJSONArray("savedText") ?: JSONArray()
        val mergedSaved = savedStore.all().toMutableList()
        for (i in 0 until savedArr.length()) {
            val o = savedArr.optJSONObject(i) ?: continue
            val text = o.optString("t").trim()
            if (text.isEmpty() || text in existingSaved) continue
            mergedSaved.add(ClipEntry(text, o.optBoolean("p"),
                o.optLong("ts", System.currentTimeMillis())))
            savedCount++
        }
        savedStore.replaceAll(mergedSaved.take(200))

        var shortcutCount = 0
        val shortcutStore = ShortcutStore(context)
        val shortcuts = root.optJSONObject("shortcuts")
        if (shortcuts != null) {
            val keys = shortcuts.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = shortcuts.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) {
                    shortcutStore.put(k, v); shortcutCount++
                }
            }
        }

        var variableCount = 0
        val variableStore = VariableStore(context)
        val variables = root.optJSONObject("variables")
        if (variables != null) {
            val keys = variables.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = variables.optString(k)
                if (v.isNotBlank() && variableStore.put(k, v)) variableCount++
            }
        }

        var noteCount = 0
        val noteStore = NoteStore(context)
        val notesArr = root.optJSONArray("notes")
        if (notesArr != null) {
            val existing = noteStore.all()
            val knownIds = existing.map { it.id }.toSet()
            val merged = existing.toMutableList()
            for (i in 0 until notesArr.length()) {
                val o = notesArr.optJSONObject(i) ?: continue
                val text = o.optString("t").trim()
                val id = o.optLong("id")
                if (text.isEmpty() || id in knownIds) continue
                merged.add(Note(id, text,
                    o.optLong("ts", System.currentTimeMillis())))
                noteCount++
            }
            noteStore.replaceAll(merged)
        }

        var wordCount = 0
        val words = RecentWords(context)
        val mergedWords = words.all().toMutableList()
        val wordArr = root.optJSONArray("learnedWords") ?: JSONArray()
        for (i in 0 until wordArr.length()) {
            val w = wordArr.optString(i).trim()
            if (w.length >= 2 && mergedWords.none { it.equals(w, true) }) {
                mergedWords.add(w); wordCount++
            }
        }
        words.replaceAll(mergedWords.take(300))

        val bigrams = BigramStore(context)
        val bigramObj = root.optJSONObject("nextWords")
        if (bigramObj != null) {
            val keys = bigramObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = bigramObj.optJSONArray(k) ?: continue
                for (i in arr.length() - 1 downTo 0) {
                    val next = arr.optString(i)
                    if (next.isNotBlank()) bigrams.learn(k, next)
                }
            }
        }
        return "Imported $savedCount saved text, $shortcutCount shortcuts, "
            "$variableCount variables, $noteCount notes, $wordCount learned words"
    }
}

/** Emoji search by Unicode name + common aliases (love, cat, fire…). */
object EmojiSearch {
    private val categoryNames = listOf(
        "smileys emotion face happy sad", "people body hand person",
        "animals nature animal pet", "food drink fruit eat",
        "travel places car plane", "activities sport game",
        "objects thing tool", "symbols sign", "flags flag country"
    )
    private val aliases: Map<String, List<String>> = mapOf(
        "love" to "❤️ 🥰 😍 💕 💖 💗 💓 💞 😘".split(" "),
        "happy" to "😀 😄 😁 😊 😂 🤣 🥳".split(" "),
        "sad" to "😢 😭 😞 😔 🥺 💔".split(" "),
        "angry" to "😡 😠 🤬 😤".split(" "),
        "laugh" to "😂 🤣 😆 😹".split(" "),
        "cry" to "😢 😭 🥲 😿".split(" "),
        "cat" to "🐱 🐈 😺 😻 🐈‍⬛".split(" "),
        "dog" to "🐶 🐕 🐩 🦮".split(" "),
        "fire" to "🔥 ❤️‍🔥 🧨".split(" "),
        "star" to "⭐ 🌟 ✨ 💫 🤩".split(" "),
        "heart" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💖".split(" "),
        "money" to "💰 💵 💸 🤑 💳 🪙".split(" "),
        "food" to "🍔 🍕 🍜 🍚 🍰 🍎".split(" "),
        "coffee" to "☕ 🍵 🧋".split(" "),
        "beer" to "🍺 🍻 🍷 🥂".split(" "),
        "car" to "🚗 🚙 🚕 🏎️ 🚓".split(" "),
        "plane" to "✈️ 🛫 🛬 🚀".split(" "),
        "phone" to "📱 📞 ☎️ 📲".split(" "),
        "music" to "🎵 🎶 🎤 🎧 🎸 🎹".split(" "),
        "ball" to "⚽ 🏀 🏈 ⚾ 🎾".split(" "),
        "flower" to "🌸 🌹 🌻 🌷 💐 🌺".split(" "),
        "sun" to "☀️ 🌞 🌅 😎".split(" "),
        "moon" to "🌙 🌕 🌚 🌛".split(" "),
        "rain" to "🌧️ ☔ 🌦️ ⛈️".split(" "),
        "snow" to "❄️ ☃️ ⛄ 🌨️".split(" "),
        "ok" to "👌 👍 ✅ 🆗".split(" "),
        "thanks" to "🙏 💐 ❤️".split(" "),
        "please" to "🙏 🥺".split(" "),
        "birthday" to "🎂 🎉 🎁 🥳 🎈".split(" "),
        "party" to "🎉 🥳 🎊 🎈 🪩".split(" "),
        "work" to "💼 💻 📊 🧑‍💼".split(" "),
        "school" to "🎒 📚 ✏️ 🧑‍🎓".split(" "),
        "baby" to "👶 🍼 👼".split(" "),
        "kiss" to "😘 💋 💏 😙".split(" "),
        "sleep" to "😴 🛌 💤 🥱".split(" "),
        "sick" to "🤒 🤕 🤢 🤧 😷".split(" "),
        "cool" to "😎 🆒 🥶".split(" "),
        "thinking" to "🤔 🧐 💭".split(" "),
        "wow" to "😮 😲 🤯 😱".split(" "),
        "myanmar" to "🇲🇲".split(" "),
        "qatar" to "🇶🇦".split(" "),
        "flag" to "🏁 🚩 🏳️".split(" "),
        "check" to "✅ ☑️ ✔️".split(" "),
        "cross" to "❌ ❎ ✖️".split(" "),
        "warning" to "⚠️ 🚨 ⛔".split(" "),
        "gift" to "🎁 💝 🧧".split(" "),
        "camera" to "📷 📸 🤳 📹".split(" "),
        "game" to "🎮 🕹️ 🎲 🧩".split(" "),
        "book" to "📚 📖 📕 📗".split(" "),
        "time" to "⏰ ⌚ 🕐 ⏳".split(" "),
        "house" to "🏠 🏡 🏢".split(" "),
        "water" to "💧 🌊 🚰".split(" "),
        // Burmese search terms (MBoard searches emoji in either language)
        "ချစ်" to "❤️ 💖 😍 🥰 💕".split(" "),
        "ပျော်" to "😊 😄 😁 🎉".split(" "),
        "ရယ်" to "😂 🤣 😆 😄".split(" "),
        "ငို" to "😢 😭 🥲".split(" "),
        "ကြောင်" to "🐱 🐈 😺 😻".split(" "),
        "ခွေး" to "🐶 🐕 🐩".split(" "),
        "မီး" to "🔥 ❤️‍🔥 🧨".split(" "),
        "ကြယ်" to "⭐ 🌟 ✨ 💫".split(" "),
        "နှလုံး" to "❤️ 🧡 💛 💚 💙 💜".split(" "),
        "ပိုက်ဆံ" to "💰 💵 💸 🤑".split(" "),
        "အစား" to "🍔 🍕 🍜 🍚 🍰".split(" "),
        "ကော်ဖီ" to "☕ 🍵 🧋".split(" "),
        "ကား" to "🚗 🚙 🚕 🏎️".split(" "),
        "လေယာဉ်" to "✈️ 🛫 🛬 🚀".split(" "),
        "ဖုန်း" to "📱 📞 ☎️ 📲".split(" "),
        "သီချင်း" to "🎵 🎶 🎤 🎧".split(" "),
        "ဘောလုံး" to "⚽ 🏀 🏈 ⚾".split(" "),
        "ပန်း" to "🌸 🌹 🌻 🌷 💐".split(" "),
        "နေ" to "☀️ 🌞 🌅 😎".split(" "),
        "လ" to "🌙 🌕 🌚 🌛".split(" "),
        "မိုး" to "🌧️ ☔ 🌦️ ⛈️".split(" "),
        "ကျေးဇူး" to "🙏 💐 ❤️".split(" "),
        "မွေးနေ့" to "🎂 🎉 🎁 🥳".split(" "),
        "အလုပ်" to "💼 💻 📊 🧑‍💼".split(" "),
        "ကျောင်း" to "🎒 📚 ✏️ 🧑‍🎓".split(" "),
        "ကလေး" to "👶 🍼 👼".split(" "),
        "အိပ်" to "😴 🛌 💤 🥱".split(" "),
        "နေမကောင်း" to "🤒 🤕 🤢 🤧 😷".split(" "),
        "မြန်မာ" to "🇲🇲".split(" "),
        "ကာတာ" to "🇶🇦".split(" "),
        "လက်ဆောင်" to "🎁 💝 🧧".split(" "),
        "ကင်မရာ" to "📷 📸 🤳 📹".split(" "),
        "ဂိမ်း" to "🎮 🕹️ 🎲 🧩".split(" "),
        "စာအုပ်" to "📚 📖 📕 📗".split(" "),
        "အိမ်" to "🏠 🏡 🏢".split(" "),
        "ရေ" to "💧 🌊 🚰".split(" ")
    )

    /**
     * Precomputed name index (emoji -> lowercase haystack), built once.
     * The old search called Character.getName() for every emoji on
     * every keystroke, which janked live filtering; with the index a
     * search is a plain substring scan of ~1,900 short strings.
     */
    private val index: List<Pair<String, String>> by lazy {
        val out = ArrayList<Pair<String, String>>()
        EmojiData.categories.forEachIndexed { catIndex, (_, emojis) ->
            val cat = categoryNames.getOrElse(catIndex) { "" }
            for (emoji in emojis) {
                val names = emoji.codePoints().toArray().toList()
                    .mapNotNull { cp -> Character.getName(cp)?.lowercase() }
                    .joinToString(" ")
                out.add(emoji to "$names $cat")
            }
        }
        out
    }

    /**
     * Ranked live search: exact-alias hits first, then emoji whose
     * Unicode name has a word starting with a query token, then plain
     * substring matches. Capped at [limit] so the grid stays light.
     */
    fun search(query: String, limit: Int = 96): List<String> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = LinkedHashSet<String>()
        for (token in tokens) {
            aliases[token]?.let { out.addAll(it) }
        }
        for ((key, list) in aliases) {
            if (tokens.any { key.startsWith(it) }) out.addAll(list)
        }
        // Word-prefix name matches (cat -> "cat face", "black cat"…).
        for ((emoji, haystack) in index) {
            if (out.size >= limit) return out.take(limit)
            val words = haystack.split(' ')
            if (tokens.all { t -> words.any { it.startsWith(t) } }) out.add(emoji)
        }
        // Substring fallback (cat -> "cat" inside other names).
        for ((emoji, haystack) in index) {
            if (out.size >= limit) return out.take(limit)
            if (tokens.all { haystack.contains(it) }) out.add(emoji)
        }
        return out.take(limit)
    }
}

/** User-made stickers: square PNGs in private storage. */
object StickerStore {
    fun dir(context: Context): File = File(context.filesDir, "stickers").apply { mkdirs() }

    fun all(context: Context): List<File> =
        dir(context).listFiles { f -> f.isFile && f.name.endsWith(".png") }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    /**
     * Makes a sticker from a picked photo: centre-crop square, 512px,
     * rounded corners (transparent) with a white border, saved as PNG.
     * No background removal — that needs an ML model; the rounded
     * sticker frame is the honest, reliable version.
     */
    fun createFromUri(context: Context, uri: Uri): File {
        val source = decodeSampled(context, uri, 1024)
            ?: throw IllegalArgumentException("Could not read that image")
        val side = minOf(source.width, source.height)
        val cropped = Bitmap.createBitmap(
            source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        val size = 512
        val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val inset = 14f
        val rect = RectF(inset, inset, size - inset, size - inset)
        val path = Path().apply { addRoundRect(rect, 72f, 72f, Path.Direction.CW) }
        canvas.clipPath(path)
        canvas.drawBitmap(scaled, null, Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.clipOutPath(path)
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 18f
            color = Color.WHITE
        })
        val file = File(dir(context), "sticker_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (cropped !== source) cropped.recycle()
        if (scaled !== cropped) scaled.recycle()
        source.recycle(); out.recycle()
        return file
    }

    private fun decodeSampled(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        // Respect EXIF rotation so portrait photos are not sideways.
        try {
            val exif = context.contentResolver.openInputStream(uri)?.use {
                android.media.ExifInterface(it)
            }
            val orientation = exif?.getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL) ?: 1
            val degrees = when (orientation) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees != 0f) {
                val matrix = android.graphics.Matrix().apply { postRotate(degrees) }
                val rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated !== bitmap) { bitmap.recycle(); bitmap = rotated }
            }
        } catch (e: Exception) { /* rotation is best-effort */ }
        return bitmap
    }

    fun uriFor(context: Context, file: File): Uri = Uri.Builder()
        .scheme("content")
        .authority("${context.packageName}.stickerprovider")
        .appendPath(file.name)
        .build()
}

/** Serves sticker PNGs to editor apps (commitContent). */
class StickerProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File {
        val ctx = context ?: throw SecurityException("No context")
        val safe = File(uri.lastPathSegment ?: throw SecurityException("No file")).name
        val file = File(StickerStore.dir(ctx), safe)
        if (!file.isFile) throw SecurityException("File not found")
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String = "image/png"

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        val file = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols)
        cursor.addRow(cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

/**
 * Copied photos, copied into Linka's own private storage.
 *
 * A clipboard image URI belongs to the app that copied it: the read
 * grant does not survive storing the URI string, so thumbnails came
 * up blank and commitContent handed the editor a URI it could not
 * read. Copying the bytes in (once, deduped by source URI) and
 * serving them from our own provider makes paste reliable.
 */
object ClipboardImages {
    const val AUTHORITY_SUFFIX = ".clipboardimageprovider"
    private const val MAX_BYTES = 25L * 1024 * 1024
    private const val KEEP_FILES = 60

    fun dir(context: Context): File =
        File(context.filesDir, "clipboard_images").apply { mkdirs() }

    fun isOwn(context: Context, uri: Uri): Boolean =
        uri.authority == context.packageName + AUTHORITY_SUFFIX

    fun uriFor(context: Context, file: File): Uri = Uri.Builder()
        .scheme("content")
        .authority(context.packageName + AUTHORITY_SUFFIX)
        .appendPath(file.name)
        .build()

    fun mimeForFile(file: File): String = when (file.extension.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }

    private fun extForMime(mime: String): String = when (mime.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/avif" -> "avif"
        "image/bmp", "image/x-ms-bmp" -> "bmp"
        else -> "jpg"
    }

    /**
     * Copies [source] into private storage and returns our provider
     * URI, or null when it cannot be read / is not an image / is too
     * large. Re-copying the same source URI returns the same file.
     */
    fun copyIn(context: Context, source: Uri, mimeHint: String? = null): Uri? {
        if (isOwn(context, source)) return source
        return try {
            val resolver = context.contentResolver
            // getType() can throw without a read grant on the
            // source URI; that must not abort the copy attempt —
            // openInputStream + decode-bounds below are the real
            // validation. octet-stream photos are tried too.
            val reported = try { resolver.getType(source)?.lowercase() }
                catch (e: Exception) { null }
            val mime = reported?.takeIf {
                    it.startsWith("image/") && it != "image/*" }
                ?: mimeHint?.lowercase()
                    ?.takeIf { it.startsWith("image/") && it != "image/*" }
                ?: if (reported == null ||
                    reported == "application/octet-stream") "image/jpeg"
                else return null
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(source.toString().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }.take(24)
            val file = File(dir(context), "clip-$hash.${extForMime(mime)}")
            if (file.isFile && file.length() > 0) return uriFor(context, file)
            val tmp = File(dir(context), file.name + ".tmp")
            var total = 0L
            val input = resolver.openInputStream(source) ?: return null
            input.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) {
                            tmp.delete()
                            return null
                        }
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total == 0L) { tmp.delete(); return null }
            // Must actually decode as an image (bounds only, cheap).
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                tmp.delete(); return null
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            prune(context, keep = file)
            uriFor(context, file)
        } catch (e: Exception) {
            null
        }
    }

    private fun prune(context: Context, keep: File) {
        try {
            val files = dir(context).listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sortedByDescending { it.lastModified() } ?: return
            files.drop(KEEP_FILES).forEach { if (it != keep) it.delete() }
        } catch (e: Exception) { /* pruning is best-effort */ }
    }

    /** Deletes our private copy behind [uri]; no-op for foreign URIs. */
    fun delete(context: Context, uri: Uri) {
        if (!isOwn(context, uri)) return
        try {
            val safe = File(uri.lastPathSegment ?: return).name
            File(dir(context), safe).delete()
        } catch (e: Exception) { /* best-effort */ }
    }
}

/** Serves copied photos to editor apps (commitContent). */
class ClipboardImageProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File {
        val ctx = context ?: throw SecurityException("No context")
        val safe = File(uri.lastPathSegment ?: throw SecurityException("No file")).name
        val file = File(ClipboardImages.dir(ctx), safe)
        if (!file.isFile) throw SecurityException("File not found")
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String =
        ClipboardImages.mimeForFile(fileFor(uri))

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        val file = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols)
        cursor.addRow(cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

package com.han.linka

/**
 * Emoji Mix (v2.76, two-pick v2.77) — Gboard-style Emoji Kitchen mashups.
 *
 * Google pre-draws every mashup as a PNG on its CDN:
 *   https://www.gstatic.com/android/keyboard/emojikitchen/{date}/{L}/{L}_{R}.png
 * where L/R are `uXXXX` codepoint chains. Which pairs exist (and the
 * date segment of the latest drawing) comes from the community
 * metadata index (xsalazar/emoji-kitchen-backend, app/metadata.json),
 * compacted at build-prep time into assets/emoji/kitchen_index.txt:
 *
 *   line 1: comma-separated dates (yyyyMMdd)
 *   line 2: comma-separated supported emoji codepoints, Gboard order
 *   line 3+: one line per emoji; each mix is 3 chars — partner index
 *            in base36 (2 chars) + one char encoding date index, plus
 *            dates.size when the URL's left emoji is the partner
 *            (Google drew that pair in the opposite order).
 *
 * Images themselves are downloaded online on demand and inserted as
 * sticker PNGs; nothing is bundled beyond this index (~900 KB text,
 * compressed in the APK).
 */
object EmojiMixLogic {

    data class Mix(
        /** Partner emoji codepoint chain, e.g. "2615". */
        val partner: String,
        /** Full gstatic PNG URL of the mashup sticker. */
        val url: String
    )

    class Index(
        val dates: List<String>,
        /** Supported emoji codepoint chains in Gboard order. */
        val emoji: List<String>,
        private val rows: List<String>
    ) {
        fun mixesFor(codepoint: String): List<Mix> {
            val i = emoji.indexOf(codepoint)
            if (i < 0) return emptyList()
            return decodeRow(dates, emoji, codepoint, rows.getOrElse(i) { "" })
        }

        /** Partner codepoints that have a mashup with [codepoint]. */
        fun partnersFor(codepoint: String): List<String> =
            mixesFor(codepoint).map { it.partner }

        /**
         * The mashup for one picked pair (v2.77 two-pick mode), or
         * null when Google never drew that combination. Order does
         * not matter: the reverse row is checked too.
         */
        fun mixFor(first: String, second: String): Mix? =
            mixesFor(first).firstOrNull { it.partner == second }
                ?: mixesFor(second).firstOrNull { it.partner == first }
                    ?.let { Mix(second, it.url) }
    }

    fun parse(text: String): Index {
        val lines = text.split('\n')
        val dates = lines.getOrElse(0) { "" }.split(',').filter { it.isNotEmpty() }
        val emoji = lines.getOrElse(1) { "" }.split(',').filter { it.isNotEmpty() }
        val rows = lines.drop(2)
        return Index(dates, emoji, rows)
    }

    private fun decodeRow(
        dates: List<String>,
        emoji: List<String>,
        self: String,
        row: String
    ): List<Mix> {
        if (dates.isEmpty() || row.length < 3) return emptyList()
        val out = ArrayList<Mix>(row.length / 3)
        var p = 0
        while (p + 3 <= row.length) {
            val partnerIndex = base36(row[p]) * 36 + base36(row[p + 1])
            var v = row[p + 2].code - 35
            if (35 + v > 44) v -= 1 // comma (44) was skipped when encoding
            p += 3
            val partner = emoji.getOrNull(partnerIndex) ?: continue
            val reversed = v >= dates.size
            val date = dates.getOrNull(if (reversed) v - dates.size else v)
                ?: continue
            val left = if (reversed) partner else self
            val right = if (reversed) self else partner
            out.add(Mix(partner, url(date, left, right)))
        }
        return out
    }

    private fun base36(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'z' -> c - 'a' + 10
        else -> 0
    }

    /** "1f642-200d-2195-fe0f" -> "u1f642-u200d-u2195-ufe0f". */
    fun urlPart(codepoint: String): String =
        codepoint.split('-').joinToString("-") { "u$it" }

    fun url(date: String, left: String, right: String): String {
        val l = urlPart(left)
        val r = urlPart(right)
        return "https://www.gstatic.com/android/keyboard/emojikitchen/" +
            "$date/$l/${l}_$r.png"
    }

    /** "1f602" -> "😂"; multi-codepoint chains join in order. */
    fun emojiString(codepoint: String): String {
        val sb = StringBuilder()
        for (part in codepoint.split('-')) {
            val cp = part.toIntOrNull(16) ?: continue
            sb.appendCodePoint(cp)
        }
        return sb.toString()
    }
}

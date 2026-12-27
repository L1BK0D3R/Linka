package com.han.linka

import java.text.BreakIterator

/**
 * Cursor/selection editing for Linka's own capture fields (emoji/GIF
 * search, language search, notepad, translate). These fields own a
 * backing string instead of an InputConnection, so insert/delete/move
 * must honour the cursor position instead of always editing the end.
 * Pure logic, unit-tested in tests/CaptureCursorTest.kt.
 */
object CaptureCursorLogic {

    data class Edit(val text: String, val selStart: Int, val selEnd: Int)

    private fun clamp(text: String, pos: Int): Int = pos.coerceIn(0, text.length)

    /** Normalised (from, to) selection bounds inside [text]. */
    fun bounds(text: String, selStart: Int, selEnd: Int): Pair<Int, Int> {
        val a = clamp(text, selStart)
        val b = clamp(text, selEnd)
        return minOf(a, b) to maxOf(a, b)
    }

    /** Replace the selection with [value]; cursor lands after it. */
    fun insert(text: String, selStart: Int, selEnd: Int, value: String): Edit {
        val (from, to) = bounds(text, selStart, selEnd)
        val next = text.substring(0, from) + value + text.substring(to)
        val cursor = from + value.length
        return Edit(next, cursor, cursor)
    }

    /** Grapheme boundary before [pos] (pos itself when at start). */
    fun prevGrapheme(text: String, pos: Int): Int {
        val cursor = clamp(text, pos)
        if (cursor == 0) return 0
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val prev = it.preceding(cursor)
        return if (prev == BreakIterator.DONE) cursor - 1 else prev
    }

    /** Grapheme boundary after [pos] (pos itself when at end). */
    fun nextGrapheme(text: String, pos: Int): Int {
        val cursor = clamp(text, pos)
        if (cursor >= text.length) return text.length
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val next = it.following(cursor)
        return if (next == BreakIterator.DONE) cursor + 1 else next
    }

    /** Backspace: delete the selection, else one grapheme before cursor. */
    fun deleteBefore(text: String, selStart: Int, selEnd: Int): Edit {
        val (from, to) = bounds(text, selStart, selEnd)
        if (from != to) {
            return Edit(text.removeRange(from, to), from, from)
        }
        if (from == 0) return Edit(text, 0, 0)
        val start = prevGrapheme(text, from)
        return Edit(text.removeRange(start, from), start, start)
    }

    /** Forward delete (PC Del): selection, else grapheme after cursor. */
    fun deleteAfter(text: String, selStart: Int, selEnd: Int): Edit {
        val (from, to) = bounds(text, selStart, selEnd)
        if (from != to) {
            return Edit(text.removeRange(from, to), from, from)
        }
        if (from >= text.length) return Edit(text, from, from)
        val end = nextGrapheme(text, from)
        return Edit(text.removeRange(from, end), from, from)
    }

    /** Delete up to [count] chars before the cursor (selection first). */
    fun deleteCountBefore(
        text: String, selStart: Int, selEnd: Int, count: Int
    ): Edit {
        val (from, to) = bounds(text, selStart, selEnd)
        if (from != to) return Edit(text.removeRange(from, to), from, from)
        val start = (from - count).coerceAtLeast(0)
        return Edit(text.removeRange(start, from), start, start)
    }

    /** Word-delete before the cursor, keeping text after it. */
    fun deleteWordBefore(text: String, selStart: Int, selEnd: Int): Edit {
        val (from, to) = bounds(text, selStart, selEnd)
        if (from != to) return Edit(text.removeRange(from, to), from, from)
        var i = from
        while (i > 0 && text[i - 1].isWhitespace()) i--
        while (i > 0 && !text[i - 1].isWhitespace()) i--
        return Edit(text.removeRange(i, from), i, i)
    }

    /**
     * Move the cursor one grapheme in [direction]. With a selection,
     * collapses to the edge in that direction first (standard editor
     * behaviour) instead of jumping past it.
     */
    fun move(text: String, selStart: Int, selEnd: Int, direction: Int): Edit {
        val (from, to) = bounds(text, selStart, selEnd)
        val cursor = when {
            from != to && direction < 0 -> from
            from != to -> to
            direction < 0 -> prevGrapheme(text, from)
            else -> nextGrapheme(text, from)
        }
        return Edit(text, cursor, cursor)
    }
}

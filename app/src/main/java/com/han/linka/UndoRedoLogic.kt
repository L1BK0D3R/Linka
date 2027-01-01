package com.han.linka

/**
 * Undo/redo history (v2.51) — Linka's own edit stack, so undo works
 * even in apps that ignore Ctrl+Z.
 *
 * Privacy contract: edits live ONLY in process memory, never in
 * SharedPreferences, files or logs. The service never records in
 * password / no-learning / manual-incognito fields, and clears the
 * stack when the field changes. Each edit keeps only the deleted /
 * inserted text plus a short anchor of surrounding text, which is
 * verified before undo/redo applies — if the cursor or text moved
 * on, the edit is not applied blindly.
 */
object UndoRedoLogic {

    /** Toolbar chip lifetime after a delete/edit (and after undo,
     *  for the redo chip). Long enough to notice, short enough to
     *  not clutter the strip. */
    const val CHIP_MS = 6_000L

    /** Consecutive backspaces within this window merge into one
     *  undo step, so one tap restores the whole deleted chunk. */
    const val COALESCE_MS = 2_500L

    const val MAX_EDITS = 50
    const val MAX_EDIT_CHARS = 4_000
    const val MAX_TOTAL_CHARS = 20_000
    const val ANCHOR_CHARS = 16

    /**
     * One reversible edit at a cursor point: [deleted] was replaced
     * by [inserted] between [anchorBefore] and [anchorAfter].
     * Post-edit cursor sits right after [inserted]; after undo it
     * sits right after [deleted].
     */
    data class Edit(
        val deleted: String,
        val inserted: String,
        val anchorBefore: String,
        val anchorAfter: String,
        val atMs: Long
    ) {
        val size: Int get() = deleted.length + inserted.length
    }

    enum class Chip { NONE, UNDO, REDO }

    class Stack {
        private val undoStack = ArrayDeque<Edit>()
        private val redoStack = ArrayDeque<Edit>()

        var chip: Chip = Chip.NONE
            private set
        var chipAtMs: Long = 0L
            private set

        val canUndo: Boolean get() = undoStack.isNotEmpty()
        val canRedo: Boolean get() = redoStack.isNotEmpty()
        val undoTop: Edit? get() = undoStack.lastOrNull()
        val redoTop: Edit? get() = redoStack.lastOrNull()
        val undoDepth: Int get() = undoStack.size
        val redoDepth: Int get() = redoStack.size

        fun clear() {
            undoStack.clear()
            redoStack.clear()
            chip = Chip.NONE
        }

        /** Hide the toolbar chip; the stack itself stays for the
         *  text-editing panel. */
        fun dismissChip() {
            chip = Chip.NONE
        }

        fun chipLive(nowMs: Long): Chip =
            if (chip != Chip.NONE && nowMs - chipAtMs in 0..CHIP_MS) {
                chip
            } else {
                Chip.NONE
            }

        /**
         * Record a fresh edit. Returns false when the edit is empty
         * or too large to keep safely. A new edit clears redo.
         * Consecutive pure deletions (backspace / delete-word)
         * coalesce into one step.
         */
        fun record(edit: Edit): Boolean {
            if (edit.deleted.isEmpty() && edit.inserted.isEmpty()) {
                return false
            }
            if (edit.size > MAX_EDIT_CHARS) return false
            redoStack.clear()
            val last = undoStack.lastOrNull()
            val merged = if (last != null &&
                edit.inserted.isEmpty() && last.inserted.isEmpty() &&
                edit.atMs - last.atMs in 0..COALESCE_MS &&
                edit.anchorAfter == last.anchorAfter &&
                (edit.anchorBefore + edit.deleted)
                    .endsWith(last.anchorBefore) &&
                edit.deleted.length + last.deleted.length <=
                    MAX_EDIT_CHARS
            ) {
                // The new deletion ends where the previous one began.
                Edit(
                    deleted = edit.deleted + last.deleted,
                    inserted = "",
                    anchorBefore = edit.anchorBefore,
                    anchorAfter = last.anchorAfter,
                    atMs = edit.atMs
                )
            } else {
                null
            }
            if (merged != null) {
                undoStack.removeLast()
                undoStack.addLast(merged)
            } else {
                undoStack.addLast(edit)
            }
            while (undoStack.size > MAX_EDITS ||
                undoStack.sumOf { it.size } > MAX_TOTAL_CHARS
            ) {
                if (undoStack.size <= 1) break
                undoStack.removeFirst()
            }
            chip = Chip.UNDO
            chipAtMs = edit.atMs
            return true
        }

        /** Move the top undo edit to redo (caller applies it). */
        fun popUndo(nowMs: Long): Edit? {
            val edit = undoStack.removeLastOrNull() ?: return null
            redoStack.addLast(edit)
            chip = Chip.REDO
            chipAtMs = nowMs
            return edit
        }

        /** Move the top redo edit back to undo (caller applies it). */
        fun popRedo(nowMs: Long): Edit? {
            val edit = redoStack.removeLastOrNull() ?: return null
            undoStack.addLast(edit)
            chip = Chip.UNDO
            chipAtMs = nowMs
            return edit
        }
    }

    /**
     * True when the text around the cursor still matches the
     * post-edit state, so undoing [edit] is safe. [before] / [after]
     * are the host text immediately before / after the cursor
     * (possibly truncated at the field edges).
     */
    fun canUndo(edit: Edit, before: String, after: String): Boolean =
        matches(edit.anchorBefore + edit.inserted, before, true) &&
            matches(edit.anchorAfter, after, false)

    /** True when the text around the cursor matches the undone
     *  state, so redoing [edit] is safe. */
    fun canRedo(edit: Edit, before: String, after: String): Boolean =
        matches(edit.anchorBefore + edit.deleted, before, true) &&
            matches(edit.anchorAfter, after, false)

    private fun matches(
        expected: String, actual: String, isBefore: Boolean
    ): Boolean {
        if (expected.isEmpty()) return actual.isEmpty() ||
            // Nothing expected on this side: only trust it when the
            // other side matched (checked by the caller pairing) —
            // here an empty expectation with text present means the
            // cursor is not at the field edge we recorded.
            false
        if (actual.isEmpty()) {
            // Cursor at a field edge: matches only if the expected
            // side was empty, handled above.
            return false
        }
        return if (isBefore) {
            actual.endsWith(expected) || expected.endsWith(actual)
        } else {
            actual.startsWith(expected) || expected.startsWith(actual)
        }
    }
}

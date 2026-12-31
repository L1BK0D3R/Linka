package com.han.linka

/**
 * Pure drag-to-pin / reorder logic for the ⋯ tools panel (WM-style,
 * stage 1 of WM handling adoption). Android-free so it can be unit
 * tested on the JVM. Typing logic is never touched by this.
 *
 * The pinned list is exactly Prefs.toolbarTools (max 8). Dropping:
 *  - pinned tool on a pinned tool   -> reorder to that position
 *  - overflow tool on a pinned tool -> pin, inserted at that position
 *    (rejected when the toolbar is already full)
 *  - pinned tool on an overflow tool -> unpin
 *  - anything else -> no change (null)
 */
object ToolbarArrangeLogic {

    fun drop(
        pinned: List<String>,
        draggedId: String,
        targetId: String,
        targetPinned: Boolean,
        maxTools: Int
    ): List<String>? {
        if (draggedId == targetId) return null
        val current = pinned.distinct().take(maxTools.coerceAtLeast(0))
        val draggedPinned = draggedId in current
        return when {
            draggedPinned && targetPinned -> {
                val from = current.indexOf(draggedId)
                val to = current.indexOf(targetId)
                if (from < 0 || to < 0) null else {
                    val list = current.toMutableList()
                    val moved = list.removeAt(from)
                    list.add(to.coerceIn(0, list.size), moved)
                    if (list == current) null else list
                }
            }
            !draggedPinned && targetPinned -> {
                if (current.size >= maxTools) null else {
                    val to = current.indexOf(targetId)
                    if (to < 0) null else {
                        val list = current.toMutableList()
                        list.add(to, draggedId)
                        list
                    }
                }
            }
            draggedPinned && !targetPinned -> current - draggedId
            else -> null
        }
    }

    /** Pin at the end (or unpin) — used when dropping on a section
     *  header / empty area rather than a specific tool. */
    fun dropOnSection(
        pinned: List<String>,
        draggedId: String,
        targetPinned: Boolean,
        maxTools: Int
    ): List<String>? {
        val current = pinned.distinct().take(maxTools.coerceAtLeast(0))
        val draggedPinned = draggedId in current
        return when {
            targetPinned && !draggedPinned ->
                if (current.size >= maxTools) null else current + draggedId
            !targetPinned && draggedPinned -> current - draggedId
            else -> null
        }
    }
}

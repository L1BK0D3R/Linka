package com.han.linka

/**
 * Recently-used tool ordering for the ⋯ panel (WM stage 5).
 * Pure logic, JVM-testable. Typing untouched.
 */
object RecentToolsLogic {

    const val MAX_RECENT = 16

    /** Move [id] to the front, dedupe, cap. */
    fun record(recent: List<String>, id: String): List<String> =
        (listOf(id) + recent.filter { it != id }).take(MAX_RECENT)

    /** [ids] sorted recent-first; never-used keep catalog order. */
    fun order(ids: List<String>, recent: List<String>): List<String> {
        val rank = recent.withIndex().associate { it.value to it.index }
        return ids.sortedWith(
            compareBy({ rank[it] ?: Int.MAX_VALUE }, { ids.indexOf(it) }))
    }

}

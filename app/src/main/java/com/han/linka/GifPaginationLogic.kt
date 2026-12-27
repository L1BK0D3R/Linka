package com.han.linka

/** Pure pagination math for GIPHY trending/search (v2.21). */
object GifPaginationLogic {
    /** GIPHY max per request. */
    const val PAGE_SIZE = 50
    /** Stop auto-loading past this many shown, to bound animated
     *  preview memory in the IME process. */
    const val MAX_ITEMS = 200

    fun nextOffset(offset: Int, count: Int): Int = offset + count.coerceAtLeast(0)

    fun hasMore(offset: Int, count: Int, totalCount: Int, shown: Int): Boolean =
        count > 0 && shown < MAX_ITEMS &&
            (totalCount <= 0 || nextOffset(offset, count) < totalCount)

    /** Append [incoming] to [existing], dropping ids already shown. */
    fun <T> appendUnique(existing: List<T>, incoming: List<T>, id: (T) -> String): List<T> {
        val seen = existing.mapTo(HashSet()) { id(it) }
        return (existing + incoming.filter { seen.add(id(it)) }).take(MAX_ITEMS)
    }
}

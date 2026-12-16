package com.yonsound.desktop

/** Preserve the active entry when a different row crosses it. Position, not ID, handles duplicates. */
internal fun queueIndexAfterMove(active: Int, from: Int, to: Int): Int = when {
    active == from -> to
    from < active && to >= active -> active - 1
    from > active && to <= active -> active + 1
    else -> active
}

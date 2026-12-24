package app.bacalah.feature.reader

import app.bacalah.core.model.ReadingDirection

enum class ReaderTap { Previous, Next, ToggleChrome }

fun pagedTap(x: Float, width: Float, direction: ReadingDirection): ReaderTap {
    if (direction == ReadingDirection.VERTICAL) return ReaderTap.ToggleChrome
    return when {
        x < width / 3f -> if (direction == ReadingDirection.RIGHT_TO_LEFT) ReaderTap.Next else ReaderTap.Previous
        x > width * 2f / 3f -> if (direction == ReadingDirection.RIGHT_TO_LEFT) ReaderTap.Previous else ReaderTap.Next
        else -> ReaderTap.ToggleChrome
    }
}

fun startPage(saved: Int?, completed: Boolean, pageCount: Int): Int {
    if (pageCount <= 0) return 0
    if (completed || saved == null) return 0
    return saved.coerceIn(0, pageCount - 1)
}

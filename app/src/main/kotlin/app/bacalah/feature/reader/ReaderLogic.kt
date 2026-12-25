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

/**
 * Decides whether a fling while panning a zoomed page should turn the page instead of staying clamped.
 *
 * [offsetX] is the image translation X (clamped to +/- [maxOffsetX]). Positive [velocityX] means the
 * finger moved left-to-right. Next/previous direction mirrors [pagedTap]: RTL next is reached with a
 * left-to-right finger swipe at the left pan edge, LTR next with a right-to-left swipe at the right edge.
 */
fun shouldTurnPageOnFling(
    velocityX: Float,
    offsetX: Float,
    maxOffsetX: Float,
    direction: ReadingDirection,
    minVelocityPxPerSec: Float = 1200f,
    edgeTolerancePx: Float = 8f,
): ReaderTap? {
    if (direction == ReadingDirection.VERTICAL || maxOffsetX <= 0f) return null
    val atLeftPanEdge = offsetX >= maxOffsetX - edgeTolerancePx
    val atRightPanEdge = offsetX <= -maxOffsetX + edgeTolerancePx
    return when {
        velocityX >= minVelocityPxPerSec && atLeftPanEdge ->
            if (direction == ReadingDirection.RIGHT_TO_LEFT) ReaderTap.Next else ReaderTap.Previous
        velocityX <= -minVelocityPxPerSec && atRightPanEdge ->
            if (direction == ReadingDirection.RIGHT_TO_LEFT) ReaderTap.Previous else ReaderTap.Next
        else -> null
    }
}

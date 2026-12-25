package app.bacalah.feature.reader

import app.bacalah.core.model.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderLogicTest {
    @Test fun rtl_forward_zone_is_the_left_third() {
        assertEquals(ReaderTap.Next, pagedTap(10f, 300f, ReadingDirection.RIGHT_TO_LEFT))
        assertEquals(ReaderTap.Previous, pagedTap(290f, 300f, ReadingDirection.RIGHT_TO_LEFT))
    }

    @Test fun ltr_forward_zone_is_the_right_third() {
        assertEquals(ReaderTap.Previous, pagedTap(10f, 300f, ReadingDirection.LEFT_TO_RIGHT))
        assertEquals(ReaderTap.Next, pagedTap(290f, 300f, ReadingDirection.LEFT_TO_RIGHT))
    }

    @Test fun middle_tap_toggles_chrome_in_every_direction() {
        assertEquals(ReaderTap.ToggleChrome, pagedTap(150f, 300f, ReadingDirection.RIGHT_TO_LEFT))
        assertEquals(ReaderTap.ToggleChrome, pagedTap(150f, 300f, ReadingDirection.LEFT_TO_RIGHT))
        assertEquals(ReaderTap.ToggleChrome, pagedTap(10f, 300f, ReadingDirection.VERTICAL))
        assertEquals(ReaderTap.ToggleChrome, pagedTap(290f, 300f, ReadingDirection.VERTICAL))
    }

    @Test fun start_page_resumes_an_unfinished_chapter() {
        assertEquals(3, startPage(saved = 3, completed = false, pageCount = 10))
    }

    @Test fun start_page_handles_missing_completed_and_out_of_range_saves() {
        assertEquals(0, startPage(saved = null, completed = false, pageCount = 10))
        assertEquals(0, startPage(saved = 3, completed = true, pageCount = 10))
        assertEquals(9, startPage(saved = 12, completed = false, pageCount = 10))
        assertEquals(0, startPage(saved = 3, completed = false, pageCount = 0))
        assertEquals(0, startPage(saved = -1, completed = false, pageCount = 10))
    }

    @Test fun edge_fling_directions_match_tap_zones_for_ltr_and_rtl() {
        // LTR: leftward swipe at right pan edge -> Next; rightward swipe at left pan edge -> Previous.
        assertEquals(
            ReaderTap.Next,
            shouldTurnPageOnFling(-1500f, -300f, 300f, ReadingDirection.LEFT_TO_RIGHT),
        )
        assertEquals(
            ReaderTap.Previous,
            shouldTurnPageOnFling(1500f, 300f, 300f, ReadingDirection.LEFT_TO_RIGHT),
        )
        // RTL: rightward swipe (left-to-right finger) at left pan edge -> Next; leftward -> Previous.
        assertEquals(
            ReaderTap.Next,
            shouldTurnPageOnFling(1500f, 300f, 300f, ReadingDirection.RIGHT_TO_LEFT),
        )
        assertEquals(
            ReaderTap.Previous,
            shouldTurnPageOnFling(-1500f, -300f, 300f, ReadingDirection.RIGHT_TO_LEFT),
        )
    }

    @Test fun edge_fling_ignores_inner_pans_low_velocity_and_vertical_mode() {
        assertEquals(
            null,
            shouldTurnPageOnFling(1500f, 0f, 300f, ReadingDirection.RIGHT_TO_LEFT),
        )
        assertEquals(
            null,
            shouldTurnPageOnFling(400f, 300f, 300f, ReadingDirection.RIGHT_TO_LEFT),
        )
        assertEquals(
            null,
            shouldTurnPageOnFling(2000f, 300f, 300f, ReadingDirection.VERTICAL),
        )
        assertEquals(
            null,
            shouldTurnPageOnFling(2000f, 0f, 0f, ReadingDirection.LEFT_TO_RIGHT),
        )
    }
}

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
}

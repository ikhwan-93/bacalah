package app.bacalah.core.format

import app.bacalah.core.network.MangaDexException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class LabelsTest {
    private val nowMs = Instant.parse("2025-02-16T14:35:54Z").toEpochMilliseconds()
    private fun ago(ms: Long) = Instant.fromEpochMilliseconds(nowMs - ms)

    @Test fun relative_time_walks_from_just_now_to_a_date() {
        assertEquals("just now", Labels.relativeTime(ago(59_000), nowMs))
        assertEquals("12m", Labels.relativeTime(ago(12 * 60_000L), nowMs))
        assertEquals("3h", Labels.relativeTime(ago(3 * 3_600_000L), nowMs))
        assertEquals("5d", Labels.relativeTime(ago(5 * 86_400_000L), nowMs))
        assertEquals("29 Nov 2024", Labels.relativeTime(Instant.parse("2024-11-29T00:00:00Z"), nowMs))
    }

    @Test fun chapter_heading_handles_missing_parts() {
        assertEquals("Vol. 12 · Ch. 129 — The Journey's End", Labels.chapterHeading("12", "129", "The Journey's End"))
        assertEquals("Ch. 5.5", Labels.chapterHeading(null, "5.5", null))
        assertEquals("Oneshot", Labels.chapterHeading(null, null, null))
        assertEquals("Oneshot — Extra", Labels.chapterHeading("1", " ", "Extra"))
    }

    @Test fun chapter_short_formats_number_or_oneshot() {
        assertEquals("Ch. 12", Labels.chapterShort("12"))
        assertEquals("Oneshot", Labels.chapterShort(null))
    }

    @Test fun date_formats_utc_day_month_year() {
        assertEquals("29 Nov 2024", Labels.date(Instant.parse("2024-11-29T00:00:00Z")))
        assertEquals("16 Feb 2025", Labels.date(Instant.parse("2025-02-16T14:35:54Z")))
    }

    @Test fun continue_progress_shows_chapter_and_one_based_page() {
        assertEquals("Ch. 12 · p. 8", Labels.continueProgress("12", 7))
        assertEquals("Oneshot · p. 1", Labels.continueProgress(null, 0))
    }

    @Test fun counts_and_ratings_are_compact() {
        assertEquals("999", Labels.compactCount(999))
        assertEquals("1k", Labels.compactCount(1_000))
        assertEquals("1.2k", Labels.compactCount(1_234))
        assertEquals("12.3k", Labels.compactCount(12_345))
        assertEquals("1.3m", Labels.compactCount(1_250_000))
        assertEquals("8.1", Labels.decimal(8.0684))
        assertEquals("8.5", Labels.decimal(8.5))
    }

    @Test fun decimal_always_keeps_one_decimal_place_while_compact_count_strips_it() {
        assertEquals("8.0", Labels.decimal(8.0))
        assertEquals("8.4", Labels.decimal(8.42))
        assertEquals("10.0", Labels.decimal(10.0))
        assertEquals("1k", Labels.compactCount(1_000))
        assertEquals("1.2k", Labels.compactCount(1_200))
    }

    @Test fun latest_update_line_falls_back_when_no_chapter_is_known() {
        assertEquals("Ch. 162 · 12m", Labels.latestUpdateLine("162", ago(12 * 60_000L), ago(0), nowMs))
        assertEquals("New chapter · 3h", Labels.latestUpdateLine(null, ago(3 * 3_600_000L), ago(0), nowMs))
        assertEquals("Updated 5d", Labels.latestUpdateLine(null, null, ago(5 * 86_400_000L), nowMs))
    }

    @Test fun language_names_fall_back_to_the_code() {
        assertEquals("English", Labels.languageName("en"))
        assertEquals("Portuguese (Brazil)", Labels.languageName("pt-br"))
        assertEquals("xx", Labels.languageName("xx"))
    }

    @Test fun pages_label_handles_singular_and_plural() {
        assertEquals("1 page", Labels.pagesLabel(1))
        assertEquals("0 pages", Labels.pagesLabel(0))
        assertEquals("17 pages", Labels.pagesLabel(17))
    }

    @Test fun download_summary_never_hides_paused_or_failed_and_omits_zeros() {
        assertEquals("No downloads yet", Labels.downloadSummary(0, 0, 0, 0, 0))
        assertEquals("2 paused", Labels.downloadSummary(downloading = 0, paused = 2, failed = 0, saved = 0, total = 2))
        assertEquals("1 failed", Labels.downloadSummary(downloading = 0, paused = 0, failed = 1, saved = 0, total = 1))
        assertEquals("2 downloading · 14 saved", Labels.downloadSummary(2, 0, 0, 14, 16))
        assertEquals("1 downloading · 1 paused · 3 saved", Labels.downloadSummary(1, 1, 0, 3, 5))
    }

    @Test fun error_copy_is_plain_and_specific() {
        assertEquals("No connection. Check your network and try again.", Labels.errorMessage(MangaDexException.Network(null)))
        assertEquals("MangaDex asked to slow down. Try again in 7s.", Labels.errorMessage(MangaDexException.Throttled(7)))
        assertEquals("MangaDex asked to slow down. Try again in a moment.", Labels.errorMessage(MangaDexException.Throttled(null)))
        assertEquals("Something went wrong. Try again.", Labels.errorMessage(null))
        assertEquals("Not found on MangaDex.", Labels.errorMessage(MangaDexException.NotFound("manga")))
    }
}

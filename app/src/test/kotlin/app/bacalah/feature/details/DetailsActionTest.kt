package app.bacalah.feature.details

import app.bacalah.core.data.ReadingProgress
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadState
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.model.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class DetailsActionTest {
    private fun chapter(
        id: String,
        number: String?,
        readable: Boolean = true,
        group: String = "g",
        volume: String? = null,
    ) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId("m1"),
        volume = volume,
        number = number,
        title = null,
        language = "en",
        pages = 20,
        publishAt = Instant.parse("2025-01-01T00:00:00Z"),
        externalUrl = if (readable) null else "https://mangadex.org/chapter/$id",
        unavailable = !readable,
        groups = listOf(ScanlationGroup(GroupId(group), "Group $group")),
    )

    private fun row(volume: String?, number: String?, chapters: List<Chapter>) =
        ChapterRow(volume = volume, number = number, title = null, chapters = chapters)

    private fun reading(
        chapterId: ChapterId,
        page: Int,
        completed: Boolean,
        updatedAt: Long,
    ) = ReadingProgress(
        chapterId = chapterId,
        mangaId = MangaId("m1"),
        page = page,
        completed = completed,
        updatedAt = Instant.fromEpochMilliseconds(updatedAt * 1_000L),
    )

    @Test
    fun no_progress_starts_the_first_readable_chapter() {
        val rows = listOf(
            row("1", "1", listOf(chapter("c1", "1", readable = false))),
            row("1", "2", listOf(chapter("c2", "2"))),
        )
        assertEquals(DetailsAction.Start(ChapterId("c2"), "2"), detailsAction(rows, emptyMap(), emptyList()))
    }

    @Test
    fun unfinished_chapter_continues_at_the_saved_page() {
        val rows = listOf(row("1", "12", listOf(chapter("c12", "12"))))
        val progress = mapOf(ChapterId("c12") to reading(ChapterId("c12"), page = 4, completed = false, updatedAt = 10))
        assertEquals(DetailsAction.Continue(ChapterId("c12"), "12", 4), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun finished_chapter_moves_to_the_next_readable_chapter() {
        val rows = listOf(
            row("1", "12", listOf(chapter("c12", "12"))),
            row("1", "13", listOf(chapter("c13", "13", readable = false))),
            row("1", "14", listOf(chapter("c14", "14"))),
        )
        val progress = mapOf(ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 10))
        assertEquals(DetailsAction.Continue(ChapterId("c14"), "14", 0), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun finished_last_chapter_offers_read_again() {
        val rows = listOf(row("1", "12", listOf(chapter("c12", "12"))))
        val progress = mapOf(ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 10))
        assertEquals(DetailsAction.ReadAgain(ChapterId("c12")), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun preferred_group_chooses_the_version_to_read() {
        val rows = listOf(
            row("1", "12", listOf(chapter("a12", "12", group = "b"), chapter("b12", "12", group = "a"))),
            row("1", "13", listOf(chapter("a13", "13", group = "b"), chapter("b13", "13", group = "a"))),
        )
        val progress = mapOf(ChapterId("b12") to reading(ChapterId("b12"), page = 5, completed = false, updatedAt = 10))
        assertEquals(
            DetailsAction.Continue(ChapterId("b12"), "12", 5),
            detailsAction(rows, progress, listOf(GroupId("a"))),
        )
        val done = mapOf(ChapterId("b12") to reading(ChapterId("b12"), page = 5, completed = true, updatedAt = 10))
        assertEquals(
            DetailsAction.Continue(ChapterId("b13"), "13", 0),
            detailsAction(rows, done, listOf(GroupId("a"))),
        )
    }

    @Test
    fun no_readable_chapters_is_unavailable() {
        val rows = listOf(row("1", "1", listOf(chapter("c1", "1", readable = false))))
        assertEquals(DetailsAction.Unavailable, detailsAction(rows, emptyMap(), emptyList()))
    }

    @Test
    fun newest_progress_for_unknown_chapter_starts_first() {
        val rows = listOf(
            row("1", "1", listOf(chapter("c1", "1"))),
            row("1", "2", listOf(chapter("c2", "2"))),
        )
        val progress = mapOf(ChapterId("other") to reading(ChapterId("other"), page = 2, completed = false, updatedAt = 99))
        assertEquals(DetailsAction.Start(ChapterId("c1"), "1"), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun download_all_ids_skips_completed_and_unreadable() {
        val rows = listOf(
            row("1", "1", listOf(chapter("c1", "1"))),
            row("1", "2", listOf(chapter("c2", "2"))),
            row("1", "3", listOf(chapter("c3", "3", readable = false))),
        )
        val downloads = mapOf(
            ChapterId("c2") to Download(ChapterId("c2"), MangaId("m1"), DownloadState.COMPLETED, 20, 20),
        )
        assertEquals(listOf(ChapterId("c1")), chaptersToDownload(rows, emptyList(), downloads))
    }

    @Test
    fun all_chosen_completed_with_equal_updated_at_offers_read_again() {
        val rows = listOf(
            row("1", "12", listOf(chapter("c12", "12"))),
            row("1", "13", listOf(chapter("c13", "13"))),
            row("1", "14", listOf(chapter("c14", "14"))),
        )
        val stamp = 500L
        val progress = mapOf(
            ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = stamp),
            ChapterId("c13") to reading(ChapterId("c13"), page = 20, completed = true, updatedAt = stamp),
            ChapterId("c14") to reading(ChapterId("c14"), page = 20, completed = true, updatedAt = stamp),
        )
        assertEquals(DetailsAction.ReadAgain(ChapterId("c12")), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun all_chosen_completed_with_non_last_newest_updated_at_offers_read_again() {
        val rows = listOf(
            row("1", "12", listOf(chapter("c12", "12"))),
            row("1", "13", listOf(chapter("c13", "13"))),
            row("1", "14", listOf(chapter("c14", "14"))),
        )
        val progress = mapOf(
            ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 999),
            ChapterId("c13") to reading(ChapterId("c13"), page = 20, completed = true, updatedAt = 500),
            ChapterId("c14") to reading(ChapterId("c14"), page = 20, completed = true, updatedAt = 100),
        )
        assertEquals(DetailsAction.ReadAgain(ChapterId("c12")), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun non_chosen_or_unmapped_progress_with_all_chosen_completed_offers_read_again() {
        val rows = listOf(
            row("1", "12", listOf(chapter("c12", "12"), chapter("other12", "12", group = "other"))),
            row("1", "13", listOf(chapter("c13", "13"))),
        )
        val progress = mapOf(
            ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 100),
            ChapterId("c13") to reading(ChapterId("c13"), page = 20, completed = true, updatedAt = 101),
            ChapterId("other12") to reading(ChapterId("other12"), page = 5, completed = false, updatedAt = 999),
            ChapterId("unmapped") to reading(ChapterId("unmapped"), page = 2, completed = false, updatedAt = 1000),
        )
        assertEquals(DetailsAction.ReadAgain(ChapterId("c12")), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun unfinished_progress_ties_are_deterministic_by_row_order() {
        val rows = listOf(
            row("1", "10", listOf(chapter("c10", "10"))),
            row("1", "11", listOf(chapter("c11", "11"))),
        )
        val p10 = reading(ChapterId("c10"), page = 3, completed = false, updatedAt = 500)
        val p11 = reading(ChapterId("c11"), page = 7, completed = false, updatedAt = 500)
        val forward = mapOf(ChapterId("c10") to p10, ChapterId("c11") to p11)
        val reversed = mapOf(ChapterId("c11") to p11, ChapterId("c10") to p10)
        val expected = DetailsAction.Continue(ChapterId("c10"), "10", 3)
        assertEquals(expected, detailsAction(rows, forward, emptyList()))
        assertEquals(expected, detailsAction(rows, reversed, emptyList()))
    }

    @Test
    fun newer_completed_chapter_beats_older_unfinished_and_continues_next() {
        val rows = (1..13).map { n -> row("1", "$n", listOf(chapter("c$n", "$n"))) }
        val progress = mapOf(
            ChapterId("c1") to reading(ChapterId("c1"), page = 5, completed = false, updatedAt = 100),
            ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 200),
        )
        assertEquals(
            DetailsAction.Continue(ChapterId("c13"), "13", 0),
            detailsAction(rows, progress, emptyList()),
        )
    }

    @Test
    fun latest_completed_chapter_without_later_row_offers_read_again_despite_older_unfinished() {
        val rows = (1..12).map { n -> row("1", "$n", listOf(chapter("c$n", "$n"))) }
        val progress = mapOf(
            ChapterId("c1") to reading(ChapterId("c1"), page = 5, completed = false, updatedAt = 100),
            ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 200),
        )
        assertEquals(DetailsAction.ReadAgain(ChapterId("c1")), detailsAction(rows, progress, emptyList()))
    }

    @Test
    fun marking_older_chapter_unread_updates_latest_timestamp_and_continues_it() {
        val rows = (1..13).map { n -> row("1", "$n", listOf(chapter("c$n", "$n"))) }
        val progress = mapOf(
            ChapterId("c1") to reading(ChapterId("c1"), page = 0, completed = false, updatedAt = 300),
            ChapterId("c12") to reading(ChapterId("c12"), page = 20, completed = true, updatedAt = 200),
        )
        assertEquals(
            DetailsAction.Continue(ChapterId("c1"), "1", 0),
            detailsAction(rows, progress, emptyList()),
        )
    }

    @Test
    fun single_latest_unfinished_entry_continues_at_saved_page() {
        val rows = listOf("1", "5", "9").map { n -> row("1", n, listOf(chapter("c$n", n))) }
        val progress = mapOf(
            ChapterId("c1") to reading(ChapterId("c1"), page = 2, completed = false, updatedAt = 100),
            ChapterId("c5") to reading(ChapterId("c5"), page = 9, completed = false, updatedAt = 500),
            ChapterId("c9") to reading(ChapterId("c9"), page = 1, completed = true, updatedAt = 200),
        )
        assertEquals(
            DetailsAction.Continue(ChapterId("c5"), "5", 9),
            detailsAction(rows, progress, emptyList()),
        )
    }

    @Test
    fun oneshot_continue_uses_null_number_payload_for_label() {
        val rows = listOf(row(null, null, listOf(chapter("oneshot", null))))
        val progress = mapOf(
            ChapterId("oneshot") to reading(ChapterId("oneshot"), page = 3, completed = false, updatedAt = 50),
        )
        assertEquals(
            DetailsAction.Continue(ChapterId("oneshot"), null, 3),
            detailsAction(rows, progress, emptyList()),
        )
    }

    @Test
    fun displayed_chapter_rows_reverse_without_mutating_canonical_order() {
        val rows = listOf("1", "2", "3").map { n -> row("1", n, listOf(chapter("c$n", n))) }
        val snapshot = rows.toList()

        val newest = displayedChapterRows(rows, newestFirst = true)
        assertEquals(listOf("3", "2", "1"), newest.map { it.number })
        assertEquals(snapshot, rows)
        assertEquals(DetailsAction.Start(ChapterId("c1"), "1"), detailsAction(rows, emptyMap(), emptyList()))

        val oldest = displayedChapterRows(rows, newestFirst = false)
        assertEquals(rows, oldest)
    }

    @Test
    fun long_strip_and_web_comic_tags_trigger_vertical_default() {
        assertTrue(hasLongStripTag(listOf(Tag("t1", "Long Strip", "format"))))
        assertTrue(hasLongStripTag(listOf(Tag("t2", "Web Comic", "format"))))
        assertFalse(hasLongStripTag(listOf(Tag("t3", "Action", "genre"))))
        assertFalse(hasLongStripTag(emptyList()))
    }
}

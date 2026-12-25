package app.bacalah.core.data

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ScanlationGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Instant

class ChapterMergerTest {
    private val groupA = ScanlationGroup(GroupId("group-a"), "Group A")
    private val groupB = ScanlationGroup(GroupId("group-b"), "Group B")
    private val groupC = ScanlationGroup(GroupId("group-c"), "Group C")

    private fun chapter(
        id: String,
        volume: String? = null,
        number: String? = null,
        title: String? = null,
        groups: List<ScanlationGroup> = listOf(groupA),
        publishAt: String = "2024-01-01T00:00:00Z",
        externalUrl: String? = null,
        unavailable: Boolean = false,
    ) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId("manga-1"),
        volume = volume,
        number = number,
        title = title,
        language = "en",
        pages = 20,
        publishAt = Instant.parse(publishAt),
        externalUrl = externalUrl,
        unavailable = unavailable,
        groups = groups,
    )

    private fun merged(vararg chapters: Chapter): List<ChapterRow> = ChapterMerger.merge(chapters.toList())

    private fun List<ChapterRow>.keys(): List<Pair<String?, String?>> = map { it.volume to it.number }

    @Test fun same_chapter_from_two_groups_becomes_one_row() {
        val first = chapter("c1", volume = "1", number = "1", groups = listOf(groupA))
        val second = chapter("c2", volume = "1", number = "1", groups = listOf(groupB))

        val rows = ChapterMerger.merge(listOf(first, second))

        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("1", row.volume)
        assertEquals("1", row.number)
        assertEquals(listOf(first, second), row.chapters)
    }

    @Test fun chapter_2_comes_before_chapter_10() {
        val rows = merged(
            chapter("c10", number = "10"),
            chapter("c2", number = "2"),
            chapter("c1", number = "1"),
        )

        assertEquals(listOf("1", "2", "10"), rows.map { it.number })
    }

    @Test fun decimal_chapter_12_5_comes_between_12_and_13() {
        val rows = merged(
            chapter("c13", volume = "1", number = "13"),
            chapter("c12-5", volume = "1", number = "12.5"),
            chapter("c12", volume = "1", number = "12"),
        )

        assertEquals(listOf("12", "12.5", "13"), rows.map { it.number })
    }

    @Test fun non_numeric_and_unnumbered_rows_come_after_numbered_chapters_without_merging_unrelated_ones() {
        val rows = merged(
            chapter("c-special", volume = "1", number = "Special", publishAt = "2024-02-01T00:00:00Z"),
            chapter("c2", volume = "1", number = "2"),
            chapter("c-blank", volume = "1", number = " ", publishAt = "2024-01-05T00:00:00Z"),
            chapter("c-extra", volume = "1", number = "Extra", publishAt = "2024-01-15T00:00:00Z"),
            chapter("c1", volume = "1", number = "1"),
            chapter("c-null", volume = "1", number = null, publishAt = "2024-01-01T00:00:00Z"),
        )

        assertEquals(listOf("1", "2", null, null, "Extra", "Special"), rows.map { it.number })
        assertEquals(listOf("c-null"), rows[2].chapters.map { it.id.value })
        assertEquals(listOf("c-blank"), rows[3].chapters.map { it.id.value })
    }

    @Test fun chapter_numbers_sort_primarily_with_volume_as_tie_break() {
        val rows = merged(
            chapter("c-none-3", number = "3"),
            chapter("c-v10-1", volume = "10", number = "1"),
            chapter("c-none-1", number = "1"),
            chapter("c-v2-1", volume = "2", number = "1"),
            chapter("c-v1-5", volume = "1", number = "5"),
            chapter("c-v1-1", volume = "1", number = "1"),
            chapter("c-none-2", number = "2"),
            chapter("c-v2-2", volume = "2", number = "2"),
            chapter("c-v2-10", volume = "2", number = "10"),
        )

        assertEquals(
            listOf(
                "1" to "1",
                "2" to "1",
                "10" to "1",
                null to "1",
                "2" to "2",
                null to "2",
                null to "3",
                "1" to "5",
                "2" to "10",
            ),
            rows.keys(),
        )
    }

    @Test fun a_missing_volume_does_not_drop_chapter_2_between_chapters_1_and_3() {
        val rows = merged(
            chapter("c1", volume = "1", number = "1"),
            chapter("c3", volume = "1", number = "3"),
            chapter("c2-no-vol", volume = null, number = "2"),
        )

        assertEquals(listOf("1", "2", "3"), rows.map { it.number })
    }

    @Test fun titled_unnumbered_chapters_group_by_volume_and_title_while_titleless_stay_separate() {
        val rows = merged(
            chapter("o1-a", volume = null, number = null, title = " Summer Bonus ", publishAt = "2024-01-02T00:00:00Z"),
            chapter("o1-b", volume = null, number = null, title = "Summer Bonus", publishAt = "2024-01-01T00:00:00Z", groups = listOf(groupB)),
            chapter("o2", volume = null, number = null, title = "Winter Bonus", publishAt = "2024-01-03T00:00:00Z"),
            chapter("t1", volume = null, number = null, title = null, publishAt = "2024-01-01T00:00:00Z"),
            chapter("t2", volume = null, number = null, title = "  ", publishAt = "2024-01-01T00:00:00Z"),
        )

        assertEquals(4, rows.size)
        val summer = rows.single { it.title == "Summer Bonus" }
        assertEquals(listOf("o1-a", "o1-b"), summer.chapters.map { it.id.value })
        val winter = rows.single { it.title == "Winter Bonus" }
        assertEquals(listOf("o2"), winter.chapters.map { it.id.value })
        assertEquals(listOf("t1", "t2"), rows.filter { it.title == null }.flatMap { r -> r.chapters.map { it.id.value } }.sorted())
    }

    @Test fun same_chapter_number_in_different_volumes_stays_in_separate_rows() {
        val rows = merged(
            chapter("c-v1", volume = "1", number = "1"),
            chapter("c-v2", volume = "2", number = "1"),
            chapter("c-v1-other-group", volume = "1", number = "1", groups = listOf(groupB)),
        )

        assertEquals(listOf("1" to "1", "2" to "1"), rows.keys())
        assertEquals(listOf("c-v1", "c-v1-other-group"), rows.first().chapters.map { it.id.value })
    }

    @Test fun non_numeric_volume_sorts_after_numeric_volumes_and_before_no_volume() {
        val rows = merged(
            chapter("c-none", number = "1"),
            chapter("c-special", volume = "Special", number = "1"),
            chapter("c-v10", volume = "10", number = "1"),
            chapter("c-v2", volume = "2", number = "1"),
            chapter("c-extra", volume = "Extra", number = "1"),
        )

        assertEquals(listOf("2", "10", "Extra", "Special", null), rows.map { it.volume })
    }

    @Test fun blank_volume_and_number_are_treated_as_missing() {
        val rows = merged(
            chapter("c1", volume = " ", number = "", title = "Oneshot"),
            chapter("c2", volume = null, number = null, title = "Bonus"),
            chapter("c3", volume = " 2 ", number = " 10 "),
        )

        assertEquals(listOf("2" to "10", null to null, null to null), rows.keys())
        assertEquals(listOf("Bonus", "Oneshot"), rows.drop(1).map { it.title })
        assertEquals(listOf("c2"), rows[1].chapters.map { it.id.value })
        assertEquals(listOf("c1"), rows[2].chapters.map { it.id.value })
    }

    @Test fun row_title_uses_first_non_blank_title_among_its_chapters() {
        val rows = merged(
            chapter("c1", number = "1", title = ""),
            chapter("c2", number = "1", title = null),
            chapter("c3", number = "1", title = "Named chapter"),
            chapter("c4", number = "1", title = "Other title"),
        )

        assertEquals("Named chapter", rows.single().title)
        assertNull(merged(chapter("c5", number = "2", title = "  ")).single().title)
    }

    @Test fun merge_of_no_chapters_is_empty() {
        assertEquals(emptyList(), ChapterMerger.merge(emptyList()))
    }

    @Test fun pick_prefers_the_earliest_ranked_group() {
        val fromB = chapter("c-b", number = "1", groups = listOf(groupB))
        val fromA = chapter("c-a", number = "1", groups = listOf(groupA))
        val fromC = chapter("c-c", number = "1", groups = listOf(groupC))
        val row = ChapterMerger.merge(listOf(fromB, fromA, fromC)).single()

        val picked = ChapterMerger.pick(row, listOf(GroupId("group-c"), GroupId("group-a")))

        assertEquals(fromC, picked)
    }

    @Test fun pick_ranks_a_chapter_by_its_best_group() {
        val fromA = chapter("c-a", number = "1", groups = listOf(groupA))
        val fromBAndC = chapter("c-bc", number = "1", groups = listOf(groupB, groupC))
        val fromB = chapter("c-b", number = "1", groups = listOf(groupB))
        val row = ChapterMerger.merge(listOf(fromA, fromBAndC, fromB)).single()

        val picked = ChapterMerger.pick(row, listOf(GroupId("group-c"), GroupId("group-b")))

        assertEquals(fromBAndC, picked)
    }

    @Test fun pick_keeps_input_order_on_tied_rank() {
        val first = chapter("c-first", number = "1", groups = listOf(groupA))
        val second = chapter("c-second", number = "1", groups = listOf(groupB))
        val row = ChapterMerger.merge(listOf(first, second)).single()

        assertEquals(first, ChapterMerger.pick(row, listOf(GroupId("group-a"), GroupId("group-b"))))
        assertEquals(first, ChapterMerger.pick(row, listOf(GroupId("group-c"))))
    }

    @Test fun pick_falls_back_to_first_readable_chapter() {
        val first = chapter("c-first", number = "1", groups = listOf(groupB))
        val second = chapter("c-second", number = "1", groups = listOf(groupA))
        val row = ChapterMerger.merge(listOf(first, second)).single()

        assertEquals(first, ChapterMerger.pick(row, listOf(GroupId("group-c"))))
        assertEquals(first, ChapterMerger.pick(row, emptyList()))
    }

    @Test fun pick_handles_chapters_with_no_groups() {
        val noGroups = chapter("c-none", number = "1", groups = emptyList())
        val fromA = chapter("c-a", number = "1", groups = listOf(groupA))
        val row = ChapterMerger.merge(listOf(noGroups, fromA)).single()

        assertEquals(noGroups, ChapterMerger.pick(row, emptyList()))
        assertEquals(noGroups, ChapterMerger.pick(row, listOf(GroupId("group-b"))))
        assertEquals(fromA, ChapterMerger.pick(row, listOf(GroupId("group-a"))))
    }

    @Test fun pick_skips_unreadable_chapters() {
        val externalOnly = ChapterMerger.merge(
            listOf(chapter("c-ext", number = "1", externalUrl = "https://example.com/read")),
        ).single()

        assertNull(ChapterMerger.pick(externalOnly, listOf(GroupId("group-a"))))

        val externalFromA = chapter(
            "c-ext-a",
            number = "1",
            groups = listOf(groupA),
            externalUrl = "https://example.com/read",
        )
        val unavailableFromB = chapter("c-unavail-b", number = "1", groups = listOf(groupB), unavailable = true)
        val readableFromB = chapter("c-ok-b", number = "1", groups = listOf(groupB))
        val row = ChapterMerger.merge(listOf(externalFromA, unavailableFromB, readableFromB)).single()

        assertEquals(readableFromB, ChapterMerger.pick(row, listOf(GroupId("group-a"), GroupId("group-b"))))
    }

    @Test fun search_matches_number_volume_and_title() {
        val volume2 = chapter("c-vol2", volume = "2", number = "1", title = "Opening")
        val chapter12 = chapter("c-12", volume = "1", number = "12", title = "The beginning")
        val chapter12_5 = chapter("c-12-5", volume = "1", number = "12.5", title = "Extra story")
        val chapter2 = chapter("c-2", volume = "1", number = "2", title = null)
        val other = chapter("c-other", volume = "3", number = "7", title = "Something else")
        val rows = ChapterMerger.merge(listOf(volume2, chapter12, chapter12_5, chapter2, other))

        // Number prefix: "12" matches "12" and "12.5".
        assertEquals(
            listOf(chapter12, chapter12_5),
            ChapterMerger.search(rows, "12").flatMap { it.chapters },
        )
        // "2" matches the row in volume 2 (Ch. 1) and the row whose number starts with 2 (Ch. 2), in row order.
        assertEquals(
            listOf(volume2, chapter2),
            ChapterMerger.search(rows, "2").flatMap { it.chapters },
        )
        // Title contains, ignoring case in both directions.
        assertEquals(
            listOf(chapter12_5),
            ChapterMerger.search(rows, "extra").flatMap { it.chapters },
        )
        assertEquals(
            listOf(chapter12_5),
            ChapterMerger.search(rows, "EXTRA").flatMap { it.chapters },
        )
        assertEquals(
            listOf(chapter12),
            ChapterMerger.search(rows, "beginning").flatMap { it.chapters },
        )
        assertEquals(
            listOf(other),
            ChapterMerger.search(rows, "SOME").flatMap { it.chapters },
        )
        // Surrounding whitespace in the query is ignored.
        assertEquals(
            listOf(chapter12, chapter12_5),
            ChapterMerger.search(rows, "  12 ").flatMap { it.chapters },
        )
    }

    @Test fun blank_search_returns_every_row() {
        val rows = merged(
            chapter("c1", volume = "1", number = "1"),
            chapter("c2", volume = "1", number = "2", title = "Second"),
        )

        assertEquals(rows, ChapterMerger.search(rows, ""))
        assertSame(rows, ChapterMerger.search(rows, "   "))
    }

    @Test fun search_returns_no_rows_when_nothing_matches() {
        val rows = merged(
            chapter("c1", volume = "1", number = "1", title = null),
            chapter("c2", volume = "1", number = "12", title = "The beginning"),
        )

        assertEquals(emptyList(), ChapterMerger.search(rows, "99"))
        assertEquals(emptyList(), ChapterMerger.search(rows, "volume 1"))
        assertEquals(emptyList(), ChapterMerger.search(rows, "null"))
    }

    @Test fun next_returns_the_following_row_and_null_at_the_end() {
        val rows = ChapterMerger.merge(
            listOf(
                chapter("c1-a", number = "1"),
                chapter("c1-b", number = "1", groups = listOf(groupB)),
                chapter("c2", number = "2"),
                chapter("c3", number = "3"),
            ),
        )

        assertEquals(rows[1], ChapterMerger.next(rows, ChapterId("c1-a")))
        assertEquals(rows[1], ChapterMerger.next(rows, ChapterId("c1-b")))
        assertEquals(rows[2], ChapterMerger.next(rows, ChapterId("c2")))
        assertNull(ChapterMerger.next(rows, ChapterId("c3")))
        assertNull(ChapterMerger.next(rows, ChapterId("missing")))
        assertNull(ChapterMerger.next(emptyList(), ChapterId("c1-a")))
    }
}

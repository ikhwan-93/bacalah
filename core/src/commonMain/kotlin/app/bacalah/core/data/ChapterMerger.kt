package app.bacalah.core.data

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import kotlin.time.Instant

/**
 * Pure grouping, ordering, selection and search over a manga's chapters.
 */
object ChapterMerger {
    /**
     * Groups [chapters] into one [ChapterRow] per (volume, number).
     *
     * Null, blank and whitespace-only volume and number values are treated as missing, and row
     * keys are trimmed; chapters are kept unchanged. Chapters with the same trimmed volume and
     * number share a row, including across scanlation groups.
     *
     * Rows are returned in reading order:
     * 1. Rows with a volume come before rows without one. Numeric volumes sort numerically
     *    ("2" before "10"), then non-numeric volumes by string, then rows without a volume.
     * 2. Inside a volume (and among rows without a volume), numbered chapters come first in
     *    numeric order ("12.5" between "12" and "13"). Unnumbered chapters (missing or
     *    unparseable numbers) come after them, earliest [Chapter.publishAt] first, using the
     *    earliest publish time among the row's chapters.
     *
     * Ties keep the input order. Within a row, [ChapterRow.chapters] keeps the input order and
     * holds every variant (readable or not). [ChapterRow.title] is the first non-blank title
     * among the row's chapters, or null.
     */
    fun merge(chapters: List<Chapter>): List<ChapterRow> {
        val grouped = LinkedHashMap<Pair<String?, String?>, MutableList<Chapter>>()
        for (chapter in chapters) {
            val key = chapter.volume.asKey() to chapter.number.asKey()
            grouped.getOrPut(key) { mutableListOf() }.add(chapter)
        }
        return grouped
            .map { (key, variants) ->
                SortableRow(
                    row = ChapterRow(
                        volume = key.first,
                        number = key.second,
                        title = variants.firstNotNullOfOrNull { chapter ->
                            chapter.title?.trim()?.takeIf { it.isNotEmpty() }
                        },
                        chapters = variants.toList(),
                    ),
                    volumeNumber = key.first?.toDoubleOrNull(),
                    chapterNumber = key.second?.toDoubleOrNull(),
                    earliestPublishAt = variants.minOf { it.publishAt },
                )
            }
            .sortedWith(ROW_ORDER)
            .map { it.row }
    }

    /**
     * Picks the chapter a row should open: among the row's readable chapters, the one belonging
     * to the earliest ranked group in [preferredGroups]. A chapter's rank is that of its
     * best-ranked group; chapters without a preferred group rank last. Ties keep input order.
     * Falls back to the first readable chapter, or null when none is readable.
     */
    fun pick(row: ChapterRow, preferredGroups: List<GroupId>): Chapter? {
        var best: Chapter? = null
        var bestRank = Int.MAX_VALUE
        for (chapter in row.chapters) {
            if (!chapter.readable) continue
            val rank = chapter.groups.minOfOrNull { group ->
                val index = preferredGroups.indexOf(group.id)
                if (index >= 0) index else Int.MAX_VALUE
            } ?: Int.MAX_VALUE
            if (best == null || rank < bestRank) {
                best = chapter
                bestRank = rank
            }
        }
        return best
    }

    /**
     * Keeps rows whose number starts with [query], whose volume equals it, or whose title
     * contains it, ignoring case. A blank query returns [rows] unchanged; row order is kept.
     */
    fun search(rows: List<ChapterRow>, query: String): List<ChapterRow> {
        val needle = query.trim()
        if (needle.isEmpty()) return rows
        return rows.filter { row ->
            row.number?.startsWith(needle, ignoreCase = true) == true ||
                row.volume?.equals(needle, ignoreCase = true) == true ||
                row.title?.contains(needle, ignoreCase = true) == true
        }
    }

    /** Returns the row after the one containing [current], or null if there is none. */
    fun next(rows: List<ChapterRow>, current: ChapterId): ChapterRow? {
        val index = rows.indexOfFirst { row -> row.chapters.any { it.id == current } }
        return if (index >= 0 && index < rows.lastIndex) rows[index + 1] else null
    }

    private fun String?.asKey(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private class SortableRow(
        val row: ChapterRow,
        val volumeNumber: Double?,
        val chapterNumber: Double?,
        val earliestPublishAt: Instant,
    )

    private val ROW_ORDER = Comparator<SortableRow> { a, b ->
        val volumeOrder = compareVolumes(a, b)
        if (volumeOrder != 0) volumeOrder else compareChapterNumbers(a, b)
    }

    private fun compareVolumes(a: SortableRow, b: SortableRow): Int {
        val aVolume = a.row.volume
        val bVolume = b.row.volume
        return when {
            aVolume == null && bVolume == null -> 0
            aVolume == null -> 1
            bVolume == null -> -1
            a.volumeNumber != null && b.volumeNumber != null -> {
                val numeric = a.volumeNumber.compareTo(b.volumeNumber)
                if (numeric != 0) numeric else aVolume.compareTo(bVolume)
            }
            a.volumeNumber != null -> -1
            b.volumeNumber != null -> 1
            else -> aVolume.compareTo(bVolume)
        }
    }

    private fun compareChapterNumbers(a: SortableRow, b: SortableRow): Int {
        return when {
            a.chapterNumber != null && b.chapterNumber != null -> {
                val numeric = a.chapterNumber.compareTo(b.chapterNumber)
                if (numeric != 0) numeric else (a.row.number ?: "").compareTo(b.row.number ?: "")
            }
            a.chapterNumber != null -> -1
            b.chapterNumber != null -> 1
            else -> {
                val published = a.earliestPublishAt.compareTo(b.earliestPublishAt)
                if (published != 0) published else (a.row.number ?: "").compareTo(b.row.number ?: "")
            }
        }
    }
}

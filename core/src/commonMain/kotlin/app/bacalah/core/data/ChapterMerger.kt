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
     * Groups [chapters] into rows by volume and number (or, for unnumbered chapters, by title or id).
     *
     * Null, blank and whitespace-only volume and number values are treated as missing, and row
     * keys are trimmed; chapters are kept unchanged. Chapters with a non-blank number and the
     * same trimmed volume and number share a row, including across scanlation groups.
     * Unnumbered chapters (`number` missing or blank) do not merge with one another merely
     * because they share a volume: titled ones group by `(volume, trimmed non-blank title)`, and
     * titleless ones each get their own row keyed by chapter id.
     *
     * Rows are returned in reading order, primarily by chapter number rather than volume:
     * 1. Numbered chapters (numeric `number`) come first in numeric chapter order ("12.5" between
     *    "12" and "13"), so a chapter with a missing volume still lands in its numeric place.
     *    Ties on chapter number break by volume (numeric volumes numerically, then non-numeric
     *    volumes by string, then missing volume), then by the number string and first chapter id.
     * 2. Rows without a numeric chapter number (null/blank or non-numeric like "Extra") come after
     *    all numbered rows, ordered by volume, then earliest [Chapter.publishAt] among the row's
     *    chapters, then title, number and first chapter id for determinism.
     *
     * Within a row, [ChapterRow.chapters] keeps the input order and holds every variant (readable
     * or not). [ChapterRow.title] is the first non-blank title among the row's chapters, or null.
     */
    fun merge(chapters: List<Chapter>): List<ChapterRow> {
        val grouped = LinkedHashMap<RowKey, MutableList<Chapter>>()
        for (chapter in chapters) {
            val key = rowKeyOf(chapter)
            grouped.getOrPut(key) { mutableListOf() }.add(chapter)
        }
        return grouped
            .map { (key, variants) ->
                SortableRow(
                    row = ChapterRow(
                        volume = key.volume,
                        number = key.number,
                        title = variants.firstNotNullOfOrNull { chapter ->
                            chapter.title?.trim()?.takeIf { it.isNotEmpty() }
                        },
                        chapters = variants.toList(),
                    ),
                    volumeNumber = key.volume?.toDoubleOrNull(),
                    chapterNumber = key.number?.toDoubleOrNull(),
                    earliestPublishAt = variants.minOf { it.publishAt },
                )
            }
            .sortedWith(ROW_ORDER)
            .map { it.row }
    }

    private data class RowKey(val volume: String?, val number: String?, val discriminator: String)

    private fun rowKeyOf(chapter: Chapter): RowKey {
        val volume = chapter.volume.asKey()
        val number = chapter.number.asKey()
        if (number != null) return RowKey(volume, number, "number")
        val title = chapter.title?.trim()?.takeIf { it.isNotEmpty() }
        return if (title != null) {
            RowKey(volume, null, "title:$title")
        } else {
            RowKey(volume, null, "id:${chapter.id.value}")
        }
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
        when {
            (a.chapterNumber != null) != (b.chapterNumber != null) -> if (a.chapterNumber != null) -1 else 1
            a.chapterNumber != null && b.chapterNumber != null -> compareNumbered(a, b)
            else -> compareUnnumbered(a, b)
        }
    }

    private fun compareNumbered(a: SortableRow, b: SortableRow): Int {
        val byChapter = a.chapterNumber!!.compareTo(b.chapterNumber!!)
        if (byChapter != 0) return byChapter
        val byVolume = compareVolumes(a, b)
        if (byVolume != 0) return byVolume
        val byNumberString = (a.row.number ?: "").compareTo(b.row.number ?: "")
        if (byNumberString != 0) return byNumberString
        return a.row.chapters.firstOrNull()?.id?.value.orEmpty().compareTo(b.row.chapters.firstOrNull()?.id?.value.orEmpty())
    }

    private fun compareUnnumbered(a: SortableRow, b: SortableRow): Int {
        val byVolume = compareVolumes(a, b)
        if (byVolume != 0) return byVolume
        val byPublish = a.earliestPublishAt.compareTo(b.earliestPublishAt)
        if (byPublish != 0) return byPublish
        val byTitle = (a.row.title ?: "").compareTo(b.row.title ?: "")
        if (byTitle != 0) return byTitle
        val byNumber = (a.row.number ?: "").compareTo(b.row.number ?: "")
        if (byNumber != 0) return byNumber
        return a.row.chapters.firstOrNull()?.id?.value.orEmpty().compareTo(b.row.chapters.firstOrNull()?.id?.value.orEmpty())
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
}


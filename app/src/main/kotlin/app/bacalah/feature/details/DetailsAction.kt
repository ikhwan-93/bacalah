package app.bacalah.feature.details

import app.bacalah.core.data.ChapterMerger
import app.bacalah.core.data.ReadingProgress
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadState
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.Tag

sealed interface DetailsAction {
    data class Start(val chapterId: ChapterId, val number: String?) : DetailsAction
    data class Continue(val chapterId: ChapterId, val number: String?, val page: Int) : DetailsAction
    data class ReadAgain(val chapterId: ChapterId) : DetailsAction
    data object Unavailable : DetailsAction
}

/**
 * The version of [row] a reader opens by default: the preferred group's version when present,
 * otherwise the first readable version, or null when the row has no readable version.
 */
fun chosenChapter(row: ChapterRow, preferredGroups: List<GroupId>): Chapter? {
    val readable = row.chapters.filter { it.readable }
    if (readable.isEmpty()) return null
    return ChapterMerger.pick(row.copy(chapters = readable), preferredGroups) ?: readable.first()
}

fun detailsAction(
    rows: List<ChapterRow>,
    progress: Map<ChapterId, ReadingProgress>,
    preferredGroups: List<GroupId>,
): DetailsAction {
    val chosenRows = rows.mapIndexedNotNull { index, row ->
        chosenChapter(row, preferredGroups)?.let { Triple(index, row, it) }
    }
    val first = chosenRows.firstOrNull() ?: return DetailsAction.Unavailable
    val firstRow = first.second
    val firstChapter = first.third

    if (chosenRows.all { (_, _, chosen) -> progress[chosen.id]?.completed == true }) {
        return DetailsAction.ReadAgain(firstChapter.id)
    }

    val mapped = progress.values.mapNotNull { p ->
        val rowIndex = rows.indexOfFirst { row -> row.chapters.any { c -> c.id == p.chapterId } }
        if (rowIndex < 0) return@mapNotNull null
        val chosen = chosenChapter(rows[rowIndex], preferredGroups) ?: return@mapNotNull null
        Triple(rowIndex, chosen, p)
    }
    val byNewestThenRowOrder = compareByDescending<Triple<Int, Chapter, ReadingProgress>> { it.third.updatedAt }
        .thenBy { it.first }
        .thenBy { it.third.chapterId.value }

    val latest = mapped.sortedWith(byNewestThenRowOrder).firstOrNull()
        ?: return DetailsAction.Start(firstChapter.id, firstRow.number)
    if (!latest.third.completed) {
        return DetailsAction.Continue(latest.second.id, rows[latest.first].number, latest.third.page)
    }
    val next = chosenRows.firstOrNull { it.first > latest.first }
        ?: return DetailsAction.ReadAgain(firstChapter.id)
    return DetailsAction.Continue(next.third.id, next.second.number, 0)
}

/** Chosen readable chapters that do not already have a COMPLETED download. */
fun chaptersToDownload(
    rows: List<ChapterRow>,
    preferredGroups: List<GroupId>,
    downloads: Map<ChapterId, Download>,
): List<ChapterId> =
    rows.mapNotNull { chosenChapter(it, preferredGroups)?.id }
        .distinct()
        .filter { downloads[it]?.state != DownloadState.COMPLETED }

/** Display-only chapter order; never feed the result into progress, CTA, or next-chapter logic. */
internal fun displayedChapterRows(rows: List<ChapterRow>, newestFirst: Boolean): List<ChapterRow> =
    if (newestFirst) rows.reversed() else rows

/** True when a tag name marks a long-strip or web-comic series. */
fun hasLongStripTag(tags: List<Tag>): Boolean = tags.any { tag ->
    val name = tag.name.lowercase()
    "long strip" in name || "web comic" in name
}

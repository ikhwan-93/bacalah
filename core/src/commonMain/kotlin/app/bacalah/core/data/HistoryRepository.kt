package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class ContinueReading(
    val manga: Manga,
    val chapterId: ChapterId,
    val chapterNumber: String?,
    val page: Int,
    val updatedAt: Instant,
)

/**
 * The "continue reading" shelf: one row per manga holding the chapter and page last opened.
 * [now] is read for every timestamp written, so tests can control the clock.
 */
class HistoryRepository(
    private val db: BacalahDb,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /** Replaces the manga's history row with [chapterId] at [page] and the current time. */
    suspend fun record(mangaId: MangaId, chapterId: ChapterId, page: Int) {
        db.historyQueries.upsertHistory(
            mangaId = mangaId.value,
            chapterId = chapterId.value,
            page = page.toLong(),
            updatedAt = now(),
        )
    }

    /** Recorded manga, most recently read first. [chapterNumber] is null when the chapter is not stored. */
    fun continueReading(limit: Int = 12): Flow<List<ContinueReading>> =
        db.historyQueries.selectContinueReading(limit.toLong())
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows ->
                rows.map { row ->
                    ContinueReading(
                        manga = storedManga(
                            id = row.id,
                            title = row.title,
                            coverFileName = row.coverFileName,
                            contentRating = row.contentRating,
                            addedAt = row.addedAt,
                        ),
                        chapterId = ChapterId(row.chapterId),
                        chapterNumber = row.number,
                        page = row.page.toInt(),
                        updatedAt = Instant.fromEpochMilliseconds(row.updatedAt),
                    )
                }
            }

    /** Removes the manga from the continue-reading shelf. */
    suspend fun remove(mangaId: MangaId) {
        db.historyQueries.deleteHistory(mangaId.value)
    }
}

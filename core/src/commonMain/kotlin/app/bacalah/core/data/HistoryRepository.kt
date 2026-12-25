package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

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
    /**
     * Replaces the manga's history row with [chapterId] at [page] and the current time. When no manga row
     * exists for [mangaId] yet (the chapter was opened from a search result or a deep link), a placeholder
     * row is inserted in the same transaction so `selectContinueReading`, which joins on `manga`, can show
     * it. An existing manga row is never modified: `insertMangaIfAbsent` ignores it, so its title, reading
     * direction and added time survive.
     */
    suspend fun record(mangaId: MangaId, chapterId: ChapterId, page: Int) = withContext(Dispatchers.Default) {
        val timestamp = now()
        db.transaction {
            db.mangaQueries.insertMangaIfAbsent(
                id = mangaId.value,
                title = "",
                coverFileName = null,
                contentRating = ContentRating.SAFE.wire,
                readingDirection = null,
                addedAt = timestamp,
            )
            db.historyQueries.upsertHistory(
                mangaId = mangaId.value,
                chapterId = chapterId.value,
                page = page.toLong(),
                updatedAt = timestamp,
            )
        }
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
            .flowOn(Dispatchers.Default)

    /** Removes the manga from the continue-reading shelf. */
    suspend fun remove(mangaId: MangaId) = withContext(Dispatchers.Default) {
        db.historyQueries.deleteHistory(mangaId.value)
    }
}

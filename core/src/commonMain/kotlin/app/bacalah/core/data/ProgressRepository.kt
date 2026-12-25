package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ReadingDirection
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class ReadingProgress(
    val chapterId: ChapterId,
    val mangaId: MangaId,
    val page: Int,
    val completed: Boolean,
    val updatedAt: Instant,
)

/**
 * Per-chapter reading progress and the reading direction chosen for one series.
 * [now] is read for every timestamp written, so tests can control the clock.
 */
class ProgressRepository(
    private val db: BacalahDb,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    fun progress(chapterId: ChapterId): Flow<ReadingProgress?> =
        db.progressQueries.selectProgress(chapterId.value)
            .asFlow()
            .mapToOneOrNull(Dispatchers.Default)
            .map { it?.toModel() }
            .flowOn(Dispatchers.Default)

    suspend fun save(progress: ReadingProgress) = withContext(Dispatchers.Default) {
        db.progressQueries.upsertProgress(
            chapterId = progress.chapterId.value,
            mangaId = progress.mangaId.value,
            page = progress.page.toLong(),
            completed = if (progress.completed) 1L else 0L,
            updatedAt = progress.updatedAt.toEpochMilliseconds(),
        )
    }

    /** The progress row for [mangaId] with the latest [ReadingProgress.updatedAt], or null when never read. */
    suspend fun lastRead(mangaId: MangaId): ReadingProgress? = withContext(Dispatchers.Default) {
        db.progressQueries.selectLastRead(mangaId.value).executeAsOneOrNull()?.toModel()
    }

    /** Stored progress rows for [mangaId], most recently updated first. */
    fun progressForManga(mangaId: MangaId): Flow<List<ReadingProgress>> =
        db.progressQueries.selectProgressByManga(mangaId.value)
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toModel() } }
            .flowOn(Dispatchers.Default)

    /**
     * Marks one chapter as read or unread. An existing row keeps its page; a new row starts at page 0.
     * Marking unread only clears the completed flag and keeps the page.
     */
    suspend fun setChapterRead(chapterId: ChapterId, mangaId: MangaId, read: Boolean) = withContext(Dispatchers.Default) {
        val timestamp = now()
        val existing = db.progressQueries.selectProgress(chapterId.value).executeAsOneOrNull()
        db.progressQueries.upsertProgress(
            chapterId = chapterId.value,
            mangaId = mangaId.value,
            page = existing?.page ?: 0L,
            completed = if (read) 1L else 0L,
            updatedAt = timestamp,
        )
    }

    /** The reading direction stored for [mangaId], or null when none is stored and the default applies. */
    fun readingDirection(mangaId: MangaId): Flow<ReadingDirection?> =
        db.mangaQueries.selectMangaById(mangaId.value)
            .asFlow()
            .mapToOneOrNull(Dispatchers.Default)
            .map { row -> ReadingDirection.entries.firstOrNull { it.name == row?.readingDirection } }
            .flowOn(Dispatchers.Default)

    /**
     * Stores [direction] on the manga row. The direction is a column of `manga`, so when no row exists for
     * [mangaId] a placeholder is saved first; it does not make the manga a library entry.
     */
    suspend fun setReadingDirection(mangaId: MangaId, direction: ReadingDirection) = withContext(Dispatchers.Default) {
        db.transaction {
            db.mangaQueries.insertMangaIfAbsent(
                id = mangaId.value,
                title = "",
                coverFileName = null,
                contentRating = ContentRating.SAFE.wire,
                readingDirection = direction.name,
                addedAt = now(),
            )
            db.mangaQueries.setReadingDirection(
                readingDirection = direction.name,
                id = mangaId.value,
            )
        }
    }

    private fun app.bacalah.core.db.ReadingProgress.toModel(): ReadingProgress = ReadingProgress(
        chapterId = ChapterId(chapterId),
        mangaId = MangaId(mangaId),
        page = page.toInt(),
        completed = completed != 0L,
        updatedAt = Instant.fromEpochMilliseconds(updatedAt),
    )
}

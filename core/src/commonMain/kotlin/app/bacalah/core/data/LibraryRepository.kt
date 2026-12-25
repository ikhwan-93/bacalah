package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.db.SelectLibraryEntriesWithLastRead
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingStatus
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

data class LibraryEntry(
    val manga: Manga,
    val status: ReadingStatus,
    val updatedAt: Instant,
    val lastReadChapterId: ChapterId?,
)

/**
 * The user's saved manga. [now] is read for every timestamp written, so tests can control the clock.
 */
class LibraryRepository(
    private val db: BacalahDb,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /** Saved manga, most recently changed first, each with the chapter read most recently for it. */
    fun entries(): Flow<List<LibraryEntry>> =
        db.libraryQueries.selectLibraryEntriesWithLastRead()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toEntry() } }
            .flowOn(Dispatchers.Default)

    fun contains(mangaId: MangaId): Flow<Boolean> =
        db.libraryQueries.selectLibraryEntry(mangaId.value)
            .asFlow()
            .mapToOneOrNull(Dispatchers.Default)
            .map { it != null }
            .flowOn(Dispatchers.Default)

    /**
     * Saves [manga] with status [ReadingStatus.READING] when it is not in the library yet. An existing row keeps
     * its stored reading direction and added time, and an existing library entry keeps its status and change time.
     */
    suspend fun add(manga: Manga) = withContext(Dispatchers.Default) {
        val timestamp = now()
        db.transaction {
            db.mangaQueries.insertMangaIfAbsent(
                id = manga.id.value,
                title = manga.title,
                coverFileName = manga.coverFileName,
                contentRating = manga.contentRating.wire,
                readingDirection = null,
                addedAt = timestamp,
            )
            db.mangaQueries.updateMangaDetails(
                title = manga.title,
                coverFileName = manga.coverFileName,
                contentRating = manga.contentRating.wire,
                id = manga.id.value,
            )
            if (db.libraryQueries.selectLibraryEntry(manga.id.value).executeAsOneOrNull() == null) {
                db.libraryQueries.upsertLibraryEntry(
                    mangaId = manga.id.value,
                    status = ReadingStatus.READING.name,
                    updatedAt = timestamp,
                )
            }
        }
    }

    /** Takes the manga out of the library, leaving its stored details, reading progress and history in place. */
    suspend fun remove(mangaId: MangaId) = withContext(Dispatchers.Default) {
        db.libraryQueries.deleteLibraryEntry(mangaId.value)
    }

    /** Changes the status of a manga that is in the library and stamps it with the current time. */
    suspend fun setStatus(mangaId: MangaId, status: ReadingStatus) = withContext(Dispatchers.Default) {
        db.libraryQueries.updateLibraryStatus(
            status = status.name,
            updatedAt = now(),
            mangaId = mangaId.value,
        )
    }

    /**
     * Marks each of [chapterIds] as read or unread for [mangaId]. An existing progress row keeps its page; a new row
     * starts at page 0. Marking unread only clears the completed flag and keeps the page.
     */
    suspend fun setChaptersRead(mangaId: MangaId, chapterIds: List<ChapterId>, read: Boolean) = withContext(Dispatchers.Default) {
        val timestamp = now()
        db.transaction {
            chapterIds.forEach { chapterId ->
                val existing = db.progressQueries.selectProgress(chapterId.value).executeAsOneOrNull()
                db.progressQueries.upsertProgress(
                    chapterId = chapterId.value,
                    mangaId = mangaId.value,
                    page = existing?.page ?: 0L,
                    completed = if (read) 1L else 0L,
                    updatedAt = timestamp,
                )
            }
        }
    }

    private fun SelectLibraryEntriesWithLastRead.toEntry(): LibraryEntry = LibraryEntry(
        manga = storedManga(
            id = id,
            title = title,
            coverFileName = coverFileName,
            contentRating = contentRating,
            addedAt = addedAt,
        ),
        status = ReadingStatus.entries.firstOrNull { it.name == status } ?: ReadingStatus.READING,
        updatedAt = Instant.fromEpochMilliseconds(updatedAt),
        lastReadChapterId = lastReadChapterId?.let(::ChapterId),
    )
}

/**
 * Rebuilds a [Manga] from the columns the local database stores. Fields MangaDex sends that are not stored keep
 * empty values, and the stored added time stands in for [Manga.updatedAt].
 */
internal fun storedManga(
    id: String,
    title: String,
    coverFileName: String?,
    contentRating: String,
    addedAt: Long,
): Manga = Manga(
    id = MangaId(id),
    title = title,
    altTitles = emptyList(),
    description = null,
    coverFileName = coverFileName,
    authors = emptyList(),
    artists = emptyList(),
    tags = emptyList(),
    status = PublicationStatus.UNKNOWN,
    year = null,
    contentRating = ContentRating.entries.firstOrNull { it.wire == contentRating } ?: ContentRating.UNKNOWN,
    originalLanguage = "",
    availableLanguages = emptyList(),
    lastVolume = null,
    lastChapter = null,
    updatedAt = Instant.fromEpochMilliseconds(addedAt),
)

package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

data class MangaDetails(val manga: Manga, val statistics: MangaStatistics)

class MangaRepository(
    private val api: MangaDexApi,
    private val db: BacalahDb,
    private val settings: SettingsRepository,
) {
    /**
     * Refreshes [id] with the reading language, stores its details without touching a stored reading direction
     * or added time, and combines it with its single-manga statistics.
     */
    suspend fun details(id: MangaId): MangaDetails {
        val language = settings.language.first()
        val manga = api.manga(listOf(id), language).firstOrNull()
            ?: throw MangaDexException.Unexpected("manga not found: ${id.value}", null)
        saveManga(manga)
        val statistics = api.statistics(id)
        return MangaDetails(manga, statistics)
    }

    /**
     * Emits the stored chapters first, then fetches every feed page, merges them, replaces the stored chapters
     * with their reading-order index and emits again.
     */
    fun chapters(mangaId: MangaId): Flow<List<ChapterRow>> = flow {
        emit(storedRows(mangaId))
        val policy = settings.contentPolicy.first()
        val fetched = mutableListOf<Chapter>()
        var offset = 0
        while (true) {
            val page = api.chapters(mangaId, policy, offset, CHAPTER_PAGE_SIZE)
            fetched += page.items
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total) break
        }
        val rows = ChapterMerger.merge(fetched)
        db.transaction {
            db.chapterQueries.deleteChaptersByManga(mangaId.value)
            rows.forEachIndexed { index, row ->
                row.chapters.forEach { chapter ->
                    db.chapterQueries.upsertChapter(
                        id = chapter.id.value,
                        mangaId = mangaId.value,
                        volume = chapter.volume,
                        number = chapter.number,
                        title = chapter.title,
                        language = chapter.language,
                        pages = chapter.pages.toLong(),
                        publishAt = chapter.publishAt.toEpochMilliseconds(),
                        externalUrl = chapter.externalUrl,
                        unavailable = if (chapter.unavailable) 1L else 0L,
                        groups = encodeStoredGroups(chapter.groups),
                        chapterIndex = index.toLong(),
                    )
                }
            }
        }
        emit(rows)
    }

    suspend fun searchChapters(mangaId: MangaId, query: String): List<ChapterRow> =
        ChapterMerger.search(storedRows(mangaId), query)

    suspend fun chapter(chapterId: ChapterId): Chapter? {
        val stored = db.chapterQueries.selectChapterById(chapterId.value).executeAsOneOrNull()
        if (stored != null) return stored.toChapter()
        return api.chapter(chapterId)
    }

    /** The stored manga row for [id], or null when not stored locally. Never calls the network. */
    suspend fun storedManga(id: MangaId): Manga? =
        db.mangaQueries.selectMangaById(id.value).executeAsOneOrNull()?.let { row ->
            storedManga(row.id, row.title, row.coverFileName, row.contentRating, row.addedAt)
        }

    private fun storedRows(mangaId: MangaId): List<ChapterRow> =
        ChapterMerger.merge(
            db.chapterQueries.selectChaptersByManga(mangaId.value).executeAsList().map { it.toChapter() },
        )

    private fun saveManga(manga: Manga) {
        db.transaction {
            db.mangaQueries.insertMangaIfAbsent(
                id = manga.id.value,
                title = manga.title,
                coverFileName = manga.coverFileName,
                contentRating = manga.contentRating.wire,
                readingDirection = null,
                addedAt = Clock.System.now().toEpochMilliseconds(),
            )
            db.mangaQueries.updateMangaDetails(
                title = manga.title,
                coverFileName = manga.coverFileName,
                contentRating = manga.contentRating.wire,
                id = manga.id.value,
            )
        }
    }

    private companion object {
        const val CHAPTER_PAGE_SIZE = 500
    }
}

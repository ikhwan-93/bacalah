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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

data class MangaDetails(val manga: Manga, val statistics: MangaStatistics)

class MangaRepository(
    private val api: MangaDexApi,
    private val db: BacalahDb,
    private val settings: SettingsRepository,
) {
    /**
     * Refreshes [id] with the reading language, stores its details without touching a stored reading direction
     * or added time, and combines it with its single-manga statistics. When statistics fail (but the manga itself
     * loaded), returns fallback empty statistics so a statistics outage never blocks the details screen.
     */
    suspend fun details(id: MangaId): MangaDetails {
        val language = settings.language.first()
        val manga = api.manga(listOf(id), language).firstOrNull()
            ?: throw MangaDexException.Unexpected("manga not found: ${id.value}", null)
        withContext(Dispatchers.Default) { saveManga(manga) }
        val statistics = try {
            api.statistics(id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            MangaStatistics(mangaId = id, rating = null, votes = null, follows = 0L)
        }
        return MangaDetails(manga, statistics)
    }

    /**
     * Emits the stored chapters first (never touching the network for them), then fetches and refreshes from the
     * network. Database reads and writes run on [Dispatchers.Default]; a refresh failure after the stored emission
     * propagates to the collector while the stored rows remain intact in the database.
     */
    fun chapters(mangaId: MangaId): Flow<List<ChapterRow>> = flow {
        emit(storedChapters(mangaId))
        emit(refreshChapters(mangaId))
    }.flowOn(Dispatchers.Default)

    /** Stored chapter rows for [mangaId] merged into reading order. Reads the local database only. */
    suspend fun storedChapters(mangaId: MangaId): List<ChapterRow> =
        withContext(Dispatchers.Default) { storedRows(mangaId) }

    /**
     * Fetches every feed page for `settings.contentPolicy`, merges the fetched chapters, and replaces stored rows
     * ONLY for the languages in `policy.languages` (chapters referenced by a download row are also kept).
     * All feed pages are fetched into memory BEFORE the single database transaction runs, so a network failure
     * mid-pagination never deletes or partially overwrites stored chapters. Returns the merged fetched rows.
     */
    suspend fun refreshChapters(mangaId: MangaId): List<ChapterRow> {
        val policy = settings.contentPolicy.first()
        val fetched = mutableListOf<Chapter>()
        var offset = 0
        while (true) {
            val page = api.chapters(mangaId, policy, offset, CHAPTER_PAGE_SIZE)
            fetched += page.items
            offset += page.items.size
            if (page.items.isEmpty() || !page.hasMore) break
        }
        val rows = ChapterMerger.merge(fetched)
        withContext(Dispatchers.Default) {
            db.transaction {
                policy.languages.distinct().forEach { language ->
                    db.chapterQueries.deleteChaptersByMangaForLanguage(mangaId.value, language)
                }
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
        }
        return rows
    }

    suspend fun searchChapters(mangaId: MangaId, query: String): List<ChapterRow> =
        withContext(Dispatchers.Default) { ChapterMerger.search(storedRows(mangaId), query) }

    suspend fun chapter(chapterId: ChapterId): Chapter? {
        val stored = withContext(Dispatchers.Default) {
            db.chapterQueries.selectChapterById(chapterId.value).executeAsOneOrNull()?.toChapter()
        }
        if (stored != null) return stored
        return api.chapter(chapterId)
    }

    /** The stored manga row for [id] enriched with cached metadata when available, or null when not stored locally. */
    suspend fun storedManga(id: MangaId): Manga? = withContext(Dispatchers.Default) {
        db.mangaQueries.selectMangaById(id.value).executeAsOneOrNull()?.let { row ->
            val cached = settings.cachedMangaMetaJson(id.value)?.let { MangaMetaCodec.decode(it) }
            cached ?: storedManga(row.id, row.title, row.coverFileName, row.contentRating, row.addedAt)
        }
    }

    private fun storedRows(mangaId: MangaId): List<ChapterRow> =
        ChapterMerger.merge(
            db.chapterQueries.selectChaptersByManga(mangaId.value).executeAsList().map { it.toChapter() },
        )

    private suspend fun saveManga(manga: Manga) {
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
        try {
            settings.putCachedMangaMetaJson(manga.id.value, MangaMetaCodec.encode(manga))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Cached metadata is best effort: a storage hiccup never fails saving details.
        }
    }

    private companion object {
        const val CHAPTER_PAGE_SIZE = 500
    }
}

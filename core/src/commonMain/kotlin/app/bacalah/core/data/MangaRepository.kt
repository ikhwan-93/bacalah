package app.bacalah.core.data

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaDexJson
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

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
                        groups = encodeGroups(chapter.groups),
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
        if (stored != null) return stored.toModel()
        return api.chapter(chapterId)
    }

    private fun storedRows(mangaId: MangaId): List<ChapterRow> =
        ChapterMerger.merge(
            db.chapterQueries.selectChaptersByManga(mangaId.value).executeAsList().map { it.toModel() },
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

    private fun app.bacalah.core.db.Chapter.toModel(): Chapter = Chapter(
        id = ChapterId(id),
        mangaId = MangaId(mangaId),
        volume = volume,
        number = number,
        title = title,
        language = language,
        pages = pages.toInt(),
        publishAt = Instant.fromEpochMilliseconds(publishAt),
        externalUrl = externalUrl,
        unavailable = unavailable != 0L,
        groups = decodeGroups(groups),
    )

    private fun encodeGroups(groups: List<ScanlationGroup>): String =
        MangaDexJson.encodeToString(
            ListSerializer(StoredGroup.serializer()),
            groups.map { StoredGroup(it.id.value, it.name) },
        )

    private fun decodeGroups(json: String): List<ScanlationGroup> =
        MangaDexJson.decodeFromString(ListSerializer(StoredGroup.serializer()), json).map {
            ScanlationGroup(GroupId(it.id), it.name)
        }

    @Serializable
    private data class StoredGroup(val id: String, val name: String)

    private companion object {
        const val CHAPTER_PAGE_SIZE = 500
    }
}

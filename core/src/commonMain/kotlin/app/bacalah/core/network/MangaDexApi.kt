package app.bacalah.core.network

import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterPage
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.Tag

data class AtHomeServer(
    val baseUrl: String,
    val hash: String,
    val fullQuality: List<String>,
    val dataSaver: List<String>,
)

data class MangaSearchFilters(
    val title: String = "",
    val status: List<PublicationStatus> = emptyList(),
    val includedTags: List<String> = emptyList(),
    val excludedTags: List<String> = emptyList(),
    val year: Int? = null,
    val demographics: List<String> = emptyList(),
    val sort: SearchSort = SearchSort.MOST_FOLLOWED,
)

interface MangaDexApi {
    suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int): MangaPage

    suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int): MangaPage

    /**
     * Fetches chapters by exact [chapterIds], regardless of their translation language and of any content rating.
     * [language] is kept for source compatibility and is not sent as a `translatedLanguage[]` filter: these ids are
     * the global newest uploads, which are often not in the reader's language.
     */
    suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter>

    /** Searches manga matching [filters], ordered by `filters.sort` (default Most followed, `order[followedCount]=desc`). */
    suspend fun search(filters: MangaSearchFilters, policy: ContentPolicy, offset: Int, limit: Int): MangaPage

    /**
     * Fetches manga by explicit [ids] across all four content ratings, so opening a title that is already on screen
     * never fails just because adult content was toggled off. [language] localises titles.
     */
    suspend fun manga(ids: List<MangaId>, language: String): List<Manga>

    suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics>

    suspend fun statistics(mangaId: MangaId): MangaStatistics

    suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int): ChapterPage

    suspend fun chapter(chapterId: ChapterId): Chapter?

    suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer

    suspend fun tags(): List<Tag>
}

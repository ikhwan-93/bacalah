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
)

interface MangaDexApi {
    suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int): MangaPage

    suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int): MangaPage

    suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter>

    suspend fun search(filters: MangaSearchFilters, policy: ContentPolicy, offset: Int, limit: Int): MangaPage

    suspend fun manga(ids: List<MangaId>, language: String): List<Manga>

    suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics>

    suspend fun statistics(mangaId: MangaId): MangaStatistics

    suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int): ChapterPage

    suspend fun chapter(chapterId: ChapterId): Chapter?

    suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer

    suspend fun tags(): List<Tag>
}

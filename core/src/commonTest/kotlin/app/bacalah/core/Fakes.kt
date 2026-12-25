package app.bacalah.core

import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterPage
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.Tag
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaSearchFilters
import app.bacalah.core.reader.ImageFetcher
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.yield

data class PageCall(val policy: ContentPolicy, val offset: Int, val limit: Int)

data class SearchCall(
    val filters: MangaSearchFilters,
    val policy: ContentPolicy,
    val offset: Int,
    val limit: Int,
)

data class MangaCall(val ids: List<MangaId>, val language: String)

data class LatestChaptersCall(val chapterIds: List<ChapterId>, val language: String, val limit: Int)

data class ChaptersCall(
    val mangaId: MangaId,
    val policy: ContentPolicy,
    val offset: Int,
    val limit: Int,
)

/**
 * Records every call it receives and answers from per-call result queues, falling back to a harmless empty result.
 * When [failure] is set, every method records the call and throws it.
 */
class FakeMangaDexApi : MangaDexApi {
    var failure: MangaDexException? = null

    val popularCalls = mutableListOf<PageCall>()
    var popularResults = mutableListOf<MangaPage>()

    val latestUpdatesCalls = mutableListOf<PageCall>()
    var latestUpdatesResults = mutableListOf<MangaPage>()

    val latestChaptersCalls = mutableListOf<LatestChaptersCall>()
    var latestChaptersResults = mutableListOf<List<Chapter>>()
    var latestChaptersFailure: MangaDexException? = null

    val searchCalls = mutableListOf<SearchCall>()
    var searchResults = mutableListOf<MangaPage>()

    val mangaCalls = mutableListOf<MangaCall>()
    var mangaResults = mutableListOf<List<Manga>>()

    val batchStatisticsCalls = mutableListOf<List<MangaId>>()
    var batchStatisticsResults = mutableListOf<Map<MangaId, MangaStatistics>>()

    val statisticsCalls = mutableListOf<MangaId>()
    var statisticsResults = mutableListOf<MangaStatistics>()
    var statisticsFailure: MangaDexException? = null

    val chaptersCalls = mutableListOf<ChaptersCall>()
    var chaptersResults = mutableListOf<ChapterPage>()
    val chaptersFailuresByOffset = mutableMapOf<Int, MangaDexException>()

    val chapterCalls = mutableListOf<ChapterId>()
    var chapterResults = mutableListOf<Chapter?>()

    val atHomeServerCalls = mutableListOf<ChapterId>()
    var atHomeServerResults = mutableListOf<AtHomeServer>()

    val tagsCalls = mutableListOf<Unit>()
    var tagsResults = mutableListOf<List<Tag>>()

    override suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int): MangaPage {
        popularCalls += PageCall(policy, offset, limit)
        failure?.let { throw it }
        return popularResults.removeFirstOrNull() ?: MangaPage(emptyList(), offset, 0)
    }

    override suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int): MangaPage {
        latestUpdatesCalls += PageCall(policy, offset, limit)
        failure?.let { throw it }
        return latestUpdatesResults.removeFirstOrNull() ?: MangaPage(emptyList(), offset, 0)
    }

    override suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter> {
        latestChaptersCalls += LatestChaptersCall(chapterIds, language, limit)
        latestChaptersFailure?.let { throw it }
        return latestChaptersResults.removeFirstOrNull() ?: emptyList()
    }

    override suspend fun search(
        filters: MangaSearchFilters,
        policy: ContentPolicy,
        offset: Int,
        limit: Int,
    ): MangaPage {
        searchCalls += SearchCall(filters, policy, offset, limit)
        failure?.let { throw it }
        return searchResults.removeFirstOrNull() ?: MangaPage(emptyList(), offset, 0)
    }

    override suspend fun manga(ids: List<MangaId>, language: String): List<Manga> {
        mangaCalls += MangaCall(ids, language)
        failure?.let { throw it }
        return mangaResults.removeFirstOrNull() ?: emptyList()
    }

    override suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics> {
        batchStatisticsCalls += ids
        failure?.let { throw it }
        return batchStatisticsResults.removeFirstOrNull() ?: emptyMap()
    }

    override suspend fun statistics(mangaId: MangaId): MangaStatistics {
        statisticsCalls += mangaId
        failure?.let { throw it }
        statisticsFailure?.let { throw it }
        return statisticsResults.removeFirstOrNull()
            ?: MangaStatistics(mangaId, rating = null, votes = null, follows = 0)
    }

    override suspend fun chapters(
        mangaId: MangaId,
        policy: ContentPolicy,
        offset: Int,
        limit: Int,
    ): ChapterPage {
        chaptersCalls += ChaptersCall(mangaId, policy, offset, limit)
        failure?.let { throw it }
        chaptersFailuresByOffset[offset]?.let { throw it }
        return chaptersResults.removeFirstOrNull() ?: ChapterPage(emptyList(), offset, 0)
    }

    override suspend fun chapter(chapterId: ChapterId): Chapter? {
        chapterCalls += chapterId
        failure?.let { throw it }
        return if (chapterResults.isEmpty()) null else chapterResults.removeAt(0)
    }

    override suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer {
        atHomeServerCalls += chapterId
        failure?.let { throw it }
        return atHomeServerResults.removeFirstOrNull()
            ?: AtHomeServer(baseUrl = "", hash = "", fullQuality = emptyList(), dataSaver = emptyList())
    }

    override suspend fun tags(): List<Tag> {
        tagsCalls += Unit
        failure?.let { throw it }
        return tagsResults.removeFirstOrNull() ?: emptyList()
    }
}

/**
 * Records every URL it is asked for and answers with [bytes], or throws [failure].
 * [bytesByUrl] and [failuresByUrl] override both for one URL.
 *
 * Each fetch suspends once before it answers, like a real download, so a test can see how many fetches
 * run at the same time through [maxInFlight].
 */
class FakeImageFetcher(var bytes: ByteArray = byteArrayOf(1, 2, 3, 4)) : ImageFetcher {
    var failure: Throwable? = null
    val calls = mutableListOf<String>()
    val bytesByUrl = mutableMapOf<String, ByteArray>()
    val failuresByUrl = mutableMapOf<String, Throwable>()

    /** The most fetches that were ever running at the same time. */
    var maxInFlight = 0
        private set
    private var inFlight = 0

    override suspend fun fetch(url: String): ByteArray {
        calls += url
        inFlight++
        maxInFlight = maxOf(maxInFlight, inFlight)
        try {
            yield()
            failuresByUrl[url]?.let { throw it }
            failure?.let { throw it }
            return bytesByUrl[url] ?: bytes
        } finally {
            inFlight--
        }
    }
}

fun testSettings(): SettingsRepository = SettingsRepository(MapSettings())

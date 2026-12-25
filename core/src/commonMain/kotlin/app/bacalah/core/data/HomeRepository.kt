package app.bacalah.core.data

import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaPage
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlin.time.Instant

private const val MAX_PAGE_OFFSET = 10_000

data class LatestUpdate(val manga: Manga, val chapterNumber: String?, val chapterPublishAt: Instant?)

data class LatestUpdatePage(val items: List<LatestUpdate>, val offset: Int, val total: Int) {
    val hasMore: Boolean get() = offset + items.size < total && offset + items.size < MAX_PAGE_OFFSET
}

/** The home screen's popular and latest-updates lists, each cached briefly per offset and content policy. */
class HomeRepository internal constructor(
    private val api: MangaDexApi,
    private val settings: SettingsRepository,
    clock: suspend () -> Long,
) {
    constructor(api: MangaDexApi, settings: SettingsRepository) : this(api, settings, monotonicClock())

    private val popularCache = TtlCache<PageKey, MangaPage>(clock = clock)
    private val latestUpdatesCache = TtlCache<PageKey, LatestUpdatePage>(clock = clock)

    suspend fun popular(offset: Int = 0): MangaPage {
        val policy = settings.contentPolicy.first()
        return popularCache.getOrLoad(PageKey(policy, offset)) {
            api.popular(policy, offset, PAGE_SIZE)
        }
    }

    suspend fun latestUpdates(offset: Int = 0): LatestUpdatePage {
        val policy = settings.contentPolicy.first()
        return latestUpdatesCache.getOrLoad(PageKey(policy, offset)) {
            val mangaPage = api.latestUpdates(policy, offset, PAGE_SIZE)
            val requestedIds = mangaPage.items.mapNotNull { it.latestUploadedChapterId }.distinct()
            if (requestedIds.isEmpty()) {
                LatestUpdatePage(mangaPage.items.map { LatestUpdate(it, null, null) }, mangaPage.offset, mangaPage.total)
            } else {
                val chapters = try {
                    // Lookup by exact global newest chapter ids: never filtered by language or rating in the API call.
                    api.latestChapters(requestedIds.map(::ChapterId), policy.languages.firstOrNull() ?: "en", 100)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: MangaDexException) {
                    emptyList()
                }
                val byId = chapters.associateBy { it.id.value }
                val items = mangaPage.items.map { manga ->
                    val chapter = manga.latestUploadedChapterId?.let { byId[it] }
                    LatestUpdate(manga, chapter?.number, chapter?.publishAt)
                }
                LatestUpdatePage(items, mangaPage.offset, mangaPage.total)
            }
        }
    }

    private data class PageKey(val policy: ContentPolicy, val offset: Int)

    private companion object {
        const val PAGE_SIZE = 20
    }
}

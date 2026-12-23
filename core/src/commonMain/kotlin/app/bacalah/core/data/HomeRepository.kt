package app.bacalah.core.data

import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.MangaPage
import app.bacalah.core.network.MangaDexApi
import kotlinx.coroutines.flow.first

/** The home screen's popular and latest-updates lists, each cached briefly per offset and content policy. */
class HomeRepository internal constructor(
    private val api: MangaDexApi,
    private val settings: SettingsRepository,
    clock: suspend () -> Long,
) {
    constructor(api: MangaDexApi, settings: SettingsRepository) : this(api, settings, monotonicClock())

    private val popularCache = TtlCache<PageKey, MangaPage>(clock = clock)
    private val latestUpdatesCache = TtlCache<PageKey, MangaPage>(clock = clock)

    suspend fun popular(offset: Int = 0): MangaPage {
        val policy = settings.contentPolicy.first()
        return popularCache.getOrLoad(PageKey(policy, offset)) {
            api.popular(policy, offset, PAGE_SIZE)
        }
    }

    suspend fun latestUpdates(offset: Int = 0): MangaPage {
        val policy = settings.contentPolicy.first()
        return latestUpdatesCache.getOrLoad(PageKey(policy, offset)) {
            api.latestUpdates(policy, offset, PAGE_SIZE)
        }
    }

    private data class PageKey(val policy: ContentPolicy, val offset: Int)

    private companion object {
        const val PAGE_SIZE = 20
    }
}

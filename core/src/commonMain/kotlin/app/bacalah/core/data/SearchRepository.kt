package app.bacalah.core.data

import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.Tag
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaSearchFilters
import kotlinx.coroutines.flow.first

data class SearchFilters(
    val status: List<PublicationStatus> = emptyList(),
    val genres: List<String> = emptyList(),
    val excludedGenres: List<String> = emptyList(),
    val year: Int? = null,
    val demographics: List<String> = emptyList(),
    val sort: SearchSort = SearchSort.MOST_FOLLOWED,
)

/** Searches MangaDex with the active content policy and caches the tag list for one hour. */
class SearchRepository internal constructor(
    private val api: MangaDexApi,
    private val settings: SettingsRepository,
    clock: suspend () -> Long,
) {
    constructor(api: MangaDexApi, settings: SettingsRepository) : this(api, settings, monotonicClock())

    private val tagsCache = TtlCache<Unit, List<Tag>>(ttlMillis = TAGS_TTL_MILLIS, clock = clock)

    suspend fun search(query: String, filters: SearchFilters, offset: Int = 0): MangaPage {
        val policy = settings.contentPolicy.first()
        val apiFilters = MangaSearchFilters(
            title = query,
            status = filters.status,
            includedTags = filters.genres,
            excludedTags = filters.excludedGenres,
            year = filters.year,
            demographics = filters.demographics,
            sort = filters.sort,
        )
        return api.search(apiFilters, policy, offset, PAGE_SIZE)
    }

    suspend fun tags(): List<Tag> = tagsCache.getOrLoad(Unit) { api.tags() }

    private companion object {
        const val PAGE_SIZE = 20
        const val TAGS_TTL_MILLIS = 3_600_000L
    }
}

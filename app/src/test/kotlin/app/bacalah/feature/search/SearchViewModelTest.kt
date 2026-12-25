package app.bacalah.feature.search

import app.bacalah.core.data.SearchFilters
import app.bacalah.core.data.SearchRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.Tag
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaSearchFilters
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: StubSearchApi
    private lateinit var settings: SettingsRepository
    private lateinit var repository: SearchRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = StubSearchApi()
        settings = SettingsRepository(MapSettings())
        repository = SearchRepository(api, settings)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun idleByDefaultAndBlankQueryWithoutFiltersClearsImmediately() = runTest(dispatcher) {
        val vm = SearchViewModel(repository, settings)
        runCurrent()
        assertFalse(vm.state.value.hasSearched)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.results.isEmpty())

        api.pages[0] = MangaPage(listOf(manga("m1")), offset = 0, total = 1)
        vm.setQuery("frieren")
        advanceTimeBy(350)
        runCurrent()
        assertEquals(listOf("m1"), vm.state.value.results.map { it.id.value })

        val callsBeforeClear = api.queries.size
        vm.setQuery("")
        runCurrent()
        assertTrue(vm.state.value.results.isEmpty())
        assertEquals(0, vm.state.value.total)
        assertFalse(vm.state.value.hasSearched)
        assertFalse(vm.state.value.loading)
        assertEquals(callsBeforeClear, api.queries.size)
    }

    @Test
    fun debounceCoalescesTypingAndSubmitIsImmediate() = runTest(dispatcher) {
        val vm = SearchViewModel(repository, settings)
        vm.setQuery("f")
        advanceTimeBy(100)
        vm.setQuery("fr")
        advanceTimeBy(100)
        vm.setQuery("fri")
        assertEquals(0, api.queries.size)
        advanceTimeBy(350)
        runCurrent()
        assertEquals(listOf("fri"), api.queries)

        api.pages[0] = MangaPage(listOf(manga("m2")), offset = 0, total = 1)
        vm.setQuery("sword")
        vm.submit()
        runCurrent()
        assertEquals(listOf("fri", "sword"), api.queries)
    }

    @Test
    fun draftFiltersEditDraftOnlyUntilApplyAndCycleGenreTriStates() = runTest(dispatcher) {
        api.tagsResult = listOf(
            Tag("t1", "Action", "genre"),
            Tag("t2", "Romance", "genre"),
        )
        val vm = SearchViewModel(repository, settings)
        runCurrent()

        vm.openFilters()
        runCurrent()
        assertTrue(vm.state.value.filterSheetOpen)
        assertEquals(listOf("t1", "t2"), vm.state.value.tags.map { it.id })
        assertNull(vm.state.value.tagsError)

        vm.toggleStatus(PublicationStatus.ONGOING)
        vm.toggleDemographic("seinen")
        vm.setYear(2023)
        vm.cycleGenre("t1")
        vm.cycleGenre("t2")
        vm.cycleGenre("t2")

        val draft = vm.state.value.draftFilters
        assertEquals(listOf(PublicationStatus.ONGOING), draft.status)
        assertEquals(listOf("seinen"), draft.demographics)
        assertEquals(2023, draft.year)
        assertEquals(listOf("t1"), draft.genres)
        assertEquals(listOf("t2"), draft.excludedGenres)
        assertEquals(4, draft.activeCount())
        assertEquals(SearchFilters(), vm.state.value.filters)

        vm.closeFilters()
        assertFalse(vm.state.value.filterSheetOpen)
        assertEquals(SearchFilters(), vm.state.value.filters)

        vm.openFilters()
        assertEquals(SearchFilters(), vm.state.value.draftFilters)
        assertEquals(1, api.tagsCalls)

        vm.toggleStatus(PublicationStatus.COMPLETED)
        api.pages[0] = MangaPage(listOf(manga("m9")), offset = 0, total = 1)
        vm.applyFilters()
        runCurrent()

        assertFalse(vm.state.value.filterSheetOpen)
        assertEquals(listOf(PublicationStatus.COMPLETED), vm.state.value.filters.status)
        assertEquals(1, vm.state.value.activeFilterCount)
        assertEquals(1, api.queries.size)
        assertEquals(listOf(PublicationStatus.COMPLETED), api.filters.last().status)

        vm.openFilters()
        vm.resetDraft()
        assertEquals(SearchFilters(), vm.state.value.draftFilters)
    }

    @Test
    fun loadMoreAppendsDedupesAndRetriesAfterPagingError() = runTest(dispatcher) {
        api.pages[0] = MangaPage(listOf(manga("m1"), manga("m2")), offset = 0, total = 4)
        val vm = SearchViewModel(repository, settings)
        vm.setQuery("hero")
        vm.submit()
        runCurrent()

        assertEquals(2, vm.state.value.results.size)
        assertTrue(vm.state.value.hasMore)
        assertEquals(2, vm.state.value.nextOffset)

        api.failNextOffset = 2
        vm.loadMore()
        runCurrent()
        assertNotNull(vm.state.value.pagingError)
        assertFalse(vm.state.value.loadingMore)
        assertEquals(2, vm.state.value.results.size)

        api.pages[2] = MangaPage(listOf(manga("m2"), manga("m3")), offset = 2, total = 4)
        vm.loadMore()
        runCurrent()
        assertNull(vm.state.value.pagingError)
        assertEquals(listOf("m1", "m2", "m3"), vm.state.value.results.map { it.id.value })
        assertFalse(vm.state.value.hasMore)
        assertEquals(4, vm.state.value.nextOffset)
    }

    @Test
    fun contentPolicyChangeClearsResultsAndRefetchesActiveQuery() = runTest(dispatcher) {
        api.pages[0] = MangaPage(listOf(manga("en1")), offset = 0, total = 1)
        val vm = SearchViewModel(repository, settings)
        runCurrent()

        vm.setQuery("frieren")
        vm.submit()
        runCurrent()
        assertEquals("en1", vm.state.value.results.first().id.value)

        api.pages[0] = MangaPage(listOf(manga("id1")), offset = 0, total = 1)
        settings.setLanguage("id")
        runCurrent()

        assertEquals(listOf("id1"), vm.state.value.results.map { it.id.value })
        assertEquals(listOf("frieren", "frieren"), api.queries)
        assertTrue(api.policies.last().languages.contains("id"))

        vm.setQuery("")
        runCurrent()
        assertFalse(vm.state.value.hasSearched)
        api.pages[0] = MangaPage(listOf(manga("other")), offset = 0, total = 1)
        settings.setShowAdultContent(true)
        runCurrent()
        assertTrue(vm.state.value.results.isEmpty())
        assertFalse(vm.state.value.hasSearched)
    }

    @Test
    fun errorMapsLabelsAndRetryRecovers() = runTest(dispatcher) {
        api.error = MangaDexException.Network(java.io.IOException("offline"))
        val vm = SearchViewModel(repository, settings)
        vm.setQuery("missing")
        vm.submit()
        runCurrent()

        assertEquals("No connection. Check your network and try again.", vm.state.value.error)
        assertFalse(vm.state.value.loading)

        api.error = null
        api.pages[0] = MangaPage(emptyList(), offset = 0, total = 0)
        vm.retry()
        runCurrent()
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.hasSearched)
        assertTrue(vm.state.value.results.isEmpty())
    }

    @Test
    fun pagingCapsHasMoreAtTenThousandAndNeverRequestsBeyondIt() = runTest(dispatcher) {
        val pageItems = List(200) { manga("m$it") }
        api.pages[0] = MangaPage(pageItems, offset = 9_850, total = 50_000)
        val vm = SearchViewModel(repository, settings)
        vm.setQuery("hero")
        vm.submit()
        runCurrent()

        assertEquals(10_050, vm.state.value.nextOffset)
        assertFalse(vm.state.value.hasMore)

        val callsBefore = api.offsets.toList()
        vm.loadMore()
        runCurrent()
        assertEquals(callsBefore, api.offsets)

        // Exact boundary: next offset lands on 10,000 with a larger reported total -> hasMore false.
        api.pages[0] = MangaPage(pageItems, offset = 9_800, total = 50_000)
        vm.setQuery("hero two")
        vm.submit()
        runCurrent()
        assertEquals(10_000, vm.state.value.nextOffset)
        assertFalse(vm.state.value.hasMore)
        vm.loadMore()
        runCurrent()
        assertEquals(listOf(0, 0), api.offsets)

        // Under the cap with a huge total still allows loading more.
        api.pages[0] = MangaPage(pageItems, offset = 0, total = 50_000)
        vm.setQuery("hero three")
        vm.submit()
        runCurrent()
        assertTrue(vm.state.value.hasMore)
    }

    @Test
    fun nonDefaultSortAloneKeepsBadgeZeroAndAppliesDraftOnShowResults() = runTest(dispatcher) {
        val vm = SearchViewModel(repository, settings)
        runCurrent()
        assertEquals(SearchSort.MOST_FOLLOWED, vm.state.value.filters.sort)
        assertEquals(SearchSort.MOST_FOLLOWED, vm.state.value.draftFilters.sort)
        assertEquals(SearchSort.entries.map { it.label }, listOf("Most followed", "Latest upload", "Rating", "Year", "Relevance"))

        vm.openFilters()
        vm.setDraftSort(SearchSort.RATING)
        runCurrent()

        // Draft-only until applied, exactly like Status/Year chips.
        assertEquals(SearchSort.RATING, vm.state.value.draftFilters.sort)
        assertEquals(SearchSort.MOST_FOLLOWED, vm.state.value.filters.sort)
        assertTrue(api.queries.isEmpty())

        api.pages[0] = MangaPage(listOf(manga("r1"), manga("r2")), offset = 0, total = 2)
        vm.applyFilters()
        runCurrent()

        // Empty query + non-default sort still searches, badge count stays 0, sort reaches the API.
        assertFalse(vm.state.value.filterSheetOpen)
        assertEquals(SearchSort.RATING, vm.state.value.filters.sort)
        assertEquals(0, vm.state.value.activeFilterCount)
        assertEquals(0, SearchFilters(sort = SearchSort.RATING).activeCount())
        assertEquals(1, api.queries.size)
        assertEquals(listOf(0), api.offsets)
        assertEquals(SearchSort.RATING, api.filters.last().sort)
        assertEquals(listOf("r1", "r2"), vm.state.value.results.map { it.id.value })

        // Reset restores default sort alongside other draft filters.
        vm.openFilters()
        vm.toggleStatus(PublicationStatus.ONGOING)
        vm.setDraftSort(SearchSort.YEAR)
        assertEquals(1, vm.state.value.draftFilters.activeCount())
        vm.resetDraft()
        assertEquals(SearchFilters(), vm.state.value.draftFilters)
        assertEquals(SearchSort.MOST_FOLLOWED, vm.state.value.draftFilters.sort)
    }

    @Test
    fun changingSortResetsOffsetToZeroAndSearchesFromFirstPage() = runTest(dispatcher) {
        api.pages[0] = MangaPage(listOf(manga("m1"), manga("m2")), offset = 0, total = 40)
        api.pages[2] = MangaPage(listOf(manga("m3"), manga("m4")), offset = 2, total = 40)
        val vm = SearchViewModel(repository, settings)
        vm.setQuery("hero")
        vm.submit()
        runCurrent()
        vm.loadMore()
        runCurrent()
        assertEquals(4, vm.state.value.results.size)
        assertEquals(4, vm.state.value.nextOffset)

        api.pages[0] = MangaPage(listOf(manga("u1"), manga("u2")), offset = 0, total = 10)
        vm.openFilters()
        vm.setDraftSort(SearchSort.LATEST_UPLOAD)
        vm.applyFilters()
        runCurrent()

        assertEquals(SearchSort.LATEST_UPLOAD, vm.state.value.filters.sort)
        assertEquals(SearchSort.LATEST_UPLOAD, api.filters.last().sort)
        assertEquals("hero", api.queries.last())
        assertEquals(0, api.offsets.last())
        assertEquals(2, vm.state.value.nextOffset)
        assertEquals(listOf("u1", "u2"), vm.state.value.results.map { it.id.value })
        assertEquals(0, vm.state.value.activeFilterCount)
    }

    private fun manga(id: String) = Manga(
        id = MangaId(id),
        title = "Title $id",
        altTitles = emptyList(),
        description = null,
        coverFileName = "cover.jpg",
        authors = emptyList(),
        artists = emptyList(),
        tags = listOf(Tag("t1", "Action", "genre")),
        status = PublicationStatus.ONGOING,
        year = 2023,
        contentRating = ContentRating.SAFE,
        originalLanguage = "ja",
        availableLanguages = listOf("en"),
        lastVolume = null,
        lastChapter = null,
        updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
    )

    private class StubSearchApi : MangaDexApi {
        val pages = mutableMapOf<Int, MangaPage>()
        val queries = mutableListOf<String>()
        val filters = mutableListOf<MangaSearchFilters>()
        val offsets = mutableListOf<Int>()
        val policies = mutableListOf<ContentPolicy>()
        var error: Throwable? = null
        var failNextOffset: Int? = null
        var tagsResult: List<Tag> = emptyList()
        var tagsCalls: Int = 0

        override suspend fun search(
            filters: MangaSearchFilters,
            policy: ContentPolicy,
            offset: Int,
            limit: Int,
        ): MangaPage {
            queries += filters.title
            this.filters += filters
            offsets += offset
            policies += policy
            if (failNextOffset == offset) {
                failNextOffset = null
                throw MangaDexException.Network(java.io.IOException("offline"))
            }
            error?.let { throw it }
            return pages[offset] ?: MangaPage(emptyList(), offset, offset)
        }

        override suspend fun tags(): List<Tag> {
            tagsCalls++
            return tagsResult
        }

        override suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int) =
            MangaPage(emptyList(), offset, 0)

        override suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int) =
            MangaPage(emptyList(), offset, 0)

        override suspend fun latestChapters(chapterIds: List<app.bacalah.core.model.ChapterId>, language: String, limit: Int): List<app.bacalah.core.model.Chapter> = emptyList()
        override suspend fun manga(ids: List<MangaId>, language: String): List<Manga> = emptyList()
        override suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics> = emptyMap()
        override suspend fun statistics(mangaId: MangaId): MangaStatistics = MangaStatistics(mangaId, null, null, 0L)
        override suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int) =
            app.bacalah.core.model.ChapterPage(emptyList(), offset, 0)
        override suspend fun chapter(chapterId: app.bacalah.core.model.ChapterId): app.bacalah.core.model.Chapter? = null
        override suspend fun atHomeServer(chapterId: app.bacalah.core.model.ChapterId) = AtHomeServer("", "", emptyList(), emptyList())
    }
}

package app.bacalah.feature.home

import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.HomeRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.db.BacalahDatabase
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterPage
import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.MangaPage
import app.bacalah.core.model.MangaStatistics
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.Tag
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaSearchFilters
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private lateinit var api: StubApi
    private lateinit var settings: SettingsRepository
    private lateinit var history: HistoryRepository
    private lateinit var home: HomeRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        api = StubApi()
        settings = SettingsRepository(MapSettings())
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        BacalahDatabase.Schema.create(driver)
        history = HistoryRepository(BacalahDb(driver))
        home = HomeRepository(api, settings)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialLoadDeduplicatesListsAndExposesHistory() = runBlocking {
        val first = manga("m1")
        api.popularPages[0] = MangaPage(listOf(first, first), offset = 0, total = 1)
        api.latestPages[0] = MangaPage(listOf(first, manga("m2")), offset = 0, total = 2)
        api.chaptersResult = listOf(chapter("lc-m2", "m2", "162"))
        history.record(MangaId("m1"), ChapterId("ch9"), 4)

        val vm = HomeViewModel(home, history, settings)
        awaitTrue { !vm.state.value.popularLoading && !vm.state.value.latestLoading }
        awaitTrue { vm.state.value.continueReading.isNotEmpty() }

        assertEquals(listOf(MangaId("m1")), vm.state.value.popular.map { it.id })
        assertEquals(listOf(MangaId("m1"), MangaId("m2")), vm.state.value.latest.map { it.manga.id })
        assertNull(vm.state.value.popularError)
        assertNull(vm.state.value.latestError)
        assertEquals("162", vm.state.value.latest.last().chapterNumber)
        assertEquals(4, vm.state.value.continueReading.first().page)

        vm.removeHistory(MangaId("m1"))
        awaitTrue { vm.state.value.continueReading.isEmpty() }
    }

    @Test
    fun popularFailureMapsLabelAndRetriesIndependentlyOfLatest() = runBlocking {
        api.popularFailure = MangaDexException.Network(java.io.IOException("offline"))
        api.latestPages[0] = MangaPage(listOf(manga("m2")), offset = 0, total = 1)

        val vm = HomeViewModel(home, history, settings)
        awaitTrue { vm.state.value.popularError != null && !vm.state.value.latestLoading }

        assertEquals("No connection. Check your network and try again.", vm.state.value.popularError)
        assertEquals(listOf(MangaId("m2")), vm.state.value.latest.map { it.manga.id })

        api.popularFailure = null
        api.popularPages[0] = MangaPage(listOf(manga("m1")), offset = 0, total = 1)
        vm.retryPopular()
        awaitTrue { vm.state.value.popular.isNotEmpty() && !vm.state.value.popularLoading }

        assertNull(vm.state.value.popularError)
        assertEquals(listOf(MangaId("m1")), vm.state.value.popular.map { it.id })
    }

    @Test
    fun loadMoreAppendsDedupesAndAdvancesRawOffset() = runBlocking {
        api.popularPages[0] = MangaPage(listOf(manga("m1")), offset = 0, total = 1)
        api.latestPages[0] = MangaPage(listOf(manga("m1"), manga("m2")), offset = 0, total = 4)
        api.latestPages[2] = MangaPage(listOf(manga("m2"), manga("m3")), offset = 2, total = 4)

        val vm = HomeViewModel(home, history, settings)
        awaitTrue { !vm.state.value.latestLoading }
        assertTrue(vm.state.value.latestHasMore)

        vm.loadMore()
        awaitTrue { !vm.state.value.latestLoadingMore && vm.state.value.latest.size == 3 }

        assertEquals(listOf(MangaId("m1"), MangaId("m2"), MangaId("m3")), vm.state.value.latest.map { it.manga.id })
        assertEquals(2, api.latestOffsets.last())
        assertFalse(vm.state.value.latestHasMore)
    }

    @Test
    fun contentPolicyChangeResetsAndRefetchesFromOffsetZero() = runBlocking {
        api.popularPages[0] = MangaPage(listOf(manga("en-pop")), offset = 0, total = 1)
        api.latestPages[0] = MangaPage(listOf(manga("en-latest")), offset = 0, total = 10)
        api.latestPages[1] = MangaPage(listOf(manga("en-latest-1")), offset = 1, total = 10)

        val vm = HomeViewModel(home, history, settings)
        awaitTrue { vm.state.value.popular.firstOrNull()?.id?.value == "en-pop" }
        vm.loadMore()
        awaitTrue { api.latestOffsets.contains(1) }

        api.popularPages[0] = MangaPage(listOf(manga("id-pop")), offset = 0, total = 1)
        api.latestPages[0] = MangaPage(listOf(manga("id-latest")), offset = 0, total = 1)
        settings.setLanguage("id")

        awaitTrue {
            vm.state.value.popular.firstOrNull()?.id?.value == "id-pop" &&
                vm.state.value.latest.firstOrNull()?.manga?.id?.value == "id-latest"
        }

        assertEquals(listOf(MangaId("id-pop")), vm.state.value.popular.map { it.id })
        assertEquals(1, vm.state.value.latest.size)
        assertTrue(api.policies.last().languages.contains("id"))
        assertNull(vm.state.value.latestError)
    }

    @Test
    fun pullRefreshSignalsFlagLifecycleAndKeepsExistingContentVisible() = runBlocking {
        api.popularPages[0] = MangaPage(listOf(manga("m1")), offset = 0, total = 1)
        api.latestPages[0] = MangaPage(listOf(manga("m1")), offset = 0, total = 1)
        val vm = HomeViewModel(home, history, settings)
        awaitTrue { !vm.state.value.popularLoading && !vm.state.value.latestLoading }
        assertFalse(vm.pullRefreshing.value)

        val flagEvents = mutableListOf<Boolean>()
        val collectJob = launch(Dispatchers.Main) {
            vm.pullRefreshing.collect { flagEvents += it }
        }
        try {
            vm.refreshFromPull()
            awaitTrue { flagEvents.contains(true) && !vm.pullRefreshing.value }

            assertEquals(listOf(false, true, false), flagEvents)
            assertEquals(listOf(MangaId("m1")), vm.state.value.popular.map { it.id })
            assertEquals(listOf(MangaId("m1")), vm.state.value.latest.map { it.manga.id })
            assertFalse(vm.state.value.popularLoading)
            assertFalse(vm.state.value.latestLoading)
        } finally {
            collectJob.cancel()
        }
    }

    private suspend fun awaitTrue(timeoutMs: Long = 5_000, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(20)
            }
        }
    }

    private fun manga(id: String) = Manga(
        id = MangaId(id),
        title = "Title $id",
        altTitles = emptyList(),
        description = null,
        coverFileName = "cover.jpg",
        authors = listOf("Author"),
        artists = emptyList(),
        tags = listOf(Tag("t1", "Action", "genre")),
        status = PublicationStatus.ONGOING,
        year = 2024,
        contentRating = ContentRating.SAFE,
        originalLanguage = "ja",
        availableLanguages = listOf("en"),
        lastVolume = null,
        lastChapter = null,
        updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
        latestUploadedChapterId = "lc-$id",
    )

    private fun chapter(id: String, mangaId: String, number: String) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId(mangaId),
        volume = null,
        number = number,
        title = null,
        language = "en",
        pages = 20,
        publishAt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
        externalUrl = null,
        unavailable = false,
        groups = emptyList(),
    )

    private class StubApi : MangaDexApi {
        val popularPages = mutableMapOf<Int, MangaPage>()
        val latestPages = mutableMapOf<Int, MangaPage>()
        val latestOffsets = mutableListOf<Int>()
        val policies = mutableListOf<ContentPolicy>()
        var popularFailure: Throwable? = null
        var chaptersResult: List<Chapter> = emptyList()

        override suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int): MangaPage {
            policies += policy
            popularFailure?.let { throw it }
            return popularPages[offset] ?: MangaPage(emptyList(), offset, 0)
        }

        override suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int): MangaPage {
            policies += policy
            latestOffsets += offset
            return latestPages[offset] ?: MangaPage(emptyList(), offset, offset)
        }

        override suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter> =
            chaptersResult.filter { it.id in chapterIds }

        override suspend fun search(filters: MangaSearchFilters, policy: ContentPolicy, offset: Int, limit: Int): MangaPage =
            MangaPage(emptyList(), offset, 0)

        override suspend fun manga(ids: List<MangaId>, language: String): List<Manga> = emptyList()

        override suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics> = emptyMap()

        override suspend fun statistics(mangaId: MangaId): MangaStatistics =
            MangaStatistics(mangaId, null, null, 0L)

        override suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int): ChapterPage =
            ChapterPage(emptyList(), offset, 0)

        override suspend fun chapter(chapterId: ChapterId): Chapter? = null

        override suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer =
            AtHomeServer("", "", emptyList(), emptyList())

        override suspend fun tags(): List<Tag> = emptyList()
    }
}

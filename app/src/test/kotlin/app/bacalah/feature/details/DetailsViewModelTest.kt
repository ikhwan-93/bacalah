package app.bacalah.feature.details

import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.LibraryRepository
import app.bacalah.core.data.MangaRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.db.BacalahDatabase
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.download.DownloadRepository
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
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.Tag
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaSearchFilters
import app.bacalah.core.reader.ImageDownloader
import app.bacalah.core.reader.ImageFetcher
import app.bacalah.core.reader.PageStore
import app.bacalah.core.reader.ReaderRepository
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DetailsViewModelTest {
    private val mangaId = MangaId("m-sort")
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var db: BacalahDb
    private lateinit var mapSettings: MapSettings
    private lateinit var api: StubApi
    private lateinit var workerScope: CoroutineScope
    private lateinit var downloader: ImageDownloader
    private lateinit var store: PageStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        BacalahDatabase.Schema.create(driver)
        db = BacalahDb(driver)
        mapSettings = MapSettings()
        api = StubApi()
        store = PageStore(FakeFileSystem(), "/downloads".toPath(), maxBytes = Long.MAX_VALUE)
        workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        downloader = ImageDownloader(
            ImageFetcher { byteArrayOf(1) },
            store,
            scope = workerScope,
        )
    }

    @After
    fun tearDown() {
        workerScope.cancel()
        driver.close()
        Dispatchers.resetMain()
    }

    @Test
    fun chapterNewestFirstPersistsAcrossViewModelsAndSettingsRestarts() = runBlocking {
        val settings1 = SettingsRepository(mapSettings)
        val vm1 = createViewModel(settings1)
        awaitTrue { vm1.state.value.rows.size == 3 }
        assertFalse(vm1.state.value.chapterNewestFirst)
        assertEquals(
            "1",
            displayedChapterRows(vm1.state.value.filteredRows, vm1.state.value.chapterNewestFirst).first().number,
        )

        vm1.toggleChapterNewestFirst()
        awaitTrue { vm1.state.value.chapterNewestFirst }
        assertEquals(
            listOf("3", "2", "1"),
            displayedChapterRows(vm1.state.value.filteredRows, vm1.state.value.chapterNewestFirst).map { it.number },
        )
        assertTrue(settings1.chapterNewestFirst.first())

        // Simulate app restart: fresh SettingsRepository and ViewModel backed by the same persisted MapSettings.
        val settings2 = SettingsRepository(mapSettings)
        val vm2 = createViewModel(settings2)
        awaitTrue { vm2.state.value.rows.size == 3 && vm2.state.value.chapterNewestFirst }
        assertTrue(vm2.state.value.chapterNewestFirst)
        assertEquals(
            "3",
            displayedChapterRows(vm2.state.value.filteredRows, vm2.state.value.chapterNewestFirst).first().number,
        )

        vm2.toggleChapterNewestFirst()
        awaitTrue { !vm2.state.value.chapterNewestFirst }
        assertFalse(SettingsRepository(mapSettings).chapterNewestFirst.first())
    }

    private fun createViewModel(settings: SettingsRepository): DetailsViewModel {
        val library = LibraryRepository(db)
        val progress = ProgressRepository(db)
        val mangaRepo = MangaRepository(api, db, settings)
        val downloads = DownloadRepository(api, downloader, store, db, workerScope)
        val reader = ReaderRepository(
            api,
            downloader,
            store,
            store,
            db,
            settings,
            progress,
            HistoryRepository(db),
        )
        return DetailsViewModel(mangaId, mangaRepo, library, progress, downloads, settings, reader)
    }

    private suspend fun awaitTrue(timeoutMs: Long = 5_000, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(20)
            }
        }
    }

    private class StubApi : MangaDexApi {
        private val chapters = (1..3).map { n ->
            Chapter(
                id = ChapterId("c$n"),
                mangaId = MangaId("m-sort"),
                volume = "1",
                number = "$n",
                title = null,
                language = "en",
                pages = 20,
                publishAt = Instant.fromEpochMilliseconds(1_700_000_000_000L + n * 1000L),
                externalUrl = null,
                unavailable = false,
                groups = listOf(ScanlationGroup(GroupId("g1"), "Group")),
            )
        }
        private val manga = Manga(
            id = MangaId("m-sort"),
            title = "Sort Test Manga",
            altTitles = emptyList(),
            description = null,
            coverFileName = "cover.jpg",
            authors = listOf("Author"),
            artists = emptyList(),
            tags = emptyList(),
            status = PublicationStatus.ONGOING,
            year = 2024,
            contentRating = ContentRating.SAFE,
            originalLanguage = "ja",
            availableLanguages = listOf("en"),
            lastVolume = null,
            lastChapter = null,
            updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
        )

        override suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int) = MangaPage(emptyList(), offset, 0)
        override suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int) = MangaPage(emptyList(), offset, 0)
        override suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter> = emptyList()
        override suspend fun search(filters: MangaSearchFilters, policy: ContentPolicy, offset: Int, limit: Int) = MangaPage(emptyList(), offset, 0)
        override suspend fun tags(): List<Tag> = emptyList()
        override suspend fun manga(ids: List<MangaId>, language: String): List<Manga> = listOf(manga)
        override suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics> = emptyMap()
        override suspend fun statistics(mangaId: MangaId) = MangaStatistics(mangaId, null, null, 0L)
        override suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int) =
            ChapterPage(chapters, offset, chapters.size)
        override suspend fun chapter(chapterId: ChapterId): Chapter? = chapters.firstOrNull { it.id == chapterId }
        override suspend fun atHomeServer(chapterId: ChapterId) = AtHomeServer("https://example.test", "hash", listOf("p1.jpg"), listOf("p1.jpg"))
    }
}

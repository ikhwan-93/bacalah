package app.bacalah.feature.library

import app.bacalah.core.data.LibraryRepository
import app.bacalah.core.data.MangaRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.db.BacalahDatabase
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadRepository
import app.bacalah.core.download.DownloadState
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
import app.bacalah.core.model.ReadingStatus
import app.bacalah.core.model.Tag
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaSearchFilters
import app.bacalah.core.reader.ImageDownloader
import app.bacalah.core.reader.ImageFetcher
import app.bacalah.core.reader.PageStore
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okio.fakefilesystem.FakeFileSystem
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var db: BacalahDb
    private lateinit var api: StubApi
    private lateinit var library: LibraryRepository
    private lateinit var downloads: DownloadRepository
    private lateinit var mangaRepo: MangaRepository
    private lateinit var workerScope: CoroutineScope
    private var pageFetchGate: CompletableDeferred<Unit>? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        BacalahDatabase.Schema.create(driver)
        db = BacalahDb(driver)
        api = StubApi()
        library = LibraryRepository(db)
        val settings = SettingsRepository(MapSettings())
        mangaRepo = MangaRepository(api, db, settings)
        val fs = FakeFileSystem()
        val store = PageStore(fs, "/downloads".toPath(), maxBytes = Long.MAX_VALUE)
        workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val downloader = ImageDownloader(
            ImageFetcher {
                pageFetchGate?.let { gate -> gate.await() }
                byteArrayOf(1)
            },
            store,
            scope = workerScope,
        )
        downloads = DownloadRepository(api, downloader, store, db, workerScope)
    }

    @After
    fun tearDown() {
        workerScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun filterStatusesLocallyAndPreservesDisplayOrder() = runBlocking {
        library.add(manga("m1"))
        library.add(manga("m2"))
        library.add(manga("m3"))
        library.setStatus(MangaId("m2"), ReadingStatus.COMPLETED)
        library.setStatus(MangaId("m3"), ReadingStatus.ON_HOLD)

        val vm = LibraryViewModel(library, downloads, mangaRepo)
        awaitTrue { vm.state.value.libraryLoaded && vm.state.value.entries.size == 3 }

        assertNull(vm.state.value.filter)
        assertEquals(3, vm.state.value.filteredEntries.size)

        vm.setFilter(ReadingStatus.COMPLETED)
        assertEquals(ReadingStatus.COMPLETED, vm.state.value.filter)
        assertEquals(listOf(MangaId("m2")), vm.state.value.filteredEntries.map { it.manga.id })

        vm.setFilter(ReadingStatus.DROPPED)
        assertTrue(vm.state.value.filteredEntries.isEmpty())

        vm.setFilter(null)
        assertEquals(3, vm.state.value.filteredEntries.size)
        assertEquals(5, ReadingStatus.entries.size)
    }

    @Test
    fun statusChangeAndRemoveUpdateEntriesAndCloseSheet() = runBlocking {
        library.add(manga("m1"))
        val vm = LibraryViewModel(library, downloads, mangaRepo)
        awaitTrue { vm.state.value.entries.isNotEmpty() }

        vm.openStatusSheet(MangaId("m1"))
        assertEquals(MangaId("m1"), vm.state.value.statusSheetMangaId)

        vm.setStatus(MangaId("m1"), ReadingStatus.PLAN_TO_READ)
        awaitTrue {
            vm.state.value.entries.firstOrNull()?.status == ReadingStatus.PLAN_TO_READ
        }
        assertNull(vm.state.value.statusSheetMangaId)

        vm.openStatusSheet(MangaId("m1"))
        vm.remove(MangaId("m1"))
        awaitTrue { vm.state.value.entries.isEmpty() }
        assertNull(vm.state.value.statusSheetMangaId)
    }

    @Test
    fun downloadsResolveCachedMetadataAndFallBackWhenChapterFetchFails() = runBlocking {
        // Stored manga (not in library) resolves via storedManga; stored chapter gives Labels heading.
        val stored = manga("m-stored")
        insertManga(stored)
        insertChapter(Chapter(ChapterId("c1"), stored.id, "12", "9", "Duel", "en", 24, Instant.fromEpochMilliseconds(1_700_000_000_000L), null, false, emptyList()))
        db.downloadQueries.upsertDownload("c1", stored.id.value, DownloadState.COMPLETED.name, 24L, 24L, "[]", 1L)

        // Unknown chapter where API is offline: falls back to "Chapter" and never throws.
        db.downloadQueries.upsertDownload("c-missing", "m-unknown", DownloadState.FAILED.name, 0L, 0L, null, 2L)

        val vm = LibraryViewModel(library, downloads, mangaRepo)
        awaitTrue { vm.state.value.downloads.size == 2 }
        awaitTrue {
            vm.state.value.downloads.firstOrNull { it.download.chapterId == ChapterId("c1") }?.chapterHeading !=
                "Chapter"
        }

        val c1 = vm.state.value.downloads.first { it.download.chapterId == ChapterId("c1") }
        assertEquals("Stored m-stored", c1.title)
        assertEquals(stored.coverUrl(256), c1.coverUrl)
        assertEquals("Vol. 12 · Ch. 9 — Duel", c1.chapterHeading)

        val missing = vm.state.value.downloads.first { it.download.chapterId == ChapterId("c-missing") }
        assertEquals("Unknown title", missing.title)
        assertNull(missing.coverUrl)
        assertEquals("Chapter", missing.chapterHeading)

        vm.pause(ChapterId("c-missing"))
        awaitTrue {
            vm.state.value.downloads.first { it.download.chapterId == ChapterId("c-missing") }.download.state == DownloadState.PAUSED
        }

        vm.cancel(ChapterId("c1"))
        awaitTrue { vm.state.value.downloads.none { it.download.chapterId == ChapterId("c1") } }
    }

    @Test
    fun downloadsSummaryMatchesCounts() {
        fun dl(state: DownloadState) = Download(ChapterId("c"), MangaId("m"), state, 1, 10)
        assertEquals("No downloads yet", downloadSummary(emptyList()))
        assertEquals(
            "2 downloading · 14 saved",
            downloadSummary(
                listOf(dl(DownloadState.DOWNLOADING), dl(DownloadState.QUEUED)) +
                    List(14) { dl(DownloadState.COMPLETED) },
            ),
        )
        assertEquals("1 paused", downloadSummary(listOf(dl(DownloadState.PAUSED))))
        assertEquals("1 paused · 1 failed", downloadSummary(listOf(dl(DownloadState.PAUSED), dl(DownloadState.FAILED))))
        assertEquals("3 saved", downloadSummary(List(3) { dl(DownloadState.COMPLETED) }))
        assertEquals(
            "1 paused · 3 saved",
            downloadSummary(listOf(dl(DownloadState.PAUSED)) + List(3) { dl(DownloadState.COMPLETED) }),
        )
        assertEquals(
            "1 downloading",
            downloadSummary(listOf(dl(DownloadState.QUEUED))),
        )
        assertEquals("2 paused", downloadSummary(List(2) { dl(DownloadState.PAUSED) }))
        assertEquals("1 failed", downloadSummary(listOf(dl(DownloadState.FAILED))))
        assertEquals(
            "1 downloading · 1 paused · 2 saved",
            downloadSummary(
                listOf(dl(DownloadState.DOWNLOADING), dl(DownloadState.PAUSED)) +
                    List(2) { dl(DownloadState.COMPLETED) },
            ),
        )
    }

    @Test
    fun pauseFromQueuedAndDownloadingAndResumeFromPausedAndFailed() = runBlocking {
        val cq = ChapterId("c-queue")
        // Insert directly (not enqueue) so the worker is never woken and the row stays QUEUED deterministically.
        db.downloadQueries.upsertDownload(cq.value, "m1", DownloadState.QUEUED.name, 24L, 0L, null, 1L)

        val vm = LibraryViewModel(library, downloads, mangaRepo)
        awaitTrue { vm.state.value.downloads.firstOrNull { it.download.chapterId == cq }?.download?.state == DownloadState.QUEUED }

        // UI offers Pause for QUEUED: pause before worker wakes reaches PAUSED.
        vm.pause(cq)
        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == cq }.download.state == DownloadState.PAUSED }

        // Resume from PAUSED queues it again; a closed atHomeServer gate parks the worker before startDownload
        // so the row stays QUEUED without racing page fetches.
        val gate1 = CompletableDeferred<Unit>()
        api.atHomeGate = gate1
        api.atHomeFailure = IOException("offline")
        vm.resume(cq)
        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == cq }.download.state == DownloadState.QUEUED }

        // Release the gate into an offline failure so the row becomes FAILED.
        gate1.complete(Unit)
        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == cq }.download.state == DownloadState.FAILED }

        // Retry (resume) from FAILED queues it again back to QUEUED behind a fresh atHomeServer gate.
        val gate2 = CompletableDeferred<Unit>()
        api.atHomeGate = gate2
        vm.resume(cq)
        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == cq }.download.state == DownloadState.QUEUED }

        // Release atHomeServer with online pages and park on the page fetch gate -> row is now DOWNLOADING.
        api.atHomeFailure = null
        val pageGate = CompletableDeferred<Unit>()
        pageFetchGate = pageGate
        gate2.complete(Unit)
        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == cq }.download.state == DownloadState.DOWNLOADING }

        // Pause a DOWNLOADING row reaches PAUSED.
        vm.pause(cq)
        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == cq }.download.state == DownloadState.PAUSED }
    }

    @Test
    fun blankStoredTitleKeepsCoverUrlAndFailureFallbacksAreRetriedOnRecovery() = runBlocking {
        val blankManga = manga("m-blank").copy(title = "", coverFileName = "blank.jpg")
        insertManga(blankManga)
        db.downloadQueries.upsertDownload("c-blank", blankManga.id.value, DownloadState.COMPLETED.name, 10L, 10L, "[]", 1L)
        db.downloadQueries.upsertDownload("c-recover", "m-later", DownloadState.FAILED.name, 12L, 4L, null, 2L)

        api.chapterFailure = IOException("offline")
        val vm = LibraryViewModel(library, downloads, mangaRepo)
        awaitTrue { vm.state.value.downloads.size == 2 }

        awaitTrue {
            vm.state.value.downloads.firstOrNull { it.download.chapterId == ChapterId("c-blank") }?.coverUrl == blankManga.coverUrl(256)
        }
        val blankRow = vm.state.value.downloads.first { it.download.chapterId == ChapterId("c-blank") }
        assertEquals("Unknown title", blankRow.title)
        assertEquals("https://uploads.mangadex.org/covers/m-blank/blank.jpg.256.jpg", blankRow.coverUrl)

        awaitTrue { vm.state.value.downloads.first { it.download.chapterId == ChapterId("c-recover") }.chapterHeading == "Chapter" }

        // Connectivity recovers: a downloads flow re-emission re-resolves the uncached "Chapter" fallback.
        api.chapterFailure = null
        api.chapterResult = Chapter(
            id = ChapterId("c-recover"),
            mangaId = MangaId("m-later"),
            volume = "2",
            number = "5",
            title = "Back Online",
            language = "en",
            pages = 12,
            publishAt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
            externalUrl = null,
            unavailable = false,
            groups = emptyList(),
        )
        // Pausing a FAILED row re-emits downloads() without waking the download worker.
        vm.pause(ChapterId("c-recover"))
        awaitTrue {
            vm.state.value.downloads.first { it.download.chapterId == ChapterId("c-recover") }.chapterHeading == "Vol. 2 · Ch. 5 — Back Online"
        }
    }

    private fun insertManga(m: Manga) {
        db.mangaQueries.insertMangaIfAbsent(m.id.value, m.title, m.coverFileName, m.contentRating.wire, null, 1L)
        db.mangaQueries.updateMangaDetails(m.title, m.coverFileName, m.contentRating.wire, m.id.value)
    }

    private fun insertChapter(c: Chapter) {
        db.chapterQueries.upsertChapter(
            id = c.id.value,
            mangaId = c.mangaId.value,
            volume = c.volume,
            number = c.number,
            title = c.title,
            language = c.language,
            pages = c.pages.toLong(),
            publishAt = c.publishAt.toEpochMilliseconds(),
            externalUrl = c.externalUrl,
            unavailable = 0L,
            groups = "[]",
            chapterIndex = 0L,
        )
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
        title = "Stored $id",
        altTitles = emptyList(),
        description = null,
        coverFileName = "cover-$id.jpg",
        authors = emptyList(),
        artists = emptyList(),
        tags = listOf<Tag>(),
        status = PublicationStatus.ONGOING,
        year = 2024,
        contentRating = ContentRating.SAFE,
        originalLanguage = "ja",
        availableLanguages = listOf("en"),
        lastVolume = null,
        lastChapter = null,
        updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L),
    )

    private class StubApi : MangaDexApi {
        var atHomeGate: CompletableDeferred<Unit>? = null
        var atHomeFailure: Throwable? = IOException("offline")
        var chapterFailure: Throwable? = IOException("offline")
        var chapterResult: Chapter? = null

        override suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int) = MangaPage(emptyList(), 0, 0)
        override suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int) = MangaPage(emptyList(), 0, 0)
        override suspend fun latestChapters(chapterIds: List<ChapterId>, language: String, limit: Int): List<Chapter> = emptyList()
        override suspend fun search(filters: MangaSearchFilters, policy: ContentPolicy, offset: Int, limit: Int) = MangaPage(emptyList(), 0, 0)
        override suspend fun manga(ids: List<MangaId>, language: String): List<Manga> = emptyList()
        override suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics> = emptyMap()
        override suspend fun statistics(mangaId: MangaId) = MangaStatistics(mangaId, null, null, 0L)
        override suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int) = ChapterPage(emptyList(), 0, 0)
        override suspend fun chapter(chapterId: ChapterId): Chapter? {
            chapterFailure?.let { throw it }
            return chapterResult
        }

        override suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer {
            val gate = atHomeGate
            if (gate != null) gate.await()
            atHomeFailure?.let { throw it }
            return AtHomeServer("https://example.test", "hash", listOf("p1.jpg"), listOf("p1.jpg"))
        }

        override suspend fun tags(): List<Tag> = emptyList()
    }
}

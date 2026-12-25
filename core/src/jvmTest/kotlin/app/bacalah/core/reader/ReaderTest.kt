package app.bacalah.core.reader

import app.bacalah.core.FakeImageFetcher
import app.bacalah.core.FakeMangaDexApi
import app.bacalah.core.data.ChapterMerger
import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.HttpClientFactory
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaDexJson
import app.bacalah.core.testDb
import app.bacalah.core.testSettings
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.coroutines.ContinuationInterceptor
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.fakefilesystem.FakeFileSystem

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderTest {
    private val mangaId = MangaId("m1")
    private val chapterId = ChapterId("c1")
    private val groupA = ScanlationGroup(GroupId("g1"), "Group One")
    private val groupB = ScanlationGroup(GroupId("g2"), "Group Two")

    private var time = 1_000L
    private val now: () -> Long = { time }

    private val onlineRoot = "/cache".toPath()
    private val downloadRoot = "/downloads".toPath()

    /** Delegates to [delegate], refusing every sink whose path matches [failWhen]. */
    private class FailingSinkFileSystem(
        delegate: FakeFileSystem,
        private val failWhen: (Path) -> Boolean,
    ) : ForwardingFileSystem(delegate) {
        var failed = 0
            private set

        override fun sink(file: Path, mustCreate: Boolean): Sink {
            if (failWhen(file)) {
                failed++
                throw IOException("disk full: $file")
            }
            return super.sink(file, mustCreate)
        }
    }

    private class Harness(
        val api: FakeMangaDexApi,
        val fetcher: FakeImageFetcher,
        val db: BacalahDb,
        val settings: SettingsRepository,
        val progress: ProgressRepository,
        val onlineFileSystem: FileSystem,
        val downloadFileSystem: FakeFileSystem,
        val onlineStore: PageStore,
        val downloadStore: PageStore,
        val reader: ReaderRepository,
    )

    /**
     * Builds a reader over fresh in-memory storage. [scope] runs the prefetches, so a test passes its own
     * [kotlinx.coroutines.test.TestScope] and then calls `advanceUntilIdle` to let them finish.
     */
    private fun harness(
        scope: CoroutineScope,
        onlineFileSystem: FileSystem = FakeFileSystem(),
        api: FakeMangaDexApi = FakeMangaDexApi(),
        fetcher: FakeImageFetcher = FakeImageFetcher(),
        db: BacalahDb = testDb(),
        settings: SettingsRepository = testSettings(),
    ): Harness {
        val downloadFileSystem = FakeFileSystem()
        val onlineStore = PageStore(onlineFileSystem, onlineRoot, maxBytes = Long.MAX_VALUE)
        val downloadStore = PageStore(downloadFileSystem, downloadRoot, maxBytes = Long.MAX_VALUE)
        val ioDispatcher = scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher
        val downloader = ImageDownloader(fetcher, onlineStore, scope = scope, ioDispatcher = ioDispatcher ?: Dispatchers.Default)
        val progress = ProgressRepository(db, now)
        val history = HistoryRepository(db, now)
        val reader = ReaderRepository(
            api = api,
            downloader = downloader,
            onlineStore = onlineStore,
            downloadStore = downloadStore,
            db = db,
            settings = settings,
            progress = progress,
            history = history,
            now = now,
        )
        return Harness(
            api = api,
            fetcher = fetcher,
            db = db,
            settings = settings,
            progress = progress,
            onlineFileSystem = onlineFileSystem,
            downloadFileSystem = downloadFileSystem,
            onlineStore = onlineStore,
            downloadStore = downloadStore,
            reader = reader,
        )
    }

    @Test fun load_builds_full_quality_urls_from_the_page_server() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"), saver = listOf("s1.png"))

        val loaded = h.reader.load(mangaId, chapterId)

        assertEquals(ChapterId("c1"), loaded.chapter.id)
        assertEquals(
            listOf(
                "https://uploads.example/data/abc123/p1.png",
                "https://uploads.example/data/abc123/p2.png",
            ),
            loaded.pages.map { it.url },
        )
        assertEquals(
            listOf(PageKey.online(chapterId, "p1.png"), PageKey.online(chapterId, "p2.png")),
            loaded.pages.map { it.key },
        )
        assertEquals(listOf(chapterId), h.api.atHomeServerCalls)
        assertTrue(h.api.chapterCalls.isEmpty())
        assertTrue(h.fetcher.calls.isEmpty())
        val history = assertNotNull(h.db.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull())
        assertEquals("c1", history.chapterId)
        assertEquals(0L, history.page)
    }

    @Test fun data_saver_switches_to_data_saver_urls() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.settings.setDataSaver(true)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png"), saver = listOf("s1.png", "s2.png"))

        val loaded = h.reader.load(mangaId, chapterId)

        assertEquals(
            listOf(
                "https://uploads.example/data-saver/abc123/s1.png",
                "https://uploads.example/data-saver/abc123/s2.png",
            ),
            loaded.pages.map { it.url },
        )
        assertEquals(
            listOf(
                PageKey.online(chapterId, "s1.png", dataSaver = true),
                PageKey.online(chapterId, "s2.png", dataSaver = true),
            ),
            loaded.pages.map { it.key },
        )
    }

    @Test fun data_saver_and_full_quality_pages_for_same_filename_do_not_share_cache_entry() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png"), saver = listOf("p1.png"))
        val fullLoaded = h.reader.load(mangaId, chapterId)
        val fullPath = h.reader.page(fullLoaded, 0)
        assertEquals(onlineRoot / "online" / "data" / "c1" / "p1.png", fullPath)

        h.settings.setDataSaver(true)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png"), saver = listOf("p1.png"))
        val saverLoaded = h.reader.load(mangaId, chapterId, recordHistory = false)
        assertEquals(
            PageKey.online(chapterId, "p1.png", dataSaver = true),
            saverLoaded.pages.single().key,
        )
        val saverBytes = byteArrayOf(9, 9, 9)
        h.fetcher.bytesByUrl["https://uploads.example/data-saver/abc123/p1.png"] = saverBytes
        val saverPath = h.reader.page(saverLoaded, 0)

        assertEquals(onlineRoot / "online" / "data-saver" / "c1" / "p1.png", saverPath)
        assertContentEquals(saverBytes, h.onlineFileSystem.read(saverPath) { readByteArray() })
    }

    @Test fun load_asks_the_api_for_a_chapter_that_is_not_stored() = runTest {
        val h = harness(scope = this)
        val remote = chapter("c1", number = "1")
        h.api.chapterResults += remote

        val loaded = h.reader.load(mangaId, chapterId)

        assertEquals(remote, loaded.chapter)
        assertEquals(listOf(chapterId), h.api.chapterCalls)
    }

    @Test fun load_fails_when_the_chapter_is_unknown_everywhere() = runTest {
        val h = harness(scope = this)
        h.api.chapterResults += null

        val error = assertFailsWith<MangaDexException.Unexpected> { h.reader.load(mangaId, chapterId) }

        assertEquals("chapter not found: c1", error.message)
        assertEquals(listOf(chapterId), h.api.chapterCalls)
        assertTrue(h.api.atHomeServerCalls.isEmpty())
    }

    @Test fun page_downloads_once_and_then_reads_the_stored_file() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png"))
        val loaded = h.reader.load(mangaId, chapterId)

        val first = h.reader.page(loaded, 0)
        val second = h.reader.page(loaded, 0)

        assertEquals(first, second)
        assertEquals(listOf("https://uploads.example/data/abc123/p1.png"), h.fetcher.calls)
        assertContentEquals(h.fetcher.bytes, h.onlineFileSystem.read(first) { readByteArray() })
        assertEquals(onlineRoot / "online" / "data" / "c1" / "p1.png", first)
    }

    @Test fun page_downloads_at_most_three_pages_at_a_time() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        val files = (1..8).map { "p$it.png" }
        h.api.atHomeServerResults += atHome("abc123", full = files)
        val loaded = h.reader.load(mangaId, chapterId)

        val reads = loaded.pages.indices.map { index ->
            launch(start = CoroutineStart.UNDISPATCHED) { h.reader.page(loaded, index) }
        }
        advanceUntilIdle()
        reads.forEach { it.join() }

        assertEquals(3, h.fetcher.maxInFlight)
        assertEquals(files.map { "https://uploads.example/data/abc123/$it" }, h.fetcher.calls)
        loaded.pages.indices.forEach { assertNotNull(h.onlineStore.file(loaded.pages[it].key)) }
    }

    @Test fun page_of_a_downloaded_chapter_never_calls_the_network() = runTest {
        val h = harness(scope = this)
        storeDownload(h.db, "c1", listOf("p1.png", "p2.png"))
        val first = PageKey.downloaded(chapterId, "p1.png")
        val second = PageKey.downloaded(chapterId, "p2.png")
        h.downloadStore.put(first, byteArrayOf(1, 2))
        h.downloadStore.put(second, byteArrayOf(3, 4))
        h.api.failure = MangaDexException.Network(null)

        val loaded = h.reader.load(mangaId, chapterId)

        assertEquals(listOf("", ""), loaded.pages.map { it.url })
        assertEquals(listOf(first, second), loaded.pages.map { it.key })
        assertTrue(h.api.atHomeServerCalls.isEmpty())
        assertTrue(h.api.chapterCalls.isEmpty())
        val path = h.reader.page(loaded, 0)
        assertEquals(h.downloadStore.file(first), path)
        assertContentEquals(byteArrayOf(1, 2), h.downloadFileSystem.read(path) { readByteArray() })
        assertTrue(h.fetcher.calls.isEmpty())
        val history = assertNotNull(h.db.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull())
        assertEquals("c1", history.chapterId)
        assertEquals(0L, history.page)
        assertEquals(1_000L, history.updatedAt)

        val other = ChapterId("c2")
        storeDownload(h.db, "c2", listOf("p1.png"))
        h.downloadStore.put(PageKey.downloaded(other, "p1.png"), byteArrayOf(5))
        time = 2_000L
        h.reader.load(mangaId, other, recordHistory = false)

        val unchanged = assertNotNull(h.db.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull())
        assertEquals("c1", unchanged.chapterId)
        assertEquals(0L, unchanged.page)
        assertEquals(1_000L, unchanged.updatedAt)
        assertEquals(1, h.db.historyQueries.selectHistory().executeAsList().size)
        assertTrue(h.fetcher.calls.isEmpty())
        assertTrue(h.api.atHomeServerCalls.isEmpty())
        assertTrue(h.api.chapterCalls.isEmpty())
    }

    @Test fun a_downloaded_chapter_keeps_the_stored_chapter_row() = runTest {
        val h = harness(scope = this)
        val stored = chapter("c1", volume = "1", number = "3", title = "Third")
        storeChapter(h.db, stored)
        storeDownload(h.db, "c1", listOf("p1.png"))
        h.downloadStore.put(PageKey.downloaded(chapterId, "p1.png"), byteArrayOf(1))
        h.api.failure = MangaDexException.Network(null)

        val loaded = h.reader.load(mangaId, chapterId)

        assertEquals(stored, loaded.chapter)
    }

    @Test fun a_completed_download_missing_a_page_falls_back_to_the_network() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        storeDownload(h.db, "c1", listOf("p1.png", "p2.png"))
        h.downloadStore.put(PageKey.downloaded(chapterId, "p1.png"), byteArrayOf(1))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))

        val loaded = h.reader.load(mangaId, chapterId)

        assertEquals(
            listOf(
                "https://uploads.example/data/abc123/p1.png",
                "https://uploads.example/data/abc123/p2.png",
            ),
            loaded.pages.map { it.url },
        )
        assertEquals(listOf(chapterId), h.api.atHomeServerCalls)
    }

    @Test fun page_fails_with_network_error_when_offline_and_not_stored() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png"))
        val loaded = h.reader.load(mangaId, chapterId)
        h.fetcher.failure = IOException("offline")

        val error = assertFailsWith<MangaDexException.Network> { h.reader.page(loaded, 0) }

        assertTrue(error.cause is IOException)
        assertEquals(1, h.fetcher.calls.size)
        assertNull(h.onlineStore.file(loaded.pages[0].key))

        val throttled = MangaDexException.Throttled(5)
        h.fetcher.failure = throttled
        assertSame(throttled, assertFailsWith<MangaDexException.Throttled> { h.reader.page(loaded, 0) })
    }

    @Test fun page_on_a_full_disk_fails_for_that_page_only() = runTest {
        val disk = FakeFileSystem()
        val fileSystem = FailingSinkFileSystem(disk) { it.name.startsWith("p1.png") }
        val h = harness(scope = this, onlineFileSystem = fileSystem)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        val loaded = h.reader.load(mangaId, chapterId)

        val error = assertFailsWith<IOException> { h.reader.page(loaded, 0) }

        assertTrue(error.message!!.contains("disk full"))
        assertEquals(1, fileSystem.failed)
        assertNull(h.onlineStore.file(loaded.pages[0].key))

        val second = h.reader.page(loaded, 1)

        assertEquals(onlineRoot / "online" / "data" / "c1" / "p2.png", second)
        assertContentEquals(h.fetcher.bytes, disk.read(second) { readByteArray() })
        assertFailsWith<IOException> { h.reader.page(loaded, 0) }
        assertEquals(2, fileSystem.failed)
        assertTrue(disk.allPaths.none { it.name.endsWith(".part") })
    }

    @Test fun record_progress_saves_page_and_history_and_completes_last_page() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png", "p3.png"))
        val loaded = h.reader.load(mangaId, chapterId)

        time = 2_000L
        h.reader.recordProgress(loaded, 2)

        val completed = assertNotNull(h.progress.progress(chapterId).first())
        assertEquals(2, completed.page)
        assertTrue(completed.completed)
        assertEquals(mangaId, completed.mangaId)
        assertEquals(2_000L, completed.updatedAt.toEpochMilliseconds())
        assertEquals("c1", assertNotNull(h.db.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull()).chapterId)
        assertEquals(2L, h.db.historyQueries.selectHistoryForManga("m1").executeAsOne().page)

        time = 3_000L
        h.reader.recordProgress(loaded, 0)

        val reading = assertNotNull(h.progress.progress(chapterId).first())
        assertEquals(0, reading.page)
        assertFalse(reading.completed)
        assertEquals(3_000L, reading.updatedAt.toEpochMilliseconds())
        assertEquals(0L, h.db.historyQueries.selectHistoryForManga("m1").executeAsOne().page)
    }

    @Test fun loading_a_chapter_records_history_but_prefetching_it_does_not() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        storeChapter(h.db, chapter("c2", number = "2"), index = 1)
        h.api.atHomeServerResults += atHome("hash-1", full = listOf("p1.png"))
        h.api.atHomeServerResults += atHome("hash-2", full = listOf("p1.png"))
        time = 1_500L
        h.reader.load(mangaId, chapterId)

        time = 2_500L
        h.reader.prefetchNextChapter(mangaId, ChapterId("c2"))
        advanceUntilIdle()

        val history = assertNotNull(h.db.historyQueries.selectHistoryForManga("m1").executeAsOneOrNull())
        assertEquals("c1", history.chapterId)
        assertEquals(0L, history.page)
        assertEquals(1_500L, history.updatedAt)
        assertEquals(1, h.db.historyQueries.selectHistory().executeAsList().size)
    }

    @Test fun prefetch_next_chapter_loads_pages_and_fetches_the_first_three() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c2", number = "2"))
        val files = listOf("p1.png", "p2.png", "p3.png", "p4.png", "p5.png")
        h.api.atHomeServerResults += atHome("hash-2", full = files, saver = files)

        h.reader.prefetchNextChapter(mangaId, ChapterId("c2"))
        advanceUntilIdle()

        assertEquals(
            listOf(
                "https://uploads.example/data/hash-2/p1.png",
                "https://uploads.example/data/hash-2/p2.png",
                "https://uploads.example/data/hash-2/p3.png",
            ),
            h.fetcher.calls,
        )
        assertNotNull(h.onlineStore.file(PageKey.online(ChapterId("c2"), "p3.png")))
        assertNull(h.onlineStore.file(PageKey.online(ChapterId("c2"), "p4.png")))
        assertEquals(3L * h.fetcher.bytes.size, h.onlineStore.totalBytes())
    }

    @Test fun a_failed_prefetch_does_not_fail_the_reader() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c2", number = "2"))
        h.api.atHomeServerResults += atHome("hash-2", full = listOf("p1.png", "p2.png"))
        h.fetcher.failure = IOException("offline")

        h.reader.prefetchNextChapter(mangaId, ChapterId("c2"))
        advanceUntilIdle()

        assertEquals(2, h.fetcher.calls.size)
        assertEquals(0L, h.onlineStore.totalBytes())
    }

    @Test fun next_chapter_id_uses_the_preferred_group_and_is_null_at_the_end() = runTest {
        val h = harness(scope = this)
        val rows = ChapterMerger.merge(
            listOf(
                chapter("c1-g1", volume = "1", number = "1", groups = listOf(groupA)),
                chapter("c1-g2", volume = "1", number = "1", groups = listOf(groupB)),
                chapter("c2-g1", volume = "1", number = "2", groups = listOf(groupA)),
                chapter("c2-g2", volume = "1", number = "2", groups = listOf(groupB)),
            ),
        )
        assertEquals(2, rows.size)

        h.settings.setPreferredGroups(listOf(GroupId("g2")))

        assertEquals(
            ChapterId("c2-g2"),
            h.reader.nextChapterId(ChapterId("c1-g1"), rows),
        )
        assertEquals(
            ChapterId("c2-g2"),
            h.reader.nextChapterId(ChapterId("c1-g2"), rows),
        )
        assertNull(h.reader.nextChapterId(ChapterId("c2-g1"), rows))
        assertNull(h.reader.nextChapterId(ChapterId("c2-g2"), rows))

        h.settings.setPreferredGroups(listOf(GroupId("g1")))

        assertEquals(
            ChapterId("c2-g1"),
            h.reader.nextChapterId(ChapterId("c1-g1"), rows),
        )
        assertNull(h.reader.nextChapterId(ChapterId("c-missing"), rows))
    }

    @Test fun next_chapter_id_skips_external_or_unavailable_only_rows() = runTest {
        val h = harness(scope = this)
        val rows = ChapterMerger.merge(
            listOf(
                chapter("c1", number = "1"),
                chapter("c2-ext", number = "2", externalUrl = "https://example.com/ext"),
                chapter("c3-unavail", number = "3", unavailable = true),
                chapter("c4", number = "4"),
            ),
        )

        assertEquals(ChapterId("c4"), h.reader.nextChapterId(ChapterId("c1"), rows))
        assertEquals(ChapterId("c4"), h.reader.nextChapterId(ChapterId("c2-ext"), rows))
        assertNull(h.reader.nextChapterId(ChapterId("c4"), rows))
    }

    @Test fun next_chapter_id_is_null_when_all_later_rows_have_no_readable_pick() = runTest {
        val h = harness(scope = this)
        val rows = ChapterMerger.merge(
            listOf(
                chapter("c1", number = "1"),
                chapter("c2-ext", number = "2", externalUrl = "https://example.com/ext"),
            ),
        )
        assertNull(h.reader.nextChapterId(ChapterId("c1"), rows))
        assertNull(h.reader.nextChapterId(ChapterId("absent"), rows))
    }

    @Test fun expired_online_page_url_refreshes_at_home_server_and_retries_once() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("oldHash", full = listOf("p1.png"), baseUrl = "https://old.example")
        h.api.atHomeServerResults += atHome("newHash", full = listOf("p1.png"), baseUrl = "https://new.example")
        val loaded = h.reader.load(mangaId, chapterId)

        val oldUrl = "https://old.example/data/oldHash/p1.png"
        val newUrl = "https://new.example/data/newHash/p1.png"
        h.fetcher.failuresByUrl[oldUrl] = MangaDexException.Client(403, "expired token")
        h.fetcher.bytesByUrl[newUrl] = byteArrayOf(7, 7, 7)

        val path = h.reader.page(loaded, 0)

        assertEquals(listOf(oldUrl, newUrl), h.fetcher.calls)
        assertEquals(listOf(chapterId, chapterId), h.api.atHomeServerCalls)
        assertEquals(path, h.onlineStore.file(loaded.pages[0].key))
        assertContentEquals(byteArrayOf(7, 7, 7), h.onlineFileSystem.read(path) { readByteArray() })
    }

    @Test fun expired_data_saver_page_retries_data_saver_url_not_full_quality() = runTest {
        val h = harness(scope = this)
        h.settings.setDataSaver(true)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("oldHash", full = listOf("p1.png"), saver = listOf("s1.jpg"), baseUrl = "https://old.example")
        h.api.atHomeServerResults += atHome("newHash", full = listOf("p1.png"), saver = listOf("s1.jpg"), baseUrl = "https://new.example")
        val loaded = h.reader.load(mangaId, chapterId)

        val oldUrl = "https://old.example/data-saver/oldHash/s1.jpg"
        val newUrl = "https://new.example/data-saver/newHash/s1.jpg"
        h.fetcher.failuresByUrl[oldUrl] = MangaDexException.NotFound("expired")
        h.fetcher.bytesByUrl[newUrl] = byteArrayOf(4, 2)

        val path = h.reader.page(loaded, 0)

        assertEquals(listOf(oldUrl, newUrl), h.fetcher.calls)
        assertContentEquals(byteArrayOf(4, 2), h.onlineFileSystem.read(path) { readByteArray() })
    }

    @Test fun non_expiry_page_errors_do_not_refresh_at_home_server_and_403_is_not_network_error() = runTest {
        val h = harness(scope = this)
        storeChapter(h.db, chapter("c1", number = "1"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        val loaded = h.reader.load(mangaId, chapterId)

        h.fetcher.failure = MangaDexException.Client(400, "bad request")
        assertFailsWith<MangaDexException.Client> { h.reader.page(loaded, 0) }
        assertEquals(1, h.api.atHomeServerCalls.size)

        // A real HTTP 403/410 from the image host surfaces with its status, never as MangaDexException.Network.
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += request.url.toString()
            respond(content = "forbidden", status = HttpStatusCode.Forbidden)
        }
        val factory = object : HttpClientEngineFactory<HttpClientEngineConfig> {
            override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine = engine
        }
        val httpDownloader = ImageDownloader(
            HttpImageFetcher(HttpClientFactory.createImage(factory, "test")),
            h.onlineStore,
            scope = this,
        )
        val error = assertFailsWith<MangaDexException> {
            httpDownloader.page("https://uploads.example/data/abc123/gone.png", PageKey.online(chapterId, "gone.png"))
        }
        assertFalse(error is MangaDexException.Network)
        assertEquals("Something went wrong. Try again.", app.bacalah.core.format.Labels.errorMessage(error))
    }

    @Test fun the_http_fetcher_returns_raw_image_bytes() = runTest {
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += request.url.toString()
            respond(
                content = byteArrayOf(9, 8, 7),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "image/png"),
            )
        }
        val factory = object : HttpClientEngineFactory<HttpClientEngineConfig> {
            override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine = engine
        }
        val fetcher = HttpImageFetcher(HttpClientFactory.createImage(factory, "test"))

        val bytes = fetcher.fetch("https://uploads.example/data/abc/p1.png")

        assertContentEquals(byteArrayOf(9, 8, 7), bytes)
        assertEquals(listOf("https://uploads.example/data/abc/p1.png"), requests)
    }

    private fun atHome(
        hash: String,
        full: List<String>,
        saver: List<String> = full,
        baseUrl: String = "https://uploads.example",
    ) = AtHomeServer(baseUrl = baseUrl, hash = hash, fullQuality = full, dataSaver = saver)

    private fun chapter(
        id: String,
        volume: String? = null,
        number: String? = null,
        title: String? = null,
        groups: List<ScanlationGroup> = listOf(groupA),
        mangaId: String = "m1",
        language: String = "en",
        pages: Int = 20,
        publishAt: String = "2024-01-01T00:00:00Z",
        externalUrl: String? = null,
        unavailable: Boolean = false,
    ) = Chapter(
        id = ChapterId(id),
        mangaId = MangaId(mangaId),
        volume = volume,
        number = number,
        title = title,
        language = language,
        pages = pages,
        publishAt = Instant.parse(publishAt),
        externalUrl = externalUrl,
        unavailable = unavailable,
        groups = groups,
    )

    private fun storeChapter(db: BacalahDb, chapter: Chapter, index: Long = 0) {
        db.chapterQueries.upsertChapter(
            id = chapter.id.value,
            mangaId = chapter.mangaId.value,
            volume = chapter.volume,
            number = chapter.number,
            title = chapter.title,
            language = chapter.language,
            pages = chapter.pages.toLong(),
            publishAt = chapter.publishAt.toEpochMilliseconds(),
            externalUrl = chapter.externalUrl,
            unavailable = if (chapter.unavailable) 1L else 0L,
            groups = MangaDexJson.encodeToString(
                ListSerializer(StoredGroup.serializer()),
                chapter.groups.map { StoredGroup(it.id.value, it.name) },
            ),
            chapterIndex = index,
        )
    }

    private fun storeDownload(db: BacalahDb, chapterId: String, pageFiles: List<String>, state: String = "COMPLETED") {
        db.downloadQueries.upsertDownload(
            chapterId = chapterId,
            mangaId = mangaId.value,
            state = state,
            pagesTotal = pageFiles.size.toLong(),
            pagesDone = pageFiles.size.toLong(),
            pageFiles = MangaDexJson.encodeToString(ListSerializer(String.serializer()), pageFiles),
            updatedAt = time,
        )
    }

    @Serializable
    private data class StoredGroup(val id: String, val name: String)
}

package app.bacalah.core.download

import app.bacalah.core.FakeImageFetcher
import app.bacalah.core.FakeMangaDexApi
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaDexJson
import app.bacalah.core.reader.ImageDownloader
import app.bacalah.core.reader.ImageFetcher
import app.bacalah.core.reader.PageKey
import app.bacalah.core.reader.PageStore
import app.bacalah.core.testDb
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadTest {
    private val mangaId = MangaId("m1")
    private val c1 = ChapterId("c1")
    private val c2 = ChapterId("c2")
    private val root = "/downloads".toPath()

    private var time = 1_000L

    /** How many times [now] was read; a test can make one of those reads fail. */
    private var nowCalls = 0

    /** One-shot: the [now] call with this number throws, so a failure escapes the worker's loop body. */
    private var nowFailsOnCall: Int? = null

    private val now: () -> Long = {
        nowCalls++
        if (nowCalls == nowFailsOnCall) {
            nowFailsOnCall = null
            throw IllegalStateException("clock failure")
        }
        time
    }

    /**
     * Records a fetch when the worker asks for it, then parks until [allow] sends a permit, so a test can hold
     * a page window in flight and look at the row while it is running. Because a fetch is recorded before it
     * parks, the calls list holds the whole window the worker is waiting on. A URL in [failuresByUrl] fails
     * once and is then forgotten, so a retried page succeeds.
     */
    private class GatedFetcher(private val bytes: ByteArray = byteArrayOf(1, 2, 3, 4)) : ImageFetcher {
        val calls = mutableListOf<String>()
        val failuresByUrl = mutableMapOf<String, Throwable>()
        private val permits = Channel<Unit>(Channel.UNLIMITED)

        fun allow(count: Int) {
            repeat(count) { permits.trySend(Unit) }
        }

        override suspend fun fetch(url: String): ByteArray {
            calls += url
            permits.receive()
            failuresByUrl.remove(url)?.let { throw it }
            return bytes
        }
    }

    /** Delegates to [delegate], but `delete` refuses a path [failWhen] matches, like a file another program holds open. */
    private class UndeletableFileSystem(
        delegate: FileSystem,
        private val failWhen: (Path) -> Boolean,
    ) : ForwardingFileSystem(delegate) {
        var failures = 0
            private set

        override fun delete(path: Path, mustExist: Boolean) {
            if (failWhen(path)) {
                failures++
                throw IOException("cannot delete $path")
            }
            super.delete(path, mustExist)
        }
    }

    private inner class Harness(
        val api: FakeMangaDexApi,
        val db: BacalahDb,
        val fileSystem: FileSystem,
        val store: PageStore,
        val repository: DownloadRepository,
    ) {
        fun row(chapterId: ChapterId) = db.downloadQueries.selectDownload(chapterId.value).executeAsOneOrNull()

        fun pageFiles(chapterId: ChapterId): List<String>? = row(chapterId)?.pageFiles?.let {
            MangaDexJson.decodeFromString(ListSerializer(String.serializer()), it)
        }

        fun insertRow(
            chapterId: ChapterId,
            state: String,
            pagesTotal: Long = 0,
            pagesDone: Long = 0,
            pageFiles: String? = null,
        ) {
            db.downloadQueries.upsertDownload(
                chapterId = chapterId.value,
                mangaId = mangaId.value,
                state = state,
                pagesTotal = pagesTotal,
                pagesDone = pagesDone,
                pageFiles = pageFiles,
                updatedAt = time,
            )
        }
    }

    /**
     * Builds a repository whose worker runs in the test's `backgroundScope`, so the loop that lives for the
     * whole life of the repository does not keep `runTest` from finishing. The worker never delays, so
     * `runCurrent()` drives it as far as it can go; a [GatedFetcher] stops it wherever a test wants to look
     * into the middle of a chapter.
     */
    private fun TestScope.harness(
        api: FakeMangaDexApi = FakeMangaDexApi(),
        fetcher: ImageFetcher = FakeImageFetcher(),
        db: BacalahDb = testDb(),
        fileSystem: FileSystem = FakeFileSystem(),
    ): Harness {
        val store = PageStore(fileSystem, root, maxBytes = Long.MAX_VALUE)
        val downloader = ImageDownloader(
            fetcher,
            store,
            scope = backgroundScope,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        val repository = DownloadRepository(
            api = api,
            downloader = downloader,
            downloadStore = store,
            db = db,
            scope = backgroundScope,
            now = now,
        )
        return Harness(api, db, fileSystem, store, repository)
    }

    private fun atHome(
        hash: String,
        full: List<String>,
        saver: List<String> = full,
        baseUrl: String = "https://uploads.example",
    ) = AtHomeServer(baseUrl = baseUrl, hash = hash, fullQuality = full, dataSaver = saver)

    private fun fullUrl(hash: String, file: String, baseUrl: String = "https://uploads.example"): String =
        "$baseUrl/data/$hash/$file"

    private fun pagePath(chapterId: ChapterId, file: String): Path = root / "downloaded" / chapterId.value / file

    @Test fun enqueue_downloads_every_page_and_ends_completed() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        val files = listOf("p1.png", "p2.png", "p3.png", "p4.png", "p5.png")
        h.api.atHomeServerResults += atHome("abc123", full = files)
        fetcher.bytesByUrl[fullUrl("abc123", "p2.png")] = byteArrayOf(9, 9)

        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", row.state)
        assertEquals(5L, row.pagesTotal)
        assertEquals(5L, row.pagesDone)
        assertEquals(files, h.pageFiles(c1))
        assertEquals(files.map { fullUrl("abc123", it) }, fetcher.calls)
        assertEquals(listOf(c1), h.api.atHomeServerCalls)
        for (file in files) {
            val path = pagePath(c1, file)
            assertTrue(h.fileSystem.exists(path), "missing $path")
            assertEquals(path, h.store.file(PageKey.downloaded(c1, file)))
            val expected = fetcher.bytesByUrl[fullUrl("abc123", file)] ?: fetcher.bytes
            assertContentEquals(expected, h.fileSystem.read(path) { readByteArray() })
        }
        assertContentEquals(byteArrayOf(9, 9), h.fileSystem.read(pagePath(c1, "p2.png")) { readByteArray() })
        assertEquals(
            listOf(Download(c1, mangaId, DownloadState.COMPLETED, 5, 5)),
            h.repository.downloads().first(),
        )
        assertTrue(h.repository.isDownloaded(c1))
    }

    @Test fun downloads_work_one_chapter_at_a_time() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        val first = listOf("a1.png", "a2.png", "a3.png", "a4.png")
        val second = listOf("b1.png", "b2.png")
        h.api.atHomeServerResults += atHome("hash-1", full = first)
        h.api.atHomeServerResults += atHome("hash-2", full = second)

        h.repository.enqueue(mangaId, listOf(c1, c2))
        fetcher.allow(3)
        runCurrent()

        // The first chapter's first window went through; its second window is parked on a4.
        assertEquals(listOf(c1), h.api.atHomeServerCalls)
        assertEquals("DOWNLOADING", assertNotNull(h.row(c1)).state)
        assertEquals(3L, assertNotNull(h.row(c1)).pagesDone)
        assertEquals(4L, assertNotNull(h.row(c1)).pagesTotal)
        assertEquals("QUEUED", assertNotNull(h.row(c2)).state)
        assertEquals(0L, assertNotNull(h.row(c2)).pagesDone)
        assertEquals(
            listOf("a1.png", "a2.png", "a3.png", "a4.png").map { fullUrl("hash-1", it) },
            fetcher.calls,
            "the second chapter must not start while the first is still in flight",
        )

        fetcher.allow(1)
        runCurrent()
        assertEquals("COMPLETED", assertNotNull(h.row(c1)).state)
        assertEquals(4L, assertNotNull(h.row(c1)).pagesDone)
        assertEquals(first, h.pageFiles(c1))
        // The first chapter finished before the worker even asked the API about the second one.
        assertEquals(listOf(c1, c2), h.api.atHomeServerCalls)
        assertEquals("DOWNLOADING", assertNotNull(h.row(c2)).state)
        assertEquals(0L, assertNotNull(h.row(c2)).pagesDone)
        assertEquals(2L, assertNotNull(h.row(c2)).pagesTotal)
        assertEquals(
            first.map { fullUrl("hash-1", it) } + second.map { fullUrl("hash-2", it) },
            fetcher.calls,
        )

        fetcher.allow(9)
        runCurrent()

        assertEquals(listOf(c1, c2), h.api.atHomeServerCalls)
        assertEquals(
            first.map { fullUrl("hash-1", it) } + second.map { fullUrl("hash-2", it) },
            fetcher.calls,
        )
        assertEquals("COMPLETED", assertNotNull(h.row(c1)).state)
        assertEquals("COMPLETED", assertNotNull(h.row(c2)).state)
        assertEquals(first, h.pageFiles(c1))
        assertEquals(second, h.pageFiles(c2))
        assertEquals(
            listOf(DownloadState.COMPLETED, DownloadState.COMPLETED),
            h.repository.downloads().first().map { it.state },
        )
    }

    @Test fun pause_stops_and_resume_continues_from_the_next_page() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        val files = (1..9).map { "p$it.png" }
        h.api.atHomeServerResults += atHome("abc123", full = files)
        h.api.atHomeServerResults += atHome("abc123", full = files)

        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(3)
        runCurrent()
        assertEquals(3L, assertNotNull(h.row(c1)).pagesDone)

        h.repository.pause(c1)
        val askedAtPause = fetcher.calls.size
        fetcher.allow(3)
        runCurrent()

        assertEquals("PAUSED", assertNotNull(h.row(c1)).state)
        assertEquals(3L, assertNotNull(h.row(c1)).pagesDone)
        assertNull(h.row(c1)?.pageFiles)
        assertEquals(askedAtPause, fetcher.calls.size, "the worker kept asking for pages after the pause")
        assertNotNull(h.store.file(PageKey.downloaded(c1, "p6.png")))

        fetcher.allow(9)
        runCurrent()
        assertEquals("PAUSED", assertNotNull(h.row(c1)).state)
        assertEquals(askedAtPause, fetcher.calls.size, "the worker worked on a paused chapter")

        h.repository.resume(c1)
        fetcher.allow(9)
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", row.state)
        assertEquals(9L, row.pagesDone)
        assertEquals(files, h.pageFiles(c1))
        assertEquals(askedAtPause + 3, fetcher.calls.size, "a stored page was fetched again: ${fetcher.calls}")
        assertEquals(
            listOf(fullUrl("abc123", "p7.png"), fullUrl("abc123", "p8.png"), fullUrl("abc123", "p9.png")),
            fetcher.calls.drop(askedAtPause),
        )
        assertEquals(files.size, fetcher.calls.toSet().size, "a stored page was fetched twice: ${fetcher.calls}")
        files.forEach { file -> assertNotNull(h.store.file(PageKey.downloaded(c1, file))) }
        assertTrue(h.repository.isDownloaded(c1))
    }

    @Test fun resume_does_not_lower_pages_done() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        val files = (1..9).map { "p$it.png" }
        h.api.atHomeServerResults += atHome("abc123", full = files)
        h.api.atHomeServerResults += atHome("abc123", full = files)

        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(3)
        runCurrent()
        h.repository.pause(c1)
        fetcher.allow(3)
        runCurrent()
        // Three pages were counted; p4, p5 and p6 were in flight when the pause landed and are stored too.
        assertEquals("PAUSED", assertNotNull(h.row(c1)).state)
        assertEquals(3L, assertNotNull(h.row(c1)).pagesDone)
        assertEquals(6, fetcher.calls.size)
        listOf("p4.png", "p5.png", "p6.png").forEach { assertNotNull(h.store.file(PageKey.downloaded(c1, it))) }

        h.repository.resume(c1)
        fetcher.allow(0)
        runCurrent()

        // The resumed worker re-runs the windows from the start, but p1..p6 are stored so nothing is asked for
        // again; only the last window (p7, p8, p9) goes to the fetcher and parks there with no permit.
        val resumed = assertNotNull(h.row(c1))
        assertEquals("DOWNLOADING", resumed.state)
        assertEquals(6L, resumed.pagesDone, "pagesDone dropped after a resume")
        assertEquals(files.map { fullUrl("abc123", it) }, fetcher.calls, "a stored page was fetched again")

        fetcher.allow(9)
        runCurrent()

        val completed = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", completed.state)
        assertEquals(9L, completed.pagesDone)
        assertEquals(files, h.pageFiles(c1))
        assertEquals(files.map { fullUrl("abc123", it) }, fetcher.calls)
    }

    @Test fun a_pause_that_lands_mid_window_is_not_undone_by_that_window() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = (1..9).map { "p$it.png" })

        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(3)
        runCurrent()
        assertEquals(3L, assertNotNull(h.row(c1)).pagesDone)

        // The second window is in flight (p4, p5, p6 are asked for); the pause lands before it completes.
        h.repository.pause(c1)
        assertEquals("PAUSED", assertNotNull(h.row(c1)).state)
        fetcher.allow(3)
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("PAUSED", row.state, "the window in flight undid the pause")
        assertEquals(3L, row.pagesDone, "the window in flight wrote progress over a paused row")
        assertEquals(1, h.repository.downloads().first().size)
        assertEquals(1, h.api.atHomeServerCalls.size)
    }

    @Test fun cancel_deletes_stored_pages_and_the_row() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        val files = (1..9).map { "p$it.png" }
        h.api.atHomeServerResults += atHome("abc123", full = files)

        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(6)
        runCurrent()
        assertEquals(6L, assertNotNull(h.row(c1)).pagesDone)
        h.repository.pause(c1)
        fetcher.allow(3)
        runCurrent()
        assertEquals("PAUSED", assertNotNull(h.row(c1)).state)
        assertEquals(6L, assertNotNull(h.row(c1)).pagesDone)
        assertNull(h.row(c1)?.pageFiles)
        assertNotNull(h.store.file(PageKey.downloaded(c1, "p1.png")))
        assertNotNull(h.store.file(PageKey.downloaded(c1, "p6.png")))

        h.repository.cancel(c1)
        val askedAtCancel = fetcher.calls.size
        fetcher.allow(9)
        runCurrent()

        assertNull(h.row(c1))
        assertNull(h.fileSystem.metadataOrNull(root / "downloaded" / "c1"))
        files.forEach { file -> assertNull(h.store.file(PageKey.downloaded(c1, file))) }
        assertEquals(askedAtCancel, fetcher.calls.size, "the worker kept fetching pages of a cancelled chapter")
        assertTrue(h.repository.downloads().first().isEmpty())
        assertFalse(h.repository.isDownloaded(c1))
        assertEquals(0L, h.store.totalBytes())
    }

    @Test fun cancel_stops_the_worker_inside_a_chapter() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        val files = (1..9).map { "p$it.png" }
        h.api.atHomeServerResults += atHome("abc123", full = files)

        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(3)
        runCurrent()
        // The first window is stored; the second window is already in flight and parked on p4.
        assertEquals(
            files.take(6).map { fullUrl("abc123", it) },
            fetcher.calls,
        )
        assertEquals(3L, assertNotNull(h.row(c1)).pagesDone)

        h.repository.cancel(c1)
        fetcher.allow(9)
        runCurrent()

        assertNull(h.row(c1))
        assertNull(h.fileSystem.metadataOrNull(root / "downloaded" / "c1"))
        assertEquals(6, fetcher.calls.size, "the worker kept fetching after the chapter was cancelled")
        assertEquals(0L, h.store.totalBytes())
        assertEquals(listOf(c1), h.api.atHomeServerCalls)
    }

    @Test fun a_cancelled_chapter_does_not_hold_up_the_next_one() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("hash-1", full = (1..4).map { "a$it.png" })
        h.api.atHomeServerResults += atHome("hash-2", full = listOf("b1.png"))

        h.repository.enqueue(mangaId, listOf(c1, c2))
        fetcher.allow(3)
        runCurrent()
        h.repository.cancel(c1)
        fetcher.allow(9)
        runCurrent()

        assertNull(h.row(c1))
        assertNull(h.fileSystem.metadataOrNull(root / "downloaded" / "c1"))
        assertEquals("COMPLETED", assertNotNull(h.row(c2)).state)
        assertEquals(listOf("b1.png"), h.pageFiles(c2))
        assertNull(h.store.file(PageKey.downloaded(c1, "a1.png")))
    }

    @Test fun cancel_deletes_the_row_even_when_a_page_cannot_be_deleted() = runTest {
        val fetcher = FakeImageFetcher()
        val delegate = FakeFileSystem()
        val fileSystem = UndeletableFileSystem(delegate) { it.toString().contains("/downloaded/c1/") }
        val h = harness(fetcher = fetcher, fileSystem = fileSystem)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()
        assertEquals("COMPLETED", assertNotNull(h.row(c1)).state)

        // A page held open by another program (a locked file on Windows) refuses the delete.
        val failure = runCatching { h.repository.cancel(c1) }.exceptionOrNull()

        assertTrue(failure is IOException, "cancel did not report the page it could not delete: $failure")
        assertTrue(fileSystem.failures > 0)
        assertNull(h.row(c1), "the row survived a cancel that could not delete a page")
        assertFalse(h.repository.isDownloaded(c1))
        assertTrue(h.repository.downloads().first().isEmpty())
        // The pages are still there, which is why the next cancel can retry them.
        assertNotNull(h.store.file(PageKey.downloaded(c1, "p1.png")))
    }

    @Test fun a_failed_page_marks_the_first_chapter_failed_and_the_worker_moves_on() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("hash-1", full = listOf("a1.png", "a2.png"))
        h.api.atHomeServerResults += atHome("hash-2", full = listOf("b1.png", "b2.png"))
        fetcher.failuresByUrl[fullUrl("hash-1", "a1.png")] = MangaDexException.Network(null)
        fetcher.allow(9)

        h.repository.enqueue(mangaId, listOf(c1, c2))
        runCurrent()

        assertEquals("FAILED", assertNotNull(h.row(c1)).state)
        assertNull(h.row(c1)?.pageFiles)
        assertEquals("COMPLETED", assertNotNull(h.row(c2)).state, "the failed chapter held up the next one")
        assertEquals(listOf("b1.png", "b2.png"), h.pageFiles(c2))
        assertEquals(listOf(c1, c2), h.api.atHomeServerCalls, "the worker did not move on to the second chapter")
        assertTrue(h.store.file(PageKey.downloaded(c2, "b1.png")) != null)
        assertFalse(h.repository.isDownloaded(c1))
        assertTrue(h.repository.isDownloaded(c2))
    }

    @Test fun an_escaping_failure_parks_the_running_row_as_paused_and_the_worker_recovers() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png", "p3.png"))
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png", "p3.png"))

        // The worker takes the chapter, stores the first window, and then a failure it does not catch escapes
        // the loop body while the row is DOWNLOADING. The clock is the injection point: the enqueue reads it
        // once, startDownload reads it next, and the first window's progress write reads it third, so failing
        // that third read leaves the row running with the worker's pass already dead. A database or file
        // failure at the same point behaves the same.
        val enqueueRead = nowCalls + 1
        nowFailsOnCall = enqueueRead + 2
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        val parked = assertNotNull(h.row(c1))
        assertEquals("PAUSED", parked.state, "an escaping failure left the row DOWNLOADING with no worker behind it")
        assertEquals(0L, parked.pagesDone)
        assertEquals(3L, parked.pagesTotal)
        assertNull(parked.pageFiles)
        assertFalse(h.repository.isDownloaded(c1))
        // The first window was stored before the failure, so the resume below must not fetch it again.
        assertEquals(3, fetcher.calls.size)

        // The worker is still alive: no restart, no new instance, only a resume.
        h.repository.resume(c1)
        runCurrent()

        val completed = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", completed.state)
        assertEquals(listOf("p1.png", "p2.png", "p3.png"), h.pageFiles(c1))
        assertEquals(3, fetcher.calls.size, "a page stored before the failure was fetched again")
        assertTrue(h.repository.isDownloaded(c1))
    }

    @Test fun cancel_deletes_a_completed_download() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()
        assertEquals("COMPLETED", assertNotNull(h.row(c1)).state)

        h.repository.cancel(c1)

        assertNull(h.row(c1))
        assertNull(h.store.file(PageKey.downloaded(c1, "p1.png")))
        assertNull(h.store.file(PageKey.downloaded(c1, "p2.png")))
        assertNull(h.fileSystem.metadataOrNull(root / "downloaded" / "c1"))
        assertFalse(h.repository.isDownloaded(c1))
        assertEquals(2, fetcher.calls.size)
    }

    @Test fun a_failed_page_marks_the_chapter_failed_and_resume_retries_it() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        val files = listOf("p1.png", "p2.png", "p3.png", "p4.png", "p5.png")
        h.api.atHomeServerResults += atHome("abc123", full = files)
        fetcher.failuresByUrl[fullUrl("abc123", "p2.png")] = MangaDexException.Network(null)
        fetcher.allow(3)

        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        val failed = assertNotNull(h.row(c1))
        assertEquals("FAILED", failed.state)
        assertEquals(5L, failed.pagesTotal)
        assertEquals(0L, failed.pagesDone)
        assertNull(failed.pageFiles)
        assertEquals(3, fetcher.calls.size)
        assertNotNull(h.store.file(PageKey.downloaded(c1, "p1.png")))
        assertNotNull(h.store.file(PageKey.downloaded(c1, "p3.png")))
        assertNull(h.store.file(PageKey.downloaded(c1, "p2.png")))
        assertFalse(h.repository.isDownloaded(c1))
        assertEquals(listOf(Download(c1, mangaId, DownloadState.FAILED, 0, 5)), h.repository.downloads().first())

        h.api.atHomeServerResults += atHome("abc123", full = files)
        h.repository.resume(c1)
        assertEquals("QUEUED", assertNotNull(h.row(c1)).state)
        fetcher.allow(9)
        runCurrent()

        val completed = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", completed.state)
        assertEquals(5L, completed.pagesDone)
        assertEquals(files, h.pageFiles(c1))
        assertEquals(2, fetcher.calls.count { it == fullUrl("abc123", "p2.png") }, "the failed page was not retried")
        assertEquals(1, fetcher.calls.count { it == fullUrl("abc123", "p1.png") }, "a stored page was fetched twice")
        files.forEach { file -> assertNotNull(h.store.file(PageKey.downloaded(c1, file))) }
        assertTrue(h.repository.isDownloaded(c1))
        assertEquals(2, h.api.atHomeServerCalls.size)
    }

    @Test fun downloads_left_running_by_a_killed_app_show_as_paused_on_start() = runTest {
        val db = testDb()
        db.downloadQueries.upsertDownload(
            chapterId = "c1",
            mangaId = "m1",
            state = "DOWNLOADING",
            pagesTotal = 5L,
            pagesDone = 2L,
            pageFiles = null,
            updatedAt = time,
        )

        val h = harness(db = db)
        // The start-up sweep runs on the repository's scope, so let it run before reading the row.
        runCurrent()

        assertEquals(
            listOf(Download(c1, mangaId, DownloadState.PAUSED, 2, 5)),
            h.repository.downloads().first(),
        )
        assertEquals("PAUSED", assertNotNull(h.row(c1)).state)
        assertNull(h.row(c1)?.pageFiles)
        assertTrue(h.api.atHomeServerCalls.isEmpty())
    }

    @Test fun downloads_take_page_urls_from_the_api() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome(
            "hash-9",
            full = listOf("f1.png", "f2.png"),
            saver = listOf("s1.png", "s2.png"),
            baseUrl = "https://uploads2.example",
        )

        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        assertEquals(listOf(c1), h.api.atHomeServerCalls)
        assertEquals(
            listOf(
                "https://uploads2.example/data/hash-9/f1.png",
                "https://uploads2.example/data/hash-9/f2.png",
            ),
            fetcher.calls,
        )
        assertEquals(listOf("f1.png", "f2.png"), h.pageFiles(c1))
        assertNull(h.store.file(PageKey.downloaded(c1, "s1.png")))
    }

    @Test fun progress_updates_keep_the_stored_page_files() = runTest {
        val h = harness()
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png", "p3.png"))
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()
        val stored = assertNotNull(h.row(c1)?.pageFiles)

        time = 2_000L
        h.db.downloadQueries.updateDownloadProgress(
            state = "COMPLETED",
            pagesDone = 1L,
            updatedAt = time,
            chapterId = "c1",
        )

        val row = assertNotNull(h.row(c1))
        assertEquals(stored, row.pageFiles)
        assertEquals("COMPLETED", row.state)
        assertEquals(1L, row.pagesDone)
        assertEquals(3L, row.pagesTotal)
        assertEquals(2_000L, row.updatedAt)
        assertEquals(listOf("p1.png", "p2.png", "p3.png"), h.pageFiles(c1))
        assertEquals(listOf(Download(c1, mangaId, DownloadState.COMPLETED, 1, 3)), h.repository.downloads().first())
    }

    @Test fun record_download_progress_keeps_the_stored_page_files() = runTest {
        // The statement the worker issues each window, on a row it would still write to (DOWNLOADING) that
        // carries page file names: it must leave them alone, name only pagesDone and updatedAt.
        val h = harness()
        val stored = """["p1.png","p2.png","p3.png"]"""
        h.insertRow(c1, "DOWNLOADING", pagesTotal = 3, pagesDone = 0, pageFiles = stored)

        time = 2_000L
        h.db.downloadQueries.recordDownloadProgress(pagesDone = 2L, updatedAt = time, chapterId = "c1")

        val row = assertNotNull(h.row(c1))
        assertEquals(stored, row.pageFiles, "the worker's progress write destroyed the page file names")
        assertEquals("DOWNLOADING", row.state)
        assertEquals(2L, row.pagesDone)
        assertEquals(3L, row.pagesTotal)
        assertEquals(2_000L, row.updatedAt)
    }

    @Test fun enqueue_does_not_reset_a_completed_chapter() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()
        val completed = assertNotNull(h.row(c1))
        assertEquals(2, fetcher.calls.size)

        time = 5_000L
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", row.state)
        assertEquals(completed.pageFiles, row.pageFiles)
        assertEquals(completed.pagesDone, row.pagesDone)
        assertEquals(completed.updatedAt, row.updatedAt)
        assertEquals(1, h.api.atHomeServerCalls.size)
        assertEquals(2, fetcher.calls.size)
    }

    @Test fun enqueue_does_not_reset_a_paused_chapter() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = (1..9).map { "p$it.png" })
        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(3)
        runCurrent()
        h.repository.pause(c1)
        fetcher.allow(3)
        runCurrent()

        time = 5_000L
        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(9)
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("PAUSED", row.state)
        assertEquals(3L, row.pagesDone)
        assertEquals(9L, row.pagesTotal)
        assertEquals(1_000L, row.updatedAt)
        assertEquals(1, h.api.atHomeServerCalls.size)
        assertEquals(6, fetcher.calls.size)
        assertEquals(listOf(Download(c1, mangaId, DownloadState.PAUSED, 3, 9)), h.repository.downloads().first())
    }

    @Test fun pause_leaves_a_completed_chapter_completed() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()
        val completed = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", completed.state)

        h.repository.pause(c1)
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", row.state, "pausing a finished download made it stop opening offline")
        assertEquals(completed.pageFiles, row.pageFiles)
        assertEquals(completed.pagesDone, row.pagesDone)
        assertEquals(completed.updatedAt, row.updatedAt)
        assertEquals(listOf("p1.png", "p2.png"), h.pageFiles(c1))
        assertTrue(h.repository.isDownloaded(c1))
        assertEquals(listOf(Download(c1, mangaId, DownloadState.COMPLETED, 2, 2)), h.repository.downloads().first())
    }

    @Test fun resume_leaves_a_completed_chapter_completed() = runTest {
        val fetcher = FakeImageFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()
        val completed = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", completed.state)
        assertEquals(2, fetcher.calls.size)
        assertEquals(1, h.api.atHomeServerCalls.size)

        h.repository.resume(c1)
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", row.state, "resuming a finished download queued it again")
        assertEquals(completed.pageFiles, row.pageFiles)
        assertEquals(completed.pagesDone, row.pagesDone)
        assertEquals(completed.updatedAt, row.updatedAt)
        assertEquals(1, h.api.atHomeServerCalls.size, "resuming a finished download asked the API again")
        assertEquals(2, fetcher.calls.size, "resuming a finished download fetched a page again")
        assertTrue(h.repository.isDownloaded(c1))
    }

    @Test fun enqueue_queues_only_the_chapters_without_a_row() = runTest {
        val h = harness()
        h.insertRow(c1, "COMPLETED", pagesTotal = 2, pagesDone = 2, pageFiles = """["p1.png","p2.png"]""")

        h.repository.enqueue(mangaId, listOf(c1, c2))

        val kept = assertNotNull(h.row(c1))
        assertEquals("COMPLETED", kept.state)
        assertEquals(2L, kept.pagesDone)
        assertEquals("""["p1.png","p2.png"]""", kept.pageFiles)
        val queued = assertNotNull(h.row(c2))
        assertEquals("QUEUED", queued.state)
        assertEquals(0L, queued.pagesTotal)
        assertEquals(0L, queued.pagesDone)
        assertNull(queued.pageFiles)
        assertEquals(mangaId.value, queued.mangaId)
        assertEquals(time, queued.updatedAt)

        runCurrent()

        assertEquals(listOf(c2), h.api.atHomeServerCalls, "a chapter that already had a row was downloaded again")
        assertEquals("COMPLETED", assertNotNull(h.row(c1)).state)
        assertEquals(2L, assertNotNull(h.row(c1)).pagesDone)
    }

    @Test fun pause_twice_and_resume_without_a_row_are_harmless() = runTest {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = (1..9).map { "p$it.png" })
        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(3)
        runCurrent()

        h.repository.pause(c1)
        h.repository.pause(c1)
        val ghost = ChapterId("ghost")
        h.repository.pause(ghost)
        h.repository.resume(ghost)
        fetcher.allow(9)
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("PAUSED", row.state)
        assertEquals(3L, row.pagesDone)
        assertEquals(6, fetcher.calls.size)
        assertEquals(1, h.api.atHomeServerCalls.size)
        assertEquals(listOf(Download(c1, mangaId, DownloadState.PAUSED, 3, 9)), h.repository.downloads().first())
        assertNull(h.row(ghost))
    }

    @Test fun a_failed_page_server_marks_the_chapter_failed_and_the_worker_moves_on() = runTest {
        val h = harness()
        h.api.failure = MangaDexException.Network(null)

        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        val failed = assertNotNull(h.row(c1))
        assertEquals("FAILED", failed.state)
        assertEquals(0L, failed.pagesTotal)
        assertEquals(0L, failed.pagesDone)
        assertNull(failed.pageFiles)
        assertEquals(listOf(c1), h.api.atHomeServerCalls)

        h.api.failure = null
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png"))
        h.repository.resume(c1)
        runCurrent()

        assertEquals("COMPLETED", assertNotNull(h.row(c1)).state)
        assertEquals(listOf("p1.png"), h.pageFiles(c1))
        assertEquals(2, h.api.atHomeServerCalls.size)
    }

    @Test fun downloads_emit_again_after_a_write() = runTest(timeout = 10.seconds) {
        val fetcher = GatedFetcher()
        val h = harness(fetcher = fetcher)
        h.api.atHomeServerResults += atHome("abc123", full = listOf("p1.png", "p2.png"))
        val emissions = Channel<List<Download>>(Channel.UNLIMITED)
        backgroundScope.launch { h.repository.downloads().collect { emissions.send(it) } }

        assertEquals(emptyList(), emissions.receive())
        h.repository.enqueue(mangaId, listOf(c1))
        fetcher.allow(9)

        val seen = mutableListOf<List<DownloadState>>()
        // runTest's own timeout bounds this wait in real time: a downloads() that stopped re-emitting fails
        // the test in ten seconds instead of hanging the suite. A virtual-clock withTimeout would fire before
        // the query that Dispatchers.Default runs off the test dispatcher has delivered its row.
        while (true) {
            val emission = emissions.receive()
            seen += emission.map { it.state }
            if (emission.singleOrNull()?.state == DownloadState.COMPLETED) break
        }

        assertTrue(seen.size >= 2, "downloads() did not re-emit after the queue and progress writes: $seen")
        assertEquals(listOf(DownloadState.COMPLETED), seen.last())
        assertEquals(listOf(2), h.repository.downloads().first().map { it.pagesDone })
    }

    @Test fun a_chapter_with_no_pages_is_marked_failed() = runTest {
        val h = harness()
        h.api.atHomeServerResults += atHome("abc123", full = emptyList())

        h.repository.enqueue(mangaId, listOf(c1))
        runCurrent()

        val row = assertNotNull(h.row(c1))
        assertEquals("FAILED", row.state)
        assertEquals(0L, row.pagesTotal)
        assertEquals(0L, row.pagesDone)
        assertNull(row.pageFiles)
        assertFalse(h.repository.isDownloaded(c1))
    }

    @Test fun is_downloaded_is_true_only_for_a_completed_chapter() = runTest {
        val db = testDb()
        db.downloadQueries.upsertDownload("c1", "m1", "PAUSED", 3L, 1L, null, time)
        db.downloadQueries.upsertDownload("c2", "m1", "COMPLETED", 2L, 2L, """["p1.png","p2.png"]""", time)
        val h = harness(db = db)

        assertFalse(h.repository.isDownloaded(c1))
        assertTrue(h.repository.isDownloaded(c2))
        assertFalse(h.repository.isDownloaded(ChapterId("c3")))
    }

    @Test fun an_unknown_state_in_a_row_reads_as_failed() = runTest {
        val db = testDb()
        db.downloadQueries.upsertDownload("c1", "m1", "BOGUS", 3L, 1L, null, time)
        val h = harness(db = db)

        assertEquals(listOf(Download(c1, mangaId, DownloadState.FAILED, 1, 3)), h.repository.downloads().first())
    }
}

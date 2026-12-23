package app.bacalah.core.download

import app.bacalah.core.db.BacalahDb
import app.bacalah.core.db.Download as DownloadRow
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexJson
import app.bacalah.core.reader.ImageDownloader
import app.bacalah.core.reader.PageKey
import app.bacalah.core.reader.PageStore
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** What a queued chapter is doing. The names are what the `download.state` column stores. */
enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED }

/** One chapter of the downloads screen: where it is and how far it got. */
data class Download(
    val chapterId: ChapterId,
    val mangaId: MangaId,
    val state: DownloadState,
    val pagesDone: Int,
    val pagesTotal: Int,
)

/**
 * Downloads chapters for offline reading, and keeps the download queue in the `download` table.
 *
 * One worker loop runs in [scope] for the whole life of the repository. Its first step, before it waits
 * for work, marks every row left `DOWNLOADING` by an earlier run as `PAUSED` (a killed app cannot still be
 * downloading); this sweep runs inside the worker's coroutine rather than on the thread that constructs
 * the repository, so the constructor does no disk work. Then it takes the oldest `QUEUED` chapter and works on it alone: it asks the API for the page list, stores
 * the full-quality pages three at a time through [downloader] (which writes into [downloadStore] under
 * `PageKey.downloaded`), and writes progress after each window with a plain `UPDATE` that leaves `pageFiles`
 * alone. Between windows it re-reads the row, so a [pause] or a [cancel] takes effect inside a chapter. A
 * page already stored is not fetched again, so a [resume] picks a paused chapter up at its first missing
 * page. The page file names are written once, by `completeDownload`, when the last page is stored and the
 * chapter becomes `COMPLETED`.
 *
 * A failure of the page server or of a page fetch marks the chapter `FAILED` and the loop moves on to the
 * next queued chapter; nothing but cancellation stops the loop. A failure that escapes the loop body pauses
 * whatever row was left `DOWNLOADING`, so no row stays running with no worker behind it. [cancel] deletes the
 * chapter's row and then its pages through [PageStore.removeAll], which is also how a finished download is
 * deleted; the row goes even when a page cannot be deleted. [now] is read for every timestamp written, so
 * tests can control the clock.
 *
 * **One repository instance exists per process.** The worker is the only downloader: the start-up sweep would
 * pause the live download of a second instance, and two workers would take the same rows and fetch the same
 * pages twice. [scope] should run on `Dispatchers.Default` (or another background dispatcher, never `Main`),
 * because the worker performs SQLite writes and page file work between the suspending steps.
 */
class DownloadRepository(
    private val api: MangaDexApi,
    private val downloader: ImageDownloader,
    private val downloadStore: PageStore,
    private val db: BacalahDb,
    private val scope: CoroutineScope,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /** One pending wake is enough: the loop drains the whole queue every time it wakes. */
    private val wakes = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            // The start-up sweep runs here, on [scope], not on the thread that constructs the repository.
            // It completes before the loop takes any work, so rows left DOWNLOADING by a previous run are
            // PAUSED before the worker picks any row.
            db.downloadQueries.markDownloadingAsPaused()
            // Queued chapters from an earlier run are picked up even when nothing enqueues this time.
            wakes.trySend(Unit)
            for (wake in wakes) {
                try {
                    drainQueue()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A database failure must not end the worker; the next wake tries the queue again. This
                    // worker is the only downloader and is not downloading at this moment, so any row still
                    // DOWNLOADING was abandoned by the pass that just failed: park it as PAUSED, or
                    // selectNextQueued would skip it until the next app start.
                    try {
                        db.downloadQueries.markDownloadingAsPaused()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The row stays DOWNLOADING and the next app start sweeps it; nothing else to do here.
                    }
                }
            }
        }
    }

    /** Every download row, oldest change first, re-emitted after every write to the table. */
    fun downloads(): Flow<List<Download>> =
        db.downloadQueries.selectDownloads()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toDownload() } }

    /**
     * Queues each of [chapterIds] for download under [mangaId]. A chapter that already has a row keeps it as
     * it is, so enqueuing a queued, running, paused, completed or failed chapter never resets its state,
     * progress or page file names. Then wakes the worker.
     */
    suspend fun enqueue(mangaId: MangaId, chapterIds: List<ChapterId>) {
        val timestamp = now()
        db.transaction {
            for (chapterId in chapterIds) {
                db.downloadQueries.insertDownloadIfAbsent(
                    chapterId = chapterId.value,
                    mangaId = mangaId.value,
                    state = DownloadState.QUEUED.name,
                    pagesTotal = 0L,
                    pagesDone = 0L,
                    pageFiles = null,
                    updatedAt = timestamp,
                )
            }
        }
        wakes.trySend(Unit)
    }

    /**
     * Stops a `QUEUED`, `DOWNLOADING` or `FAILED` chapter after the window in progress; the pages already
     * stored stay for [resume]. A `COMPLETED` chapter is left `COMPLETED` with its page file names, so it
     * keeps opening offline.
     */
    suspend fun pause(chapterId: ChapterId) {
        db.downloadQueries.pauseDownload(chapterId.value)
    }

    /**
     * Queues a `QUEUED`, `PAUSED` or `FAILED` chapter again and wakes the worker, which skips the pages
     * already stored. A `COMPLETED` chapter is left alone: it is not queued and its pages are not fetched
     * again.
     */
    suspend fun resume(chapterId: ChapterId) {
        db.downloadQueries.resumeDownload(chapterId.value)
        wakes.trySend(Unit)
    }

    /**
     * Deletes the chapter's row and then its stored pages, whether the download finished, paused or failed.
     * The worker re-reads the row between windows, so a deleted row is enough to stop it. The row goes first:
     * when a page file cannot be deleted (a locked file on Windows) the download is still gone from the list,
     * and the deletion error propagates so the caller can call [cancel] again to retry the page cleanup.
     */
    suspend fun cancel(chapterId: ChapterId) {
        db.downloadQueries.deleteDownload(chapterId.value)
        downloadStore.removeAll(PageKey.downloadedChapter(chapterId))
    }

    /** True only when [chapterId] has a row whose state is [DownloadState.COMPLETED]. */
    suspend fun isDownloaded(chapterId: ChapterId): Boolean =
        db.downloadQueries.selectDownload(chapterId.value).executeAsOneOrNull()?.state == COMPLETED

    /** Works the queued chapters one at a time until the queue is empty. */
    private suspend fun drainQueue() {
        while (true) {
            val next = db.downloadQueries.selectNextQueued().executeAsOneOrNull() ?: return
            downloadChapter(next.chapterId)
        }
    }

    /**
     * Works on one chapter until it is finished, paused, failed or cancelled. A finished chapter is left
     * `COMPLETED` with its page file names; a paused one `PAUSED` with its stored pages kept; a failed one
     * `FAILED` with its `pageFiles` still null; a cancelled one has no row and no pages. Any of those
     * returns to the queue, which then moves on to the next queued chapter.
     */
    private suspend fun downloadChapter(chapterId: String) {
        val server = try {
            api.atHomeServer(ChapterId(chapterId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The row is still QUEUED here, and a cancelled chapter has no row left, so nothing is resurrected.
            db.downloadQueries.failDownload(chapterId)
            return
        }
        val files = server.fullQuality
        if (files.isEmpty()) {
            // A chapter with no pages cannot be read offline, so it is a failure rather than a finished download.
            db.downloadQueries.failDownload(chapterId)
            return
        }
        db.downloadQueries.startDownload(
            pagesTotal = files.size.toLong(),
            updatedAt = now(),
            chapterId = chapterId,
        )
        // A pause that landed while the page list was being fetched leaves the row PAUSED: stop here.
        if (!keepDownloading(chapterId)) return
        for (window in files.chunked(WINDOW)) {
            if (!keepDownloading(chapterId)) return
            val failures = coroutineScope {
                window.map { file ->
                    async {
                        try {
                            downloader.page(
                                pageUrl(server, file),
                                PageKey.downloaded(ChapterId(chapterId), file),
                            )
                            null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (pageFailed: Exception) {
                            pageFailed
                        }
                    }
                }.awaitAll()
            }
            if (failures.any { it != null }) {
                // A pause or a cancel that landed while the window was in flight still wins: only a row that
                // is still DOWNLOADING is failed, and a cancelled chapter gets its pages cleared.
                if (!keepDownloading(chapterId)) return
                db.downloadQueries.recordDownloadFailed(chapterId)
                return
            }
            // Re-read the row: a pause or a cancel stops the chapter here, between windows.
            if (!keepDownloading(chapterId)) return
            db.downloadQueries.recordDownloadProgress(
                pagesDone = files.count { isStored(chapterId, it) }.toLong(),
                updatedAt = now(),
                chapterId = chapterId,
            )
        }
        if (!keepDownloading(chapterId)) return
        db.downloadQueries.completeDownload(
            pageFiles = MangaDexJson.encodeToString(ListSerializer(String.serializer()), files),
            updatedAt = now(),
            chapterId = chapterId,
        )
    }

    /**
     * True while the chapter's row is still `DOWNLOADING`. When the row is gone the chapter was cancelled, and
     * a window that was already in flight may have written a page after [cancel] cleared the directory; those
     * pages are cleared again here, so a cancelled chapter never leaves pages behind.
     */
    private suspend fun keepDownloading(chapterId: String): Boolean {
        when (db.downloadQueries.selectDownload(chapterId).executeAsOneOrNull()?.state) {
            DOWNLOADING -> return true
            null -> downloadStore.removeAll(PageKey.downloadedChapter(ChapterId(chapterId)))
        }
        return false
    }

    private suspend fun isStored(chapterId: String, file: String): Boolean =
        downloadStore.file(PageKey.downloaded(ChapterId(chapterId), file)) != null

    /** Downloads always take full-quality pages, whatever the data-saver setting says for online reading. */
    private fun pageUrl(server: AtHomeServer, file: String): String =
        "${server.baseUrl}/$DATA_SEGMENT/${server.hash}/$file"

    private fun DownloadRow.toDownload(): Download = Download(
        chapterId = ChapterId(chapterId),
        mangaId = MangaId(mangaId),
        state = DownloadState.entries.firstOrNull { it.name == state } ?: DownloadState.FAILED,
        pagesDone = pagesDone.toInt(),
        pagesTotal = pagesTotal.toInt(),
    )

    private companion object {
        const val WINDOW = 3
        const val DATA_SEGMENT = "data"
        const val DOWNLOADING = "DOWNLOADING"
        const val COMPLETED = "COMPLETED"
    }
}

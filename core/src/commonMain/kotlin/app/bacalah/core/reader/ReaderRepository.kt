package app.bacalah.core.reader

import app.bacalah.core.data.ChapterMerger
import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.data.ReadingProgress
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.data.toChapter
import app.bacalah.core.db.BacalahDb
import app.bacalah.core.db.Download
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.MangaId
import app.bacalah.core.network.AtHomeServer
import app.bacalah.core.network.MangaDexApi
import app.bacalah.core.network.MangaDexException
import app.bacalah.core.network.MangaDexJson
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okio.Path

/**
 * One page of a chapter: where it comes from and where it is cached.
 * [url] is empty for a page of a finished download, which is read from the download store.
 */
data class PageSource(val url: String, val key: PageKey)

/** A chapter ready to be read: its [chapter] row and the ordered [pages] of the chapter. */
data class LoadedChapter(val chapter: Chapter, val pages: List<PageSource>)

/**
 * Opens chapters for the reader: builds the page list, serves one page, and keeps progress and history.
 *
 * [downloader] holds the online store, so a page with a URL is downloaded into it; a page of a finished
 * download has no URL and is read straight from [downloadStore]. [onlineStore] is that same store: this
 * class never reads it, the downloader owns every online-cache access and trims it after each write, so
 * it is held here only as the one store reference callers share. [prefetchNextChapter] loads the next
 * chapter with `recordHistory = false`, so only a chapter the reader actually opens moves the
 * continue-reading shelf.
 *
 * [now] is read for every timestamp written, so tests can control the clock.
 */
class ReaderRepository(
    private val api: MangaDexApi,
    private val downloader: ImageDownloader,
    private val onlineStore: PageStore,
    private val downloadStore: PageStore,
    private val db: BacalahDb,
    private val settings: SettingsRepository,
    private val progress: ProgressRepository,
    private val history: HistoryRepository,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /**
     * Loads [chapterId] for reading.
     *
     * A chapter whose download is finished and whose every page file is in [downloadStore] is served from
     * there, without a network call; its [LoadedChapter.chapter] is the stored chapter, or a bare one built
     * from the download row when only that row is left. Every other chapter comes from the API: the stored
     * chapter when there is one, the page server for its file names, and `{baseUrl}/data/{hash}/{file}` or,
     * with data saver on, `{baseUrl}/data-saver/{hash}/{file}`.
     *
     * The chapter is recorded as the continue-reading chapter at page 0 unless [recordHistory] is false,
     * whether it was read from the download store or from the API: history is a local write, so a
     * downloaded chapter moves the shelf exactly like an online one.
     */
    suspend fun load(
        mangaId: MangaId,
        chapterId: ChapterId,
        recordHistory: Boolean = true,
    ): LoadedChapter {
        val loaded = downloadedChapter(chapterId) ?: onlineChapter(chapterId)
        if (recordHistory) history.record(mangaId, chapterId, 0)
        return loaded
    }

    /**
     * The path of page [index], downloading it when it is not stored yet.
     * A downloaded page is served from [downloadStore] and never touches the network.
     * When an online page fails with an expired at-home URL status (HTTP 403, 404 or 410), asks the page server
     * once more for a fresh URL with the same quality (`data-saver` vs `data`) and retries that page once.
     */
    suspend fun page(chapter: LoadedChapter, index: Int): Path {
        val source = chapter.pages[index]
        if (source.url.isEmpty()) return storedDownloadedPage(source.key)
        return try {
            downloader.page(source.url, source.key)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: MangaDexException) {
            if (!failure.isExpiredPageUrlError()) throw failure
            val retryUrl = refreshedPageUrl(chapter.chapter.id, source.url) ?: throw failure
            downloader.page(retryUrl, source.key)
        }
    }

    /** The string form of [page], for APIs (such as image loaders) that take a string path or URL. */
    suspend fun pagePath(loaded: LoadedChapter, index: Int): String = page(loaded, index).toString()

    /** Saves [index] as the page read of the chapter, completed when it is the chapter's last page. */
    suspend fun recordProgress(chapter: LoadedChapter, index: Int) {
        val loaded = chapter.chapter
        progress.save(
            ReadingProgress(
                chapterId = loaded.id,
                mangaId = loaded.mangaId,
                page = index,
                completed = index == chapter.pages.lastIndex,
                updatedAt = Instant.fromEpochMilliseconds(now()),
            ),
        )
        history.record(loaded.mangaId, loaded.id, index)
    }

    /**
     * The chapter reading should open after [chapterId]: the chapter [ChapterMerger.pick] chooses using the
     * preferred groups, skipping any later rows whose pick is null (external-only or unavailable chapters).
     * Null when [chapterId] is not found in [chapters] or no subsequent row has a readable chapter. [chapters]
     * are the merged rows of the manga the caller already holds; the manga id is not needed to pick the next one.
     */
    suspend fun nextChapterId(
        chapterId: ChapterId,
        chapters: List<ChapterRow>,
    ): ChapterId? {
        val index = chapters.indexOfFirst { row -> row.chapters.any { it.id == chapterId } }
        if (index < 0) return null
        val preferred = settings.preferredGroups.first()
        return chapters.drop(index + 1).firstNotNullOfOrNull { row ->
            ChapterMerger.pick(row, preferred)?.id
        }
    }

    /**
     * Loads the pages of [next] and starts downloading its first pages, so they are already stored when the
     * reader gets there. The load does not record history, and a page that fails to prefetch is simply
     * downloaded again when it is opened.
     */
    suspend fun prefetchNextChapter(mangaId: MangaId, next: ChapterId) {
        val loaded = load(mangaId, next, recordHistory = false)
        for (source in loaded.pages.take(PREFETCH_PAGES)) {
            // A downloaded page has no URL: its file is already local, so there is nothing to prefetch.
            if (source.url.isEmpty()) continue
            downloader.prefetch(source.url, source.key)
        }
    }

    private suspend fun onlineChapter(chapterId: ChapterId): LoadedChapter {
        val chapter = storedChapter(chapterId)
            ?: api.chapter(chapterId)
            ?: throw MangaDexException.Unexpected("chapter not found: ${chapterId.value}", null)
        val server = api.atHomeServer(chapterId)
        return LoadedChapter(chapter, onlinePages(chapterId, server, dataSaver = settings.dataSaver.first()))
    }

    private suspend fun storedChapter(chapterId: ChapterId): Chapter? =
        withContext(Dispatchers.Default) {
            db.chapterQueries.selectChapterById(chapterId.value).executeAsOneOrNull()?.toChapter()
        }

    private suspend fun storedDownloadedPage(key: PageKey): Path =
        downloadStore.file(key)
            ?: throw MangaDexException.Unexpected("downloaded page not found: ${key.value}", null)

    private fun MangaDexException.isExpiredPageUrlError(): Boolean =
        this is MangaDexException.NotFound || (this is MangaDexException.Client && (status == 403 || status == 404 || status == 410))

    /**
     * Rebuilds an online page URL from a freshly fetched at-home server, keeping the quality segment and file
     * name from [failedUrl]. Null when the server lookup fails (the caller rethrows the original page failure).
     */
    private suspend fun refreshedPageUrl(chapterId: ChapterId, failedUrl: String): String? {
        val dataSaver = failedUrl.contains("/$DATA_SAVER_SEGMENT/")
        val segment = if (dataSaver) DATA_SAVER_SEGMENT else DATA_SEGMENT
        val fileName = failedUrl.substringBefore('?').substringAfterLast('/')
        if (fileName.isEmpty() || fileName == failedUrl) return null
        return try {
            val server = api.atHomeServer(chapterId)
            "${server.baseUrl}/$segment/${server.hash}/$fileName"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * The chapter of a finished download whose every page file is still in [downloadStore], or null when
     * there is no such download, its page list is missing, unreadable or empty, or a page file is gone.
     *
     * The chapter row comes from the chapter table; a download also outlives a chapter that was refreshed
     * away, so a bare chapter is built from the download row when the row is all that is left.
     */
    private suspend fun downloadedChapter(chapterId: ChapterId): LoadedChapter? {
        val row = withContext(Dispatchers.Default) {
            db.downloadQueries.selectDownload(chapterId.value).executeAsOneOrNull()
        } ?: return null
        if (row.state != COMPLETED_STATE) return null
        val names = row.pageFiles?.let(::decodePageFiles) ?: return null
        if (names.isEmpty()) return null
        val pages = names.map { name ->
            PageSource(url = "", key = PageKey.downloaded(chapterId, name))
        }
        if (pages.any { downloadStore.file(it.key) == null }) return null
        return LoadedChapter(storedChapter(chapterId) ?: chapterOfDownload(row), pages)
    }

    private fun chapterOfDownload(row: Download): Chapter = Chapter(
        id = ChapterId(row.chapterId),
        mangaId = MangaId(row.mangaId),
        volume = null,
        number = null,
        title = null,
        language = "",
        pages = row.pagesTotal.toInt(),
        publishAt = Instant.fromEpochMilliseconds(row.updatedAt),
        externalUrl = null,
        unavailable = false,
        groups = emptyList(),
    )

    private fun onlinePages(chapterId: ChapterId, server: AtHomeServer, dataSaver: Boolean): List<PageSource> {
        val files = if (dataSaver) server.dataSaver else server.fullQuality
        val segment = if (dataSaver) DATA_SAVER_SEGMENT else DATA_SEGMENT
        return files.map { file ->
            PageSource(
                url = "${server.baseUrl}/$segment/${server.hash}/$file",
                key = PageKey.online(chapterId, file, dataSaver = dataSaver),
            )
        }
    }

    /** A `pageFiles` value that is not a JSON array of strings is treated as no page list at all. */
    private fun decodePageFiles(json: String): List<String>? = try {
        MangaDexJson.decodeFromString(ListSerializer(String.serializer()), json)
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val COMPLETED_STATE = "COMPLETED"
        const val DATA_SEGMENT = "data"
        const val DATA_SAVER_SEGMENT = "data-saver"
        const val PREFETCH_PAGES = 3
    }
}

package app.bacalah.core

import app.bacalah.core.data.ChapterMerger
import app.bacalah.core.data.PreferredGroup
import app.bacalah.core.data.SearchFilters
import app.bacalah.core.download.DownloadState
import app.bacalah.core.format.Labels
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.ReadingStatus
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.reader.LoadedChapter
import app.bacalah.core.reader.ReaderRepository
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Receives each value a Kotlin flow emits; Task 18 feeds it typed `IosListener`s from Swift. */
interface IosListener {
    fun onValue(value: Any?)
}

/**
 * Optional companion protocol for [IosListener]. When a Swift listener conforms to both, [watchOnMain] reports a
 * flow failure through [onError] (with the user-facing [Labels.errorMessage] text) before the collection stops.
 * Kept separate from [IosListener] so existing [IosListener] conformances never break.
 */
interface IosErrorListener {
    fun onError(message: String)
}

/** Cancels one flow subscription. */
class CancelHandle internal constructor(private val job: Job) {
    fun cancel() = job.cancel()
}

internal fun <T> watchOnMain(flow: Flow<T>, listener: IosListener): CancelHandle =
    CancelHandle(
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            try {
                flow.collect { listener.onValue(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (listener is IosErrorListener) listener.onError(Labels.errorMessage(failure))
            }
        },
    )

/**
 * Runs [block] and turns a non-cancellation failure into an [IosResult] carrying the same user-facing message the
 * apps show. Cancellation is rethrown so structured concurrency keeps working.
 */
internal suspend fun <T : Any> runCatchingIos(block: suspend () -> T): IosResult<T> = try {
    IosResult(block(), null)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    IosResult(null, Labels.errorMessage(failure))
}

/**
 * Formats shared labels for Swift. Times cross the bridge as epoch milliseconds and become
 * [kotlin.time.Instant] here before [Labels] formats them.
 */
object IosFormat {
    fun relativeTime(epochMillis: Long, nowMillis: Long): String =
        Labels.relativeTime(Instant.fromEpochMilliseconds(epochMillis), nowMillis)

    fun date(epochMillis: Long): String = Labels.date(Instant.fromEpochMilliseconds(epochMillis))

    fun chapterShort(number: String?): String = Labels.chapterShort(number)

    fun chapterHeading(volume: String?, number: String?, title: String?): String =
        Labels.chapterHeading(volume, number, title)

    fun continueProgress(chapterNumber: String?, page: Int): String =
        Labels.continueProgress(chapterNumber, page)

    fun compactCount(value: Long): String = Labels.compactCount(value)

    fun decimal(value: Double): String = Labels.decimal(value)

    fun pagesLabel(pages: Int): String = Labels.pagesLabel(pages)

    fun searchSortLabel(sortToken: String): String =
        (SearchSort.entries.firstOrNull { it.name == sortToken } ?: SearchSort.MOST_FOLLOWED).label

    fun downloadSummary(downloading: Int, paused: Int, failed: Int, saved: Int, total: Int): String =
        Labels.downloadSummary(downloading, paused, failed, saved, total)

    fun latestUpdateLine(
        chapterNumber: String?,
        chapterPublishAtMillis: Long?,
        mangaUpdatedAtMillis: Long,
        nowMillis: Long,
    ): String = Labels.latestUpdateLine(
        chapterNumber = chapterNumber,
        chapterPublishAt = chapterPublishAtMillis?.let { Instant.fromEpochMilliseconds(it) },
        mangaUpdatedAt = Instant.fromEpochMilliseconds(mangaUpdatedAtMillis),
        nowMillis = nowMillis,
    )

    fun languageName(code: String): String = Labels.languageName(code)
}

/**
 * One opened chapter for the reader screen. Built by [IosApi.openChapter] from `ReaderRepository.load`, which records
 * the chapter as the continue-reading entry.
 */
class IosReaderSession internal constructor(
    private val reader: ReaderRepository,
    private val loaded: LoadedChapter,
) {
    val chapter: IosChapter get() = loaded.chapter.toIos()

    val pageCount: Int get() = loaded.pages.size

    /** The local path of page [index], downloading it first when needed; a failure comes back as [IosResult.error]. */
    suspend fun pagePath(index: Int): IosResult<String> = try {
        IosResult(reader.pagePath(loaded, index), null)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        IosResult(null, Labels.errorMessage(failure))
    }

    /** Saves [index] as the page being read; failures are swallowed so the reader can call it on every page settle. */
    suspend fun recordProgress(index: Int) {
        try {
            reader.recordProgress(loaded, index)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Progress is best effort: a failed write is retried on the next page and never breaks reading.
        }
    }
}

/**
 * The single Swift-facing facade over [AppContainer]. Every repository is reached through it; ids cross as plain
 * strings, times as epoch milliseconds, and repository errors as [IosResult.error] messages from [Labels.errorMessage].
 */
class IosApi internal constructor(private val app: AppContainer) {
    private fun <T> watch(flow: Flow<T>, listener: IosListener): CancelHandle = watchOnMain(flow, listener)

    suspend fun popular(offset: Int): IosResult<IosPage> = runCatchingIos { app.home.popular(offset).toIos() }

    suspend fun latestUpdates(offset: Int): IosResult<IosLatestPage> =
        runCatchingIos { app.home.latestUpdates(offset).toIos() }

    fun continueReading(limit: Int, listener: IosListener): CancelHandle =
        watch(app.history.continueReading(limit).map { list -> list.map { it.toIos() } }, listener)

    suspend fun removeHistory(mangaId: String) {
        app.history.remove(MangaId(mangaId))
    }

    suspend fun search(
        query: String,
        statuses: List<String>,
        genres: List<String>,
        excludedGenreIds: List<String>,
        year: Int?,
        demographics: List<String>,
        offset: Int,
        sortToken: String = "MOST_FOLLOWED",
    ): IosResult<IosPage> = runCatchingIos {
        val filters = SearchFilters(
            status = statuses.mapNotNull(::publicationStatus),
            genres = genres,
            excludedGenres = excludedGenreIds,
            year = year,
            demographics = demographics,
            sort = SearchSort.entries.firstOrNull { it.name == sortToken } ?: SearchSort.MOST_FOLLOWED,
        )
        app.search.search(query, filters, offset).toIos()
    }

    suspend fun tags(): IosResult<List<IosTag>> = runCatchingIos { app.search.tags().map { it.toIos() } }

    suspend fun details(mangaId: String): IosResult<IosMangaDetails> =
        runCatchingIos { app.manga.details(MangaId(mangaId)).toIos() }

    /** [IosResult.value] is null when the chapter is unknown to the stores and to MangaDex. */
    suspend fun chapter(chapterId: String): IosResult<IosChapter> = try {
        val chapter = app.manga.chapter(ChapterId(chapterId))
        if (chapter != null) IosResult(chapter.toIos(), null) else IosResult(null, null)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        IosResult(null, Labels.errorMessage(failure))
    }

    /** The currently stored chapter rows for [mangaId], or an empty list when loading them fails. Reads local DB only. */
    suspend fun chapterRows(mangaId: String): List<IosChapterRow> =
        currentRows(mangaId)?.map { it.toIos() }.orEmpty()

    /** Emits the stored rows first, then the refreshed rows, as `List<IosChapterRow>`. */
    fun chapters(mangaId: String, listener: IosListener): CancelHandle =
        watch(app.manga.chapters(MangaId(mangaId)).map { rows -> rows.map { it.toIos() } }, listener)

    fun progressForManga(mangaId: String, listener: IosListener): CancelHandle =
        watch(
            app.progress.progressForManga(MangaId(mangaId)).map { list -> list.map { it.toIos() } },
            listener,
        )

    fun chapterProgress(chapterId: String, listener: IosListener): CancelHandle =
        watch(app.progress.progress(ChapterId(chapterId)).map { IosProgressState(it?.toIos()) }, listener)

    fun libraryContains(mangaId: String, listener: IosListener): CancelHandle =
        watch(app.library.contains(MangaId(mangaId)), listener)

    fun libraryEntries(listener: IosListener): CancelHandle =
        watch(app.library.entries().map { list -> list.map { it.toIos() } }, listener)

    fun downloads(listener: IosListener): CancelHandle =
        watch(app.downloads.downloads().map { list -> list.map { it.toIos() } }, listener)

    fun preferredGroups(listener: IosListener): CancelHandle =
        watch(app.settings.preferredGroupsWithNames.map { list -> list.map { it.toIos() } }, listener)

    fun readingDirection(mangaId: String, listener: IosListener): CancelHandle =
        watch(app.progress.readingDirection(MangaId(mangaId)).map { IosDirectionState(it) }, listener)

    /**
     * Emits the default reading direction as `IosDirectionState` (always non-null), matching [readingDirection] so
     * Swift can use one listener type and compare `state.direction` for both the per-series and the global value.
     */
    fun globalReadingDirection(listener: IosListener): CancelHandle =
        watch(app.settings.readingDirection.map { IosDirectionState(it) }, listener)

    fun language(listener: IosListener): CancelHandle = watch(app.settings.language, listener)

    fun showAdultContent(listener: IosListener): CancelHandle = watch(app.settings.showAdultContent, listener)

    fun dataSaver(listener: IosListener): CancelHandle = watch(app.settings.dataSaver, listener)

    fun chapterNewestFirst(listener: IosListener): CancelHandle = watch(app.settings.chapterNewestFirst, listener)

    fun contentPolicy(listener: IosListener): CancelHandle = watch(app.settings.contentPolicy, listener)

    suspend fun addToLibrary(mangaId: String) {
        val id = MangaId(mangaId)
        // Stored manga only carry a placeholder title; a row without one is completed from MangaDex first.
        val manga = app.manga.storedManga(id)?.takeIf { it.title.isNotBlank() } ?: app.manga.details(id).manga
        app.library.add(manga)
    }

    suspend fun setStatus(mangaId: String, status: ReadingStatus) {
        app.library.setStatus(MangaId(mangaId), status)
    }

    suspend fun removeFromLibrary(mangaId: String) {
        app.library.remove(MangaId(mangaId))
    }

    suspend fun setChapterRead(chapterId: String, mangaId: String, read: Boolean) {
        app.progress.setChapterRead(ChapterId(chapterId), MangaId(mangaId), read)
    }

    /**
     * Marks every chapter row's chosen version read or unread. Prefers freshly refreshed rows (with a bounded
     * timeout, falling back to stored rows) so a fresh install does not pass an empty list. Each row's readable
     * chapters are passed through [ChapterMerger.pick] with the preferred groups, which falls back to the first
     * readable version.
     */
    suspend fun setSeriesRead(mangaId: String, read: Boolean) {
        val id = MangaId(mangaId)
        val rows = freshOrStoredRows(id)
        val preferred = app.settings.preferredGroups.first()
        val chosen = rows.mapNotNull { row ->
            val readable = row.copy(chapters = row.chapters.filter { it.readable })
            ChapterMerger.pick(readable, preferred)?.id
        }.distinct()
        app.library.setChaptersRead(id, chosen, read)
    }

    suspend fun enqueueDownload(mangaId: String, chapterIds: List<String>) {
        app.downloads.enqueue(MangaId(mangaId), chapterIds.map(::ChapterId))
    }

    suspend fun pauseDownload(chapterId: String) {
        app.downloads.pause(ChapterId(chapterId))
    }

    suspend fun resumeDownload(chapterId: String) {
        app.downloads.resume(ChapterId(chapterId))
    }

    suspend fun cancelDownload(chapterId: String) {
        app.downloads.cancel(ChapterId(chapterId))
    }

    suspend fun preferGroup(id: String, name: String) {
        app.settings.preferGroup(ScanlationGroup(GroupId(id), name))
    }

    suspend fun setPreferredGroupOrder(ids: List<String>, names: List<String?>) {
        app.settings.setPreferredGroupOrder(
            ids.mapIndexed { index, id -> PreferredGroup(GroupId(id), names.getOrNull(index)) },
        )
    }

    suspend fun setReadingDirection(mangaId: String, direction: ReadingDirection) {
        app.progress.setReadingDirection(MangaId(mangaId), direction)
    }

    suspend fun setGlobalReadingDirection(direction: ReadingDirection) {
        app.settings.setReadingDirection(direction)
    }

    suspend fun setDataSaver(value: Boolean) {
        app.settings.setDataSaver(value)
    }

    suspend fun setChapterNewestFirst(value: Boolean) {
        app.settings.setChapterNewestFirst(value)
    }

    suspend fun setShowAdultContent(value: Boolean) {
        app.settings.setShowAdultContent(value)
    }

    suspend fun setLanguage(code: String) {
        app.settings.setLanguage(code)
    }

    suspend fun exportBackup(): IosResult<String> = runCatchingIos { app.backup.export() }

    suspend fun importBackup(text: String): IosResult<IosImportReport> =
        runCatchingIos { app.backup.import(text).toIos() }

    suspend fun storage(): IosStorage {
        val downloads = app.downloads.downloads().first()
        return IosStorage(
            completedDownloads = downloads.count { it.state == DownloadState.COMPLETED },
            downloadBytes = app.downloadBytes(),
            onlineBytes = app.onlineCacheBytes(),
        )
    }

    suspend fun storedManga(mangaId: String): IosManga? = app.manga.storedManga(MangaId(mangaId))?.toIos()

    /** Opens a chapter for reading; the load records it as the continue-reading entry. */
    suspend fun openChapter(mangaId: String, chapterId: String): IosResult<IosReaderSession> = runCatchingIos {
        IosReaderSession(app.reader, app.reader.load(MangaId(mangaId), ChapterId(chapterId)))
    }

    /**
     * The chapter that follows [chapterId] in reading order: the id [ReaderRepository.nextChapterId] picks from the
     * current rows, resolved to that exact chapter (no second pick). Null chapter with a null error when there is none.
     */
    suspend fun nextChapter(mangaId: String, chapterId: String): IosNextChapter = try {
        val rows = freshOrStoredRows(MangaId(mangaId))
        val nextId = app.reader.nextChapterId(ChapterId(chapterId), rows)
        val next = nextId?.let { id -> rows.firstNotNullOfOrNull { row -> row.chapters.firstOrNull { it.id == id } } }
        IosNextChapter(next?.toIos(), null)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        IosNextChapter(null, Labels.errorMessage(failure))
    }

    /** Starts loading the next chapter's first pages in the background; failures are ignored. */
    suspend fun prefetchNext(mangaId: String, chapterId: String) {
        try {
            val rows = freshOrStoredRows(MangaId(mangaId))
            val nextId = app.reader.nextChapterId(ChapterId(chapterId), rows) ?: return
            app.reader.prefetchNextChapter(MangaId(mangaId), nextId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Prefetch is an optimisation: a failed page is downloaded again when the chapter is opened.
        }
    }

    /** The current stored rows from the local database; null when reading fails. Never calls the network. */
    private suspend fun currentRows(mangaId: String): List<ChapterRow>? = try {
        app.manga.storedChapters(MangaId(mangaId))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

    /**
     * Tries a network refresh of the chapter feed first so cold-start lookups see fresh rows, and falls back to the
     * stored database rows on error or after [FRESH_ROWS_TIMEOUT_MS]. [refreshChapters] never mutates the database
     * when its network fetch fails.
     */
    private suspend fun freshOrStoredRows(mangaId: MangaId): List<ChapterRow> {
        val stored = app.manga.storedChapters(mangaId)
        val fresh = withTimeoutOrNull(FRESH_ROWS_TIMEOUT_MS) {
            try {
                app.manga.refreshChapters(mangaId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
        }
        return fresh ?: stored
    }

    private fun publicationStatus(token: String): PublicationStatus? {
        val normalized = token.trim()
        return PublicationStatus.entries.firstOrNull { it.name == normalized || it.wire == normalized.lowercase() }
    }

    private companion object {
        const val FRESH_ROWS_TIMEOUT_MS: Long = 12_000L
    }
}

package app.bacalah.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bacalah.core.data.LibraryEntry
import app.bacalah.core.data.LibraryRepository
import app.bacalah.core.data.MangaRepository
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadRepository
import app.bacalah.core.download.DownloadState
import app.bacalah.core.format.Labels
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ReadingStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadRowUi(
    val download: Download,
    val title: String,
    val coverUrl: String?,
    val chapterHeading: String,
)

data class LibraryUiState(
    val filter: ReadingStatus? = null,
    val entries: List<LibraryEntry> = emptyList(),
    val filteredEntries: List<LibraryEntry> = emptyList(),
    val downloads: List<DownloadRowUi> = emptyList(),
    val showDownloads: Boolean = false,
    val libraryLoaded: Boolean = false,
    val statusSheetMangaId: MangaId? = null,
)

/** Summary on the "Downloads" row above the grid. */
fun downloadSummary(downloads: List<Download>): String =
    Labels.downloadSummary(
        downloading = downloads.count {
            it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING
        },
        paused = downloads.count { it.state == DownloadState.PAUSED },
        failed = downloads.count { it.state == DownloadState.FAILED },
        saved = downloads.count { it.state == DownloadState.COMPLETED },
        total = downloads.size,
    )

class LibraryViewModel(
    private val library: LibraryRepository,
    private val downloads: DownloadRepository,
    private val manga: MangaRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    /** MangaId -> (title, coverUrl(256)). */
    private val mangaMetaCache = HashMap<MangaId, Pair<String, String?>>()
    private val chapterHeadingCache = HashMap<ChapterId, String>()
    private val pendingMangaIds = mutableSetOf<MangaId>()
    private val pendingChapterIds = mutableSetOf<ChapterId>()
    private var rawDownloads: List<Download> = emptyList()

    init {
        viewModelScope.launch {
            library.entries().collect { entries ->
                entries.forEach { entry ->
                    if (entry.manga.title.isNotBlank() && mangaMetaCache[entry.manga.id] == null) {
                        mangaMetaCache[entry.manga.id] = entry.manga.title to entry.manga.coverUrl(256)
                    }
                }
                rebuildDownloads()
                _state.update { s ->
                    s.copy(
                        entries = entries,
                        filteredEntries = filterEntries(entries, s.filter),
                        libraryLoaded = true,
                    )
                }
            }
        }
        viewModelScope.launch {
            downloads.downloads().collect { list ->
                rawDownloads = list
                rebuildDownloads()
                resolveDownloadMetadata(list)
            }
        }
    }

    fun setFilter(status: ReadingStatus?) {
        _state.update { it.copy(filter = status, filteredEntries = filterEntries(it.entries, status)) }
    }

    fun showDownloads(show: Boolean) {
        _state.update { it.copy(showDownloads = show) }
    }

    fun setStatus(mangaId: MangaId, status: ReadingStatus) {
        _state.update { it.copy(statusSheetMangaId = null) }
        viewModelScope.launch { library.setStatus(mangaId, status) }
    }

    fun remove(mangaId: MangaId) {
        _state.update { it.copy(statusSheetMangaId = null) }
        viewModelScope.launch { library.remove(mangaId) }
    }

    fun openStatusSheet(mangaId: MangaId) {
        _state.update { it.copy(statusSheetMangaId = mangaId) }
    }

    fun closeStatusSheet() {
        _state.update { it.copy(statusSheetMangaId = null) }
    }

    fun pause(chapterId: ChapterId) {
        viewModelScope.launch { ignoreDownloadErrors { downloads.pause(chapterId) } }
    }

    fun resume(chapterId: ChapterId) {
        viewModelScope.launch { ignoreDownloadErrors { downloads.resume(chapterId) } }
    }

    fun cancel(chapterId: ChapterId) {
        viewModelScope.launch { ignoreDownloadErrors { downloads.cancel(chapterId) } }
    }

    private fun resolveDownloadMetadata(list: List<Download>) {
        val newMangaIds = list.map { it.mangaId }.distinct()
            .filter { it !in mangaMetaCache && it !in pendingMangaIds }
        newMangaIds.forEach { mangaId ->
            pendingMangaIds += mangaId
            viewModelScope.launch {
                try {
                    val stored = try {
                        manga.storedManga(mangaId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    // Only cache when a stored row exists (even a blank title keeps its cover); a null row
                    // is left uncached so a later flow emission or reopen can resolve it once stored.
                    if (stored != null) {
                        val pair = (stored.title.takeIf { it.isNotBlank() } ?: "Unknown title") to stored.coverUrl(256)
                        synchronized(this@LibraryViewModel) { mangaMetaCache[mangaId] = pair }
                        rebuildDownloads()
                    }
                } finally {
                    synchronized(this@LibraryViewModel) { pendingMangaIds -= mangaId }
                }
            }
        }

        val newChapterIds = list.map { it.chapterId }.distinct()
            .filter { it !in chapterHeadingCache && it !in pendingChapterIds }
        newChapterIds.forEach { chapterId ->
            pendingChapterIds += chapterId
            viewModelScope.launch {
                try {
                    val heading = try {
                        manga.chapter(chapterId)?.let { ch ->
                            Labels.chapterHeading(ch.volume, ch.number, ch.title)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    // Only cache real headings; "Chapter" fallbacks stay uncached for later retry on recovery.
                    if (heading != null) {
                        synchronized(this@LibraryViewModel) { chapterHeadingCache[chapterId] = heading }
                        rebuildDownloads()
                    }
                } finally {
                    synchronized(this@LibraryViewModel) { pendingChapterIds -= chapterId }
                }
            }
        }
    }

    private fun rebuildDownloads() {
        val snapshotManga = synchronized(this) { mangaMetaCache.toMap() }
        val snapshotChapters = synchronized(this) { chapterHeadingCache.toMap() }
        val rows = rawDownloads.map { d ->
            val meta = snapshotManga[d.mangaId]
            DownloadRowUi(
                download = d,
                title = meta?.first ?: "Unknown title",
                coverUrl = meta?.second,
                chapterHeading = snapshotChapters[d.chapterId] ?: "Chapter",
            )
        }
        _state.update { it.copy(downloads = rows) }
    }

    private suspend inline fun ignoreDownloadErrors(crossinline block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Repository flows re-emit the persisted state; a failed file cleanup must not crash the UI.
        }
    }

    private companion object {
        fun filterEntries(entries: List<LibraryEntry>, filter: ReadingStatus?): List<LibraryEntry> =
            if (filter == null) entries else entries.filter { it.status == filter }
    }
}

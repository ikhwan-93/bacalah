package app.bacalah.feature.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bacalah.core.data.ChapterMerger
import app.bacalah.core.data.LibraryRepository
import app.bacalah.core.data.MangaDetails
import app.bacalah.core.data.MangaRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.data.ReadingProgress
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.download.Download
import app.bacalah.core.download.DownloadRepository
import app.bacalah.core.format.Labels
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ReadingStatus
import app.bacalah.core.model.ScanlationGroup
import app.bacalah.core.reader.ReaderRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailsUiState(
    val details: MangaDetails? = null,
    val storedManga: Manga? = null,
    val detailsLoading: Boolean = true,
    val detailsError: String? = null,
    val rows: List<ChapterRow> = emptyList(),
    val filteredRows: List<ChapterRow> = emptyList(),
    val chapterQuery: String = "",
    val chapterNewestFirst: Boolean = false,
    val chaptersUpdating: Boolean = true,
    val chaptersError: String? = null,
    val progress: Map<ChapterId, ReadingProgress> = emptyMap(),
    val downloads: Map<ChapterId, Download> = emptyMap(),
    val inLibrary: Boolean = false,
    val libraryStatus: ReadingStatus? = null,
    val preferredGroups: List<GroupId> = emptyList(),
    val globalDirection: ReadingDirection = ReadingDirection.RIGHT_TO_LEFT,
    val mangaDirection: ReadingDirection? = null,
    val statusSheetOpen: Boolean = false,
    val downloadAllSheetOpen: Boolean = false,
    val chapterSheetRow: ChapterRow? = null,
) {
    val displayManga: Manga? get() = details?.manga ?: storedManga
}

class DetailsViewModel(
    private val mangaId: MangaId,
    private val manga: MangaRepository,
    private val library: LibraryRepository,
    private val progress: ProgressRepository,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    private val reader: ReaderRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(DetailsUiState())
    val state: StateFlow<DetailsUiState> = _state.asStateFlow()

    private var detailsJob: Job? = null
    private var chaptersJob: Job? = null
    private var directionFlowEmitted = false
    private var autoDirectionChecked = false

    init {
        viewModelScope.launch {
            val stored = loadStoredManga()
            _state.update { it.copy(storedManga = stored) }
            maybeApplyAutoDirection()
        }
        loadDetails()
        observeChapters()

        viewModelScope.launch {
            progress.progressForManga(mangaId).collect { list ->
                _state.update { s -> s.copy(progress = list.associateBy { it.chapterId }) }
            }
        }
        viewModelScope.launch {
            downloads.downloads().collect { list ->
                _state.update { s -> s.copy(downloads = list.associateBy { it.chapterId }) }
            }
        }
        viewModelScope.launch {
            library.contains(mangaId).collect { contains ->
                _state.update { it.copy(inLibrary = contains) }
            }
        }
        viewModelScope.launch {
            library.entries().collect { entries ->
                val entry = entries.firstOrNull { it.manga.id == mangaId }
                _state.update { it.copy(libraryStatus = entry?.status) }
            }
        }
        viewModelScope.launch {
            settings.preferredGroupsWithNames.collect { groups ->
                _state.update { it.copy(preferredGroups = groups.map { group -> group.id }) }
            }
        }
        viewModelScope.launch {
            settings.readingDirection.collect { direction ->
                _state.update { it.copy(globalDirection = direction) }
            }
        }
        viewModelScope.launch {
            settings.chapterNewestFirst.collect { value ->
                _state.update { it.copy(chapterNewestFirst = value) }
            }
        }
        viewModelScope.launch {
            progress.readingDirection(mangaId).collect { direction ->
                directionFlowEmitted = true
                _state.update { it.copy(mangaDirection = direction) }
                maybeApplyAutoDirection()
            }
        }
    }

    fun retry() {
        loadDetails()
        observeChapters()
    }

    fun retryChapters() {
        observeChapters()
    }

    fun toggleChapterNewestFirst() {
        viewModelScope.launch { settings.setChapterNewestFirst(!_state.value.chapterNewestFirst) }
    }

    fun setChapterQuery(query: String) {
        _state.update { s ->
            s.copy(
                chapterQuery = query,
                filteredRows = ChapterMerger.search(s.rows, query),
            )
        }
    }

    fun addToLibrary() {
        val currentManga = _state.value.displayManga ?: return
        viewModelScope.launch {
            library.add(currentManga)
            _state.update { it.copy(statusSheetOpen = true) }
        }
    }

    fun openStatusSheet() {
        _state.update { it.copy(statusSheetOpen = true) }
    }

    fun closeStatusSheet() {
        _state.update { it.copy(statusSheetOpen = false) }
    }

    fun openDownloadAllSheet() {
        _state.update { it.copy(downloadAllSheetOpen = true) }
    }

    fun closeDownloadAllSheet() {
        _state.update { it.copy(downloadAllSheetOpen = false) }
    }

    fun openChapterSheet(row: ChapterRow) {
        _state.update { it.copy(chapterSheetRow = row) }
    }

    fun closeChapterSheet() {
        _state.update { it.copy(chapterSheetRow = null) }
    }

    fun setStatus(status: ReadingStatus) {
        viewModelScope.launch {
            library.setStatus(mangaId, status)
            _state.update { it.copy(statusSheetOpen = false) }
        }
    }

    fun removeFromLibrary() {
        viewModelScope.launch {
            library.remove(mangaId)
            _state.update { it.copy(statusSheetOpen = false) }
        }
    }

    fun markRead(chapterId: ChapterId, read: Boolean) {
        viewModelScope.launch { progress.setChapterRead(chapterId, mangaId, read) }
    }

    fun download(chapterId: ChapterId) {
        viewModelScope.launch { downloads.enqueue(mangaId, listOf(chapterId)) }
    }

    fun deleteDownload(chapterId: ChapterId) {
        viewModelScope.launch { downloads.cancel(chapterId) }
    }

    fun downloadAllIds(): List<ChapterId> {
        val s = _state.value
        return chaptersToDownload(s.rows, s.preferredGroups, s.downloads)
    }

    fun downloadAll() {
        val ids = downloadAllIds()
        viewModelScope.launch {
            if (ids.isNotEmpty()) downloads.enqueue(mangaId, ids)
            _state.update { it.copy(downloadAllSheetOpen = false) }
        }
    }

    fun markSeriesRead(read: Boolean) {
        val s = _state.value
        val ids = s.rows.mapNotNull { chosenChapter(it, s.preferredGroups)?.id }.distinct()
        viewModelScope.launch { library.setChaptersRead(mangaId, ids, read) }
    }

    fun preferGroup(group: ScanlationGroup) {
        viewModelScope.launch { settings.preferGroup(group) }
    }

    fun setDirection(direction: ReadingDirection) {
        autoDirectionChecked = true
        viewModelScope.launch { progress.setReadingDirection(mangaId, direction) }
    }

    suspend fun nextChapterId(chapterId: ChapterId): ChapterId? =
        reader.nextChapterId(chapterId, _state.value.rows)

    private fun loadDetails() {
        detailsJob?.cancel()
        _state.update { it.copy(detailsLoading = true, detailsError = null) }
        detailsJob = viewModelScope.launch {
            try {
                val details = manga.details(mangaId)
                _state.update {
                    it.copy(
                        details = details,
                        detailsLoading = false,
                        detailsError = null,
                    )
                }
                maybeApplyAutoDirection()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val stored = _state.value.storedManga ?: loadStoredManga()
                _state.update { it.copy(storedManga = stored, detailsLoading = false, detailsError = Labels.errorMessage(t)) }
            }
        }
    }

    private suspend fun loadStoredManga(): Manga? = try {
        manga.storedManga(mangaId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun observeChapters() {
        chaptersJob?.cancel()
        _state.update { it.copy(chaptersUpdating = true, chaptersError = null) }
        chaptersJob = viewModelScope.launch {
            var emissions = 0
            try {
                manga.chapters(mangaId).collect { rows ->
                    emissions++
                    _state.update { s ->
                        s.copy(
                            rows = rows,
                            filteredRows = ChapterMerger.search(rows, s.chapterQuery),
                            chaptersUpdating = emissions < 2,
                            chaptersError = null,
                        )
                    }
                }
                _state.update { it.copy(chaptersUpdating = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(chaptersUpdating = false, chaptersError = Labels.errorMessage(t)) }
            }
        }
    }

    private fun maybeApplyAutoDirection() {
        if (autoDirectionChecked || !directionFlowEmitted) return
        val s = _state.value
        val manga = s.displayManga ?: return
        if (s.mangaDirection != null) {
            autoDirectionChecked = true
            return
        }
        if (hasLongStripTag(manga.tags)) {
            autoDirectionChecked = true
            viewModelScope.launch { progress.setReadingDirection(mangaId, ReadingDirection.VERTICAL) }
        } else if (s.details != null) {
            autoDirectionChecked = true
        }
    }
}

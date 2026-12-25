package app.bacalah.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bacalah.core.data.MangaRepository
import app.bacalah.core.data.ProgressRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.format.Labels
import app.bacalah.core.model.Chapter
import app.bacalah.core.model.ChapterId
import app.bacalah.core.model.ChapterRow
import app.bacalah.core.model.MangaId
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.reader.LoadedChapter
import app.bacalah.core.reader.ReaderRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class ReaderUiState(
    val chapterId: ChapterId,
    val loading: Boolean = true,
    val error: String? = null,
    val chapterUnavailable: Boolean = false,
    val externalUrl: String? = null,
    val isExternal: Boolean = false,
    val chapter: Chapter? = null,
    val pageCount: Int = 0,
    val currentPage: Int = 0,
    val direction: ReadingDirection = ReadingDirection.RIGHT_TO_LEFT,
    val chromeVisible: Boolean = false,
    val zoomed: Boolean = false,
    val nextChapter: Chapter? = null,
    val nextChapterId: ChapterId? = null,
    val nextChapterLookupFailed: Boolean = false,
    val failedPages: Set<Int> = emptySet(),
    val pagePaths: Map<Int, String> = emptyMap(),
)

class ReaderViewModel(
    private val mangaId: MangaId,
    chapterId: ChapterId,
    private val initialPage: Int,
    private val reader: ReaderRepository,
    private val manga: MangaRepository,
    private val progress: ProgressRepository,
    private val settings: SettingsRepository,
    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel() {
    private val _state = MutableStateFlow(ReaderUiState(chapterId = chapterId))
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var currentChapterId: ChapterId = chapterId
    private var loadedChapter: LoadedChapter? = null
    private var loadJob: Job? = null
    private var nextLookupJob: Job? = null
    private var chromeHideJob: Job? = null
    private var prefetchRequested = false
    private var switchingChapter = false
    private var pendingNextChapterId: ChapterId? = null
    private val inFlightPages = mutableSetOf<Int>()

    init {
        viewModelScope.launch {
            combine(progress.readingDirection(mangaId), settings.readingDirection) { mangaDir, globalDir ->
                mangaDir ?: globalDir
            }.collect { direction ->
                _state.update { it.copy(direction = direction) }
            }
        }
        start()
    }

    private fun start() {
        loadJob?.cancel()
        pendingNextChapterId = null
        inFlightPages.clear()
        prefetchRequested = false
        chromeHideJob?.cancel()
        nextLookupJob?.cancel()
        loadJob = viewModelScope.launch {
            val keepDirection = _state.value.direction
            loadedChapter = null
            _state.update {
                ReaderUiState(
                    chapterId = currentChapterId,
                    loading = true,
                    direction = keepDirection,
                )
            }

            val chapter = try {
                manga.chapter(currentChapterId)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                _state.update { it.copy(loading = false, error = Labels.errorMessage(t)) }
                return@launch
            }

            if (chapter == null) {
                _state.update { it.copy(loading = false, chapterUnavailable = true) }
                return@launch
            }
            if (!chapter.readable) {
                _state.update {
                    it.copy(
                        loading = false,
                        chapter = chapter,
                        isExternal = true,
                        externalUrl = chapter.externalUrl,
                        chapterUnavailable = chapter.externalUrl == null,
                    )
                }
                return@launch
            }

            val saved = try {
                progress.progress(currentChapterId).first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            val loaded = try {
                reader.load(mangaId, currentChapterId)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                _state.update { it.copy(loading = false, error = Labels.errorMessage(t)) }
                return@launch
            }

            if (loaded.pages.isEmpty()) {
                _state.update { it.copy(loading = false, chapter = chapter, chapterUnavailable = true) }
                return@launch
            }

            loadedChapter = loaded
            val start = if (initialPage >= 0) {
                startPage(initialPage, completed = false, pageCount = loaded.pages.size)
            } else {
                startPage(saved?.page, saved?.completed == true, loaded.pages.size)
            }
            _state.update {
                it.copy(
                    loading = false,
                    error = null,
                    chapter = loaded.chapter,
                    pageCount = loaded.pages.size,
                    currentPage = start,
                    chromeVisible = false,
                    zoomed = false,
                    pagePaths = emptyMap(),
                    failedPages = emptySet(),
                    nextChapter = null,
                    nextChapterId = null,
                )
            }
            preloadAround(start)
            nextLookupJob = launch { updateNextChapter(loaded.chapter.id) }
        }
    }

    fun retry() {
        val pendingNext = pendingNextChapterId
        if (pendingNext != null && _state.value.pageCount > 0 && loadedChapter != null) {
            loadNextChapter(pendingNext)
        } else {
            start()
        }
    }

    fun clearError() {
        if (_state.value.error != null) {
            _state.update { it.copy(error = null) }
        }
    }

    suspend fun loadPage(index: Int): String? {
        val loaded = loadedChapter ?: return null
        if (index !in loaded.pages.indices) return null
        _state.value.pagePaths[index]?.let { return it }
        return try {
            val path = reader.pagePath(loaded, index)
            if (loadedChapter === loaded) {
                _state.update { s ->
                    s.copy(
                        pagePaths = s.pagePaths + (index to path),
                        failedPages = s.failedPages - index,
                    )
                }
            }
            path
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (loadedChapter === loaded) {
                _state.update { s -> s.copy(failedPages = s.failedPages + index) }
            }
            null
        }
    }

    fun loadPageIfNeeded(index: Int) {
        val pageCount = _state.value.pageCount
        if (index !in 0 until pageCount) return
        if (_state.value.pagePaths.containsKey(index)) return
        if (!inFlightPages.add(index)) return
        viewModelScope.launch {
            try {
                loadPage(index)
            } finally {
                inFlightPages.remove(index)
            }
        }
    }

    fun retryPage(index: Int) {
        _state.update { it.copy(failedPages = it.failedPages - index) }
        loadPageIfNeeded(index)
    }

    fun onPageSettled(index: Int) {
        val pageCount = _state.value.pageCount
        if (pageCount <= 0 || index !in 0..pageCount) return
        _state.update { it.copy(currentPage = index) }
        val pageIndex = minOf(index, pageCount - 1)
        saveProgress(pageIndex)
        preloadAround(pageIndex)
        if (_state.value.chromeVisible) scheduleChromeHide()

        val nextId = _state.value.nextChapterId
        if (index >= pageCount - 3 && nextId != null && !prefetchRequested) {
            prefetchRequested = true
            appScope.launch {
                try {
                    reader.prefetchNextChapter(mangaId, nextId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Prefetch is best effort; the chapter handoff retries on demand.
                }
            }
        }
    }

    fun saveProgress(index: Int) {
        val loaded = loadedChapter ?: return
        if (loaded.pages.isEmpty()) return
        val safeIndex = minOf(index.coerceAtLeast(0), loaded.pages.lastIndex)
        appScope.launch {
            try {
                reader.recordProgress(loaded, safeIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never crash on exit because of a failed progress write.
            }
        }
    }

    fun cycleDirection() {
        val next = when (_state.value.direction) {
            ReadingDirection.RIGHT_TO_LEFT -> ReadingDirection.LEFT_TO_RIGHT
            ReadingDirection.LEFT_TO_RIGHT -> ReadingDirection.VERTICAL
            ReadingDirection.VERTICAL -> ReadingDirection.RIGHT_TO_LEFT
        }
        _state.update { it.copy(direction = next, zoomed = false) }
        viewModelScope.launch {
            try {
                progress.setReadingDirection(mangaId, next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        if (_state.value.chromeVisible) scheduleChromeHide()
    }

    fun setZoomed(zoomed: Boolean) {
        if (_state.value.zoomed != zoomed) {
            _state.update { it.copy(zoomed = zoomed) }
        }
    }

    fun toggleChrome() {
        if (_state.value.chromeVisible) {
            hideChrome()
        } else {
            showChrome()
        }
    }

    fun showChrome() {
        _state.update { it.copy(chromeVisible = true) }
        scheduleChromeHide()
    }

    fun hideChrome() {
        chromeHideJob?.cancel()
        _state.update { it.copy(chromeVisible = false) }
    }

    private fun scheduleChromeHide() {
        chromeHideJob?.cancel()
        chromeHideJob = viewModelScope.launch {
            delay(CHROME_AUTO_HIDE_MS)
            _state.update { it.copy(chromeVisible = false) }
        }
    }

    private fun preloadAround(pageIndex: Int) {
        loadPageIfNeeded(pageIndex)
        loadPageIfNeeded(pageIndex + 1)
        loadPageIfNeeded(pageIndex - 1)
        loadPageIfNeeded(pageIndex + 2)
        if (_state.value.direction == ReadingDirection.VERTICAL) {
            loadPageIfNeeded(pageIndex + 3)
            loadPageIfNeeded(pageIndex + 4)
        }
    }

    private data class RowsLookup(val rows: List<ChapterRow>, val fresh: Boolean, val failed: Boolean)

    private suspend fun loadRows(): RowsLookup {
        val fresh = try {
            withTimeoutOrNull(ROWS_TIMEOUT_MS) { manga.refreshChapters(mangaId) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (fresh != null) return RowsLookup(fresh, fresh = true, failed = false)
        val stored = try {
            manga.storedChapters(mangaId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return if (stored != null) {
            RowsLookup(stored, fresh = false, failed = stored.isEmpty())
        } else {
            RowsLookup(emptyList(), fresh = false, failed = true)
        }
    }

    private suspend fun updateNextChapter(forChapterId: ChapterId) {
        val lookup = loadRows()
        var lookupThrew = false
        val nextId = try {
            reader.nextChapterId(forChapterId, lookup.rows)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            lookupThrew = true
            null
        }
        val failed = !lookup.fresh && lookup.failed || lookupThrew
        val nextChapter = if (failed || nextId == null) {
            null
        } else {
            lookup.rows.firstNotNullOfOrNull { row -> row.chapters.firstOrNull { it.id == nextId } }
                ?: try {
                    manga.chapter(nextId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
        }
        if (currentChapterId == forChapterId) {
            _state.update {
                it.copy(
                    nextChapterId = if (failed) null else nextId,
                    nextChapter = nextChapter,
                    nextChapterLookupFailed = failed || (nextId != null && nextChapter == null),
                )
            }
        }
    }

    fun retryNextChapterLookup() {
        if (nextLookupJob?.isActive == true) return
        val target = _state.value.chapterId
        nextLookupJob = viewModelScope.launch { updateNextChapter(target) }
    }

    fun nextChapter() {
        val next = _state.value.nextChapter ?: return
        loadNextChapter(next.id, saveCurrentProgress = true)
    }

    private fun loadNextChapter(targetId: ChapterId, saveCurrentProgress: Boolean = false) {
        if (switchingChapter || _state.value.loading) return
        switchingChapter = true
        viewModelScope.launch {
            try {
                if (saveCurrentProgress) {
                    saveProgress(_state.value.currentPage)
                }
                val loaded = reader.load(mangaId, targetId)
                if (loaded.pages.isEmpty()) {
                    pendingNextChapterId = targetId
                    _state.update { it.copy(error = "This chapter has no readable pages.") }
                    return@launch
                }
                loadedChapter = loaded
                currentChapterId = targetId
                pendingNextChapterId = null
                prefetchRequested = false
                inFlightPages.clear()
                chromeHideJob?.cancel()
                _state.update {
                    it.copy(
                        loading = false,
                        error = null,
                        chapterUnavailable = false,
                        isExternal = false,
                        externalUrl = null,
                        chapter = loaded.chapter,
                        chapterId = targetId,
                        pageCount = loaded.pages.size,
                        currentPage = 0,
                        chromeVisible = false,
                        zoomed = false,
                        pagePaths = emptyMap(),
                        failedPages = emptySet(),
                        nextChapter = null,
                        nextChapterId = null,
                        nextChapterLookupFailed = false,
                    )
                }
                preloadAround(0)
                nextLookupJob?.cancel()
                nextLookupJob = launch { updateNextChapter(targetId) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                // Keep the current chapter's pages and position visible; Retry targets this next chapter.
                pendingNextChapterId = targetId
                _state.update { it.copy(error = Labels.errorMessage(t)) }
            } finally {
                switchingChapter = false
            }
        }
    }

    override fun onCleared() {
        chromeHideJob?.cancel()
        loadJob?.cancel()
        nextLookupJob?.cancel()
        appScope.cancel()
        super.onCleared()
    }

    private companion object {
        const val CHROME_AUTO_HIDE_MS = 3_000L
        const val ROWS_TIMEOUT_MS = 8_000L
    }
}

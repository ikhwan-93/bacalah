package app.bacalah.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bacalah.core.data.ContinueReading
import app.bacalah.core.data.HistoryRepository
import app.bacalah.core.data.HomeRepository
import app.bacalah.core.data.LatestUpdate
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.format.Labels
import app.bacalah.core.model.Manga
import app.bacalah.core.model.MangaId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val popular: List<Manga> = emptyList(),
    val popularLoading: Boolean = true,
    val popularError: String? = null,
    val continueReading: List<ContinueReading> = emptyList(),
    val latest: List<LatestUpdate> = emptyList(),
    val latestLoading: Boolean = true,
    val latestLoadingMore: Boolean = false,
    val latestError: String? = null,
    val latestHasMore: Boolean = true,
)

class HomeViewModel(
    private val home: HomeRepository,
    private val history: HistoryRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    private val _pullRefreshing = MutableStateFlow(false)
    val pullRefreshing: StateFlow<Boolean> = _pullRefreshing.asStateFlow()

    private var generation = 0L
    private var nextLatestOffset = 0
    private var popularJob: Job? = null
    private var latestJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        viewModelScope.launch {
            history.continueReading(CONTINUE_LIMIT).collect { items ->
                _state.update { it.copy(continueReading = items) }
            }
        }
        viewModelScope.launch {
            settings.contentPolicy.distinctUntilChanged().collectLatest {
                val gen = ++generation
                popularJob?.cancel()
                latestJob?.cancel()
                loadMoreJob?.cancel()
                nextLatestOffset = 0
                _state.update {
                    it.copy(
                        popular = emptyList(),
                        popularLoading = true,
                        popularError = null,
                        latest = emptyList(),
                        latestLoading = true,
                        latestLoadingMore = false,
                        latestError = null,
                        latestHasMore = true,
                    )
                }
                popularJob = launch { loadPopular(gen) }
                latestJob = launch { loadLatestFirstPage(gen) }
            }
        }
    }

    fun retryPopular() {
        val gen = generation
        popularJob?.cancel()
        _state.update { it.copy(popularLoading = true, popularError = null) }
        popularJob = viewModelScope.launch { loadPopular(gen) }
    }

    fun retryLatest() {
        val current = _state.value
        if (current.latest.isNotEmpty() && current.latestHasMore) {
            loadMore()
            return
        }
        val gen = generation
        latestJob?.cancel()
        loadMoreJob?.cancel()
        nextLatestOffset = 0
        _state.update {
            it.copy(
                latestLoading = true,
                latestLoadingMore = false,
                latestError = null,
            )
        }
        latestJob = viewModelScope.launch { loadLatestFirstPage(gen) }
    }

    fun loadMore() {
        val current = _state.value
        if (!current.latestHasMore || current.latestLoadingMore || current.latestLoading) return
        val gen = generation
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _state.update { it.copy(latestLoadingMore = true, latestError = null) }
            try {
                val page = home.latestUpdates(nextLatestOffset)
                currentCoroutineContext().ensureActive()
                if (gen != generation) return@launch
                nextLatestOffset = page.offset + page.items.size
                val hasMore = nextLatestOffset < page.total
                _state.update { s ->
                    s.copy(
                        latest = (s.latest + page.items).distinctBy { it.manga.id },
                        latestLoadingMore = false,
                        latestHasMore = hasMore,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (gen != generation) return@launch
                _state.update { it.copy(latestLoadingMore = false, latestError = Labels.errorMessage(t)) }
            }
        }
    }

    /** Reloads first pages in place so existing content stays visible behind the pull indicator. */
    fun refreshFromPull() {
        if (_pullRefreshing.value) return
        val gen = generation
        popularJob?.cancel()
        latestJob?.cancel()
        loadMoreJob?.cancel()
        nextLatestOffset = 0
        _state.update {
            it.copy(
                popularLoading = true,
                popularError = null,
                latestLoading = true,
                latestLoadingMore = false,
                latestError = null,
            )
        }
        _pullRefreshing.value = true
        val p = viewModelScope.launch { loadPopular(gen) }
        val l = viewModelScope.launch { loadLatestFirstPage(gen) }
        popularJob = p
        latestJob = l
        viewModelScope.launch {
            try {
                p.join()
                l.join()
            } finally {
                _pullRefreshing.value = false
            }
        }
    }

    fun removeHistory(mangaId: MangaId) {
        viewModelScope.launch { history.remove(mangaId) }
    }

    private suspend fun loadPopular(gen: Long) {
        try {
            val page = home.popular(0)
            currentCoroutineContext().ensureActive()
            if (gen != generation) return
            _state.update {
                it.copy(
                    popular = page.items.distinctBy { manga -> manga.id },
                    popularLoading = false,
                    popularError = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (gen != generation) return
            _state.update { it.copy(popularLoading = false, popularError = Labels.errorMessage(t)) }
        }
    }

    private suspend fun loadLatestFirstPage(gen: Long) {
        try {
            val page = home.latestUpdates(0)
            currentCoroutineContext().ensureActive()
            if (gen != generation) return
            nextLatestOffset = page.offset + page.items.size
            val hasMore = nextLatestOffset < page.total
            _state.update { s ->
                s.copy(
                    latest = page.items.distinctBy { it.manga.id },
                    latestLoading = false,
                    latestLoadingMore = false,
                    latestError = null,
                    latestHasMore = hasMore,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (gen != generation) return
            _state.update { it.copy(latestLoading = false, latestLoadingMore = false, latestError = Labels.errorMessage(t)) }
        }
    }

    private companion object {
        const val CONTINUE_LIMIT = 12
    }
}

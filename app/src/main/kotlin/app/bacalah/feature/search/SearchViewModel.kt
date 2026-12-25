package app.bacalah.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bacalah.core.data.SearchFilters
import app.bacalah.core.data.SearchRepository
import app.bacalah.core.data.SettingsRepository
import app.bacalah.core.format.Labels
import app.bacalah.core.model.Manga
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.SearchSort
import app.bacalah.core.model.Tag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Count of active filter groups for the badge. Sort order is a display mode and never counts as a filter. */
fun SearchFilters.activeCount(): Int =
    (if (status.isNotEmpty()) 1 else 0) +
        (if (genres.isNotEmpty() || excludedGenres.isNotEmpty()) 1 else 0) +
        (if (year != null) 1 else 0) +
        (if (demographics.isNotEmpty()) 1 else 0)

data class SearchUiState(
    val query: String = "",
    val results: List<Manga> = emptyList(),
    val total: Int = 0,
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val pagingError: String? = null,
    val hasSearched: Boolean = false,
    val filters: SearchFilters = SearchFilters(),
    val draftFilters: SearchFilters = SearchFilters(),
    val tags: List<Tag> = emptyList(),
    val tagsLoading: Boolean = false,
    val tagsError: String? = null,
    val filterSheetOpen: Boolean = false,
) {
    val activeFilterCount: Int get() = filters.activeCount()
    val pagingLoading: Boolean get() = loadingMore
}

class SearchViewModel(
    private val search: SearchRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var generation = 0L
    private var debounceJob: Job? = null
    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var tagsJob: Job? = null

    init {
        viewModelScope.launch {
            settings.contentPolicy.distinctUntilChanged().drop(1).collect {
                handleContentPolicyChange()
            }
        }
    }

    fun setQuery(value: String) {
        debounceJob?.cancel()
        val filters = _state.value.filters
        _state.update { it.copy(query = value) }
        if (!isActiveQuery(value, filters)) {
            resetToIdle(invalidate = true)
            return
        }
        val gen = ++generation
        searchJob?.cancel()
        loadMoreJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(DEBOUNCE_MILLIS)
            if (gen != generation) return@launch
            val current = _state.value
            if (!isActiveQuery(current.query, current.filters)) {
                resetToIdle(invalidate = true)
                return@launch
            }
            debounceJob = null
            launchFirstPage()
        }
    }

    fun submit() {
        debounceJob?.cancel()
        val current = _state.value
        if (!isActiveQuery(current.query, current.filters)) {
            resetToIdle(invalidate = true)
            return
        }
        launchFirstPage()
    }

    fun loadMore() {
        val current = _state.value
        if (!current.hasMore || current.loading || current.loadingMore || current.nextOffset >= MAX_SEARCH_OFFSET) return
        val gen = generation
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _state.update { it.copy(loadingMore = true, pagingError = null) }
            try {
                val page = search.search(current.query, current.filters, current.nextOffset)
                currentCoroutineContext().ensureActive()
                if (gen != generation) return@launch
                val next = page.offset + page.items.size
                _state.update { s ->
                    s.copy(
                        results = (s.results + page.items).distinctBy { it.id },
                        total = page.total,
                        nextOffset = next,
                        hasMore = next < minOf(page.total, MAX_SEARCH_OFFSET),
                        loadingMore = false,
                        pagingError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (gen != generation) return@launch
                _state.update { it.copy(loadingMore = false, pagingError = Labels.errorMessage(t)) }
            }
        }
    }

    fun openFilters() {
        _state.update { it.copy(draftFilters = it.filters, filterSheetOpen = true) }
        if (_state.value.tags.isEmpty() && !_state.value.tagsLoading) {
            loadTags()
        }
    }

    fun retryTags() {
        if (!_state.value.tagsLoading) loadTags()
    }

    fun closeFilters() {
        _state.update { it.copy(filterSheetOpen = false) }
    }

    fun toggleStatus(status: PublicationStatus) {
        _state.update { s ->
            val draft = s.draftFilters
            val nextStatus = if (status in draft.status) draft.status - status else draft.status + status
            s.copy(draftFilters = draft.copy(status = nextStatus))
        }
    }

    fun toggleDemographic(id: String) {
        _state.update { s ->
            val draft = s.draftFilters
            val next = if (id in draft.demographics) draft.demographics - id else draft.demographics + id
            s.copy(draftFilters = draft.copy(demographics = next))
        }
    }

    fun setYear(year: Int?) {
        _state.update { s -> s.copy(draftFilters = s.draftFilters.copy(year = year)) }
    }

    fun setDraftSort(sort: SearchSort) {
        _state.update { s -> s.copy(draftFilters = s.draftFilters.copy(sort = sort)) }
    }

    fun cycleGenre(tagId: String) {
        _state.update { s ->
            val draft = s.draftFilters
            val updated = when {
                tagId in draft.genres -> draft.copy(
                    genres = draft.genres - tagId,
                    excludedGenres = draft.excludedGenres + tagId,
                )
                tagId in draft.excludedGenres -> draft.copy(
                    excludedGenres = draft.excludedGenres - tagId,
                )
                else -> draft.copy(genres = draft.genres + tagId)
            }
            s.copy(draftFilters = updated)
        }
    }

    fun resetDraft() {
        _state.update { it.copy(draftFilters = SearchFilters()) }
    }

    fun applyFilters() {
        debounceJob?.cancel()
        _state.update { it.copy(filters = it.draftFilters, filterSheetOpen = false) }
        val current = _state.value
        if (!isActiveQuery(current.query, current.filters)) {
            resetToIdle(invalidate = true)
            return
        }
        launchFirstPage()
    }

    fun retry() {
        debounceJob?.cancel()
        val current = _state.value
        if (!isActiveQuery(current.query, current.filters)) {
            resetToIdle(invalidate = true)
            return
        }
        launchFirstPage()
    }

    private fun launchFirstPage() {
        val snapshot = _state.value
        val gen = ++generation
        searchJob?.cancel()
        loadMoreJob?.cancel()
        _state.update {
            it.copy(
                loading = true,
                loadingMore = false,
                error = null,
                pagingError = null,
                hasSearched = true,
            )
        }
        searchJob = viewModelScope.launch {
            runFirstPage(snapshot.query, snapshot.filters, gen)
        }
    }

    private suspend fun runFirstPage(query: String, filters: SearchFilters, gen: Long) {
        try {
            val page = search.search(query, filters, 0)
            currentCoroutineContext().ensureActive()
            if (gen != generation) return
            val next = page.offset + page.items.size
            _state.update { s ->
                s.copy(
                    results = page.items.distinctBy { it.id },
                    total = page.total,
                    nextOffset = next,
                    hasMore = next < minOf(page.total, MAX_SEARCH_OFFSET),
                    loading = false,
                    loadingMore = false,
                    error = null,
                    pagingError = null,
                    hasSearched = true,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (gen != generation) return
            _state.update {
                it.copy(
                    loading = false,
                    loadingMore = false,
                    error = Labels.errorMessage(t),
                    hasSearched = true,
                )
            }
        }
    }

    private fun resetToIdle(invalidate: Boolean) {
        debounceJob?.cancel()
        if (invalidate) {
            ++generation
            searchJob?.cancel()
            loadMoreJob?.cancel()
        }
        _state.update {
            it.copy(
                results = emptyList(),
                total = 0,
                nextOffset = 0,
                hasMore = false,
                loading = false,
                loadingMore = false,
                error = null,
                pagingError = null,
                hasSearched = false,
            )
        }
    }

    private suspend fun handleContentPolicyChange() {
        val gen = ++generation
        debounceJob?.cancel()
        searchJob?.cancel()
        loadMoreJob?.cancel()
        val current = _state.value
        val active = isActiveQuery(current.query, current.filters)
        _state.update {
            it.copy(
                results = emptyList(),
                total = 0,
                nextOffset = 0,
                hasMore = false,
                loading = active,
                loadingMore = false,
                error = null,
                pagingError = null,
                hasSearched = active,
            )
        }
        if (active) {
            searchJob = viewModelScope.launch { runFirstPage(current.query, current.filters, gen) }
        }
    }

    private fun loadTags() {
        tagsJob?.cancel()
        tagsJob = viewModelScope.launch {
            _state.update { it.copy(tagsLoading = true, tagsError = null) }
            try {
                val tags = search.tags()
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(tags = tags, tagsLoading = false, tagsError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(tagsLoading = false, tagsError = Labels.errorMessage(t)) }
            }
        }
    }

    // A non-default sort alone still triggers a search even though it doesn't count toward the filter badge.
    private fun isActiveQuery(query: String, filters: SearchFilters): Boolean =
        query.isNotBlank() || filters.activeCount() > 0 || filters.sort != SearchSort.MOST_FOLLOWED

    private companion object {
        const val DEBOUNCE_MILLIS = 350L
        const val MAX_SEARCH_OFFSET = 10_000
    }
}

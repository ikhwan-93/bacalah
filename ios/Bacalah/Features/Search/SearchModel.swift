import Foundation
import Observation
import Core

/// Publication status display labels per the SPEC (Ongoing, On hiatus, Completed, Cancelled, Unknown).
func publicationStatusLabel(_ status: PublicationStatus) -> String {
    if status == PublicationStatus.ongoing { return "Ongoing" }
    if status == PublicationStatus.hiatus { return "On hiatus" }
    if status == PublicationStatus.completed { return "Completed" }
    if status == PublicationStatus.cancelled { return "Cancelled" }
    return "Unknown"
}

/// Uppercase token accepted by `IosBridge.publicationStatus(token:)` (`name` or lowercase `wire`).
private func publicationStatusToken(_ status: PublicationStatus) -> String {
    if status == PublicationStatus.ongoing { return "ONGOING" }
    if status == PublicationStatus.hiatus { return "HIATUS" }
    if status == PublicationStatus.completed { return "COMPLETED" }
    if status == PublicationStatus.cancelled { return "CANCELLED" }
    return "UNKNOWN"
}

struct SearchStatusOption {
    let status: PublicationStatus
    let label: String
}

/// Status choices shown in the filter sheet, in the brief's order.
let searchStatusOptions: [SearchStatusOption] = [
    SearchStatusOption(status: PublicationStatus.ongoing, label: "Ongoing"),
    SearchStatusOption(status: PublicationStatus.completed, label: "Completed"),
    SearchStatusOption(status: PublicationStatus.hiatus, label: "On hiatus"),
    SearchStatusOption(status: PublicationStatus.cancelled, label: "Cancelled"),
]

struct SearchDemographicOption {
    let id: String
    let label: String
}

let searchDemographicOptions: [SearchDemographicOption] = [
    SearchDemographicOption(id: "shounen", label: "Shounen"),
    SearchDemographicOption(id: "shoujo", label: "Shoujo"),
    SearchDemographicOption(id: "seinen", label: "Seinen"),
    SearchDemographicOption(id: "josei", label: "Josei"),
]

/// In-progress edits in the filter sheet; copied into `SearchModel.filters` only on "Show results".
/// `genres` and `excludedGenres` hold MangaDex tag ID strings.
let searchSortTokens = ["MOST_FOLLOWED", "LATEST_UPLOAD", "RATING", "YEAR", "RELEVANCE"]

struct SearchFilterDraft: Equatable {
    var statuses: [PublicationStatus] = []
    var genres: [String] = []
    var excludedGenres: [String] = []
    var year: Int? = nil
    var demographics: [String] = []
    var sortToken: String = "MOST_FOLLOWED"

    /// Number of non-empty filter groups: status, tags (include or exclude), year, demographics.
    var activeCount: Int {
        var count = 0
        if !statuses.isEmpty { count += 1 }
        if !genres.isEmpty || !excludedGenres.isEmpty { count += 1 }
        if year != nil { count += 1 }
        if !demographics.isEmpty { count += 1 }
        return count
    }

    static func == (lhs: SearchFilterDraft, rhs: SearchFilterDraft) -> Bool {
        lhs.statuses.count == rhs.statuses.count
            && zip(lhs.statuses, rhs.statuses).allSatisfy { $0 == $1 }
            && lhs.genres == rhs.genres
            && lhs.excludedGenres == rhs.excludedGenres
            && lhs.year == rhs.year
            && lhs.demographics == rhs.demographics
            && lhs.sortToken == rhs.sortToken
    }
}

/// State, debounce and paged search for the Search tab. Lives in the tab's `@State` so query, filters, results and
/// scroll position survive tab switches for the session. Content policy changes clear results and rerun from offset 0.
@MainActor
@Observable
final class SearchModel {
    var query = ""
    var results: [IosManga] = []
    var total = 0
    var loading = false
    var loadingMore = false
    var error: String?
    var hasSearched = false
    var filters = SearchFilterDraft()
    var draft = SearchFilterDraft()
    var tags: [IosTag] = []
    var filterSheetOpen = false

    var pagingError: String?
    var tagsLoading = false
    var tagsError: String?

    private let api: IosApi
    private let bag = ObservationBag()
    private var generation = 0
    private var nextOffset: Int32 = 0
    private var hasMore = true
    private var policyEmissionCount = 0
    private var tagsLoaded = false
    private var debounceTask: Task<Void, Never>?
    private var searchTask: Task<Void, Never>?
    private var tagsTask: Task<Void, Never>?

    init(api: IosApi) {
        self.api = api
        bag.add(api.contentPolicy(listener: Listener<ContentPolicy> { [weak self] _ in
            Task { @MainActor [weak self] in self?.receiveContentPolicy() }
        }))
    }

    private var isIdleQuery: Bool {
        query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && filters.activeCount == 0 && filters.sortToken == "MOST_FOLLOWED"
    }

    func setQuery(_ value: String) {
        query = value
        debounceTask?.cancel()
        if isIdleQuery {
            resetToIdle()
            return
        }
        // Drop any in-flight old-query response immediately so it cannot publish during the 350 ms window.
        // Keep skeletons up (`loading = true` when no results yet) and existing results visible otherwise.
        searchTask?.cancel()
        generation += 1
        loading = results.isEmpty
        loadingMore = false
        pagingError = nil
        debounceTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard !Task.isCancelled, let self else { return }
            self.startSearchFromBeginning()
        }
    }

    func submit() {
        debounceTask?.cancel()
        if isIdleQuery {
            resetToIdle()
        } else {
            startSearchFromBeginning()
        }
    }

    func retry() {
        debounceTask?.cancel()
        if isIdleQuery {
            resetToIdle()
        } else {
            startSearchFromBeginning()
        }
    }

    func loadMore() {
        guard hasMore, !loading, !loadingMore, error == nil else { return }
        loadingMore = true
        pagingError = nil
        let gen = generation
        searchTask = Task { [weak self] in
            await self?.runSearch(reset: false, generation: gen)
        }
    }

    func openFilters() {
        draft = filters
        filterSheetOpen = true
        if !tagsLoaded {
            loadTags()
        }
    }

    func closeFilters() {
        filterSheetOpen = false
    }

    func retryTags() {
        tagsTask?.cancel()
        tagsLoading = false
        tagsLoaded = false
        loadTags()
    }

    func toggleStatus(_ status: PublicationStatus) {
        if let index = draft.statuses.firstIndex(where: { $0 == status }) {
            draft.statuses.remove(at: index)
        } else {
            draft.statuses.append(status)
        }
    }

    func toggleDemographic(_ id: String) {
        if let index = draft.demographics.firstIndex(of: id) {
            draft.demographics.remove(at: index)
        } else {
            draft.demographics.append(id)
        }
    }

    func setYear(_ year: Int?) {
        draft.year = year
    }

    func setDraftSort(_ token: String) {
        draft.sortToken = token
    }

    /// Neutral -> included (`genres`) -> excluded (`excludedGenres`) -> neutral.
    func cycleGenre(_ tagId: String) {
        if draft.genres.contains(tagId) {
            draft.genres.removeAll { $0 == tagId }
            draft.excludedGenres.removeAll { $0 == tagId }
            draft.excludedGenres.append(tagId)
        } else if draft.excludedGenres.contains(tagId) {
            draft.excludedGenres.removeAll { $0 == tagId }
        } else {
            draft.excludedGenres.removeAll { $0 == tagId }
            draft.genres.append(tagId)
        }
    }

    func resetDraft() {
        draft = SearchFilterDraft()
    }

    func applyFilters() {
        filters = draft
        filterSheetOpen = false
        debounceTask?.cancel()
        if isIdleQuery {
            resetToIdle()
        } else {
            startSearchFromBeginning()
        }
    }

    // MARK: - Private

    private func resetToIdle() {
        debounceTask?.cancel()
        searchTask?.cancel()
        generation += 1
        results = []
        total = 0
        error = nil
        pagingError = nil
        nextOffset = 0
        hasMore = true
        loading = false
        loadingMore = false
        hasSearched = false
    }

    private func startSearchFromBeginning() {
        searchTask?.cancel()
        generation += 1
        let gen = generation
        loading = true
        loadingMore = false
        searchTask = Task { [weak self] in
            await self?.runSearch(reset: true, generation: gen)
        }
    }

    private func runSearch(reset: Bool, generation myGeneration: Int) async {
        let requestedOffset: Int32
        if reset {
            // Non-policy refreshes keep already-displayed results on screen (2 dp refresh line, no skeletons).
            // Policy changes and idle resets clear `results` before calling here, so they show skeletons instead.
            if results.isEmpty {
                total = 0
            }
            error = nil
            pagingError = nil
            nextOffset = 0
            hasMore = true
            loading = true
            loadingMore = false
            hasSearched = true
            requestedOffset = 0
        } else {
            requestedOffset = nextOffset
        }

        let currentQuery = query
        let currentFilters = filters
        let result = try? await api.search(
            query: currentQuery,
            statuses: currentFilters.statuses.map(publicationStatusToken),
            genres: currentFilters.genres,
            excludedGenreIds: currentFilters.excludedGenres,
            year: currentFilters.year.map { KotlinInt(value: Int32($0)) },
            demographics: currentFilters.demographics,
            offset: requestedOffset,
            sortToken: currentFilters.sortToken
        )

        guard !Task.isCancelled, generation == myGeneration else { return }
        loading = false
        loadingMore = false

        if let page = result?.value {
            if reset {
                results = dedupe(page.items, excluding: [])
            } else {
                results = results + dedupe(page.items, excluding: results)
            }
            nextOffset = page.offset + Int32(page.items.count)
            hasMore = nextOffset < page.total
            total = Int(page.total)
            error = nil
            pagingError = nil
        } else {
            let message = result?.error ?? "Something went wrong. Try again."
            if reset && results.isEmpty {
                error = message
            } else if reset {
                // Refresh failure with results on screen: keep results and show an inline strip above them.
                error = message
            } else {
                pagingError = message
            }
        }
    }

    private func dedupe(_ items: [IosManga], excluding existing: [IosManga]) -> [IosManga] {
        var seen = Set(existing.map(\.id))
        return items.filter { seen.insert($0.id).inserted }
    }

    private func receiveContentPolicy() {
        policyEmissionCount += 1
        // The flow's initial value is the baseline, not a policy change.
        guard policyEmissionCount > 1 else { return }
        let shouldRerun = !isIdleQuery
        resetToIdle()
        if shouldRerun {
            startSearchFromBeginning()
        }
    }

    private func loadTags() {
        guard !tagsLoading else { return }
        tagsLoading = true
        tagsError = nil
        tagsTask = Task { [weak self] in
            guard let self else { return }
            let result = try? await self.api.tags()
            guard !Task.isCancelled else { return }
            self.tagsLoading = false
            var loaded: [IosTag] = []
            if let raw: Any = result?.value {
                if let array = raw as? [IosTag] {
                    loaded = array
                } else if let nsArray = raw as? NSArray {
                    loaded = nsArray.compactMap { $0 as? IosTag }
                }
            }
            if let result, result.error == nil {
                self.tags = loaded
                self.tagsLoaded = true
                self.tagsError = nil
            } else {
                self.tagsError = result?.error ?? "Something went wrong. Try again."
            }
        }
    }
}

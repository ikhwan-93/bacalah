import Foundation
import Observation
import Core

/// State and loading for the Home tab. Popular and latest have independent generations so retrying one section never
/// drops a result that belongs to the other. All state changes happen on the main actor; listener payloads from the
/// shared core arrive on the main thread.
@MainActor
@Observable
final class HomeModel {
    var popular: [IosManga] = []
    var popularLoading = true
    var popularError: String?
    var continueReading: [IosContinue] = []
    var latest: [IosLatestUpdate] = []
    var latestLoading = true
    var latestLoadingMore = false
    var latestError: String?
    var latestPagingError: String?
    var latestHasMore = false

    private let api: IosApi
    private let bag = ObservationBag()
    private var hasStarted = false
    private var policyEmissions = 0
    private var popularGeneration = 0
    private var latestGeneration = 0
    private var latestOffset: Int32 = 0
    private var popularTask: Task<Void, Never>?
    private var latestTask: Task<Void, Never>?

    init(api: IosApi) {
        self.api = api
        bag.add(api.contentPolicy(listener: Listener<ContentPolicy> { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.policyEmissions += 1
                if self.policyEmissions > 1 {
                    await self.reloadFromScratch()
                }
            }
        }))
        bag.add(api.continueReading(limit: 12, listener: ArrayListener<IosContinue> { [weak self] items in
            Task { @MainActor [weak self] in self?.continueReading = items }
        }))
    }

    /// Loads popular and latest once (from scratch). Later calls are ignored so a returning `.task` does not refetch.
    func start() async {
        guard !hasStarted else { return }
        hasStarted = true
        await reloadFromScratch()
    }

    /// Bumps both generations, clears both sections and reloads them concurrently. A content-policy change also lands here.
    private func reloadFromScratch() async {
        popularTask?.cancel()
        latestTask?.cancel()
        popularGeneration += 1
        latestGeneration += 1
        let popularGen = popularGeneration
        let latestGen = latestGeneration
        popular = []
        popularLoading = true
        popularError = nil
        latest = []
        latestLoading = true
        latestLoadingMore = false
        latestError = nil
        latestPagingError = nil
        latestHasMore = false
        latestOffset = 0
        let popularReload = Task { [weak self] in
            guard let self else { return }
            await self.loadPopular(generation: popularGen)
        }
        let latestReload = Task { [weak self] in
            guard let self else { return }
            await self.loadLatest(generation: latestGen)
        }
        popularTask = popularReload
        latestTask = latestReload
        await popularReload.value
        await latestReload.value
    }

    func retryPopular() async {
        popularGeneration += 1
        let generation = popularGeneration
        popular = []
        popularLoading = true
        popularError = nil
        await loadPopular(generation: generation)
    }

    func retryLatest() async {
        if !latest.isEmpty && latestHasMore {
            await loadMore()
            return
        }
        latestGeneration += 1
        let generation = latestGeneration
        latest = []
        latestLoading = true
        latestLoadingMore = false
        latestError = nil
        latestPagingError = nil
        latestHasMore = false
        latestOffset = 0
        await loadLatest(generation: generation)
    }

    /// Pull-to-refresh: reloads page 0 of popular and latest concurrently without clearing existing items,
    /// keeping content on screen (and showing the top Ember refresh line) while fresh results load.
    func refreshAll() async {
        popularTask?.cancel()
        latestTask?.cancel()
        popularGeneration += 1
        latestGeneration += 1
        let popularGen = popularGeneration
        let latestGen = latestGeneration
        popularLoading = true
        popularError = nil
        latestLoading = true
        latestLoadingMore = false
        latestError = nil
        latestPagingError = nil
        latestHasMore = false
        latestOffset = 0
        let popularReload = Task { [weak self] in
            guard let self else { return }
            await self.loadPopular(generation: popularGen)
        }
        let latestReload = Task { [weak self] in
            guard let self else { return }
            await self.loadLatest(generation: latestGen)
        }
        popularTask = popularReload
        latestTask = latestReload
        await popularReload.value
        await latestReload.value
    }

    func loadMore() async {
        latestPagingError = nil
        guard latestHasMore, !latestLoadingMore, !latestLoading else { return }
        let generation = latestGeneration
        let offset = latestOffset
        latestLoadingMore = true
        let result = try? await api.latestUpdates(offset: offset)
        guard !Task.isCancelled, generation == latestGeneration else { return }
        latestLoadingMore = false
        if let page = result?.value {
            let fresh = page.items.filter { item in !latest.contains(where: { $0.manga.id == item.manga.id }) }
            latest.append(contentsOf: fresh)
            latestOffset = page.offset + Int32(page.items.count)
            latestHasMore = latestOffset < page.total
        } else {
            let message = result?.error ?? "Something went wrong. Try again."
            if latest.isEmpty {
                latestError = message
            } else {
                latestPagingError = message
            }
        }
    }

    func removeHistory(_ mangaId: String) {
        Task { [api] in
            _ = try? await api.removeHistory(mangaId: mangaId)
        }
    }

    private func loadPopular(generation: Int) async {
        let result = try? await api.popular(offset: 0)
        guard generation == popularGeneration else { return }
        popularLoading = false
        guard let result else { return }
        if let page = result.value {
            popular = dedupe(page.items)
            popularError = nil
        } else {
            popularError = result.error ?? "Something went wrong. Try again."
        }
    }

    private func loadLatest(generation: Int) async {
        let result = try? await api.latestUpdates(offset: 0)
        guard generation == latestGeneration else { return }
        latestLoading = false
        latestLoadingMore = false
        guard let result else { return }
        if let page = result.value {
            latest = dedupe(page.items)
            latestOffset = page.offset + Int32(page.items.count)
            latestHasMore = latestOffset < page.total
            latestError = nil
        } else {
            latestError = result.error ?? "Something went wrong. Try again."
        }
    }

    private func dedupe(_ items: [IosManga]) -> [IosManga] {
        var seen = Set<String>()
        return items.filter { seen.insert($0.id).inserted }
    }

    private func dedupe(_ items: [IosLatestUpdate]) -> [IosLatestUpdate] {
        var seen = Set<String>()
        return items.filter { seen.insert($0.manga.id).inserted }
    }
}

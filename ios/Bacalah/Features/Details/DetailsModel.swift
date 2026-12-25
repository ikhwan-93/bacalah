import Foundation
import Observation
import Core

enum DetailsTab: Hashable {
    case chapters
    case details
}

struct ChapterSheetTarget: Identifiable {
    let row: IosChapterRow
    let chosen: IosChapter
    var id: String { chosen.id }
}

/// State and actions for the Manga details screen. Subscribes to stored/refreshing chapter rows, progress,
/// downloads, library membership/status, preferred groups and reading-direction flows from `init`.
@MainActor
@Observable
final class DetailsModel {
    let mangaId: String
    var details: IosMangaDetails?
    var storedManga: IosManga? = nil
    var loadError: String?
    var rows: [IosChapterRow] = []
    var chaptersUpdating = true
    var chaptersError: String? = nil
    var chaptersNewestFirst = false

    var displayManga: IosManga? {
        details?.manga ?? storedManga
    }

    var query = ""
    var progress: [String: IosProgress] = [:]
    var downloads: [String: IosDownload] = [:]
    var inLibrary = false
    var libraryStatus: ReadingStatus? = nil
    var preferredGroups: [IosPreferredGroup] = []
    var globalDirection: ReadingDirection = ReadingDirection.rightToLeft
    var mangaDirection: ReadingDirection? = nil
    var directionLoaded = false
    var tab: DetailsTab = .chapters
    var descriptionExpanded = false
    var chapterSheet: ChapterSheetTarget? = nil
    var statusSheetOpen = false
    var downloadAllSheetOpen = false

    private let api: IosApi
    private let bag = ObservationBag()
    private var chaptersBag = ObservationBag()
    private var didStart = false
    private var chapterEmissions = 0
    private var autoDirectionApplied = false

    init(api: IosApi, mangaId: String) {
        self.api = api
        self.mangaId = mangaId

        subscribeChapters()
        bag.add(api.progressForManga(mangaId: mangaId, listener: ArrayListener<IosProgress> { [weak self] items in
            Task { @MainActor [weak self] in
                self?.progress = Dictionary(items.map { ($0.chapterId, $0) }, uniquingKeysWith: { _, last in last })
            }
        }))
        bag.add(api.downloads(listener: ArrayListener<IosDownload> { [weak self] items in
            Task { @MainActor [weak self] in
                self?.downloads = Dictionary(items.map { ($0.chapterId, $0) }, uniquingKeysWith: { _, last in last })
            }
        }))
        bag.add(api.libraryContains(mangaId: mangaId, listener: FlowListeners.bool { [weak self] value in
            Task { @MainActor [weak self] in self?.inLibrary = value }
        }))
        bag.add(api.chapterNewestFirst(listener: FlowListeners.bool { [weak self] value in
            Task { @MainActor [weak self] in self?.chaptersNewestFirst = value }
        }))
        bag.add(api.libraryEntries(listener: ArrayListener<IosLibraryEntry> { [weak self] items in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.libraryStatus = items.first(where: { $0.manga.id == self.mangaId })?.status
            }
        }))
        bag.add(api.preferredGroups(listener: ArrayListener<IosPreferredGroup> { [weak self] items in
            Task { @MainActor [weak self] in self?.preferredGroups = items }
        }))
        bag.add(api.globalReadingDirection(listener: Listener<IosDirectionState> { [weak self] state in
            Task { @MainActor [weak self] in
                if let direction = state.direction { self?.globalDirection = direction }
            }
        }))
        bag.add(api.readingDirection(mangaId: mangaId, listener: Listener<IosDirectionState> { [weak self] state in
            Task { @MainActor [weak self] in self?.receiveDirection(state) }
        }))
    }

    var preferredGroupIds: [String] {
        preferredGroups.map { $0.id }
    }

    var displayedRows: [IosChapterRow] {
        let needle = query.trimmingCharacters(in: .whitespaces)
        guard !needle.isEmpty else { return rows }
        let lowered = needle.lowercased()
        return rows.filter { row in
            row.number?.lowercased().hasPrefix(lowered) == true
                || row.volume?.lowercased() == lowered
                || row.title?.range(of: needle, options: .caseInsensitive) != nil
        }
    }

    var action: DetailsAction {
        detailsAction(rows: rows, progress: progress, preferredGroups: preferredGroupIds)
    }

    var allChosenCompleted: Bool {
        let chosen = rows.compactMap { pickChapter($0, preferredGroups: preferredGroupIds) }
        return !chosen.isEmpty && chosen.allSatisfy { progress[$0.id]?.completed == true }
    }

    /// Distinct chosen readable chapter ids not yet fully downloaded (used for Download all count and enqueue).
    private var downloadableIds: [String] {
        var seen = Set<String>()
        var ids: [String] = []
        for row in rows {
            guard let chosen = pickChapter(row, preferredGroups: preferredGroupIds) else { continue }
            if downloads[chosen.id]?.state == DownloadState.completed { continue }
            if seen.insert(chosen.id).inserted { ids.append(chosen.id) }
        }
        return ids
    }

    var downloadableCount: Int {
        downloadableIds.count
    }

    func start() async {
        guard !didStart else { return }
        didStart = true
        await loadDetails()
    }

    func retry() async {
        loadError = nil
        retryChapters()
        await loadDetails()
    }

    /// Cancels only the chapter feed subscription and starts a fresh one, resetting its loading/error state.
    func retryChapters() {
        subscribeChapters()
    }

    private func subscribeChapters() {
        chaptersBag.cancelAll()
        chapterEmissions = 0
        chaptersUpdating = true
        chaptersError = nil
        chaptersBag.add(api.chapters(mangaId: mangaId, listener: ArrayListener<IosChapterRow>(
            { [weak self] items in
                Task { @MainActor [weak self] in self?.receiveChapters(items) }
            },
            onError: { [weak self] message in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.chaptersUpdating = false
                    self.chaptersError = message
                }
            }
        )))
    }

    func setQuery(_ value: String) {
        query = value
    }

    func toggleChaptersNewestFirst() {
        let next = !chaptersNewestFirst
        chaptersNewestFirst = next
        Task { @MainActor [weak self] in
            _ = try? await self?.api.setChapterNewestFirst(value: next)
        }
    }

    func addToLibrary() async {
        do {
            try await api.addToLibrary(mangaId: mangaId)
            statusSheetOpen = true
        } catch {
            // Leave library membership unchanged and keep the sheet closed on failure.
        }
    }

    func setStatus(_ status: ReadingStatus) async {
        statusSheetOpen = false
        _ = try? await api.setStatus(mangaId: mangaId, status: status)
    }

    func removeFromLibrary() async {
        statusSheetOpen = false
        _ = try? await api.removeFromLibrary(mangaId: mangaId)
    }

    func markRead(chapterId: String, read: Bool) async {
        _ = try? await api.setChapterRead(chapterId: chapterId, mangaId: mangaId, read: read)
    }

    func download(chapterId: String) async {
        _ = try? await api.enqueueDownload(mangaId: mangaId, chapterIds: [chapterId])
    }

    func deleteDownload(chapterId: String) async {
        _ = try? await api.cancelDownload(chapterId: chapterId)
    }

    func downloadAll() async {
        downloadAllSheetOpen = false
        let ids = downloadableIds
        guard !ids.isEmpty else { return }
        _ = try? await api.enqueueDownload(mangaId: mangaId, chapterIds: ids)
    }

    func markSeriesRead(_ read: Bool) async {
        _ = try? await api.setSeriesRead(mangaId: mangaId, read: read)
    }

    func preferGroup(_ group: IosGroup) async {
        _ = try? await api.preferGroup(id: group.id, name: group.name)
    }

    func setDirection(_ direction: ReadingDirection) async {
        mangaDirection = direction
        _ = try? await api.setReadingDirection(mangaId: mangaId, direction: direction)
    }

    private func loadDetails() async {
        let cached: IosManga? = (try? await api.storedManga(mangaId: mangaId)) ?? nil
        if let cached, storedManga == nil {
            storedManga = cached
        }
        let result = try? await api.details(mangaId: mangaId)
        if Task.isCancelled { return }
        if let loaded = result?.value {
            details = loaded
            loadError = nil
        } else {
            loadError = result?.error ?? "Something went wrong. Try again."
        }
        maybeAutoDirection()
    }

    private func receiveChapters(_ items: [IosChapterRow]) {
        chapterEmissions += 1
        rows = items
        chaptersUpdating = chapterEmissions <= 1
        chaptersError = nil
    }

    private func receiveDirection(_ state: IosDirectionState) {
        mangaDirection = state.direction
        directionLoaded = true
        maybeAutoDirection()
    }

    private func maybeAutoDirection() {
        guard let manga = details?.manga, directionLoaded, mangaDirection == nil, !autoDirectionApplied else {
            return
        }
        let longStrip = manga.tags.contains { tag in
            let name = tag.name.lowercased()
            return name.contains("long strip") || name.contains("web comic")
        }
        guard longStrip else { return }
        autoDirectionApplied = true
        Task { [api, mangaId] in
            _ = try? await api.setReadingDirection(mangaId: mangaId, direction: ReadingDirection.vertical)
        }
    }
}

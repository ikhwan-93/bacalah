import Foundation
import Observation
import Core

/// Shared reading-status options, in the SPEC's filter/sheet order.
struct ReadingStatusOption {
    let status: ReadingStatus
    let label: String
}

let libraryStatusOptions: [ReadingStatusOption] = [
    ReadingStatusOption(status: ReadingStatus.reading, label: "Reading"),
    ReadingStatusOption(status: ReadingStatus.completed, label: "Completed"),
    ReadingStatusOption(status: ReadingStatus.onHold, label: "On Hold"),
    ReadingStatusOption(status: ReadingStatus.planToRead, label: "Plan to Read"),
    ReadingStatusOption(status: ReadingStatus.dropped, label: "Dropped"),
]

func readingStatusLabel(_ status: ReadingStatus) -> String {
    for option in libraryStatusOptions where option.status == status {
        return option.label
    }
    return "Reading"
}

/// One download with resolved manga and chapter metadata for display.
struct DownloadRow: Identifiable {
    let download: IosDownload
    let title: String
    let coverUrl: String?
    let chapterHeading: String

    var id: String { download.chapterId }
}

/// State and loading for the Library tab and the Downloads screen. Subscribes to the library and download flows in
/// `init`, filters entries locally and resolves download metadata once per id with caching.
@MainActor
@Observable
final class LibraryModel {
    var entries: [IosLibraryEntry] = []
    var downloads: [IosDownload] = []
    var filter: ReadingStatus? = nil
    var rows: [DownloadRow] = []
    var loadedEntries = false
    var loadedDownloads = false
    var showDownloads = false

    private let api: IosApi
    private let bag = ObservationBag()
    private var hasStarted = false
    private var mangaCache: [String: (title: String, cover: String?)] = [:]
    private var chapterCache: [String: String] = [:]
    private var pendingMangaIds: Set<String> = []
    private var pendingChapterIds: Set<String> = []

    init(api: IosApi) {
        self.api = api
        bag.add(api.libraryEntries(listener: ArrayListener<IosLibraryEntry> { [weak self] items in
            Task { @MainActor [weak self] in self?.receiveEntries(items) }
        }))
        bag.add(api.downloads(listener: ArrayListener<IosDownload> { [weak self] items in
            Task { @MainActor [weak self] in self?.receiveDownloads(items) }
        }))
    }

    /// Kept for symmetry with other screen models; subscriptions already run from `init`.
    func start() async {
        guard !hasStarted else { return }
        hasStarted = true
        resolveDownloadMetadata()
    }

    var filteredEntries: [IosLibraryEntry] {
        guard let filter else { return entries }
        return entries.filter { $0.status == filter }
    }

    var downloadSummary: String {
        guard !downloads.isEmpty else { return "No downloads yet" }
        let downloading = downloads.filter {
            $0.state == DownloadState.queued || $0.state == DownloadState.downloading
        }.count
        let saved = downloads.filter { $0.state == DownloadState.completed }.count
        return "\(downloading) downloading · \(saved) saved"
    }

    func setFilter(_ status: ReadingStatus?) {
        filter = status
    }

    func setShowDownloads(_ show: Bool) {
        showDownloads = show
    }

    func setStatus(mangaId: String, status: ReadingStatus) {
        Task { [api] in
            _ = try? await api.setStatus(mangaId: mangaId, status: status)
        }
    }

    func remove(mangaId: String) {
        Task { [api] in
            _ = try? await api.removeFromLibrary(mangaId: mangaId)
        }
    }

    func pause(chapterId: String) {
        Task { [api] in
            _ = try? await api.pauseDownload(chapterId: chapterId)
        }
    }

    func resume(chapterId: String) {
        Task { [api] in
            _ = try? await api.resumeDownload(chapterId: chapterId)
        }
    }

    func cancel(chapterId: String) {
        Task { [api] in
            _ = try? await api.cancelDownload(chapterId: chapterId)
        }
    }

    private func receiveEntries(_ items: [IosLibraryEntry]) {
        entries = items
        loadedEntries = true
        // Seed the manga cache from library rows so their downloads need no extra lookup.
        for entry in items where mangaCache[entry.manga.id] == nil {
            let trimmed = entry.manga.title.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                mangaCache[entry.manga.id] = (entry.manga.title, entry.manga.coverUrl)
            }
        }
        rebuildRows()
    }

    private func receiveDownloads(_ items: [IosDownload]) {
        downloads = items
        loadedDownloads = true
        rebuildRows()
        resolveDownloadMetadata()
    }

    private func rebuildRows() {
        rows = downloads.map { d in
            let meta = mangaCache[d.mangaId]
            return DownloadRow(
                download: d,
                title: meta?.title ?? "Unknown title",
                coverUrl: meta?.cover,
                chapterHeading: chapterCache[d.chapterId] ?? "Chapter"
            )
        }
    }

    /// Resolves uncached metadata once per id; only real lookups are cached, so transient failures retry later.
    private func resolveDownloadMetadata() {
        for mangaId in downloads.map(\.mangaId) where mangaCache[mangaId] == nil && !pendingMangaIds.contains(mangaId) {
            pendingMangaIds.insert(mangaId)
            Task { [weak self] in
                guard let self else { return }
                defer { self.pendingMangaIds.remove(mangaId) }
                guard let stored = try? await self.api.storedManga(mangaId: mangaId) else { return }
                let trimmed = stored.title.trimmingCharacters(in: .whitespacesAndNewlines)
                let title = trimmed.isEmpty ? "Unknown title" : stored.title
                self.mangaCache[mangaId] = (title, stored.coverUrl)
                self.rebuildRows()
            }
        }
        for chapterId in downloads.map(\.chapterId) where chapterCache[chapterId] == nil && !pendingChapterIds.contains(chapterId) {
            pendingChapterIds.insert(chapterId)
            Task { [weak self] in
                guard let self else { return }
                defer { self.pendingChapterIds.remove(chapterId) }
                let result = try? await self.api.chapter(chapterId: chapterId)
                guard let ch = result?.value else { return }
                let heading = IosFormat.shared.chapterHeading(volume: ch.volume, number: ch.number, title: ch.title)
                if !heading.isEmpty {
                    self.chapterCache[chapterId] = heading
                }
                self.rebuildRows()
            }
        }
    }
}

import Foundation
import Observation
import UIKit
import Core

enum ReaderPhase: Equatable {
    case loading
    case ready
    case external(url: String?)
    case unavailable
    case failed(String)
}

/// State and actions for the Reader screen. Wraps one `IosReaderSession` per open chapter and owns page caching,
/// chrome auto-hide, reading direction, progress recording, and next-chapter lookup/prefetch.
@MainActor
@Observable
final class ReaderModel {
    let mangaId: String
    private(set) var chapterId: String
    private(set) var initialPage: Int

    var phase: ReaderPhase = .loading
    var chapter: IosChapter?
    var pageCount = 0
    var currentPage = 0
    var direction: ReadingDirection = ReadingDirection.rightToLeft
    var chromeVisible = false
    var zoomed = false
    var pageImages: [Int: UIImage] = [:]
    var failedPages: Set<Int> = []
    var pageErrors: [Int: String] = [:]
    var nextChapter: IosChapter?
    var nextChapterLoaded = false
    var nextChapterLookupFailed = false
    var nextChapterError: String?
    var isSwappingChapter = false
    var pageTurnToken = 0
    /// Bumped when the initial resume page is applied (used by vertical scroll to jump to the saved page once).
    var startPageToken = 0
    var chapterToastVisible = false

    /// Alias matching the brief's property name.
    var images: [Int: UIImage] { pageImages }

    private let api: IosApi
    private let bag = ObservationBag()
    private var progressHandle: CancelHandle?
    private var session: IosReaderSession?

    private var mangaDirection: ReadingDirection?
    private var globalDirection: ReadingDirection = ReadingDirection.rightToLeft
    private var savedProgress: IosProgress?
    private var progressLoaded = false

    private var hasStarted = false
    private var startedPage = false
    private var prefetchRequested = false
    private var inFlight: Set<Int> = []
    private var chapterGen = 0
    private var stopped = false

    private var chromeTask: Task<Void, Never>?
    private var toastTask: Task<Void, Never>?
    private var startFallbackTask: Task<Void, Never>?

    init(api: IosApi, mangaId: String, chapterId: String, initialPage: Int) {
        self.api = api
        self.mangaId = mangaId
        self.chapterId = chapterId
        self.initialPage = initialPage

        bag.add(api.globalReadingDirection(listener: Listener<IosDirectionState> { [weak self] state in
            Task { @MainActor [weak self] in
                guard let self, let stored = state.direction else { return }
                self.globalDirection = stored
                self.recomputeDirection()
            }
        }))
        bag.add(api.readingDirection(mangaId: mangaId, listener: Listener<IosDirectionState> { [weak self] state in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.mangaDirection = state.direction
                self.recomputeDirection()
            }
        }))
        subscribeProgress(chapterId: chapterId)
    }

    convenience init(api: IosApi, target: ReaderTarget) {
        self.init(api: api, mangaId: target.mangaId, chapterId: target.chapterId, initialPage: target.page)
    }

    // MARK: - Lifecycle

    func start() async {
        guard !hasStarted else { return }
        hasStarted = true
        stopped = false
        await loadChapter()
    }

    func retry() async {
        chapter = nil
        pageImages = [:]
        failedPages = []
        pageErrors = [:]
        inFlight.removeAll()
        startedPage = false
        prefetchRequested = false
        nextChapterError = nil
        await loadChapter()
    }

    func stop() {
        guard !stopped else { return }
        saveProgress(currentPage)
        stopped = true
        chapterGen += 1
        chromeTask?.cancel()
        chromeTask = nil
        toastTask?.cancel()
        toastTask = nil
        startFallbackTask?.cancel()
        startFallbackTask = nil
        bag.cancelAll()
        progressHandle = nil
    }

    // MARK: - Chapter loading

    private func loadChapter() async {
        chapterGen += 1
        let gen = chapterGen
        chromeTask?.cancel()
        toastTask?.cancel()
        startFallbackTask?.cancel()
        chromeVisible = false
        chapterToastVisible = false
        zoomed = false
        phase = .loading
        chapter = nil
        pageCount = 0
        currentPage = 0
        nextChapter = nil
        nextChapterLoaded = false
        nextChapterLookupFailed = false
        nextChapterError = nil
        prefetchRequested = false
        startedPage = false

        let chRes = try? await api.chapter(chapterId: chapterId)
        guard !Task.isCancelled, gen == chapterGen else { return }
        guard let chRes else {
            phase = .failed("Something went wrong. Try again.")
            return
        }
        if let error = chRes.error {
            phase = .failed(error)
            return
        }
        guard let ch = chRes.value else {
            phase = .unavailable
            return
        }
        chapter = ch
        if !ch.readable {
            phase = .external(url: ch.externalUrl)
            return
        }

        let openRes = try? await api.openChapter(mangaId: mangaId, chapterId: chapterId)
        guard !Task.isCancelled, gen == chapterGen else { return }
        guard let openRes, openRes.error == nil, let s = openRes.value else {
            phase = .failed(openRes?.error ?? "Something went wrong. Try again.")
            return
        }
        let count = Int(s.pageCount)
        guard count > 0 else {
            phase = .unavailable
            return
        }
        session = s
        chapter = s.chapter
        pageCount = count
        phase = .ready
        chromeVisible = false

        presentChapterToast()
        applyStartPageIfReady()
        loadNeighbourhood(around: currentPage)
        if !startedPage {
            // Never leave the reader unpositioned if the progress flow is slow: fall back to page 0 after 2 s.
            startFallbackTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 2_000_000_000)
                guard !Task.isCancelled, let self, !self.startedPage, self.phase == .ready else { return }
                self.currentPage = 0
                self.startedPage = true
                self.startPageToken += 1
                self.loadNeighbourhood(around: 0)
            }
        }

        await refreshNextChapter()
    }

    private func applyStartPageIfReady() {
        guard phase == .ready, session != nil, pageCount > 0, !startedPage else { return }
        if initialPage >= 0 {
            currentPage = startPage(saved: initialPage, completed: false, pageCount: pageCount)
            startedPage = true
        } else if progressLoaded {
            currentPage = startPage(
                saved: savedProgress.map { Int($0.page) },
                completed: savedProgress?.completed == true,
                pageCount: pageCount
            )
            startedPage = true
        }
        if startedPage {
            startFallbackTask?.cancel()
            startFallbackTask = nil
            startPageToken += 1
            loadNeighbourhood(around: currentPage)
            requestPrefetchIfNeeded(from: currentPage)
        }
    }

    private func refreshNextChapter() async {
        let targetChapterId = chapterId
        let result = try? await api.nextChapter(mangaId: mangaId, chapterId: targetChapterId)
        guard !Task.isCancelled, targetChapterId == chapterId, phase == .ready else { return }
        nextChapter = result?.chapter
        nextChapterLookupFailed = result == nil || result?.error != nil
        nextChapterLoaded = true
        requestPrefetchIfNeeded(from: currentPage)
    }

    // MARK: - Pages

    func loadPageIfNeeded(_ index: Int) {
        guard phase == .ready, index >= 0, index < pageCount else { return }
        guard pageImages[index] == nil, !failedPages.contains(index), !inFlight.contains(index) else { return }
        guard let s = session else { return }
        inFlight.insert(index)
        let myGen = chapterGen

        Task { [weak self] in
            let res = try? await s.pagePath(index: Int32(index))
            guard let self, myGen == self.chapterGen, self.session === s else { return }
            self.inFlight.remove(index)
            if Task.isCancelled || self.stopped { return }

            let pathString = (res?.value as String?)
            let decoded: UIImage? = await Task.detached(priority: .userInitiated) {
                pathString.flatMap { path in autoreleasepool { UIImage(contentsOfFile: path) } }
            }.value
            if let image = decoded {
                self.pageImages[index] = image
                self.failedPages.remove(index)
                self.pageErrors.removeValue(forKey: index)
                if self.pageImages.count > 12 {
                    let anchor = min(max(self.currentPage, 0), max(self.pageCount - 1, 0))
                    self.pageImages = self.pageImages.filter { abs($0.key - anchor) <= 4 }
                }
            } else {
                self.failedPages.insert(index)
                self.pageErrors[index] = res?.error ?? "Couldn't load this page."
            }
        }
    }

    func retryPage(_ index: Int) {
        failedPages.remove(index)
        pageErrors.removeValue(forKey: index)
        loadPageIfNeeded(index)
    }

    func onPageSettled(_ index: Int) {
        guard phase == .ready, pageCount > 0, !stopped else { return }
        let clamped = min(max(index, 0), pageCount)
        if currentPage != clamped {
            pageTurnToken += 1
        }
        currentPage = clamped
        let imageIndex = min(clamped, pageCount - 1)
        loadNeighbourhood(around: imageIndex)
        saveProgress(clamped)
        requestPrefetchIfNeeded(from: clamped)
        if chromeVisible { scheduleChromeAutoHide() }
    }

    private func loadNeighbourhood(around center: Int) {
        guard pageCount > 0 else { return }
        let anchor = min(max(center, 0), pageCount - 1)
        loadPageIfNeeded(anchor)
        loadPageIfNeeded(anchor + 1)
        loadPageIfNeeded(anchor - 1)
        loadPageIfNeeded(anchor + 2)
        if direction == ReadingDirection.vertical {
            loadPageIfNeeded(anchor + 3)
            loadPageIfNeeded(anchor + 4)
        }
    }

    private func requestPrefetchIfNeeded(from index: Int) {
        guard nextChapter != nil, !prefetchRequested, index >= max(0, pageCount - 3) else { return }
        prefetchRequested = true
        let targetChapterId = chapterId
        Task { [api] in
            try? await api.prefetchNext(mangaId: mangaId, chapterId: targetChapterId)
        }
    }

    // MARK: - Progress

    func saveProgress(_ index: Int) {
        guard pageCount > 0, let s = session else { return }
        let recorded = max(0, min(index, pageCount - 1))
        // Unstructured task captures the session strongly so progress still writes if the reader closes immediately.
        Task {
            try? await s.recordProgress(index: Int32(recorded))
        }
    }

    /// Awaits the write of the current page to progress and history (for callers that can await before closing).
    func flushProgress() async {
        let snapshotSession = session
        let snapshotCount = pageCount
        await persistProgress(currentPage, from: snapshotSession, count: snapshotCount)
    }

    private func persistProgress(_ page: Int, from targetSession: IosReaderSession?, count targetCount: Int) async {
        guard targetCount > 0, let s = targetSession else { return }
        let recorded = max(0, min(page, targetCount - 1))
        try? await s.recordProgress(index: Int32(recorded))
    }

    // MARK: - Chrome & zoom

    func toggleChrome() {
        if chromeVisible {
            hideChrome()
        } else {
            chromeVisible = true
            scheduleChromeAutoHide()
        }
    }

    func hideChrome() {
        chromeVisible = false
        chromeTask?.cancel()
        chromeTask = nil
    }

    func showChrome() {
        chromeVisible = true
        scheduleChromeAutoHide()
    }

    /// Restarts the 3 s auto-hide timer while chrome is visible (e.g. after using the slider or mode button).
    func pokeChrome() {
        guard chromeVisible else { return }
        scheduleChromeAutoHide()
    }

    func setZoomed(_ zoomed: Bool) {
        self.zoomed = zoomed
    }

    private func scheduleChromeAutoHide() {
        chromeTask?.cancel()
        chromeTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            guard !Task.isCancelled else { return }
            self?.chromeVisible = false
        }
    }

    private func presentChapterToast() {
        toastTask?.cancel()
        chapterToastVisible = true
        toastTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            guard !Task.isCancelled else { return }
            self?.chapterToastVisible = false
        }
    }

    // MARK: - Direction & handoff

    func cycleDirection() async {
        let next: ReadingDirection
        if direction == ReadingDirection.rightToLeft {
            next = ReadingDirection.leftToRight
        } else if direction == ReadingDirection.leftToRight {
            next = ReadingDirection.vertical
        } else {
            next = ReadingDirection.rightToLeft
        }
        mangaDirection = next
        direction = next
        setZoomed(false)
        if next == ReadingDirection.vertical {
            startPageToken += 1
        }
        _ = try? await api.setReadingDirection(mangaId: mangaId, direction: next)
    }

    func nextChapter() async {
        guard let next = nextChapter, phase == .ready, !isSwappingChapter else { return }
        isSwappingChapter = true
        nextChapterError = nil

        // Persist the outgoing chapter's page BEFORE opening the next chapter (which records page-0 history for it),
        // so history and timestamps never write the old chapter after the new one. Snapshot session/count in case
        // state changes; on failure the current chapter stays open with its saved page intact.
        let outgoingSession = session
        let outgoingCount = pageCount
        let outgoingPage = currentPage
        await persistProgress(outgoingPage, from: outgoingSession, count: outgoingCount)

        let openRes = try? await api.openChapter(mangaId: mangaId, chapterId: next.id)
        isSwappingChapter = false
        guard !Task.isCancelled else { return }
        guard let s = openRes?.value else {
            // Keep the current chapter open so the reader never loses their place on a handoff failure.
            nextChapterError = openRes?.error ?? "Something went wrong. Try again."
            return
        }

        chapterGen += 1
        chromeTask?.cancel()
        toastTask?.cancel()
        startFallbackTask?.cancel()

        session = s
        chapter = s.chapter
        chapterId = next.id
        initialPage = 0
        let count = Int(s.pageCount)
        currentPage = 0
        pageImages = [:]
        failedPages = []
        pageErrors = [:]
        inFlight.removeAll()
        prefetchRequested = false
        nextChapter = nil
        nextChapterLoaded = false
        nextChapterLookupFailed = false
        nextChapterError = nil
        startedPage = true
        zoomed = false
        chromeVisible = false
        progressLoaded = false
        savedProgress = nil
        subscribeProgress(chapterId: next.id)

        guard count > 0 else {
            // A chapter whose server reports zero pages shows the unavailable screen, never the pager.
            pageCount = 0
            phase = .unavailable
            return
        }

        pageCount = count
        phase = .ready
        startPageToken += 1
        loadNeighbourhood(around: 0)
        // openChapter already recorded page 0 in history; re-saving progress(0) could falsely complete a 1-page chapter.
        presentChapterToast()
        await refreshNextChapter()
    }

    // MARK: - Private helpers

    private func recomputeDirection() {
        let resolved = mangaDirection ?? globalDirection
        if direction != resolved { direction = resolved }
    }

    private func subscribeProgress(chapterId: String) {
        progressHandle?.cancel()
        let handle = api.chapterProgress(chapterId: chapterId, listener: Listener<IosProgressState> { [weak self] state in
            Task { @MainActor [weak self] in
                guard let self, !self.stopped else { return }
                self.savedProgress = state.progress
                self.progressLoaded = true
                self.applyStartPageIfReady()
            }
        })
        progressHandle = handle
        bag.add(handle)
    }
}

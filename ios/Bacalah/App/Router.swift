import Foundation
import Observation
import SwiftUI

enum Tab: Hashable {
    case home, library, search, settings
}

enum Route: Hashable {
    case details(String)
    case downloads
}

/// The chapter page the full-screen reader opens at.
struct ReaderTarget: Identifiable, Hashable {
    let mangaId: String
    let chapterId: String
    let page: Int

    var id: String { "\(mangaId)/\(chapterId)/\(page)" }
}

/// The app's navigation state: one path per tab (so back and scroll state survive tab switches), the selected tab and
/// the reader cover. Screens receive this object and mutate it directly.
@Observable
final class Router {
    var selectedTab: Tab = .home
    var homePath: [Route] = []
    var libraryPath: [Route] = []
    var searchPath: [Route] = []
    var settingsPath: [Route] = []
    var reader: ReaderTarget?
    /// The matched-transition source ID of the cover that opened the top details screen. Cover surfaces register
    /// unique IDs (`cover-trending-<id>`, `cover-latest-<id>`, `cover-search-<id>`, `cover-library-<id>`) so the same
    /// manga can appear on several surfaces without duplicate transition IDs colliding.
    var coverTransitionID: String = "cover-latest-"

    /// Builds the unique matched-transition source ID for a cover on a given surface.
    static func coverTransitionID(surface: String, mangaId: String) -> String {
        "cover-\(surface)-\(mangaId)"
    }

    init(environment: [String: String] = ProcessInfo.processInfo.environment) {
        if let raw = environment["BACALAH_START_TAB"]?.lowercased() {
            switch raw {
            case "home": selectedTab = .home
            case "library": selectedTab = .library
            case "search": selectedTab = .search
            case "settings": selectedTab = .settings
            default: break
            }
        }
        // Debug/screenshot-only launch hooks (no-op in normal launches when env vars are absent).
        if let mangaId = environment["BACALAH_OPEN_MANGA_ID"], !mangaId.isEmpty {
            selectedTab = .home
            coverTransitionID = Router.coverTransitionID(surface: "latest", mangaId: mangaId)
            homePath = [.details(mangaId)]
        }
        if let mangaId = environment["BACALAH_OPEN_READER_MANGA_ID"], !mangaId.isEmpty,
           let chapterId = environment["BACALAH_OPEN_READER_CHAPTER_ID"], !chapterId.isEmpty {
            reader = ReaderTarget(mangaId: mangaId, chapterId: chapterId, page: 0)
        }
    }

    /// Pushes Manga details inside the current tab's stack.
    ///
    /// - Parameters:
    ///   - mangaId: the MangaDex manga id.
    ///   - transitionID: the matched-transition source ID of the tapped cover (see `coverTransitionID(surface:mangaId:)`).
    ///     Defaults to the latest-cover ID so existing call sites stay valid.
    func openDetails(_ mangaId: String, transitionID: String? = nil) {
        coverTransitionID = transitionID ?? Router.coverTransitionID(surface: "latest", mangaId: mangaId)
        path.append(.details(mangaId))
    }

    /// Jumps to the Library tab and pushes its Downloads screen.
    func openDownloads() {
        selectedTab = .library
        libraryPath = [.downloads]
    }

    /// Presents the full-screen reader.
    func openReader(mangaId: String, chapterId: String, page: Int) {
        reader = ReaderTarget(mangaId: mangaId, chapterId: chapterId, page: page)
    }

    /// The active tab's navigation path.
    var path: [Route] {
        get {
            switch selectedTab {
            case .home: return homePath
            case .library: return libraryPath
            case .search: return searchPath
            case .settings: return settingsPath
            }
        }
        set {
            switch selectedTab {
            case .home: homePath = newValue
            case .library: libraryPath = newValue
            case .search: searchPath = newValue
            case .settings: settingsPath = newValue
            }
        }
    }
}

/// Shared zoom-transition namespace. Covers mark themselves with a per-surface unique ID
/// (`Router.coverTransitionID(surface: "trending"|"latest"|"search"|"library", mangaId:)`, e.g.
/// `"cover-trending-<id>"`) and pass it to `router.openDetails(id, transitionID:)`; the Details destination uses
/// `.navigationTransition(.zoom(sourceID: router.coverTransitionID, in: zoom))`.
private struct ZoomNamespaceKey: EnvironmentKey {
    static var defaultValue: Namespace.ID = Namespace().wrappedValue
}

extension EnvironmentValues {
    var zoomNamespace: Namespace.ID {
        get { self[ZoomNamespaceKey.self] }
        set { self[ZoomNamespaceKey.self] = newValue }
    }
}

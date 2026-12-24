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
    }

    /// Pushes Manga details inside the current tab's stack.
    func openDetails(_ mangaId: String) {
        path.append(.details(mangaId))
    }

    /// Jumps to the Library tab and pushes its Downloads screen.
    func openDownloads() {
        selectedTab = .library
        libraryPath.append(.downloads)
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

/// Shared zoom-transition namespace. Covers mark themselves with `.matchedTransitionSource(id: "cover-\(mangaId)",
/// in: zoom)` and the Details destination uses `.navigationTransition(.zoom(sourceID: "cover-\(mangaId)", in: zoom))`.
private struct ZoomNamespaceKey: EnvironmentKey {
    static var defaultValue: Namespace.ID = Namespace().wrappedValue
}

extension EnvironmentValues {
    var zoomNamespace: Namespace.ID {
        get { self[ZoomNamespaceKey.self] }
        set { self[ZoomNamespaceKey.self] = newValue }
    }
}

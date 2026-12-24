import SwiftUI
import Core

struct RootView: View {
    @EnvironmentObject private var core: CoreContainer
    @State private var router = Router()
    @Namespace private var zoom

    var body: some View {
        @Bindable var router = router
        TabView(selection: $router.selectedTab) {
            NavigationStack(path: $router.homePath) {
                HomeView(api: core.api, router: router)
                    .navigationDestination(for: Route.self, destination: destination)
            }
            .tabItem { Label("Home", systemImage: "house.fill") }
            .tag(Tab.home)

            NavigationStack(path: $router.libraryPath) {
                LibraryView(api: core.api, router: router)
                    .navigationDestination(for: Route.self, destination: destination)
            }
            .tabItem { Label("Library", systemImage: "books.vertical.fill") }
            .tag(Tab.library)

            NavigationStack(path: $router.searchPath) {
                SearchView(api: core.api, router: router)
                    .navigationDestination(for: Route.self, destination: destination)
            }
            .tabItem { Label("Search", systemImage: "magnifyingglass") }
            .tag(Tab.search)

            NavigationStack(path: $router.settingsPath) {
                SettingsView(api: core.api, router: router)
                    .navigationDestination(for: Route.self, destination: destination)
            }
            .tabItem { Label("Settings", systemImage: "gearshape.fill") }
            .tag(Tab.settings)
        }
        .tint(BacalahColor.ember)
        .environment(\.zoomNamespace, zoom)
        .fullScreenCover(item: $router.reader) { target in
            ReaderView(api: core.api, target: target) {
                router.reader = nil
            }
        }
    }

    @ViewBuilder
    private func destination(_ route: Route) -> some View {
        switch route {
        case .details(let mangaId):
            DetailsView(api: core.api, router: router, mangaId: mangaId)
                .navigationTransition(.zoom(sourceID: router.coverTransitionID, in: zoom))
        case .downloads:
            DownloadsView(api: core.api)
        }
    }
}

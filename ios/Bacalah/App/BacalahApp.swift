import SwiftUI
import Core

@main
struct BacalahApp: App {
    @StateObject private var core = CoreContainer()

    init() {
        URLCache.shared = URLCache(memoryCapacity: 50 << 20, diskCapacity: 200 << 20)
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(core)
                .preferredColorScheme(.dark)
        }
    }
}

import SwiftUI
import Core

@main
struct BacalahApp: App {
    @StateObject private var core = CoreContainer()

    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(core)
        }
    }
}

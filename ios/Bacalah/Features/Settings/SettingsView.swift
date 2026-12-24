import SwiftUI
import Core

/// Settings tab root (skeleton until its screen task lands).
struct SettingsView: View {
    let api: IosApi
    let router: Router

    var body: some View {
        PlaceholderScreen(title: "Settings", message: "Reading direction, content policy, downloads and backup.")
    }
}

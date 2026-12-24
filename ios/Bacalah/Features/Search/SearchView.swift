import SwiftUI
import Core

/// Search tab root (skeleton until its screen task lands).
struct SearchView: View {
    let api: IosApi
    let router: Router

    var body: some View {
        PlaceholderScreen(title: "Search", message: "Find series by title, status, genre and year.")
    }
}

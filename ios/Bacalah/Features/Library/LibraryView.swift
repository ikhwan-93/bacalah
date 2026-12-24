import SwiftUI
import Core

/// Library tab root (skeleton until its screen task lands).
struct LibraryView: View {
    let api: IosApi
    let router: Router

    var body: some View {
        PlaceholderScreen(title: "Library", message: "Saved series and reading progress will appear here.")
    }
}

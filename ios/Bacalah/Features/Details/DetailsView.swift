import SwiftUI
import Core

/// Manga details screen pushed inside the current tab (skeleton until its screen task lands).
struct DetailsView: View {
    let api: IosApi
    let router: Router
    let mangaId: String

    var body: some View {
        PlaceholderScreen(title: "Details", message: "Series information and chapters will appear here.")
    }
}

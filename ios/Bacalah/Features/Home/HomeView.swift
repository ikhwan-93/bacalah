import SwiftUI
import Core

/// Home tab root (skeleton until its screen task lands).
struct HomeView: View {
    let api: IosApi
    let router: Router

    var body: some View {
        PlaceholderScreen(title: "Home", message: "Popular series and the latest updates will appear here.")
    }
}

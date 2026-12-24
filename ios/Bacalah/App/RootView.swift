import SwiftUI

struct RootView: View {
    var body: some View {
        TabView {
            Text("Home").tabItem { Label("Home", systemImage: "house") }
            Text("Library").tabItem { Label("Library", systemImage: "books.vertical") }
            Text("Search").tabItem { Label("Search", systemImage: "magnifyingglass") }
            Text("Settings").tabItem { Label("Settings", systemImage: "gearshape") }
        }
    }
}

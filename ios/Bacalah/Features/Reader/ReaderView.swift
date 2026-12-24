import SwiftUI
import Core

/// Full-screen reader presented above the tabs (skeleton until its screen task lands).
struct ReaderView: View {
    let api: IosApi
    let target: ReaderTarget
    let onClose: () -> Void

    var body: some View {
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()
            VStack(spacing: 16) {
                Text("Reader")
                    .font(BacalahFont.display)
                    .foregroundStyle(BacalahColor.textPrimary)
                Button("Close", action: onClose)
                    .buttonStyle(PrimaryButtonStyle())
            }
        }
    }
}

import SwiftUI
import Core

/// Pushed Downloads screen (`Route.downloads`, e.g. from Settings via `router.openDownloads()`). Uses the native
/// navigation bar back button and the shared download rows also used inside Library's inline downloads view.
struct DownloadsView: View {
    let api: IosApi
    @State private var model: LibraryModel

    init(api: IosApi) {
        self.api = api
        _model = MainActor.assumeIsolated { State(initialValue: LibraryModel(api: api)) }
    }

    var body: some View {
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()
            DownloadsListView(model: model, showsBackToLibrary: false)
        }
        .navigationTitle("Downloads")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .tint(BacalahColor.ember)
    }
}

/// Shared downloads list on an Ink 950 ground: tonal Ink 900 cards, state text, progress and per-state actions,
/// with swipe actions mirroring the buttons. When `showsBackToLibrary` is set (body switch inside LibraryView), a
/// "Library" back row is shown above the list so no navigation stack is required.
struct DownloadsListView: View {
    let model: LibraryModel
    var showsBackToLibrary: Bool = false

    var body: some View {
        VStack(spacing: 0) {
            if showsBackToLibrary {
                backToLibraryRow
                    .padding(.horizontal, 20)
                    .padding(.top, 8)
                    .padding(.bottom, 8)
            }

            List {
                if !model.loadedDownloads {
                    ForEach(0..<4, id: \.self) { _ in
                        skeletonRow
                    }
                } else if model.rows.isEmpty {
                    VStack(spacing: 8) {
                        Image(systemName: "arrow.down.circle")
                            .font(.system(size: 40, weight: .regular))
                            .foregroundStyle(BacalahColor.textSecondary)
                            .accessibilityHidden(true)
                        EmptyStateView(title: "No downloads yet")
                    }
                    .padding(.vertical, 48)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .listRowInsets(EdgeInsets())
                } else {
                    ForEach(model.rows) { row in
                        DownloadRowCard(row: row, model: model)
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                            .listRowInsets(EdgeInsets(top: 8, leading: 20, bottom: 8, trailing: 20))
                            .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                                swipeActions(for: row)
                            }
                    }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .scrollIndicators(.hidden)
            .padding(.top, showsBackToLibrary ? 0 : -8)
        }
    }

    private var backToLibraryRow: some View {
        HStack(spacing: 12) {
            Button {
                model.setShowDownloads(false)
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(BacalahColor.textPrimary)
                    .frame(width: 48, height: 48)
                    .background(BacalahColor.ink900, in: Circle())
                    .contentShape(Circle())
            }
            .buttonStyle(PressScaleStyle())
            .accessibilityLabel("Back to library")

            Text("Downloads")
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
        }
    }

    private var skeletonRow: some View {
        HStack(alignment: .top, spacing: 12) {
            SkeletonBox(cornerRadius: 10)
                .frame(width: 56, height: 80)
            VStack(alignment: .leading, spacing: 8) {
                SkeletonBox(cornerRadius: 6).frame(width: 140, height: 18)
                SkeletonBox(cornerRadius: 6).frame(width: 96, height: 14)
                SkeletonBox(cornerRadius: 6).frame(width: 72, height: 14)
            }
            .padding(.top, 4)
        }
        .padding(12)
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .listRowInsets(EdgeInsets(top: 6, leading: 20, bottom: 6, trailing: 20))
        .accessibilityHidden(true)
    }

    @ViewBuilder
    private func swipeActions(for row: DownloadRow) -> some View {
        let chapterId = row.download.chapterId
        let state = row.download.state
        if state == DownloadState.queued || state == DownloadState.downloading {
            Button { model.pause(chapterId: chapterId) } label: { Label("Pause", systemImage: "pause.fill") }
                .tint(BacalahColor.ember)
            Button { model.cancel(chapterId: chapterId) } label: { Label("Cancel", systemImage: "xmark") }
                .tint(BacalahColor.textSecondary)
        } else if state == DownloadState.paused {
            Button { model.resume(chapterId: chapterId) } label: { Label("Resume", systemImage: "play.fill") }
                .tint(BacalahColor.ember)
            Button { model.cancel(chapterId: chapterId) } label: { Label("Cancel", systemImage: "xmark") }
                .tint(BacalahColor.textSecondary)
        } else if state == DownloadState.failed {
            Button { model.resume(chapterId: chapterId) } label: { Label("Retry", systemImage: "arrow.clockwise") }
                .tint(BacalahColor.ember)
            Button { model.cancel(chapterId: chapterId) } label: { Label("Cancel", systemImage: "xmark") }
                .tint(BacalahColor.textSecondary)
        } else if state == DownloadState.completed {
            Button { model.cancel(chapterId: chapterId) } label: {
                Label("Delete download", systemImage: "trash")
            }
            .tint(BacalahColor.textSecondary)
        }
    }
}

private struct DownloadRowCard: View {
    let row: DownloadRow
    let model: LibraryModel

    private var state: DownloadState { row.download.state }

    private var isActive: Bool {
        state == DownloadState.queued || state == DownloadState.downloading
    }

    private var showsProgress: Bool {
        (isActive || state == DownloadState.paused) && row.download.pagesTotal > 0
    }

    private var pagesDone: Int { Int(row.download.pagesDone) }
    private var pagesTotal: Int { Int(row.download.pagesTotal) }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            CoverImage(url: row.coverUrl, radius: 10)
                .frame(width: 56, height: 80)
            VStack(alignment: .leading, spacing: 4) {
                Text(row.title)
                    .font(BacalahFont.headline)
                    .foregroundStyle(BacalahColor.textPrimary)
                    .lineLimit(1)
                    .multilineTextAlignment(.leading)
                Text(row.chapterHeading)
                    .font(BacalahFont.caption)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .lineLimit(1)
                    .multilineTextAlignment(.leading)

                if showsProgress {
                    ProgressView(value: Double(pagesDone), total: Double(max(pagesTotal, 1)))
                        .progressViewStyle(.linear)
                        .tint(BacalahColor.emberBright)
                        .padding(.top, 4)
                    Text("\(pagesDone) / \(pagesTotal)")
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .monospacedDigit()
                }

                HStack(alignment: .center, spacing: 8) {
                    stateLine
                    Spacer(minLength: 4)
                    actionButtons
                }
                .frame(minHeight: 36)
            }
        }
        .padding(12)
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    @ViewBuilder
    private var stateLine: some View {
        if state == DownloadState.failed {
            Button {
                model.resume(chapterId: row.download.chapterId)
            } label: {
                Text("Failed · Retry")
                    .font(BacalahFont.caption)
                    .foregroundStyle(BacalahColor.ember)
                    .lineLimit(1)
                    .padding(.vertical, 4)
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleStyle())
        } else {
            Text(stateText)
                .font(BacalahFont.caption)
                .foregroundStyle(BacalahColor.textSecondary)
                .lineLimit(1)
        }
    }

    private var stateText: String {
        if state == DownloadState.queued { return "Queued" }
        if state == DownloadState.downloading { return "Downloading" }
        if state == DownloadState.paused { return "Paused" }
        if state == DownloadState.completed { return "Saved" }
        return "Queued"
    }

    @ViewBuilder
    private var actionButtons: some View {
        if isActive {
            textButton("Pause", tint: BacalahColor.textPrimary) { model.pause(chapterId: row.download.chapterId) }
            textButton("Cancel", tint: BacalahColor.textSecondary) { model.cancel(chapterId: row.download.chapterId) }
        } else if state == DownloadState.paused {
            textButton("Resume", tint: BacalahColor.textPrimary) { model.resume(chapterId: row.download.chapterId) }
            textButton("Cancel", tint: BacalahColor.textSecondary) { model.cancel(chapterId: row.download.chapterId) }
        } else if state == DownloadState.failed {
            textButton("Cancel", tint: BacalahColor.textSecondary) { model.cancel(chapterId: row.download.chapterId) }
        } else if state == DownloadState.completed {
            textButton("Delete download", tint: BacalahColor.textSecondary) { model.cancel(chapterId: row.download.chapterId) }
        }
    }

    private func textButton(_ label: String, tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(BacalahFont.label)
                .foregroundStyle(tint)
                .lineLimit(1)
                .padding(.horizontal, 8)
                .frame(minHeight: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
    }
}

import SwiftUI
import Core

private struct StatusSheetTarget: Identifiable {
    let mangaId: String
    var id: String { mangaId }
}

/// Library tab root: title, local status filter chips, the Downloads entry row and a two-column cover grid with
/// zoom-to-details transitions and a status/remove sheet. Switches its body to the downloads list in place.
struct LibraryView: View {
    let api: IosApi
    let router: Router

    @State private var model: LibraryModel
    @State private var statusSheet: StatusSheetTarget?
    @State private var initialStaggerPlayed = false

    init(api: IosApi, router: Router) {
        self.api = api
        self.router = router
        _model = MainActor.assumeIsolated { State(initialValue: LibraryModel(api: api)) }
    }

    var body: some View {
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()
            if model.showDownloads {
                DownloadsListView(model: model, showsBackToLibrary: true)
            } else {
                libraryBody
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .task { await model.start() }
        .task {
            try? await Task.sleep(for: .milliseconds(800))
            initialStaggerPlayed = true
        }
        .sheet(item: $statusSheet) { target in
            StatusSheetView(
                model: model,
                mangaId: target.mangaId,
                onDismiss: { statusSheet = nil }
            )
        }
    }

    private var libraryBody: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Library")
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, 20)
                .padding(.top, 12)
                .padding(.bottom, 12)

            filterRow

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 16) {
                    downloadsEntryRow
                    gridOrState
                    Color.clear.frame(height: 24)
                }
                .padding(.top, 8)
            }
            .scrollIndicators(.hidden)
        }
    }

    private var filterRow: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                Pill(text: "All", selected: model.filter == nil) {
                    model.setFilter(nil)
                }
                ForEach(libraryStatusOptions, id: \.label) { option in
                    Pill(text: option.label, selected: model.filter == option.status) {
                        model.setFilter(option.status)
                    }
                }
            }
            .padding(.horizontal, 20)
        }
        .scrollIndicators(.hidden)
        .padding(.bottom, 4)
    }

    private var downloadsSummary: String {
        let downloading = model.downloads.filter {
            $0.state == DownloadState.queued || $0.state == DownloadState.downloading
        }.count
        let saved = model.downloads.filter { $0.state == DownloadState.completed }.count
        if downloading == 0 && saved == 0 { return "No downloads yet" }
        if downloading == 0 { return "\(saved) saved" }
        return "\(downloading) downloading · \(saved) saved"
    }

    private var downloadsEntryRow: some View {
        Button {
            model.setShowDownloads(true)
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "arrow.down.circle")
                    .font(.system(size: 22, weight: .medium))
                    .foregroundStyle(BacalahColor.textSecondary)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Downloads")
                        .font(BacalahFont.headline)
                        .foregroundStyle(BacalahColor.textPrimary)
                    Text(downloadsSummary)
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .lineLimit(1)
                }
                Spacer(minLength: 8)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(minHeight: 64)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .padding(.horizontal, 20)
    }

    @ViewBuilder
    private var gridOrState: some View {
        if !model.loadedEntries {
            skeletonGrid
        } else if model.filteredEntries.isEmpty {
            if model.filter == nil {
                VStack(spacing: 12) {
                    Image(systemName: "book.closed")
                        .font(.system(size: 48, weight: .regular))
                        .foregroundStyle(BacalahColor.textSecondary)
                        .accessibilityHidden(true)
                    EmptyStateView(
                        title: "Nothing saved yet",
                        actionLabel: "Find something in Search",
                        action: { router.selectedTab = .search }
                    )
                }
                .padding(.vertical, 48)
                .frame(maxWidth: .infinity)
            } else {
                Text("Nothing here in this status")
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 40)
            }
        } else {
            LazyVGrid(
                columns: [
                    GridItem(.flexible(), spacing: 16),
                    GridItem(.flexible(), spacing: 16),
                ],
                alignment: .leading,
                spacing: 16
            ) {
                ForEach(model.filteredEntries, id: \.manga.id) { entry in
                    LibraryCard(
                        entry: entry,
                        index: model.filteredEntries.firstIndex(where: { $0.manga.id == entry.manga.id }) ?? 0,
                        allowsStagger: !initialStaggerPlayed,
                        router: router,
                        onOpenStatus: { statusSheet = StatusSheetTarget(mangaId: entry.manga.id) }
                    )
                }
            }
            .padding(.horizontal, 20)
        }
    }

    private var skeletonGrid: some View {
        LazyVGrid(
            columns: [
                GridItem(.flexible(), spacing: 16),
                GridItem(.flexible(), spacing: 16),
            ],
            alignment: .leading,
            spacing: 16
        ) {
            ForEach(0..<6, id: \.self) { _ in
                VStack(alignment: .leading, spacing: 8) {
                    SkeletonBox(cornerRadius: 16)
                        .aspectRatio(3.0 / 4.0, contentMode: .fit)
                    SkeletonBox(cornerRadius: 6)
                        .frame(width: 110, height: 16)
                    SkeletonBox(cornerRadius: 6)
                        .frame(width: 64, height: 12)
                }
            }
        }
        .padding(.horizontal, 20)
        .accessibilityHidden(true)
    }
}

/// One library card: 3:4 cover with a small overflow button on Ink 950, two-line title and status caption. Long-press
/// or the overflow button opens the status sheet; tap opens Details with the zoom transition.
private struct LibraryCard: View {
    let entry: IosLibraryEntry
    let index: Int
    let allowsStagger: Bool
    let router: Router
    let onOpenStatus: () -> Void

    @Environment(\.zoomNamespace) private var zoom
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var visible = false
    @State private var suppressNextTap = false

    private var transitionID: String {
        Router.coverTransitionID(surface: "library", mangaId: entry.manga.id)
    }

    private var skipsStagger: Bool {
        reduceMotion || !allowsStagger || index >= 8
    }

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Button(action: openDetails) {
                VStack(alignment: .leading, spacing: 8) {
                    CoverImage(url: entry.manga.coverUrlLarge, radius: 16)
                        .aspectRatio(3.0 / 4.0, contentMode: .fit)
                        .matchedTransitionSource(id: transitionID, in: zoom)
                    Text(entry.manga.title)
                        .font(BacalahFont.headline)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(2, reservesSpace: true)
                        .multilineTextAlignment(.leading)
                    Text(readingStatusLabel(entry.status))
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleStyle())

            Button {
                onOpenStatus()
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(BacalahColor.textPrimary)
                    .frame(width: 32, height: 32)
                    .background(BacalahColor.ink950.opacity(0.85), in: Circle())
                    .frame(width: 48, height: 48, alignment: .center)
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleStyle())
            .padding(8)
            .accessibilityLabel("Library options")
        }
        .opacity(skipsStagger || visible ? 1 : 0)
        .onAppear {
            guard !visible else { return }
            if skipsStagger {
                visible = true
                return
            }
            withAnimation(BacalahMotion.effects.delay(Double(index) * 0.03)) {
                visible = true
            }
        }
        .onLongPressGesture(minimumDuration: 0.4) {
            suppressNextTap = true
            onOpenStatus()
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                suppressNextTap = false
            }
        }
    }

    private func openDetails() {
        guard !suppressNextTap else {
            suppressNextTap = false
            return
        }
        router.openDetails(entry.manga.id, transitionID: transitionID)
    }
}

/// Native system sheet (no custom glass): five reading statuses with the current one checked, then Remove.
private struct StatusSheetView: View {
    let model: LibraryModel
    let mangaId: String
    let onDismiss: () -> Void

    private var currentStatus: ReadingStatus? {
        model.entries.first(where: { $0.manga.id == mangaId })?.status
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading("Library status")
                .padding(.horizontal, 8)
                .padding(.bottom, 8)
            ForEach(libraryStatusOptions, id: \.label) { option in
                Button {
                    model.setStatus(mangaId: mangaId, status: option.status)
                    onDismiss()
                } label: {
                    HStack(spacing: 12) {
                        Text(option.label)
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textPrimary)
                        Spacer(minLength: 8)
                        if currentStatus == option.status {
                            Image(systemName: "checkmark")
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(BacalahColor.ember)
                                .accessibilityHidden(true)
                        }
                    }
                    .padding(.horizontal, 12)
                    .frame(minHeight: 56)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(PressScaleStyle())
                .accessibilityAddTraits(currentStatus == option.status ? .isSelected : [])
            }

            Button {
                model.remove(mangaId: mangaId)
                onDismiss()
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "trash")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(BacalahColor.textSecondary)
                        .accessibilityHidden(true)
                    Text("Remove from library")
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.ember)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 12)
                .frame(minHeight: 56)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleStyle())
            .padding(.top, 8)
        }
        .padding(.horizontal, 12)
        .padding(.top, 20)
        .padding(.bottom, 24)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}

import SwiftUI
import Core

/// Search tab root: pinned pill field, filter sheet, debounced search results with zoom-to-details transitions.
struct SearchView: View {
    let api: IosApi
    let router: Router

    @State private var model: SearchModel
    @FocusState private var searchFocused: Bool
    @Environment(\.zoomNamespace) private var zoom

    init(api: IosApi, router: Router) {
        self.api = api
        self.router = router
        _model = MainActor.assumeIsolated { State(initialValue: SearchModel(api: api)) }
    }

    var body: some View {
        @Bindable var model = model
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()
            VStack(alignment: .leading, spacing: 0) {
                topBar
                resultsArea
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $model.filterSheetOpen, onDismiss: { model.closeFilters() }) {
            FilterSheetView(model: model)
        }
    }

    // MARK: - Top bar

    private var queryBinding: Binding<String> {
        Binding(
            get: { model.query },
            set: { model.setQuery($0) }
        )
    }

    private var topBar: some View {
        HStack(spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(BacalahColor.textSecondary)
                    .accessibilityHidden(true)

                ZStack(alignment: .leading) {
                    if model.query.isEmpty {
                        Text("Search manga")
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textSecondary)
                            .allowsHitTesting(false)
                            .accessibilityHidden(true)
                    }
                    TextField("", text: queryBinding)
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .tint(BacalahColor.ember)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                        .focused($searchFocused)
                        .onSubmit {
                            searchFocused = false
                            model.submit()
                        }
                        .accessibilityLabel("Search manga")
                }

                if !model.query.isEmpty {
                    Button {
                        model.setQuery("")
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .font(.system(size: 18))
                            .foregroundStyle(BacalahColor.textSecondary)
                            .frame(width: 36, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(PressScaleStyle())
                    .accessibilityLabel("Clear search")
                }
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 48)
            .background(BacalahColor.ink800, in: Capsule())

            Button {
                searchFocused = false
                model.openFilters()
            } label: {
                Image(systemName: "slider.horizontal.3")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(BacalahColor.textPrimary)
                    .frame(width: 48, height: 48)
                    .background(BacalahColor.ink800, in: Circle())
                    .overlay(alignment: .topTrailing) {
                        if model.filters.activeCount > 0 {
                            ZStack {
                                Circle().fill(BacalahColor.ember)
                                Text("\(model.filters.activeCount)")
                                    .font(BacalahFont.caption)
                                    .foregroundStyle(BacalahColor.onEmber)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.7)
                            }
                            .frame(width: 20, height: 20)
                            .offset(x: 2, y: -2)
                            .accessibilityHidden(true)
                        }
                    }
            }
            .buttonStyle(PressScaleStyle())
            .frame(width: 48, height: 48)
            .accessibilityLabel("Search filters")
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 12)
    }

    // MARK: - Results

    private var isIdle: Bool {
        model.query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && model.filters.activeCount == 0 && model.filters.sortToken == "MOST_FOLLOWED"
    }

    private var resultsArea: some View {
        ZStack(alignment: .top) {
            if isIdle && !model.loading && model.results.isEmpty && model.error == nil {
                idleState
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
            } else if model.hasSearched && model.results.isEmpty && !model.loading && model.error == nil {
                Text("Nothing matched. Try fewer words or another filter.")
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 16) {
                        contentBody
                        Color.clear.frame(height: 24)
                    }
                    .padding(.top, 8)
                }
                .scrollIndicators(.hidden)
                .scrollDismissesKeyboard(.interactively)
            }

            if model.loading && !model.results.isEmpty {
                Rectangle()
                    .fill(BacalahColor.ember)
                    .frame(maxWidth: .infinity)
                    .frame(height: 2)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
        }
    }

    @ViewBuilder
    private var contentBody: some View {
        if isIdle && !model.loading && model.results.isEmpty && model.error == nil {
            idleState
        } else if model.loading && model.results.isEmpty {
            skeletonRows
        } else if let error = model.error, model.results.isEmpty, !model.loading {
            ErrorStrip(message: error, onRetry: { model.retry() })
                .padding(.horizontal, 20)
                .padding(.top, 8)
        } else if model.hasSearched && model.results.isEmpty && !model.loading {
            Text("Nothing matched. Try fewer words or another filter.")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 32)
        } else if !model.results.isEmpty {
            Text("\(model.total) results")
                .font(BacalahFont.caption)
                .foregroundStyle(BacalahColor.textSecondary)
                .padding(.horizontal, 20)
                .accessibilityAddTraits(.isHeader)

            if let refreshError = model.error {
                ErrorStrip(message: refreshError, onRetry: { model.retry() })
                    .padding(.horizontal, 20)
            }

            ForEach(Array(model.results.enumerated()), id: \.element.id) { index, item in
                resultRow(item)
                    .onAppear {
                        if index >= model.results.count - 5 {
                            model.loadMore()
                        }
                    }
            }

            if model.loadingMore {
                ProgressView()
                    .progressViewStyle(.circular)
                    .tint(BacalahColor.ember)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .accessibilityLabel("Loading more")
            } else if let pagingError = model.pagingError {
                ErrorStrip(message: pagingError, onRetry: { model.loadMore() })
                    .padding(.horizontal, 20)
            }
        }
    }

    private var idleState: some View {
        VStack(spacing: 12) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 56, weight: .regular))
                .foregroundStyle(BacalahColor.textSecondary)
                .accessibilityHidden(true)
                .padding(.bottom, 8)
            Text("Search MangaDex")
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
            Text("Search by title, genre, status or year")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 24)
    }

    private var skeletonRows: some View {
        ForEach(0..<6, id: \.self) { _ in
            HStack(alignment: .top, spacing: 12) {
                SkeletonBox(cornerRadius: 10)
                    .frame(width: 56, height: 80)
                VStack(alignment: .leading, spacing: 12) {
                    SkeletonBox(cornerRadius: 6)
                        .frame(width: 180, height: 16)
                    SkeletonBox(cornerRadius: 6)
                        .frame(width: 110, height: 12)
                }
                .padding(.top, 8)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 20)
        }
        .accessibilityHidden(true)
    }

    private func resultRow(_ item: IosManga) -> some View {
        let transitionID = Router.coverTransitionID(surface: "search", mangaId: item.id)
        return Button {
            searchFocused = false
            router.openDetails(item.id, transitionID: transitionID)
        } label: {
            HStack(alignment: .top, spacing: 12) {
                CoverImage(url: item.coverUrl, radius: 10)
                    .frame(width: 56, height: 80)
                    .matchedTransitionSource(id: transitionID, in: zoom)
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.title)
                        .font(BacalahFont.headline)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(metadataLine(item))
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .lineLimit(1)
                }
                .padding(.top, 4)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 20)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }

    private func metadataLine(_ item: IosManga) -> String {
        var parts = [publicationStatusLabel(item.status)]
        if let year = item.year, year.int32Value > 0 {
            parts.append(String(year.int32Value))
        }
        let tagCount = Int(item.tags.count)
        if tagCount > 0 {
            parts.append("\(tagCount) tags")
        }
        return parts.joined(separator: " · ")
    }
}

/// Filter bottom sheet. The system sheet supplies the surface (Ink 900); the footer stays pinned below the scroll.
private struct FilterSheetView: View {
    let model: SearchModel

    private let yearOptions: [Int] = Array((1990...2026).reversed())

    private var genreTags: [IosTag] {
        model.tags.filter { $0.group == "genre" || $0.group == "theme" }
    }

    var body: some View {
        VStack(spacing: 0) {
            Text("Filters")
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 20)
                .padding(.top, 8)
                .padding(.bottom, 20)
                .accessibilityAddTraits(.isHeader)

            ScrollView {
                VStack(alignment: .leading, spacing: 32) {
                    sortSection
                    statusSection
                    demographicsSection
                    yearSection
                    genresSection
                }
                .padding(.horizontal, 20)
                .padding(.top, 4)
                .padding(.bottom, 24)
            }
            .scrollIndicators(.hidden)

            HStack(spacing: 16) {
                Button("Reset") {
                    model.resetDraft()
                }
                .buttonStyle(PressScaleStyle())
                .font(BacalahFont.label)
                .foregroundStyle(BacalahColor.textSecondary)
                .frame(minWidth: 64, minHeight: 48)

                Spacer(minLength: 8)

                Button("Show results") {
                    model.applyFilters()
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var sortSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Sort")
            ChipFlowLayout(spacing: 8, lineSpacing: 0) {
                ForEach(searchSortTokens, id: \.self) { token in
                    Pill(
                        text: IosFormat.shared.searchSortLabel(sortToken: token),
                        selected: model.draft.sortToken == token,
                        action: { model.setDraftSort(token) }
                    )
                }
            }
        }
    }

    private var statusSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Status")
            ChipFlowLayout(spacing: 8, lineSpacing: 0) {
                ForEach(searchStatusOptions, id: \.label) { option in
                    Pill(
                        text: option.label,
                        selected: model.draft.statuses.contains(where: { $0 == option.status }),
                        action: { model.toggleStatus(option.status) }
                    )
                }
            }
        }
    }

    private var demographicsSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Demographics")
            ChipFlowLayout(spacing: 8, lineSpacing: 0) {
                ForEach(searchDemographicOptions, id: \.id) { option in
                    Pill(
                        text: option.label,
                        selected: model.draft.demographics.contains(option.id),
                        action: { model.toggleDemographic(option.id) }
                    )
                }
            }
        }
    }

    private var yearSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Year")
            HStack {
                Menu {
                    Button("Any year") {
                        model.setYear(nil)
                    }
                    ForEach(yearOptions, id: \.self) { year in
                        Button(String(year)) {
                            model.setYear(year)
                        }
                    }
                } label: {
                    HStack(spacing: 8) {
                        Text(model.draft.year.map { String($0) } ?? "Any year")
                            .font(BacalahFont.label)
                            .foregroundStyle(BacalahColor.textPrimary)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(BacalahColor.textSecondary)
                            .accessibilityHidden(true)
                    }
                    .padding(.horizontal, 16)
                    .frame(height: 40)
                    .background(BacalahColor.ink800, in: Capsule())
                }
                .buttonStyle(PressScaleStyle())
                .frame(minHeight: 48)
                .contentShape(Rectangle())
                .menuIndicator(.hidden)
                .accessibilityLabel("Year filter")
                .accessibilityValue(model.draft.year.map { String($0) } ?? "Any year")
                Spacer(minLength: 0)
            }
        }
    }

    private var genresSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Genres")
            Text("Tap to include, tap again to exclude")
                .font(BacalahFont.caption)
                .foregroundStyle(BacalahColor.textSecondary)

            if !genreTags.isEmpty {
                ChipFlowLayout(spacing: 8, lineSpacing: 0) {
                    ForEach(genreTags, id: \.id) { tag in
                        genreChip(tag)
                    }
                }
            } else if let tagsError = model.tagsError, !model.tagsLoading {
                ErrorStrip(message: tagsError, onRetry: { model.retryTags() })
            } else {
                ChipFlowLayout(spacing: 8, lineSpacing: 0) {
                    ForEach([96.0, 124.0, 88.0, 136.0, 108.0, 116.0], id: \.self) { width in
                        SkeletonBox(cornerRadius: 20)
                            .frame(width: width, height: 40)
                            .padding(.vertical, 4)
                    }
                }
                .accessibilityHidden(true)
            }
        }
    }

    private func genreChip(_ tag: IosTag) -> some View {
        let included = model.draft.genres.contains(tag.id)
        let excluded = model.draft.excludedGenres.contains(tag.id)
        let stateLabel = included ? "Included" : (excluded ? "Excluded" : "Not selected")

        return Button {
            model.cycleGenre(tag.id)
        } label: {
            HStack(spacing: 8) {
                if included {
                    Image(systemName: "checkmark")
                        .font(.system(size: 16, weight: .medium))
                        .accessibilityHidden(true)
                } else if excluded {
                    Image(systemName: "minus")
                        .font(.system(size: 16, weight: .medium))
                        .accessibilityHidden(true)
                }
                Text(tag.name)
                    .font(BacalahFont.label)
                    .lineLimit(1)
            }
            .foregroundStyle(included ? BacalahColor.onEmber : (excluded ? BacalahColor.ember : BacalahColor.textPrimary))
            .padding(.horizontal, 16)
            .frame(height: 40)
            .background {
                if included {
                    Capsule().fill(BacalahColor.ember)
                } else if excluded {
                    Capsule().fill(Color.clear)
                } else {
                    Capsule().fill(BacalahColor.ink800)
                }
            }
            .overlay {
                if excluded {
                    Capsule().strokeBorder(BacalahColor.ember, lineWidth: 1)
                }
            }
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityLabel("\(tag.name), \(stateLabel)")
        .accessibilityAddTraits(included ? .isSelected : [])
    }
}

/// Wraps chips into rows from left to right without truncating their labels.
private struct ChipFlowLayout: Layout {
    var spacing: CGFloat = 8
    var lineSpacing: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var x: CGFloat = 0
        var y: CGFloat = 0
        var lineHeight: CGFloat = 0
        var usedWidth: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(ProposedViewSize(width: maxWidth, height: nil))
            if x > 0, x + size.width > maxWidth {
                x = 0
                y += lineHeight + lineSpacing
                lineHeight = 0
            }
            lineHeight = max(lineHeight, size.height)
            x += size.width + spacing
            usedWidth = max(usedWidth, x - spacing)
        }

        let width = proposal.width ?? usedWidth
        return CGSize(width: width, height: y + lineHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let maxWidth = bounds.width
        var x: CGFloat = 0
        var y: CGFloat = 0
        var lineHeight: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(ProposedViewSize(width: maxWidth, height: nil))
            if x > 0, x + size.width > maxWidth {
                x = 0
                y += lineHeight + lineSpacing
                lineHeight = 0
            }
            subview.place(
                at: CGPoint(x: bounds.minX + x, y: bounds.minY + y),
                anchor: .topLeading,
                proposal: ProposedViewSize(width: size.width, height: size.height)
            )
            lineHeight = max(lineHeight, size.height)
            x += size.width + spacing
        }
    }
}

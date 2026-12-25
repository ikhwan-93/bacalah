import SwiftUI
import Core

/// Minimal wrapping layout for genre pills so long tag names wrap instead of overflowing the header column.
private struct GenreFlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0, x + size.width > maxWidth {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            rowHeight = max(rowHeight, size.height)
            x += size.width + spacing
        }
        return CGSize(width: proposal.width ?? max(x - spacing, 0), height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        var y = bounds.minY
        var rowHeight: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > bounds.minX, x + size.width > bounds.maxX {
                x = bounds.minX
                y += rowHeight + spacing
                rowHeight = 0
            }
            subview.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}

/// Manga details: blurred cover backdrop with one Ember bloom, glass top controls, cover/metadata/CTA header,
/// pinned Chapters/Details tabs and native system sheets.
struct DetailsView: View {
    let api: IosApi
    let router: Router
    let mangaId: String

    @State private var model: DetailsModel
    @State private var scrollOffset: CGFloat = 0
    @State private var chaptersNewestFirst = false
    @Namespace private var tabNamespace
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(api: IosApi, router: Router, mangaId: String) {
        self.api = api
        self.router = router
        self.mangaId = mangaId
        _model = MainActor.assumeIsolated { State(initialValue: DetailsModel(api: api, mangaId: mangaId)) }
    }

    var body: some View {
        @Bindable var model = model
        ZStack(alignment: .top) {
            BacalahColor.ink950.ignoresSafeArea()
            screenContent(model: model)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .safeAreaInset(edge: .top, spacing: 0) {
            topGlassBar(model: model)
        }
        .toolbar(.hidden, for: .navigationBar)
        .task { await model.start() }
        .sheet(isPresented: $model.statusSheetOpen) {
            statusSheetContent(model: model)
        }
        .sheet(item: $model.chapterSheet) { target in
            chapterSheetContent(target: target, model: model)
        }
        .sheet(isPresented: $model.downloadAllSheetOpen) {
            downloadAllSheetContent(model: model)
        }
    }

    private var mangaURL: URL {
        URL(string: "https://mangadex.org/title/\(mangaId)") ?? URL(string: "https://mangadex.org")!
    }

    // MARK: - Screen states

    @ViewBuilder
    private func screenContent(model: DetailsModel) -> some View {
        if let manga = model.displayManga {
            loadedContent(manga: manga, details: model.details, model: model)
        } else if model.loadError != nil {
            VStack {
                Spacer()
                EmptyStateView(
                    title: "Couldn’t load this manga",
                    message: model.loadError,
                    actionLabel: "Try again",
                    action: { Task { await model.retry() } }
                )
                Spacer()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            headerSkeleton
        }
    }

    private func topGlassBar(model: DetailsModel) -> some View {
        let barOpacity = min(1, max(0, scrollOffset / 120))
        let titleOpacity = min(1, max(0, (scrollOffset - 40) / 60))
        return GlassEffectContainer {
            HStack(spacing: 12) {
                GlassSurface(cornerRadius: 24, circle: true) {
                    Button {
                        var path = router.path
                        if !path.isEmpty {
                            path.removeLast()
                            router.path = path
                        }
                    } label: {
                        Image(systemName: "chevron.left")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(BacalahColor.textPrimary)
                            .frame(width: 48, height: 48)
                            .contentShape(Circle())
                    }
                    .buttonStyle(PressScaleStyle())
                    .accessibilityLabel("Back")
                }

                if let title = model.displayManga?.title {
                    Text(title)
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(1)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.leading, 4)
                        .opacity(titleOpacity)
                        .allowsHitTesting(false)
                } else {
                    Spacer(minLength: 0)
                }

                GlassSurface(cornerRadius: 24, circle: true) {
                    ShareLink(item: mangaURL) {
                        Image(systemName: "square.and.arrow.up")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(BacalahColor.textPrimary)
                            .frame(width: 48, height: 48)
                            .contentShape(Circle())
                    }
                    .buttonStyle(PressScaleStyle())
                    .accessibilityLabel("Share")
                }

                GlassSurface(cornerRadius: 24, circle: true) {
                    Button {
                        if model.inLibrary {
                            model.statusSheetOpen = true
                        } else {
                            Task { await model.addToLibrary() }
                        }
                    } label: {
                        Image(systemName: model.inLibrary ? "bookmark.fill" : "bookmark")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(model.inLibrary ? BacalahColor.ember : BacalahColor.textPrimary)
                            .frame(width: 48, height: 48)
                            .contentShape(Circle())
                    }
                    .buttonStyle(PressScaleStyle())
                    .accessibilityLabel(model.inLibrary ? "Library status" : "Add to library")
                }
            }
            .padding(.horizontal, 20)
            .frame(height: 56)
        }
        .frame(maxWidth: .infinity)
        .background(BacalahColor.ink950.opacity(barOpacity).ignoresSafeArea(edges: .top))
    }

    private var headerSkeleton: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(alignment: .top, spacing: 16) {
                    SkeletonBox(cornerRadius: 16)
                        .frame(width: 112, height: 160)
                    VStack(alignment: .leading, spacing: 10) {
                        SkeletonBox(cornerRadius: 6).frame(height: 20)
                        SkeletonBox(cornerRadius: 6).frame(width: 150, height: 18)
                        SkeletonBox(cornerRadius: 6).frame(width: 110, height: 14)
                        SkeletonBox(cornerRadius: 6).frame(width: 170, height: 14)
                    }
                    .padding(.top, 4)
                }
                HStack(spacing: 10) {
                    SkeletonBox(cornerRadius: 26).frame(height: 52)
                    SkeletonBox(cornerRadius: 26).frame(width: 120, height: 52)
                }
                SkeletonBox(cornerRadius: 6).frame(width: 200, height: 24)
                ForEach(0..<6, id: \.self) { _ in
                    VStack(alignment: .leading, spacing: 8) {
                        SkeletonBox(cornerRadius: 6).frame(height: 18)
                        SkeletonBox(cornerRadius: 6).frame(width: 180, height: 12)
                    }
                    .padding(.vertical, 8)
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 76)
            .padding(.bottom, 32)
        }
        .background(BacalahColor.ink800.opacity(0.18).ignoresSafeArea(edges: .top))
        .scrollDisabled(true)
        .accessibilityHidden(true)
    }

    // MARK: - Loaded header + pinned tabs

    private func loadedContent(manga: IosManga, details: IosMangaDetails?, model: DetailsModel) -> some View {
        ZStack {
            if model.tab == .chapters {
                chaptersScroll(manga: manga, details: details, model: model)
                    .transition(.opacity)
            } else {
                detailsScroll(manga: manga, details: details, model: model)
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .animation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.effects, value: model.tab)
        .onChange(of: model.tab) { _, _ in
            scrollOffset = 0
        }
    }

    private func detailsScrollContainer<Content: View>(
        @ViewBuilder content: () -> Content
    ) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0, pinnedViews: [.sectionHeaders]) {
                content()
            }
        }
        .onScrollGeometryChange(for: CGFloat.self, of: { geometry in
            max(0, geometry.contentOffset.y + geometry.contentInsets.top)
        }, action: { _, newValue in
            scrollOffset = newValue
        })
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .refreshable { await model.retry() }
    }

    private func headerSection(manga: IosManga, details: IosMangaDetails?, model: DetailsModel) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .top, spacing: 16) {
                CoverImage(url: manga.coverUrlLarge, radius: 16)
                    .frame(width: 112, height: 160)

                VStack(alignment: .leading, spacing: 6) {
                    Text(manga.title)
                        .font(BacalahFont.title)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(3)
                        .fixedSize(horizontal: false, vertical: true)

                    let authors = manga.authors.filter { !$0.isEmpty }
                    if !authors.isEmpty {
                        Label(authors.joined(separator: ", "), systemImage: "person")
                            .font(BacalahFont.caption)
                            .foregroundStyle(BacalahColor.textSecondary)
                            .lineLimit(1)
                    }

                    let artists = manga.artists.filter { !$0.isEmpty }
                    if !artists.isEmpty {
                        Label(artists.joined(separator: ", "), systemImage: "paintbrush")
                            .font(BacalahFont.caption)
                            .foregroundStyle(BacalahColor.textSecondary)
                            .lineLimit(1)
                    }

                    let showStatus = !(details == nil && manga.status == PublicationStatus.unknown && manga.year == nil)
                    let metaYear = manga.year.map { String(Int($0.int32Value)) }
                    let metaRating = (details?.average ?? details?.rating)?.doubleValue
                    HStack(spacing: 4) {
                        if showStatus {
                            Text(publicationStatusLabel(manga.status))
                            if metaYear != nil || metaRating != nil {
                                Text("·")
                            }
                        }
                        if let metaYear {
                            Text(metaYear)
                            if metaRating != nil {
                                Text("·")
                            }
                        }
                        if let metaRating {
                            Image(systemName: "star.fill")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(BacalahColor.ember)
                                .accessibilityHidden(true)
                            Text(IosFormat.shared.decimal(value: metaRating))
                                .foregroundStyle(BacalahColor.textPrimary)
                                .monospacedDigit()
                        }
                    }
                    .font(BacalahFont.caption)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .lineLimit(1)

                    let genres = manga.tags.filter { $0.group == "genre" }
                    let displayedGenres = Array((genres.isEmpty ? manga.tags : genres).prefix(3))
                    if !displayedGenres.isEmpty {
                        GenreFlowLayout(spacing: 8) {
                            ForEach(displayedGenres, id: \.id) { tag in
                                TagPill(text: tag.name)
                            }
                        }
                    }
                }
            }

            actionRow(model: model)
        }
        .padding(.horizontal, 20)
        .padding(.top, 12)
        .padding(.bottom, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            backdrop(url: manga.coverUrlLarge)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipped()
        )
    }

    private func backdrop(url: String?) -> some View {
        ZStack {
            BacalahColor.ink950
            CoverImage(url: url, radius: 0)
                .scaleEffect(1.25)
                .blur(radius: 40)
                .opacity(0.4)
            RadialGradient(
                colors: [BacalahColor.tealBloom.opacity(0.5), BacalahColor.tealBloom.opacity(0)],
                center: .topLeading,
                startRadius: 10,
                endRadius: 300
            )
            RadialGradient(
                colors: [BacalahColor.ember.opacity(0.16), BacalahColor.ember.opacity(0)],
                center: .topTrailing,
                startRadius: 10,
                endRadius: 260
            )
            LinearGradient(
                colors: [BacalahColor.ink950.opacity(0.1), BacalahColor.ink950.opacity(0.85), BacalahColor.ink950],
                startPoint: .top,
                endPoint: .bottom
            )
            BacalahColor.ink950.opacity(min(1, max(0, scrollOffset) / 180))
        }
        .offset(y: reduceMotion ? 0 : -min(max(scrollOffset, 0), 160) * 0.5)
    }

    private func ctaColors(_ action: DetailsAction) -> (fill: Color, text: Color) {
        switch action {
        case .start, .continueReading:
            return (BacalahColor.ember, BacalahColor.onEmber)
        case .readAgain:
            return (BacalahColor.ink800, BacalahColor.textPrimary)
        case .unavailable:
            return (BacalahColor.ink800, BacalahColor.textTertiary)
        }
    }

    private func actionRow(model: DetailsModel) -> some View {
        let currentAction = model.action
        let colors = ctaColors(currentAction)
        return HStack(spacing: 12) {
            Button {
                perform(currentAction)
            } label: {
                Text(currentAction.label)
                    .font(BacalahFont.label)
                    .foregroundStyle(colors.text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    .padding(.horizontal, 16)
                    .frame(maxWidth: .infinity)
                    .frame(minHeight: 48)
                    .background(colors.fill, in: Capsule())
                    .contentShape(Capsule())
            }
            .buttonStyle(PressScaleStyle())
            .disabled(currentAction == .unavailable)
            .frame(maxWidth: .infinity)
            .accessibilityLabel(currentAction.label)

            GlassSurface(cornerRadius: 24) {
                Button {
                    Task {
                        if model.inLibrary {
                            model.statusSheetOpen = true
                        } else {
                            await model.addToLibrary()
                        }
                    }
                } label: {
                    Text(model.libraryStatus.map { readingStatusLabel($0) } ?? "Add to Library")
                        .font(BacalahFont.label)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .padding(.horizontal, 16)
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 48)
                        .contentShape(Capsule())
                }
                .buttonStyle(PressScaleStyle())
            }
            .frame(maxWidth: .infinity)
        }
    }

    private func perform(_ action: DetailsAction) {
        switch action {
        case .start(let chapterId, _):
            router.openReader(mangaId: model.mangaId, chapterId: chapterId, page: 0)
        case .continueReading(let chapterId, _, let page):
            router.openReader(mangaId: model.mangaId, chapterId: chapterId, page: page)
        case .readAgain(let chapterId):
            router.openReader(mangaId: model.mangaId, chapterId: chapterId, page: 0)
        case .unavailable:
            break
        }
    }

    private func tabsBar(model: DetailsModel) -> some View {
        HStack(spacing: 24) {
            tabButton(title: "Chapters · \(model.rows.count)", tab: .chapters, model: model)
            tabButton(title: "Details", tab: .details, model: model)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
        .padding(.top, 4)
        .frame(maxWidth: .infinity)
        .background(BacalahColor.ink950)
    }

    private func tabButton(title: String, tab: DetailsTab, model: DetailsModel) -> some View {
        let selected = model.tab == tab
        return Button {
            withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial) {
                model.tab = tab
            }
        } label: {
            VStack(spacing: 8) {
                Text(title)
                    .font(BacalahFont.label)
                    .foregroundStyle(selected ? BacalahColor.textPrimary : BacalahColor.textSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                if selected {
                    RoundedRectangle(cornerRadius: 1)
                        .fill(BacalahColor.ember)
                        .frame(height: 2)
                        .matchedGeometryEffect(id: "detailsTabIndicator", in: tabNamespace)
                } else {
                    Color.clear.frame(height: 2)
                }
            }
            .padding(.top, 6)
            .frame(minHeight: 48, alignment: .bottom)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    // MARK: - Chapters tab

    private var chapterQueryBinding: Binding<String> {
        Binding(get: { model.query }, set: { model.setQuery($0) })
    }

    private func chaptersScroll(manga: IosManga, details: IosMangaDetails?, model: DetailsModel) -> some View {
        detailsScrollContainer {
            VStack(alignment: .leading, spacing: 0) {
                headerSection(manga: manga, details: details, model: model)
                chapterSearchRow(model: model)
            }

            Section {
                VStack(alignment: .leading, spacing: 12) {
                    if model.chaptersUpdating {
                        updatingIndicator
                    }

                    if let chaptersError = model.chaptersError {
                        ErrorStrip(message: chaptersError) {
                            Task { @MainActor in model.retryChapters() }
                        }
                        .padding(.horizontal, 20)
                    }

                    chapterRowsList(model: model)
                        .padding(.horizontal, 20)
                }
                .padding(.top, 12)
                .padding(.bottom, 32)
            } header: {
                tabsBar(model: model)
            }
        }
    }

    private func chapterSearchRow(model: DetailsModel) -> some View {
        HStack(spacing: 8) {
            chapterSearchBar(model: model)
                .frame(maxWidth: .infinity)
            if model.rows.count > 1 {
                Button {
                    chaptersNewestFirst.toggle()
                } label: {
                    Image(systemName: "arrow.up.arrow.down")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(BacalahColor.textSecondary)
                        .frame(width: 48, height: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScaleStyle())
                .accessibilityLabel(chaptersNewestFirst ? "Sort chapters: oldest first" : "Sort chapters: newest first")
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
    }

    private func chapterSearchBar(model: DetailsModel) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(BacalahColor.textSecondary)
                .accessibilityHidden(true)
            TextField("Search chapters", text: chapterQueryBinding)
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textPrimary)
                .tint(BacalahColor.ember)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .accessibilityLabel("Search chapters")
            if !model.query.isEmpty {
                Button {
                    model.setQuery("")
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 18))
                        .foregroundStyle(BacalahColor.textSecondary)
                        .frame(width: 48, height: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScaleStyle())
                .accessibilityLabel("Clear chapter search")
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, model.query.isEmpty ? 16 : 0)
        .frame(minHeight: 48)
        .frame(maxWidth: .infinity)
        .background(BacalahColor.ink800, in: Capsule())
    }

    private var updatingIndicator: some View {
        VStack(alignment: .leading, spacing: 4) {
            Rectangle()
                .fill(BacalahColor.ember)
                .frame(maxWidth: .infinity)
                .frame(height: 2)
            Text("Updating…")
                .font(BacalahFont.caption)
                .foregroundStyle(BacalahColor.textSecondary)
                .padding(.horizontal, 20)
        }
        .allowsHitTesting(false)
    }

    @ViewBuilder
    private func chapterRowsList(model: DetailsModel) -> some View {
        let visibleRows = chaptersNewestFirst ? Array(model.displayedRows.reversed()) : model.displayedRows
        if visibleRows.isEmpty && !model.chaptersUpdating {
            Text(model.rows.isEmpty
                 ? "No chapters for this language yet"
                 : "No chapters match \"\(model.query.trimmingCharacters(in: .whitespacesAndNewlines))\"")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.top, 32)
        } else {
            VStack(alignment: .leading, spacing: 16) {
                ForEach(Array(visibleRows.enumerated()), id: \.offset) { _, row in
                    DetailsChapterRow(
                        row: row,
                        model: model,
                        onOpen: { chapterId in
                            router.openReader(mangaId: model.mangaId, chapterId: chapterId, page: -1)
                        },
                        onOptions: {
                            let chosen = pickChapter(row, preferredGroups: model.preferredGroupIds)
                                ?? row.chapters.first
                            if let chosen {
                                model.chapterSheet = ChapterSheetTarget(row: row, chosen: chosen)
                            }
                        }
                    )
                }
            }
        }
    }

    // MARK: - Details tab

    private func detailsScroll(manga: IosManga, details: IosMangaDetails?, model: DetailsModel) -> some View {
        detailsScrollContainer {
            headerSection(manga: manga, details: details, model: model)

            Section {
                VStack(alignment: .leading, spacing: 32) {
                    let desc = manga.description_ ?? ""
                    if !desc.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            SectionHeading("Description")
                            Text(desc)
                                .font(BacalahFont.body)
                                .foregroundStyle(BacalahColor.textPrimary)
                                .lineLimit(model.descriptionExpanded ? nil : 6)
                                .fixedSize(horizontal: false, vertical: true)
                            Button(model.descriptionExpanded ? "Less" : "More") {
                                model.descriptionExpanded.toggle()
                            }
                            .buttonStyle(PressScaleStyle())
                            .font(BacalahFont.label)
                            .foregroundStyle(BacalahColor.ember)
                            .frame(minHeight: 48, alignment: .leading)
                            .accessibilityLabel(model.descriptionExpanded ? "Show less description" : "Show more description")
                        }
                    }

                    informationSection(manga: manga)
                    ratingsSection(details: details)
                    readingDirectionSection(model: model)
                    actionsSection(model: model)
                }
                .padding(.horizontal, 20)
                .padding(.top, 16)
                .padding(.bottom, 32)
            } header: {
                tabsBar(model: model)
            }
        }
    }

    private struct InfoItem: Identifiable {
        let label: String
        let value: String
        var id: String { label }
    }

    private func informationSection(manga: IosManga) -> some View {
        var items: [InfoItem] = []
        func append(_ label: String, _ value: String?) {
            guard let value else { return }
            let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty { items.append(InfoItem(label: label, value: trimmed)) }
        }
        append("Alternative titles", manga.altTitles.filter { !$0.isEmpty }.joined(separator: ", "))
        append("Authors", manga.authors.filter { !$0.isEmpty }.joined(separator: ", "))
        append("Artists", manga.artists.filter { !$0.isEmpty }.joined(separator: ", "))
        append("Status", publicationStatusLabel(manga.status))
        if let year = manga.year {
            append("Year", String(Int(year.int32Value)))
        }
        append("Content rating", contentRatingLabel(manga.contentRating))
        append("Original language", IosFormat.shared.languageName(code: manga.originalLanguage))
        append("Last volume", manga.lastVolume)
        append("Last chapter", manga.lastChapter)

        return VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Information")
            VStack(alignment: .leading, spacing: 12) {
                ForEach(items) { item in
                    HStack(alignment: .top, spacing: 12) {
                        Text(item.label)
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textSecondary)
                            .frame(width: 116, alignment: .leading)
                        Text(item.value)
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textPrimary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .multilineTextAlignment(.leading)
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
    }

    private func ratingsSection(details: IosMangaDetails?) -> some View {
        let buckets = details?.distribution.sorted { $0.stars < $1.stars } ?? []
        let maxCount = buckets.map { Int($0.count) }.max() ?? 0
        let average = (details?.average ?? details?.rating)?.doubleValue
        let votes = details?.votes.map { Int($0.int32Value) }
        let comments = details?.comments.map { Int($0.int32Value) }

        return VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Ratings")
            VStack(alignment: .leading, spacing: 16) {
                if let average {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Image(systemName: "star.fill")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(BacalahColor.ember)
                            .accessibilityHidden(true)
                        Text(IosFormat.shared.decimal(value: average))
                            .font(BacalahFont.title)
                            .foregroundStyle(BacalahColor.textPrimary)
                            .monospacedDigit()
                        if let votes {
                            Text("· \(IosFormat.shared.compactCount(value: Int64(votes))) votes")
                                .font(BacalahFont.caption)
                                .foregroundStyle(BacalahColor.textSecondary)
                                .monospacedDigit()
                        }
                    }
                } else if let votes {
                    Text("\(IosFormat.shared.compactCount(value: Int64(votes))) votes")
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .monospacedDigit()
                } else {
                    Text("—")
                        .font(BacalahFont.title)
                        .foregroundStyle(BacalahColor.textPrimary)
                }

                HStack(alignment: .bottom, spacing: 8) {
                    if buckets.isEmpty {
                        ForEach(1...10, id: \.self) { star in
                            ratingBar(star: star, count: 0, maxCount: 0)
                        }
                    } else {
                        ForEach(buckets, id: \.stars) { bucket in
                            ratingBar(star: Int(bucket.stars), count: Int(bucket.count), maxCount: maxCount)
                        }
                    }
                }
                .frame(height: 96, alignment: .bottom)
                .accessibilityLabel("Rating distribution across ten star buckets")

                if let details {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Followers: \(IosFormat.shared.compactCount(value: details.follows))")
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textSecondary)
                            .monospacedDigit()
                        if let comments {
                            Text("Comments: \(IosFormat.shared.compactCount(value: Int64(comments)))")
                                .font(BacalahFont.body)
                                .foregroundStyle(BacalahColor.textSecondary)
                                .monospacedDigit()
                        }
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
    }

    private func ratingBar(star: Int, count: Int, maxCount: Int) -> some View {
        let height = maxCount > 0 ? max(4, CGFloat(count) / CGFloat(maxCount) * 72) : 4
        return VStack(spacing: 4) {
            Spacer(minLength: 0)
            RoundedRectangle(cornerRadius: 2, style: .continuous)
                .fill(count > 0 ? BacalahColor.ember : BacalahColor.ink800)
                .frame(height: height)
            Text("\(star)")
                .font(BacalahFont.caption)
                .foregroundStyle(BacalahColor.textTertiary)
                .monospacedDigit()
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity)
    }

    private func readingDirectionSection(model: DetailsModel) -> some View {
        let current = model.mangaDirection ?? model.globalDirection
        let options: [(label: String, direction: ReadingDirection)] = [
            ("Right to left", ReadingDirection.rightToLeft),
            ("Left to right", ReadingDirection.leftToRight),
            ("Vertical", ReadingDirection.vertical),
        ]
        return VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Reading direction")
            HStack(spacing: 4) {
                ForEach(0..<options.count, id: \.self) { index in
                    let option = options[index]
                    let selected = current == option.direction
                    Button {
                        Task { await model.setDirection(option.direction) }
                    } label: {
                        Text(option.label)
                            .font(BacalahFont.label)
                            .foregroundStyle(selected ? BacalahColor.onEmber : BacalahColor.textPrimary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                            .padding(.horizontal, 6)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: 48)
                            .background(selected ? BacalahColor.ember : Color.clear, in: Capsule())
                            .contentShape(Capsule())
                    }
                    .buttonStyle(PressScaleStyle())
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            .padding(4)
            .background(BacalahColor.ink800, in: RoundedRectangle(cornerRadius: 28, style: .continuous))
        }
    }

    private func actionsSection(model: DetailsModel) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Actions")
            VStack(spacing: 12) {
                Button {
                    model.downloadAllSheetOpen = true
                } label: {
                    actionRowLabel(title: "Download all chapters", icon: "arrow.down.circle")
                }
                .buttonStyle(PressScaleStyle())

                Button {
                    let target = !model.allChosenCompleted
                    Task { await model.markSeriesRead(target) }
                } label: {
                    actionRowLabel(
                        title: model.allChosenCompleted ? "Mark series as unread" : "Mark series as read",
                        icon: "checkmark.circle"
                    )
                }
                .buttonStyle(PressScaleStyle())

                Link(destination: mangaURL) {
                    actionRowLabel(title: "Open on MangaDex", icon: "arrow.up.right")
                }
                .buttonStyle(PressScaleStyle())
                .accessibilityLabel("Open on MangaDex")
            }
        }
    }

    private func actionRowLabel(
        title: String,
        icon: String,
        tint: Color = BacalahColor.textSecondary,
        fill: Color = BacalahColor.ink900
    ) -> some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 20, weight: .medium))
                .foregroundStyle(tint)
                .accessibilityHidden(true)
            Text(title)
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textPrimary)
            Spacer(minLength: 8)
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 56)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(fill, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    // MARK: - Sheets

    private func statusSheetContent(model: DetailsModel) -> some View {
        ScrollView {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading("Library status")
                .padding(.horizontal, 8)
                .padding(.bottom, 8)

            ForEach(libraryStatusOptions, id: \.label) { option in
                Button {
                    Task { await model.setStatus(option.status) }
                } label: {
                    HStack(spacing: 12) {
                        Text(option.label)
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textPrimary)
                        Spacer(minLength: 8)
                        if model.libraryStatus == option.status {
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
                .accessibilityAddTraits(model.libraryStatus == option.status ? .isSelected : [])
            }

            Button {
                Task { await model.removeFromLibrary() }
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
        .padding(.bottom, 32)
        .frame(maxWidth: .infinity, alignment: .topLeading)
        }
        .scrollIndicators(.hidden)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private func chapterSheetContent(target: ChapterSheetTarget, model: DetailsModel) -> some View {
        let chosen = target.chosen
        let isRead = model.progress[chosen.id]?.completed == true
        let completedDownload = target.row.chapters.first { model.downloads[$0.id]?.state == DownloadState.completed }
        let activeDownload = target.row.chapters.first {
            let state = model.downloads[$0.id]?.state
            return state == DownloadState.downloading || state == DownloadState.queued
        }

        return VStack(alignment: .leading, spacing: 16) {
            Text(IosFormat.shared.chapterHeading(volume: target.row.volume, number: target.row.number, title: target.row.title))
                .font(BacalahFont.headline)
                .foregroundStyle(BacalahColor.textPrimary)
                .fixedSize(horizontal: false, vertical: true)

            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    ForEach(target.row.chapters, id: \.id) { chapter in
                        versionRow(chapter: chapter, model: model)
                    }

                    VStack(spacing: 8) {
                        Button {
                            let next = !isRead
                            model.chapterSheet = nil
                            Task { await model.markRead(chapterId: chosen.id, read: next) }
                        } label: {
                            actionRowLabel(
                                title: isRead ? "Mark as unread" : "Mark as read",
                                icon: isRead ? "circle" : "checkmark.circle",
                                fill: Color.clear
                            )
                        }
                        .buttonStyle(PressScaleStyle())

                        if chosen.readable {
                            if let completedDownload {
                                Button {
                                    let id = completedDownload.id
                                    model.chapterSheet = nil
                                    Task { await model.deleteDownload(chapterId: id) }
                                } label: {
                                    actionRowLabel(title: "Delete download", icon: "trash", fill: Color.clear)
                                }
                                .buttonStyle(PressScaleStyle())
                            } else if let activeDownload {
                                Button {
                                    let id = activeDownload.id
                                    model.chapterSheet = nil
                                    Task { await model.deleteDownload(chapterId: id) }
                                } label: {
                                    actionRowLabel(title: "Cancel download", icon: "xmark.circle", fill: Color.clear)
                                }
                                .buttonStyle(PressScaleStyle())
                            } else {
                                Button {
                                    model.chapterSheet = nil
                                    Task { await model.download(chapterId: chosen.id) }
                                } label: {
                                    actionRowLabel(title: "Download", icon: "arrow.down.circle", fill: Color.clear)
                                }
                                .buttonStyle(PressScaleStyle())
                            }
                        }
                    }
                    .padding(.top, 8)
                }
                .padding(.bottom, 24)
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private func versionRow(chapter: IosChapter, model: DetailsModel) -> some View {
        let names = chapter.groups.map { $0.name }.filter { !$0.isEmpty }.joined(separator: ", ")
        let groupText = names.isEmpty ? "Unknown group" : names

        return VStack(alignment: .leading, spacing: 8) {
            Button {
                model.chapterSheet = nil
                router.openReader(mangaId: model.mangaId, chapterId: chapter.id, page: -1)
            } label: {
                VStack(alignment: .leading, spacing: 4) {
                    Text(groupText)
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(2)
                    Text("\(IosFormat.shared.pagesLabel(pages: Int32(chapter.pages))) · \(IosFormat.shared.date(epochMillis: chapter.publishAtMillis))")
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .lineLimit(1)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(BacalahColor.ink800, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .buttonStyle(PressScaleStyle())

            if let groupToPrefer = chapter.groups.first(where: { $0.id != model.preferredGroups.first?.id }) {
                Button {
                    Task { await model.preferGroup(groupToPrefer) }
                } label: {
                    Text("Prefer this group")
                        .font(BacalahFont.label)
                        .foregroundStyle(BacalahColor.ember)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScaleStyle())
                .padding(.leading, 4)
            } else if !chapter.groups.isEmpty {
                Text("Preferred")
                    .font(BacalahFont.label)
                    .foregroundStyle(BacalahColor.textTertiary)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 48)
                    .padding(.leading, 4)
            }
        }
    }

    private func downloadAllSheetContent(model: DetailsModel) -> some View {
        let canDownload = model.downloadableCount > 0
        return ScrollView {
        VStack(alignment: .leading, spacing: 12) {
            Text(model.downloadableCount == 0
                 ? "All readable chapters are already downloaded"
                 : (model.downloadableCount == 1 ? "Download 1 chapter?" : "Download \(model.downloadableCount) chapters?"))
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
            if canDownload {
                Text("Every readable chapter that isn’t already saved will be queued for download.")
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            Button {
                Task { await model.downloadAll() }
            } label: {
                Text("Download")
                    .font(BacalahFont.label)
                    .foregroundStyle(canDownload ? BacalahColor.onEmber : BacalahColor.textTertiary)
                    .frame(maxWidth: .infinity)
                    .frame(minHeight: 48)
                    .background(canDownload ? BacalahColor.ember : BacalahColor.ink800, in: Capsule())
                    .contentShape(Capsule())
            }
            .buttonStyle(PressScaleStyle())
            .disabled(!canDownload)
            .padding(.top, 12)

            Button("Cancel") {
                model.downloadAllSheetOpen = false
            }
            .buttonStyle(PressScaleStyle())
            .font(BacalahFont.label)
            .foregroundStyle(BacalahColor.textSecondary)
            .frame(maxWidth: .infinity)
            .frame(minHeight: 48)
        }
        .padding(.horizontal, 20)
        .padding(.top, 28)
        .padding(.bottom, 36)
        .frame(maxWidth: .infinity, alignment: .topLeading)
        }
        .scrollIndicators(.hidden)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}

/// One merged chapter row: label, chosen group/pages/date line, read/download indicators and sibling overflow button.
/// Long-press opens the same chapter sheet and suppresses the trailing button tap (mirrors LibraryCard).
private struct DetailsChapterRow: View {
    let row: IosChapterRow
    let model: DetailsModel
    let onOpen: (String) -> Void
    let onOptions: () -> Void

    @State private var suppressNextTap = false

    private var chosen: IosChapter? {
        pickChapter(row, preferredGroups: model.preferredGroupIds) ?? row.chapters.first
    }

    private var isRead: Bool {
        guard let chosen else { return false }
        return model.progress[chosen.id]?.completed == true
    }

    private var isDownloaded: Bool {
        row.chapters.contains { model.downloads[$0.id]?.state == DownloadState.completed }
    }

    private var isDownloading: Bool {
        row.chapters.contains { chapter in
            let state = model.downloads[chapter.id]?.state
            return state == DownloadState.downloading || state == DownloadState.queued
        }
    }

    private var statusAccessibilityValue: String {
        var parts: [String] = []
        if isRead { parts.append("Read") }
        if isDownloaded { parts.append("Downloaded") } else if isDownloading { parts.append("Downloading") }
        return parts.joined(separator: ", ")
    }

    var body: some View {
        HStack(alignment: .center, spacing: 0) {
            Button {
                openRow()
            } label: {
                HStack(alignment: .center, spacing: 12) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(IosFormat.shared.chapterHeading(volume: row.volume, number: row.number, title: row.title))
                            .font(BacalahFont.headline)
                            .foregroundStyle(BacalahColor.textPrimary)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                        if let chosen {
                            Text(metaLine(for: chosen))
                                .font(BacalahFont.caption)
                                .foregroundStyle(BacalahColor.textSecondary)
                                .lineLimit(1)
                        }
                    }
                    Spacer(minLength: 4)
                    indicators
                }
                .padding(.leading, 12)
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleStyle())
            .disabled(row.chapters.isEmpty)
            .accessibilityValue(statusAccessibilityValue)

            Button(action: onOptions) {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(BacalahColor.textSecondary)
                    .frame(width: 48, height: 48)
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleStyle())
            .padding(.trailing, 8)
            .accessibilityLabel("Chapter options")
        }
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .onLongPressGesture(minimumDuration: 0.4) {
            suppressNextTap = true
            onOptions()
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                suppressNextTap = false
            }
        }
    }

    private func metaLine(for chosen: IosChapter) -> String {
        let names = chosen.groups.map { $0.name }.filter { !$0.isEmpty }.joined(separator: ", ")
        let groupText = names.isEmpty ? "Unknown group" : names
        let lead = row.chapters.count > 1 ? "\(row.chapters.count) groups" : groupText
        return "\(lead) · \(IosFormat.shared.pagesLabel(pages: Int32(chosen.pages))) · \(IosFormat.shared.date(epochMillis: chosen.publishAtMillis))"
    }

    @ViewBuilder
    private var indicators: some View {
        HStack(spacing: 8) {
            if isRead {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 20))
                    .foregroundStyle(BacalahColor.ember)
                    .accessibilityHidden(true)
            }
            if isDownloaded {
                Image(systemName: "arrow.down.circle.fill")
                    .font(.system(size: 20))
                    .foregroundStyle(BacalahColor.ember)
                    .accessibilityHidden(true)
            } else if isDownloading {
                ProgressView()
                    .progressViewStyle(.circular)
                    .tint(BacalahColor.ember)
                    .scaleEffect(0.8)
                    .frame(width: 20, height: 20)
                    .accessibilityHidden(true)
            }
        }
    }

    private func openRow() {
        guard !suppressNextTap else {
            suppressNextTap = false
            return
        }
        let target = chosen?.id ?? row.chapters.first?.id
        if let target { onOpen(target) }
    }
}

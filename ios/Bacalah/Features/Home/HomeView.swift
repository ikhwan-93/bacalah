import SwiftUI
import Core

/// Home tab root: the wordmark header, the Continue reading shelf, the Trending today carousel and Latest updates.
struct HomeView: View {
    let api: IosApi
    let router: Router

    @State private var model: HomeModel
    @State private var scrolledID: String?
    @State private var nowMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    @Environment(\.zoomNamespace) private var zoom
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(api: IosApi, router: Router) {
        self.api = api
        self.router = router
        _model = MainActor.assumeIsolated { State(initialValue: HomeModel(api: api)) }
    }

    var body: some View {
        @Bindable var model = model
        ZStack(alignment: .top) {
            BacalahColor.ink950.ignoresSafeArea()
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    header
                    sectionGap
                    if !model.continueReading.isEmpty {
                        continueSection
                        sectionGap
                    }
                    trendingSection
                    sectionGap
                    latestSection
                    Color.clear.frame(height: 24)
                }
            }
            .scrollIndicators(.hidden)
            if (model.popularLoading && !model.popular.isEmpty) || (model.latestLoading && !model.latest.isEmpty) {
                refreshLine
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .task { await model.start() }
    }

    // MARK: - Header

    private var header: some View {
        HStack(alignment: .center, spacing: 8) {
            Image(systemName: "book.fill")
                .font(.system(size: 20, weight: .semibold))
                .foregroundStyle(BacalahColor.ember)
                .accessibilityHidden(true)
            Text("Bacalah")
                .font(Font.custom("Manrope-ExtraBold", size: 22, relativeTo: .title2))
                .foregroundStyle(BacalahColor.textPrimary)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 8)
            Button {
                router.selectedTab = .search
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(BacalahColor.textPrimary)
                    .frame(width: 48, height: 48)
                    .background(BacalahColor.ink800, in: Circle())
            }
            .buttonStyle(PressScaleStyle())
            .frame(minWidth: 48, minHeight: 48)
            .accessibilityLabel("Search")
        }
        .padding(.horizontal, 20)
    }

    private var refreshLine: some View {
        Rectangle()
            .fill(BacalahColor.ember)
            .frame(maxWidth: .infinity)
            .frame(height: 2)
            .accessibilityHidden(true)
    }

    private var sectionGap: some View {
        Color.clear.frame(height: 32)
    }

    // MARK: - Continue reading

    private var continueSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Continue reading")
                .padding(.horizontal, 20)
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(model.continueReading, id: \.manga.id) { item in
                        continueCard(item)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollIndicators(.hidden)
            .contentMargins(.horizontal, 20, for: .scrollContent)
            .scrollTargetBehavior(.viewAligned)
        }
    }

    private func continueCard(_ item: IosContinue) -> some View {
        Button {
            router.openReader(mangaId: item.manga.id, chapterId: item.chapterId, page: Int(item.page))
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                CoverImage(url: item.manga.coverUrlLarge, radius: 16)
                    .aspectRatio(3.0 / 4.0, contentMode: .fit)
                    .frame(width: 128, height: 128 * 4.0 / 3.0)
                Text(item.manga.title)
                    .font(BacalahFont.body.weight(.semibold))
                    .foregroundStyle(BacalahColor.textPrimary)
                    .lineLimit(2, reservesSpace: true)
                    .multilineTextAlignment(.leading)
                    .padding(.top, 8)
                Text(IosFormat.shared.continueProgress(chapterNumber: item.chapterNumber, page: item.page))
                    .font(BacalahFont.caption)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .lineLimit(1)
                    .padding(.top, 4)
            }
            .frame(width: 128, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
        .contextMenu {
            Button(role: .destructive) {
                model.removeHistory(item.manga.id)
            } label: {
                Text("Remove from history")
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }

    // MARK: - Trending today

    private var activeIndex: Int {
        guard let scrolledID, let index = model.popular.firstIndex(where: { $0.id == scrolledID }) else { return 0 }
        return index
    }

    @ViewBuilder
    private var trendingSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading("Trending today")
                .padding(.horizontal, 20)
            if model.popular.isEmpty && model.popularLoading {
                trendingSkeleton
            } else if model.popular.isEmpty {
                if let error = model.popularError {
                    ErrorStrip(message: error) {
                        Task { await model.retryPopular() }
                    }
                    .padding(.horizontal, 20)
                } else {
                    Text("Nothing trending right now.")
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .padding(.horizontal, 20)
                }
            } else {
                trendingCarousel
            }
        }
    }

    private var trendingSkeleton: some View {
        VStack(alignment: .leading, spacing: 12) {
            SkeletonBox(cornerRadius: 24)
                .aspectRatio(16.0 / 10.0, contentMode: .fit)
                .padding(.leading, 20)
                .padding(.trailing, 56)
            HStack(spacing: 6) {
                SkeletonBox(cornerRadius: 3).frame(width: 18, height: 6)
                SkeletonBox(cornerRadius: 3).frame(width: 6, height: 6)
                SkeletonBox(cornerRadius: 3).frame(width: 6, height: 6)
            }
            .frame(maxWidth: .infinity)
        }
        .accessibilityHidden(true)
    }

    private var trendingCarousel: some View {
        VStack(spacing: 12) {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 12) {
                    ForEach(model.popular, id: \.id) { manga in
                        trendingCard(manga)
                            .id(manga.id)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollIndicators(.hidden)
            .contentMargins(.horizontal, 20, for: .scrollContent)
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $scrolledID)
            .animation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial, value: scrolledID)
            if model.popular.count > 1 {
                pageDots
            }
        }
    }

    private func trendingCard(_ manga: IosManga) -> some View {
        HeroCard(manga: manga, zoom: zoom) {
            router.openDetails(
                manga.id,
                transitionID: Router.coverTransitionID(surface: "trending", mangaId: manga.id)
            )
        }
        .containerRelativeFrame(.horizontal) { length, _ in
            max(length - 76, 200)
        }
    }

    private var pageDots: some View {
        HStack(spacing: 6) {
            ForEach(model.popular.indices, id: \.self) { index in
                Capsule()
                    .fill(index == activeIndex ? BacalahColor.ember : BacalahColor.textTertiary)
                    .frame(width: index == activeIndex ? 18 : 6, height: 6)
                    .animation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial, value: activeIndex)
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Page \(min(activeIndex + 1, model.popular.count)) of \(model.popular.count)")
    }

    // MARK: - Latest updates

    @ViewBuilder
    private var latestSection: some View {
        VStack(alignment: .leading, spacing: 16) {
            SectionHeading("Latest updates")
                .padding(.horizontal, 20)
            if model.latest.isEmpty && model.latestLoading {
                latestSkeletons
            } else {
                if model.latestError != nil && model.latest.isEmpty {
                    ErrorStrip(message: model.latestError ?? "Something went wrong. Try again.") {
                        Task { await model.retryLatest() }
                    }
                    .padding(.horizontal, 20)
                }
                LazyVStack(alignment: .leading, spacing: 16) {
                    ForEach(model.latest, id: \.manga.id) { item in
                        latestRow(item)
                    }
                }
                if !model.latest.isEmpty {
                    latestFooter
                }
            }
        }
    }

    private var latestSkeletons: some View {
        VStack(alignment: .leading, spacing: 16) {
            ForEach(0..<5, id: \.self) { _ in
                HStack(alignment: .top, spacing: 12) {
                    SkeletonBox(cornerRadius: 10)
                        .frame(width: 56, height: 80)
                    VStack(alignment: .leading, spacing: 12) {
                        SkeletonBox(cornerRadius: 6)
                            .frame(width: 200, height: 18)
                        SkeletonBox(cornerRadius: 6)
                            .frame(width: 112, height: 14)
                    }
                    .padding(.top, 8)
                }
                .padding(.horizontal, 20)
            }
        }
        .accessibilityHidden(true)
    }

    private func latestRow(_ item: IosLatestUpdate) -> some View {
        Button {
            router.openDetails(
                item.manga.id,
                transitionID: Router.coverTransitionID(surface: "latest", mangaId: item.manga.id)
            )
        } label: {
            HStack(alignment: .top, spacing: 12) {
                CoverImage(url: item.manga.coverUrl, radius: 10)
                    .frame(width: 56, height: 80)
                    .matchedTransitionSource(
                        id: Router.coverTransitionID(surface: "latest", mangaId: item.manga.id),
                        in: zoom
                    )
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.manga.title)
                        .font(BacalahFont.headline)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(updateLine(item))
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
        .onAppear {
            let count = model.latest.count
            if let index = model.latest.firstIndex(where: { $0.manga.id == item.manga.id }), index >= count - 4 {
                Task { await model.loadMore() }
            }
        }
    }

    @ViewBuilder
    private var latestFooter: some View {
        if let error = model.latestError, !model.latestLoading, !model.latestLoadingMore {
            ErrorStrip(message: error) {
                Task {
                    if model.latestHasMore { await model.loadMore() } else { await model.retryLatest() }
                }
            }
            .padding(.horizontal, 20)
        } else if let pagingError = model.latestPagingError, !model.latest.isEmpty {
            ErrorStrip(message: pagingError) {
                Task { await model.loadMore() }
            }
            .padding(.horizontal, 20)
        } else if model.latestLoadingMore {
            ProgressView()
                .tint(BacalahColor.ember)
                .frame(maxWidth: .infinity)
                .padding(.top, 4)
                .accessibilityLabel("Loading more")
        } else if !model.latestHasMore {
            Text("You're all caught up")
                .font(BacalahFont.caption)
                .foregroundStyle(BacalahColor.textTertiary)
                .frame(maxWidth: .infinity)
                .padding(.top, 4)
        }
    }

    private func updateLine(_ item: IosLatestUpdate) -> String {
        IosFormat.shared.latestUpdateLine(
            chapterNumber: item.chapterNumber,
            chapterPublishAtMillis: item.chapterPublishAtMillis,
            mangaUpdatedAtMillis: item.manga.updatedAtMillis,
            nowMillis: nowMillis
        )
    }
}

/// One Trending today hero: a 16:10 cover cropped from the top, a bottom Ink 950 scrim and the meta panel.
private struct HeroCard: View {
    let manga: IosManga
    let zoom: Namespace.ID
    let onTap: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var authors: String {
        manga.authors.filter { !$0.isEmpty }.joined(separator: ", ")
    }

    private var genres: [IosTag] {
        let genreTags = manga.tags.filter { $0.group == "genre" }
        return Array((genreTags.isEmpty ? manga.tags : genreTags).prefix(2))
    }

    var body: some View {
        Button(action: onTap) {
            ZStack(alignment: .bottomLeading) {
                CoverImage(url: manga.coverUrlLarge, radius: 24, alignment: .top)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .matchedTransitionSource(
                        id: Router.coverTransitionID(surface: "trending", mangaId: manga.id),
                        in: zoom
                    )
                LinearGradient(
                    stops: [
                        .init(color: .clear, location: 0),
                        .init(color: BacalahColor.ink950.opacity(0.72), location: 0.16),
                        .init(color: BacalahColor.ink950.opacity(0.94), location: 0.40),
                        .init(color: BacalahColor.ink950, location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .allowsHitTesting(false)
                meta
            }
            .aspectRatio(16.0 / 10.0, contentMode: .fit)
            .background(BacalahColor.ink800, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
        .scrollTransition(.interactive) { content, phase in
            let scale = Self.scale(for: phase, reduceMotion: reduceMotion)
            let opacity = Self.opacity(for: phase, reduceMotion: reduceMotion)
            return content
                .scaleEffect(scale)
                .opacity(opacity)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
        .accessibilityAddTraits(.isButton)
    }

    /// Off-centre cards sit at 0.94 scale and 0.85 opacity; Reduce Motion keeps them at rest. The transition closure
    /// is `@Sendable` and nonisolated, so it reads the main-actor `reduceMotion` value from its captured `self`/local
    /// and calls `nonisolated static` helpers — it never calls a main-actor method or captures one in an autoclosure.
    private nonisolated static func scale(for phase: ScrollTransitionPhase, reduceMotion: Bool) -> CGFloat {
        phase.isIdentity || reduceMotion ? 1 : 0.94
    }

    private nonisolated static func opacity(for phase: ScrollTransitionPhase, reduceMotion: Bool) -> Double {
        phase.isIdentity || reduceMotion ? 1 : 0.85
    }

    private var meta: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(manga.title)
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
            if !authors.isEmpty {
                Text(authors)
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .lineLimit(1)
                    .padding(.top, 4)
            }
            if !genres.isEmpty {
                HStack(spacing: 8) {
                    ForEach(genres, id: \.id) { tag in
                        HeroTagPill(text: tag.name)
                    }
                }
                .padding(.top, 8)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
    }

    private var accessibilityText: String {
        [manga.title, authors, genres.map(\.name).joined(separator: ", ")]
            .filter { !$0.isEmpty }
            .joined(separator: ". ")
    }
}

/// Non-interactive tag chip drawn over the hero scrim.
private struct HeroTagPill: View {
    let text: String

    var body: some View {
        Text(text)
            .font(BacalahFont.label)
            .foregroundStyle(BacalahColor.textPrimary)
            .lineLimit(1)
            .padding(.horizontal, 12)
            .padding(.vertical, 4)
            .frame(minHeight: 28)
            .background(BacalahColor.ink800, in: Capsule())
    }
}

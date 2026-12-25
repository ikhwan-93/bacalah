import SwiftUI
import UIKit
import Core

private struct VerticalFramesPreferenceKey: PreferenceKey {
    static var defaultValue: [Int: CGRect] { [:] }
    static func reduce(value: inout [Int: CGRect], nextValue: () -> [Int: CGRect]) {
        value.merge(nextValue()) { _, new in new }
    }
}

private struct VerticalViewportMidYPreferenceKey: PreferenceKey {
    static var defaultValue: CGFloat { 0 }
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = nextValue()
    }
}

/// Full-screen reader presented above the tabs. No chrome on entry; pages load from local `ReaderRepository` files.
struct ReaderView: View {
    let api: IosApi
    let target: ReaderTarget
    let onClose: () -> Void

    @State private var model: ReaderModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase

    @State private var selectedDisplay = 0
    @State private var selectionInitialized = false
    @State private var showPagePill = false
    @State private var pillScaleUp = false
    @State private var pillTask: Task<Void, Never>? = nil
    @State private var pillScaleTask: Task<Void, Never>? = nil
    @State private var verticalScrollRequest: Int? = nil
    @State private var visibleVerticalID: Int? = nil
    @State private var verticalPositioned = false
    @State private var verticalFrames: [Int: CGRect] = [:]
    @State private var verticalViewportMidY: CGFloat = 0
    @State private var zoomResetToken = 0

    init(api: IosApi, target: ReaderTarget, onClose: @escaping () -> Void) {
        self.api = api
        self.target = target
        self.onClose = onClose
        _model = MainActor.assumeIsolated {
            State(initialValue: ReaderModel(api: api, target: target))
        }
    }

    private var isRTL: Bool {
        model.direction == ReadingDirection.rightToLeft
    }

    private var displayCount: Int {
        max(model.pageCount + 1, 1)
    }

    var body: some View {
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()
            screenContent
            if model.phase == .ready {
                chromeOverlay
                pagePillOverlay
                chapterToastOverlay
            }
        }
        .statusBarHidden(true)
        .persistentSystemOverlays(.hidden)
        .preferredColorScheme(.dark)
        .animation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial, value: model.chromeVisible)
        .animation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.effects, value: model.chapterToastVisible)
        .task { await model.start() }
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
        }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
            model.saveProgress(model.currentPage)
            model.stop()
            pillTask?.cancel()
            pillScaleTask?.cancel()
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase != .active {
                model.saveProgress(model.currentPage)
            }
        }
        .onChange(of: model.currentPage) { _, newPage in
            guard model.phase == .ready, model.direction != ReadingDirection.vertical else { return }
            let targetDisplay = displayIndex(forReading: newPage, count: displayCount, rtl: isRTL)
            if selectedDisplay != targetDisplay { selectedDisplay = targetDisplay }
        }
        .onChange(of: model.direction) { _, _ in
            guard model.phase == .ready, model.direction != ReadingDirection.vertical else { return }
            selectionInitialized = true
            selectedDisplay = displayIndex(forReading: model.currentPage, count: displayCount, rtl: isRTL)
        }
        .onChange(of: model.chapterId) { _, _ in
            verticalPositioned = false
            visibleVerticalID = model.currentPage
        }
        .onChange(of: model.pageTurnToken) { _, _ in
            flashPagePill()
        }
    }

    // MARK: - Top-level phases

    @ViewBuilder
    private var screenContent: some View {
        switch model.phase {
        case .loading:
            loadingState
        case .ready:
            readyContent
                .id(model.chapterId)
                .transition(
                    reduceMotion
                        ? AnyTransition.opacity
                        : AnyTransition.asymmetric(
                            insertion: .move(edge: model.direction == ReadingDirection.leftToRight ? .trailing : .leading)
                                .combined(with: .opacity),
                            removal: .move(edge: model.direction == ReadingDirection.leftToRight ? .leading : .trailing)
                                .combined(with: .opacity)
                        )
                )
                .animation(reduceMotion ? BacalahMotion.reduced : .easeOut(duration: 0.22), value: model.chapterId)
        case .external(let url):
            externalState(url: url)
        case .unavailable:
            unavailableState
        case .failed(let message):
            failedState(message: message)
        }
    }

    private var loadingState: some View {
        ZStack(alignment: .topLeading) {
            SkeletonBox(cornerRadius: 16)
                .padding(.horizontal, 20)
                .padding(.vertical, 32)
                .accessibilityHidden(true)
            backButtonLabel
                .padding(.horizontal, 20)
                .padding(.top, 8)
        }
    }

    private func externalState(url rawURL: String?) -> some View {
        ZStack(alignment: .topLeading) {
            VStack(spacing: 12) {
                Spacer()
                EmptyStateView(
                    title: "Read on MangaDex",
                    message: "This chapter isn’t available inside Bacalah. Open it on MangaDex to read it in your browser."
                )
                Link("Open on MangaDex", destination: resolveExternalURL(rawURL))
                    .buttonStyle(PrimaryButtonStyle())
                    .padding(.top, 8)
                Button("Back") { closeReader() }
                    .buttonStyle(PressScaleStyle())
                    .font(BacalahFont.label)
                    .foregroundStyle(BacalahColor.textPrimary)
                    .padding(.horizontal, 24)
                    .frame(minHeight: 48)
                    .background(BacalahColor.ink800, in: Capsule())
                Spacer()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            backButtonLabel
                .padding(.horizontal, 20)
                .padding(.top, 8)
        }
    }

    private var unavailableState: some View {
        ZStack(alignment: .topLeading) {
            VStack(spacing: 12) {
                Spacer()
                EmptyStateView(
                    title: "Chapter unavailable",
                    message: "This chapter was deleted or isn’t available. It’s no longer in the reader."
                )
                Link("Open on MangaDex", destination: resolveExternalURL(nil))
                    .buttonStyle(PrimaryButtonStyle())
                    .padding(.top, 8)
                Button("Back") { closeReader() }
                    .buttonStyle(PressScaleStyle())
                    .font(BacalahFont.label)
                    .foregroundStyle(BacalahColor.textPrimary)
                    .padding(.horizontal, 24)
                    .frame(minHeight: 48)
                    .background(BacalahColor.ink800, in: Capsule())
                Spacer()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            backButtonLabel
                .padding(.horizontal, 20)
                .padding(.top, 8)
        }
    }

    private func failedState(message: String) -> some View {
        ZStack(alignment: .topLeading) {
            VStack(spacing: 8) {
                Spacer()
                EmptyStateView(
                    title: "Couldn’t open chapter",
                    message: message,
                    actionLabel: "Retry",
                    action: { Task { await model.retry() } }
                )
                Button("Back") { closeReader() }
                    .buttonStyle(PressScaleStyle())
                    .font(BacalahFont.label)
                    .foregroundStyle(BacalahColor.textPrimary)
                    .padding(.horizontal, 24)
                    .frame(minHeight: 48)
                    .background(BacalahColor.ink800, in: Capsule())
                    .padding(.top, 4)
                Spacer()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            backButtonLabel
                .padding(.horizontal, 20)
                .padding(.top, 8)
        }
    }

    private var backButtonLabel: some View {
        Button {
            closeReader()
        } label: {
            Image(systemName: "chevron.left")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(BacalahColor.textPrimary)
                .frame(width: 48, height: 48)
                .background(BacalahColor.ink800, in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityLabel("Back")
    }

    private func closeReader() {
        model.saveProgress(model.currentPage)
        onClose()
    }

    private func resolveExternalURL(_ raw: String?) -> URL {
        if let raw, !raw.isEmpty, let url = URL(string: raw) { return url }
        return URL(string: "https://mangadex.org/chapter/\(model.chapterId)") ?? URL(string: "https://mangadex.org")!
    }

    // MARK: - Ready content (paged / vertical)

    @ViewBuilder
    private var readyContent: some View {
        if model.direction == ReadingDirection.vertical {
            verticalReader
        } else {
            pagedReader
        }
    }

    private var tabSelection: Binding<Int> {
        Binding(
            get: {
                if !selectionInitialized {
                    return displayIndex(forReading: model.currentPage, count: displayCount, rtl: isRTL)
                }
                return selectedDisplay
            },
            set: { newValue in
                selectionInitialized = true
                selectedDisplay = newValue
            }
        )
    }

    private var pagedReader: some View {
        TabView(selection: tabSelection) {
            ForEach(Array(0..<displayCount), id: \.self) { displayIdx in
                let r = readingIndex(forDisplay: displayIdx, count: displayCount, rtl: isRTL)
                pagedSlot(forReading: r)
                    .tag(displayIdx)
            }
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
        .scrollDisabled(model.zoomed)
        .ignoresSafeArea()
        .onAppear {
            let d = displayIndex(forReading: model.currentPage, count: displayCount, rtl: isRTL)
            selectionInitialized = true
            if selectedDisplay != d { selectedDisplay = d }
        }
        .onChange(of: selectedDisplay) { _, newDisplay in
            guard model.phase == .ready, model.direction != ReadingDirection.vertical else { return }
            model.onPageSettled(readingIndex(forDisplay: newDisplay, count: displayCount, rtl: isRTL))
        }
    }

    @ViewBuilder
    private func pagedSlot(forReading r: Int) -> some View {
        if r < model.pageCount {
            GeometryReader { geo in
                ZStack {
                    if let image = model.pageImages[r] {
                        ZoomablePageView(
                            image: image,
                            zoomEnabled: model.zoomed,
                            zoomResetToken: zoomResetToken,
                            onSingleTap: { x, width in
                                if model.zoomed {
                                    model.toggleChrome()
                                } else {
                                    handlePagedTap(x: x, width: width)
                                }
                            },
                            onHorizontalFling: { fling in
                                let forward = isRTL ? fling > 0 : fling < 0
                                stepPage(by: forward ? 1 : -1)
                            },
                            onZoomChange: { zoomed in model.setZoomed(zoomed) }
                        )
                        .id("\(model.chapterId)-\(r)-\(isRTL ? "rtl" : "ltr")")
                    } else {
                        ZStack {
                            BacalahColor.ink950
                            Color.clear
                                .contentShape(Rectangle())
                                .gesture(
                                    SpatialTapGesture()
                                        .onEnded { value in
                                            handlePagedTap(x: value.location.x, width: geo.size.width)
                                        }
                                )
                            if model.failedPages.contains(r) {
                                failedPageCard(index: r)
                            } else {
                                SkeletonBox(cornerRadius: 12)
                                    .padding(24)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                                    .allowsHitTesting(false)
                            }
                        }
                    }
                }
            }
            .background(BacalahColor.ink950)
            .ignoresSafeArea()
            .accessibilityLabel("Page \(r + 1) of \(model.pageCount)")
            .accessibilityAction(named: "Next page") { goToReading(r + 1) }
            .accessibilityAction(named: "Previous page") { goToReading(r - 1) }
        } else {
            ZStack {
                BacalahColor.ink950
                endCard
                    .padding(.horizontal, 20)
            }
            .accessibilityAction(named: "Previous page") { goToReading(r - 1) }
        }
    }

    private func failedPageCard(index: Int) -> some View {
        Button {
            model.retryPage(index)
        } label: {
            VStack(spacing: 8) {
                Image(systemName: "arrow.clockwise")
                    .font(.system(size: 22, weight: .medium))
                    .foregroundStyle(BacalahColor.textSecondary)
                Text("Tap to retry")
                    .font(BacalahFont.label)
                    .foregroundStyle(BacalahColor.textPrimary)
                if let detail = model.pageErrors[index], !detail.isEmpty {
                    Text(detail)
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textTertiary)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                }
            }
            .padding(20)
            .frame(maxWidth: 280)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityLabel("Page \(index + 1) failed to load. Tap to retry")
    }

    private var verticalReader: some View {
        ScrollViewReader { proxy in
            ScrollView(.vertical) {
                LazyVStack(spacing: 0) {
                    ForEach(0..<model.pageCount, id: \.self) { index in
                        verticalSlot(forReading: index)
                            .id(index)
                            .background(
                                GeometryReader { geo in
                                    Color.clear
                                        .preference(
                                            key: VerticalFramesPreferenceKey.self,
                                            value: [index: geo.frame(in: .named("verticalReaderSpace"))]
                                        )
                                        .allowsHitTesting(false)
                                }
                            )
                    }
                    endCard
                        .id(model.pageCount)
                        .padding(.top, 40)
                        .padding(.bottom, 80)
                        .padding(.horizontal, 20)
                }
                .scrollTargetLayout()
            }
            .coordinateSpace(name: "verticalReaderSpace")
            .scrollPosition(id: $visibleVerticalID)
            .scrollIndicators(.hidden)
            .background(BacalahColor.ink950)
            .ignoresSafeArea()
            .overlay(
                GeometryReader { geo in
                    Color.clear
                        .preference(
                            key: VerticalViewportMidYPreferenceKey.self,
                            value: geo.frame(in: .named("verticalReaderSpace")).midY
                        )
                        .allowsHitTesting(false)
                }
                .allowsHitTesting(false)
            )
            .onAppear {
                jumpToVerticalStart(proxy: proxy)
            }
            .onPreferenceChange(VerticalFramesPreferenceKey.self) { frames in
                verticalFrames = frames
                updateVerticalCentrePage()
            }
            .onPreferenceChange(VerticalViewportMidYPreferenceKey.self) { midY in
                verticalViewportMidY = midY
                updateVerticalCentrePage()
            }
            .onChange(of: verticalPositioned) { _, positioned in
                if positioned { updateVerticalCentrePage() }
            }
            .onChange(of: verticalScrollRequest) { _, requested in
                guard let target = requested else { return }
                model.setZoomed(false)
                withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial) {
                    proxy.scrollTo(target, anchor: .top)
                }
                verticalScrollRequest = nil
            }
            .onChange(of: model.startPageToken) { _, _ in
                guard model.direction == ReadingDirection.vertical else { return }
                jumpToVerticalStart(proxy: proxy)
            }
        }
    }

    /// Picks the page covering the viewport centre (nearest page centre if mid-point lands in a gap) and records it.
    /// Gated on `verticalPositioned` so initial restore can never be overwritten before the jump to the saved page lands.
    private func updateVerticalCentrePage() {
        guard verticalPositioned,
              model.direction == ReadingDirection.vertical,
              model.phase == .ready,
              model.pageCount > 0 else { return }
        let midY = verticalViewportMidY
        var centreMatch: Int? = nil
        var nearestIndex: Int? = nil
        var nearestDistance: CGFloat = .greatestFiniteMagnitude
        for (index, rect) in verticalFrames {
            guard index >= 0, index < model.pageCount else { continue }
            if rect.minY <= midY && midY <= rect.maxY {
                centreMatch = centreMatch.map { min($0, index) } ?? index
            }
            let distance = abs(rect.midY - midY)
            if distance < nearestDistance {
                nearestDistance = distance
                nearestIndex = index
            }
        }
        let target = centreMatch ?? nearestIndex
        guard let target, target != model.currentPage else { return }
        model.onPageSettled(target)
    }

    /// Non-animated jump to `model.currentPage` on vertical entry or start-page resolution. Keeps
    /// `verticalPositioned` false until the jump lands so the initial item-0 layout can never call
    /// `onPageSettled(0)` and overwrite saved progress.
    private func jumpToVerticalStart(proxy: ScrollViewProxy) {
        verticalPositioned = false
        verticalFrames = [:]
        let target = min(max(model.currentPage, 0), max(model.pageCount, 0))
        visibleVerticalID = target
        DispatchQueue.main.async {
            withAnimation(nil) {
                proxy.scrollTo(target, anchor: .top)
            }
            visibleVerticalID = target
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) {
            withAnimation(nil) {
                proxy.scrollTo(target, anchor: .top)
            }
            visibleVerticalID = target
            verticalPositioned = true
        }
    }

    @ViewBuilder
    private func verticalSlot(forReading index: Int) -> some View {
        if let image = model.pageImages[index] {
            Image(uiImage: image)
                .resizable()
                .aspectRatio(contentMode: .fit)
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
                .onTapGesture { model.toggleChrome() }
                .accessibilityAction(named: "Next page") { goToReading(index + 1) }
                .accessibilityAction(named: "Previous page") { goToReading(index - 1) }
        } else if model.failedPages.contains(index) {
            VStack(spacing: 12) {
                failedPageCard(index: index)
            }
            .padding(.vertical, 24)
            .frame(maxWidth: .infinity)
            .background(BacalahColor.ink950)
            .contentShape(Rectangle())
            .onTapGesture { model.toggleChrome() }
        } else {
            SkeletonBox(cornerRadius: 0)
                .frame(maxWidth: .infinity)
                .frame(height: 560)
                .onAppear { model.loadPageIfNeeded(index) }
                .onTapGesture { model.toggleChrome() }
        }
    }

    // MARK: - Navigation actions

    private func handlePagedTap(x: CGFloat, width: CGFloat) {
        switch pagedTap(x: x, width: width, direction: model.direction) {
        case .next:
            stepPage(by: 1)
        case .previous:
            stepPage(by: -1)
        case .toggleChrome:
            model.toggleChrome()
        }
    }

    private func stepPage(by delta: Int) {
        goToReading(min(max(model.currentPage + delta, 0), model.pageCount))
    }

    private func goToReading(_ targetReading: Int) {
        guard model.pageCount > 0 else { return }
        let clamped = min(max(targetReading, 0), model.pageCount)
        if clamped != model.currentPage || model.zoomed {
            model.setZoomed(false)
            zoomResetToken += 1
        }
        if model.direction == ReadingDirection.vertical {
            verticalScrollRequest = clamped
            model.onPageSettled(clamped)
        } else {
            withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.handoff) {
                selectionInitialized = true
                selectedDisplay = displayIndex(forReading: clamped, count: displayCount, rtl: isRTL)
            }
            model.onPageSettled(clamped)
        }
    }

    private func flashPagePill() {
        guard model.phase == .ready, model.pageTurnToken > 0 else { return }
        withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial) {
            showPagePill = true
        }
        pillScaleTask?.cancel()
        if reduceMotion {
            pillScaleUp = false
        } else {
            withAnimation(BacalahMotion.press) { pillScaleUp = true }
            pillScaleTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: 120_000_000)
                guard !Task.isCancelled else { return }
                withAnimation(BacalahMotion.spatial) { pillScaleUp = false }
            }
        }
        pillTask?.cancel()
        pillTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_400_000_000)
            guard !Task.isCancelled else { return }
            withAnimation(BacalahMotion.effects) {
                showPagePill = false
            }
        }
    }

    // MARK: - Chrome

    private var modeLabel: String {
        if model.direction == ReadingDirection.rightToLeft { return "Right to left" }
        if model.direction == ReadingDirection.leftToRight { return "Left to right" }
        return "Vertical"
    }

    private var modeIcon: String {
        if model.direction == ReadingDirection.rightToLeft { return "arrow.left.arrow.right" }
        if model.direction == ReadingDirection.leftToRight { return "book" }
        return "rectangle.grid.1x2"
    }

    private var readerChapterLabel: String {
        let ch = model.chapter
        var parts: [String] = []
        if let volume = ch?.volume, !volume.isEmpty { parts.append("Vol. \(volume)") }
        if let number = ch?.number, !number.isEmpty {
            parts.append("Ch. \(number)")
        } else {
            parts.append("Oneshot")
        }
        return parts.joined(separator: " ")
    }

    private var pageIndicatorText: String {
        "\(min(model.currentPage + 1, max(model.pageCount, 1))) / \(max(model.pageCount, 1))"
    }

    @ViewBuilder
    private var chromeOverlay: some View {
        if model.chromeVisible {
            VStack(spacing: 0) {
                GlassEffectContainer {
                    topChromeBar
                }
                .transition(.opacity.combined(with: .offset(y: reduceMotion ? 0 : -12)))
                Spacer(minLength: 0)
                bottomChromeBar
                    .transition(.opacity.combined(with: .offset(y: reduceMotion ? 0 : 12)))
            }
            .padding(.horizontal, 12)
            .padding(.top, 4)
            .padding(.bottom, 4)
        }
    }

    private var topChromeBar: some View {
        GlassSurface(cornerRadius: 24) {
            HStack(spacing: 12) {
                Button {
                    model.saveProgress(model.currentPage)
                    onClose()
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(BacalahColor.textPrimary)
                        .frame(width: 48, height: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScaleStyle())
                .accessibilityLabel("Back")

                VStack(alignment: .leading, spacing: 2) {
                    Text(readerChapterLabel)
                        .font(BacalahFont.label)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .lineLimit(1)
                    if let title = model.chapter?.title, !title.isEmpty {
                        Text(title)
                            .font(BacalahFont.body)
                            .foregroundStyle(BacalahColor.textPrimary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Spacer(minLength: 8)
                modeButton
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
        }
    }

    private var bottomChromeBar: some View {
        GlassSurface(cornerRadius: 24) {
            HStack(spacing: 8) {
                Text(pageIndicatorText)
                    .font(BacalahFont.label)
                    .foregroundStyle(BacalahColor.textPrimary)
                    .monospacedDigit()
                    .lineLimit(1)
                    .frame(minWidth: 52, alignment: .leading)

                Slider(value: sliderBinding, in: 0...Double(max(model.pageCount - 1, 1)), step: 1)
                    .tint(BacalahColor.emberBright)
                    .accessibilityLabel("Page position")
                    .accessibilityValue("\(min(model.currentPage + 1, max(model.pageCount, 1))) of \(model.pageCount)")

                modeButton
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 12)
        }
    }

    private var sliderBinding: Binding<Double> {
        Binding(
            get: { Double(min(model.currentPage, max(model.pageCount - 1, 0))) },
            set: { newValue in
                model.pokeChrome()
                goToReading(Int(newValue.rounded()))
            }
        )
    }

    private var modeButton: some View {
        Button {
            model.pokeChrome()
            Task { await model.cycleDirection() }
        } label: {
            Image(systemName: modeIcon)
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(BacalahColor.textPrimary)
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityLabel("Reading mode: \(modeLabel)")
    }

    private var pagePillOverlay: some View {
        VStack {
            Spacer(minLength: 0)
            if showPagePill && model.phase == .ready {
                GlassSurface(cornerRadius: 20) {
                    Text(pageIndicatorText)
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .monospacedDigit()
                        .lineLimit(1)
                        .padding(.horizontal, 16)
                        .frame(height: 40)
                }
                .scaleEffect(reduceMotion ? 1 : (pillScaleUp ? 1.08 : 1))
                .padding(.bottom, model.chromeVisible ? 108 : 28)
                .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .allowsHitTesting(false)
    }

    private var chapterToastOverlay: some View {
        VStack {
            Text(IosFormat.shared.chapterHeading(volume: model.chapter?.volume, number: model.chapter?.number, title: model.chapter?.title))
                .font(BacalahFont.body)
                .lineLimit(2)
                .foregroundStyle(BacalahColor.textPrimary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .background(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(BacalahColor.ink900)
                )
                .padding(.horizontal, 24)
                .padding(.top, 72)
            Spacer(minLength: 0)
        }
        .opacity(model.chapterToastVisible && model.phase == .ready ? 1 : 0)
        .allowsHitTesting(false)
    }

    // MARK: - End card

    private func nextChapterLabel(_ next: IosChapter) -> String {
        var parts: [String] = []
        if let volume = next.volume, !volume.isEmpty { parts.append("Vol. \(volume)") }
        if let number = next.number, !number.isEmpty {
            parts.append("Ch. \(number)")
        } else {
            parts.append("Oneshot")
        }
        return parts.joined(separator: " ")
    }

    private var endCard: some View {
        GlassSurface(cornerRadius: 24) {
            VStack(alignment: .leading, spacing: 16) {
                Text("End of \(IosFormat.shared.chapterShort(number: model.chapter?.number))")
                    .font(BacalahFont.title)
                    .foregroundStyle(BacalahColor.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)

                if let next = model.nextChapter {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(nextChapterLabel(next))
                            .font(BacalahFont.label)
                            .foregroundStyle(BacalahColor.ember)
                            .lineLimit(1)
                        if let title = next.title, !title.isEmpty {
                            Text(title)
                                .font(BacalahFont.headline)
                                .foregroundStyle(BacalahColor.textPrimary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }

                    if let error = model.nextChapterError {
                        Text(error)
                            .font(BacalahFont.caption)
                            .foregroundStyle(BacalahColor.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    Button {
                        Task { await model.nextChapter() }
                    } label: {
                        Text(model.isSwappingChapter ? "Opening next chapter…" : "Next chapter")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(model.isSwappingChapter)
                } else if !model.nextChapterLoaded {
                    VStack(spacing: 12) {
                        SkeletonBox(cornerRadius: 6).frame(height: 20)
                        SkeletonBox(cornerRadius: 24).frame(height: 48)
                    }
                    .padding(.top, 4)
                } else {
                    Text(model.nextChapterLookupFailed ? "Couldn’t check for next chapter" : "You’re up to date")
                        .font(BacalahFont.headline)
                        .foregroundStyle(BacalahColor.textPrimary)
                    Button {
                        closeReader()
                    } label: {
                        Text("Back to details")
                            .font(BacalahFont.label)
                            .foregroundStyle(BacalahColor.textPrimary)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(BacalahColor.ink800, in: Capsule())
                    }
                    .buttonStyle(PressScaleStyle())
                }
            }
            .padding(24)
        }
        .transition(.opacity.combined(with: .offset(y: reduceMotion ? 0 : 24)))
        .accessibilityElement(children: .contain)
    }
}

/// Aspect-fit page with pinch zoom (1–4×), double-tap 1×/2× and pan while zoomed. While at 1× it forwards
/// horizontal paging to `TabView` and single taps to the parent's tap-zone handler.
private struct ZoomablePageView: View {
    let image: UIImage
    let zoomEnabled: Bool
    let zoomResetToken: Int
    let onSingleTap: (CGFloat, CGFloat) -> Void
    let onHorizontalFling: (CGFloat) -> Void
    let onZoomChange: (Bool) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var scale: CGFloat = 1
    @State private var lastScale: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var lastOffset: CGSize = .zero

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Image(uiImage: image)
                    .resizable()
                    .aspectRatio(contentMode: .fit)
                    .scaleEffect(scale)
                    .offset(offset)
                    .frame(width: geo.size.width, height: geo.size.height)
            }
            .frame(width: geo.size.width, height: geo.size.height)
            .contentShape(Rectangle())
            .clipped()
            .gesture(tapGesture(size: geo.size))
            .simultaneousGesture(panGesture(size: geo.size), including: scale > 1 ? .all : .none)
            .simultaneousGesture(magnifyGesture(size: geo.size))
        }
        .onChange(of: zoomEnabled) { _, isZoomed in
            if !isZoomed, scale != 1 { resetZoom() }
        }
        .onChange(of: zoomResetToken) { _, _ in
            scale = 1
            lastScale = 1
            offset = .zero
            lastOffset = .zero
        }
    }

    private func tapGesture(size: CGSize) -> some Gesture {
        SpatialTapGesture(count: 2)
            .exclusively(before: SpatialTapGesture(count: 1))
            .onEnded { result in
                switch result {
                case .first(let value):
                    applyDoubleTap(at: value.location, size: size)
                case .second(let value):
                    onSingleTap(value.location.x, size.width)
                }
            }
    }

    private func magnifyGesture(size: CGSize) -> some Gesture {
        MagnifyGesture()
            .onChanged { value in
                scale = min(4, max(1, lastScale * value.magnification))
            }
            .onEnded { _ in
                let settled = min(4, max(1, scale))
                scale = settled
                lastScale = settled
                if settled <= 1.05 {
                    resetZoom()
                } else {
                    clampOffset(size: size)
                    lastOffset = offset
                    onZoomChange(true)
                }
            }
    }

    private func panGesture(size: CGSize) -> some Gesture {
        DragGesture(minimumDistance: 8)
            .onChanged { value in
                guard scale > 1 else { return }
                offset = CGSize(
                    width: lastOffset.width + value.translation.width,
                    height: lastOffset.height + value.translation.height
                )
            }
            .onEnded { value in
                guard scale > 1 else { return }
                let maxX = size.width * (scale - 1) / 2
                let fling = value.predictedEndTranslation.width - value.translation.width
                let atRightImageEdge = lastOffset.width <= -maxX + 4
                let atLeftImageEdge = lastOffset.width >= maxX - 4
                if (atRightImageEdge && fling < -250) || (atLeftImageEdge && fling > 250) {
                    onHorizontalFling(fling)
                    return
                }
                let settled = boundedOffset(size: size, translation: value.translation)
                withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial) {
                    offset = settled
                }
                lastOffset = settled
            }
    }

    private func clampOffset(size: CGSize, translation: CGSize? = nil) {
        offset = boundedOffset(size: size, translation: translation)
        lastOffset = offset
    }

    private func boundedOffset(size: CGSize, translation: CGSize? = nil) -> CGSize {
        let maxX = size.width * (scale - 1) / 2
        let maxY = size.height * (scale - 1) / 2
        let baseX = translation.map { lastOffset.width + $0.width } ?? offset.width
        let baseY = translation.map { lastOffset.height + $0.height } ?? offset.height
        return CGSize(
            width: min(maxX, max(-maxX, baseX)),
            height: min(maxY, max(-maxY, baseY))
        )
    }

    private func applyDoubleTap(at location: CGPoint, size: CGSize) {
        let target: CGFloat = scale > 1.5 ? 1 : 2
        withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial) {
            scale = target
            lastScale = target
            if target == 1 {
                offset = .zero
                lastOffset = .zero
            } else {
                let maxX = size.width * (target - 1) / 2
                let maxY = size.height * (target - 1) / 2
                let rawX = (size.width / 2 - location.x) * (target - 1)
                let rawY = (size.height / 2 - location.y) * (target - 1)
                offset = CGSize(width: min(maxX, max(-maxX, rawX)), height: min(maxY, max(-maxY, rawY)))
                lastOffset = offset
            }
        }
        onZoomChange(target > 1)
    }

    private func resetZoom() {
        withAnimation(reduceMotion ? BacalahMotion.reduced : BacalahMotion.spatial) {
            scale = 1
            lastScale = 1
            offset = .zero
            lastOffset = .zero
        }
        onZoomChange(false)
    }
}

import Foundation
import SwiftUI
import UIKit
import Core

enum CoverContentMode {
    case fill
    case fit
}

/// Loading phases of `CoverImage`. The associated image is a class, so the enum stays Equatable for `.animation`.
private enum CoverPhase: Equatable {
    case empty
    case loaded(UIImage)
    case failed

    static func == (lhs: CoverPhase, rhs: CoverPhase) -> Bool {
        switch (lhs, rhs) {
        case (.empty, .empty), (.failed, .failed): return true
        case (.loaded(let a), .loaded(let b)): return a === b
        default: return false
        }
    }
}

/// Loads a remote cover with the shared `URLCache` and fades it in over 150 ms. A nil or failed URL draws the book
/// glyph on Ink 800. Covers are clipped to their radius and never bordered.
struct CoverImage: View {
    let url: String?
    var radius: CGFloat = 16
    var contentMode: CoverContentMode = .fill
    var alignment: Alignment = .center

    @State private var phase: CoverPhase = .empty

    init(
        url: String?,
        radius: CGFloat = 16,
        contentMode: CoverContentMode = .fill,
        alignment: Alignment = .center
    ) {
        self.url = url
        self.radius = radius
        self.contentMode = contentMode
        self.alignment = alignment
    }

    var body: some View {
        ZStack {
            switch phase {
            case .loaded(let image):
                Image(uiImage: image)
                    .resizable()
                    .aspectRatio(contentMode: contentMode == .fill ? .fill : .fit)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: alignment)
                    .clipped()
                    .transition(.opacity)
            case .failed:
                placeholder(symbol: "book.closed")
            case .empty:
                placeholder(symbol: nil)
            }
        }
        .animation(BacalahMotion.effects, value: phase)
        .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
        .task(id: url) {
            phase = .empty
            guard let link = url, let parsed = URL(string: link), !link.isEmpty else {
                phase = .failed
                return
            }
            do {
                // URLSession does not throw on non-2xx responses; treat any non-2xx status as a failed cover
                // explicitly so an error body can never be shown as an image.
                var request = URLRequest(url: parsed)
                request.setValue(AppInfo.shared.userAgent(platform: "iOS"), forHTTPHeaderField: "User-Agent")
                let (data, response) = try await URLSession.shared.data(for: request)
                guard !Task.isCancelled else { return }
                let status = (response as? HTTPURLResponse)?.statusCode
                if let status, !(200..<300).contains(status) {
                    phase = .failed
                    return
                }
                if let decoded = UIImage(data: data) {
                    phase = .loaded(decoded)
                } else {
                    phase = .failed
                }
            } catch {
                if !Task.isCancelled {
                    phase = .failed
                }
            }
        }
    }

    private func placeholder(symbol: String?) -> some View {
        ZStack {
            BacalahColor.ink800
            if let symbol {
                Image(systemName: symbol)
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundStyle(BacalahColor.textTertiary)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// A capsule chip. Visual capsule is 40 pt tall inside a 48 pt touch target (4 pt slack top and bottom), so flow rows
/// with 48 pt subview height and 0 pt lineSpacing show an exact 8 pt visible vertical gap alongside 8 pt horizontal
/// spacing. Selected chips are filled Ember with on-ember text; others sit on Ink 800.
struct Pill: View {
    let text: String
    var selected: Bool = false
    var action: (() -> Void)? = nil

    var body: some View {
        if let action {
            Button(action: action) {
                label
                    .frame(maxHeight: 48)
            }
            .buttonStyle(PressScaleStyle())
            .frame(minHeight: 48)
            .contentShape(Rectangle())
            .accessibilityAddTraits(selected ? .isSelected : [])
        } else {
            label
        }
    }

    private var label: some View {
        Text(text)
            .font(BacalahFont.label)
            .foregroundStyle(selected ? BacalahColor.onEmber : BacalahColor.textPrimary)
            .lineLimit(1)
            .padding(.horizontal, 16)
            .frame(height: 40)
            .background(
                selected ? BacalahColor.ember : BacalahColor.ink800,
                in: Capsule()
            )
    }
}

/// Non-interactive tag chip: 28 pt visual height, 12 pt horizontal padding, Ink 800 fill. No outer touch frame —
/// pair with flow layouts using 8 pt spacing in both directions.
struct TagPill: View {
    let text: String

    init(text: String) {
        self.text = text
    }

    var body: some View {
        Text(text)
            .font(BacalahFont.label)
            .foregroundStyle(BacalahColor.textPrimary)
            .lineLimit(1)
            .padding(.horizontal, 12)
            .frame(height: 28)
            .background(BacalahColor.ink800, in: Capsule())
    }
}

extension View {
    /// Keeps numeric columns and changing counters from shifting horizontally as digits change.
    func bacalahTabularDigits() -> some View {
        monospacedDigit()
    }
}

@MainActor
private final class ScreenAwakeCenter {
    static let shared = ScreenAwakeCenter()
    private var count = 0

    func retain() {
        count += 1
        UIApplication.shared.isIdleTimerDisabled = true
    }

    func release() {
        count = max(0, count - 1)
        UIApplication.shared.isIdleTimerDisabled = count > 0
    }
}

private struct KeepScreenAwakeModifier: ViewModifier {
    @State private var holding = false

    func body(content: Content) -> some View {
        content
            .onAppear {
                if !holding {
                    holding = true
                    ScreenAwakeCenter.shared.retain()
                }
            }
            .onDisappear {
                if holding {
                    holding = false
                    ScreenAwakeCenter.shared.release()
                }
            }
    }
}

extension View {
    /// Keeps the screen awake while this view is on screen; ref-counted across overlapping covers.
    func keepScreenAwake() -> some View {
        modifier(KeepScreenAwakeModifier())
    }
}

/// Sentence-case section heading at Headline size.
struct SectionHeading: View {
    let text: String

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        Text(text)
            .font(BacalahFont.headline)
            .foregroundStyle(BacalahColor.textPrimary)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Loading placeholder: an Ink 800 rounded rectangle pulsing between 35 % and 60 % opacity (static when Reduce Motion
/// is on).
struct SkeletonBox: View {
    var cornerRadius: CGFloat = 12

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dim = false

    init(cornerRadius: CGFloat = 12) {
        self.cornerRadius = cornerRadius
    }

    var body: some View {
        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            .fill(BacalahColor.ink800)
            .opacity(reduceMotion ? 0.5 : (dim ? 0.6 : 0.35))
            .onAppear {
                guard !reduceMotion else { return }
                withAnimation(.easeInOut(duration: 1.2).repeatForever(autoreverses: true)) {
                    dim = true
                }
            }
    }
}

/// Inline error strip with one sentence and a "Try again" text button.
struct ErrorStrip: View {
    let message: String
    let onRetry: () -> Void

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            Text(message)
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Try again", action: onRetry)
                .buttonStyle(PressScaleStyle())
                .font(BacalahFont.label)
                .foregroundStyle(BacalahColor.ember)
                .frame(minHeight: 48)
        }
        .padding(.leading, 16)
        .padding(.trailing, 8)
        .padding(.vertical, 4)
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

/// Centered empty state: a display title, an optional supporting line and at most one Ember action button.
struct EmptyStateView: View {
    let title: String
    var message: String? = nil
    var actionLabel: String? = nil
    var action: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 12) {
            Text(title)
                .font(BacalahFont.display)
                .foregroundStyle(BacalahColor.textPrimary)
                .multilineTextAlignment(.center)
            if let message {
                Text(message)
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textSecondary)
                    .multilineTextAlignment(.center)
            }
            if let actionLabel, let action {
                Button(actionLabel, action: action)
                    .buttonStyle(PrimaryButtonStyle())
                    .padding(.top, 8)
            }
        }
        .padding(.horizontal, 32)
        .frame(maxWidth: .infinity)
    }
}

/// A Liquid Glass surface (iOS 26). Reserved for the Details top controls and Reader chrome; list rows, cards and
/// settings rows never use it.
struct GlassSurface<Content: View>: View {
    var cornerRadius: CGFloat = 24
    var circle: Bool = false
    @ViewBuilder var content: () -> Content

    var body: some View {
        if circle {
            content()
                .glassEffect(.regular, in: Circle())
        } else {
            content()
                .glassEffect(.regular, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        }
    }
}

/// Darkens a label to 0.75 opacity on touch-down. Reduce Motion keeps the opacity fade (transform-free feedback).
struct PressScaleStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .opacity(configuration.isPressed ? 0.75 : 1)
            .animation(BacalahMotion.press, value: configuration.isPressed)
    }
}

/// Filled Ember action button with on-ember text (never white on ember).
struct PrimaryButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(BacalahFont.label)
            .foregroundStyle(BacalahColor.onEmber)
            .padding(.horizontal, 20)
            .frame(minHeight: 48)
            .background(
                configuration.isPressed ? BacalahColor.emberBright : BacalahColor.ember,
                in: Capsule()
            )
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.98 : 1)
            .animation(BacalahMotion.press, value: configuration.isPressed)
    }
}

/// On-brand placeholder used by the tab roots until each screen task lands: Ink 950 ground, a section heading and a
/// one-line description.
struct PlaceholderScreen: View {
    let title: String
    let message: String

    var body: some View {
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()
            VStack(alignment: .leading, spacing: 12) {
                SectionHeading(title)
                Text(message)
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textSecondary)
                Spacer()
            }
            .padding(20)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }
}

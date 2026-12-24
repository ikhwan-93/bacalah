import SwiftUI

/// The Bacalah palette (SPEC "Visual language — Palette"). Ember is the only saturated colour in the interface.
enum BacalahColor {
    /// Page ground, reader background.
    static let ink950 = Color(hex: 0x061014)
    /// Raised sections, tonal rows.
    static let ink900 = Color(hex: 0x0B1A1F)
    /// Tonal fill, input fields, chips, image placeholders.
    static let ink800 = Color(hex: 0x10262C)
    /// Radial glow behind hero content.
    static let tealBloom = Color(hex: 0x12343C)
    /// Primary action, active tab, selected chips, ratings.
    static let ember = Color(hex: 0xFA6E4C)
    /// Pressed and hovered ember, progress fills.
    static let emberBright = Color(hex: 0xFF8A6B)
    /// End of ember gradients, depth in the bloom.
    static let emberDeep = Color(hex: 0xC94A2C)
    /// Titles and body on ground.
    static let textPrimary = Color(hex: 0xF2F6F4)
    /// Metadata, supporting lines.
    static let textSecondary = Color(hex: 0xA9B8BA)
    /// Disabled, timestamps on quiet rows.
    static let textTertiary = Color(hex: 0x74888C)
    /// Text and icons on filled ember (never white on ember).
    static let onEmber = Color(hex: 0x160B07)
    /// Top edge of glass, dividers inside glass.
    static let hairline = Color.white.opacity(0.12)
}

extension Color {
    /// Builds an opaque sRGB colour from a 24-bit `0xRRGGBB` value.
    init(hex: UInt32, opacity: Double = 1) {
        let red = Double((hex >> 16) & 0xFF) / 255
        let green = Double((hex >> 8) & 0xFF) / 255
        let blue = Double(hex & 0xFF) / 255
        self.init(.sRGB, red: red, green: green, blue: blue, opacity: opacity)
    }
}

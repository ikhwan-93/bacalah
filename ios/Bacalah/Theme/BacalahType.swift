import SwiftUI

/// The Manrope type scale (SPEC "Visual language — Type"). PostScript names match the bundled `Manrope-*.ttf` files
/// listed in `Info.plist` `UIAppFonts`; `relativeTo:` keeps every style scaling with Dynamic Type.
enum BacalahFont {
    /// 30/36, weight 800. Reader chapter title, empty-state headline.
    static let display = Font.custom("Manrope-ExtraBold", size: 30, relativeTo: .largeTitle)
    /// 22/28, weight 700. Screen titles, details title.
    static let title = Font.custom("Manrope-Bold", size: 22, relativeTo: .title2)
    /// 17/24, weight 700. List row titles, section headings.
    static let headline = Font.custom("Manrope-Bold", size: 17, relativeTo: .headline)
    /// 15/22, weight 500. Descriptions, settings rows.
    static let body = Font.custom("Manrope-Medium", size: 15, relativeTo: .body)
    /// 13/18, weight 600. Buttons, chips, tab labels.
    static let label = Font.custom("Manrope-SemiBold", size: 13, relativeTo: .footnote)
    /// 12/16, weight 500. Timestamps, page counts, helper text.
    static let caption = Font.custom("Manrope-Medium", size: 12, relativeTo: .caption)
}

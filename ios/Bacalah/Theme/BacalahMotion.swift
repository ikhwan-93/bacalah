import SwiftUI

/// The Expressive motion tokens (SPEC "Motion (Expressive)"). Screens read `accessibilityReduceMotion` and replace
/// transforms with a short crossfade when it is on.
enum BacalahMotion {
    /// Standard spatial change (sheets, rows, layout shifts).
    static let spatial = Animation.spring(response: 0.38, dampingFraction: 0.78)
    /// Touch-down press feedback.
    static let press = Animation.snappy(duration: 0.28, extraBounce: 0.06)
    /// Effects: content fades (images, skeletons, chrome).
    static let effects = Animation.easeOut(duration: 0.15)
    /// Large handoff: full-screen / hero-to-details transitions.
    static let handoff = Animation.spring(response: 0.45, dampingFraction: 0.82)

    /// Full-screen reader open/close.
    static let readerHandoff = Animation.spring(response: 0.45, dampingFraction: 0.82)
    /// Crossfade used instead of any transform when Reduce Motion is on (120–150 ms).
    static let reduced = Animation.easeOut(duration: 0.14)
}

import Core
import CoreGraphics

enum ReaderTap {
    case previous, next, toggleChrome
}

/// Maps a tap position in paged mode to a reader action. RTL mirrors LTR horizontally; vertical mode only toggles chrome.
func pagedTap(x: CGFloat, width: CGFloat, direction: ReadingDirection) -> ReaderTap {
    if direction == ReadingDirection.vertical { return .toggleChrome }
    let left = x < width / 3
    let right = x > width * 2 / 3
    if !left && !right { return .toggleChrome }
    if direction == ReadingDirection.rightToLeft { return left ? .next : .previous }
    if direction == ReadingDirection.leftToRight { return right ? .next : .previous }
    return .toggleChrome
}

/// Initial page for a chapter: explicit target page wins, completed chapters restart at 0, otherwise clamped saved page.
func startPage(saved: Int?, completed: Bool, pageCount: Int) -> Int {
    if pageCount <= 0 { return 0 }
    if completed { return 0 }
    guard let saved else { return 0 }
    return min(max(saved, 0), pageCount - 1)
}

/// Maps a reading-order index (0..<count-1, where count-1 is the end card) to its position in the unflipped TabView.
func displayIndex(forReading r: Int, count: Int, rtl: Bool) -> Int {
    guard count > 0 else { return 0 }
    let clamped = min(max(r, 0), count - 1)
    return rtl ? count - 1 - clamped : clamped
}

/// Inverse of `displayIndex(forReading:count:rtl:)`: reading index for a TabView display tag.
func readingIndex(forDisplay d: Int, count: Int, rtl: Bool) -> Int {
    guard count > 0 else { return 0 }
    let clamped = min(max(d, 0), count - 1)
    return rtl ? count - 1 - clamped : clamped
}

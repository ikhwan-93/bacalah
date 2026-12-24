import Foundation
import Core

/// Primary CTA state on the Manga details screen (spec "Manga details", mirrors Android DetailsAction).
enum DetailsAction: Equatable {
    case start(chapterId: String, number: String?)
    case continueReading(chapterId: String, number: String?, page: Int)
    case readAgain(chapterId: String)
    case unavailable
}

extension DetailsAction {
    var label: String {
        switch self {
        case .start:
            return "Start reading"
        case .continueReading(_, let number, _):
            if let number, !number.trimmingCharacters(in: .whitespaces).isEmpty {
                return "Continue \(IosFormat.shared.chapterShort(number: number))"
            }
            return "Continue"
        case .readAgain:
            return "Read again"
        case .unavailable:
            return "No readable chapters"
        }
    }
}

/// Mirrors `ChapterMerger.pick`: among readable chapters only, rank each chapter by the minimum index in
/// `preferredGroups` of any of its group ids (`Int.max` when unranked); first chapter with smallest rank wins.
func pickChapter(_ row: IosChapterRow, preferredGroups: [String]) -> IosChapter? {
    var best: IosChapter?
    var bestRank = Int.max
    for chapter in row.chapters where chapter.readable {
        var rank = Int.max
        for group in chapter.groups {
            if let index = preferredGroups.firstIndex(of: group.id) {
                rank = min(rank, index)
            }
        }
        if best == nil || rank < bestRank {
            best = chapter
            bestRank = rank
        }
    }
    return best
}

/// Resolves the header CTA from merged rows, progress and preferred group order.
/// Precedence: all chosen completed -> Read again; empty progress -> Start; newest progress row -> Continue next
/// (or Read again when finished and nothing follows). Ties on `updatedAtMillis` break deterministically by row order.
func detailsAction(
    rows: [IosChapterRow],
    progress: [String: IosProgress],
    preferredGroups: [String]
) -> DetailsAction {
    var selected: [(row: IosChapterRow, chapter: IosChapter)] = []
    for row in rows {
        if let chosen = pickChapter(row, preferredGroups: preferredGroups) {
            selected.append((row: row, chapter: chosen))
        }
    }
    guard let first = selected.first else { return .unavailable }

    if selected.allSatisfy({ progress[$0.chapter.id]?.completed == true }) {
        return .readAgain(chapterId: first.chapter.id)
    }

    if progress.isEmpty {
        return .start(chapterId: first.chapter.id, number: first.chapter.number)
    }

    var chapterRowIndex: [String: Int] = [:]
    for (index, row) in rows.enumerated() {
        for chapter in row.chapters where chapterRowIndex[chapter.id] == nil {
            chapterRowIndex[chapter.id] = index
        }
    }

    let sortedProgress = progress.values.sorted { lhs, rhs in
        if lhs.updatedAtMillis != rhs.updatedAtMillis {
            return lhs.updatedAtMillis > rhs.updatedAtMillis
        }
        let lhsIndex = chapterRowIndex[lhs.chapterId] ?? Int.max
        let rhsIndex = chapterRowIndex[rhs.chapterId] ?? Int.max
        if lhsIndex != rhsIndex { return lhsIndex < rhsIndex }
        return lhs.chapterId < rhs.chapterId
    }

    guard let last = sortedProgress.first,
          let lastIndex = selected.firstIndex(where: { pair in
              pair.row.chapters.contains { $0.id == last.chapterId }
          }) else {
        return .start(chapterId: first.chapter.id, number: first.chapter.number)
    }

    let current = selected[lastIndex].chapter
    if !last.completed {
        return .continueReading(chapterId: current.id, number: current.number, page: Int(last.page))
    }

    if lastIndex + 1 < selected.count {
        let next = selected[lastIndex + 1].chapter
        return .continueReading(chapterId: next.id, number: next.number, page: 0)
    }

    return .readAgain(chapterId: first.chapter.id)
}

/// Content rating display labels (SPEC / Android labels).
func contentRatingLabel(_ rating: ContentRating) -> String {
    if rating == ContentRating.safe { return "Safe" }
    if rating == ContentRating.suggestive { return "Suggestive" }
    if rating == ContentRating.erotica { return "Erotica" }
    if rating == ContentRating.pornographic { return "Pornographic" }
    return "Unknown"
}

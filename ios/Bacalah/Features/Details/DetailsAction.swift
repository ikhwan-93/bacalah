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

/// Resolves the header CTA from merged rows, progress and preferred group order, mirroring Android `detailsAction`.
/// Precedence: all chosen completed -> Read again; newest unfinished progress row -> Continue that chosen chapter;
/// otherwise Continue the next chosen row after the newest progress row (or Start / Read again when none).
func detailsAction(
    rows: [IosChapterRow],
    progress: [String: IosProgress],
    preferredGroups: [String]
) -> DetailsAction {
    var chosenRows: [(index: Int, row: IosChapterRow, chosen: IosChapter)] = []
    for (index, row) in rows.enumerated() {
        if let chosen = pickChapter(row, preferredGroups: preferredGroups) {
            chosenRows.append((index: index, row: row, chosen: chosen))
        }
    }
    guard let first = chosenRows.first else { return .unavailable }

    if chosenRows.allSatisfy({ progress[$0.chosen.id]?.completed == true }) {
        return .readAgain(chapterId: first.chosen.id)
    }

    var mapped: [(rowIndex: Int, chosen: IosChapter, progress: IosProgress)] = []
    for item in progress.values {
        guard let rowIndex = rows.firstIndex(where: { row in
            row.chapters.contains { $0.id == item.chapterId }
        }), let chosen = pickChapter(rows[rowIndex], preferredGroups: preferredGroups) else {
            continue
        }
        mapped.append((rowIndex: rowIndex, chosen: chosen, progress: item))
    }

    let sortedMapped = mapped.sorted { lhs, rhs in
        if lhs.progress.updatedAtMillis != rhs.progress.updatedAtMillis {
            return lhs.progress.updatedAtMillis > rhs.progress.updatedAtMillis
        }
        if lhs.rowIndex != rhs.rowIndex { return lhs.rowIndex < rhs.rowIndex }
        return lhs.progress.chapterId < rhs.progress.chapterId
    }

    if let unfinished = sortedMapped.first(where: { !$0.progress.completed }) {
        return .continueReading(
            chapterId: unfinished.chosen.id,
            number: rows[unfinished.rowIndex].number,
            page: Int(unfinished.progress.page)
        )
    }

    guard let lastCompleted = sortedMapped.first else {
        return .start(chapterId: first.chosen.id, number: first.row.number)
    }
    guard let next = chosenRows.first(where: { $0.index > lastCompleted.rowIndex }) else {
        return .readAgain(chapterId: first.chosen.id)
    }
    return .continueReading(chapterId: next.chosen.id, number: next.row.number, page: 0)
}

/// Content rating display labels (SPEC / Android labels).
func contentRatingLabel(_ rating: ContentRating) -> String {
    if rating == ContentRating.safe { return "Safe" }
    if rating == ContentRating.suggestive { return "Suggestive" }
    if rating == ContentRating.erotica { return "Erotica" }
    if rating == ContentRating.pornographic { return "Pornographic" }
    return "Unknown"
}

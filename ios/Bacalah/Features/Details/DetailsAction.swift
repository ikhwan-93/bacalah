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
            return "Unavailable"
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

/// Resolves the header CTA from merged rows, progress and preferred group order (shared rule with Android
/// `detailsAction`). Precedence:
/// 1. No readable chosen rows -> `.unavailable` ("Unavailable").
/// 2. Every chosen chapter completed -> `.readAgain` on first chosen chapter ("Read again").
/// 3. Otherwise map progress entries to their merged row's chosen chapter and take the single newest entry
///    (`updatedAt` desc, row index asc tie-break):
///    - newest unfinished and its row is chosen-readable -> `.continueReading` that chapter at its page
///      ("Continue Ch. N", or "Continue" when the number is blank).
///    - newest completed (or its row no longer chosen-readable) -> `.continueReading` the next chosen-readable row
///      after that row at page 0, or `.readAgain` on first chosen chapter when none follows.
/// 4. No mapped progress -> `.start` ("Start reading") on first chosen chapter.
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

    guard let latest = sortedMapped.first else {
        return .start(chapterId: first.chosen.id, number: first.row.number)
    }
    let isChosenRow = chosenRows.contains { $0.index == latest.rowIndex }
    if !latest.progress.completed && isChosenRow {
        return .continueReading(
            chapterId: latest.chosen.id,
            number: rows[latest.rowIndex].number,
            page: Int(latest.progress.page)
        )
    }

    guard let next = chosenRows.first(where: { $0.index > latest.rowIndex }) else {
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

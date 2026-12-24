import Foundation
import Observation
import Core

/// Curated MangaDex language codes in the order shown by Settings.
let curatedSettingsLanguages: [String] = [
    "en", "id", "ja", "ko", "zh", "es", "pt-br", "fr",
    "de", "it", "ru", "ar", "tr", "pl", "vi", "th",
]

/// Formats download/cache byte sizes: MB with one decimal at >= 1 MB, KB otherwise.
func formatStorageSize(_ bytes: Int64) -> String {
    if bytes <= 0 { return "0 KB" }
    let mb = 1024.0 * 1024.0
    if Double(bytes) < mb {
        return String(format: "%.0f KB", Double(bytes) / 1024.0)
    }
    return String(format: "%.1f MB", Double(bytes) / mb)
}

/// State, flow subscriptions and backup/storage actions for the Settings tab.
@MainActor
@Observable
final class SettingsModel {
    var language = "en"
    var showAdultContent = false
    var dataSaver = false
    var readingDirection: ReadingDirection = ReadingDirection.rightToLeft
    var preferredGroups: [IosPreferredGroup] = []
    var storage: IosStorage? = nil
    var importReport: IosImportReport? = nil
    var busy = false
    var languageSheetOpen = false
    var adultConfirmationOpen = false
    var exportDocument: BackupDocument? = nil
    var exportFilename = "bacalah-backup.json"

    var exportSheetOpen = false
    var errorMessage: String? = nil

    private let api: IosApi
    private let bag = ObservationBag()
    private var didStart = false

    init(api: IosApi) {
        self.api = api

        bag.add(api.language(listener: FlowListeners.string { [weak self] code in
            Task { @MainActor [weak self] in self?.language = code }
        }))
        bag.add(api.showAdultContent(listener: FlowListeners.bool { [weak self] value in
            Task { @MainActor [weak self] in self?.showAdultContent = value }
        }))
        bag.add(api.dataSaver(listener: FlowListeners.bool { [weak self] value in
            Task { @MainActor [weak self] in self?.dataSaver = value }
        }))
        bag.add(api.globalReadingDirection(listener: Listener<IosDirectionState> { [weak self] state in
            Task { @MainActor [weak self] in
                if let direction = state.direction { self?.readingDirection = direction }
            }
        }))
        bag.add(api.preferredGroups(listener: ArrayListener<IosPreferredGroup> { [weak self] items in
            Task { @MainActor [weak self] in self?.preferredGroups = items }
        }))
    }

    func start() {
        guard !didStart else { return }
        didStart = true
        Task { [weak self] in
            await self?.refreshStorage()
        }
    }

    func setLanguage(_ code: String) async {
        _ = try? await api.setLanguage(code: code)
        languageSheetOpen = false
    }

    func requestShowAdultContent(_ value: Bool) {
        if value {
            adultConfirmationOpen = true
        } else {
            adultConfirmationOpen = false
            Task { [weak self] in
                _ = try? await self?.api.setShowAdultContent(value: false)
            }
        }
    }

    func confirmShowAdultContent() async {
        adultConfirmationOpen = false
        _ = try? await api.setShowAdultContent(value: true)
    }

    func cancelAdultConfirmation() {
        adultConfirmationOpen = false
    }

    func setDataSaver(_ value: Bool) async {
        _ = try? await api.setDataSaver(value: value)
    }

    func setReadingDirection(_ direction: ReadingDirection) async {
        _ = try? await api.setGlobalReadingDirection(direction: direction)
    }

    func moveGroup(id: String, up: Bool) async {
        guard let index = preferredGroups.firstIndex(where: { $0.id == id }) else { return }
        let target = up ? index - 1 : index + 1
        guard target >= 0, target < preferredGroups.count else { return }
        var next = preferredGroups
        next.swapAt(index, target)
        preferredGroups = next
        let ordered = next
        try? await api.setPreferredGroupOrder(
            ids: ordered.map { $0.id },
            names: ordered.map { $0.name }
        )
    }

    func removeGroup(id: String) async {
        let next = preferredGroups.filter { $0.id != id }
        preferredGroups = next
        let ordered = next
        try? await api.setPreferredGroupOrder(
            ids: ordered.map { $0.id },
            names: ordered.map { $0.name }
        )
    }

    func exportBackup() async -> Bool {
        guard !busy else { return false }
        busy = true
        defer { busy = false }

        let result = try? await api.exportBackup()
        guard let text = (result?.value as String?) else {
            errorMessage = result?.error ?? "Couldn’t export the backup. Try again."
            return false
        }

        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = "yyyy-MM-dd"
        exportFilename = "bacalah-backup-\(formatter.string(from: Date())).json"
        exportDocument = BackupDocument(text: text)
        exportSheetOpen = true
        errorMessage = nil
        return true
    }

    func importBackup(text: String) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }

        let result = try? await api.importBackup(text: text)
        if let report = result?.value {
            importReport = report
            errorMessage = nil
            await refreshStorage()
        } else {
            importReport = nil
            errorMessage = result?.error ?? "Couldn’t read this backup file."
        }
    }

    func refreshStorage() async {
        storage = try? await api.storage()
    }

    func clearImportReport() {
        importReport = nil
    }
}

import SwiftUI
import UniformTypeIdentifiers
import Core

/// Settings tab root: quiet Ink 900 grouped rows on Ink 950 with system sheets, alerts and file pickers only.
struct SettingsView: View {
    let api: IosApi
    let router: Router

    @State private var model: SettingsModel
    @State private var importPickerOpen = false

    init(api: IosApi, router: Router) {
        self.api = api
        self.router = router
        _model = MainActor.assumeIsolated { State(initialValue: SettingsModel(api: api)) }
    }

    var body: some View {
        @Bindable var model = model
        ZStack {
            BacalahColor.ink950.ignoresSafeArea()

            ScrollView {
                VStack(alignment: .leading, spacing: 32) {
                    Text("Settings")
                        .font(BacalahFont.title)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .padding(.top, 8)

                    readingSection

                    VStack(alignment: .leading, spacing: 16) {
                        SectionHeading("Content")
                        adultRow
                    }

                    VStack(alignment: .leading, spacing: 16) {
                        SectionHeading("Preferred groups")
                        preferredGroupsBody
                    }

                    VStack(alignment: .leading, spacing: 16) {
                        SectionHeading("Data")
                        exportRow
                        importRow
                        storageRow
                    }

                    VStack(alignment: .leading, spacing: 16) {
                        SectionHeading("About")
                        aboutVersionRow
                        aboutLinkRow
                        aboutLicenceRow
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 32)
            }
            .scrollIndicators(.hidden)
        }
        .toolbar(.hidden, for: .navigationBar)
        .task { model.start() }
        .onChange(of: router.selectedTab) { _, newTab in
            if newTab == .settings {
                Task { await model.refreshStorage() }
            }
        }
        .sheet(isPresented: $model.languageSheetOpen) {
            LanguageSheet(model: model)
        }
        .sheet(isPresented: Binding(
            get: { model.importReport != nil },
            set: { if !$0 { model.clearImportReport() } }
        )) {
            if let report = model.importReport {
                importReportSheet(report)
            }
        }
        .alert("Show adult content", isPresented: $model.adultConfirmationOpen) {
            Button("Cancel", role: .cancel) { model.cancelAdultConfirmation() }
            Button("Show") { Task { await model.confirmShowAdultContent() } }
        } message: {
            Text("Shows 18+ titles across Home and Search")
        }
        .alert("Backup", isPresented: Binding(
            get: { model.errorMessage != nil },
            set: { if !$0 { model.errorMessage = nil } }
        )) {
            Button("OK") { model.errorMessage = nil }
        } message: {
            Text(model.errorMessage ?? "")
        }
        .fileExporter(
            isPresented: Binding(
                get: { model.exportSheetOpen },
                set: { model.exportSheetOpen = $0 }
            ),
            document: model.exportDocument,
            contentType: UTType.json,
            defaultFilename: model.exportFilename
        ) { _ in
            // Cancelling the system save sheet is expected; errors before presenting surface via model.errorMessage.
        }
        .fileImporter(
            isPresented: $importPickerOpen,
            allowedContentTypes: [UTType.json, UTType.plainText]
        ) { result in
            switch result {
            case .success(let url):
                Task { @MainActor in await handleImportFile(url) }
            case .failure:
                break
            }
        }
    }

    // MARK: - Reading

    private var readingSection: some View {
        VStack(alignment: .leading, spacing: 16) {
            SectionHeading("Reading")

            Button {
                model.languageSheetOpen = true
            } label: {
                HStack(spacing: 12) {
                    Text("Language")
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                    Spacer(minLength: 8)
                    Text(IosFormat.shared.languageName(code: model.language))
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textSecondary)
                        .lineLimit(1)
                    Image(systemName: "chevron.right")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(BacalahColor.textTertiary)
                        .accessibilityHidden(true)
                }
                .padding(16)
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .buttonStyle(PressScaleStyle())
            .accessibilityHint("Opens language picker")

            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Data saver")
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                    Text("Smaller images when reading online")
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                }
                Spacer(minLength: 8)
                Toggle(isOn: dataSaverBinding) {
                    Text("Data saver")
                }
                .labelsHidden()
                .tint(BacalahColor.ember)
                .accessibilityLabel("Data saver")
            }
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

            directionCard
        }
    }

    private var dataSaverBinding: Binding<Bool> {
        Binding(
            get: { model.dataSaver },
            set: { value in Task { await model.setDataSaver(value) } }
        )
    }

    private var directionCard: some View {
        let options: [(label: String, direction: ReadingDirection)] = [
            ("Right to left", ReadingDirection.rightToLeft),
            ("Left to right", ReadingDirection.leftToRight),
            ("Vertical", ReadingDirection.vertical),
        ]
        return VStack(alignment: .leading, spacing: 12) {
            Text("Default reading direction")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textPrimary)

            HStack(spacing: 4) {
                ForEach(0..<options.count, id: \.self) { index in
                    let option = options[index]
                    let selected = model.readingDirection == option.direction
                    Button {
                        Task { await model.setReadingDirection(option.direction) }
                    } label: {
                        Text(option.label)
                            .font(BacalahFont.label)
                            .foregroundStyle(selected ? BacalahColor.onEmber : BacalahColor.textPrimary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .padding(.horizontal, 4)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: 48)
                            .background(
                                selected ? BacalahColor.ember : Color.clear,
                                in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                            )
                            .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            .padding(4)
            .background(BacalahColor.ink800, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    // MARK: - Content

    private var adultRow: some View {
        HStack(spacing: 12) {
            Text("Show adult content")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textPrimary)
            Spacer(minLength: 8)
            Toggle(isOn: Binding(
                get: { model.showAdultContent },
                set: { model.requestShowAdultContent($0) }
            )) {
                Text("Show adult content")
            }
            .labelsHidden()
            .tint(BacalahColor.ember)
            .accessibilityLabel("Show adult content")
        }
        .padding(16)
        .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    // MARK: - Preferred groups

    @ViewBuilder
    private var preferredGroupsBody: some View {
        if model.preferredGroups.isEmpty {
            Text("Prefer a group from a manga's chapter list to see it here.")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
                .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        } else {
            let count = model.preferredGroups.count
            ForEach(Array(model.preferredGroups.enumerated()), id: \.element.id) { index, group in
                HStack(spacing: 4) {
                    Text(group.name ?? "Group \(group.id.prefix(6))")
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .lineLimit(2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.trailing, 8)

                    groupIconButton(
                        symbol: "arrow.up",
                        label: "Move group up",
                        enabled: index > 0
                    ) {
                        Task { await model.moveGroup(id: group.id, up: true) }
                    }
                    groupIconButton(
                        symbol: "arrow.down",
                        label: "Move group down",
                        enabled: index < count - 1
                    ) {
                        Task { await model.moveGroup(id: group.id, up: false) }
                    }
                    groupIconButton(
                        symbol: "xmark",
                        label: "Remove group",
                        enabled: true,
                        tint: BacalahColor.ember
                    ) {
                        Task { await model.removeGroup(id: group.id) }
                    }
                }
                .padding(.leading, 16)
                .padding(.trailing, 8)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
                .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
        }
    }

    private func groupIconButton(
        symbol: String,
        label: String,
        enabled: Bool,
        tint: Color = BacalahColor.textPrimary,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(enabled ? tint : BacalahColor.textTertiary)
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }

    // MARK: - Data

    private var exportRow: some View {
        Button {
            Task { _ = await model.exportBackup() }
        } label: {
            HStack(spacing: 12) {
                Text("Export backup")
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textPrimary)
                Spacer(minLength: 8)
                if model.busy {
                    ProgressView()
                        .progressViewStyle(.circular)
                        .tint(BacalahColor.ember)
                        .accessibilityLabel("Working")
                } else {
                    Image(systemName: "square.and.arrow.up")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(BacalahColor.textSecondary)
                        .accessibilityHidden(true)
                }
            }
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
        .disabled(model.busy)
    }

    private var importRow: some View {
        Button {
            importPickerOpen = true
        } label: {
            HStack(spacing: 12) {
                Text("Import backup")
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textPrimary)
                Spacer(minLength: 8)
                Image(systemName: "square.and.arrow.down")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(BacalahColor.textSecondary)
                    .accessibilityHidden(true)
            }
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
        .disabled(model.busy)
    }

    private var storageRow: some View {
        let count = Int(model.storage?.completedDownloads ?? 0)
        let chapterWord = count == 1 ? "chapter" : "chapters"
        let downloadBytes = model.storage?.downloadBytes ?? 0
        let onlineBytes = model.storage?.onlineBytes ?? 0
        return Button {
            router.openDownloads()
        } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Downloads: \(count) \(chapterWord) · \(formatStorageSize(downloadBytes))")
                        .font(BacalahFont.body)
                        .foregroundStyle(BacalahColor.textPrimary)
                        .multilineTextAlignment(.leading)
                    Text("Online cache: \(formatStorageSize(onlineBytes))")
                        .font(BacalahFont.caption)
                        .foregroundStyle(BacalahColor.textSecondary)
                }
                Spacer(minLength: 8)
                Image(systemName: "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(BacalahColor.textTertiary)
                    .accessibilityHidden(true)
            }
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
        .accessibilityHint("Opens downloads")
    }

    private func importReportSheet(_ report: IosImportReport) -> some View {
        VStack(spacing: 16) {
            Text("Import complete")
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
            Text("\(Int(report.addedLibraryEntries)) added, \(Int(report.updatedRecords)) updated")
                .font(BacalahFont.headline)
                .foregroundStyle(BacalahColor.textPrimary)
            Text(report.settingsApplied ? "Settings were applied" : "Settings were not applied (not a fresh install)")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
                .multilineTextAlignment(.center)

            Button("Done") { model.clearImportReport() }
                .buttonStyle(PrimaryButtonStyle())
                .padding(.top, 8)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 32)
        .padding(.vertical, 24)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
        .presentationBackground(BacalahColor.ink900)
    }

    private func handleImportFile(_ url: URL) async {
        guard url.startAccessingSecurityScopedResource() else {
            model.errorMessage = "Couldn’t open this backup file."
            return
        }
        defer { url.stopAccessingSecurityScopedResource() }

        do {
            let data = try Data(contentsOf: url)
            guard let text = String(data: data, encoding: .utf8) else {
                model.errorMessage = "This backup file isn’t valid text."
                return
            }
            await model.importBackup(text: text)
        } catch {
            model.errorMessage = "Couldn’t read this backup file."
        }
    }

    // MARK: - About

    private var aboutVersionRow: some View {
        HStack(spacing: 12) {
            Text("Version")
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textPrimary)
            Spacer(minLength: 8)
            Text(AppInfo.shared.VERSION)
                .font(BacalahFont.body)
                .foregroundStyle(BacalahColor.textSecondary)
        }
        .padding(16)
        .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
        .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var aboutLinkRow: some View {
        Link(destination: URL(string: "https://mangadex.org")!) {
            HStack(spacing: 12) {
                Text("Data from MangaDex")
                    .font(BacalahFont.body)
                    .foregroundStyle(BacalahColor.textPrimary)
                Spacer(minLength: 8)
                Image(systemName: "arrow.up.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(BacalahColor.ember)
                    .accessibilityHidden(true)
            }
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScaleStyle())
    }

    private var aboutLicenceRow: some View {
        Text("Type: Manrope (SIL Open Font License)")
            .font(BacalahFont.caption)
            .foregroundStyle(BacalahColor.textSecondary)
            .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
            .padding(16)
            .background(BacalahColor.ink900, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

/// Curated MangaDex language picker sheet. System sheet on Ink 900; checkmark on the active language.
private struct LanguageSheet: View {
    let model: SettingsModel

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Language")
                .font(BacalahFont.title)
                .foregroundStyle(BacalahColor.textPrimary)
                .padding(.horizontal, 20)
                .padding(.top, 8)
                .accessibilityAddTraits(.isHeader)

            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(curatedSettingsLanguages, id: \.self) { code in
                        let selected = model.language == code
                        Button {
                            Task { await model.setLanguage(code) }
                        } label: {
                            HStack(spacing: 12) {
                                Text(IosFormat.shared.languageName(code: code))
                                    .font(BacalahFont.body)
                                    .foregroundStyle(BacalahColor.textPrimary)
                                Spacer(minLength: 8)
                                if selected {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 16, weight: .semibold))
                                        .foregroundStyle(BacalahColor.ember)
                                        .accessibilityHidden(true)
                                }
                            }
                            .padding(.horizontal, 16)
                            .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                            .background(BacalahColor.ink800, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                        .buttonStyle(PressScaleStyle())
                        .accessibilityAddTraits(selected ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 24)
            }
            .scrollIndicators(.hidden)
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(BacalahColor.ink900)
    }
}

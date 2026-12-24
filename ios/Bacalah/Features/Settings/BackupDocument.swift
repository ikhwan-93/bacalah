import Foundation
import SwiftUI
import UniformTypeIdentifiers

/// JSON backup document for SwiftUI's system `.fileExporter` / `.fileImporter` surfaces.
struct BackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }

    var text: String

    init(text: String) {
        self.text = text
    }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else {
            throw CocoaError(.fileReadCorruptFile)
        }
        if let decoded = String(data: data, encoding: .utf8) {
            self.text = decoded
        } else if let decoded = String(data: data, encoding: .utf16) {
            self.text = decoded
        } else {
            throw CocoaError(.fileReadIncompatibleFileFormat)
        }
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: text.data(using: .utf8) ?? Data())
    }
}

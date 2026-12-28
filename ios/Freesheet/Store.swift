import Foundation

/// Where the app keeps its files. They can all be fetched or chosen again, and backups should not hold what was read.
let filesFolder: URL = {
    var folder = URL.applicationSupportDirectory.appending(path: "Freesheet", directoryHint: .isDirectory)
    try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    var values = URLResourceValues()
    values.isExcludedFromBackup = true
    try? folder.setResourceValues(values)
    return folder
}()

/// One value in a file. Each write goes beside the file first, so a crash part way leaves the old one whole.
struct Store<Value: Codable>: Sendable {
    let file: URL

    func read() -> Value? {
        guard let data = try? Data(contentsOf: file) else { return nil }
        if let value = try? JSONDecoder().decode(Value.self, from: data) { return value }
        // A file that cannot be read is set aside, not written over.
        let aside = file.appendingPathExtension("unreadable")
        try? FileManager.default.removeItem(at: aside)
        try? FileManager.default.moveItem(at: file, to: aside)
        return nil
    }

    @discardableResult
    func write(_ value: Value) -> Bool {
        do {
            // The phone may be locked when the morning edition is collected.
            try JSONEncoder().encode(value).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return true
        } catch {
            return false
        }
    }
}

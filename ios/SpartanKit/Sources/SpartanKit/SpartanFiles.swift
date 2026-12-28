import Foundation

/// Spartan's two files on the device: the person's choices and plans, and their imported WHOOP data.
/// Both are written whole, encrypted while the phone is locked, and kept out of iCloud backup, because
/// they hold health data.
public struct SpartanFiles {
    public let directory: URL

    public init(directory: URL) { self.directory = directory }

    /// Application Support/Spartan, the app's own private folder.
    public static func standard() -> SpartanFiles {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        return SpartanFiles(directory: base.appendingPathComponent("Spartan", isDirectory: true))
    }

    /// Nil when nothing was ever saved. Throws when a file is there and cannot be read, so that a
    /// locked or damaged file is never taken for an empty one and written over.
    func read<T: Decodable>(_ type: T.Type, _ name: String) throws -> T? {
        let url = directory.appendingPathComponent(name)
        guard FileManager.default.fileExists(atPath: url.path) else { return nil }
        return try JSONDecoder().decode(type, from: Data(contentsOf: url))
    }

    func write<T: Encodable>(_ value: T, _ name: String) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try Self.excludeFromBackup(directory)
        let url = directory.appendingPathComponent(name)
        try JSONEncoder().encode(value).write(to: url, options: [.atomic, .completeFileProtection])
        // An atomic write makes a new file, so the exclusion is set again each time.
        try Self.excludeFromBackup(url)
    }

    public func erase() throws {
        guard FileManager.default.fileExists(atPath: directory.path) else { return }
        try FileManager.default.removeItem(at: directory)
    }

    private static func excludeFromBackup(_ url: URL) throws {
        var target = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try target.setResourceValues(values)
    }
}

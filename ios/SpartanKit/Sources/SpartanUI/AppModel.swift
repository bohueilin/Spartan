import SpartanKit
import SwiftUI

public enum AppTab: Hashable { case today, insights, progress, you }

enum Route: Hashable { case reading(MetricType), whoop, privacy, reminders, about, licenses }

/// What the screens share: the open store, what is being shown, and what just happened.
@MainActor
public final class AppModel: ObservableObject {
    struct Toast: Identifiable {
        let id = UUID()
        let text: String
        var undo: ((SpartanStore) throws -> Void)?
    }

    enum ImportOutcome: Equatable {
        case done(ImportSummary)
        case failed(String)
    }

    /// Nil while saved data is there but cannot be read.
    @Published private(set) var store: SpartanStore?
    @Published var tab: AppTab = .today
    @Published var paths: [AppTab: [Route]] = [:]
    @Published var toast: Toast?
    @Published var goalNotice: String?
    @Published private(set) var importing = false
    @Published var importOutcome: ImportOutcome?
    /// Nil until the person has been asked.
    @Published private(set) var notificationsAllowed: Bool?
    @Published private(set) var minuteOfDay = 0

    /// Goes up when everything is deleted, so an import that was still reading files is dropped.
    private var erasures = 0
    private let files: SpartanFiles
    private let notifier: Notifier
    private let now: () -> Date

    public init(files: SpartanFiles = .standard(), notifier: Notifier? = nil, now: @escaping () -> Date = Date.init) {
        self.files = files
        self.notifier = notifier ?? SystemNotifications()
        self.now = now
        open()
    }

    func open() {
        store = try? SpartanStore(files: files, now: now, use24HourClock: { Platform.uses24HourClock })
        readClock()
        updateReminders()
    }

    private func readClock() {
        let time = Calendar.current.dateComponents([.hour, .minute], from: now())
        minuteOfDay = (time.hour ?? 0) * 60 + (time.minute ?? 0)
    }

    /// The app came to the front, or a minute went by: a new day or an ended snooze changes the plan.
    func refresh() {
        guard let store = store else { return open() }
        readClock()
        let millis = Int(now().timeIntervalSince1970 * 1000)
        let ended = store.today.activities.contains { $0.status == .snoozed && ($0.snoozedUntilMillis ?? .max) <= millis }
        if store.day != store.today.day || ended { change { try $0.sync() } }
    }

    func readNotificationPermission() async { notificationsAllowed = await notifier.allowed() }

    private func updateReminders() { if let store = store { notifier.replaceAll(with: store.reminders) } }

    /// Makes one change. When it could not be saved nothing has changed, and that is said.
    @discardableResult
    func change<T>(_ work: (SpartanStore) throws -> T) -> T? {
        guard let store = store else { return nil }
        objectWillChange.send()
        do {
            let result = try work(store)
            updateReminders()
            return result
        } catch {
            show("That couldn’t be saved. Nothing was changed.")
            return nil
        }
    }

    func show(_ text: String, undo: ((SpartanStore) throws -> Void)? = nil) {
        toast = Toast(text: text, undo: undo)
        Platform.announce(text)
    }

    func undo(_ toast: Toast) {
        self.toast = nil
        if let undo = toast.undo { change(undo) }
    }

    func open(_ route: Route) { paths[tab, default: []].append(route) }

    // MARK: - Steps

    func toggle(_ step: DailyActivity) {
        if step.status == .done { change { try $0.uncomplete(step.id) } } else if change({ try $0.complete(step.id) }) != nil { Platform.success() }
    }

    func snooze(_ step: DailyActivity) {
        guard let until = change({ try $0.snooze(step.id) }) else { return }
        show("Snoozed until \(clock(millis: until))") { try $0.restore(step) }
    }

    func skip(_ step: DailyActivity) {
        guard change({ try $0.skip(step.id) }) != nil else { return }
        show("Skipped \(step.title) for today") { try $0.restore(step) }
    }

    func add(_ action: SuggestedAction, _ metric: MetricType) {
        guard let added = change({ try $0.add(action, metric: metric) }), let id = added else { return }
        show("Added \(action.title) to today") { try $0.remove(id) }
    }

    func clock(millis: Int) -> String {
        Date(timeIntervalSince1970: Double(millis) / 1000).formatted(date: .omitted, time: .shortened)
    }

    func clock(minute: Int) -> String { clockTime(minute, use24HourClock: Platform.uses24HourClock) }

    // MARK: - Reminders

    /// Asks the system first, so the switch never says on while nothing can arrive.
    func setReminders(_ on: Bool) async {
        if on {
            let allowed = await notifier.ask()
            notificationsAllowed = allowed
            if !allowed {
                show("Notifications are off in system settings")
                return
            }
        }
        change { try $0.setReminders(on) }
    }

    // MARK: - WHOOP files

    func importFiles(_ result: Result<[URL], Error>) {
        guard case .success(let urls) = result, !urls.isEmpty else { return }
        importing = true
        importOutcome = nil
        let millis = Int(now().timeIntervalSince1970 * 1000)
        let started = erasures
        Task {
            let staged = await Task.detached(priority: .userInitiated) {
                Result { try WhoopCsvReader.read(urls, name: { $0.lastPathComponent }, nowMillis: millis, read: Self.read) }
            }.value
            guard started == erasures else { return }
            importing = false
            finishImport(staged)
        }
    }

    func finishImport(_ staged: Result<WhoopCsvReader.Staged, Error>) {
        guard let store = store else { return }
        let outcome: ImportOutcome
        switch staged {
        case .failure(let error): outcome = .failed(Self.words(for: error))
        case .success(let files):
            objectWillChange.send()
            do {
                outcome = .done(try store.add(files))
                updateReminders()
            } catch {
                outcome = .failed("The files were read but couldn’t be saved. Your previous data is unchanged.")
            }
        }
        importOutcome = outcome
        if case .done = outcome { Platform.announce("Import complete") } else { Platform.announce("Import didn’t work") }
    }

    /// Reads one picked file, and never more of it than an export can be.
    private nonisolated static func read(_ url: URL) throws -> Data {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        let limit = 16 * 1024 * 1024
        let data = try handle.read(upToCount: limit + 1) ?? Data()
        if data.count > limit { throw WhoopImportError.tooLarge }
        return data
    }

    static func words(for error: Error) -> String {
        switch error as? WhoopImportError {
        case .noWhoopData?:
            return "None of the selected files looked like a WHOOP export. Pick the CSV files from your export (physiological_cycles, sleeps, workouts, journal_entries) and try again."
        case .noUsableData?:
            return "These files hold nothing a plan can use. Add a physiological_cycles or sleeps CSV."
        case .tooLarge?:
            return "This selection is too large. Try fewer files or a shorter date range. Choose up to 16 files and 16 MB in total."
        case .unreadable?, nil:
            return "Spartan couldn’t open one of the files. Save a copy on this device, then select the files again."
        }
    }

    // MARK: - Deleting

    func deleteEverything() -> Bool {
        notifier.replaceAll(with: [])
        erasures += 1
        importing = false
        do {
            if let store = store { try store.deleteEverything() } else { try files.erase() }
        } catch { return false }
        toast = nil
        goalNotice = nil
        importOutcome = nil
        paths = [:]
        tab = .today
        open()
        return true
    }
}

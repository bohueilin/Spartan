// Draws Spartan's iOS screens to PNG files on a Mac, so they can be looked at without Xcode:
//   swift run SpartanPictures <empty folder> [part of a name]
// Everything shown is made up. Bars, tabs, sheets and pickers are drawn by the Mac here, so their look on
// a phone still has to be checked there.
import AppKit
import SpartanKit
@testable import SpartanUI
import SwiftUI

guard CommandLine.arguments.count > 1 else { fatalError("Say which folder to draw into") }
let out = URL(fileURLWithPath: CommandLine.arguments[1])
let only = CommandLine.arguments.dropFirst(2).first ?? ""
try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)

@MainActor
func model(_ data: Readings, hour: Int = 9, _ change: (SpartanStore) throws -> Void = { _ in }) throws -> AppModel {
    let now = Calendar.current.date(from: DateComponents(year: 2026, month: 12, day: 28, hour: hour, minute: 10))!
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent("spartan-pictures-\(UUID().uuidString)")
    let store = try SpartanStore(files: SpartanFiles(directory: folder), now: { now })
    try store.finishWelcome(sample: data == .sample)
    try store.setReminders(false)
    if case .files(let score, let endsDaysAgo) = data {
        let last = store.day - endsDaysAgo
        let days = (0..<40).map { back -> WhoopCycleRecord in
            let wave = Double((back * 7) % 11) - 5
            return WhoopCycleRecord(
                dateEpochDay: last - back, recoveryScore: back == 0 ? score : 62 + Int(wave * 2), hrvMs: back == 0 ? Double(score) * 0.9 : 52 + wave,
                restingHeartRate: back == 0 ? 72 - Double(score) * 0.2 : 58 + wave / 3, sleepPerformance: back == 0 ? min(score + 20, 96) : 82 + Int(wave),
                sleepDurationHours: back == 0 ? 5.6 + Double(score) / 50 : 7.1 + wave / 10, sleepDebtHours: 0.8, respiratoryRate: 14.6 + wave / 20,
                dayStrain: 11 + wave / 2, energyKcal: 2300 + wave * 40, bedMinuteOfDay: 23 * 60, wakeMinuteOfDay: 7 * 60,
                importedAtMillis: Int(now.timeIntervalSince1970 - 5400) * 1000, sleepNeedHours: 8
            )
        }
        _ = try store.add(WhoopCsvReader.Staged(
            data: WhoopImportData(cycles: days, workouts: []), recognizedFiles: ["physiological_cycles.csv"], skippedFiles: []
        ))
    }
    try change(store)
    try store.markRevealPlayed(store.day) // so the score is drawn where it lands
    return AppModel(files: SpartanFiles(directory: folder), notifier: NoNotifications(), now: { now })
}

enum Readings: Equatable { case sample, none, files(score: Int, endsDaysAgo: Int) }

@MainActor
func draw<V: View>(_ name: String, width: CGFloat = 393, height: CGFloat = 852, dark: Bool = false, text: DynamicTypeSize = .large, _ view: V) throws {
    guard only.isEmpty || name.contains(only) else { return }
    let size = NSSize(width: width, height: height)
    let host = NSHostingView(rootView: view.modifier(Themed()).environment(\.dynamicTypeSize, text)
        .environment(\.colorScheme, dark ? .dark : .light).frame(width: width, height: height)
        .background(dark ? Palette.dark.page : Palette.light.page))
    host.frame = NSRect(origin: .zero, size: size)
    let window = NSWindow(contentRect: host.frame, styleMask: .borderless, backing: .buffered, defer: false)
    window.appearance = NSAppearance(named: dark ? .darkAqua : .aqua)
    window.contentView = host
    host.layoutSubtreeIfNeeded()
    RunLoop.main.run(until: Date().addingTimeInterval(0.25))
    guard let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(width) * 2, pixelsHigh: Int(height) * 2, bitsPerSample: 8, samplesPerPixel: 4,
                                        hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { return }
    bitmap.size = size
    host.cacheDisplay(in: host.bounds, to: bitmap)
    try bitmap.representation(using: .png, properties: [:])?.write(to: out.appendingPathComponent(name + ".png"))
    print(name)
}

@MainActor
func drawAll() throws {
    let green = Readings.files(score: 81, endsDaysAgo: 0), yellow = Readings.files(score: 48, endsDaysAgo: 0), red = Readings.files(score: 24, endsDaysAgo: 0)
    func today(_ m: AppModel) -> some View { TodayScreen(model: m, store: m.store!) }
    func insights(_ m: AppModel) -> some View { InsightsScreen(model: m, store: m.store!) }
    func progress(_ m: AppModel) -> some View { ProgressScreen(model: m, store: m.store!) }
    func you(_ m: AppModel) -> some View { YouScreen(model: m, store: m.store!) }
    func page(_ m: AppModel, _ route: Route) -> some View { Destination(model: m, store: m.store!, route: route) }
    let fitter: (SpartanStore) throws -> Void = { _ = try $0.start(GoalPlanning.draft(.getFitter, baselines: $0.goalBaselines), constraints: PlanConstraints()) }
    let someDone: (SpartanStore) throws -> Void = { store in
        try fitter(store)
        for step in store.today.activities.prefix(2) { try store.complete(step.id) }
    }

    for (name, data) in [("green", green), ("yellow", yellow), ("red", red)] {
        try draw("today-\(name)", height: 1700, today(model(data, fitter)))
        try draw("today-\(name)-dark", height: 1700, dark: true, today(model(data, fitter)))
    }
    try draw("today-sample", height: 1800, today(model(.sample)))
    for (name, data) in [("green", green), ("red", red)] {
        let m = try model(data, fitter)
        try draw("why-\(name)", height: 1500, dark: name == "red", TodayScreen(model: m, store: m.store!, opensWhy: true))
    }
    try draw("today-phone", today(model(green)))
    try draw("today-320", width: 320, height: 1800, today(model(yellow, someDone)))
    try draw("today-large-text", height: 3400, text: .accessibility3, today(model(green)))
    try draw("today-320-large-text", width: 320, height: 3600, text: .accessibility5, today(model(red)))
    try draw("today-stale", height: 1700, today(model(.files(score: 60, endsDaysAgo: 3))))
    try draw("today-feel", height: 1700, dark: true, today(model(.files(score: 60, endsDaysAgo: 3)) { try $0.answer(.tired) }))
    try draw("today-empty", height: 1500, today(model(.none)))
    try draw("today-late", height: 1700, today(model(green, hour: 23)))
    try draw("today-pain", height: 1700, today(model(green) { try $0.log($0.today.activities[0], minutes: 20, effort: 6, pain: true) }))
    try draw("today-done", height: 1700, today(model(green) { store in for step in store.today.activities { try store.complete(step.id) } }))

    try draw("insights", height: 1300, insights(model(red)))
    try draw("insights-dark-320", width: 320, height: 1400, dark: true, insights(model(red)))
    try draw("insights-large-text", height: 2600, text: .accessibility3, insights(model(red)))
    try draw("insights-empty", insights(model(.none)))

    try draw("progress", progress(model(green, someDone)))
    try draw("progress-dark-320", width: 320, dark: true, progress(model(green, someDone)))
    try draw("progress-empty", progress(model(.none)))
    try draw("progress-large-text", height: 1600, text: .accessibility3, progress(model(green, someDone)))

    try draw("you", height: 900, you(model(green, fitter)))
    try draw("you-dark-large-text", width: 320, height: 1900, dark: true, text: .accessibility3, you(model(green, fitter)))

    try draw("reading", height: 1300, page(model(red), .reading(.recoveryScore)))
    try draw("reading-dark", height: 1300, dark: true, page(model(red), .reading(.hrvRmssd)))
    try draw("reading-320-large-text", width: 320, height: 2600, text: .accessibility3, page(model(green), .reading(.sleepPerformance)))
    try draw("whoop", height: 1100, page(model(green), .whoop))
    try draw("whoop-stale-dark", height: 1100, dark: true, page(model(.files(score: 60, endsDaysAgo: 3)), .whoop))
    try draw("privacy", height: 1100, page(model(green), .privacy))
    try draw("reminders", page(model(green), .reminders))
    try draw("about", page(model(green), .about))

    let m = try model(green, fitter), store = m.store!
    let step = store.today.activities.first { $0.category == .strength || $0.category == .zone2 } ?? store.today.activities[0]
    try draw("step", StepSheet(model: m, step: step, setAside: false, detail: "\(step.estimatedMinutes) min", limits: "sore left knee", toggle: {}))
    try draw("step-320-large-text", width: 320, height: 2400, dark: true, text: .accessibility3, StepSheet(model: m, step: step, setAside: false, detail: "20 min", limits: "", toggle: {}))
    try draw("debrief", DebriefSheet(model: m, step: step, repeats: true))
    try draw("history", HistorySheet(model: m, today: store.today))
    for number in 1...4 { try draw("wizard-\(number)", height: number == 3 ? 1100 : 852, GoalWizard(model: m, store: store, current: .getFitter, step: number)) }
    try draw("wizard-3-320-large-text", width: 320, height: 2200, dark: true, text: .accessibility3, GoalWizard(model: m, store: store, current: .feelSteadier, step: 3))
    m.show("Skipped Brisk walk for today") { _ in }
    try draw("toast", height: 120, ToastBar(model: m, toast: m.toast!))

    let fresh = AppModel(files: SpartanFiles(directory: FileManager.default.temporaryDirectory.appendingPathComponent("spartan-pictures-\(UUID().uuidString)")), notifier: NoNotifications())
    try draw("welcome", WelcomeScreen(model: fresh, store: fresh.store!))
    try draw("welcome-320", width: 320, height: 568, WelcomeScreen(model: fresh, store: fresh.store!))
    try draw("welcome-large-text-dark", height: 1500, dark: true, text: .accessibility3, WelcomeScreen(model: fresh, store: fresh.store!))
    try draw("unreadable", UnreadableScreen(model: fresh))
}

NSApplication.shared.setActivationPolicy(.prohibited)
do { try MainActor.assumeIsolated { try drawAll() } } catch { fatalError("\(error)") }

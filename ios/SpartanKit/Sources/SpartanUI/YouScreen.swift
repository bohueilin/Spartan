import SpartanKit
import SwiftUI

/// Where the data comes from and what shapes the plan.
struct YouScreen: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @State private var sheet: Sheet?
    @Environment(\.palette) private var colors

    enum Sheet: String, Identifiable {
        case goal, settings
        var id: String { rawValue }
    }

    var body: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    LoudText(text: "Your plan and settings", size: 30, archivo: false).padding(.top, 12)
                    group("Your data") {
                        link("WHOOP data", whoop) { model.open(.whoop) }
                        link("Privacy", "Export or delete your data") { model.open(.privacy) }
                    }
                    group("Plan") {
                        link("Goal", goal) { sheet = .goal }
                        link("Plan settings", settings) { sheet = .settings }
                        link("Reminders", !store.remindersOn ? "Off" : model.notificationsAllowed == false ? "Notifications are off in system settings" : "Plan reminders on") { model.open(.reminders) }
                    }
                    group("App") { link("About", nil) { model.open(.about) } }
                }
                .padding(.horizontal, Gutter.page).padding(.bottom, 40)
                .frame(width: geo.size.width, alignment: .leading)
            }
            .environment(\.pageWidth, geo.size.width)
        }
        .background(colors.page.ignoresSafeArea())
        .blockBar(Block(plain: colors)) { Text("You").type(.label) } trailing: { EmptyView() }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .goal: GoalWizard(model: model, store: store, current: store.activeGoal.flatMap { GoalPreset.forGoalType($0.type) })
            case .settings: PlanSettingsSheet(model: model, store: store)
            }
        }
    }

    private func group<Content: View>(_ title: String, @ViewBuilder _ rows: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle(title)
            VStack(spacing: 0) { rows() }.padding(.horizontal, 18).padding(.vertical, 4)
                .background(colors.container, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
    }

    private func link(_ title: String, _ line: String?, action: @escaping () -> Void) -> some View {
        Button(action: action) { LinkRow(title: title, line: line) }.buttonStyle(PlainPress())
    }

    private var whoop: String {
        if let info = store.importInfo { return "Last import \(Words.date(info.importedDay, "EEEMMMd"))\nNewest reading \(Words.date(info.lastDay, "EEEMMMd"))" }
        return store.usesSample ? "Sample data" : "Nothing added yet"
    }

    private var goal: String {
        if let goal = store.activeGoal { return Words.name(goal) }
        return store.pausedGoal.map { "\(Words.name($0)), paused" } ?? "Not set"
    }

    private var settings: String {
        let set = store.constraints
        let parts = [
            set.minutesPerDay.map { "\($0) min a day" }, set.bedtimeMinute.map { "in bed by \(model.clock(minute: $0))" },
            set.wakeMinute.map { "up at \(model.clock(minute: $0))" },
        ].compactMap { $0 } + AvoidOption.allCases.filter(set.avoid.contains).map { "no \($0.label.lowercased())" }
            + (set.limitsNote.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : ["limits noted"])
        guard let first = parts.first else { return "No limits set" }
        return ([first.prefix(1).uppercased() + first.dropFirst()] + parts.dropFirst()).joined(separator: ", ")
    }
}

extension Block {
    /// A bar with no block under it.
    init(plain colors: Palette) {
        fill = colors.page
        ink = colors.ink
        lightInk = colors.dark
    }
}

/// Spartan's two reminders, and when they stay quiet.
struct RemindersPage: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @Environment(\.palette) private var colors

    var body: some View {
        DetailPage(title: "Reminders") {
            Toggle(isOn: Binding(get: { store.remindersOn }, set: { on in Task { await model.setReminders(on) } })) {
                Text("Plan reminders").type(.row)
            }
            .toggleStyle(.switch).frame(minHeight: 56)
            Text("A note each morning around \(model.clock(minute: ReminderPlan.morningMinute)). On days you open Spartan, one more around \(model.clock(minute: ReminderPlan.eveningMinute)) if steps are still open.")
                .type(.body).foregroundStyle(colors.quiet)
            if model.notificationsAllowed == false {
                Notice(text: "Notifications are currently denied in system settings.").padding(.top, 16)
                if let settings = Platform.notificationSettings { Link("Open Settings", destination: settings).type(.label).frame(minHeight: 44) }
            }
            SectionTitle("Quiet hours")
            Text("Nothing arrives from \(model.clock(minute: ReminderPlan.quietStart)) to \(model.clock(minute: ReminderPlan.quietEnd)). A step snoozed into the night waits on Today instead.").type(.body).foregroundStyle(colors.quiet)
            SectionTitle("On the lock screen")
            Text("Reminders never show your readings or the names of your steps.").type(.body).foregroundStyle(colors.quiet)
        }
        .task { await model.readNotificationPermission() }
    }
}

struct AboutPage: View {
    @ObservedObject var model: AppModel
    @Environment(\.palette) private var colors

    var body: some View {
        DetailPage(title: "About") {
            Text("Spartan turns your WHOOP data into a daily plan for movement and rest.").type(.section)
            Text("Wellness and fitness guidance, not medical advice. Stop and seek care for pain, illness, or unusual symptoms.").type(.body).padding(.top, 14)
            Text("Your data stays on this device. See Privacy for export and deletion.").type(.body).padding(.top, 10)
            Text("Spartan is an independent app. It is not made or endorsed by WHOOP.").type(.body).padding(.top, 10)
            Button { model.open(.licenses) } label: { LinkRow(title: "Licenses") }.buttonStyle(PlainPress()).padding(.top, 14)
            if let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String {
                Text("Version \(version)").type(.small).foregroundStyle(colors.quiet).padding(.top, 14)
            }
        }
    }
}

struct LicensesPage: View {
    private let text = Bundle.module.url(forResource: "Archivo-OFL", withExtension: "txt").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""

    var body: some View {
        DetailPage(title: "Licenses") {
            Text("Headlines are set in Archivo, used under the SIL Open Font License.").type(.body).padding(.bottom, 16)
            Text(text).type(.caption).textSelection(.enabled)
        }
    }
}

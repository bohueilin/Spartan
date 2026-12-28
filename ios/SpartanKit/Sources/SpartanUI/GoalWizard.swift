import SpartanKit
import SwiftUI

/// Choosing a goal in four short steps. Everything starts filled in, and nothing is saved until the end.
struct GoalWizard: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    let current: GoalPreset?
    @State private var step: Int
    @State private var preset: GoalPreset?
    @State private var target: Double?
    @State private var weeks: Int?
    @State private var constraints: PlanConstraints
    @State private var problem: String?
    @Environment(\.dismiss) private var dismiss

    init(model: AppModel, store: SpartanStore, current: GoalPreset?, step: Int = 1) {
        self.model = model
        self.store = store
        self.current = current
        _step = State(initialValue: step)
        _preset = State(initialValue: current)
        _constraints = State(initialValue: store.constraints)
    }

    private static let titles = ["Pick one goal", "Make it specific", "Fit it around your life", "Your first week"]

    private var draft: GoalDraft? {
        preset.map { GoalPlanning.draft($0, baselines: store.goalBaselines, targetDisplayValue: target, weeks: weeks) }
    }

    var body: some View {
        SheetPage(title: Self.titles[step - 1]) {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    if step > 1 { Button("Back") { step -= 1 }.buttonStyle(TextButton()) }
                    Text("Step \(step) of 4").type(.small)
                }
                .padding(.bottom, 12)
                switch step {
                case 1: pick
                case 2: if let draft = draft { Specific(draft: draft, baselines: store.goalBaselines) { target = $0 } setWeeks: { weeks = $0 } }
                case 3: ConstraintFields(model: model, constraints: $constraints, goal: preset)
                default: if let draft = draft { FirstWeek(preview: GoalPlanning.preview(draft, allowed, use24HourClock: Platform.uses24HourClock)) }
                }
                if let problem = problem { Notice(text: problem).padding(.top, 16) }
            }
            .id(step)
        } actions: {
            if step == 4 {
                Button("Start this plan", action: start).buttonStyle(FilledButton())
            } else if step > 1 {
                Button("Next") { step += 1 }.buttonStyle(FilledButton())
            }
        }
        .presentationDetents([.large])
    }

    /// What was left out, less anything the chosen goal is made of.
    private var allowed: PlanConstraints {
        var allowed = constraints
        if let preset = preset { allowed.avoid = allowed.avoid.filter { !blocked($0, by: preset) } }
        return allowed
    }

    private var pick: some View {
        VStack(spacing: 12) {
            ForEach(GoalPreset.allCases) { choice in
                PresetCard(preset: choice, isCurrent: choice == current) {
                    if preset != choice { target = nil; weeks = nil }
                    preset = choice
                    step = 2
                }
            }
        }
    }

    private func start() {
        guard let draft = draft, let result = model.change({ try $0.start(draft, constraints: allowed) }) else {
            problem = "That couldn’t be saved. Nothing was changed."
            return
        }
        if let why = result { problem = why } else { dismiss() }
    }
}

/// Whether leaving `option` out would leave out the goal itself.
private func blocked(_ option: AvoidOption, by goal: GoalPreset?) -> Bool {
    goal.map { GoalPlanning.conflicts($0, PlanConstraints(avoid: [option])) } ?? false
}

private struct PresetCard: View {
    let preset: GoalPreset
    let isCurrent: Bool
    let choose: () -> Void
    @Environment(\.palette) private var colors

    private var look: (icon: String, line: String) {
        switch preset {
        case .sleepBetter: return ("moon", "More of the sleep you need")
        case .getFitter: return ("figure.run", "Cardio and strength, step by step")
        case .feelSteadier: return ("wind", "Short, calm breathing sessions")
        case .recoverWell: return ("figure.cooldown", "Mobility, wind-downs and easy walks")
        }
    }

    var body: some View {
        Button(action: choose) {
            HStack(spacing: 16) {
                Image(systemName: look.icon).font(.system(size: 22, weight: .medium)).foregroundStyle(colors.primary).frame(width: 32).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(preset.label).type(.row).foregroundStyle(colors.ink)
                    Text(look.line).type(.small).foregroundStyle(colors.quiet)
                    if isCurrent { Text("Your goal now").type(.mark).foregroundStyle(colors.primary) }
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Chevron()
            }
            .padding(18)
            .background(colors.container, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
        .buttonStyle(PlainPress())
        .accessibilityHint("Choose this goal")
    }
}

private struct Specific: View {
    let draft: GoalDraft
    let baselines: GoalBaselines
    let setTarget: (Double) -> Void
    let setWeeks: (Int) -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        let sleep = draft.preset == .sleepBetter
        let known = draft.baselineDisplayValue != nil
        // Without the person's own average a sleep target is a share more than it, not a number to nudge.
        let fixed = sleep && !known
        VStack(alignment: .leading, spacing: 18) {
            Text(draft.smartSentence).type(.section)
            Text(sleep ? known
                ? "This starts from your own recent average. WHOOP estimates your sleep need each night, so the target is a share, not hours."
                : "Sleep performance compares the sleep you get with the sleep you need. With your own readings, Spartan can show an exact target."
                : known ? "This starts from your own recent average. Adjust it until it feels doable."
                : "Spartan is still learning your usual, so this is a starting guess. Adjust it until it feels doable.")
                .type(.small).foregroundStyle(colors.quiet)
            if fixed {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Target").type(.small).foregroundStyle(colors.quiet)
                    Text("About \(Int(draft.targetDisplayValue.rounded()))% above your starting average").type(.row)
                }
            } else {
                let size = sleep ? 5.0 : 1
                StepperRow(title: "Target", value: sleep ? "\(Int(draft.targetDisplayValue.rounded()))% of your sleep need"
                                : "\(Words.plural(Int(draft.targetDisplayValue.rounded()), "session")) a week",
                           lower: "Lower the target", higher: "Raise the target", canLower: moves(-size), canRaise: moves(size)) {
                    setTarget(draft.targetDisplayValue + Double($0) * size)
                }
            }
            StepperRow(title: "Review in", value: Words.plural(draft.weeks, "week"), lower: "Fewer weeks", higher: "More weeks",
                       canLower: draft.weeks > 2, canRaise: draft.weeks < 12) { setWeeks(draft.weeks + $0) }
        }
    }

    /// Whether a nudge would change anything: the rules keep every target inside what is safe.
    private func moves(_ by: Double) -> Bool {
        GoalPlanning.draft(draft.preset, baselines: baselines, targetDisplayValue: draft.targetDisplayValue + by, weeks: draft.weeks).targetDisplayValue != draft.targetDisplayValue
    }
}

private struct FirstWeek: View {
    let preview: WeekPreview
    @Environment(\.palette) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(preview.summary).type(.body).padding(.bottom, 12)
            ForEach(Array(preview.items.enumerated()), id: \.offset) { index, item in
                if index > 0 { colors.hairline.frame(height: 1) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title).type(.row)
                    let times = item.timesThisWeek == 1 ? "Once this week" : "\(item.timesThisWeek) times this week"
                    Text(item.minutes > 1 ? "\(times), about \(item.minutes) min" : times).type(.small).foregroundStyle(colors.quiet)
                }
                .padding(.vertical, 12)
                .accessibilityElement(children: .combine)
            }
            Text("Each week you can keep it, change it or pause it.").type(.small).foregroundStyle(colors.quiet).padding(.top, 14)
        }
    }
}

/// The same page on its own, from You.
struct PlanSettingsSheet: View {
    @ObservedObject var model: AppModel
    @State private var constraints: PlanConstraints
    private let goal: GoalPreset?
    @Environment(\.dismiss) private var dismiss

    init(model: AppModel, store: SpartanStore) {
        self.model = model
        goal = store.activeGoal.flatMap { GoalPreset.forGoalType($0.type) }
        _constraints = State(initialValue: store.constraints)
    }

    var body: some View {
        SheetPage(title: "Plan settings") {
            ConstraintFields(model: model, constraints: $constraints, goal: goal)
        } actions: {
            Button("Save plan settings") {
                var saved = constraints
                saved.avoid = saved.avoid.filter { !blocked($0, by: goal) }
                if model.change({ try $0.save(saved) }) != nil { dismiss() }
            }
            .buttonStyle(FilledButton())
        }
        .presentationDetents([.large])
    }
}

/// Time, sleep, limits and what to leave out. All optional.
private struct ConstraintFields: View {
    @ObservedObject var model: AppModel
    @Binding var constraints: PlanConstraints
    let goal: GoalPreset?
    @Environment(\.palette) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("All optional. Your plan adapts.").type(.body).foregroundStyle(colors.quiet)
            SectionTitle("Time a day")
            FlowLayout {
                ForEach([10, 20, 30, 45, 60, nil] as [Int?], id: \.self) { minutes in
                    Chip(text: minutes.map { "\($0) min" } ?? "No limit", picked: constraints.minutesPerDay == minutes) { constraints.minutesPerDay = minutes }
                }
            }
            SectionTitle("Your sleep times")
            ClockRow(title: "Usual bedtime", model: model, minute: $constraints.bedtimeMinute, opensAt: 22 * 60 + 30)
            colors.hairline.frame(height: 1)
            ClockRow(title: "Usual wake time", model: model, minute: $constraints.wakeMinute, opensAt: 7 * 60)
            Text("A bedtime you set here becomes your lights-out target each night.").type(.small).foregroundStyle(colors.quiet).padding(.top, 8)
            SectionTitle("Limits or injuries")
            TextField("Limits or injuries", text: $constraints.limitsNote, prompt: Text(" "), axis: .vertical)
                .textFieldStyle(.plain).labelsHidden().type(.body).lineLimit(2...5)
                .padding(14)
                .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(colors.outline, lineWidth: 1))
                .onChange(of: constraints.limitsNote) { if $0.count > 200 { constraints.limitsNote = String($0.prefix(200)) } }
            Text("Optional. Spartan shows this back on training activities but doesn’t interpret it. For pain or an injury, talk with a clinician.")
                .type(.small).foregroundStyle(colors.quiet).padding(.top, 8)
            SectionTitle("Leave out")
            FlowLayout {
                ForEach(AvoidOption.allCases) { option in
                    let off = blocked(option, by: goal)
                    Chip(text: option.label, picked: !off && constraints.avoid.contains(option)) {
                        if constraints.avoid.remove(option) == nil { constraints.avoid.insert(option) }
                    }
                    .disabled(off).opacity(off ? 0.4 : 1)
                }
            }
            if let goal = goal {
                ForEach(AvoidOption.allCases.filter { blocked($0, by: goal) }) { option in
                    Text("\(option.label): part of \(goal.label), so not available here. Pick another goal to leave this out.").type(.small).foregroundStyle(colors.quiet).padding(.top, 8)
                }
            }
        }
    }
}

private struct Chip: View {
    let text: String
    let picked: Bool
    let action: () -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if picked { Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)).accessibilityHidden(true) }
                Text(text).type(.label)
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(minHeight: 44)
            .foregroundStyle(picked ? colors.onPrimary : colors.ink)
            .background(picked ? colors.primary : colors.container, in: Capsule())
        }
        .buttonStyle(PlainPress())
        .accessibilityAddTraits(picked ? .isSelected : [])
    }
}

private struct ClockRow: View {
    let title: String
    let model: AppModel
    @Binding var minute: Int?
    let opensAt: Int
    @Environment(\.palette) private var colors

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) { name.fixedSize(); Spacer(minLength: 8); controls }
            VStack(alignment: .leading, spacing: 4) { name; controls }
        }
        .padding(.vertical, 8).frame(minHeight: 56)
    }

    private var name: some View { Text(title).type(.row) }

    @ViewBuilder
    private var controls: some View {
        if let minute = minute {
            HStack(spacing: 12) {
                DatePicker(title, selection: Binding(
                    get: { Calendar.current.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: Date()) ?? Date() },
                    set: {
                        let time = Calendar.current.dateComponents([.hour, .minute], from: $0)
                        self.minute = (time.hour ?? 0) * 60 + (time.minute ?? 0)
                    }
                ), displayedComponents: .hourAndMinute).labelsHidden()
                Button("Clear") { self.minute = nil }.buttonStyle(TextButton()).accessibilityLabel("Clear your \(title.lowercased())")
            }
        } else {
            Button("Set a time") { minute = opensAt }.buttonStyle(TextButton()).accessibilityLabel("Choose your \(title.lowercased())")
        }
    }
}

import SpartanKit
import SwiftUI

/// One step: what to do, why it is here, and the ways to finish it or put it off.
struct StepSheet: View {
    @ObservedObject var model: AppModel
    let step: DailyActivity
    /// A gentle day has put this one away: it can still be skipped or taken back, never started from here.
    let setAside: Bool
    let detail: String
    let limits: String
    let toggle: () -> Void
    @Environment(\.dismiss) private var dismiss

    private static let training: Set<ActivityCategory> = [.zone2, .strength, .mobility, .movement, .recovery]

    var body: some View {
        SheetPage(title: step.title) {
            words
        } actions: {
            if step.status == .done {
                Button("Mark as not done", action: toggle).buttonStyle(FilledButton())
            } else {
                if !setAside { Button("Mark as done", action: toggle).buttonStyle(FilledButton()) }
                if step.isOpen {
                    HStack {
                        if !setAside {
                            Button("Snooze 1 hour") { dismiss(); model.snooze(step) }.buttonStyle(TextButton())
                            Spacer()
                        }
                        if !step.isGentleGuidance { Button("Skip today") { dismiss(); model.skip(step) }.buttonStyle(TextButton()) }
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private var words: some View {
        StepWords(model: model, step: step, setAside: setAside, detail: detail, limits: Self.training.contains(step.category) ? limits : "", close: { dismiss() })
    }
}

private struct StepWords: View {
    @ObservedObject var model: AppModel
    let step: DailyActivity
    let setAside: Bool
    let detail: String
    let limits: String
    let close: () -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text(step.status == .done ? "\(step.estimatedMinutes) min · Completed" : "\(detail) · \(step.dayPart)").type(.small).foregroundStyle(colors.quiet)
            if setAside {
                Notice(text: step.status == .done
                    ? "This session is in your history. Keep the rest of today gentle. Stop any activity that hurts."
                    : "This session is still on your list. Spartan has set it aside to keep today gentle. Stop any activity that hurts.")
            }
            Text(step.whyItMatters).type(.body)
            if !setAside {
                VStack(alignment: .leading, spacing: 14) {
                    ForEach(Array(step.instructions.enumerated()), id: \.offset) { index, line in
                        HStack(alignment: .firstTextBaseline, spacing: 14) {
                            if step.instructions.count > 1 { Text("\(index + 1)").type(.row).monospacedDigit().foregroundStyle(colors.primary) }
                            Text(line).type(.body)
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                if let note = step.safetyNote { Text(note).type(.small).foregroundStyle(colors.quiet) }
                let limits = limits.trimmingCharacters(in: CharacterSet(charactersIn: ". \n"))
                if !limits.isEmpty {
                    Text("Your note: \(limits). Skip anything that aggravates it, and talk with a clinician about pain or an injury.").type(.small)
                        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
                        .background(colors.container, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                if let video = VideoLibrary.guideForActivity(activityId: step.id) { VideoLink(video: video) }
            }
            if let metric = step.relatedMetric, MetricGlossary.entry(metric) != nil {
                Button("Open \(Words.name(metric)) details") { close(); model.open(.reading(metric)) }.buttonStyle(TextButton())
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// How a workout went. Effort and pain shape the days after it.
struct DebriefSheet: View {
    @ObservedObject var model: AppModel
    let step: DailyActivity
    let repeats: Bool
    @State private var effort = 5.0
    @State private var minutes: Int
    @State private var pain = false
    @Environment(\.dismiss) private var dismiss

    init(model: AppModel, step: DailyActivity, repeats: Bool) {
        self.model = model
        self.step = step
        self.repeats = repeats
        _minutes = State(initialValue: max(step.estimatedMinutes, 1))
    }

    var body: some View {
        SheetPage(title: "How was it?") {
            VStack(alignment: .leading, spacing: 20) {
                Text(step.title).type(.row)
                if repeats { Notice(text: "You already logged \(SpartanStore.workoutType(step.category).words) today. Saving adds another session.") }
                VStack(alignment: .leading, spacing: 4) {
                    Text("Effort \(Int(effort)) of 10").type(.row)
                    Slider(value: $effort, in: 1...10, step: 1) { Text("Effort") }.labelsHidden().accessibilityHint("1 is very easy, 10 is very hard")
                    HStack {
                        Text("Very easy")
                        Spacer()
                        Text("Very hard")
                    }
                    .type(.caption).accessibilityHidden(true)
                }
                StepperRow(title: "Minutes", value: "\(minutes)", lower: "Fewer minutes", higher: "More minutes",
                           canLower: minutes > 5, canRaise: minutes < 300) { minutes = min(max(minutes + 5 * $0, 1), 300) }
                Toggle(isOn: $pain) { Text("Pain or concerning symptoms").type(.row) }.toggleStyle(.switch)
                Text("Your effort and pain answers shape next week’s plan. Pain means we go gentler. Never push through it.").type(.small)
            }
        } actions: {
            Button("Save") {
                if model.change({ try $0.log(step, minutes: minutes, effort: Int(effort), pain: pain) }) != nil { dismiss() }
            }
            .buttonStyle(FilledButton())
            Button("Skip") { dismiss() }.buttonStyle(TextButton())
        }
        .presentationDetents([.large])
    }
}

private extension WorkoutType {
    var words: String {
        switch self {
        case .zone2: return "cardio"
        case .strength: return "strength"
        case .mobility: return "mobility"
        case .recovery, .review: return "a session"
        }
    }
}

/// A number with a button either side.
struct StepperRow: View {
    let title: String
    let value: String
    let lower: String
    let higher: String
    var canLower = true
    var canRaise = true
    let change: (Int) -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).type(.small).foregroundStyle(colors.quiet)
                Text(value).type(.row)
            }
            Spacer(minLength: 8)
            button("minus", lower, canLower) { change(-1) }
            button("plus", higher, canRaise) { change(1) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title).accessibilityValue(value)
        .accessibilityAdjustableAction { direction in
            if direction == .increment, canRaise { change(1) }
            if direction == .decrement, canLower { change(-1) }
        }
    }

    private func button(_ icon: String, _ label: String, _ enabled: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 17, weight: .bold)).foregroundStyle(colors.onSoft).frame(width: 48, height: 48).background(colors.soft, in: Circle())
        }
        .buttonStyle(PlainPress()).disabled(!enabled).opacity(enabled ? 1 : 0.4)
    }
}

/// The last seven days of recovery, each on its own line over the person's usual.
struct HistorySheet: View {
    @ObservedObject var model: AppModel
    let today: Today
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetPage(title: "Recovery, last 7 days") {
            if let signal = today.signals.first(where: { $0.metric == .recoveryScore }) {
                HistoryRows(signal: signal, today: today.day)
            }
        } actions: {
            Button("Recovery details") { dismiss(); model.open(.reading(.recoveryScore)) }.buttonStyle(FilledButton())
        }
        .presentationDetents([.medium, .large])
    }
}

private struct HistoryRows: View {
    let signal: Signal
    let today: Int
    @Environment(\.palette) private var colors

    var body: some View {
        let values = Dictionary(zip(signal.dates, signal.history), uniquingKeysWith: { _, new in new })
        VStack(spacing: 0) {
            ForEach((0..<7).map { today - $0 }, id: \.self) { day in
                HStack(spacing: 12) {
                    Text(Words.date(day, "EEE")).type(.label).frame(minWidth: 44, alignment: .leading)
                    GeometryReader { geo in
                        let width = geo.size.width - 14
                        ZStack(alignment: .leading) {
                            Capsule().fill(colors.track).frame(height: 4)
                            if let low = signal.normalLow, let high = signal.normalHigh {
                                RoundedRectangle(cornerRadius: 4).fill(colors.soft).frame(width: max(width * (high - low) / 100, 4), height: 18).offset(x: 7 + width * low / 100)
                            }
                            if let value = values[day] {
                                Circle().fill(day == today ? colors.needsYou : colors.ink).frame(width: 14, height: 14).offset(x: width * value / 100)
                            }
                        }
                        .frame(maxHeight: .infinity)
                    }
                    Text(values[day].map { Words.value($0, .recoveryScore) } ?? "No score").type(.label).frame(minWidth: 64, alignment: .trailing)
                }
                .frame(minHeight: 44)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(Words.date(day, "EEEE")): \(values[day].map { Words.value($0, .recoveryScore) } ?? "No score")")
            }
            if let usual = Words.usual(signal) {
                Text("Your usual \(usual)").type(.small).foregroundStyle(colors.quiet).frame(maxWidth: .infinity, alignment: .leading).padding(.top, 8)
            }
        }
    }
}

import SpartanKit
import SwiftUI

/// A stop's check. Its own target, so opening a step never ticks it off.
struct CheckButton: View {
    let done: Bool
    let label: String
    var strong = false
    let action: () -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        Button(action: action) {
            ZStack {
                Circle().fill(done ? colors.primary : colors.page)
                if done {
                    Image(systemName: "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(colors.onPrimary)
                } else {
                    Circle().strokeBorder(strong ? colors.primary : colors.outline, lineWidth: strong ? 3 : 2)
                }
            }
            .frame(width: 28, height: 28).frame(width: 44, height: 44)
        }
        .buttonStyle(PlainPress())
        .accessibilityLabel(label)
        .accessibilityValue(done ? "Completed" : "Not completed")
        .accessibilityHint(done ? "Mark as not done" : "Mark as done")
    }
}

/// What to do now: the page's one raised card and one filled button.
struct NextStep: View {
    let step: DailyActivity
    let page: TodayPage
    let detail: String
    let toggle: () -> Void
    let open: () -> Void
    let skip: () -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        let guidance = step.isGentleGuidance
        let shape = RoundedRectangle(cornerRadius: 22, style: .continuous)
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Text(guidance ? step.dayPart : "Next, \(step.dayPart.prefix(1).lowercased() + step.dayPart.dropFirst())").type(.label).foregroundStyle(colors.primary)
                    .padding(.trailing, 40)
                Text(guidance ? "Review today’s guidance" : step.title).type(.step).padding(.trailing, 40).accessibilityAddTraits(.isHeader)
                Text(guidance ? step.title : detail).type(.small).foregroundStyle(colors.quiet)
                Text(page.reason ?? step.whyItMatters).type(.small).foregroundStyle(colors.quiet)
            }
            .fixedSize(horizontal: false, vertical: true)
            Button("See the steps", action: open).buttonStyle(FilledButton()).padding(.top, 14)
            if guidance { Spacer().frame(height: 18) } else {
                Button("Skip today", action: skip).buttonStyle(TextButton(color: colors.ink)).frame(maxWidth: .infinity)
            }
        }
        .padding(.horizontal, 18).padding(.top, 16).padding(.bottom, 2)
        .frame(maxWidth: .infinity, alignment: .leading)
        .foregroundStyle(colors.ink)
        .background(colors.card, in: shape)
        .overlay(shape.strokeBorder(colors.dark ? colors.outline : colors.ink, lineWidth: 2))
        .overlay(alignment: .topTrailing) { CheckButton(done: false, label: step.title, strong: true, action: toggle).padding(6) }
    }
}

/// The rest of the day on one line, in the order it happens.
struct DayList: View {
    @ObservedObject var model: AppModel
    let page: TodayPage
    @Binding var showsAll: Bool
    let banner: String?
    let windDownAt: String?
    let toggle: (DailyActivity) -> Void
    let open: (DailyActivity) -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        let shown = showsAll ? page.stops : Array(page.firstStops)
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(shown.enumerated()), id: \.element.id) { index, stop in
                let before = index > 0 ? shown[index - 1] : nil
                if before?.dayPart != stop.dayPart { heading(stop.dayPart, counted: index == 0, after: before) }
                row(stop, after: before)
            }
            if page.stops.count > page.firstStops.count {
                Button(showsAll ? "Show less" : "Show \(page.stops.count - page.firstStops.count) more") { withAnimation(.settle) { showsAll.toggle() } }
                    .buttonStyle(TextButton())
                    .modifier(OnLine(above: line(after: shown.last)))
            }
            if let banner = banner {
                Notice(text: banner).padding(.top, 10).padding(.bottom, 20).modifier(OnLine(above: line(after: shown.last)))
            }
        }
        .padding(.horizontal, Gutter.page)
        .padding(.top, 14)
    }

    /// Teal past a stop that is done, so the day's progress is one unbroken run.
    private func line(after stop: DailyActivity?) -> Color { stop == nil ? .clear : stop?.status == .done ? colors.primary : colors.hairline }

    private func heading(_ part: String, counted: Bool, after: DailyActivity?) -> some View {
        let title = Text(part).type(.label).accessibilityAddTraits(.isHeader)
        return ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline, spacing: 0) {
                title.fixedSize()
                if counted { Spacer(minLength: 8); count.fixedSize() }
            }
            VStack(alignment: .leading, spacing: 0) {
                title
                if counted { count }
            }
        }
        .foregroundStyle(colors.quiet)
        .padding(.top, counted ? 6 : 10).padding(.bottom, 4)
        .modifier(OnLine(above: line(after: after)))
    }

    private var count: some View {
        let done = page.plan.filter { $0.status == .done }.count
        let minutes = page.plan.filter { $0.status != .skipped }.reduce(0) { $0 + $1.estimatedMinutes }
        return Text("\(done) of \(page.plan.count) done · \(minutes) min").type(.small)
            .accessibilityLabel("\(done) of \(page.plan.count) activities done, \(minutes) minutes")
    }

    private func row(_ stop: DailyActivity, after before: DailyActivity?) -> some View {
        let setAside = !page.plan.contains { $0.id == stop.id }
        let done = stop.status == .done
        let detail = setAside ? "Set aside for today" : done ? "\(stop.estimatedMinutes) min · Completed" : stop.detail(model, windDownAt: windDownAt)
        return HStack(alignment: .top, spacing: 8) {
            if setAside {
                Image(systemName: "minus.circle").font(.system(size: 24)).foregroundStyle(colors.outline).background(colors.page).frame(width: 44, height: 44).accessibilityHidden(true)
            } else {
                CheckButton(done: done, label: stop.title) { toggle(stop) }
            }
            Button { open(stop) } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(stop.title).type(.row).foregroundStyle(stop.status == .skipped ? colors.quiet : colors.ink)
                    Text(detail).type(.small).foregroundStyle(colors.quiet)
                }
                .multilineTextAlignment(.leading)
                .padding(.vertical, 10)
                .frame(maxWidth: .infinity, minHeight: 60, alignment: .topLeading)
            }
            .buttonStyle(PlainPress())
            .accessibilityHint("Open the steps")
        }
        .padding(.leading, -8)
        .background(alignment: .topLeading) {
            VStack(spacing: 0) {
                line(after: before).frame(width: 2, height: 22)
                line(after: stop).frame(width: 2)
            }
            .padding(.leading, 13)
        }
        .contextMenu {
            if !setAside { Button(done ? "Mark as not done" : "Mark as done", systemImage: done ? "arrow.uturn.backward" : "checkmark") { toggle(stop) } }
            if stop.isOpen {
                if !setAside { Button("Snooze 1 hour", systemImage: "clock") { model.snooze(stop) } }
                Button("Skip today", systemImage: "forward") { model.skip(stop) }
            }
        }
    }
}

private struct OnLine: ViewModifier {
    let above: Color

    func body(content: Content) -> some View {
        content.padding(.leading, 44).frame(maxWidth: .infinity, alignment: .leading)
            .background(alignment: .leading) { above.frame(width: 2).padding(.leading, 13) }
    }
}

/// Where the day ends: the time to be in bed, from the person's own sleep need or the bedtime they gave.
struct NightPanel<Foot: View>: View {
    @ObservedObject var model: AppModel
    let today: Today
    let page: TodayPage
    let toggle: (DailyActivity) -> Void
    let open: (DailyActivity) -> Void
    let setBedtime: () -> Void
    @ViewBuilder let foot: Foot
    private let colors = Palette.night

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 8) {
                if let step = page.bedtimeStep {
                    CheckButton(done: step.status == .done, label: title, strong: page.bedtimeIsNext) { toggle(step) }
                    Button { open(step) } label: { words }.buttonStyle(PlainPress()).accessibilityHint("Open the steps")
                } else {
                    Image(systemName: "moon").font(.system(size: 22)).foregroundStyle(colors.quiet).frame(width: 44, height: 44).accessibilityHidden(true)
                    words
                }
            }
            .padding(.leading, -8)
            VStack(alignment: .leading, spacing: 24) {
                if today.bedtime == nil { Button("Set your usual bedtime", action: setBedtime).buttonStyle(SoftButton()) }
                if let slept = today.sleptHours, let need = today.sleepNeedHours, need > 0 { lastNight(slept, need) }
                if let windDown = ActionPlaybook.forMetric(.sleepDebt).first, !late, !ActionPlaybook.isPlanned(windDown, today: today.activities) {
                    ActionRow(action: windDown, planned: false, line: windDownLine(windDown)) { model.add(windDown, .sleepDebt) }
                }
                foot
                Text("Wellness and fitness guidance, not medical advice. Stop and seek care for pain, illness, or unusual symptoms.")
                    .type(.caption).foregroundStyle(colors.quiet)
            }
            .padding(.leading, 44).padding(.top, 20)
        }
        .padding(.horizontal, Gutter.page).padding(.top, 36).padding(.bottom, 32)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .foregroundStyle(colors.ink)
        .background(colors.page)
        .environment(\.palette, colors)
        .environment(\.colorScheme, .dark)
        .tint(colors.primary)
        .padding(.top, 20)
    }

    private var late: Bool {
        today.bedtime.map { SleepPlanner.isPastLightsOut($0, nowMinuteOfDay: model.minuteOfDay) } ?? false && page.bedtimeStep?.status != .done
    }

    private var title: String {
        if late { return "Lights out soon" }
        if let bed = today.bedtime { return "In bed by \(model.clock(minute: bed.lightsOutMinute))" }
        return page.bedtimeStep?.title ?? "Plan tonight’s sleep"
    }

    private var line: String? {
        guard let bed = today.bedtime else {
            return today.sleptHours != nil ? "Give a bedtime and Spartan plans tonight’s wind-down around it."
                : "There’s no sleep from last night to plan from. Set your usual bedtime, or import a newer WHOOP export."
        }
        if late { return "Your target was \(model.clock(minute: bed.lightsOutMinute)). Every minute of sleep tonight still counts, so keep the wind-down short." }
        if bed.fromUserBedtime { return "The usual bedtime from your plan settings." }
        guard let hours = bed.sleepHours else { return nil }
        if bed.debtHours < 0.25 { return "Room for about \(formatHoursMinutes(hours)) of sleep, your estimated need." }
        return "Room for about \(formatHoursMinutes(hours)) of sleep. That is your estimated need, with about \(formatHoursMinutes(bed.debtHours)) of sleep debt counted in."
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).type(.tonight).foregroundStyle(colors.ink).accessibilityAddTraits(.isHeader)
            if let line = line { Text(line).type(.body).foregroundStyle(colors.quiet) }
        }
        .multilineTextAlignment(.leading)
        .padding(.top, 2)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func windDownLine(_ action: SuggestedAction) -> String {
        today.bedtime.map { "\(action.minutes) min, from \(model.clock(minute: $0.windDownMinute))" } ?? "\(action.minutes) min"
    }

    private func lastNight(_ slept: Double, _ need: Double) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Last night").type(.label)
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(colors.track)
                    Capsule().fill(colors.sleep).frame(width: geo.size.width * min(max(slept / need, 0.04), 1))
                }
            }
            .frame(height: 12)
            ViewThatFits(in: .horizontal) {
                HStack {
                    Text("Slept \(formatHoursMinutes(slept))")
                    Spacer()
                    Text("Needed about \(formatHoursMinutes(need))")
                }
                VStack(alignment: .leading) {
                    Text("Slept \(formatHoursMinutes(slept))")
                    Text("Needed about \(formatHoursMinutes(need))")
                }
            }
            .type(.small).foregroundStyle(colors.quiet)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Last night: \(formatHoursMinutes(slept)) of about \(formatHoursMinutes(need)) needed")
    }
}

/// A suggested step and a way to put it in today's plan.
struct ActionRow: View {
    let action: SuggestedAction
    let planned: Bool
    let line: String
    let add: () -> Void
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 12))
        layout {
            VStack(alignment: .leading, spacing: 2) {
                Text(action.title).type(.row).foregroundStyle(colors.ink)
                Text(line).type(.small).foregroundStyle(colors.quiet)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if planned {
                Label("In today’s plan", systemImage: "checkmark").type(.label).foregroundStyle(colors.primary)
            } else {
                Button("Add", action: add).buttonStyle(SoftButton()).accessibilityLabel("Add \(action.title) to today’s plan")
            }
        }
        .padding(.vertical, 8)
    }
}

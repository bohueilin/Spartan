import SpartanKit
import SwiftUI

/// Which of the last seven days held a completed step, and the goal. Nothing here counts runs, resets
/// or shows a zero.
struct ProgressScreen: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @Environment(\.colorScheme) private var scheme
    @State private var wizard: Wizard?

    struct Wizard: Identifiable {
        let id = UUID()
        let current: GoalPreset?
    }

    var body: some View {
        let block = Block.week(dark: scheme == .dark)
        let active = store.activeDays.filter { $0 }.count
        TabPage(block: block) {
            VStack(alignment: .leading, spacing: 0) {
                if active == 0 {
                    LoudText(text: "Your week starts with one action", size: 38, archivo: false).padding(.top, 16).padding(.bottom, 10)
                } else {
                    WeekCount(active: active)
                }
                Text(active == 0 ? "Check off one thing on Today and it shows up here." : active == 7 ? "Rest days belong in a week too." : "Missed days don’t undo the rest.")
                    .type(.body).padding(.bottom, 20)
                WeekTiles(days: store.activeDays, today: store.today.day, block: block)
            }
            .padding(.horizontal, Gutter.page).padding(.bottom, 28)
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(block.ink)
            .background(block.fill)
            VStack(alignment: .leading, spacing: 14) {
                if active == 0 { Button("Open today’s plan") { model.tab = .today }.buttonStyle(FilledButton()) }
                if let goal = store.activeGoal, store.weeklyReviewDue { checkIn(goal) }
                GoalCard(model: model, store: store) { wizard = Wizard(current: $0) }
                if let notice = model.goalNotice {
                    Card {
                        Text(notice).type(.small)
                        Button("Got it") { model.goalNotice = nil }.buttonStyle(TextButton())
                    }
                }
            }
            .padding(.horizontal, Gutter.page).padding(.top, 20).padding(.bottom, 40)
        }
        .blockBar(block) { Text("Progress").type(.label) } trailing: { EmptyView() }
        .sheet(item: $wizard) { GoalWizard(model: model, store: store, current: $0.current) }
    }

    private func checkIn(_ goal: Goal) -> some View {
        Card {
            Text("How should next week go?").type(.section).accessibilityAddTraits(.isHeader)
            Text("Your goal is to \(Words.name(goal).lowercased()). A quiet week means it needs adjusting, not you.").type(.small)
            FlowLayout(spacing: 16) {
                Button("Keep it") {
                    if model.change({ try $0.keepGoal() }) != nil { model.goalNotice = "Kept for another week. Steady beats perfect." }
                }
                .buttonStyle(SoftButton())
                Button("Change it") { wizard = Wizard(current: GoalPreset.forGoalType(goal.type)) }.buttonStyle(TextButton())
                Button("Pause") {
                    if model.change({ try $0.setGoal(goal.id, .paused) }) != nil {
                        model.goalNotice = "Goal paused. If the week got away from you, the goal needs adjusting, not you. Resume it from Progress anytime."
                    }
                }
                .buttonStyle(TextButton())
            }
            .padding(.top, 6)
        }
    }
}

private struct WeekCount: View {
    let active: Int
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(alignment: .center, spacing: 12))
        layout {
            Text("\(active)").font(.system(size: 88, weight: .bold)).tracking(-3)
            Text("of 7 days active").type(.page)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(active == 7 ? "An action on each of the last 7 days" : "An action on \(active) of the last 7 days")
        .accessibilityAddTraits(.isHeader)
    }
}

/// Seven days side by side: filled with a check when something was done, only outlined when not.
private struct WeekTiles: View {
    let days: [Bool]
    let today: Int
    let block: Block

    var body: some View {
        HStack(spacing: 6) {
            ForEach(Array(days.enumerated()), id: \.offset) { index, done in
                let day = today - 6 + index
                let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
                VStack(spacing: 6) {
                    ZStack {
                        if done {
                            shape.fill(block.ink)
                            Image(systemName: "checkmark").font(.system(size: 18, weight: .bold)).foregroundStyle(block.fill)
                        } else {
                            shape.strokeBorder(block.ink.opacity(0.65), lineWidth: 1.5)
                        }
                    }
                    .frame(height: 56)
                    Text(Words.date(day, "EEEEE")).font(.system(size: 14, weight: day == today ? .bold : .regular)).underline(day == today)
                }
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(Words.date(day, "EEEE")), \(done ? "action completed" : "no action logged")")
            }
        }
    }
}

private struct GoalCard: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    let openWizard: (GoalPreset?) -> Void
    @State private var retiring = false
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        Card(outlined: true) {
            if let goal = store.activeGoal {
                let layout = size.isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 14)) : AnyLayout(HStackLayout(spacing: 16))
                layout {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(Words.name(goal)).type(.section).accessibilityAddTraits(.isHeader)
                        Text(sentence(Words.target(goal))).type(.small).foregroundStyle(colors.quiet)
                        if let progress = store.goalProgress, let standing = Words.standing(goal, progress, sleep: sleep, today: store.today.day, gentle: gentle) {
                            Text(standing).type(.small)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    if let progress = store.goalProgress { ring(goal, progress) }
                }
                FlowLayout(spacing: 20) {
                    Button("Change goal") { openWizard(GoalPreset.forGoalType(goal.type)) }.buttonStyle(TextButton())
                    Button("Retire goal") { retiring = true }.buttonStyle(TextButton())
                }
                .confirmationDialog("Retire this goal?", isPresented: $retiring, titleVisibility: .visible) {
                    Button("Retire goal", role: .destructive) { model.change { try $0.setGoal(goal.id, .abandoned) } }
                    Button("Keep it", role: .cancel) {}
                } message: { Text("Your plan stops leaning toward it. Everything you’ve done and logged stays.") }
            } else if let paused = store.pausedGoal {
                Text(Words.name(paused)).type(.section).accessibilityAddTraits(.isHeader)
                Text("Paused. \(sentence(Words.target(paused)))").type(.small).foregroundStyle(colors.quiet)
                FlowLayout(spacing: 16) {
                    Button("Resume") {
                        if model.change({ try $0.setGoal(paused.id, .active) }) != nil { model.goalNotice = "Goal resumed. Tomorrow’s plan leans toward it again." }
                    }
                    .buttonStyle(SoftButton())
                    Button("Set a new goal") { openWizard(nil) }.buttonStyle(TextButton())
                }
                .padding(.top, 6)
            } else {
                Text("Pick one goal").type(.section).accessibilityAddTraits(.isHeader)
                Text("Your plan leans toward it, one week at a time.").type(.small).foregroundStyle(colors.quiet)
                Button("Choose a goal") { openWizard(nil) }.buttonStyle(SoftButton()).padding(.top, 8)
            }
        }
    }

    private var gentle: Bool { store.today.activities.isGentlePlan }
    private var sleep: Signal? { store.today.source == .imported ? store.today.shownSignals.first { $0.metric == .sleepPerformance } : nil }
    private func sentence(_ text: String) -> String { text.prefix(1).uppercased() + text.dropFirst() }

    @ViewBuilder
    private func ring(_ goal: Goal, _ progress: GoalProgress) -> some View {
        let target = Int(max(goal.targetValue, 1).rounded())
        if let done = progress.sessionsThisWeek {
            // Before the first session the ring says how many are to go, never a large zero. A gentle day
            // does not urge.
            if done > 0 {
                GoalRing(fraction: progress.fraction, number: "\(done)", caption: "of \(target)", spoken: "\(done) of \(target) in the last 7 days")
            } else if !gentle {
                GoalRing(fraction: 0, number: "\(target)", caption: "to go", spoken: "None logged in the last 7 days, \(target) to go")
            }
        } else if progress.onTrack != nil, progress.fraction.isFinite, progress.fraction >= 0.005 {
            let percent = Int((progress.fraction * 100).rounded())
            GoalRing(fraction: progress.fraction, number: "\(percent)%", caption: "there", spoken: "\(percent)% of the way to your goal")
        }
    }
}

private struct GoalRing: View {
    let fraction: Double
    let number: String
    let caption: String
    let spoken: String
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        ZStack {
            Circle().inset(by: 4).stroke(colors.hairline, lineWidth: 8)
            Circle().inset(by: 4).trim(from: 0, to: min(max(fraction, 0), 1)).stroke(colors.primary, style: StrokeStyle(lineWidth: 8, lineCap: .round)).rotationEffect(.degrees(-90))
            VStack(spacing: 0) {
                Text(number).type(.step)
                Text(caption).type(.mark).foregroundStyle(colors.quiet)
            }
        }
        .frame(width: 84 * min(max(size.scale, 1), 2), height: 84 * min(max(size.scale, 1), 2))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken)
    }
}

/// Lays its views in a row and starts a new one when they no longer fit.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = place(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: proposal.width ?? rows.map { $0.x + $0.size.width }.max() ?? 0, height: rows.map { $0.y + $0.size.height }.max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, spot) in zip(subviews, place(subviews, width: bounds.width)) {
            view.place(at: CGPoint(x: bounds.minX + spot.x, y: bounds.minY + spot.y), proposal: ProposedViewSize(spot.size))
        }
    }

    private func place(_ subviews: Subviews, width: CGFloat) -> [(x: CGFloat, y: CGFloat, size: CGSize)] {
        var x: CGFloat = 0, y: CGFloat = 0, height: CGFloat = 0
        return subviews.map { view in
            let size = view.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0 && x + size.width > width {
                x = 0
                y += height + 8
                height = 0
            }
            defer {
                x += size.width + spacing
                height = max(height, size.height)
            }
            return (x, y, size)
        }
    }
}

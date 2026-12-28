import SpartanKit
import SwiftUI

/// The day: one answer on a field of color, the step to do now, the rest in the order it happens, and
/// the night it ends with.
struct TodayScreen: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    /// Only so that "Why?" can be drawn open in a picture.
    var opensWhy = false
    @Environment(\.colorScheme) private var scheme
    @State private var sheet: Sheet?
    @State private var showsAll = false
    @State private var changesAnswer = false

    enum Sheet: Identifiable {
        case step(String), debrief(DailyActivity), planSettings, history

        var id: String {
            switch self {
            case .step(let id): return id
            case .debrief(let step): return "debrief-" + step.id
            case .planSettings: return "settings"
            case .history: return "history"
            }
        }
    }

    var body: some View {
        let today = store.today
        let page = TodayPage(today, goal: store.activeGoal?.type, minuteOfDay: model.minuteOfDay)
        let block = Block.today(page.block, dark: scheme == .dark)
        TabPage(block: block, below: Palette.night.page) {
            poster(today, page, block)
            if page.asksHowYouFeel && (today.feel == nil || changesAnswer) {
                FeelQuestion(picked: today.feel) { feel in
                    changesAnswer = false
                    model.change { try $0.answer(feel) }
                }
            }
            if today.activities.isEmpty { emptyPlan(today) }
            DayList(model: model, page: page, showsAll: $showsAll, banner: today.safetyBanner, windDownAt: windDownAt(today), toggle: toggle) { sheet = .step($0.id) }
            NightPanel(model: model, today: today, page: page, toggle: toggle, open: { sheet = .step($0.id) }, setBedtime: { sheet = .planSettings }) {
                foot(today)
            }
        }
        .blockBar(block) { dateButton(today) } trailing: {
            if store.usesSample { SampleLabel { model.open(.whoop) } }
        }
        .sheet(item: $sheet) { sheet in content(of: sheet, today) }
    }

    // MARK: - The block

    private func poster(_ today: Today, _ page: TodayPage, _ block: Block) -> some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                if let info = store.importInfo { ImportDates(info: info) { model.open(.whoop) }.padding(.top, 4) }
                LoudText(text: page.headline).padding(.top, 16).padding(.bottom, 12)
                switch today.verdict {
                case .ready(let verdict): ReadyWords(model: model, store: store, verdict: verdict, page: page, block: block, whyOpen: opensWhy)
                case .pending(let reason, let last): pending(today, page, reason, last)
                }
            }
            .padding(.horizontal, Gutter.page)
            .padding(.bottom, page.raised == nil ? 28 : 28 + 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(block.ink)
            .background(block.fill)
            if let step = page.raised {
                NextStep(step: step, page: page, detail: detail(step, windDownAt(today)), toggle: { toggle(step) }, open: { sheet = .step(step.id) }, skip: { model.skip(step) })
                    .padding(.horizontal, Gutter.page)
                    .padding(.top, -28)
            }
        }
    }

    private func pending(_ today: Today, _ page: TodayPage, _ reason: PendingReason, _ last: Int?) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            if let feel = today.feel {
                Text("Planned from how you feel: \(feel.label.lowercased())").type(.row)
                Text("There is no score for today yet.").type(.body)
                if !page.finished {
                    Button("Change my answer") { withAnimation { changesAnswer.toggle() } }.buttonStyle(TextButton(underlined: true, color: .primary))
                }
            } else {
                HStack(alignment: .center, spacing: 16) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(note(today, reason, last)).type(.row)
                        if reason == .noData && !page.finished {
                            Text("Import your WHOOP export to see your own recovery, sleep and strain.").type(.body)
                        }
                    }
                    .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                    if store.importInfo != nil && !page.finished { NoScoreCircle() }
                }
                if page.needsNewerExport {
                    Button("Import a newer export") { model.open(.whoop) }.buttonStyle(FilledButton(needsYou: true)).padding(.top, 10)
                }
            }
        }
    }

    private func note(_ today: Today, _ reason: PendingReason, _ last: Int?) -> String {
        switch reason {
        case .stale where store.importInfo != nil:
            return "Your files end on \(Words.date(last ?? today.day, "EEEMMMd").replacingOccurrences(of: " ", with: "\u{00A0}")). Spartan will not guess."
        case .stale: return "Waiting on newer WHOOP data"
        case .noCompletedCycle: return "Your files have no recovery score for today."
        case .noData, .syncFailed: return "No WHOOP data yet"
        }
    }

    private func dateButton(_ today: Today) -> some View {
        let words = Words.date(today.day, "EEEEMMMd")
        let hasHistory = today.signals.contains { $0.metric == .recoveryScore }
        return Group {
            if hasHistory {
                Button { sheet = .history } label: {
                    HStack(spacing: 4) {
                        Text(words).type(.label)
                        Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold)).accessibilityHidden(true)
                    }
                    .frame(minHeight: 44)
                }
                .buttonStyle(PlainPress())
                .accessibilityHint("Recovery history")
            } else {
                Text(words).type(.label)
            }
        }
    }

    // MARK: - Below the block

    @ViewBuilder
    private func emptyPlan(_ today: Today) -> some View {
        if store.importInfo == nil {
            VStack(alignment: .leading, spacing: 4) {
                Button("Import my WHOOP export") { model.open(.whoop) }.buttonStyle(FilledButton(needsYou: true))
                Button("Use sample data") { model.change { try $0.useSample(true) } }.buttonStyle(TextButton())
            }
            .padding(.horizontal, Gutter.page).padding(.vertical, 20)
        }
    }

    @ViewBuilder
    private func foot(_ today: Today) -> some View {
        if store.offersReminders {
            Card {
                Text("Want a reminder for your plan?").type(.row)
                Text("Get a note each morning. On days you open Spartan, get one more in the evening if steps are still open. Turn them off in Reminders.").type(.small)
                HStack(spacing: 20) {
                    Button("Turn on") { Task { await model.setReminders(true) } }.buttonStyle(SoftButton())
                    Button("Not now") { model.change { try $0.setReminders(false) } }.buttonStyle(TextButton())
                }
                .padding(.top, 8)
            }
        } else if store.importInfo == nil && !today.activities.isEmpty {
            Button { model.open(.whoop) } label: {
                Card {
                    Text("Your WHOOP data").type(.row)
                    Text(store.usesSample ? "This is sample data. Import your WHOOP export to see your own recovery, sleep and strain."
                            : "Import a recent WHOOP export to update your plan.").type(.small)
                }
                .multilineTextAlignment(.leading)
            }
            .buttonStyle(PlainPress())
        }
    }

    @ViewBuilder
    private func content(of sheet: Sheet, _ today: Today) -> some View {
        switch sheet {
        case .step(let id):
            if let step = today.activities.first(where: { $0.id == id }) {
                StepSheet(model: model, step: step, setAside: today.activities.isGentlePlan && !step.fitsGentlePlan, detail: detail(step, nil),
                          limits: store.constraints.limitsNote) {
                    self.sheet = nil
                    toggle(step)
                }
            }
        case .debrief(let step): DebriefSheet(model: model, step: step, repeats: store.alreadyLogged(step))
        case .planSettings: PlanSettingsSheet(model: model, store: store)
        case .history: HistorySheet(model: model, today: today)
        }
    }

    /// Checking off a workout asks how it went, once the sheet it came from is gone.
    private func toggle(_ step: DailyActivity) {
        let asks = step.status != .done && SpartanStore.debriefed.contains(step.category)
        model.toggle(step)
        if asks { DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) { sheet = .debrief(step) } }
    }

    private func windDownAt(_ today: Today) -> String? {
        guard let bed = today.bedtime, !SleepPlanner.isPastLightsOut(bed, nowMinuteOfDay: model.minuteOfDay) else { return nil }
        return model.clock(minute: bed.windDownMinute)
    }

    private func detail(_ step: DailyActivity, _ windDownAt: String?) -> String { step.detail(model, windDownAt: windDownAt) }
}

@MainActor
extension DailyActivity {
    /// What is known about an open step: that it was put off, when it is best started, or how long it takes.
    func detail(_ model: AppModel, windDownAt: String? = nil) -> String {
        switch status {
        case .skipped: return "Skipped for today"
        case .snoozed: return snoozedUntilMillis.map { "Snoozed until \(model.clock(millis: $0))" } ?? "Snoozed"
        default:
            if let at = windDownAt, let windDown = ActionPlaybook.forMetric(.sleepDebt).first, ActionPlaybook.isPlanned(windDown, today: [self]) {
                return "\(estimatedMinutes) min, from \(at)"
            }
            return "\(estimatedMinutes) min"
        }
    }
}

extension DayFeel {
    var label: String {
        switch self {
        case .wornOut: return "Worn out"
        case .tired: return "A bit tired"
        case .good: return "Good"
        }
    }
}

// MARK: - A scored day

private struct ReadyWords: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    let verdict: ReadyVerdict
    let page: TodayPage
    let block: Block
    @Environment(\.dynamicTypeSize) private var size
    @State var whyOpen: Bool

    var body: some View {
        let recovery = store.today.shownSignals.first { $0.metric == .recoveryScore }
        let layout = size.isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12)) : AnyLayout(HStackLayout(alignment: .center, spacing: 16))
        VStack(alignment: .leading, spacing: 0) {
            layout {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Recovery").type(.label)
                    if let note = page.adjustedNote {
                        Text(note).type(.row)
                    } else if let signal = recovery {
                        Text(Words.position(signal)).type(.row)
                        if let usual = Words.usual(signal) { Text("Your usual \(usual)").type(.row) }
                    }
                    Button(whyOpen ? "Hide" : "Why?") { withAnimation(.settle) { whyOpen.toggle() } }
                        .buttonStyle(TextButton(underlined: true, color: block.ink))
                        .accessibilityValue(whyOpen ? "Expanded" : "Collapsed")
                }
                .fixedSize(horizontal: false, vertical: true)
                if !size.isLarge { Spacer(minLength: 0) }
                Button { model.open(.reading(.recoveryScore)) } label: { ScoreCircle(score: verdict.recoveryScore, zone: verdict.zone.label, block: block) }
                    .buttonStyle(PlainPress())
                    .accessibilityLabel("Recovery \(verdict.zone.label), \(verdict.recoveryScore) percent")
                    .accessibilityHint("Open Recovery details")
            }
            RecoveryScale(score: verdict.recoveryScore, usual: recovery.flatMap { s in s.normalLow.flatMap { low in s.normalHigh.map { low...max($0, low) } } }, block: block,
                          plays: store.revealPlayedDay != verdict.cycleEpochDay) { model.change { try $0.markRevealPlayed(verdict.cycleEpochDay) } }
                .padding(.top, 14)
            if whyOpen { WhyCard(model: model, today: store.today, verdict: verdict, plan: page.plan).padding(.top, 16) }
        }
    }
}

extension Animation {
    /// One short settle. The system leaves it out when motion is reduced.
    static var settle: Animation { .spring(response: 0.35, dampingFraction: 0.9) }
}

/// The score and its zone word, in the block's own two colors swapped.
private struct ScoreCircle: View {
    let score: Int
    let zone: String
    let block: Block
    @Environment(\.pageWidth) private var pageWidth
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let across = 126 * min(pageWidth / 360, 1) * min(max(size.scale, 1), 1.6)
        VStack(spacing: 0) {
            Text("\(score)%").font(Font(Archivo.font(across * 0.31))).tracking(-1)
            Text(zone).type(.label)
        }
        .foregroundStyle(block.fill)
        .frame(width: across, height: across)
        .background(block.ink, in: Circle())
    }
}

/// Where the score will be.
private struct NoScoreCircle: View {
    @Environment(\.pageWidth) private var pageWidth
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        if !size.isLarge {
            let across = 126 * min(pageWidth / 360, 1)
            Text("No score").type(.label).multilineTextAlignment(.center)
                .frame(width: across, height: across)
                .overlay(Circle().inset(by: 1.5).stroke(style: StrokeStyle(lineWidth: 3, dash: [6, 6])))
                .accessibilityHidden(true)
        }
    }
}

/// The score on a line from 0 to 100, over the band that is the person's own usual. It travels there
/// once each morning, and never when motion is reduced.
private struct RecoveryScale: View {
    let score: Int
    let usual: ClosedRange<Double>?
    let block: Block
    let plays: Bool
    let played: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var arrived = false

    var body: some View {
        GeometryReader { geo in
            let width = geo.size.width - 24
            ZStack(alignment: .leading) {
                if let usual = usual {
                    Rectangle().fill(block.ink.opacity(0.8)).frame(width: max(width * (usual.upperBound - usual.lowerBound) / 100, 3), height: 14)
                        .offset(x: 12 + width * usual.lowerBound / 100)
                }
                Capsule().strokeBorder(block.ink, lineWidth: 2).frame(height: 14)
                ZStack {
                    Circle().fill(block.ink)
                    Circle().fill(block.fill).padding(2)
                    Circle().fill(block.ink).padding(5)
                }
                .frame(width: 24, height: 24)
                .offset(x: width * CGFloat(!plays || arrived || reduceMotion ? score : 0) / 100)
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: 24)
        .accessibilityHidden(true)
        .onAppear {
            guard plays else { return }
            withAnimation(.spring(response: 0.8, dampingFraction: 0.85)) { arrived = true }
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.2, execute: played)
        }
    }
}

/// Why today looks like this: the conclusion, each reading against the usual with what it put in the
/// plan, then the facts that have no usual.
private struct WhyCard: View {
    @ObservedObject var model: AppModel
    let today: Today
    let verdict: ReadyVerdict
    let plan: [DailyActivity]
    @Environment(\.palette) private var colors

    private var drivers: [Signal] {
        [.recoveryScore, .hrvRmssd, .restingHeartRate, .sleepPerformance].compactMap { metric in today.shownSignals.first { $0.metric == metric } }
            + today.shownSignals.filter { $0.metric == .respiratoryRate && $0.position == .above }
    }

    var body: some View {
        Card {
            Text(today.why.conclusion).type(.row)
            if drivers.isEmpty {
                ForEach(today.why.reasons, id: \.self) { Text($0).type(.small) }
            } else {
                Rows(items: drivers.map { $0.metric }) { metric in
                    if let signal = drivers.first(where: { $0.metric == metric }) {
                        Button { model.open(.reading(metric)) } label: {
                            LinkRow(title: Words.name(metric), line: [Words.position(signal), plan.answer(to: metric).first.map { "In your plan: \($0.title)" }]
                                        .compactMap { $0 }.joined(separator: "\n"), value: Words.value(signal.latest, metric))
                        }
                        .buttonStyle(PlainPress())
                    }
                }
            }
            ForEach(facts, id: \.self) { Text($0).type(.small).foregroundStyle(colors.quiet) }
        }
        .foregroundStyle(colors.ink)
    }

    private var facts: [String] {
        var facts: [String] = []
        if let strain = today.why.strain, !drivers.isEmpty { facts.append(strain) }
        if let before = verdict.previousRecoveryScore {
            facts.append(verdict.recoveryScore == before ? "Same as yesterday" : "\(verdict.recoveryScore > before ? "Up" : "Down") from \(before)% yesterday")
        }
        if let target = verdict.strainTarget ?? today.strainTarget { facts.append(Words.strainTarget(target)) }
        return facts
    }
}

extension Array where Element == DailyActivity {
    /// The steps a reading put in the plan. "Why?" on Today and Insights both read it here.
    func answer(to metric: MetricType) -> [DailyActivity] {
        let rules: Set<String> = [RuleIds.lowRecovery, RuleIds.goodRecoveryGreenlight, RuleIds.poorSleep, RuleIds.lowHrvTrend, RuleIds.elevatedRhrTrend]
        return filter { rules.contains($0.ruleId) && $0.relatedMetric == metric && $0.status != .skipped }
    }
}

// MARK: - A day without a score

private struct FeelQuestion: View {
    let picked: DayFeel?
    let pick: (DayFeel) -> Void
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isLarge ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))
        VStack(alignment: .leading, spacing: 4) {
            Text("How do you feel today?").type(.section).accessibilityAddTraits(.isHeader)
            Text("Spartan can plan the day from your answer.").type(.small).foregroundStyle(colors.quiet)
            layout {
                ForEach([DayFeel.wornOut, .tired, .good], id: \.self) { feel in
                    Button { pick(feel) } label: {
                        Text(feel.label).type(.label).multilineTextAlignment(.center)
                            .padding(.horizontal, 6)
                            .frame(maxWidth: .infinity, minHeight: 56)
                            .foregroundStyle(feel == picked ? colors.onPrimary : colors.onSoft)
                            .background(feel == picked ? colors.primary : colors.soft, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }
                    .buttonStyle(PlainPress())
                    .accessibilityAddTraits(feel == picked ? .isSelected : [])
                }
            }
            .padding(.top, 10)
        }
        .padding(.horizontal, Gutter.page).padding(.top, 20).padding(.bottom, 12)
    }
}

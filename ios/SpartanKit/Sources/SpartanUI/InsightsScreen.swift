import SpartanKit
import SwiftUI

/// Which readings are outside the person's usual, and which way. Everything about one is on its page.
struct InsightsScreen: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @Environment(\.colorScheme) private var scheme
    @Environment(\.palette) private var colors

    var body: some View {
        let today = store.today
        let shown = today.shownSignals.filter { ($0.dates.last ?? today.day) > today.day - 30 }
        let block = shown.isEmpty ? Block.today(.noScore, dark: scheme == .dark) : .insights(dark: scheme == .dark)
        TabPage(block: block) {
            VStack(alignment: .leading, spacing: 0) {
                if shown.isEmpty {
                    let none = today.signals.isEmpty
                    LoudText(text: none ? "No readings yet" : "No readings in the last 30 days", size: 38, archivo: false).padding(.vertical, 16)
                    Text(none ? "Import your WHOOP export to see each day against your usual." : "Import a newer WHOOP export to bring this page up to date.").type(.body)
                    Button("Open WHOOP data") { model.open(.whoop) }.buttonStyle(FilledButton(needsYou: true)).padding(.top, 20)
                } else {
                    let words = Words.insights(shown, today: today.day)
                    if let info = store.importInfo { ImportDates(info: info) { model.open(.whoop) }.padding(.top, 4) }
                    LoudText(text: words.headline, size: 38, archivo: false).padding(.top, 16).padding(.bottom, 10)
                    Text(words.line).type(.body)
                }
            }
            .padding(.horizontal, Gutter.page).padding(.bottom, 28)
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(block.ink)
            .background(block.fill)
            if !shown.isEmpty { readings(shown, today).padding(.horizontal, Gutter.page).padding(.top, 8).padding(.bottom, 40) }
        }
        .blockBar(block) { Text("Insights").type(.label) } trailing: {
            if store.usesSample { SampleLabel { model.open(.whoop) } }
        }
    }

    private func readings(_ shown: [Signal], _ today: Today) -> some View {
        let newest = shown.compactMap { $0.dates.last }.max()
        let outside = shown.filter { $0.position == .above || $0.position == .below }
        let within = shown.filter { $0.position == .within }
        let learning = shown.filter { $0.position == .learning }
        let changed = changedToday(outside, today)
        return VStack(alignment: .leading, spacing: 0) {
            Rows(items: outside.map { $0.metric }) { metric in outside.first { $0.metric == metric }.map { row($0, today, newest) } }
            if !changed.isEmpty {
                SectionTitle("What this changed today")
                Rows(items: changed.map { $0.metric }) { metric in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(Words.name(metric)).type(.row)
                        Text("In your plan: \(changed.first { $0.metric == metric }?.steps ?? "")").type(.small).foregroundStyle(colors.quiet)
                    }
                    .padding(.vertical, 12)
                    .accessibilityElement(children: .combine)
                }
            }
            if !within.isEmpty {
                SectionTitle("In your usual")
                Rows(items: within.map { $0.metric }) { metric in within.first { $0.metric == metric }.map { row($0, today, newest) } }
            }
            if !learning.isEmpty {
                if learning.count < shown.count { SectionTitle("Learning your usual") }
                Rows(items: learning.map { $0.metric }) { metric in learning.first { $0.metric == metric }.map { row($0, today, newest) } }
            }
            Text("Open any reading for its history.").type(.label).foregroundStyle(colors.quiet).padding(.top, 16)
            if !today.weekdayEffects.isEmpty {
                SectionTitle("Patterns")
                ForEach(today.weekdayEffects, id: \.stressorDay) { effect in
                    VStack(alignment: .leading, spacing: 2) {
                        Text("\(effect.stressorDay.next.displayName) mornings run lower").type(.row)
                        Text("Recovery is about \(Int(abs(effect.recoveryDelta).rounded())) points below your average, over \(effect.sampleWeeks) mornings")
                            .type(.small).foregroundStyle(colors.quiet)
                    }
                    .padding(.vertical, 12)
                    .accessibilityElement(children: .combine)
                }
            }
            Text("For questions about your health, speak with a healthcare professional.").type(.small).foregroundStyle(colors.quiet).padding(.top, 20)
        }
    }

    /// What the readings outside the usual put in today's plan. Empty unless the plan came from today's
    /// score, and on a gentle day, when nothing here may suggest training.
    private func changedToday(_ outside: [Signal], _ today: Today) -> [(metric: MetricType, steps: String)] {
        guard case .ready = today.verdict, !today.activities.isGentlePlan else { return [] }
        return outside.filter { $0.dates.last == today.day }.compactMap { signal in
            let steps = today.activities.answer(to: signal.metric).map { $0.title }
            guard let first = steps.first else { return nil }
            return (signal.metric, ([first] + steps.dropFirst().map { $0.prefix(1).lowercased() + $0.dropFirst() }).joined(separator: ", "))
        }
    }

    private func row(_ signal: Signal, _ today: Today, _ newest: Int?) -> some View {
        let name = Words.name(signal.metric)
        let day = signal.dates.last
        // The headline has the day all rows share. A row that differs carries its own.
        let title = day == nil || day == newest ? name : "\(name) from \(Words.dayInSentence(day ?? today.day, today: today.day))"
        let value = Words.value(signal.latest, signal.metric)
        let usual = Words.usual(signal)
        return Button { model.open(.reading(signal.metric)) } label: {
            if signal.position == .above || signal.position == .below {
                OutsideRow(title: title, line: "\(Words.position(signal)), \(usual ?? "")", value: value, above: signal.position == .above)
            } else {
                LinkRow(title: title, line: usual.map { "Your usual \($0)" }, value: value)
            }
        }
        .buttonStyle(PlainPress())
        .accessibilityHint("Open \(name) details")
    }
}

/// The arrow is a direction in the page's own ink. It is never red or green, because neither way is good
/// or bad.
private struct OutsideRow: View {
    let title: String
    let line: String
    let value: String
    let above: Bool
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 12))
        HStack(alignment: size.isLarge ? .top : .center, spacing: 14) {
            Image(systemName: above ? "arrow.up" : "arrow.down").font(.system(size: 18, weight: .bold)).foregroundStyle(colors.page)
                .frame(width: 40, height: 40).background(colors.ink, in: RoundedRectangle(cornerRadius: 12, style: .continuous)).accessibilityHidden(true)
            layout {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).type(.row)
                    Text(line).type(.small).foregroundStyle(colors.quiet)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Text(value).type(.page).fixedSize()
            }
        }
        .foregroundStyle(colors.ink)
        .multilineTextAlignment(.leading)
        .padding(.vertical, 12)
        .frame(minHeight: 72)
        .contentShape(Rectangle())
    }
}

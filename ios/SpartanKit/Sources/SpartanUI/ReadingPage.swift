import Charts
import SpartanKit
import SwiftUI

/// One reading: how far it is from the person's usual, what that means today, and the days before it.
struct ReadingPage: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    let metric: MetricType
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size
    @State private var days = 7

    var body: some View {
        let today = store.today
        let name = Words.name(metric)
        let signal = today.shownSignals.first { $0.metric == metric }
        let gentle = today.activities.isGentlePlan
        DetailPage(title: name) {
            if let signal = signal {
                number(signal, today)
                Text(gentle ? "Today’s plan stays gentle. Stop any activity that hurts." : Words.meaning(signal, today: today.day)).type(.body).padding(.top, 14)
                if signal.history.count > 1 && signal.dates.count == signal.history.count { chart(signal, today).padding(.top, 20) }
                let actions = Suggestions.fitting(metric, signal, today)
                if !actions.isEmpty {
                    SectionTitle("What fits today")
                    ForEach(actions, id: \.key) { action in
                        ActionRow(action: action, planned: ActionPlaybook.isPlanned(action, today: today.activities),
                                  line: "\(action.minutes) min. \(Suggestions.why(action, metric, signal))") { model.add(action, metric) }
                    }
                }
                more(signal, today, name).padding(.top, 24)
            } else {
                Text("No readings yet").type(.step)
                if let entry = MetricGlossary.entry(metric) { Text(entry.sentence).type(.body).foregroundStyle(colors.quiet).padding(.vertical, 8) }
                Button("Open WHOOP data") { model.open(.whoop) }.buttonStyle(SoftButton())
            }
            Text("For questions about your readings, speak with a healthcare professional.").type(.small).foregroundStyle(colors.quiet).padding(.top, 24)
        }
    }

    private func number(_ signal: Signal, _ today: Today) -> some View {
        let learning = signal.position == .learning
        var place = learning ? "Learning your usual, \(signal.baselineDays) of \(SignalEngine.minBaselineDays) days" : Words.position(signal)
        if metric == .recoveryScore { place += ", \(RecoveryZone.of(Int(signal.latest.rounded())).label) zone" }
        if metric == .dayStrain { place += ", \(StrainZone.of(signal.latest).label) zone" }
        var against = [Words.usual(signal).map { "Your usual is \($0)." }, learning ? nil : Words.change(signal, today: today.day).map { $0 + "." }].compactMap { $0 }
        if metric == .sleepPerformance, signal.dates.last == today.day, let slept = today.sleptHours, let need = today.sleepNeedHours {
            against.append("\(formatHoursMinutes(slept)) of about \(formatHoursMinutes(need)) needed.")
        }
        return VStack(alignment: .leading, spacing: 4) {
            if let day = signal.dates.last, day != today.day { Text("From \(Words.dayInSentence(day, today: today.day))").type(.body) }
            Text(Words.value(signal.latest, metric)).type(.display)
            Text(place).type(.row)
            Text(against.joined(separator: " ")).type(.body).foregroundStyle(colors.quiet)
        }
        .accessibilityElement(children: .combine)
    }

    private func chart(_ signal: Signal, _ today: Today) -> some View {
        let last = signal.dates.last ?? today.day
        let all = Array(zip(signal.dates, signal.history))
        let shown = all.filter { $0.0 > last - days }
        let hasMonth = all.filter { $0.0 > last - 30 }.count > all.filter { $0.0 > last - 7 }.count
        let average = shown.map { $0.1 }.reduce(0, +) / Double(max(shown.count, 1))
        let summary = "Average over these \(days) days: \(Words.value(average, metric))" + (shown.count < days ? ", from \(Words.plural(shown.count, "reading"))" : "")
        return Card {
            if hasMonth {
                Picker("Days shown", selection: $days) {
                    Text("Week").tag(7)
                    Text("Month").tag(30)
                }
                .pickerStyle(.segmented).labelsHidden().padding(.bottom, 12)
            }
            Chart {
                if let low = signal.normalLow, let high = signal.normalHigh {
                    RectangleMark(xStart: .value("From", Double(last - days) + 0.4), xEnd: .value("To", Double(last) + 0.6), yStart: .value("Low", low), yEnd: .value("High", high))
                        .foregroundStyle(colors.soft)
                        .accessibilityLabel("Your usual").accessibilityValue(Words.usual(signal) ?? "")
                }
                ForEach(shown, id: \.0) { day, value in
                    LineMark(x: .value("Day", Double(day)), y: .value(Words.name(metric), value), series: .value("Run", run(of: day, in: shown.map { $0.0 })))
                        .foregroundStyle(colors.outline).lineStyle(StrokeStyle(lineWidth: 2))
                        .accessibilityHidden(true)
                    PointMark(x: .value("Day", Double(day)), y: .value(Words.name(metric), value))
                        .symbolSize(day == last ? 110 : days == 7 ? 45 : 16)
                        .foregroundStyle(day == last ? colors.needsYou : colors.outline)
                        .accessibilityLabel(Words.date(day, "EEEEMMMd")).accessibilityValue(Words.value(value, metric))
                }
            }
            .chartXScale(domain: Double(last - days) + 0.4...Double(last) + 0.6)
            .chartYScale(domain: .automatic(includesZero: false))
            .chartXAxis {
                AxisMarks(values: ticks(last)) { mark in
                    AxisValueLabel { if let day = mark.as(Double.self) { axis(Words.date(Int(day), days == 7 ? "EEEEE" : "MMMd")) } }
                }
            }
            .chartYAxis {
                AxisMarks(values: .automatic(desiredCount: 4)) { mark in
                    AxisGridLine().foregroundStyle(colors.hairline)
                    AxisValueLabel { if let value = mark.as(Double.self) { axis(Words.number(value, metric)) } }
                }
            }
            .frame(height: 176)
            if signal.normalLow != nil {
                HStack(spacing: 8) {
                    RoundedRectangle(cornerRadius: 3).fill(colors.soft).frame(width: 18, height: 12).accessibilityHidden(true)
                    Text("Your usual").type(.small)
                }
                .foregroundStyle(colors.quiet).padding(.top, 6)
            }
            Text(summary).type(.small).foregroundStyle(colors.quiet)
        }
    }

    private func ticks(_ last: Int) -> [Double] { (days == 7 ? Array((last - 6)...last) : [last - 28, last - 21, last - 14, last - 7]).map(Double.init) }

    /// The chart is read out day by day, so its marks may stay smaller than the text around it.
    private func axis(_ text: String) -> some View {
        Text(text).font(.system(size: 13 * min(max(size.scale, 1), 1.4))).foregroundStyle(colors.quiet)
    }

    /// The line breaks where a day is missing, so a gap in wear never looks like a reading.
    private func run(of day: Int, in days: [Int]) -> Int {
        var start = day
        let known = Set(days)
        while known.contains(start - 1) { start -= 1 }
        return start
    }

    private func more(_ signal: Signal, _ today: Today, _ name: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if let about = MetricExplainers.forMetric(metric) {
                Fold("About \(name.dropFirst().first?.isUppercase == true ? name : name.lowercased())") {
                    Text(about.whatItIs).type(.body)
                    Text("What moves it").type(.label)
                    ForEach(about.whatMovesIt, id: \.self) { Text("• " + $0).type(.body) }
                    Text("How Spartan uses it").type(.label)
                    Text(about.howSpartanUsesIt).type(.body)
                }
            }
            Fold("How your usual is worked out") {
                Text("Your usual is where about 8 in 10 of your own recent days fell (up to 30 days).").type(.body)
                Text("We use at least \(SignalEngine.minBaselineDays) earlier readings. The latest reading and missing days are left out.").type(.body)
                if let usual = Words.usual(signal) { Text("Yours is \(usual), from \(signal.baselineDays) earlier readings.").type(.body) }
            }
            Fold("All readings") {
                let readings = Array(today.readings.filter { $0.type == metric && $0.recordedAtEpochDay <= Today.newestWholeDay(metric, today.day) }
                    .sorted { $0.recordedAtEpochDay > $1.recordedAtEpochDay })
                if readings.count > 30 { Text("Newest 30 of \(readings.count)").type(.small).foregroundStyle(colors.quiet) }
                ForEach(readings.prefix(30), id: \.recordedAtEpochDay) { reading in
                    HStack {
                        Text(Words.date(reading.recordedAtEpochDay, "EEEMMMd")).type(.body)
                        Spacer()
                        Text(reading.value.map { Words.value($0, metric) } ?? "").type(.row)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            let videos = Suggestions.videos(metric, signal, today)
            if !videos.isEmpty {
                Fold("Videos") {
                    ForEach(videos, id: \.id) { VideoLink(video: $0) }
                    Text("Videos open on YouTube and are made by independent creators. Ease in, keep good form, and stop if anything hurts.")
                        .type(.small).foregroundStyle(colors.quiet)
                }
            }
        }
    }
}

/// A row that opens in place.
struct Fold<Content: View>: View {
    let title: String
    let content: Content
    @State private var open = false
    @Environment(\.palette) private var colors

    init(_ title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.settle) { open.toggle() } } label: {
                HStack {
                    Text(title).type(.row).multilineTextAlignment(.leading)
                    Spacer()
                    Image(systemName: "chevron.down").font(.system(size: 14, weight: .semibold)).foregroundStyle(colors.outline).rotationEffect(.degrees(open ? 180 : 0)).accessibilityHidden(true)
                }
                .foregroundStyle(colors.ink).padding(.vertical, 8).frame(minHeight: 56)
            }
            .buttonStyle(PlainPress())
            .accessibilityValue(open ? "Expanded" : "Collapsed")
            if open { VStack(alignment: .leading, spacing: 10) { content }.padding(.bottom, 16) }
            colors.hairline.frame(height: 1)
        }
    }
}

struct VideoLink: View {
    let video: VideoGuide
    @Environment(\.palette) private var colors

    var body: some View {
        if let url = URL(string: video.url) {
            Link(destination: url) {
                HStack(spacing: 12) {
                    Image(systemName: "play.rectangle").font(.system(size: 22)).foregroundStyle(colors.primary).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(video.title).type(.row).foregroundStyle(colors.ink)
                        Text("\(video.channel), \(video.minutes) min. Opens YouTube").type(.small).foregroundStyle(colors.quiet)
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 52)
            }
        }
    }
}

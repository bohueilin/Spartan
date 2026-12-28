import SpartanKit
import SwiftUI
import UniformTypeIdentifiers

extension View {
    /// The system's file browser, for the CSV files of a WHOOP export.
    func whoopFiles(_ picking: Binding<Bool>, _ model: AppModel) -> some View {
        fileImporter(isPresented: picking, allowedContentTypes: [.commaSeparatedText, .plainText], allowsMultipleSelection: true) { model.importFiles($0) }
    }
}

/// What came of the last import.
struct ImportResult: View {
    @ObservedObject var model: AppModel
    @Environment(\.palette) private var colors

    var body: some View {
        if model.importing {
            HStack(spacing: 12) {
                ProgressView()
                Text("Importing your WHOOP data…").type(.body)
            }
            .frame(minHeight: 52)
        } else if let outcome = model.importOutcome {
            Card(outlined: true) {
                switch outcome {
                case .done(let summary):
                    Text("Import complete").type(.row)
                    let counts = [
                        summary.days > 0 ? "\(summary.days) \(summary.days == 1 ? "day" : "days") of readings" : nil,
                        summary.workouts > 0 ? Words.plural(summary.workouts, "workout") : nil,
                        summary.journalDays > 0 ? Words.plural(summary.journalDays, "journal day") : nil,
                    ].compactMap { $0 }
                    let first = Words.date(summary.firstDay, "MMMd"), last = Words.date(summary.lastDay, "MMMd")
                    Text("Saved \(Words.list(counts)) (\(first == last ? first : "\(first) to \(last)")).").type(.small)
                    if summary.days == 0 { Text("Workouts alone don’t change your plan. Add cycles or sleeps to see your recovery.").type(.small) }
                    if !summary.skippedFiles.isEmpty { Text("Skipped (not recognized): \(summary.skippedFiles.joined(separator: ", "))").type(.small).foregroundStyle(colors.quiet) }
                case .failed(let why):
                    Text("Import didn’t work").type(.row)
                    Text(why).type(.small)
                }
                Button("Dismiss") { model.importOutcome = nil }.buttonStyle(TextButton())
            }
        }
    }
}

/// Where the readings come from: how fresh they are, and how to bring newer ones.
struct WhoopPage: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @State private var picking = false
    @State private var removing = false
    @Environment(\.palette) private var colors

    var body: some View {
        let today = store.today.day
        DetailPage(title: "WHOOP data") {
            VStack(alignment: .leading, spacing: 14) {
                ImportResult(model: model)
                if let info = store.importInfo {
                    status(info, today)
                } else {
                    Text(store.usesSample ? "You’re looking at sample data." : "No readings yet.").type(.section)
                }
                Button(store.importInfo == nil ? "Import my WHOOP export" : "Import a newer export") { picking = true }
                    .buttonStyle(FilledButton(needsYou: (store.importInfo?.lastDay ?? 0) < today)).disabled(model.importing)
            }
            SectionTitle("How to get your files")
            VStack(alignment: .leading, spacing: 12) {
                ForEach(Array(["In the WHOOP app, open More, then Data Export.", "Open the email link within 7 days and unzip it.", "Choose the CSV files here."].enumerated()), id: \.offset) { index, line in
                    HStack(alignment: .firstTextBaseline, spacing: 14) {
                        Text("\(index + 1)").type(.row).monospacedDigit().foregroundStyle(colors.primary)
                        Text(line).type(.body)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .padding(.bottom, 20)
            Fold("What Spartan reads and why") {
                Text("From your files Spartan reads recovery, heart rate, HRV, respiratory rate, sleep, strain, energy burned, workouts and journal entries. They build your plan, stay on this device and are never sold or used for ads.").type(.body)
                Text("Live WHOOP sign-in is not available in this version.").type(.body)
            }
            Fold("What an export leaves out") {
                ForEach(["A live heart rate timeline, though each day and workout has a summary", "Strength Trainer workouts", "Steps, which Spartan doesn’t read from a WHOOP export"], id: \.self) { Text("• " + $0).type(.body) }
            }
            Fold("How often you can export") { Text("Once every 24 hours. WHOOP emails the link, usually within 24 hours.").type(.body) }
            VStack(alignment: .leading, spacing: 0) {
                if store.hasImport { Button("Remove my imported files") { removing = true }.buttonStyle(TextButton()) }
                if store.usesSample {
                    Button("Stop using sample data") { model.change { try $0.useSample(false) } }.buttonStyle(TextButton())
                } else if store.importInfo == nil {
                    Button("Use sample data") { model.change { try $0.useSample(true) } }.buttonStyle(TextButton())
                }
                Button("Export or delete your data") { model.open(.privacy) }.buttonStyle(TextButton())
            }
            .padding(.top, 14)
        }
        .whoopFiles($picking, model)
        .confirmationDialog("Remove imported WHOOP data?", isPresented: $removing, titleVisibility: .visible) {
            Button("Remove", role: .destructive) { model.change { try $0.removeImport() }; model.importOutcome = nil }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This removes the imported readings and workouts from Spartan, and today’s unfinished suggestions based on them. Your export files are not changed.")
        }
    }

    private func status(_ info: ImportInfo, _ today: Int) -> some View {
        let current = info.lastDay >= today
        return HStack(alignment: .top, spacing: 14) {
            Image(systemName: current ? "checkmark.circle" : "clock.arrow.circlepath").font(.system(size: 24)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text("Last import").type(.label)
                Text(info.importedWords).type(.step)
                let day = Words.date(info.lastDay, "EEEMMMd")
                Text(current ? "Up to date, with readings through \(day)." : "No readings after \(day).").type(.body)
            }
        }
        .foregroundStyle(current ? colors.onSoft : colors.onNotice)
        .padding(18).frame(maxWidth: .infinity, alignment: .leading)
        .background(current ? colors.soft : colors.notice, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .accessibilityElement(children: .combine)
    }
}

/// What stays here, what can leave, and how to take it or delete it.
struct PrivacyPage: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @State private var deleting = false
    @Environment(\.palette) private var colors

    var body: some View {
        DetailPage(title: "Privacy") {
            VStack(alignment: .leading, spacing: 14) {
                fact("iphone", "Stays on this device")
                fact("eye.slash", "No Spartan account, ads or tracking")
                fact("square.and.arrow.up", "You choose when to share")
            }
            .padding(.vertical, 8)
            SectionTitle("Export my data")
            Text("One CSV file with your readings, workouts, plans, goals and settings. The app you choose will receive your health data.").type(.body).foregroundStyle(colors.quiet)
            ShareLink(item: ExportFile(text: store.export()), preview: SharePreview("Spartan export")) { Text("Export my data") }
                .buttonStyle(SoftButton()).padding(.top, 10)
            SectionTitle("What comes in and goes out")
            VStack(alignment: .leading, spacing: 10) {
                Text("Plans use the WHOOP files you import, or clearly labeled sample data. Sample readings are never mixed with your own.")
                Text("Spartan has no servers and sends no usage data or crash reports. Sharing an export or opening an external link involves the destination app.")
            }
            .type(.body).foregroundStyle(colors.quiet)
            if let policy = (Bundle.main.object(forInfoDictionaryKey: "SpartanPrivacyPolicyURL") as? String).flatMap(URL.init(string:)), policy.scheme == "https" {
                Link("Read the privacy policy", destination: policy).type(.label).foregroundStyle(colors.primary).frame(minHeight: 44)
            }
            SectionTitle("Delete my data")
            DeleteButton(model: model)
        }
    }

    private func fact(_ icon: String, _ text: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.system(size: 20)).foregroundStyle(colors.primary).frame(width: 28).accessibilityHidden(true)
            Text(text).type(.row)
        }
    }
}

/// The export, written only when an app asks for it, so no copy is left behind before that.
struct ExportFile: Transferable {
    let text: String

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .commaSeparatedText) { Data($0.text.utf8) }.suggestedFileName("spartan-export.csv")
    }
}

struct DeleteButton: View {
    @ObservedObject var model: AppModel
    @State private var asking = false
    @State private var failed = false
    @Environment(\.palette) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("This deletes the readings, plans, goals and settings held by Spartan. It does not delete your WHOOP export files, exports you shared, or anything at WHOOP. It cannot be undone.").type(.body).foregroundStyle(colors.quiet)
            if failed { Notice(text: "Spartan couldn’t finish deleting your local data. Try again to complete deletion.") }
            Button("Delete my data", role: .destructive) { asking = true }.buttonStyle(TextButton(color: colors.dark ? Color(0xFFB4AB) : Color(0xB3261E)))
        }
        .confirmationDialog("Delete my data?", isPresented: $asking, titleVisibility: .visible) {
            Button("Delete", role: .destructive) { failed = !model.deleteEverything() }
            Button("Cancel", role: .cancel) {}
        } message: { Text("This action cannot be undone.") }
    }
}

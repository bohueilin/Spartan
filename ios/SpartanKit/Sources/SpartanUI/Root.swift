import SpartanKit
import SwiftUI

/// The whole app: the welcome, then four tabs.
public struct SpartanRoot: View {
    @StateObject private var model: AppModel
    @Environment(\.scenePhase) private var phase
    private let minute = Timer.publish(every: 60, on: .main, in: .common).autoconnect()

    public init(model: @autoclosure @escaping () -> AppModel) { _model = StateObject(wrappedValue: model()) }

    public var body: some View {
        Screens(model: model)
            .modifier(Themed())
            .task { await model.readNotificationPermission() }
            .onChange(of: phase) { phase in
                guard phase == .active else { return }
                model.refresh()
                Task { await model.readNotificationPermission() }
            }
            .onReceive(minute) { _ in if phase == .active { model.refresh() } }
    }
}

struct Screens: View {
    @ObservedObject var model: AppModel
    @Environment(\.palette) private var colors

    var body: some View {
        if let store = model.store {
            if store.onboarded { tabs(store) } else { WelcomeScreen(model: model, store: store) }
        } else {
            UnreadableScreen(model: model)
        }
    }

    private func tabs(_ store: SpartanStore) -> some View {
        TabView(selection: $model.tab) {
            tab(.today, "Today", "sun.max", store) { TodayScreen(model: model, store: store) }
            tab(.insights, "Insights", "waveform.path.ecg", store) { InsightsScreen(model: model, store: store) }
            tab(.progress, "Progress", "chart.bar", store) { ProgressScreen(model: model, store: store) }
            tab(.you, "You", "person", store) { YouScreen(model: model, store: store) }
        }
    }

    private func tab<Content: View>(_ tab: AppTab, _ name: String, _ icon: String, _ store: SpartanStore, @ViewBuilder _ content: () -> Content) -> some View {
        NavigationStack(path: Binding(get: { model.paths[tab] ?? [] }, set: { model.paths[tab] = $0 })) {
            content().navigationDestination(for: Route.self) { Destination(model: model, store: store, route: $0) }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { if let toast = model.toast { ToastBar(model: model, toast: toast) } }
        .tabItem { Label(name, systemImage: icon) }
        .tag(tab)
    }
}

struct Destination: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    let route: Route

    var body: some View {
        switch route {
        case .reading(let metric): ReadingPage(model: model, store: store, metric: metric)
        case .whoop: WhoopPage(model: model, store: store)
        case .privacy: PrivacyPage(model: model, store: store)
        case .reminders: RemindersPage(model: model, store: store)
        case .about: AboutPage(model: model)
        case .licenses: LicensesPage()
        }
    }
}

/// What just happened, with a way back. Stays longer when there is something to undo.
struct ToastBar: View {
    @ObservedObject var model: AppModel
    let toast: AppModel.Toast
    @Environment(\.palette) private var colors

    var body: some View {
        HStack(spacing: 12) {
            Text(toast.text).type(.small).frame(maxWidth: .infinity, alignment: .leading)
            if toast.undo != nil { Button("Undo") { model.undo(toast) }.buttonStyle(TextButton(color: colors.dark ? Color(0x0B5D4E) : Color(0x84D5C4))) }
        }
        .foregroundStyle(colors.page)
        .padding(.leading, 18).padding(.trailing, 16).padding(.vertical, 4).frame(minHeight: 52)
        .background(colors.ink, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .padding(.horizontal, 12).padding(.bottom, 8)
        .task(id: toast.id) {
            try? await Task.sleep(nanoseconds: toast.undo == nil ? 4_000_000_000 : 8_000_000_000)
            if !Task.isCancelled, model.toast?.id == toast.id { model.toast = nil }
        }
    }
}

/// Three ways to begin. Sample data is a choice of its own, never what happens without a file.
struct WelcomeScreen: View {
    @ObservedObject var model: AppModel
    let store: SpartanStore
    @State private var picking = false
    @Environment(\.palette) private var colors
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let block = Block.today(.recovery(.yellow), dark: scheme == .dark)
        GeometryReader { geo in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    VStack(alignment: .leading, spacing: 14) {
                        Spacer(minLength: 32)
                        LoudText(text: "A plan for the day ahead")
                        Text("Turn your WHOOP export into a daily plan for movement and rest. It stays on this device. No account needed.").type(.body)
                    }
                    .foregroundStyle(block.ink)
                    .padding(.horizontal, Gutter.page).padding(.bottom, 32)
                    .frame(minHeight: geo.size.height * 0.52)
                    .background(block.fill)
                    VStack(spacing: 10) {
                        ImportResult(model: model)
                        if case .done? = model.importOutcome {
                            Button("Open today’s plan") { finish(sample: false) }.buttonStyle(FilledButton())
                        } else {
                            Button("Import my WHOOP export") { picking = true }.buttonStyle(FilledButton())
                            Button { finish(sample: true) } label: { Text("Explore a sample day").frame(maxWidth: .infinity) }.buttonStyle(SoftButton())
                            Button("Continue without data") { finish(sample: false) }.buttonStyle(TextButton())
                        }
                        Text("Wellness and fitness guidance, not medical advice. Stop and seek care for pain, illness, or unusual symptoms.")
                            .type(.caption).foregroundStyle(colors.quiet).padding(.top, 8)
                    }
                    .disabled(model.importing)
                    .padding(.horizontal, Gutter.page).padding(.vertical, 24)
                }
                .frame(width: geo.size.width)
            }
            .environment(\.pageWidth, geo.size.width)
        }
        .background(VStack(spacing: 0) { block.fill; colors.page }.ignoresSafeArea())
        .whoopFiles($picking, model)
    }

    private func finish(sample: Bool) {
        if model.change({ try $0.finishWelcome(sample: sample) }) != nil { model.importOutcome = nil }
    }
}

/// Saved data is there but will not open. It is never replaced without the person saying so.
struct UnreadableScreen: View {
    @ObservedObject var model: AppModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("Spartan couldn’t read your settings. Try again to open your plan.").type(.section)
                Button("Try again") { model.open() }.buttonStyle(FilledButton())
                Spacer().frame(height: 24)
                DeleteButton(model: model)
            }
            .padding(Gutter.page).padding(.top, 40)
        }
    }
}

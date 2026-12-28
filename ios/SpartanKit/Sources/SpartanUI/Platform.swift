import SpartanKit
import SwiftUI
import UserNotifications

// Everything that differs between iOS and the Mac the screens are checked on. The iOS halves compile
// only with Xcode, so they stay small.

#if os(iOS)
import UIKit
#endif

enum Platform {
    static func success() {
        #if os(iOS)
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        #endif
    }

    static func announce(_ text: String) {
        #if os(iOS)
        UIAccessibility.post(notification: .announcement, argument: text)
        #endif
    }

    static var notificationSettings: URL? {
        #if os(iOS)
        return URL(string: UIApplication.openSettingsURLString)
        #else
        return nil
        #endif
    }

    static var uses24HourClock: Bool {
        !(DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: .current) ?? "").contains("a")
    }
}

extension View {
    /// The bar at the top of a tab, in the color of the block below it, so the clock stays readable.
    @ViewBuilder
    func blockBar<Title: View, Trailing: View>(_ block: Block, @ViewBuilder title: () -> Title, @ViewBuilder trailing: () -> Trailing) -> some View {
        #if os(iOS)
        let leading = title(), ending = trailing()
        self.navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(block.fill, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .toolbarColorScheme(block.lightInk ? .dark : .light, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) { leading.foregroundStyle(block.ink) }
                ToolbarItem(placement: .navigationBarTrailing) { ending }
            }
        #else
        VStack(spacing: 0) {
            HStack {
                title().foregroundStyle(block.ink)
                Spacer()
                trailing()
            }
            .padding(.horizontal, Gutter.page).frame(minHeight: 44).background(block.fill)
            self
        }
        #endif
    }

    /// The bar of a page opened from a tab.
    @ViewBuilder
    func pageBar(_ title: String) -> some View {
        #if os(iOS)
        self.navigationTitle(title).navigationBarTitleDisplayMode(.inline)
        #else
        VStack(spacing: 0) {
            ZStack {
                Text(title).type(.row)
                HStack { Image(systemName: "chevron.backward").font(.system(size: 17, weight: .semibold)); Spacer() }
            }
            .padding(.horizontal, Gutter.page).frame(minHeight: 44)
            self
        }
        #endif
    }
}

/// The system's notifications, or none where there is no app to send them.
@MainActor
public protocol Notifier {
    /// Nil until the person has been asked.
    func allowed() async -> Bool?
    func ask() async -> Bool
    func replaceAll(with reminders: [PlannedReminder])
}

public struct NoNotifications: Notifier {
    public init() {}
    public func allowed() async -> Bool? { nil }
    public func ask() async -> Bool { false }
    public func replaceAll(with reminders: [PlannedReminder]) {}
}

public struct SystemNotifications: Notifier {
    private static let category = "reminder"
    private var center: UNUserNotificationCenter { .current() }

    public init() {
        // With previews hidden, the lock screen says only that there is a reminder.
        #if os(iOS)
        center.setNotificationCategories([UNNotificationCategory(
            identifier: Self.category, actions: [], intentIdentifiers: [],
            hiddenPreviewsBodyPlaceholder: "You have a reminder. Unlock to see it.", options: []
        )])
        #endif
    }

    public func allowed() async -> Bool? {
        switch await center.notificationSettings().authorizationStatus {
        case .notDetermined: return nil
        case .denied: return false
        default: return true
        }
    }

    public func ask() async -> Bool { (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false }

    public func replaceAll(with reminders: [PlannedReminder]) {
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
        for reminder in reminders {
            let content = UNMutableNotificationContent()
            content.title = reminder.title
            content.body = reminder.body
            content.sound = .default
            content.categoryIdentifier = Self.category
            var when = DateComponents()
            if let day = reminder.day {
                var utc = Calendar(identifier: .gregorian)
                utc.timeZone = TimeZone(secondsFromGMT: 0) ?? utc.timeZone
                when = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(day) * 86_400))
                // Without this the year is read in the phone's own calendar, such as the Buddhist one.
                when.calendar = Calendar(identifier: .gregorian)
            }
            when.hour = reminder.minuteOfDay / 60
            when.minute = reminder.minuteOfDay % 60
            center.add(UNNotificationRequest(
                identifier: reminder.id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: when, repeats: reminder.day == nil)
            ))
        }
    }
}

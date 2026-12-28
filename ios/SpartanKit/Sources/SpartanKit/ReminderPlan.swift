import Foundation

/// One notification to hand to the system.
public struct PlannedReminder: Equatable {
    public let id: String
    public let title: String
    public let body: String
    /// The day it is for, or nil when it comes every day.
    public let day: Int?
    public let minuteOfDay: Int
}

/// Which notifications should be waiting. iOS runs nothing of Spartan's when one is due, so the words
/// are fixed in advance: they name no reading, no score and no step, and the evening one is only ever
/// set for today, while steps are still open.
public enum ReminderPlan {
    public static let morningMinute = 7 * 60 + 15
    public static let eveningMinute = 18 * 60
    public static let quietStart = 22 * 60
    public static let quietEnd = 7 * 60

    public static func isQuiet(_ minuteOfDay: Int) -> Bool { minuteOfDay >= quietStart || minuteOfDay < quietEnd }

    public static func reminders(on: Bool, today: Today, now: Date, calendar: Calendar = .current) -> [PlannedReminder] {
        let nowMinute = calendar.component(.hour, from: now) * 60 + calendar.component(.minute, from: now)
        let steps = today.activities.forPlanPrompts()
        var result: [PlannedReminder] = []
        if on {
            result.append(.init(id: "morning", title: "Good morning", body: "Open Spartan to see today's plan.", day: nil, minuteOfDay: morningMinute))
            if nowMinute < eveningMinute, steps.contains(where: { $0.status == .planned && $0.ruleId != RuleIds.sleepAnchor }) {
                result.append(.init(id: "evening", title: "Still time today", body: "Some of today's steps are still open.", day: today.day, minuteOfDay: eveningMinute))
            }
        }
        for step in steps where step.status == .snoozed {
            guard let millis = step.snoozedUntilMillis else { continue }
            let due = Date(timeIntervalSince1970: Double(millis) / 1000)
            let minute = calendar.component(.hour, from: due) * 60 + calendar.component(.minute, from: due)
            if due <= now || isQuiet(minute) { continue }
            result.append(.init(id: "snooze-\(step.id)", title: "Your step is ready again", body: "You asked Spartan to bring it back now.",
                                day: localEpochDay(due, calendar: calendar), minuteOfDay: minute))
        }
        return result
    }
}

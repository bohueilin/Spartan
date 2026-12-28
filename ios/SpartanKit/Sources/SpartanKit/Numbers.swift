import Foundation

/// Rounding and list helpers that match the Kotlin ones, so both apps show the same numbers.

/// Halves round up, like Kotlin's `roundToInt` and Java's `Math.round`.
func roundHalfUp(_ value: Double) -> Int {
    Int((value + 0.5).rounded(.down))
}

/// Remainder that is never negative, like Java's `Math.floorMod`.
func floorMod(_ value: Int, _ modulus: Int) -> Int {
    let r = value % modulus
    return r < 0 ? r + modulus : r
}

func clamp<T: Comparable>(_ value: T, _ low: T, _ high: T) -> T {
    min(max(value, low), high)
}

func mean(_ values: [Double]) -> Double? {
    values.isEmpty ? nil : values.reduce(0, +) / Double(values.count)
}

/// One decimal place, halves up on the written decimal ("14.25" → "14.3"), like Java's `%.1f`.
/// (C's formatter rounds the exact binary value and would say "14.2".)
public func oneDecimal(_ value: Double) -> String {
    guard value.isFinite, var decimal = Decimal(string: "\(value)", locale: Locale(identifier: "en_US_POSIX")) else { return "\(value)" }
    var rounded = Decimal()
    NSDecimalRound(&rounded, &decimal, 1, .plain)
    return String(format: "%.1f", locale: Locale(identifier: "en_US_POSIX"), NSDecimalNumber(decimal: rounded).doubleValue)
}

/// Minute of day as "10:30 PM", or "22:30" on a 24-hour device.
public func clockTime(_ minuteOfDay: Int, use24HourClock: Bool) -> String {
    let m = floorMod(minuteOfDay, 24 * 60)
    let hour = m / 60
    let minutes = String(format: "%02d", m % 60)
    if use24HourClock { return String(format: "%02d", hour) + ":" + minutes }
    let hour12 = hour % 12 == 0 ? 12 : hour % 12
    return "\(hour12):\(minutes) \(hour < 12 ? "AM" : "PM")"
}

extension Array {
    /// `sorted` that keeps equal elements in their original order, like Kotlin's `sortedWith`.
    /// The key is compared element by element.
    func stableSorted(by key: (Element) -> [Int]) -> [Element] {
        enumerated()
            .map { (key: key($0.element) + [$0.offset], value: $0.element) }
            .sorted { $0.key.lexicographicallyPrecedes($1.key) }
            .map { $0.value }
    }
}

/// The local calendar day as days since 1970-01-01, matching `LocalDate.toEpochDay()`.
public func localEpochDay(_ date: Date, calendar: Calendar = .current) -> Int {
    let offset = Double(calendar.timeZone.secondsFromGMT(for: date))
    return Int(((date.timeIntervalSince1970 + offset) / 86_400).rounded(.down))
}

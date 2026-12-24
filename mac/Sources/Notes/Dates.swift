import Foundation

/// Every date and time the app shows. Follows the Mac's language, order of day and month, and 12 or 24 hour clock.
enum Dates {
    private static var made: [String: DateFormatter] = [:]
    private static let lock = NSLock()

    static func format(_ template: String, _ d: Date) -> String {
        lock.lock(); defer { lock.unlock() }
        let f = made[template] ?? {
            let f = DateFormatter()
            f.locale = .autoupdatingCurrent
            f.setLocalizedDateFormatFromTemplate(template)
            made[template] = f
            return f
        }()
        return f.string(from: d).replacingOccurrences(of: "\u{202F}", with: " ")
    }
    static func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

    /// "5:30 PM" or "17:30".
    static func time(_ ms: Int64) -> String { format("jmm", date(ms)) }
    static func time(hour: Int, minute: Int = 0) -> String {
        format("jmm", Calendar.current.date(bySettingHour: hour, minute: minute, second: 0, of: Date()) ?? Date())
    }
    static func daysFrom(_ ms: Int64, now: Int64 = nowMs()) -> Int {
        let c = Calendar.current
        return c.dateComponents([.day], from: c.startOfDay(for: date(now)), to: c.startOfDay(for: date(ms))).day ?? 0
    }
    private static func sameYear(_ a: Int64, _ b: Int64) -> Bool { Calendar.current.isDate(date(a), equalTo: date(b), toGranularity: .year) }

    /// "Today", "Tomorrow", "Friday", "Fri, 2 Jan", or with the year when it is another one.
    static func day(_ ms: Int64, now: Int64 = nowMs()) -> String {
        switch daysFrom(ms, now: now) {
        case 0: return "Today"
        case 1: return "Tomorrow"
        case -1: return "Yesterday"
        case 2...6: return format("EEEE", date(ms))
        default: return format(sameYear(ms, now) ? "EEEdMMM" : "EEEdMMMyyyy", date(ms))
        }
    }
    static func dayTime(_ ms: Int64) -> String { day(ms) + ", " + time(ms) }

    /// Under a note's card: the time today, then "Yesterday", then the date.
    static func stamp(_ ms: Int64) -> String {
        switch daysFrom(ms) {
        case 0: return time(ms)
        case -1: return "Yesterday"
        default: return format(sameYear(ms, nowMs()) ? "dMMM" : "dMMMyyyy", date(ms))
        }
    }
    static func full(_ ms: Int64) -> String { format("EEEdMMMyyyy", date(ms)) + ", " + time(ms) }
}

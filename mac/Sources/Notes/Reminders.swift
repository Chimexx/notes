import SwiftUI
import AppKit
import UserNotifications

// Reminders: the same data and rules as the phone (reminders.json on Drive), so a reminder made on one device
// rings on both.

// MARK: - Model

enum RepeatRule: String, CaseIterable, Identifiable {
    case none, daily, weekly, monthly, yearly
    var id: String { rawValue }
    var short: String {
        switch self {
        case .none: return "Once"
        case .daily: return "Daily"
        case .weekly: return "Weekly"
        case .monthly: return "Monthly"
        case .yearly: return "Yearly"
        }
    }
}

enum RCategory: String, CaseIterable, Identifiable {
    case personal, work, birthday, anniversary, bills, health, other
    var id: String { rawValue }
    var label: String { rawValue.prefix(1).uppercased() + rawValue.dropFirst() }
    var color: Color {
        switch self {
        case .personal: return Color(hex: 0x257DE0)
        case .work: return Color(hex: 0x8352C6)
        case .birthday: return Color(hex: 0xE0457B)
        case .anniversary: return Color(hex: 0xCF4141)
        case .bills: return Color(hex: 0x2F9155)
        case .health: return Color(hex: 0x18A0A6)
        case .other: return Color(hex: 0x7A8494)
        }
    }
}

/// `anchor` is the first time it is due (ms since 1970); repeats are worked out from it. Every occurrence up to
/// `doneThrough` has been dealt with. `weekdays` is a bit set, bit 0 = Monday … bit 6 = Sunday.
struct Reminder: Identifiable, Equatable {
    var id = UUID().uuidString
    var title = ""
    var details = ""
    var category: RCategory = .personal
    var anchor: Int64 = 0
    var allDay = false
    var repeatRule: RepeatRule = .none
    var weekdays = 0
    var pinned = false
    var doneThrough: Int64 = 0
    var created: Int64 = nowMs()
    var updated: Int64 = nowMs()
    var deleted = false
    /// Minutes before the time for an early heads-up; -1 picks it from the kind of reminder.
    var early = -1
    /// The note this reminder is about, if any; its notification opens that note.
    var noteId = ""
    /// Minutes between repeat alerts until it is marked done; 0 rings once.
    var nag = 0

    /// The early heads-up actually used: a day ahead for all-day reminders, birthdays and anniversaries.
    var earlyMinutes: Int { Reminder.earlyFor(early, allDay: allDay, category: category) }
    static func earlyFor(_ early: Int, allDay: Bool, category: RCategory) -> Int {
        early >= 0 ? early : ((allDay || category == .birthday || category == .anniversary) ? 1440 : 0)
    }
    static let earlyChoices: [(Int, String)] = [(0, "None"), (60, "1 hour before"), (1440, "1 day before"), (4320, "3 days before"), (10080, "1 week before")]

    /// How far off the time is, for the early heads-up: "Tomorrow", "In 3 days, 5:00 PM", "In 1 hour".
    static func leadText(_ minutes: Int, allDay: Bool, at: Int64) -> String {
        let f = DateFormatter(); f.dateFormat = "h:mm a"
        let time = f.string(from: Date(timeIntervalSince1970: Double(at) / 1000))
        let days = minutes / 1440
        let when: String
        if minutes < 1440 { when = minutes % 60 == 0 ? "In \(minutes / 60) hour\(minutes >= 120 ? "s" : "")" : "In \(minutes) minutes" }
        else if days == 1 { when = "Tomorrow" }
        else if days == 7 { when = "Next week" }
        else { when = "In \(days) days" }
        if allDay { return when }
        if minutes < 1440 { return when + " · " + time }
        return days == 1 ? "Tomorrow at " + time : when + ", " + time
    }

    func next(after: Int64 = nowMs()) -> Int64? { Recur.next(self, after: max(after, doneThrough)) }
    /// One-off reminders that were ticked off are complete. Repeating ones never are.
    func completed(_ now: Int64 = nowMs()) -> Bool { repeatRule == .none && doneThrough >= anchor }
    /// A one-off whose time has passed without being ticked off.
    func overdue(_ now: Int64 = nowMs()) -> Bool { repeatRule == .none && doneThrough < anchor && anchor <= now }

    var json: [String: Any] {
        ["id": id, "title": title, "details": details, "category": category.rawValue, "anchor": anchor, "allDay": allDay,
         "repeat": repeatRule.rawValue, "weekdays": weekdays, "pinned": pinned, "doneThrough": doneThrough,
         "created": created, "updated": updated, "deleted": deleted, "early": early, "noteId": noteId, "nag": nag]
    }

    init() {}

    init?(json o: [String: Any]) {
        guard let id = o["id"] as? String else { return nil }
        func n(_ k: String) -> Int64 { (o[k] as? NSNumber)?.int64Value ?? 0 }
        self.id = id
        title = o["title"] as? String ?? ""
        details = o["details"] as? String ?? ""
        category = RCategory(rawValue: o["category"] as? String ?? "") ?? .personal
        anchor = n("anchor"); allDay = o["allDay"] as? Bool ?? false
        repeatRule = RepeatRule(rawValue: o["repeat"] as? String ?? "") ?? .none
        weekdays = Int(n("weekdays")); pinned = o["pinned"] as? Bool ?? false
        doneThrough = n("doneThrough"); created = n("created"); updated = n("updated"); deleted = o["deleted"] as? Bool ?? false
        early = (o["early"] as? NSNumber)?.intValue ?? -1
        noteId = o["noteId"] as? String ?? ""
        nag = (o["nag"] as? NSNumber)?.intValue ?? 0
    }
}

private func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }
private func ms(_ d: Date) -> Int64 { Int64(d.timeIntervalSince1970 * 1000) }

let weekdayShort = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]

// MARK: - Recurrence

enum Recur {
    static let cal = Calendar.current
    /// Bit for a Calendar weekday (1 = Sunday), Monday = bit 0.
    static func bit(_ weekday: Int) -> Int { 1 << ((weekday + 5) % 7) }

    static func next(_ r: Reminder, after: Int64) -> Int64? {
        guard r.anchor > 0 else { return nil }
        if r.repeatRule == .none { return r.anchor > after ? r.anchor : nil }
        let a = date(r.anchor)
        if r.anchor > after {
            if r.repeatRule != .weekly || r.weekdays == 0 || r.weekdays & bit(cal.component(.weekday, from: a)) != 0 { return r.anchor }
        }
        switch r.repeatRule {
        case .daily:
            var d = a
            if r.anchor <= after {
                let days = Int((after - r.anchor) / 86_400_000)
                d = cal.date(byAdding: .day, value: days, to: a) ?? a
                while ms(d) <= after { d = cal.date(byAdding: .day, value: 1, to: d) ?? d.addingTimeInterval(86_400) }
            }
            return ms(d)
        case .weekly:
            let mask = r.weekdays == 0 ? bit(cal.component(.weekday, from: a)) : r.weekdays
            let hm = cal.dateComponents([.hour, .minute], from: a)
            var day = cal.startOfDay(for: date(max(after, r.anchor - 1)))
            for _ in 0..<9 {
                if let t = cal.date(bySettingHour: hm.hour ?? 9, minute: hm.minute ?? 0, second: 0, of: day),
                   ms(t) > after, ms(t) >= r.anchor, mask & bit(cal.component(.weekday, from: t)) != 0 { return ms(t) }
                day = cal.date(byAdding: .day, value: 1, to: day) ?? day
            }
            return nil
        case .monthly, .yearly:
            let step = r.repeatRule == .monthly ? 1 : 12
            let ac = cal.dateComponents([.year, .month, .day, .hour, .minute], from: a)
            var k = 0
            if after > r.anchor {
                let c = cal.dateComponents([.year, .month], from: date(after))
                k = max(0, ((c.year! - ac.year!) * 12 + c.month! - ac.month!) / step * step - step)
            }
            for _ in 0..<40 {
                var first = DateComponents(); first.year = ac.year; first.month = ac.month! + k; first.day = 1
                if let m = cal.date(from: first), let range = cal.range(of: .day, in: .month, for: m) {
                    var dc = cal.dateComponents([.year, .month], from: m)
                    dc.day = min(ac.day!, range.count); dc.hour = ac.hour; dc.minute = ac.minute
                    if let t = cal.date(from: dc), ms(t) > after { return ms(t) }
                }
                k += step
            }
            return nil
        case .none: return nil
        }
    }

    static func describe(_ r: Reminder) -> String {
        let a = date(r.anchor)
        switch r.repeatRule {
        case .none: return "Once"
        case .daily: return "Every day"
        case .weekly:
            let mask = r.weekdays == 0 ? bit(cal.component(.weekday, from: a)) : r.weekdays
            if mask == 0x1F { return "Every weekday" }
            if mask == 0x60 { return "Every weekend" }
            if mask == 0x7F { return "Every day" }
            return "Every " + weekdayShort.enumerated().filter { mask & (1 << $0.offset) != 0 }.map { $0.element }.joined(separator: ", ")
        case .monthly: return "Every month on the " + ordinal(cal.component(.day, from: a))
        case .yearly:
            let f = DateFormatter(); f.dateFormat = "d MMM"
            return "Every year on " + f.string(from: a)
        }
    }

    static func ordinal(_ n: Int) -> String {
        let s = (11...13).contains(n % 100) ? "th" : (n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th")
        return "\(n)\(s)"
    }
}

/// "Today", "Tomorrow", "Friday", "Fri 12 Mar" or "12 Mar 2028", plus the time unless it is all day.
func whenText(_ t: Int64, allDay: Bool, now: Int64 = nowMs()) -> String {
    let cal = Calendar.current
    let d = date(t), n = date(now)
    let diff = cal.dateComponents([.day], from: cal.startOfDay(for: n), to: cal.startOfDay(for: d)).day ?? 0
    let f = DateFormatter()
    var day: String
    switch diff {
    case 0: day = "Today"
    case 1: day = "Tomorrow"
    case -1: day = "Yesterday"
    case 2...6: f.dateFormat = "EEEE"; day = f.string(from: d)
    default:
        f.dateFormat = cal.component(.year, from: d) == cal.component(.year, from: n) ? "EEE d MMM" : "d MMM yyyy"
        day = f.string(from: d)
    }
    if allDay { return day }
    f.dateFormat = "h:mm a"
    return day + ", " + f.string(from: d)
}

// MARK: - Suggestions

struct WhenChoice: Identifiable, Equatable {
    var id: String { label }
    var label: String
    var at: Int64
    var allDay = false
    var repeatRule: RepeatRule = .none
    var weekdays = 0
    var category: RCategory? = nil
    var detected = false
}

enum Suggest {
    private static let months = ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"]
    private static let days = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]
    private static let cal = Calendar.current

    private static func has(_ s: String, _ pattern: String) -> Bool { s.range(of: pattern, options: .regularExpression) != nil }
    private static func groups(_ s: String, _ pattern: String) -> [String]? {
        guard let re = try? NSRegularExpression(pattern: pattern), let m = re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) else { return nil }
        return (0..<m.numberOfRanges).map { i in Range(m.range(at: i), in: s).map { String(s[$0]) } ?? "" }
    }
    private static func at(_ d: Date, _ h: Int, _ m: Int = 0) -> Date { cal.date(bySettingHour: h, minute: m, second: 0, of: d) ?? d }

    static func choices(_ title: String, now: Int64 = nowMs()) -> [WhenChoice] {
        var out: [WhenChoice] = []
        if let p = parse(title, now: now) { out.append(p) }
        let n = date(now)
        let hour = cal.component(.hour, from: n)
        var inHour = cal.date(byAdding: .hour, value: 1, to: n)!
        let mm = cal.component(.minute, from: inHour)
        inHour = at(inHour, cal.component(.hour, from: inHour), mm < 30 ? 0 : 30)
        if ms(inHour) <= now + 30 * 60_000 { inHour = inHour.addingTimeInterval(1800) }
        out.append(WhenChoice(label: "In 1 hour", at: ms(inHour)))
        if hour < 17 { out.append(WhenChoice(label: "This evening", at: ms(at(n, 18)))) }
        else if hour < 20 { out.append(WhenChoice(label: "Tonight", at: ms(at(n, 21)))) }
        out.append(WhenChoice(label: "Tomorrow morning", at: ms(at(cal.date(byAdding: .day, value: 1, to: n)!, 9))))
        let wd = cal.component(.weekday, from: n)
        if wd != 7 && wd != 1 {
            var sat = n; while cal.component(.weekday, from: sat) != 7 { sat = cal.date(byAdding: .day, value: 1, to: sat)! }
            out.append(WhenChoice(label: "This weekend", at: ms(at(sat, 10))))
        }
        var mon = cal.date(byAdding: .day, value: 1, to: n)!
        while cal.component(.weekday, from: mon) != 2 { mon = cal.date(byAdding: .day, value: 1, to: mon)! }
        out.append(WhenChoice(label: "Next week", at: ms(at(mon, 9))))
        out.append(WhenChoice(label: "In a month", at: ms(at(cal.date(byAdding: .month, value: 1, to: n)!, 9))))
        var seen = Set<String>()
        return out.filter { seen.insert("\($0.at)-\($0.repeatRule.rawValue)").inserted }
    }

    /// Reads when and how often from plain words: "Call mum tomorrow at 5pm", "Pay rent every month on the 1st",
    /// "Ada's birthday 12 March", "gym every mon wed fri 6:30am", "in 20 minutes".
    static func parse(_ title: String, now: Int64 = nowMs()) -> WhenChoice? {
        var s = title.lowercased().replacingOccurrences(of: "[,.!?]", with: " ", options: .regularExpression)
        s = " " + s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression) + " "
        if s.trimmingCharacters(in: .whitespaces).isEmpty { return nil }
        let n = date(now)
        var category: RCategory? = nil
        var rule: RepeatRule = .none
        var weekdays = 0
        if has(s, "\\b(birthday|bday|b-day)\\b") { category = .birthday; rule = .yearly }
        else if has(s, "\\banniversary\\b") { category = .anniversary; rule = .yearly }
        else if has(s, "\\b(rent|bill|bills|pay|payment|subscription|invoice|loan|electricity|dstv|data)\\b") { category = .bills }
        else if has(s, "\\b(doctor|dentist|hospital|clinic|meds|medicine|pill|pills|drug|drugs|checkup|gym|workout)\\b") { category = .health }
        else if has(s, "\\b(meeting|standup|deadline|interview|client|report|presentation|work|office|call with)\\b") { category = .work }
        if has(s, "\\b(every ?day|daily)\\b") { rule = .daily }
        if has(s, "\\b(every week|weekly)\\b") { rule = .weekly }
        if has(s, "\\b(every month|monthly)\\b") { rule = .monthly }
        if has(s, "\\b(every year|yearly|annually)\\b") { rule = .yearly }
        if has(s, "\\bevery weekday\\b") { rule = .weekly; weekdays = 0x1F }
        if has(s, "\\bevery weekend\\b") { rule = .weekly; weekdays = 0x60 }

        var day: Date? = nil
        var hour = -1, minute = 0
        var relative = false

        if let g = groups(s, "\\bin (\\d+|a|an|one|two|three|half an?) ?(min|mins|minute|minutes|hr|hrs|hour|hours|day|days|week|weeks|month|months)\\b") {
            let word = g[1]
            let k: Int = ["a": 1, "an": 1, "one": 1, "two": 2, "three": 3][word] ?? Int(word) ?? 0
            let unit = g[2]
            var d = n
            if word.hasPrefix("half") { d = d.addingTimeInterval(1800) }
            else if unit.hasPrefix("mo") { d = cal.date(byAdding: .month, value: k, to: d)! }
            else if unit.hasPrefix("m") { d = d.addingTimeInterval(Double(k) * 60) }
            else if unit.hasPrefix("h") { d = d.addingTimeInterval(Double(k) * 3600) }
            else if unit.hasPrefix("d") { d = cal.date(byAdding: .day, value: k, to: d)! }
            else if unit.hasPrefix("w") { d = cal.date(byAdding: .day, value: 7 * k, to: d)! }
            day = d; relative = true
        }

        if !relative {
            if let g = groups(s, "\\b(\\d{1,2})(?::|\\.)(\\d{2}) ?(am|pm|a m|p m)?\\b") {
                hour = Int(g[1]) ?? -1; minute = Int(g[2]) ?? 0
                let ap = g[3].replacingOccurrences(of: " ", with: "")
                if ap == "pm" && hour < 12 { hour += 12 }
                if ap == "am" && hour == 12 { hour = 0 }
            } else if let g = groups(s, "\\b(\\d{1,2}) ?(am|pm)\\b") {
                hour = Int(g[1]) ?? -1
                if g[2] == "pm" && hour < 12 { hour += 12 }
                if g[2] == "am" && hour == 12 { hour = 0 }
            } else if let g = groups(s, "\\b(?:at|by|@) ?(\\d{1,2})\\b(?! ?(?:st|nd|rd|th|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec))") {
                hour = Int(g[1]) ?? -1
                if (1...6).contains(hour) { hour += 12 } // "at 5" in everyday speech means 5 pm
            }
            if hour == -1 {
                if s.contains(" noon ") || s.contains(" midday ") { hour = 12 }
                else if s.contains(" midnight ") { hour = 0 }
                else if s.contains(" morning ") { hour = 9 }
                else if s.contains(" afternoon ") { hour = 15 }
                else if s.contains(" evening ") { hour = 18 }
                else if s.contains(" tonight ") || s.contains(" night ") { hour = 21 }
            }
            if !(0...23).contains(hour) { hour = -1 }
            if !(0...59).contains(minute) { minute = 0 }

            if s.contains(" today ") || s.contains(" tonight ") { day = n }
            else if has(s, "\\b(tomorrow|tmrw|tmr)\\b") { day = cal.date(byAdding: .day, value: 1, to: n) }
            else if has(s, "\\bnext week\\b") {
                var d = cal.date(byAdding: .day, value: 1, to: n)!
                while cal.component(.weekday, from: d) != 2 { d = cal.date(byAdding: .day, value: 1, to: d)! }
                day = d
            } else if has(s, "\\b(this )?weekend\\b") && rule != .weekly {
                var d = n; while cal.component(.weekday, from: d) != 7 { d = cal.date(byAdding: .day, value: 1, to: d)! }
                day = d
            } else if has(s, "\\bnext month\\b") {
                var c = cal.dateComponents([.year, .month], from: cal.date(byAdding: .month, value: 1, to: n)!); c.day = 1
                day = cal.date(from: c)
            }

            let mon = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*"
            var dmy: (Int, Int, Int?)? = nil
            if let g = groups(s, "\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? \(mon)(?: (\\d{4}))?\\b") { dmy = (Int(g[1]) ?? 0, months.firstIndex(of: g[2]) ?? -1, Int(g[3])) }
            else if let g = groups(s, "\\b\(mon) (\\d{1,2})(?:st|nd|rd|th)?(?: (\\d{4}))?\\b") { dmy = (Int(g[2]) ?? 0, months.firstIndex(of: g[1]) ?? -1, Int(g[3])) }
            else if let g = groups(s, "\\b(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?\\b"), let mo = Int(g[2]), (1...12).contains(mo) {
                dmy = (Int(g[1]) ?? 0, mo - 1, Int(g[3]).map { $0 < 100 ? 2000 + $0 : $0 })
            } else if let g = groups(s, "\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b") { dmy = (Int(g[3]) ?? 0, (Int(g[2]) ?? 0) - 1, Int(g[1])) }
            if let t = dmy, (1...31).contains(t.0), (0...11).contains(t.1) {
                let (d, mo, y) = t
                var c = DateComponents(); c.year = y ?? cal.component(.year, from: n); c.month = mo + 1; c.day = 1
                if let m = cal.date(from: c), let range = cal.range(of: .day, in: .month, for: m) {
                    c.day = min(d, range.count)
                    var dd = cal.date(from: c)!
                    if y == nil, ms(at(dd, 23, 59)) < now { dd = cal.date(byAdding: .year, value: 1, to: dd)! }
                    day = dd
                }
            }
            if day == nil, let g = groups(s, "\\b(?:on the|every|the) (\\d{1,2})(?:st|nd|rd|th)\\b"), let d = Int(g[1]), (1...31).contains(d) {
                func onDay(_ base: Date) -> Date {
                    var c = cal.dateComponents([.year, .month], from: base); c.day = 1
                    let m = cal.date(from: c)!
                    c.day = min(d, cal.range(of: .day, in: .month, for: m)!.count)
                    return cal.date(from: c)!
                }
                var dd = onDay(n)
                if ms(at(dd, 23, 59)) < now { dd = onDay(cal.date(byAdding: .month, value: 1, to: n)!) }
                day = dd
                if rule == .none && s.contains("every") { rule = .monthly }
            }
            let found = days.indices.filter { i in has(s, "\\b(\(days[i])|\(days[i].prefix(3)))s?\\b") }
            if !found.isEmpty {
                if has(s, "\\b(every|each|on)\\b") && (rule == .weekly || s.contains("every") || s.contains("each")) {
                    rule = .weekly
                    weekdays = found.reduce(0) { $0 | (1 << $1) }
                }
                if day == nil {
                    let target = found[0]
                    var d = cal.date(byAdding: .day, value: 1, to: n)!
                    while (cal.component(.weekday, from: d) + 5) % 7 != target { d = cal.date(byAdding: .day, value: 1, to: d)! }
                    if has(s, "\\bnext \(days[target].prefix(3))"), d.timeIntervalSince(n) < 3 * 86_400 { d = cal.date(byAdding: .day, value: 7, to: d)! }
                    day = d
                }
            }
        }

        if day == nil && hour == -1 && rule == .none { return nil }
        let allDay = !relative && hour == -1 && (category == .birthday || category == .anniversary)
        var d = day ?? n
        if !relative {
            d = at(d, hour >= 0 ? hour : 9, hour >= 0 ? minute : 0)
            if day == nil && ms(d) <= now { d = cal.date(byAdding: .day, value: 1, to: d)! }
            if day != nil && ms(d) <= now && rule == .none && !allDay {
                d = hour == -1 ? n.addingTimeInterval(3600) : cal.date(byAdding: .day, value: 1, to: d)!
            }
        }
        var r = Reminder(); r.anchor = ms(d); r.allDay = allDay; r.repeatRule = rule; r.weekdays = weekdays
        let label = whenText(ms(d), allDay: allDay, now: now) + (rule != .none ? " · " + Recur.describe(r) : "")
        return WhenChoice(label: label, at: ms(d), allDay: allDay, repeatRule: rule, weekdays: weekdays, category: category, detected: true)
    }
}

// MARK: - Store

final class ReminderStore: ObservableObject {
    static let shared = ReminderStore()
    @Published private(set) var all: [Reminder] = []
    private let file: URL

    private init() {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Notes", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        file = dir.appendingPathComponent("reminders.json")
        all = read()
    }

    var live: [Reminder] { all.filter { !$0.deleted } }
    func get(_ id: String) -> Reminder? { all.first { $0.id == id && !$0.deleted } }

    private func read() -> [Reminder] {
        guard let data = try? Data(contentsOf: file),
              let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return [] }
        return arr.compactMap { Reminder(json: $0) }
    }

    private func write(_ list: [Reminder]) {
        if let data = try? JSONSerialization.data(withJSONObject: list.map { $0.json }) { try? data.write(to: file, options: .atomic) }
    }

    private func commit(_ list: [Reminder]) {
        all = list; write(list)
        ReminderAlerts.scheduleAll()
        SyncEngine.shared.kick()
    }

    func save(_ r: Reminder) {
        var s = r; s.updated = nowMs()
        commit(all.filter { $0.id != r.id } + [s])
    }

    func delete(_ id: String) { if var r = get(id) { r.deleted = true; r.pinned = false; save(r) } }

    /// Ticks off the current occurrence: a one-off goes to Completed, a repeating one moves on.
    func complete(_ id: String, occurrence: Int64? = nil) {
        guard var r = get(id) else { return }
        let through = occurrence ?? (r.repeatRule == .none ? r.anchor : (r.next(after: nowMs() - 1) ?? r.anchor))
        r.doneThrough = max(r.doneThrough, through)
        save(r)
    }

    func restore(_ id: String) { if var r = get(id) { r.doneThrough = 0; save(r) } }
    func togglePin(_ id: String) { if var r = get(id) { r.pinned.toggle(); save(r) } }

    /// Merges Drive's copy: the newer edit of each reminder wins. Returns the merged list for upload.
    func mergeRemote(_ remote: [Reminder]) -> [Reminder] {
        var map: [String: Reminder] = [:]
        for r in all { map[r.id] = r }
        var changed = false
        for r in remote { if let l = map[r.id], l.updated >= r.updated { continue }; map[r.id] = r; changed = true }
        let cutoff = nowMs() - 60 * 86_400_000
        let merged = map.values.filter { !($0.deleted && $0.updated < cutoff) }.sorted { $0.created < $1.created }
        if changed || merged.count != all.count {
            DispatchQueue.main.async { self.all = merged; self.write(merged); ReminderAlerts.scheduleAll() }
        }
        return merged
    }
}

// MARK: - Notifications

final class ReminderAlerts: NSObject, UNUserNotificationCenterDelegate {
    static let shared = ReminderAlerts()
    static let prefix = "rem-"

    static func setUp() {
        let c = UNUserNotificationCenter.current()
        c.delegate = shared
        let actions = [
            UNNotificationAction(identifier: "done", title: "Done"),
            UNNotificationAction(identifier: "snooze", title: "Snooze 10 minutes"),
            UNNotificationAction(identifier: "snooze60", title: "Snooze 1 hour"),
            UNNotificationAction(identifier: "evening", title: "Remind me this evening"),
            UNNotificationAction(identifier: "morning", title: "Remind me tomorrow morning"),
        ]
        c.setNotificationCategories([UNNotificationCategory(identifier: "reminder", actions: actions, intentIdentifiers: [])])
        c.requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in scheduleAll() }
    }

    /// Queues the next few times of every reminder (macOS keeps at most 64 queued), replacing what was queued before.
    static func scheduleAll() {
        let c = UNUserNotificationCenter.current()
        let now = nowMs()
        let all = ReminderStore.shared.live
        let active = all.filter { $0.next(after: now) != nil }
        let per = max(1, min(8, 40 / max(1, active.count)))
        c.getPendingNotificationRequests { pending in
            c.removePendingNotificationRequests(withIdentifiers: pending.map { $0.identifier }.filter { $0.hasPrefix(prefix) })
            func content(_ r: Reminder, _ t: Int64) -> UNMutableNotificationContent {
                let content = UNMutableNotificationContent()
                content.title = r.title.isEmpty ? "Reminder" : r.title
                var bits = [r.allDay ? "Today" : whenText(t, allDay: false, now: t).components(separatedBy: ", ").last ?? ""]
                if r.repeatRule != .none { bits.append(Recur.describe(r)) }
                bits.append(r.category.label)
                content.body = (r.details.isEmpty ? "" : r.details + "\n") + bits.joined(separator: " · ")
                content.sound = .default
                content.categoryIdentifier = "reminder"
                content.userInfo = ["id": r.id, "at": NSNumber(value: t)]
                return content
            }
            func fireDate(_ r: Reminder, _ t: Int64) -> Date {
                let d = date(t)
                return r.allDay ? (Calendar.current.date(bySettingHour: 9, minute: 0, second: 0, of: d) ?? d) : d
            }
            func add(_ id: String, _ content: UNNotificationContent, at d: Date) {
                let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: d)
                c.add(UNNotificationRequest(identifier: id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)))
            }
            // Repeat-until-done: a few more alerts after the time, dropped once it is marked done.
            for r in all where r.nag > 0 {
                let step = Double(r.nag) * 60
                let window = Int64(r.nag) * 60_000 * 6
                guard let t = r.next(after: now - window) else { continue }
                let start = fireDate(r, t)
                for k in 1...6 {
                    let d = start.addingTimeInterval(step * Double(k))
                    if d > Date() { add("\(prefix)\(r.id)-n\(k)", content(r, t), at: d) }
                }
            }
            // The morning summary for the next three days.
            for (i, day) in MorningSummary.days(3).enumerated() {
                if let (title, body) = MorningSummary.text(for: day, reminders: all) {
                    let s = UNMutableNotificationContent()
                    s.title = title; s.body = body; s.sound = .default
                    add("\(prefix)summary-\(i)", s, at: day)
                }
            }
            for r in active {
                var after = now
                for i in 0..<(r.repeatRule == .none ? 1 : per) {
                    guard let t = r.next(after: after) else { break }
                    after = t
                    let content = UNMutableNotificationContent()
                    content.title = r.title.isEmpty ? "Reminder" : r.title
                    var bits = [r.allDay ? "Today" : whenText(t, allDay: false, now: t).components(separatedBy: ", ").last ?? ""]
                    if r.repeatRule != .none { bits.append(Recur.describe(r)) }
                    bits.append(r.category.label)
                    content.body = (r.details.isEmpty ? "" : r.details + "\n") + bits.joined(separator: " · ")
                    content.sound = .default
                    content.categoryIdentifier = "reminder"
                    content.userInfo = ["id": r.id, "at": NSNumber(value: t)]
                    var fire = date(t)
                    if r.allDay { fire = Calendar.current.date(bySettingHour: 9, minute: 0, second: 0, of: fire) ?? fire }
                    let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: fire)
                    let req = UNNotificationRequest(identifier: "\(prefix)\(r.id)-\(i)", content: content,
                                                    trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false))
                    c.add(req)
                    // The early heads-up, e.g. a day before a birthday.
                    let lead = r.earlyMinutes
                    let early = fire.addingTimeInterval(-Double(lead) * 60)
                    if lead > 0 && early > Date() {
                        let heads = UNMutableNotificationContent()
                        heads.title = content.title
                        heads.body = Reminder.leadText(lead, allDay: r.allDay, at: t)
                        heads.sound = .default
                        heads.userInfo = ["id": r.id, "at": NSNumber(value: t)]
                        let ec = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: early)
                        c.add(UNNotificationRequest(identifier: "\(prefix)\(r.id)-e\(i)", content: heads,
                                                    trigger: UNCalendarNotificationTrigger(dateMatching: ec, repeats: false)))
                    }
                }
            }
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done([.banner, .sound, .list])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler done: @escaping () -> Void) {
        let info = response.notification.request.content.userInfo
        let id = info["id"] as? String ?? ""
        let at = (info["at"] as? NSNumber)?.int64Value
        DispatchQueue.main.async {
            switch response.actionIdentifier {
            case "done": ReminderStore.shared.complete(id, occurrence: at)
            case "snooze", "snooze60", "evening", "morning":
                let now = Date()
                let cal = Calendar.current
                var until: Date
                switch response.actionIdentifier {
                case "snooze": until = now.addingTimeInterval(600)
                case "snooze60": until = now.addingTimeInterval(3600)
                case "evening":
                    let six = cal.date(bySettingHour: 18, minute: 0, second: 0, of: now) ?? now
                    until = six > now.addingTimeInterval(600) ? six : now.addingTimeInterval(3 * 3600)
                default:
                    let tomorrow = cal.date(byAdding: .day, value: 1, to: now) ?? now
                    until = cal.date(bySettingHour: 9, minute: 0, second: 0, of: tomorrow) ?? tomorrow
                }
                let content = response.notification.request.content.mutableCopy() as! UNMutableNotificationContent
                let c = UNUserNotificationCenter.current()
                // Snoozing quiets the repeat-until-done alerts until then.
                c.removePendingNotificationRequests(withIdentifiers: (1...6).map { "\(Self.prefix)\(id)-n\($0)" })
                c.add(UNNotificationRequest(identifier: "snooze-\(id)", content: content,
                                            trigger: UNTimeIntervalNotificationTrigger(timeInterval: max(1, until.timeIntervalSinceNow), repeats: false)))
            default:
                NSApp.activate(ignoringOtherApps: true)
                // A reminder made from a note opens that note.
                if let r = ReminderStore.shared.get(id), !r.noteId.isEmpty { RemindersNav.shared.note = r.noteId }
                else { RemindersNav.shared.open = true }
            }
            done()
        }
    }
}

/// Lets a tapped notification bring up the Reminders section.
final class RemindersNav: ObservableObject {
    static let shared = RemindersNav()
    @Published var open = false
    /// A note to open, from a reminder.
    @Published var note: String? = nil
}

/// One notification each morning with the day's reminders and tomorrow's birthdays.
enum MorningSummary {
    static var on: Bool {
        get { UserDefaults.standard.object(forKey: "summaryOn") as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: "summaryOn"); ReminderAlerts.scheduleAll() }
    }
    static var hour: Int {
        get { (UserDefaults.standard.object(forKey: "summaryHour") as? Int) ?? 8 }
        set { UserDefaults.standard.set(newValue, forKey: "summaryHour"); ReminderAlerts.scheduleAll() }
    }

    /// The next `n` summary times.
    static func days(_ n: Int) -> [Date] {
        guard on else { return [] }
        let cal = Calendar.current
        var first = cal.date(bySettingHour: hour, minute: 0, second: 0, of: Date()) ?? Date()
        if first <= Date() { first = cal.date(byAdding: .day, value: 1, to: first) ?? first }
        return (0..<n).compactMap { cal.date(byAdding: .day, value: $0, to: first) }
    }

    /// Title and lines for the summary on `day`, or nil when there is nothing to say.
    static func text(for day: Date, reminders: [Reminder]) -> (String, String)? {
        let cal = Calendar.current
        let start = Int64(cal.startOfDay(for: day).timeIntervalSince1970 * 1000)
        let end = start + 86_400_000
        let today = reminders.compactMap { r -> (Reminder, Int64)? in
            guard let t = r.next(after: start - 1), t < end else { return nil }
            return (r, t)
        }.sorted { $0.1 < $1.1 }
        let overdue = reminders.filter { $0.overdue(start) }
        let tomorrow = reminders.filter { ($0.category == .birthday || $0.category == .anniversary) && ($0.next(after: end - 1).map { $0 < end + 86_400_000 } ?? false) }
        if today.isEmpty && overdue.isEmpty && tomorrow.isEmpty { return nil }
        let f = DateFormatter(); f.dateFormat = "h:mm a"
        var lines = today.map { (r, t) in (r.allDay ? "Today" : f.string(from: Date(timeIntervalSince1970: Double(t) / 1000))) + "  " + (r.title.isEmpty ? "Reminder" : r.title) }
        if !overdue.isEmpty { lines.append("Overdue: " + overdue.map { $0.title.isEmpty ? "Reminder" : $0.title }.joined(separator: ", ")) }
        lines += tomorrow.map { "Tomorrow  " + $0.title }
        let title = today.isEmpty ? "Nothing due today" : (today.count == 1 ? "1 reminder today" : "\(today.count) reminders today")
        return (title, lines.joined(separator: "\n"))
    }
}

/// Whether a note has a reminder still to come (or missed), for the bell on its card.
func noteHasReminder(_ id: String) -> Bool {
    ReminderStore.shared.live.contains { $0.noteId == id && ($0.next() != nil || $0.overdue()) }
}

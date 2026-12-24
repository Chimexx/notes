import SwiftUI

/// Appearance choice. 0 follows the system, 1 is light, 2 is dark.
final class ThemeStore: ObservableObject {
    static let shared = ThemeStore()
    @Published var mode: Int {
        didSet { UserDefaults.standard.set(mode, forKey: "themeMode") }
    }
    private init() { mode = UserDefaults.standard.integer(forKey: "themeMode") }

    var scheme: ColorScheme? { mode == 1 ? .light : (mode == 2 ? .dark : nil) }
}

struct SettingsSheet: View {
    let close: () -> Void
    @ObservedObject private var theme = ThemeStore.shared

    private func option(_ title: String, _ value: Int) -> some View {
        Button(action: { theme.mode = value }) {
            Text(title).font(.system(size: 14, weight: .semibold))
                .foregroundStyle(theme.mode == value ? Color.white : Palette.ink)
                .frame(maxWidth: .infinity).frame(height: 36)
                .glass(RoundedRectangle(cornerRadius: 12, style: .continuous), tint: theme.mode == value ? Palette.blue : nil)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
    }

    @Local private var summaryOn = MorningSummary.on
    @Local private var summaryHour = MorningSummary.hour

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Settings").font(.system(size: 20, weight: .semibold))
            Text("Appearance").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted)
            HStack(spacing: 8) {
                option("System", 0)
                option("Light", 1)
                option("Dark", 2)
            }
            Text("Reminders").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted)
            Toggle("Morning summary of the day's reminders", isOn: Binding(get: { summaryOn }, set: { summaryOn = $0; MorningSummary.on = $0 }))
                .toggleStyle(.switch).font(.system(size: 13))
            if summaryOn {
                Picker("Time", selection: Binding(get: { summaryHour }, set: { summaryHour = $0; MorningSummary.hour = $0 })) {
                    ForEach(6...10, id: \.self) { h in Text(Dates.time(hour: h)).tag(h) }
                }
                .pickerStyle(.segmented).labelsHidden()
            }
            HStack {
                Spacer()
                Button(action: close) {
                    Text("Done").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink)
                        .padding(.horizontal, 18).frame(height: 36)
                        .glass(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(PressStyle())
            }
        }
        .foregroundStyle(Palette.ink)
        .padding(24).frame(width: 380)
    }
}


enum SortMode: Int, CaseIterable, Identifiable {
    case modifiedNew, modifiedOld, createdNew, createdOld, titleAZ, titleZA
    var id: Int { rawValue }
    var label: String {
        switch self {
        case .modifiedNew: return "Date modified, newest first"
        case .modifiedOld: return "Date modified, oldest first"
        case .createdNew: return "Date created, newest first"
        case .createdOld: return "Date created, oldest first"
        case .titleAZ: return "Title, A to Z"
        case .titleZA: return "Title, Z to A"
        }
    }
    var byTitle: Bool { self == .titleAZ || self == .titleZA }
    var created: Bool { self == .createdNew || self == .createdOld }
    var ascending: Bool { self == .modifiedOld || self == .createdOld || self == .titleAZ }
    func key(_ n: Note) -> Int64 { created ? n.createdAt : n.updatedAt }
    func sorted(_ notes: [Note]) -> [Note] {
        notes.sorted { a, b in
            if byTitle {
                let x = a.title.isEmpty ? "Untitled" : a.title, y = b.title.isEmpty ? "Untitled" : b.title
                let r = x.localizedCaseInsensitiveCompare(y)
                if r == .orderedSame { return a.id < b.id }
                return ascending ? r == .orderedAscending : r == .orderedDescending
            }
            let x = key(a), y = key(b)
            if x == y { return a.id < b.id }
            return ascending ? x < y : x > y
        }
    }
    func group(_ n: Note) -> String {
        if byTitle {
            guard let c = n.title.first(where: { $0.isLetter || $0.isNumber }) else { return "#" }
            return c.isNumber ? "#" : String(c).uppercased()
        }
        return monthTitleFor(key(n))
    }
}

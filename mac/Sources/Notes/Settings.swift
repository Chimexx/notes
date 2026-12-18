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

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Settings").font(.system(size: 20, weight: .semibold))
            Text("Appearance").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted)
            HStack(spacing: 8) {
                option("System", 0)
                option("Light", 1)
                option("Dark", 2)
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

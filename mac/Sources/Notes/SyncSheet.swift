import SwiftUI

// MARK: - Sync sheet

struct SyncSheet: View {
    @ObservedObject private var sync = SyncEngine.shared
    let close: () -> Void

    private func pill(_ title: String, filled: Bool, danger: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.system(size: 14, weight: .semibold))
                .foregroundStyle(filled ? Color.white : (danger ? Color(hex: 0xC93A3A) : Palette.ink))
                .padding(.horizontal, 18).frame(height: 36)
        }
        .buttonStyle(.plain)
        .glass(Capsule(), tint: filled ? Palette.blue : nil)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Google Drive sync").font(.system(size: 20, weight: .semibold))
            if !sync.signedIn {
                Text("Sign in to keep your notes in step with your phone. They are saved as Markdown files in a folder named Notes in your Drive.")
                    .font(.system(size: 14)).foregroundStyle(Palette.ink.opacity(0.7)).fixedSize(horizontal: false, vertical: true)
                if sync.configMissing {
                    Text("One-time setup: put your Google client details in a file named google-client.json in the Notes folder, then try again.")
                        .font(.system(size: 13)).foregroundStyle(Color(hex: 0xC93A3A)).fixedSize(horizontal: false, vertical: true)
                    pill("Open that folder", filled: false) {
                        try? FileManager.default.createDirectory(at: GoogleConfig.folder, withIntermediateDirectories: true)
                        NSWorkspace.shared.open(GoogleConfig.folder)
                    }
                }
                Text(sync.status).font(.system(size: 12)).foregroundStyle(Palette.ink.opacity(0.5))
                pill("Continue with Google", filled: true) { sync.signIn() }
            } else {
                Text(sync.email ?? "Signed in").font(.system(size: 15, weight: .medium))
                Text(sync.syncing ? "Syncing\u{2026}" : sync.status).font(.system(size: 13)).foregroundStyle(Palette.ink.opacity(0.6))
                HStack(spacing: 10) {
                    pill("Sync now", filled: true) { sync.syncNow() }
                    pill("Sign out", filled: false, danger: true) { sync.signOut(); close() }
                }
            }
            HStack { Spacer(); pill("Done", filled: false, action: close) }
        }
        .foregroundStyle(Palette.ink)
        .padding(24).frame(width: 420)
        .environment(\.colorScheme, .light)
    }
}

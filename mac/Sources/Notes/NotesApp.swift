import SwiftUI

@main
struct NotesApp: App {
    var body: some Scene {
        WindowGroup { ContentView() }
    }
}

struct ContentView: View {
    var body: some View {
        VStack(spacing: 8) {
            Text("Notes").font(.system(size: 34, weight: .semibold))
            Text("Mac app builds and launches. Features come next.").foregroundStyle(.secondary)
        }
        .frame(minWidth: 480, minHeight: 320)
    }
}

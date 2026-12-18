import SwiftUI

@main
struct NotesApp: App {
    var body: some Scene {
        WindowGroup { ContentView() }
            .windowStyle(.hiddenTitleBar)
            .defaultSize(width: 1180, height: 760)
    }
}

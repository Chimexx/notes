import SwiftUI

@main
struct NotesApp: App {
    init() { QuickCapture.installHotkey() }
    var body: some Scene {
        WindowGroup { ContentView() }
            .windowStyle(.hiddenTitleBar)
            .defaultSize(width: 1180, height: 760)
            .commands {
                CommandGroup(after: .newItem) {
                    Button("Quick Note") { QuickCapture.show() }.keyboardShortcut("n", modifiers: [.control, .option])
                }
            }
    }
}

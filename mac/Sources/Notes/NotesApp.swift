import SwiftUI
import AppKit

@main
struct NotesApp: App {
    init() {
        if let i = CommandLine.arguments.firstIndex(of: "--render-editor"), i + 1 < CommandLine.arguments.count {
            EditorSnapshot.render(to: CommandLine.arguments[i + 1])
            exit(0)
        }
        QuickCapture.installHotkey()
        ReminderAlerts.setUp()
    }
    var body: some Scene {
        WindowGroup { ContentView() }
            .windowStyle(.hiddenTitleBar)
            .defaultSize(width: 1180, height: 760)
            .commands {
                CommandGroup(replacing: .appInfo) {
                    Button("About Notes") { showAbout() }
                }
                CommandGroup(after: .newItem) {
                    Button("Quick Note") { QuickCapture.show() }.keyboardShortcut("n", modifiers: [.control, .option])
                }
            }
    }
}

/// The standard About window with the developer's name and a clickable email address.
private func showAbout() {
    let credits = NSMutableAttributedString()
    let para = NSMutableParagraphStyle()
    para.alignment = .center
    let base: [NSAttributedString.Key: Any] = [.font: NSFont.systemFont(ofSize: 11), .foregroundColor: NSColor.secondaryLabelColor, .paragraphStyle: para]
    credits.append(NSAttributedString(string: "Developed by Chimezie\n", attributes: base))
    var mail = base
    mail[.link] = URL(string: "mailto:mezie.cjo@gmail.com")!
    credits.append(NSAttributedString(string: "mezie.cjo@gmail.com", attributes: mail))
    NSApp.orderFrontStandardAboutPanel(options: [.credits: credits])
    NSApp.activate(ignoringOtherApps: true)
}

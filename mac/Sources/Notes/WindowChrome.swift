import SwiftUI
import AppKit

/// The height of the window's top row. The close, minimise and zoom buttons sit centred in it, and so does each column's header.
let titleRow: CGFloat = 52

/// Gives the window the tall title bar that Notes, Reminders and other current Mac apps have. An empty toolbar is what
/// asks macOS for it: the system then places its three buttons itself, at the right distance from the rounded corner.
struct WindowChrome: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView { Holder() }
    func updateNSView(_ v: NSView, context: Context) { (v as? Holder)?.dress() }

    static func apply(to w: NSWindow) {
        w.titleVisibility = .hidden
        w.titlebarAppearsTransparent = true
        w.titlebarSeparatorStyle = .none
        w.styleMask.insert(.fullSizeContentView)
        // In full screen the buttons are away, and an empty toolbar would only cover the headers.
        let full = w.styleMask.contains(.fullScreen)
        if full { if w.toolbar != nil { w.toolbar = nil } }
        else if w.toolbar == nil {
            let t = NSToolbar(identifier: "notes.main")
            t.allowsUserCustomization = false
            w.toolbar = t
            w.toolbarStyle = .unified
        }
    }

    private final class Holder: NSView {
        private var watching: [NSObjectProtocol] = []

        func dress() { if let w = window { WindowChrome.apply(to: w) } }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            watching.forEach(NotificationCenter.default.removeObserver)
            watching = []
            guard let w = window else { return }
            dress()
            watching.append(NotificationCenter.default.addObserver(forName: NSWindow.willEnterFullScreenNotification, object: w, queue: .main) { [weak w] _ in w?.toolbar = nil })
            watching.append(NotificationCenter.default.addObserver(forName: NSWindow.didExitFullScreenNotification, object: w, queue: .main) { [weak self] _ in self?.dress() })
        }
    }
}

extension View {
    /// A hint in an empty text field. The system's own turns nearly invisible on the app's dark, see-through panels.
    func hint(_ text: String, when empty: Bool, _ color: Color = Mac.muted, alignment: Alignment = .leading) -> some View {
        overlay(alignment: alignment) {
            if empty { Text(text).foregroundStyle(color.opacity(0.8)).lineLimit(1).allowsHitTesting(false).accessibilityHidden(true) }
        }
    }
}

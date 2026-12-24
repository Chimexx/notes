import SwiftUI
import AppKit

/// `Notes --render-editor <path>` draws the editor with a sample note into <path>-light.png and <path>-dark.png
/// and quits. Used by the build checks to look at the editor without opening a window.
enum EditorSnapshot {
    static let sample = """
    # Weekend plan
    Pick up **groceries** and call *Mum* before noon. ==Don't forget== the `receipts`.
    ## Shopping
    - [x] Milk
    - [ ] Bread, and a long item that wraps onto a second line to check that the text hangs beside its box
      - [ ] Brown rice
    - Eggs
      - Free range
    1. Book the car
    2. Fill the tank
    > Little by little, one travels far.
    ```kotlin
    fun main() = println("hi")
    ```
    ---
    Back to <u>normal</u> text with ~~old~~ new ideas and a [link](https://example.com).
    https://www.example.com/share/r/abc123/
    ***Both***, __bold__ and _italic_, see www.example.org/a_b_c
    #### Small heading
    > > Nested quote
    | Item | Qty | Price |
    |---|:-:|--:|
    | Rice | 2 | 9,500 |
    | **Palm oil** | 1 | 4,200 |

    After the table
    """

    private static let blob = "0123456789abcdef01234567"
    private static let sheet = "fedcba9876543210fedcba98"

    /// Sample notes, shown only in these pictures and never saved.
    private static func fillStore() {
        let img = NSImage(size: NSSize(width: 800, height: 450))
        img.lockFocus()
        NSGradient(starting: .systemTeal, ending: .systemIndigo)?.draw(in: NSRect(x: 0, y: 0, width: 800, height: 450), angle: 60)
        img.unlockFocus()
        let now = nowMs(), day: Int64 = 86_400_000
        let pic = Attachment(id: "a1", noteId: "n2", blob: blob, name: "Living room.png", mime: "image/png", size: 120_000, pages: 0, w: 800, h: 450, ext: "png", updated: now)
        let xls = Attachment(id: "a2", noteId: "n2", blob: sheet, name: "Budget 2027.xlsx", mime: "application/vnd.ms-excel", size: 48_213, pages: 0, w: 0, h: 0, ext: "xlsx", updated: now)
        if let d = img.tiffRepresentation, let png = NSBitmapImageRep(data: d)?.representation(using: .png, properties: [:]) {
            try? png.write(to: Attachments.fullURL(pic)); try? png.write(to: Attachments.thumbURL(pic))
        }
        func note(_ id: String, _ title: String, _ body: String, _ paper: Int, label: Int = 0, days: Int64 = 0, fav: Bool = false, quick: Bool = false) -> Note {
            Note(id: id, title: title, body: body, notebookId: nil, label: label, paper: paper, favorite: fav, quick: quick, trashedAt: nil, createdAt: now, updatedAt: now - days * day)
        }
        let s = Store.shared
        s.attachments = [pic, xls]
        s.notebooks = [Notebook(id: "b1", name: "Work", color: 1), Notebook(id: "b2", name: "Banking", locked: true, color: 3)]
        s.notes = [
            note("n1", "Weekend plan", sample, 1, label: 2, fav: true),
            note("n2", "Flat viewing", "Two bedrooms, quiet street.\n![Living room.png](\(pic.file))\n[Budget 2027.xlsx](\(xls.file))\nhttps://www.example.com/flats/12\nAsk about parking.", 0, days: 1),
            note("n3", "", "Remember the **charger**", 2, days: 3, quick: true), note("n4", "Recipes", "| Item | Qty |\n|---|---|\n| Rice | 2 |", 4, label: 4, days: 40),
        ]
    }

    private static func shoot<V: View>(_ view: V, _ size: NSSize?, _ look: NSAppearance.Name, _ file: String) {
        let host = NSHostingView(rootView: view)
        host.frame = NSRect(origin: .zero, size: size ?? host.fittingSize)
        let win = NSWindow(contentRect: host.frame, styleMask: [.borderless], backing: .buffered, defer: false)
        win.appearance = NSAppearance(named: look)
        win.contentView = host
        for _ in 0..<4 { host.layoutSubtreeIfNeeded(); RunLoop.current.run(until: Date().addingTimeInterval(0.3)) }
        if size == nil { win.setContentSize(host.fittingSize); host.layoutSubtreeIfNeeded(); RunLoop.current.run(until: Date().addingTimeInterval(0.3)) }
        guard let rep = host.bitmapImageRepForCachingDisplay(in: host.bounds) else { return }
        host.cacheDisplay(in: host.bounds, to: rep)
        try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: file))
    }

    /// The whole window with its real frame and buttons, as it looks on screen.
    private static func shootWindow(_ view: ContentView, _ size: NSSize, _ look: NSAppearance.Name, _ file: String) {
        let win = NSWindow(contentRect: NSRect(origin: .zero, size: size), styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView], backing: .buffered, defer: false)
        win.appearance = NSAppearance(named: look)
        let host = NSHostingView(rootView: view)
        host.sizingOptions = []
        win.contentView = host
        WindowChrome.apply(to: win)
        win.setFrame(NSRect(origin: .zero, size: size), display: true)
        for _ in 0..<4 { host.layoutSubtreeIfNeeded(); RunLoop.current.run(until: Date().addingTimeInterval(0.3)) }
        guard let all = win.contentView?.superview, let rep = all.bitmapImageRepForCachingDisplay(in: all.bounds) else { return }
        all.cacheDisplay(in: all.bounds, to: rep)
        try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: file))
        for k in [NSWindow.ButtonType.closeButton, .zoomButton] {
            if let b = win.standardWindowButton(k) {
                let r = b.convert(b.bounds, to: nil)
                print("window button \(k.rawValue): centre x \(r.midX), \(win.frame.height - r.midY) from the top; window \(win.frame.size)")
            }
        }
    }

    static func render(to path: String) {
        NSApplication.shared.setActivationPolicy(.prohibited)
        fillStore()
        var r = Reminder()
        r.title = "Pay the rent"; r.repeatRule = .weekly; r.weekdays = 0b10010
        r.anchor = nowMs() + 3 * 86_400_000
        for (name, look) in [("light", NSAppearance.Name.aqua), ("dark", NSAppearance.Name.darkAqua)] {
            shoot(SnapshotView(actions: EditorActions(), text: sample), NSSize(width: 760, height: 1240), look, "\(path)-\(name).png")
            shoot(SnapshotView(actions: EditorActions(), text: Store.shared.note("n2")!.body, noteId: "n2"), NSSize(width: 760, height: 900), look, "\(path)-media-\(name).png")
            shoot(ReminderEditorSheet(initial: Reminder(), isNew: true) {}.background(Color(nsColor: .windowBackgroundColor)), nil, look, "\(path)-reminder-\(name).png")
            shoot(ReminderEditorSheet(initial: r, isNew: false) {}.background(Color(nsColor: .windowBackgroundColor)), nil, look, "\(path)-reminder-edit-\(name).png")
            shootWindow(ContentView(open: "n2"), NSSize(width: 1175, height: 754), look, "\(path)-window-\(name).png")
            shootWindow(ContentView(open: "n1"), NSSize(width: 960, height: 600), look, "\(path)-window-small-\(name).png")
            shootWindow(ContentView(), NSSize(width: 1175, height: 754), look, "\(path)-window-library-\(name).png")
            shoot(ContentView().background(Color(nsColor: .windowBackgroundColor)), NSSize(width: 1180, height: 760), look, "\(path)-library-\(name).png")
        }
    }
}

private struct SnapshotView: View {
    @ObservedObject var actions: EditorActions
    let text: String
    var noteId = "none"
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            FormatToolbar(actions: actions, onImage: {}).padding(.horizontal, 22).padding(.top, 16)
            MarkdownEditor(text: .constant(text), actions: actions, noteId: noteId, lookUp: false, files: Store.shared.attachments).padding(.horizontal, 40).padding(.top, 8)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.editorPaper[1])
    }
}

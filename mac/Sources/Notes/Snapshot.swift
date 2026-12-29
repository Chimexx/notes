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
            note("n1", "Weekend plan with a title long enough to wrap onto a second line", sample, 1, label: 2, fav: true),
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

    /// Lines wrap at the text view's edge, so the text view must be exactly as wide as the room it shows in.
    private static func checkWrap(in view: NSView, _ name: String) {
        if let text = view as? NoteTextView, let room = text.enclosingScrollView?.contentSize.width {
            let wraps = abs(text.frame.width - room) < 1
            print("wrap check \(wraps ? "ok" : "FAIL"): \(name): text \(text.frame.width), room \(room)")
            if !wraps { wrapFailed = true }
        }
        for child in view.subviews { checkWrap(in: child, name) }
    }
    private static var wrapFailed = false

    /// Types long lines into a real window, as a person would, then narrows and widens it.
    private static func checkTyping(to path: String) {
        let long = String(repeating: "the quick brown fox jumps over the lazy dog ", count: 6)
        for id in ["n1", "n2"] {
            let win = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 1000, height: 640), styleMask: [.titled, .resizable, .fullSizeContentView], backing: .buffered, defer: false)
            let host = NSHostingView(rootView: ContentView(open: id))
            host.sizingOptions = []
            win.contentView = host
            WindowChrome.apply(to: win)
            win.makeKeyAndOrderFront(nil)
            func settle() { for _ in 0..<4 { host.layoutSubtreeIfNeeded(); RunLoop.current.run(until: Date().addingTimeInterval(0.3)) } }
            func editor(_ v: NSView) -> NoteTextView? { (v as? NoteTextView) ?? v.subviews.lazy.compactMap { editor($0) }.first }
            settle()
            guard let text = editor(host) else { print("typing check FAIL: \(id): no editor"); wrapFailed = true; continue }
            win.makeFirstResponder(text)
            text.writing = true
            text.setSelectedRange(NSRange(location: text.string.n, length: 0))
            func check(_ step: String) {
                settle()
                guard let lm = text.layoutManager, let tc = text.textContainer, let room = text.enclosingScrollView?.contentSize.width else { return }
                lm.ensureLayout(for: tc)
                let used = lm.usedRect(for: tc).maxX
                let shown = text.convert(text.visibleRect, to: nil)
                let ok = abs(text.frame.width - room) < 1 && abs(tc.size.width - room) < 1 && used <= room + 1
                    && abs(shown.width - room) < 1 && shown.maxX <= win.frame.width
                print("typing check \(ok ? "ok" : "FAIL"): \(id) \(step): window \(win.frame.width), room \(room), text \(text.frame.width), container \(tc.size.width), longest line \(used), shown \(shown.minX)-\(shown.maxX)")
                if !ok { wrapFailed = true }
            }
            text.insertText("\n" + long, replacementRange: text.selectedRange())
            check("typed")
            text.insertText("\n- [ ] " + long, replacementRange: text.selectedRange())
            check("checklist")
            text.insertText("\n\n" + String(repeating: "unbroken", count: 30), replacementRange: text.selectedRange())
            check("one long word")
            win.setFrame(NSRect(x: 0, y: 0, width: 1400, height: 700), display: true)
            check("wider")
            win.setFrame(NSRect(x: 0, y: 0, width: 1000, height: 640), display: true)
            check("narrower")
            if let all = win.contentView?.superview, let rep = all.bitmapImageRepForCachingDisplay(in: all.bounds) {
                all.cacheDisplay(in: all.bounds, to: rep)
                try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: "\(path)-typing-\(id).png"))
            }
            win.orderOut(nil)
        }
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
        // A real picture of the screen when the machine allows it, since see-through panels only draw properly there.
        win.setFrameOrigin(NSPoint(x: 60, y: 60)); win.orderFrontRegardless()
        RunLoop.current.run(until: Date().addingTimeInterval(1))
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/usr/sbin/screencapture")
        p.arguments = ["-x", "-o", "-l\(win.windowNumber)", file.replacingOccurrences(of: ".png", with: "-screen.png")]
        try? p.run(); p.waitUntilExit()
        defer { win.orderOut(nil) }
        checkWrap(in: host, URL(fileURLWithPath: file).lastPathComponent)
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

    /// Prints whether Paste is offered for each kind of copy, in a plain text view and in the note's own.
    private static func checkPaste() {
        let item = NSMenuItem(title: "Paste", action: #selector(NSText.paste(_:)), keyEquivalent: "")
        let plain = NSTextView(frame: NSRect(x: 0, y: 0, width: 200, height: 100)); plain.isRichText = false
        let note = NoteTextView(frame: plain.frame); note.isRichText = false
        var got: [URL] = []
        note.onFiles = { got = $0 }
        let png = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: 4, pixelsHigh: 4, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!.representation(using: .png, properties: [:])!
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("paste check.csv"); try? Data("a,b".utf8).write(to: file)
        let pb = NSPasteboard.general
        func check(_ name: String, files: Int, _ fill: () -> Void) {
            pb.clearContents(); fill(); got = []; note.string = ""
            let was = plain.validateUserInterfaceItem(item), now = note.validateUserInterfaceItem(item)
            note.paste(nil)
            let ok = now && got.count == files && (files > 0) == note.string.isEmpty && got.allSatisfy { FileManager.default.fileExists(atPath: $0.path) }
            print("paste check \(ok ? "ok" : "FAIL"): \(name): offered by plain view \(was), by note \(now), files \(got.map { $0.lastPathComponent }), text \(note.string)")
        }
        check("picture", files: 1) { pb.setData(png, forType: .png) }
        check("picture with its address", files: 1) { pb.setData(png, forType: .png); pb.setString("https://example.com/a.png", forType: .string) }
        check("words with a picture of them", files: 0) { pb.setString("two words", forType: .string); pb.setData(png, forType: .png) }
        check("file", files: 1) { pb.writeObjects([file as NSURL]) }
        check("words", files: 0) { pb.setString("hello", forType: .string) }
        pb.clearContents()
    }

    static func render(to path: String) {
        NSApplication.shared.setActivationPolicy(.accessory)
        fillStore()
        checkPaste()
        var r = Reminder()
        r.title = "Pay the rent"; r.repeatRule = .weekly; r.weekdays = 0b10010
        r.anchor = nowMs() + 3 * 86_400_000
        for (name, look) in [("light", NSAppearance.Name.aqua), ("dark", NSAppearance.Name.darkAqua)] {
            shoot(SnapshotView(actions: EditorActions(), text: sample), NSSize(width: 760, height: 1240), look, "\(path)-\(name).png")
            shoot(SnapshotView(actions: EditorActions(), text: Store.shared.note("n2")!.body, noteId: "n2"), NSSize(width: 760, height: 900), look, "\(path)-media-\(name).png")
            shoot(ReminderEditorSheet(initial: Reminder(), isNew: true) {}.background(Color(nsColor: .windowBackgroundColor)), nil, look, "\(path)-reminder-\(name).png")
            shoot(ReminderEditorSheet(initial: r, isNew: false) {}.background(Color(nsColor: .windowBackgroundColor)), nil, look, "\(path)-reminder-edit-\(name).png")
            shootWindow(ContentView(open: "n2"), NSSize(width: 1175, height: 754), look, "\(path)-window-\(name).png")
            shootWindow(ContentView(open: "n1"), NSSize(width: 1000, height: 600), look, "\(path)-window-small-\(name).png")
            shootWindow(ContentView(), NSSize(width: 1175, height: 754), look, "\(path)-window-library-\(name).png")
            shoot(ContentView().background(Color(nsColor: .windowBackgroundColor)), NSSize(width: 1180, height: 760), look, "\(path)-library-\(name).png")
        }
        checkTyping(to: path)
        if wrapFailed { exit(1) }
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

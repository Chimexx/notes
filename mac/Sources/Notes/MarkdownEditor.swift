import SwiftUI
import AppKit

// The note editor. The text is Markdown (rules in MdCore.swift); on screen the markers turn into headings,
// checkboxes that tick when clicked, bullets, numbers, quote bars, code cards and dividers.

extension NSAttributedString.Key {
    static let hrule = NSAttributedString.Key("notes.hrule")
    static let noRule = NSAttributedString.Key("notes.norule")
}

/// Editor text colour: dark ink on light paper, warm off-white on dark paper.
let editorInk = NSColor(name: nil) { a in
    a.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
        ? NSColor(srgbRed: 0xE6 / 255, green: 0xE2 / 255, blue: 0xDA / 255, alpha: 1)
        : NSColor(srgbRed: 0x1C / 255, green: 0x24 / 255, blue: 0x30 / 255, alpha: 1)
}
private let accent = NSColor(srgbRed: 0x25 / 255, green: 0x7D / 255, blue: 0xE0 / 255, alpha: 1)

/// Sizes of the editor's layout, all scaled from the body text size.
struct Metrics {
    let size: CGFloat
    var lineHeight: CGFloat { (size * 1.69).rounded() }
    var gutter: CGFloat { size * 1.7 }
    var step: CGFloat { size * 1.45 }
    var quoteInset: CGFloat { size * 1.05 }
    var codeInset: CGFloat { size * 0.85 }
    var codeSize: CGFloat { size * 0.9 }
    func headingSize(_ k: Block) -> CGFloat { k == .h1 ? size * 1.6 : (k == .h2 ? size * 1.35 : size * 1.15) }
    func headingLine(_ k: Block) -> CGFloat { (k == .h1 ? size * 2.4 : (k == .h2 ? size * 2.1 : size * 1.85)).rounded() }
    func listIndent(_ l: MdLine) -> CGFloat { CGFloat(l.level) * step + gutter }
}

/// Lets the toolbar act on the text view, and tells it what is under the caret.
final class EditorActions: ObservableObject {
    weak var textView: NSTextView?
    @Published var block: Block = .para
    @Published var inline: Set<Inline> = []
    @Published var inCode = false
    @Published var isList = false
    @Published var isNested = false

    static var textSize: CGFloat {
        let v = UserDefaults.standard.double(forKey: "editorSize")
        return v >= 12 ? CGFloat(v) : 16
    }

    private func current() -> Ed? {
        guard let tv = textView else { return nil }
        let r = tv.selectedRange()
        return Ed(tv.string, r.location, r.location + r.length)
    }

    func run(_ f: (Ed) -> Ed) {
        guard let tv = textView, let old = current() else { return }
        let new = f(old)
        if new != old { MarkdownEditor.replace(tv, with: new) }
        tv.window?.makeFirstResponder(tv)
        (tv as? NoteTextView)?.writing = true
        refresh()
    }

    func apply(block k: Block) { run { setBlock($0, k) } }
    func toggle(_ st: Inline) { run { toggleInline($0, st) } }
    func code() { run { toggleCode($0) } }
    func codeBlock() { run { toggleCodeBlock($0) } }
    func divider() { run { insertDivider($0) } }
    func indent(_ inward: Bool) { run { shiftIndent($0, inward: inward) } }
    func undo() { textView?.undoManager?.undo() }
    func redo() { textView?.undoManager?.redo() }

    func resize(_ delta: CGFloat) {
        let v = min(max(Self.textSize + delta, 12), 26)
        UserDefaults.standard.set(Double(v), forKey: "editorSize")
        if let tv = textView { MarkdownEditor.style(tv) }
    }

    /// Reads the caret's surroundings for the toolbar's lit buttons.
    func refresh() {
        guard let e = current() else { return }
        let lines = parseMd(e.text)
        let here = lineAt(lines, e.lo)
        let ins = activeInline(e)
        DispatchQueue.main.async {
            if self.block != here.kind { self.block = here.kind }
            if self.inline != ins { self.inline = ins }
            if self.inCode != here.inCode { self.inCode = here.inCode }
            if self.isList != here.isList { self.isList = here.isList }
            let nested = here.isList && !here.indent.isEmpty
            if self.isNested != nested { self.isNested = nested }
        }
    }
}

/// Draws what the text leaves room for: code cards, faint ruled lines, dividers, quote bars, checkboxes,
/// bullets and list numbers.
final class RichLayoutManager: NSLayoutManager {
    var lines: [MdLine] = []
    var metrics = Metrics(size: 16)
    var media: [MediaBox] = []
    var lookUp = true

    /// The room a picture or card has, in the container's coordinates.
    func mediaLine(_ box: MediaBox) -> NSRect {
        let r = fragment(box.md.line.start)
        let pad = textContainers.first?.lineFragmentPadding ?? 0
        return NSRect(x: r.minX + pad, y: r.minY, width: max(10, r.width - 2 * pad), height: box.height)
    }

    private func fragment(_ c: Int) -> NSRect {
        guard let storage = textStorage, storage.length > 0 else { return extraLineFragmentRect }
        if c >= storage.length {
            let r = extraLineFragmentRect
            if r.height > 0 { return r }
        }
        let g = glyphIndexForCharacter(at: min(c, storage.length - 1))
        return lineFragmentRect(forGlyphAt: g, effectiveRange: nil)
    }

    override func drawBackground(forGlyphRange glyphsToShow: NSRange, at origin: NSPoint) {
        super.drawBackground(forGlyphRange: glyphsToShow, at: origin)
        guard let storage = textStorage, let tc = textContainers.first else { return }
        let width = tc.size.width
        let pad = tc.lineFragmentPadding
        let ok = lines.last?.end == storage.length

        // Table cards.
        if ok {
            var top: CGFloat = 0
            for (i, l) in lines.enumerated() where l.kind == .table {
                if l.label == "head" { top = fragment(l.start).minY }
                if i + 1 == lines.count || lines[i + 1].kind != .table || lines[i + 1].label == "head" {
                    editorInk.withAlphaComponent(0.065).setFill()
                    NSBezierPath(roundedRect: NSRect(x: origin.x, y: origin.y + top + 2, width: width, height: fragment(l.end).maxY - top + 3), xRadius: 9, yRadius: 9).fill()
                }
            }
        }

        // Code cards.
        if ok {
            var top: CGFloat = -1
            for (i, l) in lines.enumerated() {
                if l.kind == .fence && l.opens { top = fragment(l.start).minY }
                let closes = l.inCode && top >= 0 && ((l.kind == .fence && !l.opens) || i == lines.count - 1)
                if closes {
                    let bottom = fragment(l.end).maxY
                    editorInk.withAlphaComponent(0.065).setFill()
                    NSBezierPath(roundedRect: NSRect(x: origin.x, y: origin.y + top + 2, width: width, height: bottom - top - 4), xRadius: 9, yRadius: 9).fill()
                    top = -1
                }
            }
        }

        // Faint rules under prose (none in code), and a stronger one through a divider.
        enumerateLineFragments(forGlyphRange: glyphsToShow) { rect, _, _, glyphRange, _ in
            let ch = self.characterIndexForGlyph(at: glyphRange.location)
            if ch < storage.length && storage.attribute(.hrule, at: ch, effectiveRange: nil) != nil {
                editorInk.withAlphaComponent(0.3).setFill()
                NSRect(x: origin.x + rect.minX, y: origin.y + rect.midY - 0.75, width: rect.width, height: 1.5).fill()
            } else if ch < storage.length && storage.attribute(.noRule, at: ch, effectiveRange: nil) != nil {
            } else {
                editorInk.withAlphaComponent(0.09).setFill()
                NSRect(x: origin.x + rect.minX, y: origin.y + rect.maxY - 1, width: rect.width, height: 1).fill()
            }
        }
        let extra = extraLineFragmentRect
        if extra.height > 0 {
            editorInk.withAlphaComponent(0.09).setFill()
            NSRect(x: origin.x + extra.minX, y: origin.y + extra.maxY - 1, width: extra.width, height: 1).fill()
        }
        guard ok else { return }

        for box in media {
            box.draw(in: mediaLine(box).offsetBy(dx: origin.x, dy: origin.y), lookUp: lookUp) { [weak self] in
                self?.textContainers.first?.textView?.needsDisplay = true
            }
        }

        let m = metrics
        let numbers = listNumbers(lines)
        let body = NSFont.systemFont(ofSize: m.size)
        for l in lines where l.isList || l.kind == .quote {
            let r = fragment(l.start)
            // The marker's hidden first character sits on the line's baseline.
            let g = glyphIndexForCharacter(at: min(l.start, storage.length - 1))
            let baseline = r.minY + location(forGlyphAt: g).y
            let cy = origin.y + baseline - body.xHeight / 2
            let x0 = origin.x + r.minX + pad + CGFloat(l.level) * m.step
            switch l.kind {
            case .quote:
                let bottom = fragment(l.end).maxY
                accent.withAlphaComponent(0.6).setFill()
                NSBezierPath(roundedRect: NSRect(x: origin.x + r.minX + pad + m.size * 0.25, y: origin.y + r.minY + 3, width: 3, height: bottom - r.minY - 6), xRadius: 1.5, yRadius: 1.5).fill()
            case .check:
                let box = m.size * 1.1
                let rect = NSRect(x: x0 + 1, y: cy - box / 2, width: box, height: box)
                if l.checked {
                    accent.setFill()
                    NSBezierPath(roundedRect: rect, xRadius: box * 0.28, yRadius: box * 0.28).fill()
                    let tick = NSBezierPath()
                    tick.move(to: NSPoint(x: rect.minX + box * 0.26, y: cy - box * 0.02))
                    tick.line(to: NSPoint(x: rect.minX + box * 0.44, y: cy + box * 0.18))
                    tick.line(to: NSPoint(x: rect.minX + box * 0.75, y: cy - box * 0.17))
                    tick.lineWidth = 2
                    tick.lineCapStyle = .round
                    tick.lineJoinStyle = .round
                    NSColor.white.setStroke()
                    tick.stroke()
                } else {
                    let p = NSBezierPath(roundedRect: rect.insetBy(dx: 0.75, dy: 0.75), xRadius: box * 0.28, yRadius: box * 0.28)
                    p.lineWidth = 1.5
                    editorInk.withAlphaComponent(0.55).setStroke()
                    p.stroke()
                }
            case .bullet:
                let cx = x0 + m.gutter * 0.36
                let rad = m.size * 0.15
                let dot = NSRect(x: cx - rad, y: cy - rad, width: rad * 2, height: rad * 2)
                editorInk.withAlphaComponent(0.8).set()
                switch l.level % 3 {
                case 0: NSBezierPath(ovalIn: dot).fill()
                case 1: let p = NSBezierPath(ovalIn: dot.insetBy(dx: 0.6, dy: 0.6)); p.lineWidth = 1.2; p.stroke()
                default: NSBezierPath(rect: dot.insetBy(dx: rad * 0.15, dy: rad * 0.15)).fill()
                }
            case .number:
                let n = numbers[l.start] ?? (Int(l.label) ?? 1)
                let font = NSFont.monospacedDigitSystemFont(ofSize: m.size, weight: .medium)
                let label = "\(n)." as NSString
                let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: editorInk.withAlphaComponent(0.72)]
                let w = label.size(withAttributes: attrs).width
                let right = x0 + m.gutter - m.size * 0.4
                label.draw(at: NSPoint(x: right - w, y: origin.y + baseline - font.ascender), withAttributes: attrs)
            default: break
            }
        }
    }
}

/// Holds the text view to the visible width every time the layout changes, so lines always wrap at the edge.
final class NoteScrollView: NSScrollView {
    override func tile() {
        super.tile()
        guard let text = documentView, abs(text.frame.width - contentSize.width) > 0.5 else { return }
        text.setFrameSize(NSSize(width: contentSize.width, height: text.frame.height))
    }
}

/// The text view: clicking a checkbox ticks it, and Tab or Shift-Tab moves a list item in or out.
final class NoteTextView: NSTextView {
    /// Set in full notes, where pictures, files and links are drawn in the text.
    var noteId: String? = nil
    var lookUp = true
    var files: [Attachment] = []
    var onFiles: (([URL]) -> Void)? = nil

    private func media(at p: NSPoint) -> MediaBox? {
        guard let lm = layoutManager as? RichLayoutManager else { return nil }
        let pt = NSPoint(x: p.x - textContainerOrigin.x, y: p.y - textContainerOrigin.y)
        return lm.media.first { $0.md.line.end <= string.n && $0.rect(in: lm.mediaLine($0)).contains(pt) }
    }

    private func open(_ b: MediaBox) {
        if let a = b.att { Attachments.open(a) } else if b.md.blob == nil, canOpen(b.md.url), let u = URL(string: b.md.url) { NSWorkspace.shared.open(u) }
    }

    override func menu(for event: NSEvent) -> NSMenu? {
        guard let b = media(at: convert(event.locationInWindow, from: nil)) else { return super.menu(for: event) }
        let m = NSMenu()
        func item(_ t: String, _ f: @escaping () -> Void) { let i = BlockItem(t, f); m.addItem(i) }
        item("Open") { [weak self] in self?.open(b) }
        if let a = b.att { item("Save As\u{2026}") { Attachments.saveAs(a) } }
        if b.md.blob == nil {
            item("Copy Link") { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(b.md.url, forType: .string) }
            item("Edit Link") { [weak self] in
                guard let self else { return }
                self.window?.makeFirstResponder(self); self.writing = true
                self.setSelectedRange(NSRange(location: b.md.line.end, length: 0))
            }
        }
        m.addItem(.separator())
        item("Remove from Note") { [weak self] in
            guard let self else { return }
            let l = b.md.line, t = self.string
            guard l.end <= t.n else { return }
            MarkdownEditor.replace(self, with: Ed(t.sub(0, l.start) + t.sub(min(l.end + 1, t.n), t.n), l.start))
            // The file goes too once nothing else in the note shows it.
            if let a = b.att, a.noteId == self.noteId, !blobsIn(self.string).contains(a.blob) { Store.shared.removeAttachment(a) }
        }
        return m
    }

    override func paste(_ sender: Any?) {
        if let f = onFiles { let u = filesOn(.general); if !u.isEmpty { f(u); return } }
        pasteAsPlainText(sender)
    }

    /// A plain text view turns Paste off when there are no words to paste, which also stops Command-V for a picture.
    override func validateUserInterfaceItem(_ item: NSValidatedUserInterfaceItem) -> Bool {
        if item.action == #selector(paste(_:)), onFiles != nil, isEditable, Notes.holdsFiles(.general) { return true }
        return super.validateUserInterfaceItem(item)
    }

    override var acceptableDragTypes: [NSPasteboard.PasteboardType] {
        super.acceptableDragTypes + (onFiles == nil ? [] : [.fileURL] + pastedKinds.map { $0.type })
    }
    private func holdsFiles(_ s: NSDraggingInfo) -> Bool { onFiles != nil && Notes.holdsFiles(s.draggingPasteboard) }
    override func draggingEntered(_ s: NSDraggingInfo) -> NSDragOperation { holdsFiles(s) ? .copy : super.draggingEntered(s) }
    override func draggingUpdated(_ s: NSDraggingInfo) -> NSDragOperation {
        guard holdsFiles(s) else { return super.draggingUpdated(s) }
        setSelectedRange(NSRange(location: characterIndexForInsertion(at: convert(s.draggingLocation, from: nil)), length: 0))
        return .copy
    }
    override func performDragOperation(_ s: NSDraggingInfo) -> Bool {
        guard holdsFiles(s), let f = onFiles else { return super.performDragOperation(s) }
        let u = filesOn(s.draggingPasteboard)
        if !u.isEmpty { f(u) }
        return !u.isEmpty
    }

    override func setFrameSize(_ size: NSSize) {
        let was = frame.width
        super.setFrameSize(size)
        // Pictures fit the paper, so their room changes with its width.
        if noteId != nil, abs(was - size.width) > 0.5 { DispatchQueue.main.async { MarkdownEditor.style(self) } }
    }

    /// True once someone clicks or types here. Until then a note shows no Markdown marks, wherever the caret starts.
    var writing = false { didSet { if writing != oldValue { DispatchQueue.main.async { MarkdownEditor.style(self) } } } }

    override func keyDown(with event: NSEvent) { writing = true; super.keyDown(with: event) }
    override func resignFirstResponder() -> Bool {
        let ok = super.resignFirstResponder()
        if ok { writing = false }
        return ok
    }

    private func checkbox(at p: NSPoint) -> Int? {
        guard let lm = layoutManager as? RichLayoutManager, let tc = textContainer, !string.isEmpty else { return nil }
        let pt = NSPoint(x: p.x - textContainerOrigin.x, y: p.y - textContainerOrigin.y)
        let lines = parseMd(string)
        let g = lm.glyphIndex(for: pt, in: tc)
        let c = lm.characterIndexForGlyph(at: g)
        let l = lineAt(lines, c)
        guard l.kind == .check else { return nil }
        let frag = lm.lineFragmentRect(forGlyphAt: lm.glyphIndexForCharacter(at: min(l.start, string.n - 1)), effectiveRange: nil)
        guard pt.y >= frag.minY && pt.y < frag.maxY else { return nil }
        let left = frag.minX + tc.lineFragmentPadding + CGFloat(l.level) * lm.metrics.step - 6
        let right = frag.minX + tc.lineFragmentPadding + lm.metrics.listIndent(l) + 2
        return pt.x >= left && pt.x <= right ? l.start : nil
    }

    private func link(at p: NSPoint) -> Span? {
        guard let lm = layoutManager, let tc = textContainer, !string.isEmpty else { return nil }
        let pt = NSPoint(x: p.x - textContainerOrigin.x, y: p.y - textContainerOrigin.y)
        let g = lm.glyphIndex(for: pt, in: tc)
        guard lm.lineFragmentUsedRect(forGlyphAt: g, effectiveRange: nil).contains(pt) else { return nil }
        return linkAt(string, parseMd(string), lm.characterIndexForGlyph(at: g))
    }

    override func mouseDown(with event: NSEvent) {
        let p = convert(event.locationInWindow, from: nil)
        if let start = checkbox(at: p) {
            let r = selectedRange()
            MarkdownEditor.replace(self, with: toggleCheck(Ed(string, r.location, r.location + r.length), start))
            return
        }
        if event.clickCount == 1, event.modifierFlags.intersection([.shift, .control]).isEmpty, let b = media(at: p) { open(b); return }
        // A click opens a link, unless the caret is already in it to edit it. Dragging still selects text.
        if event.clickCount == 1, event.modifierFlags.intersection([.shift, .control]).isEmpty, let sp = link(at: p), let u = sp.url.flatMap({ URL(string: $0) }) {
            let r = selectedRange()
            if !(writing && r.location <= sp.end && r.location + r.length >= sp.start),
               let next = window?.nextEvent(matching: [.leftMouseUp, .leftMouseDragged]) {
                if next.type == .leftMouseUp { NSWorkspace.shared.open(u); return }
                window?.postEvent(next, atStart: true)
            }
        }
        writing = true
        super.mouseDown(with: event)
    }

    override func mouseMoved(with event: NSEvent) {
        let p = convert(event.locationInWindow, from: nil)
        if checkbox(at: p) != nil || media(at: p) != nil || link(at: p) != nil { NSCursor.pointingHand.set() } else { super.mouseMoved(with: event) }
    }
}

/// A menu item that runs a closure.
private final class BlockItem: NSMenuItem {
    private let run: () -> Void
    init(_ title: String, _ run: @escaping () -> Void) {
        self.run = run
        super.init(title: title, action: #selector(go), keyEquivalent: "")
        target = self
    }
    required init(coder: NSCoder) { fatalError("not used") }
    @objc private func go() { run() }
}

struct MarkdownEditor: NSViewRepresentable {
    @Binding var text: String
    var actions: EditorActions
    var noteId: String? = nil
    var lookUp = true
    /// Every attachment; a change here means a picture arrived or left, so the text is laid out again.
    var files: [Attachment] = []
    var onFiles: (([URL]) -> Void)? = nil

    /// Set while the editor changes its own text, so those changes are not cleaned up a second time.
    static var applying = false

    func makeNSView(context: Context) -> NSScrollView {
        let storage = NSTextStorage()
        let lm = RichLayoutManager()
        storage.addLayoutManager(lm)
        let tc = NSTextContainer(size: NSSize(width: 0, height: CGFloat.greatestFiniteMagnitude))
        tc.widthTracksTextView = true
        lm.addTextContainer(tc)
        // The scroll view comes first, so the text view can start exactly as wide as the room it shows in.
        // Any difference here is kept through every later resize, and lines then wrap past the edge.
        let scroll = NoteScrollView(frame: NSRect(x: 0, y: 0, width: 400, height: 400))
        scroll.drawsBackground = false
        scroll.hasVerticalScroller = true
        scroll.hasHorizontalScroller = false
        scroll.autohidesScrollers = true
        let tv = NoteTextView(frame: NSRect(origin: .zero, size: scroll.contentSize), textContainer: tc)
        tv.minSize = .zero
        tv.maxSize = NSSize(width: CGFloat.greatestFiniteMagnitude, height: CGFloat.greatestFiniteMagnitude)
        tv.isVerticallyResizable = true
        tv.isHorizontallyResizable = false
        tv.autoresizingMask = [.width]
        tv.delegate = context.coordinator
        tv.drawsBackground = false
        tv.isRichText = false
        tv.allowsUndo = true
        tv.insertionPointColor = accent
        tv.textContainerInset = NSSize(width: 0, height: 6)
        tv.isAutomaticQuoteSubstitutionEnabled = false
        tv.isAutomaticDashSubstitutionEnabled = false
        tv.isAutomaticTextReplacementEnabled = false
        tv.noteId = noteId; tv.lookUp = lookUp; tv.files = files; tv.onFiles = onFiles
        tv.updateDragTypeRegistration()
        tv.string = text
        Self.style(tv)

        scroll.documentView = tv
        actions.textView = tv
        actions.refresh()
        return scroll
    }

    func updateNSView(_ scroll: NSScrollView, context: Context) {
        guard let tv = scroll.documentView as? NSTextView else { return }
        context.coordinator.parent = self
        actions.textView = tv
        var again = false
        if let nt = tv as? NoteTextView {
            again = nt.files != files || nt.noteId != noteId
            nt.noteId = noteId; nt.lookUp = lookUp; nt.files = files; nt.onFiles = onFiles
        }
        if tv.string != text {
            // A change that synced in keeps the caret where it was, as far as the new text allows.
            let r = tv.selectedRange()
            tv.string = text
            tv.setSelectedRange(NSRange(location: min(r.location, text.n), length: 0))
            again = true
        }
        if again {
            Self.style(tv)
            actions.refresh()
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    /// Changes the text view's text to `new` as one undoable edit (only the part that differs is replaced),
    /// then selects `new`'s selection.
    static func replace(_ tv: NSTextView, with new: Ed) {
        let old = tv.string as NSString
        let nn = new.text as NSString
        var p = 0
        let maxP = min(old.length, nn.length)
        while p < maxP && old.character(at: p) == nn.character(at: p) { p += 1 }
        var s = 0
        while s < old.length - p && s < nn.length - p && old.character(at: old.length - 1 - s) == nn.character(at: nn.length - 1 - s) { s += 1 }
        let range = NSRange(location: p, length: old.length - p - s)
        let repl = nn.substring(with: NSRange(location: p, length: nn.length - p - s))
        applying = true
        defer { applying = false }
        if range.length > 0 || !repl.isEmpty, tv.shouldChangeText(in: range, replacementString: repl) {
            tv.textStorage?.replaceCharacters(in: range, with: repl)
            tv.didChangeText()
        }
        let len = (tv.string as NSString).length
        let a = min(new.lo, len), b = min(new.hi, len)
        tv.setSelectedRange(NSRange(location: a, length: b - a))
    }

    final class Coordinator: NSObject, NSTextViewDelegate {
        var parent: MarkdownEditor
        init(_ p: MarkdownEditor) { parent = p }

        /// Keeps typing tidy: lists continue on Return, markers go whole on Delete, "[] " becomes a checkbox.
        func textView(_ tv: NSTextView, shouldChangeTextIn range: NSRange, replacementString s: String?) -> Bool {
            if MarkdownEditor.applying || tv.hasMarkedText() { return true }
            guard let s = s else { return true }
            let old = tv.string as NSString
            let sel = tv.selectedRange()
            let before = Ed(old as String, sel.location, sel.location + sel.length)
            let after = Ed(old.replacingCharacters(in: range, with: s), range.location + s.n)
            let r = mdInput(before, after)
            if r == after { return true }
            MarkdownEditor.replace(tv, with: r)
            return false
        }

        /// Keeps the caret out of the hidden markers.
        func textView(_ tv: NSTextView, willChangeSelectionFromCharacterRange old: NSRange, toCharacterRange new: NSRange) -> NSRange {
            guard new.length == 0, !MarkdownEditor.applying else { return new }
            let from = old.length == 0 ? old.location : -1
            let r = snapCaret(Ed(tv.string, new.location), from: from)
            return NSRange(location: r.a, length: 0)
        }

        func textView(_ tv: NSTextView, doCommandBy selector: Selector) -> Bool {
            if selector == #selector(NSResponder.insertTab(_:)) || selector == #selector(NSResponder.insertBacktab(_:)) {
                let r = tv.selectedRange()
                let e = Ed(tv.string, r.location, r.location + r.length)
                guard linesIn(parseMd(e.text), e).contains(where: { $0.isList }) else { return false }
                MarkdownEditor.replace(tv, with: shiftIndent(e, inward: selector == #selector(NSResponder.insertTab(_:))))
                return true
            }
            return false
        }

        func textViewDidChangeSelection(_ notification: Notification) {
            guard let tv = notification.object as? NSTextView else { return }
            MarkdownEditor.style(tv)
            parent.actions.refresh()
        }

        func textDidChange(_ notification: Notification) {
            guard let tv = notification.object as? NSTextView else { return }
            parent.text = tv.string
            MarkdownEditor.style(tv)
            parent.actions.refresh()
        }
    }

    // MARK: styling

    /// Styles the Markdown in place; the text itself is never changed here.
    static func style(_ tv: NSTextView) {
        guard let storage = tv.textStorage else { return }
        let m = Metrics(size: EditorActions.textSize)
        let text = storage.string
        let ns = text as NSString
        let full = NSRange(location: 0, length: ns.length)
        let lines = parseMd(text)
        let ink = editorInk
        let dim = ink.withAlphaComponent(0.42)
        let base = NSFont.systemFont(ofSize: m.size)
        let mono = NSFont.monospacedSystemFont(ofSize: m.codeSize, weight: .regular)
        let sel = tv.selectedRange()
        let selLo = sel.location, selHi = sel.location + sel.length
        let writing = (tv as? NoteTextView)?.writing ?? true
        func near(_ a: Int, _ z: Int) -> Bool { writing && selLo <= z && selHi >= a }
        func hide(_ r: NSRange) {
            guard r.length > 0 else { return }
            storage.addAttributes([.font: NSFont.systemFont(ofSize: 0.1), .foregroundColor: NSColor.clear], range: r)
        }
        func para(_ height: CGFloat, indent: CGFloat = 0) -> NSParagraphStyle {
            let p = NSMutableParagraphStyle()
            p.minimumLineHeight = height
            p.maximumLineHeight = height
            p.firstLineHeadIndent = indent
            p.headIndent = indent
            return p
        }
        func range(_ a: Int, _ z: Int) -> NSRange { NSRange(location: a, length: max(0, z - a)) }

        tv.typingAttributes = [.font: base, .foregroundColor: ink, .paragraphStyle: para(m.lineHeight)]
        storage.beginEditing()
        storage.setAttributes([.font: base, .foregroundColor: ink, .paragraphStyle: para(m.lineHeight)], range: full)
        var boxes: [Int: MediaBox] = [:]
        if let nt = tv as? NoteTextView, let id = nt.noteId, let tc = tv.textContainer {
            let width = max(80, tc.size.width - 2 * tc.lineFragmentPadding)
            for l in lines {
                guard let md = mediaOn(text, l), md.blob != nil || !near(l.start, l.end) else { continue }
                let a = md.blob.flatMap { b in nt.files.first { $0.blob == b && $0.noteId == id } ?? nt.files.first { $0.blob == b } }
                let image = ns.substring(with: range(l.start, l.end)).trimmingCharacters(in: .whitespaces).hasPrefix("!")
                boxes[l.start] = MediaBox(md, a, image: image, width: width)
            }
        }
        if let lm = tv.layoutManager as? RichLayoutManager {
            lm.lines = lines; lm.metrics = m
            lm.media = boxes.values.sorted { $0.md.line.start < $1.md.line.start }
            lm.lookUp = (tv as? NoteTextView)?.lookUp ?? true
        }
        for l in lines {
            let pr = range(l.start, min(l.end + 1, ns.length))
            let lr = range(l.start, l.end)
            if let box = boxes[l.start] {
                // The line keeps its text, unseen, and makes room for what is drawn over it.
                storage.addAttributes([.paragraphStyle: para(box.height), .noRule: true], range: pr)
                hide(lr)
                continue
            }
            let onLine = near(l.start, l.end)
            switch l.kind {
            case .check, .bullet, .number:
                storage.addAttribute(.paragraphStyle, value: para(m.lineHeight, indent: m.listIndent(l)), range: pr)
                hide(range(l.start, l.markerEnd))
                if l.checked { storage.addAttributes([.foregroundColor: dim, .strikethroughStyle: NSUnderlineStyle.single.rawValue], range: range(l.markerEnd, l.end)) }
            case .quote:
                storage.addAttribute(.paragraphStyle, value: para(m.lineHeight, indent: m.quoteInset), range: pr)
                hide(range(l.start, l.markerEnd))
                storage.addAttributes([.foregroundColor: ink.withAlphaComponent(0.78), .font: NSFontManager.shared.convert(base, toHaveTrait: .italicFontMask)], range: range(l.markerEnd, l.end))
            case .h1, .h2, .h3:
                storage.addAttribute(.paragraphStyle, value: para(m.headingLine(l.kind)), range: pr)
                hide(range(l.start, l.markerEnd))
                storage.addAttribute(.font, value: NSFont.systemFont(ofSize: m.headingSize(l.kind), weight: l.kind == .h3 ? .semibold : .bold), range: range(l.markerEnd, l.end))
            case .code:
                storage.addAttributes([.paragraphStyle: para((m.size * 1.6).rounded(), indent: m.codeInset), .font: mono, .noRule: true], range: pr)
                continue
            case .fence:
                // A closing fence is only the card's bottom edge, so it is kept short.
                let h = (m.size * (!l.opens && !onLine ? 0.8 : 1.6)).rounded()
                storage.addAttributes([.paragraphStyle: para(h, indent: m.codeInset), .noRule: true], range: pr)
                storage.addAttributes([.font: NSFont.monospacedSystemFont(ofSize: m.size * 0.75, weight: .medium), .foregroundColor: dim], range: lr)
                if !onLine {
                    let lead = (ns.substring(with: lr) as String).prefix { $0 == " " || $0 == "\t" }.count
                    if l.opens { hide(range(l.start, min(l.start + lead + 3, l.end))) } else { hide(lr) }
                }
                continue
            case .table:
                let sep = l.label == "sep"
                storage.addAttributes([.paragraphStyle: para((m.size * (sep && !onLine ? 0.7 : 1.6)).rounded(), indent: m.codeInset), .noRule: true], range: pr)
                storage.addAttribute(.font, value: l.label == "head" ? NSFontManager.shared.convert(mono, toHaveTrait: .boldFontMask) : mono, range: lr)
                if sep {
                    if onLine { storage.addAttribute(.foregroundColor, value: dim, range: lr) }
                    else { storage.addAttributes([.foregroundColor: NSColor.clear, .hrule: true], range: lr) }
                    continue
                }
                for k in l.start..<l.end where ns.character(at: k) == 124 {
                    storage.addAttribute(.foregroundColor, value: ink.withAlphaComponent(0.25), range: NSRange(location: k, length: 1))
                }
            case .rule:
                if onLine { storage.addAttribute(.foregroundColor, value: dim, range: lr) }
                else { storage.addAttributes([.foregroundColor: NSColor.clear, .hrule: true], range: lr) }
                continue
            default:
                break
            }
            inline(storage, text, l, dim: dim, base: base, mono: mono, near: near, hide: hide)
        }
        // Padding a cell by whole fixed-width letters lines a table's columns up.
        let letter = ("0" as NSString).size(withAttributes: [.font: mono]).width
        for (at, n) in tablePads(text, lines) { storage.addAttribute(.kern, value: CGFloat(n) * letter, range: NSRange(location: at, length: 1)) }
        storage.endEditing()
        tv.needsDisplay = true
    }

    private static func inline(_ storage: NSTextStorage, _ text: String, _ l: MdLine, dim: NSColor, base: NSFont, mono: NSFont,
                               near: (Int, Int) -> Bool, hide: (NSRange) -> Void) {
        for sp in inlineSpans(text, l) {
            let r = NSRange(location: sp.textStart, length: sp.textEnd - sp.textStart)
            guard r.length > 0 else { continue }
            let font = (storage.attribute(.font, at: r.location, effectiveRange: nil) as? NSFont) ?? base
            switch sp.style {
            case .some(.bold): storage.addAttribute(.font, value: NSFontManager.shared.convert(font, toHaveTrait: .boldFontMask), range: r)
            case .some(.italic): storage.addAttribute(.font, value: NSFontManager.shared.convert(font, toHaveTrait: .italicFontMask), range: r)
            case .some(.underline): storage.addAttribute(.underlineStyle, value: NSUnderlineStyle.single.rawValue, range: r)
            case .some(.strike): storage.addAttribute(.strikethroughStyle, value: NSUnderlineStyle.single.rawValue, range: r)
            case .some(.highlight): storage.addAttribute(.backgroundColor, value: NSColor(srgbRed: 1, green: 0.78, blue: 0.24, alpha: 0.42), range: r)
            case .some(.code): storage.addAttributes([.font: mono, .backgroundColor: editorInk.withAlphaComponent(0.09)], range: r)
            case .none:
                if sp.url != nil { storage.addAttributes([.foregroundColor: accent, .underlineStyle: NSUnderlineStyle.single.rawValue], range: r) }
            }
        }
        // Marks last, so no style brings a hidden one back.
        for sp in inlineSpans(text, l) {
            let open = NSRange(location: sp.start, length: sp.textStart - sp.start), close = NSRange(location: sp.textEnd, length: sp.end - sp.textEnd)
            if !near(sp.start, sp.end) { hide(open); hide(close) }
            else if sp.style != nil {
                storage.addAttribute(.foregroundColor, value: dim, range: open)
                storage.addAttribute(.foregroundColor, value: dim, range: close)
            }
        }
    }
}

// MARK: - toolbar

/// The formatting bar above a note. Buttons light up for what is under the caret; pressing a lit one takes the
/// style off again.
struct FormatToolbar: View {
    @ObservedObject var actions: EditorActions
    var compact = false
    /// The narrowest bar: the rest moves into the Aa menu.
    var mini = false
    var onImage: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 2) {
            tool(.check, "Checklist (\u{21E7}\u{2318}L)", on: actions.block == .check) { actions.apply(block: .check) }
                .keyboardShortcut("l", modifiers: [.command, .shift])
            tool(.list, "Bulleted list (\u{21E7}\u{2318}8)", on: actions.block == .bullet) { actions.apply(block: .bullet) }
                .keyboardShortcut("8", modifiers: [.command, .shift])
            if !mini {
                tool(.numList, "Numbered list (\u{21E7}\u{2318}7)", on: actions.block == .number) { actions.apply(block: .number) }
                    .keyboardShortcut("7", modifiers: [.command, .shift])
            }
            styleMenu
            separator
            word("B", "Bold (\u{2318}B)", on: actions.inline.contains(.bold), font: .system(size: 16, weight: .bold)) { actions.toggle(.bold) }
                .keyboardShortcut("b", modifiers: .command)
            if !mini {
                word("I", "Italic (\u{2318}I)", on: actions.inline.contains(.italic), font: .system(size: 16, weight: .regular, design: .serif).italic()) { actions.toggle(.italic) }
                    .keyboardShortcut("i", modifiers: .command)
                word("U", "Underline (\u{2318}U)", on: actions.inline.contains(.underline), font: .system(size: 15, weight: .semibold), underline: true) { actions.toggle(.underline) }
                    .keyboardShortcut("u", modifiers: .command)
            }
            if !compact {
                word("S", "Strikethrough (\u{21E7}\u{2318}X)", on: actions.inline.contains(.strike), font: .system(size: 15, weight: .semibold), strike: true) { actions.toggle(.strike) }
                    .keyboardShortcut("x", modifiers: [.command, .shift])
                tool(.highlight, "Highlight (\u{21E7}\u{2318}H)", on: actions.inline.contains(.highlight)) { actions.toggle(.highlight) }
                    .keyboardShortcut("h", modifiers: [.command, .shift])
            }
            tool(.code, "Code (\u{2318}E)", on: actions.inCode || actions.inline.contains(.code)) { actions.code() }
                .keyboardShortcut("e", modifiers: .command)
            if !compact {
                separator
                tool(.outdent, "Move out (\u{21E7}Tab)", on: false, enabled: actions.isNested) { actions.indent(false) }
                tool(.indent, "Move in (Tab)", on: false, enabled: actions.isList) { actions.indent(true) }
            }
            if let onImage = onImage {
                tool(.image, "Add a picture or PDF", on: false, action: onImage)
            }
            Spacer(minLength: 4)
            tool(.undo, "Undo (\u{2318}Z)", on: false) { actions.undo() }
            tool(.redo, "Redo (\u{21E7}\u{2318}Z)", on: false) { actions.redo() }
        }
    }

    private var separator: some View {
        Rectangle().fill(Palette.paperInk.opacity(0.15)).frame(width: 1, height: 20).padding(.horizontal, 6)
    }

    private func tool(_ g: G, _ help: String, on: Bool, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        IconButton(g: g, tint: on ? Palette.blue : Palette.paperInk.opacity(enabled ? 1 : 0.3), size: 19,
                   selected: on ? Palette.blue.opacity(0.14) : nil, help: help, box: 36, action: action)
            .disabled(!enabled)
    }

    private func word(_ label: String, _ help: String, on: Bool, font: Font, underline: Bool = false, strike: Bool = false,
                      action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(font).underline(underline).strikethrough(strike)
                .foregroundStyle(on ? Palette.blue : Palette.paperInk)
                .frame(width: 36, height: 36)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(on ? Palette.blue.opacity(0.14) : Color.clear))
                .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .help(help)
    }

    private var styleMenu: some View {
        Menu {
            Button("Title") { actions.apply(block: .h1) }
            Button("Heading") { actions.apply(block: .h2) }
            Button("Subheading") { actions.apply(block: .h3) }
            Button("Body") { actions.apply(block: .para) }
            Divider()
            Button("Quote") { actions.apply(block: .quote) }
            Button("Code block") { actions.codeBlock() }
            Button("Divider") { actions.divider() }
            if mini {
                Divider()
                Button("Numbered list") { actions.apply(block: .number) }
                Button("Italic") { actions.toggle(.italic) }
                Button("Underline") { actions.toggle(.underline) }
            }
            if compact || mini {
                Divider()
                Button("Strikethrough") { actions.toggle(.strike) }
                Button("Highlight") { actions.toggle(.highlight) }
            }
            Divider()
            Button("Bigger text") { actions.resize(1) }
            Button("Smaller text") { actions.resize(-1) }
        } label: {
            Text("Aa").font(.system(size: 15, weight: .semibold))
                .foregroundStyle([.h1, .h2, .h3, .quote].contains(actions.block) ? Palette.blue : Palette.paperInk)
                .frame(width: 40, height: 36)
        }
        .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
        .help("Text style")
    }
}

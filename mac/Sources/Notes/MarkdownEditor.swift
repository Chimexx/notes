import SwiftUI
import AppKit

/// Lets the toolbar act on the text view inside MarkdownEditor.
final class EditorActions: ObservableObject {
    weak var textView: NSTextView?

    func wrap(_ marker: String) {
        guard let tv = textView else { return }
        let r = tv.selectedRange()
        let sel = (tv.string as NSString).substring(with: r)
        tv.insertText(marker + sel + marker, replacementRange: r)
        if sel.isEmpty { tv.setSelectedRange(NSRange(location: r.location + marker.count, length: 0)) }
        tv.window?.makeFirstResponder(tv)
    }

    /// Code button: backticks around the selection, or a fenced block when it spans lines or the line is empty.
    func code() {
        guard let tv = textView else { return }
        let ns = tv.string as NSString
        let r = tv.selectedRange()
        let sel = ns.substring(with: r)
        let lr = ns.lineRange(for: NSRange(location: r.location, length: 0))
        let blank = ns.substring(with: lr).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if sel.contains("\n") || (r.length == 0 && blank) {
            let before = (r.location > 0 && ns.character(at: r.location - 1) != 10) ? "\n" : ""
            let inner = (sel.isEmpty || sel.hasSuffix("\n")) ? sel : sel + "\n"
            tv.insertText(before + "```\n" + inner + "```\n", replacementRange: r)
            if sel.isEmpty { tv.setSelectedRange(NSRange(location: r.location + before.count + 4, length: 0)) }
            tv.window?.makeFirstResponder(tv)
        } else {
            wrap("`")
        }
    }

    func undo() { textView?.undoManager?.undo() }
    func redo() { textView?.undoManager?.redo() }

    func prefix(_ p: String) {
        guard let tv = textView else { return }
        let ns = tv.string as NSString
        let lr = ns.lineRange(for: NSRange(location: min(tv.selectedRange().location, ns.length), length: 0))
        tv.insertText(p, replacementRange: NSRange(location: lr.location, length: 0))
        tv.window?.makeFirstResponder(tv)
    }
}

extension NSAttributedString.Key {
    static let hrule = NSAttributedString.Key("notes.hrule")
    static let noRule = NSAttributedString.Key("notes.norule")
}

/// Draws a faint rule under every line of text, and a stronger one through a "---" line.
final class RuledLayoutManager: NSLayoutManager {
    override func drawBackground(forGlyphRange glyphsToShow: NSRange, at origin: NSPoint) {
        super.drawBackground(forGlyphRange: glyphsToShow, at: origin)
        guard let storage = textStorage else { return }
        enumerateLineFragments(forGlyphRange: glyphsToShow) { rect, _, _, glyphRange, _ in
            let ch = self.characterIndexForGlyph(at: glyphRange.location)
            let isRule = ch < storage.length && storage.attribute(.hrule, at: ch, effectiveRange: nil) != nil
            if isRule {
                editorInk.withAlphaComponent(0.3).setFill()
                NSRect(x: origin.x + rect.minX, y: origin.y + rect.midY - 0.75, width: rect.width, height: 1.5).fill()
            } else if ch < storage.length && storage.attribute(.noRule, at: ch, effectiveRange: nil) != nil {
                // Code lines stay unruled.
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
    }
}

struct MarkdownEditor: NSViewRepresentable {
    @Binding var text: String
    var actions: EditorActions

    private static let ink = editorInk
    private static let accent = NSColor(srgbRed: 0x25 / 255, green: 0x7D / 255, blue: 0xE0 / 255, alpha: 1)
    private static let base = NSFont.systemFont(ofSize: 16)
    private static let lineStyle: NSParagraphStyle = {
        let p = NSMutableParagraphStyle()
        p.minimumLineHeight = 27
        p.maximumLineHeight = 27
        return p
    }()

    func makeNSView(context: Context) -> NSScrollView {
        let scroll = NSTextView.scrollableTextView()
        scroll.drawsBackground = false
        scroll.hasVerticalScroller = true
        let tv = scroll.documentView as! NSTextView
        tv.textContainer?.replaceLayoutManager(RuledLayoutManager())
        tv.delegate = context.coordinator
        tv.drawsBackground = false
        tv.isRichText = false
        tv.allowsUndo = true
        tv.insertionPointColor = Self.accent
        tv.textContainerInset = NSSize(width: 0, height: 6)
        tv.isAutomaticQuoteSubstitutionEnabled = false
        tv.isAutomaticDashSubstitutionEnabled = false
        tv.typingAttributes = [.font: Self.base, .foregroundColor: Self.ink, .paragraphStyle: Self.lineStyle]
        tv.string = text
        Self.style(tv)
        actions.textView = tv
        return scroll
    }

    func updateNSView(_ scroll: NSScrollView, context: Context) {
        guard let tv = scroll.documentView as? NSTextView else { return }
        context.coordinator.parent = self
        actions.textView = tv
        if tv.string != text {
            tv.string = text
            Self.style(tv)
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, NSTextViewDelegate {
        var parent: MarkdownEditor
        init(_ p: MarkdownEditor) { parent = p }
        func textViewDidChangeSelection(_ notification: Notification) {
            guard let tv = notification.object as? NSTextView else { return }
            MarkdownEditor.style(tv)
        }

        /// Enter continues a list: "1. a" gives "2. ", "- a" gives "- ", "- [ ] a" gives "- [ ] ". Enter on an empty item ends the list.
        func textView(_ tv: NSTextView, doCommandBy selector: Selector) -> Bool {
            guard selector == #selector(NSResponder.insertNewline(_:)) else { return false }
            let sel = tv.selectedRange()
            guard sel.length == 0 else { return false }
            let ns = tv.string as NSString
            let lineRange = ns.lineRange(for: NSRange(location: sel.location, length: 0))
            var line = ns.substring(with: lineRange)
            while line.hasSuffix("\n") || line.hasSuffix("\r") { line.removeLast() }
            let lineLen = (line as NSString).length

            func match(_ pattern: String) -> NSTextCheckingResult? {
                try? NSRegularExpression(pattern: pattern).firstMatch(in: line, range: NSRange(location: 0, length: lineLen))
            }
            func group(_ m: NSTextCheckingResult, _ i: Int) -> String { (line as NSString).substring(with: m.range(at: i)) }

            var marker = ""
            var next = ""
            var rest = ""
            if let m = match("^(\\s*)([-*]) \\[( |x|X)\\] (.*)$") {
                marker = String(line.prefix(m.range(at: 4).location)); rest = group(m, 4)
                next = group(m, 1) + group(m, 2) + " [ ] "
            } else if let m = match("^(\\s*)([-*]) (.*)$") {
                marker = String(line.prefix(m.range(at: 3).location)); rest = group(m, 3)
                next = group(m, 1) + group(m, 2) + " "
            } else if let m = match("^(\\s*)(\\d+)\\. (.*)$") {
                marker = String(line.prefix(m.range(at: 3).location)); rest = group(m, 3)
                next = group(m, 1) + String((Int(group(m, 2)) ?? 0) + 1) + ". "
            } else {
                return false
            }
            let markerEnd = lineRange.location + (marker as NSString).length
            guard sel.location >= markerEnd else { return false }
            if rest.trimmingCharacters(in: .whitespaces).isEmpty {
                tv.insertText("", replacementRange: NSRange(location: lineRange.location, length: lineLen))
            } else {
                tv.insertText("\n" + next, replacementRange: sel)
            }
            return true
        }

        func textDidChange(_ notification: Notification) {
            guard let tv = notification.object as? NSTextView else { return }
            parent.text = tv.string
            MarkdownEditor.style(tv)
        }
    }

    // Styles the Markdown syntax in place. The text itself is never changed.
    static func style(_ tv: NSTextView) {
        guard let storage = tv.textStorage else { return }
        let ns = storage.string as NSString
        let full = NSRange(location: 0, length: ns.length)
        let dim = ink.withAlphaComponent(0.4)
        let caret = min(tv.selectedRange().location, ns.length)
        let caretLine = ns.lineRange(for: NSRange(location: caret, length: 0))
        // Marker characters (#, **, *, `) are hidden everywhere except on the line being edited.
        func hide(_ r: NSRange) {
            storage.addAttributes([.font: NSFont.systemFont(ofSize: 0.1), .foregroundColor: NSColor.clear], range: r)
        }
        func onCaretLine(_ r: NSRange) -> Bool { NSIntersectionRange(r, caretLine).length > 0 || NSLocationInRange(caret, r) }
        let mono = NSFont.monospacedSystemFont(ofSize: 15, weight: .regular)
        let codeBg = ink.withAlphaComponent(0.07)
        var inFence = false
        var fenceRanges: [NSRange] = []
        // A backslash before punctuation is an escape: those pairs are blanked out when matching, and the backslash is hidden.
        let escPattern = "\\\\([\\\\`*_{}\\[\\]()#+\\-.!|<>~])"
        let escRe = try? NSRegularExpression(pattern: escPattern)
        let scan = escRe?.stringByReplacingMatches(in: storage.string, range: full, withTemplate: "  ") ?? storage.string
        storage.beginEditing()
        storage.setAttributes([.font: base, .foregroundColor: ink, .paragraphStyle: lineStyle], range: full)

        ns.enumerateSubstrings(in: full, options: .byLines) { sub, r, _, _ in
            guard let line = sub else { return }
            let l = line as NSString
            if line.range(of: "^\\s*```", options: .regularExpression) != nil {
                inFence.toggle()
                fenceRanges.append(r)
                storage.addAttribute(.noRule, value: true, range: NSRange(location: r.location, length: min(r.length + 1, full.length - r.location)))
                storage.addAttributes([.font: mono, .foregroundColor: dim, .backgroundColor: codeBg], range: r)
                let tick = l.range(of: "```")
                if !onCaretLine(NSRange(location: r.location, length: r.length + 1)) { hide(NSRange(location: r.location + tick.location, length: 3)) }
                return
            }
            if inFence {
                fenceRanges.append(r)
                storage.addAttribute(.noRule, value: true, range: NSRange(location: r.location, length: min(r.length + 1, full.length - r.location)))
                storage.addAttributes([.font: mono, .backgroundColor: codeBg], range: r)
                return
            }
            if line.range(of: "^( {4}|\\t)(?![-*+] |\\d+\\. |\\s*$)", options: .regularExpression) != nil {
                storage.addAttribute(.noRule, value: true, range: NSRange(location: r.location, length: min(r.length + 1, full.length - r.location)))
            }
            if line.range(of: "^\\s*-{3,}\\s*$", options: .regularExpression) != nil {
                if onCaretLine(NSRange(location: r.location, length: r.length + 1)) {
                    storage.addAttribute(.foregroundColor, value: dim, range: r)
                } else {
                    storage.addAttributes([.foregroundColor: NSColor.clear, .hrule: true], range: r)
                }
            } else if let m = line.range(of: "^#{1,3}\\s", options: .regularExpression) {
                let level = line.distance(from: m.lowerBound, to: line.firstIndex(of: " ") ?? m.upperBound)
                let size: CGFloat = level == 1 ? 26 : (level == 2 ? 22 : 19)
                storage.addAttribute(.font, value: NSFont.systemFont(ofSize: size, weight: .bold), range: r)
                let markerRange = NSRange(location: r.location, length: min(level + 1, r.length))
                storage.addAttribute(.foregroundColor, value: dim, range: markerRange)
                if !onCaretLine(NSRange(location: r.location, length: r.length + 1)) { hide(markerRange) }
            } else if let m = line.range(of: "^\\s*[-*] \\[( |x|X)\\] ", options: .regularExpression) {
                let mr = NSRange(m, in: line)
                storage.addAttributes([.foregroundColor: accent, .font: NSFont.systemFont(ofSize: 16, weight: .bold)],
                                      range: NSRange(location: r.location, length: mr.length))
                if line[m].contains("[x]") || line[m].contains("[X]") {
                    let rest = NSRange(location: r.location + mr.length, length: l.length - mr.length)
                    storage.addAttributes([.foregroundColor: dim, .strikethroughStyle: NSUnderlineStyle.single.rawValue], range: rest)
                }
            } else if let m = line.range(of: "^\\s*[-*] ", options: .regularExpression) {
                storage.addAttributes([.foregroundColor: accent, .font: NSFont.systemFont(ofSize: 16, weight: .bold)],
                                      range: NSRange(location: r.location, length: NSRange(m, in: line).length))
            } else if line.hasPrefix(">") {
                storage.addAttributes([.foregroundColor: ink.withAlphaComponent(0.7),
                                       .font: NSFontManager.shared.convert(base, toHaveTrait: .italicFontMask)], range: r)
            }
        }

        func apply(_ pattern: String, _ attrs: [NSAttributedString.Key: Any], marker: Int = 0) {
            guard let re = try? NSRegularExpression(pattern: pattern) else { return }
            for m in re.matches(in: scan, range: full) {
                if fenceRanges.contains(where: { NSIntersectionRange($0, m.range).length > 0 }) { continue }
                storage.addAttributes(attrs, range: m.range)
                if marker > 0 && !onCaretLine(m.range) {
                    hide(NSRange(location: m.range.location, length: marker))
                    hide(NSRange(location: m.range.location + m.range.length - marker, length: marker))
                }
            }
        }
        apply("\\*\\*[^*\\n]+\\*\\*", [.font: NSFont.systemFont(ofSize: 16, weight: .bold)], marker: 2)
        apply("(?<![*\\w])\\*(?![\\s*])[^*\\n]+(?<![\\s*])\\*(?![*\\w])",
              [.font: NSFontManager.shared.convert(base, toHaveTrait: .italicFontMask)], marker: 1)
        apply("`[^`\\n]+`", [.font: NSFont.monospacedSystemFont(ofSize: 15, weight: .regular),
                              .backgroundColor: ink.withAlphaComponent(0.08)], marker: 1)
        apply("~~[^~\\n]+~~", [.strikethroughStyle: NSUnderlineStyle.single.rawValue], marker: 2)
        if let linkRe = try? NSRegularExpression(pattern: "(?<!!)\\[([^\\]\\n]+)\\]\\(([^)\\n]+)\\)") {
            for m in linkRe.matches(in: scan, range: full) {
                if fenceRanges.contains(where: { NSIntersectionRange($0, m.range).length > 0 }) { continue }
                let t = m.range(at: 1)
                storage.addAttributes([.foregroundColor: accent, .underlineStyle: NSUnderlineStyle.single.rawValue], range: t)
                if !onCaretLine(m.range) {
                    hide(NSRange(location: m.range.location, length: 1))
                    let tail = t.location + t.length
                    hide(NSRange(location: tail, length: m.range.location + m.range.length - tail))
                }
            }
        }
        if let escRe = escRe {
            for m in escRe.matches(in: storage.string, range: full) {
                if fenceRanges.contains(where: { NSIntersectionRange($0, m.range).length > 0 }) { continue }
                if !onCaretLine(m.range) { hide(NSRange(location: m.range.location, length: 1)) }
            }
        }
        storage.endEditing()
    }
}


/// Editor text colour: dark ink on light paper, warm off-white on dark paper.
let editorInk = NSColor(name: nil) { a in
    a.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
        ? NSColor(srgbRed: 0xE6 / 255, green: 0xE2 / 255, blue: 0xDA / 255, alpha: 1)
        : NSColor(srgbRed: 0x1C / 255, green: 0x24 / 255, blue: 0x30 / 255, alpha: 1)
}

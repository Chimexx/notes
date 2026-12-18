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

struct MarkdownEditor: NSViewRepresentable {
    @Binding var text: String
    var actions: EditorActions

    private static let ink = NSColor(srgbRed: 0x1C / 255, green: 0x24 / 255, blue: 0x30 / 255, alpha: 1)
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
        storage.beginEditing()
        storage.setAttributes([.font: base, .foregroundColor: ink, .paragraphStyle: lineStyle], range: full)

        ns.enumerateSubstrings(in: full, options: .byLines) { sub, r, _, _ in
            guard let line = sub else { return }
            let l = line as NSString
            if let m = line.range(of: "^#{1,3}\\s", options: .regularExpression) {
                let level = line.distance(from: m.lowerBound, to: line.firstIndex(of: " ") ?? m.upperBound)
                let size: CGFloat = level == 1 ? 26 : (level == 2 ? 22 : 19)
                storage.addAttribute(.font, value: NSFont.systemFont(ofSize: size, weight: .bold), range: r)
                storage.addAttribute(.foregroundColor, value: dim, range: NSRange(location: r.location, length: min(level + 1, r.length)))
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

        func apply(_ pattern: String, _ attrs: [NSAttributedString.Key: Any]) {
            guard let re = try? NSRegularExpression(pattern: pattern) else { return }
            for m in re.matches(in: storage.string, range: full) { storage.addAttributes(attrs, range: m.range) }
        }
        apply("\\*\\*[^*\\n]+\\*\\*", [.font: NSFont.systemFont(ofSize: 16, weight: .bold)])
        apply("(?<![*\\w])\\*(?![\\s*])[^*\\n]+(?<![\\s*])\\*(?![*\\w])",
              [.font: NSFontManager.shared.convert(base, toHaveTrait: .italicFontMask)])
        apply("`[^`\\n]+`", [.font: NSFont.monospacedSystemFont(ofSize: 15, weight: .regular),
                              .backgroundColor: ink.withAlphaComponent(0.08)])
        storage.endEditing()
    }
}

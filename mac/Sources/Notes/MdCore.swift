import Foundation

// The writing engine behind the editor (the same rules as the phone's MdCore.kt), kept free of AppKit.
// Notes stay plain Markdown. Block markers ("# ", "- [ ] ", "- ", "1. ", "> ") are hidden on screen and drawn as
// real checkboxes, bullets, numbers and quote bars; these functions keep those markers whole while editing.
// All offsets are UTF-16, like NSString and NSTextView.

extension String {
    var n: Int { (self as NSString).length }
    func sub(_ a: Int, _ b: Int) -> String { (self as NSString).substring(with: NSRange(location: a, length: max(0, b - a))) }
    func u(_ i: Int) -> unichar { (self as NSString).character(at: i) }
    func starts(_ p: String, at i: Int) -> Bool {
        guard i >= 0, i + p.n <= n else { return false }
        return sub(i, i + p.n) == p
    }
}

private func rx(_ p: String) -> NSRegularExpression { try! NSRegularExpression(pattern: p) }
extension NSRegularExpression {
    func first(_ s: String) -> NSTextCheckingResult? { firstMatch(in: s, range: NSRange(location: 0, length: s.n)) }
    func all(_ s: String) -> [NSTextCheckingResult] { matches(in: s, range: NSRange(location: 0, length: s.n)) }
    func whole(_ s: String) -> Bool {
        guard let m = first(s) else { return false }
        return m.range.location == 0 && m.range.length == s.n
    }
}
private func group(_ s: String, _ m: NSTextCheckingResult, _ i: Int) -> String {
    let r = m.range(at: i)
    return r.location == NSNotFound ? "" : (s as NSString).substring(with: r)
}

/// Text plus a selection [a, b) (a == b is a caret).
struct Ed: Equatable {
    var text: String
    var a: Int
    var b: Int
    init(_ text: String, _ a: Int, _ b: Int? = nil) { self.text = text; self.a = a; self.b = b ?? a }
    var lo: Int { min(a, b) }
    var hi: Int { max(a, b) }
    var caret: Bool { a == b }
}

enum Block { case para, h1, h2, h3, check, bullet, number, quote, rule, fence, code }

/// One line of the note. `end` excludes the line break. `markerEnd` is where the line's own text starts.
struct MdLine {
    var start: Int
    var end: Int
    var kind: Block
    var indent = ""
    var markerEnd: Int
    var checked = false
    /// The number written in a numbered line, or the language after an opening fence.
    var label = ""
    /// For fence lines: true when this fence opens a block.
    var opens = false

    init(_ start: Int, _ end: Int, _ kind: Block, indent: String = "", markerEnd: Int? = nil, checked: Bool = false, label: String = "", opens: Bool = false) {
        self.start = start; self.end = end; self.kind = kind; self.indent = indent
        self.markerEnd = markerEnd ?? start; self.checked = checked; self.label = label; self.opens = opens
    }
    var level: Int { min(indent.reduce(0) { $0 + ($1 == "\t" ? 4 : 1) } / 2, 6) }
    var isList: Bool { kind == .check || kind == .bullet || kind == .number }
    /// Lines whose marker is replaced by something drawn.
    var drawnMarker: Bool { kind == .h1 || kind == .h2 || kind == .h3 || isList || kind == .quote }
    var inCode: Bool { kind == .code || kind == .fence }
}

private let reCheck = rx("^([ \\t]*)[-*+] \\[([ xX])\\](?: |$)")
private let reBullet = rx("^([ \\t]*)[-*+] ")
private let reNumber = rx("^([ \\t]*)(\\d{1,9})[.)] ")
private let reHead = rx("^(#{1,3}) ")
private let reQuote = rx("^> ?")
private let reFence = rx("^[ \\t]*(```|~~~)(.*)$")
private let reRule = rx("^[ \\t]*(?:(?:-[ \\t]*){3,}|(?:\\*[ \\t]*){3,}|(?:_[ \\t]*){3,})$")

func parseMd(_ text: String) -> [MdLine] {
    var out: [MdLine] = []
    var pos = 0
    var fence = false
    for line in text.components(separatedBy: "\n") {
        let s = pos, e = pos + line.n
        if let f = reFence.first(line), !fence || group(line, f, 2).trimmingCharacters(in: .whitespaces).isEmpty {
            fence.toggle()
            out.append(MdLine(s, e, .fence, markerEnd: e, label: fence ? group(line, f, 2).trimmingCharacters(in: .whitespaces) : "", opens: fence))
        } else if fence {
            out.append(MdLine(s, e, .code))
        } else if reRule.whole(line) {
            out.append(MdLine(s, e, .rule, markerEnd: e))
        } else {
            out.append(lineKind(line, s, e))
        }
        pos = e + 1
    }
    return out
}

private func lineKind(_ line: String, _ s: Int, _ e: Int) -> MdLine {
    if let m = reHead.first(line) {
        let k: Block = m.range(at: 1).length == 1 ? .h1 : (m.range(at: 1).length == 2 ? .h2 : .h3)
        return MdLine(s, e, k, markerEnd: s + m.range.length)
    }
    if let m = reCheck.first(line) {
        return MdLine(s, e, .check, indent: group(line, m, 1), markerEnd: s + m.range.length, checked: group(line, m, 2) != " ")
    }
    if let m = reBullet.first(line) { return MdLine(s, e, .bullet, indent: group(line, m, 1), markerEnd: s + m.range.length) }
    if let m = reNumber.first(line) { return MdLine(s, e, .number, indent: group(line, m, 1), markerEnd: s + m.range.length, label: group(line, m, 2)) }
    if let m = reQuote.first(line) { return MdLine(s, e, .quote, markerEnd: s + m.range.length) }
    return MdLine(s, e, .para)
}

/// The numbers shown for numbered lines: consecutive items at the same depth count up from the first one's number.
func listNumbers(_ lines: [MdLine]) -> [Int: Int] {
    var out: [Int: Int] = [:]
    var counters: [Int: Int] = [:]
    for l in lines {
        if l.kind == .number {
            let n = counters[l.level].map { $0 + 1 } ?? (Int(l.label) ?? 1)
            counters[l.level] = n
            for k in counters.keys where k > l.level { counters[k] = nil }
            out[l.start] = n
        } else if l.isList {
            for k in counters.keys where k >= l.level { counters[k] = nil }
        } else if l.end > l.start || l.kind != .para {
            counters.removeAll()
        }
    }
    return out
}

func lineAt(_ lines: [MdLine], _ offset: Int) -> MdLine {
    lines.first { offset >= $0.start && offset <= $0.end } ?? lines[lines.count - 1]
}

/// Lines touched by the selection. A selection ending exactly at a line start does not take that line.
func linesIn(_ lines: [MdLine], _ e: Ed) -> [MdLine] {
    if e.caret { return [lineAt(lines, e.a)] }
    return lines.filter { $0.start < e.hi && ($0.end > e.lo || $0.start >= e.lo) }
}

// MARK: - edits

/// Replaces [start, end) with text. A caret sitting exactly where a sticky insertion goes stays in front of it.
private struct Change { var start: Int; var end: Int; var text: String; var sticky = false }

private func apply(_ e: Ed, _ changes: [Change]) -> Ed {
    let sorted = changes.sorted { $0.start < $1.start }
    let ns = e.text as NSString
    var out = ""
    var last = 0
    for c in sorted {
        out += ns.substring(with: NSRange(location: last, length: c.start - last))
        out += c.text
        last = c.end
    }
    out += ns.substring(from: last)
    func map(_ o: Int) -> Int {
        var d = 0
        for c in sorted {
            if o > c.end || (o == c.end && !(c.sticky && c.start == c.end)) { d += c.text.n - (c.end - c.start) }
            else if o > c.start { return c.start + c.text.n + d }
        }
        return o + d
    }
    return Ed(out, map(e.a), map(e.b))
}

private func markerFor(_ kind: Block, _ indent: String, _ n: Int, checked: Bool = false) -> String {
    switch kind {
    case .h1: return "# "
    case .h2: return "## "
    case .h3: return "### "
    case .check: return indent + (checked ? "- [x] " : "- [ ] ")
    case .bullet: return indent + "- "
    case .number: return indent + "\(n). "
    case .quote: return "> "
    default: return ""
    }
}

/// Turns the selected lines into `kind`; if they all are that already, back into plain text. Code is left alone.
func setBlock(_ e: Ed, _ kind: Block) -> Ed {
    let lines = parseMd(e.text)
    let picked = linesIn(lines, e).filter { !$0.inCode && $0.kind != .rule }
    guard let firstPicked = picked.first else { return e }
    let target: Block = picked.allSatisfy { $0.kind == kind } ? .para : kind
    var n = 1
    if target == .number, let above = lines.last(where: { $0.end < firstPicked.start }),
       above.kind == .number, above.indent == firstPicked.indent {
        n = (listNumbers(lines)[above.start] ?? 0) + 1
    }
    var changes: [Change] = []
    for l in picked {
        let keep = l.isList ? l.indent : ""
        let m = markerFor(target, keep, n, checked: target == .check && l.kind == .check && l.checked)
        if target == .number { n += 1 }
        changes.append(Change(start: l.start, end: l.markerEnd, text: m))
    }
    return apply(e, changes)
}

/// Ticks or unticks the checklist line that starts at `lineStart`.
func toggleCheck(_ e: Ed, _ lineStart: Int) -> Ed {
    guard let l = parseMd(e.text).first(where: { $0.start == lineStart && $0.kind == .check }) else { return e }
    let ns = e.text as NSString
    let open = ns.range(of: "[", range: NSRange(location: l.start, length: l.end - l.start)).location
    guard open != NSNotFound, open + 1 < l.end else { return e }
    let out = ns.replacingCharacters(in: NSRange(location: open + 1, length: 1), with: l.checked ? " " : "x")
    return Ed(out, e.a, e.b)
}

/// Moves list lines one level in or out.
func shiftIndent(_ e: Ed, inward: Bool) -> Ed {
    let picked = linesIn(parseMd(e.text), e).filter { $0.isList }
    if picked.isEmpty { return e }
    let changes: [Change] = picked.compactMap { l in
        if inward { return Change(start: l.start, end: l.start, text: "  ") }
        if l.indent.hasPrefix("\t") { return Change(start: l.start, end: l.start + 1, text: "") }
        if l.indent.hasPrefix("  ") { return Change(start: l.start, end: l.start + 2, text: "") }
        if l.indent.hasPrefix(" ") { return Change(start: l.start, end: l.start + 1, text: "") }
        return nil
    }
    return apply(e, changes)
}

// MARK: - inline styles

enum Inline: CaseIterable {
    case bold, italic, underline, strike, highlight, code
    var open: String {
        switch self { case .bold: return "**"; case .italic: return "*"; case .underline: return "<u>"; case .strike: return "~~"; case .highlight: return "=="; case .code: return "`" }
    }
    var close: String { self == .underline ? "</u>" : open }
    var re: NSRegularExpression {
        switch self {
        case .bold: return reBold
        case .italic: return reItalic
        case .underline: return reUnderline
        case .strike: return reStrike
        case .highlight: return reHighlight
        case .code: return reCode
        }
    }
}
private let reBold = rx("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*")
private let reItalic = rx("(?<![*\\w])\\*(?=[^\\s*])(.+?)(?<=[^\\s*])\\*(?![*\\w])")
private let reUnderline = rx("<u>(.+?)</u>")
private let reStrike = rx("~~(?=\\S)(.+?)(?<=\\S)~~")
private let reHighlight = rx("==(?=\\S)(.+?)(?<=\\S)==")
private let reCode = rx("`([^`\\n]+)`")
let linkRe = rx("(?<!!)\\[([^\\]\\n]+)\\]\\(([^)\\s]+)\\)")
private let escRe = rx("\\\\([\\\\`*_{}\\[\\]()#+\\-.!|<>~=])")

/// A line's text with escaped characters and inline code blanked out, so other styles do not match inside them.
func scanText(_ line: String, for style: Inline? = nil) -> String {
    var s = escRe.stringByReplacingMatches(in: line, range: NSRange(location: 0, length: line.n), withTemplate: "  ")
    if style != .code {
        let m = NSMutableString(string: s)
        for r in reCode.all(s).reversed() {
            m.replaceCharacters(in: r.range, with: String(repeating: " ", count: r.range.length))
        }
        s = m as String
    }
    return s
}

/// Spans of `style` on the line, as [start, end) offsets in the whole text.
func spansOn(_ text: String, _ l: MdLine, _ style: Inline) -> [NSRange] {
    if l.inCode || l.kind == .rule || l.markerEnd >= l.end { return [] }
    let body = text.sub(l.markerEnd, l.end)
    return style.re.all(scanText(body, for: style)).map { NSRange(location: l.markerEnd + $0.range.location, length: $0.range.length) }
}

/// The selected text on each line, trimmed of spaces and skipping hidden markers and code.
private func segments(_ e: Ed, _ lines: [MdLine]) -> [NSRange] {
    linesIn(lines, e).filter { !$0.inCode && $0.kind != .rule }.compactMap { l in
        var s = max(e.lo, l.markerEnd)
        var t = min(e.hi, l.end)
        while s < t && isSpace(e.text.u(s)) { s += 1 }
        while t > s && isSpace(e.text.u(t - 1)) { t -= 1 }
        return s < t ? NSRange(location: s, length: t - s) : nil
    }
}

private func isSpace(_ c: unichar) -> Bool { c == 32 || c == 9 || c == 10 || c == 13 }
private func isWordChar(_ c: unichar) -> Bool {
    if c == 95 || c == 39 || c == 45 { return true }   // _ ' -
    guard let u = Unicode.Scalar(c) else { return false }
    return CharacterSet.alphanumerics.contains(u)
}

/// Which inline styles cover the caret, or every non-blank part of the selection.
func activeInline(_ e: Ed) -> Set<Inline> {
    let lines = parseMd(e.text)
    var out = Set<Inline>()
    for st in Inline.allCases {
        if e.caret {
            let l = lineAt(lines, e.a)
            if spansOn(e.text, l, st).contains(where: { e.a > $0.location && e.a < $0.location + $0.length }) { out.insert(st) }
        } else {
            let segs = segments(e, lines)
            if !segs.isEmpty && segs.allSatisfy({ r in
                spansOn(e.text, lineAt(lines, r.location), st).contains { sp in
                    r.location >= sp.location + st.open.n && r.location + r.length <= sp.location + sp.length - st.close.n
                }
            }) { out.insert(st) }
        }
    }
    return out
}

/// Bold, italic and the rest. With a selection: wraps each selected line part, or unwraps when all are wrapped.
/// With a caret: unwraps the span around it, or styles the word under it, or starts an empty styled run.
func toggleInline(_ e: Ed, _ st: Inline) -> Ed {
    let lines = parseMd(e.text)
    let t = e.text
    if e.caret {
        let l = lineAt(lines, e.a)
        if l.inCode || l.kind == .rule { return e }
        if let sp = spansOn(t, l, st).first(where: { e.a >= $0.location && e.a <= $0.location + $0.length }) {
            let z = sp.location + sp.length
            return apply(e, [Change(start: sp.location, end: sp.location + st.open.n, text: ""), Change(start: z - st.close.n, end: z, text: "")])
        }
        var s = e.a, z = e.a
        while s > l.markerEnd && isWordChar(t.u(s - 1)) { s -= 1 }
        while z < l.end && isWordChar(t.u(z)) { z += 1 }
        if s < z { return apply(e, [Change(start: s, end: s, text: st.open), Change(start: z, end: z, text: st.close, sticky: true)]) }
        let out = t.sub(0, e.a) + st.open + st.close + t.sub(e.a, t.n)
        return Ed(out, e.a + st.open.n)
    }
    let segs = segments(e, lines)
    if segs.isEmpty { return e }
    func outside(_ r: NSRange) -> Bool {
        let z = r.location + r.length
        guard t.starts(st.open, at: r.location - st.open.n), t.starts(st.close, at: z) else { return false }
        if st == .italic && ((r.location >= 2 && t.u(r.location - 2) == 42) || (z + 1 < t.n && t.u(z + 1) == 42)) { return false }
        return true
    }
    func inside(_ r: NSRange) -> Bool {
        r.length >= st.open.n + st.close.n + 1 && t.starts(st.open, at: r.location) && t.starts(st.close, at: r.location + r.length - st.close.n)
    }
    let allWrapped = segs.allSatisfy { outside($0) || inside($0) }
    var changes: [Change] = []
    for r in segs {
        let z = r.location + r.length
        if allWrapped {
            if outside(r) {
                changes.append(Change(start: r.location - st.open.n, end: r.location, text: ""))
                changes.append(Change(start: z, end: z + st.close.n, text: ""))
            } else {
                changes.append(Change(start: r.location, end: r.location + st.open.n, text: ""))
                changes.append(Change(start: z - st.close.n, end: z, text: ""))
            }
        } else {
            changes.append(Change(start: r.location, end: r.location, text: st.open))
            changes.append(Change(start: z, end: z, text: st.close, sticky: true))
        }
    }
    let lastSeg = segs[segs.count - 1]
    return apply(Ed(t, segs[0].location, lastSeg.location + lastSeg.length), changes)
}

// MARK: - code

/// Fenced block around the selected lines, or the fences removed when the caret is in a block.
func toggleCodeBlock(_ e: Ed) -> Ed {
    let lines = parseMd(e.text)
    let here = lineAt(lines, e.lo)
    if here.inCode {
        guard let i = lines.firstIndex(where: { $0.start == here.start }),
              let oi = (0...i).reversed().first(where: { lines[$0].kind == .fence && lines[$0].opens }) else { return e }
        let open = lines[oi]
        var changes = [Change(start: open.start, end: min(open.end + 1, e.text.n), text: "")]
        if let close = lines[(oi + 1)...].first(where: { $0.kind == .fence && !$0.opens }) {
            let s = min(max(close.start - 1, open.end + 1), close.start)
            changes.append(Change(start: s, end: close.end, text: ""))
        }
        return apply(e, changes)
    }
    let picked = linesIn(lines, e)
    let first = picked[0], last = picked[picked.count - 1]
    // A block at the very end gets a line after it, so writing can carry on below the card.
    let tail = last.end == e.text.n ? "\n" : ""
    if picked.count == 1 && first.start == first.end {
        let out = e.text.sub(0, first.start) + "```\n\n```" + tail + e.text.sub(first.end, e.text.n)
        return Ed(out, first.start + 4)
    }
    return apply(e, [Change(start: first.start, end: first.start, text: "```\n"), Change(start: last.end, end: last.end, text: "\n```" + tail, sticky: true)])
}

/// The code button: inline code for a word or a one-line selection, a block for empty lines and longer picks.
func toggleCode(_ e: Ed) -> Ed {
    let lines = parseMd(e.text)
    let here = lineAt(lines, e.lo)
    if here.inCode { return toggleCodeBlock(e) }
    let multi = linesIn(lines, e).count > 1
    let blank = e.text.sub(here.markerEnd, here.end).trimmingCharacters(in: .whitespaces).isEmpty
    return (multi || (e.caret && blank && here.kind == .para)) ? toggleCodeBlock(e) : toggleInline(e, .code)
}

/// A divider line under the current line, with the caret on a fresh line after it.
func insertDivider(_ e: Ed) -> Ed {
    let l = lineAt(parseMd(e.text), e.hi)
    let t = e.text
    if l.start == l.end {
        return Ed(t.sub(0, l.start) + "---\n" + t.sub(l.end, t.n), l.start + 4)
    }
    return Ed(t.sub(0, l.end) + "\n---\n" + t.sub(l.end, t.n), l.end + 5)
}

// MARK: - typing

/// Keeps the caret out of hidden markers.
func snapCaret(_ e: Ed, from: Int = -1) -> Ed {
    guard e.caret else { return e }
    let l = lineAt(parseMd(e.text), e.a)
    guard l.drawnMarker && e.a < l.markerEnd else { return e }
    // Moving left from the start of the text goes on to the end of the line above.
    if from == l.markerEnd && l.start > 0 { return Ed(e.text, l.start - 1) }
    return Ed(e.text, l.markerEnd)
}

/// Cleans up what was typed, given the text before (`old`) and after (`new`): backspace into a hidden marker
/// removes the whole marker (or one level of indent), Enter continues lists and quotes or ends them on an empty
/// item, Enter at the start of an item opens an empty item above, Enter in code keeps the indent, and "[] " at
/// the start of a line becomes a checkbox.
func mdInput(_ old: Ed, _ new: Ed) -> Ed {
    if new.text == old.text { return snapCaret(new, from: old.caret ? old.a : -1) }
    let ot = old.text
    let nt = new.text
    if new.caret && nt.n == ot.n - 1 {
        let d = new.a
        if d >= 0 && d < ot.n && (ot.sub(0, d) + ot.sub(d + 1, ot.n)) == nt {
            let l = lineAt(parseMd(ot), d)
            if l.drawnMarker && d >= l.start && d < l.markerEnd {
                if l.isList && !l.indent.isEmpty { return shiftIndent(Ed(ot, l.markerEnd), inward: false) }
                return Ed(ot.sub(0, l.start) + ot.sub(l.markerEnd, ot.n), l.start)
            }
        }
    }
    if new.caret && nt.n == ot.n + 1 && new.a >= 1 {
        let p = new.a - 1
        let typed = nt.sub(p, p + 1)
        if ot.sub(0, p) + typed + ot.sub(p, ot.n) == nt {
            if typed == "\n" { return enter(old, p) ?? new }
            // Text typed on a fence line goes onto its own line, outside the card.
            let f = lineAt(parseMd(ot), p)
            if f.kind == .fence && !f.opens && p == f.end {
                return Ed(ot.sub(0, p) + "\n" + typed + ot.sub(p, ot.n), p + 1 + typed.n)
            }
            if f.kind == .fence && f.opens && p == f.start {
                return Ed(ot.sub(0, p) + typed + "\n" + ot.sub(p, ot.n), p + typed.n)
            }
            if typed == " " {
                let ls = (nt as NSString).range(of: "\n", options: .backwards, range: NSRange(location: 0, length: p)).location
                let lineStart = ls == NSNotFound ? 0 : ls + 1
                let head = nt.sub(lineStart, p + 1)
                if head == "[] " || head == "[ ] " {
                    return Ed(nt.sub(0, lineStart) + "- [ ] " + nt.sub(p + 1, nt.n), lineStart + 6)
                }
            }
        }
    }
    return new
}

/// Enter typed at `p` in `old`. nil means a plain line break is right.
private func enter(_ old: Ed, _ p: Int) -> Ed? {
    let t = old.text
    let lines = parseMd(t)
    let l = lineAt(lines, p)
    let content = t.sub(min(l.markerEnd, l.end), l.end)
    if l.isList || l.kind == .quote {
        if p < l.markerEnd { return nil }
        let n = listNumbers(lines)[l.start] ?? 1
        if content.trimmingCharacters(in: .whitespaces).isEmpty {
            if l.isList && !l.indent.isEmpty { return shiftIndent(Ed(t, l.markerEnd), inward: false) }
            return Ed(t.sub(0, l.start) + t.sub(l.end, t.n), l.start)
        }
        if p == l.markerEnd {
            let m = markerFor(l.kind, l.indent, n)
            return Ed(t.sub(0, l.start) + m + "\n" + t.sub(l.start, t.n), p + m.n + 1)
        }
        let next = markerFor(l.kind, l.indent, n + 1)
        return Ed(t.sub(0, p) + "\n" + next + t.sub(p, t.n), p + 1 + next.n)
    }
    if l.kind == .h1 || l.kind == .h2 || l.kind == .h3 {
        if p <= l.markerEnd && !content.isEmpty { return Ed(t.sub(0, l.start) + "\n" + t.sub(l.start, t.n), p + 1) }
        return nil
    }
    if l.kind == .code && content.trimmingCharacters(in: .whitespaces).isEmpty && p == l.end {
        // Enter on an empty last line leaves the block: the line goes and the caret moves below the card.
        guard let i = lines.firstIndex(where: { $0.start == l.start }), i + 1 < lines.count,
              lines[i + 1].kind == .fence, !lines[i + 1].opens else { return nil }
        let next = lines[i + 1]
        let cut = t.sub(0, l.start) + t.sub(l.end + 1, t.n)
        let fenceEnd = next.end - (l.end + 1 - l.start)
        return fenceEnd >= cut.n ? Ed(cut + "\n", cut.n + 1) : Ed(cut, fenceEnd + 1)
    }
    if l.kind == .code {
        let line = t.sub(l.start, l.end)
        let ws = String(line.prefix { $0 == " " || $0 == "\t" })
        if ws.isEmpty { return nil }
        return Ed(t.sub(0, p) + "\n" + ws + t.sub(p, t.n), p + 1 + ws.n)
    }
    return nil
}

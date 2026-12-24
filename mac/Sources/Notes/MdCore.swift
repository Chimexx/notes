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

enum Block { case para, h1, h2, h3, check, bullet, number, quote, rule, fence, code, table }

/// One line of the note. `end` excludes the line break. `markerEnd` is where the line's own text starts.
struct MdLine {
    var start: Int
    var end: Int
    var kind: Block
    var indent = ""
    var markerEnd: Int
    var checked = false
    /// The number in a numbered line, the language after an opening fence, or "head", "sep" or "row" in a table.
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
private let reHead = rx("^(#{1,6}) ")
private let reQuote = rx("^(?:> ?)+")
private let reFence = rx("^[ \\t]*(```|~~~)(.*)$")
private let reRule = rx("^[ \\t]*(?:(?:-[ \\t]*){3,}|(?:\\*[ \\t]*){3,}|(?:_[ \\t]*){3,})$")

private let reTableSep = rx("^[ \\t]*\\|?[ \\t]*:?-+:?[ \\t]*(?:\\|[ \\t]*:?-+:?[ \\t]*)*\\|?[ \\t]*$")

/// A table is a line with pipes, a line of dashes and pipes under it, and every line with pipes that follows.
private func markTables(_ text: String, _ lines: inout [MdLine]) {
    func piped(_ l: MdLine) -> Bool { l.kind == .para && text.sub(l.start, l.end).contains("|") }
    var i = 1
    while i < lines.count {
        if piped(lines[i]) && piped(lines[i - 1]) && reTableSep.whole(text.sub(lines[i].start, lines[i].end)) {
            lines[i - 1].kind = .table; lines[i - 1].label = "head"
            lines[i].kind = .table; lines[i].label = "sep"
            i += 1
            while i < lines.count && piped(lines[i]) { lines[i].kind = .table; lines[i].label = "row"; i += 1 }
        } else { i += 1 }
    }
}

private let coreLock = NSLock()
private var lastText = ""
private var lastLines: [MdLine] = []
private var spanCache: [String: [Span]] = [:]

/// The note's lines. One keystroke asks for these many times over, so the latest answer is kept.
func parseMd(_ text: String) -> [MdLine] {
    coreLock.lock()
    if !lastText.isEmpty && text == lastText { defer { coreLock.unlock() }; return lastLines }
    coreLock.unlock()
    let out = readLines(text)
    if text.utf8.count > 200 { coreLock.lock(); lastText = text; lastLines = out; coreLock.unlock() }
    return out
}

private func readLines(_ text: String) -> [MdLine] {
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
    if text.contains("|") { markTables(text, &out) }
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
private let linkRe = rx(#"(!?)\[([^\]\n]*)\]\((<[^>\n]+>|(?:[^()\s]|\([^()\s]*\))+)(?:[ \t]+"[^"\n]*")?\)"#)
private let autoRe = rx(#"(?i)<((?:https?://|mailto:)[^>\s]+)>"#)
private let bareRe = rx(#"(?i)(?<![\w/@.])(?:https?://|www\.)(?:[^\s<>()\[\]"`]|\([^\s<>()]*\))+"#)
private let schemeRe = rx(#"(?i)^https?://(?:www\.)?(?=\S)"#)
private let webRe = rx(#"(?i)^https?://.+"#)
private let openRe = rx(#"(?i)^(https?://|mailto:|tel:).+"#)
private let escRe = rx(#"\\([\\`*_{}\[\]()#+\-.!|<>~=])"#)
private let bothRe = rx(#"(?<![*\\])\*\*\*(?=[^\s*])(.+?)(?<=[^\s*])\*\*\*(?!\*)"#)
/// Other ways of writing bold and italic, found in imported notes. They are shown, but never typed by the app.
private let altBoldRe = rx(#"(?<![\w_])__(?=[^\s_])(.+?)(?<=[^\s_])__(?![\w_])"#)
private let altItalicRe = rx(#"(?<![\w_])_(?=[^\s_])(.+?)(?<=[^\s_])_(?![\w_])"#)

/// Stands in for text that styles must not look inside. Neither a space nor a letter, so marks around it still match.
private let fill = "\u{FFFC}"
private func fills(_ n: Int) -> String { String(repeating: fill, count: n) }

/// Something on a line that is drawn without its marks: a style, a link or an escaped character.
/// [start, textStart) and [textEnd, end) are the marks; what is between them stays on screen.
struct Span {
    var start: Int, textStart: Int, textEnd: Int, end: Int
    var style: Inline? = nil
    var url: String? = nil
    var image = false
}

private func blank(_ s: String, _ re: NSRegularExpression) -> String {
    let m = NSMutableString(string: s)
    for r in re.all(s) { m.replaceCharacters(in: r.range, with: fills(r.range.length)) }
    return m as String
}
private func hideEscapesAndCode(_ line: String) -> String { blank(blank(line, escRe), reCode) }
private func schemeLen(_ s: String) -> Int { schemeRe.first(s)?.range.length ?? 0 }
private func isWeb(_ u: String) -> Bool { webRe.first(u) != nil }

/// The links in `line`: [text](url), ![alt](url), <url> and plain web addresses. `s` is the line with code blanked.
private func linksIn(_ line: String, _ s: String) -> [Span] {
    var out: [Span] = []
    func free(_ a: Int, _ z: Int) -> Bool { !out.contains { a < $0.end && z > $0.start } }
    for m in linkRe.all(s) {
        let label = m.range(at: 2)
        if label.length == 0 { continue }
        let d = m.range(at: 3)
        var url = line.sub(d.location, d.location + d.length)
        if url.hasPrefix("<") && url.hasSuffix(">") { url = String(url.dropFirst().dropLast()) }
        url = escRe.stringByReplacingMatches(in: url, range: NSRange(location: 0, length: url.n), withTemplate: "$1")
        let z = label.location + label.length
        out.append(Span(start: m.range.location, textStart: label.location + schemeLen(line.sub(label.location, z)), textEnd: z,
                        end: m.range.location + m.range.length, url: url, image: group(s, m, 1) == "!"))
    }
    for m in autoRe.all(s) {
        let a = m.range.location, z = a + m.range.length
        if free(a, z) {
            let u = line.sub(a + 1, z - 1)
            out.append(Span(start: a, textStart: a + 1 + schemeLen(u), textEnd: z - 1, end: z, url: u))
        }
    }
    for m in bareRe.all(s) {
        let a = m.range.location
        var u = s.sub(a, a + m.range.length)
        while let c = u.last, ".,;:!?'*~|".contains(c) { u.removeLast() }
        if a >= 2 && s.sub(a - 2, a) == "==" && u.hasSuffix("==") { u.removeLast(2) }
        if a >= 1 && s.sub(a - 1, a) == "_" { while u.hasSuffix("_") { u.removeLast() } }
        let z = a + u.n
        let rest = u.replacingOccurrences(of: "(?i)^(https?://)?(www\\.)?", with: "", options: .regularExpression)
        if rest.isEmpty || u.contains(fill) || !free(a, z) { continue }
        out.append(Span(start: a, textStart: a + schemeLen(u), textEnd: z, end: z, url: u.lowercased().hasPrefix("www.") ? "https://" + u : u))
    }
    return out.sorted { $0.start < $1.start }
}

/// A line's text with escapes, inline code and web addresses blanked out, so styles do not match inside them.
func scanText(_ line: String, for style: Inline? = nil) -> String {
    if style == .code { return blank(line, escRe) }
    let s = hideEscapesAndCode(line)
    let m = NSMutableString(string: s)
    for l in linksIn(line, s) {
        let from = l.textEnd == l.end ? l.start : l.textEnd
        m.replaceCharacters(in: NSRange(location: from, length: l.end - from), with: fills(l.end - from))
    }
    return m as String
}

/// Everything on the line that is drawn without its marks, as offsets in the whole text.
func inlineSpans(_ text: String, _ l: MdLine) -> [Span] {
    if l.inCode || l.kind == .rule || l.markerEnd >= l.end || (l.kind == .table && l.label == "sep") { return [] }
    let body = text.sub(l.markerEnd, l.end)
    let o = l.markerEnd
    // Lines that did not change are not read again, which keeps typing quick in long notes.
    coreLock.lock()
    let had = spanCache[body]
    coreLock.unlock()
    let found = had ?? readSpans(body)
    if had == nil {
        coreLock.lock()
        if spanCache.count > 3000 { spanCache.removeAll() }
        spanCache[body] = found
        coreLock.unlock()
    }
    if o == 0 { return found }
    return found.map { Span(start: o + $0.start, textStart: o + $0.textStart, textEnd: o + $0.textEnd, end: o + $0.end, style: $0.style, url: $0.url, image: $0.image) }
}

private func readSpans(_ body: String) -> [Span] {
    let o = 0
    var out: [Span] = []
    func add(_ r: NSRange, _ mark: Int, _ close: Int, _ st: Inline) {
        let a = o + r.location, z = a + r.length
        out.append(Span(start: a, textStart: a + mark, textEnd: z - close, end: z, style: st))
    }
    // ***Bold and italic*** first, so that bold does not take two of its three stars.
    let m = NSMutableString(string: scanText(body))
    for r in bothRe.all(m as String) {
        add(r.range, 3, 3, .bold); add(r.range, 3, 3, .italic)
        m.replaceCharacters(in: NSRange(location: r.range.location, length: 3), with: fills(3))
        m.replaceCharacters(in: NSRange(location: r.range.location + r.range.length - 3, length: 3), with: fills(3))
    }
    let s = m as String
    for st in Inline.allCases {
        for r in st.re.all(st == .code ? scanText(body, for: st) : s) { add(r.range, st.open.n, st.close.n, st) }
    }
    for r in altBoldRe.all(s) { add(r.range, 2, 2, .bold) }
    for r in altItalicRe.all(s) { add(r.range, 1, 1, .italic) }
    for k in linksIn(body, hideEscapesAndCode(body)) {
        out.append(Span(start: o + k.start, textStart: o + k.textStart, textEnd: o + k.textEnd, end: o + k.end, url: k.url, image: k.image))
    }
    // A backslash escape shows only its character. In code and in web addresses a backslash is just a backslash.
    let solid = out.filter { $0.style == .code || $0.url != nil }
    for r in escRe.all(body) {
        let a = o + r.range.location
        let inside = solid.contains { a >= $0.start && a < $0.end && !($0.url != nil && $0.textEnd < $0.end && a >= $0.textStart && a < $0.textEnd) }
        if !inside { out.append(Span(start: a, textStart: a + 1, textEnd: a + 2, end: a + 2)) }
    }
    return out
}

/// Only these open in another app when clicked.
func canOpen(_ url: String) -> Bool { openRe.first(url) != nil }

/// The link shown at `offset`, if there is one that can be opened.
func linkAt(_ text: String, _ lines: [MdLine], _ offset: Int) -> Span? {
    inlineSpans(text, lineAt(lines, offset)).first { s in
        guard let u = s.url else { return false }
        return canOpen(u) && offset >= s.textStart && offset < s.textEnd
    }
}

/// Web links that have a line to themselves. These get a preview card above the note, three at most.
func cardLinks(_ text: String) -> [String] {
    var out: [String] = []
    for l in parseMd(text) where l.kind != .table {
        guard let sp = inlineSpans(text, l).first(where: { $0.url != nil }), let u = sp.url, isWeb(u), !out.contains(u) else { continue }
        let around = text.sub(l.markerEnd, sp.start) + text.sub(sp.end, l.end)
        if around.trimmingCharacters(in: .whitespaces).isEmpty { out.append(u) }
        if out.count == 3 { break }
    }
    return out
}

// MARK: - pictures, files and link cards in the text

/// Attachments are written as links to the file beside the note in Drive, so other apps can follow them too.
private let attRe = rx("^att-([0-9a-f]{16,64})\\.([a-z0-9]{1,10})$")
func attBlob(_ url: String) -> String? { attRe.first(url).map { group(url, $0, 1) } }

/// A line that holds nothing but one picture, file or web link. It is drawn as a picture or a card.
struct Media { var line: MdLine; var url: String; var name: String; var blob: String? }

func mediaOn(_ text: String, _ l: MdLine) -> Media? {
    guard l.kind == .para, l.end - l.start >= 8 else { return nil }
    let links = inlineSpans(text, l).filter { $0.url != nil }
    guard links.count == 1, let sp = links.first, let u = sp.url else { return nil }
    guard (text.sub(l.start, sp.start) + text.sub(sp.end, l.end)).trimmingCharacters(in: .whitespaces).isEmpty else { return nil }
    let blob = attBlob(u)
    guard blob != nil || isWeb(u) else { return nil }
    return Media(line: l, url: u, name: text.sub(sp.textStart, sp.textEnd), blob: blob)
}

/// The attachments a note's text shows.
func blobsIn(_ text: String) -> Set<String> {
    guard text.contains("(att-") else { return [] }
    return Set(parseMd(text).flatMap { inlineSpans(text, $0) }.compactMap { $0.url.flatMap(attBlob) })
}

func mediaMark(_ name: String, _ file: String, _ image: Bool) -> String {
    let n = name.replacingOccurrences(of: "[", with: "(").replacingOccurrences(of: "]", with: ")").replacingOccurrences(of: "\n", with: " ")
    return (image ? "![" : "[") + (n.trimmingCharacters(in: .whitespaces).isEmpty ? "File" : n) + "](" + file + ")"
}

/// Puts `mark` on a line of its own at the caret, with the caret on the line after it.
func insertMedia(_ e: Ed, _ mark: String) -> Ed {
    let t = e.text
    let lines = parseMd(t)
    let l = lineAt(lines, e.hi)
    let empty = l.kind == .para && t.sub(l.start, l.end).trimmingCharacters(in: .whitespaces).isEmpty
    var at = l.end
    // Inside code it goes below the block, where it can be drawn.
    if l.inCode { at = (lines.first { $0.start >= l.start && $0.kind == .fence && !$0.opens } ?? lines[lines.count - 1]).end }
    let head = empty ? t.sub(0, l.start) : t.sub(0, at) + "\n"
    let tail = t.sub(empty ? l.end : at, t.n)
    return Ed(head + mark + (tail.hasPrefix("\n") ? tail : "\n" + tail), head.n + mark.n + 1)
}

/// Takes every line showing `blob` out of the text.
func removeMedia(_ text: String, _ blob: String) -> String {
    guard let l = parseMd(text).first(where: { mediaOn(text, $0)?.blob == blob }) else { return text }
    return removeMedia(text.sub(0, l.start) + text.sub(min(l.end + 1, text.n), text.n), blob)
}

/// "https://www.example.com/a/b" -> "example.com".
func hostOf(_ url: String) -> String {
    var h = url.replacingOccurrences(of: "(?i)^[a-z]+://", with: "", options: .regularExpression)
    h = String(h.prefix { !"/?#".contains($0) })
    if let at = h.firstIndex(of: "@") { h = String(h[h.index(after: at)...]) }
    h = h.lowercased()
    return h.hasPrefix("www.") ? String(h.dropFirst(4)) : h
}

/// The cells of a table line, as (offset of the cell's last character, how wide it looks without its marks).
private func cells(_ text: String, _ l: MdLine) -> [(Int, Int)] {
    var gone = Set<Int>()
    for s in inlineSpans(text, l) { gone.formUnion(s.start..<s.textStart); gone.formUnion(s.textEnd..<s.end) }
    let scan = hideEscapesAndCode(text.sub(l.start, l.end))
    var out: [(Int, Int)] = []
    var from = l.start
    for i in 0..<scan.n where scan.u(i) == 124 {
        let at = l.start + i
        out.append((at - 1, (from..<at).filter { !gone.contains($0) }.count))
        from = at + 1
    }
    if from < l.end { out.append((l.end - 1, (from..<l.end).filter { !gone.contains($0) }.count)) }
    return out
}

/// Extra room, in characters, to leave after certain offsets so that the columns of every table line up.
func tablePads(_ text: String, _ lines: [MdLine]) -> [Int: Int] {
    var out: [Int: Int] = [:]
    var i = 0
    while i < lines.count {
        if lines[i].kind != .table { i += 1; continue }
        var rows: [[(Int, Int)]] = []
        repeat {
            if lines[i].label != "sep" { rows.append(cells(text, lines[i])) }
            i += 1
        } while i < lines.count && lines[i].kind == .table && lines[i].label != "head"
        for c in 0..<(rows.map { $0.count }.max() ?? 0) {
            let w = rows.map { $0.count > c ? $0[c].1 : 0 }.max() ?? 0
            for r in rows where r.count > c && r[c].1 < w && r[c].0 >= 0 && text.u(r[c].0) != 10 { out[r[c].0, default: 0] += w - r[c].1 }
        }
    }
    return out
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
            if inlineSpans(e.text, l).contains(where: { $0.style == st && e.a > $0.start && e.a < $0.end }) { out.insert(st) }
        } else {
            let segs = segments(e, lines)
            if !segs.isEmpty && segs.allSatisfy({ r in
                inlineSpans(e.text, lineAt(lines, r.location)).contains { sp in
                    sp.style == st && r.location >= sp.textStart && r.location + r.length <= sp.textEnd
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
        if let sp = inlineSpans(t, l).first(where: { $0.style == st && e.a >= $0.start && e.a <= $0.end }) {
            // Taking one style off ***both*** leaves the other's stars.
            let both = t.starts("***", at: sp.start) && sp.textStart - sp.start == 3
            let n = both ? st.open.n : sp.textStart - sp.start
            let c = both ? st.close.n : sp.end - sp.textEnd
            return apply(e, [Change(start: sp.start, end: sp.start + n, text: ""), Change(start: sp.end - c, end: sp.end, text: "")])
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
        if st == .italic && r.location >= 2 && t.u(r.location - 2) == 42 && !(r.location >= 3 && t.u(r.location - 3) == 42) { return false }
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
    // A picture or file is one thing: the caret stands before it or after it.
    if e.a > l.start && e.a < l.end && mediaOn(e.text, l)?.blob != nil { return Ed(e.text, from == l.end ? l.start : l.end) }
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
            if d < l.end && mediaOn(ot, l)?.blob != nil { return Ed(ot.sub(0, l.start) + ot.sub(l.end, ot.n), l.start) }
            // Joining a line onto a picture would break it, so the caret only steps up to it.
            if d == l.end && ot.u(d) == 10 && d + 1 < ot.n && ot.u(d + 1) != 10 && mediaOn(ot, l)?.blob != nil { return Ed(ot, l.end) }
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
            if mediaOn(ot, f)?.blob != nil {
                return p == f.start ? Ed(ot.sub(0, p) + typed + "\n" + ot.sub(p, ot.n), p + typed.n)
                    : Ed(ot.sub(0, f.end) + "\n" + typed + ot.sub(f.end, ot.n), f.end + 1 + typed.n)
            }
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

/// Plain-text preview of a note for cards and search results: no markers, escapes, link targets or "https://www.".
func plainPreview(_ md: String) -> String {
    var out: [String] = []
    for l in parseMd(md) {
        if l.kind == .fence || l.kind == .rule || (l.kind == .table && l.label == "sep") { continue }
        if l.kind == .code { out.append(md.sub(l.start, l.end)); continue }
        if let m = mediaOn(md, l), m.blob != nil {
            if !md.starts("!", at: l.start) { out.append("\u{1F4CE} " + m.name) }
            continue
        }
        var lead = ""
        if l.kind == .check { lead = l.indent + (l.checked ? "\u{2611} " : "\u{2610} ") }
        if l.kind == .bullet { lead = l.indent + "\u{2022} " }
        if l.kind == .number { lead = l.indent + l.label + ". " }
        var gone = IndexSet()
        for s in inlineSpans(md, l) {
            if s.textStart > s.start { gone.insert(integersIn: s.start..<s.textStart) }
            if s.end > s.textEnd { gone.insert(integersIn: s.textEnd..<s.end) }
        }
        let m = NSMutableString(string: md.sub(l.markerEnd, l.end))
        for r in gone.rangeView.reversed() { m.deleteCharacters(in: NSRange(location: r.lowerBound - l.markerEnd, length: r.count)) }
        var line = m as String
        if l.kind == .table { line = line.components(separatedBy: "|").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }.joined(separator: "   ") }
        out.append(lead + line)
    }
    return out.joined(separator: "\n")
}

// MARK: - link previews

/// What a web page says about itself.
struct PageInfo: Equatable, Codable { var title: String; var site: String; var image: String }

private let entityRe = rx("&(#[xX]?[0-9a-fA-F]+|[a-zA-Z]+);")
private func unescapeHtml(_ s: String) -> String {
    let m = NSMutableString(string: s)
    for r in entityRe.all(s).reversed() {
        let e = group(s, r, 1)
        var to: String? = nil
        if e.hasPrefix("#") {
            let n = e.lowercased().hasPrefix("#x") ? UInt32(e.dropFirst(2), radix: 16) : UInt32(e.dropFirst())
            if let n = n, n > 0, let u = Unicode.Scalar(n) { to = String(Character(u)) }
        } else {
            to = ["amp": "&", "quot": "\"", "apos": "'", "lt": "<", "gt": ">", "nbsp": " "][e.lowercased()]
        }
        if let to = to { m.replaceCharacters(in: r.range, with: to) }
    }
    return m as String
}

private let metaRe = rx("(?i)<meta\\s[^>]*>")
private let attrRe = rx("(?i)([a-z:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
private let titleRe = rx("(?i)<title[^>]*>([^<]*)</title>")
private let wallRe = rx("(?i)^(log ?in|sign ?in|log into|just a moment|attention required|access denied|forbidden|error|page not found|404|redirecting|before you continue)\\b")

/// Reads a page's title, site name and picture. A sign-in or error page gives none, so it never stands in for the link.
func parsePage(_ html: String, _ url: String) -> PageInfo {
    var meta: [String: String] = [:]
    for m in metaRe.all(html) {
        let tag = group(html, m, 0)
        var at: [String: String] = [:]
        for a in attrRe.all(tag) { at[group(tag, a, 1).lowercased()] = group(tag, a, 2) + group(tag, a, 3) }
        guard let k = (at["property"] ?? at["name"])?.lowercased(), let c = at["content"] else { continue }
        let v = unescapeHtml(c).trimmingCharacters(in: .whitespacesAndNewlines)
        if !v.isEmpty && meta[k] == nil { meta[k] = v }
    }
    let plain = titleRe.first(html).map { unescapeHtml(group(html, $0, 1)) } ?? ""
    let title = (meta["og:title"] ?? meta["twitter:title"] ?? plain)
        .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
    let site = meta["og:site_name"] ?? ""
    let noScheme = url.components(separatedBy: "://").dropFirst().joined(separator: "://")
    let path = noScheme.components(separatedBy: "/").dropFirst().joined(separator: "/").lowercased()
    let wall = wallRe.first(title) != nil || path.hasPrefix("login") || path.hasPrefix("checkpoint")
    // A page deep in a site that is only called "Facebook" says nothing about itself.
    let first = hostOf(url).components(separatedBy: ".")[0]
    let same = !path.isEmpty && (title.lowercased() == site.lowercased() || title.lowercased() == first)
    return PageInfo(title: wall || same ? "" : String(title.prefix(200)), site: site, image: wall ? "" : meta["og:image"] ?? meta["twitter:image"] ?? "")
}

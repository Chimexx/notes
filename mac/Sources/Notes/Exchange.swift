import Foundation

// How notes leave and enter the app (the same as the phone's Exchange.kt), kept free of AppKit. The shape is the one
// Obsidian and other Markdown apps use: a file per note named after its title, properties on top, files in "attachments".

private func rx(_ p: String) -> NSRegularExpression { try! NSRegularExpression(pattern: p) }
private func grp(_ s: String, _ m: NSTextCheckingResult, _ i: Int) -> String {
    let r = m.range(at: i)
    return r.location == NSNotFound ? "" : (s as NSString).substring(with: r)
}

/// A note as a file.
struct NoteDoc: Equatable {
    var title: String
    var body: String
    var tags: [String] = []
    var created: Int64? = nil
    var updated: Int64? = nil
    var favorite = false
    var label = 0
    var paper = -1
    var locked = false
    var quick = false
}

private func stamp(_ f: String, _ zone: TimeZone = .current) -> DateFormatter {
    let d = DateFormatter()
    d.locale = Locale(identifier: "en_US_POSIX"); d.timeZone = zone; d.dateFormat = f; d.isLenient = false
    return d
}
private func iso(_ ms: Int64) -> String { stamp("yyyy-MM-dd'T'HH:mm:ss").string(from: Date(timeIntervalSince1970: Double(ms / 1000))) }

func parseWhen(_ raw: String) -> Int64? {
    var s = raw.trimmingCharacters(in: CharacterSet(charactersIn: " \t\"'"))
    if s.count < 8 { return nil }
    if s.allSatisfy({ $0.isASCII && $0.isNumber }) { return Int64(s).map { s.count <= 10 ? $0 * 1000 : $0 } }
    if let r = s.range(of: " ") { s.replaceSubrange(r, with: "T") }
    let ms = { (d: Date) in Int64((d.timeIntervalSince1970 * 1000).rounded()) }
    let i = ISO8601DateFormatter()
    if let d = i.date(from: s) { return ms(d) }
    i.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    if let d = i.date(from: s) { return ms(d) }
    for f in ["yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm"] { if let d = stamp(f).date(from: s) { return ms(d) } }
    return stamp("yyyy-MM-dd").date(from: String(s.prefix(10))).map(ms)
}

private func quoted(_ s: String) -> String {
    "\"" + s.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"").replacingOccurrences(of: "\n", with: " ") + "\""
}
private func unquoted(_ raw: String) -> String {
    let s = raw.trimmingCharacters(in: .whitespaces)
    if s.count >= 2 && s.hasPrefix("\"") && s.hasSuffix("\"") {
        return String(s.dropFirst().dropLast()).replacingOccurrences(of: "\\\"", with: "\"").replacingOccurrences(of: "\\\\", with: "\\")
    }
    if s.count >= 2 && s.hasPrefix("'") && s.hasSuffix("'") { return String(s.dropFirst().dropLast()).replacingOccurrences(of: "''", with: "'") }
    return s
}

/// A tag other apps accept: no spaces or commas, no leading #.
func tidyTag(_ t: String) -> String {
    var s = t.trimmingCharacters(in: .whitespacesAndNewlines)
    while s.hasPrefix("#") { s.removeFirst() }
    return s.replacingOccurrences(of: "\\s+", with: "-", options: .regularExpression).replacingOccurrences(of: ",", with: "")
}

/// The file's text. Only what is set gets a property, so plain notes stay plain.
func writeDoc(_ d: NoteDoc) -> String {
    var o = "---\ntitle: " + quoted(d.title) + "\n"
    let tags = d.tags.map(tidyTag).filter { !$0.isEmpty }
    if !tags.isEmpty { o += "tags:\n" + tags.map { "  - \($0)\n" }.joined() }
    if let c = d.created { o += "created: \(iso(c))\n" }
    if let u = d.updated { o += "updated: \(iso(u))\n" }
    if d.favorite { o += "favorite: true\n" }
    if d.label > 0 { o += "label: \(d.label)\n" }
    if d.paper >= 0 { o += "paper: \(d.paper)\n" }
    if d.locked { o += "locked: true\n" }
    if d.quick { o += "quick: true\n" }
    o += "---\n\n" + d.body
    return d.body.hasSuffix("\n") ? o : o + "\n"
}

private let endRe = rx("(?m)^(---|\\.\\.\\.)[ \\t]*$")
private let itemRe = rx("^\\s*-\\s+(.*)$")
private let pairRe = rx("^([A-Za-z_][\\w -]*):(?:\\s+(.*))?$")
private let propRe = rx("^[^:]+:(\\s.*)?$")

private func trimLines(_ s: String, start: Bool = true, end: Bool = false) -> String {
    var t = Substring(s)
    if start { while t.first == "\n" { t.removeFirst() } }
    if end { while t.last == "\n" { t.removeLast() } }
    return String(t)
}

/// Reads a Markdown or text file from any app. `fileName` (without its ending) is the title when the file gives none.
func readDoc(_ raw: String, _ fileName: String) -> NoteDoc {
    var t = raw.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
    if t.unicodeScalars.first == "\u{FEFF}" { t.unicodeScalars.removeFirst() }
    var one: [String: String] = [:]
    var many: [String: [String]] = [:]
    let ns = t as NSString
    if t.hasPrefix("---\n"), let end = endRe.firstMatch(in: t, range: NSRange(location: 4, length: ns.length - 4)) {
        let head = ns.substring(with: NSRange(location: 4, length: end.range.location - 4)).components(separatedBy: "\n")
        // A note may also simply begin with a divider; properties always look like "name: value".
        let props = head.allSatisfy { l in
            l.trimmingCharacters(in: .whitespaces).isEmpty || l.hasPrefix(" ") || l.hasPrefix("\t") || l.hasPrefix("-") || l.hasPrefix("#") || propRe.first(l) != nil
        }
        if props {
            var key = ""
            for l in head {
                if let m = itemRe.first(l), !key.isEmpty { many[key, default: []].append(unquoted(grp(l, m, 1))) }
                else if let m = pairRe.first(l) {
                    key = grp(l, m, 1).trimmingCharacters(in: .whitespaces).lowercased()
                    let v = grp(l, m, 2).trimmingCharacters(in: .whitespaces)
                    if !v.isEmpty { one[key] = v }
                }
            }
            t = trimLines(ns.substring(from: end.range.location + end.range.length))
        }
    }
    t = t.replacingOccurrences(of: "(?i)<br\\s*/?>", with: "\n", options: .regularExpression).replacingOccurrences(of: "\\\n", with: "\n")
    var title = one["title"].map(unquoted)
    if title?.isEmpty ?? false { title = nil }
    let lead = trimLines(t)
    let first = lead.components(separatedBy: "\n").first ?? ""
    if first.hasPrefix("# ") {
        var h = String(first.dropFirst(2)).trimmingCharacters(in: .whitespaces)
        while h.hasSuffix("#") { h.removeLast() }
        h = h.trimmingCharacters(in: .whitespaces)
        // The heading is the title, unless the file already names itself differently.
        if title == nil || title == h { title = h; t = trimLines(String(lead.dropFirst(first.count))) }
    }
    var tags: [String] = []
    if let v = one["tags"] ?? one["tag"] {
        let list = v.hasPrefix("["), inner = unquoted(list ? String(v.dropFirst().dropLast(v.hasSuffix("]") ? 1 : 0)) : v)
        tags = list || v.contains(",") ? inner.components(separatedBy: ",") : inner.components(separatedBy: .whitespaces)
    }
    tags += many["tags"] ?? many["tag"] ?? []
    var seen = Set<String>()
    tags = tags.map { tidyTag(unquoted($0)) }.filter { !$0.isEmpty && seen.insert($0).inserted }
    func time(_ keys: String...) -> Int64? { keys.lazy.compactMap { one[$0].flatMap(parseWhen) }.first }
    func number(_ k: String, _ r: ClosedRange<Int>) -> Int? { one[k].flatMap { Int($0) }.flatMap { r.contains($0) ? $0 : nil } }
    return NoteDoc(title: title ?? fileName, body: trimLines(t, start: false, end: true), tags: tags,
                   created: time("created", "created_at", "date created", "date", "creation date"),
                   updated: time("updated", "updated_at", "modified", "date modified", "last modified"),
                   favorite: one["favorite"] == "true", label: number("label", 0...6) ?? 0, paper: number("paper", 0...7) ?? -1,
                   locked: one["locked"] == "true", quick: one["quick"] == "true")
}

/// A name every phone, computer and Drive accepts. Obsidian also cannot link to names with # ^ [ ].
func safeFileName(_ s: String) -> String {
    var t = s.replacingOccurrences(of: "[\\\\/:*?\"<>|#^\\[\\]\\x00-\\x1f]", with: " ", options: .regularExpression)
        .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        .trimmingCharacters(in: CharacterSet(charactersIn: " ."))
    if t.count > 80 { t = String(t.prefix(80)).trimmingCharacters(in: .whitespaces) }
    return t.isEmpty ? "Untitled" : t
}

/// `name`, or "name 2", "name 3" when it is taken. Upper and lower case count as the same, as they do on a Mac.
func freeName(_ name: String, _ ext: String, _ used: inout Set<String>) -> String {
    var n = name + ext, k = 2
    while !used.insert(n.lowercased()).inserted { n = "\(name) \(k)\(ext)"; k += 1 }
    return n
}

private let plainPath = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~/")
func encodePath(_ s: String) -> String { s.addingPercentEncoding(withAllowedCharacters: plainPath) ?? s }
func decodePath(_ s: String) -> String {
    var out: [UInt8] = []
    let b = Array(s.utf8)
    var i = 0
    while i < b.count {
        if b[i] == 37, i + 2 < b.count, let v = UInt8(String(decoding: b[(i + 1)...(i + 2)], as: UTF8.self), radix: 16) { out.append(v); i += 3 }
        else { out.append(b[i]); i += 1 }
    }
    return String(decoding: out, as: UTF8.self)
}

private let outRe = rx("\\]\\((att-[0-9a-f]{16,64}\\.[a-z0-9]{1,10})\\)")
/// Points the note's attachment links at the exported files. `names` is blob to file name inside "attachments".
func linkOut(_ body: String, _ names: [String: String]) -> String {
    let m = NSMutableString(string: body)
    for r in outRe.all(body).reversed() {
        if let b = attBlob(grp(body, r, 1)), let n = names[b] { m.replaceCharacters(in: r.range, with: "](attachments/" + encodePath(n) + ")") }
    }
    return m as String
}

/// A link in an imported file to another file.
struct LocalRef { var range: NSRange; var path: String; var name: String; var image: Bool }

private let mdRefRe = rx("(!?)\\[([^\\]\\n]*)\\]\\((<[^>\\n]+>|(?:[^()\\s]|\\([^()\\s]*\\))+)(?:[ \\t]+\"[^\"\\n]*\")?\\)")
private let wikiRe = rx("(!?)\\[\\[([^\\]\\n|#]+)(?:#[^\\]\\n|]*)?(?:\\|([^\\]\\n]*))?\\]\\]")
private let schemeStart = rx("(?i)^([a-z][a-z0-9+.-]*:|#|//)")
private let noteEnd = rx("(?i)\\.(md|markdown|canvas|base)$")

/// Links to files beside the note: [x](a/b.pdf), ![x](b.png) and Obsidian's ![[b.png]]. Web links and other notes are left out.
func localRefs(_ body: String) -> [LocalRef] {
    var out: [LocalRef] = []
    func last(_ p: String) -> String { p.components(separatedBy: "/").last ?? p }
    func usable(_ p: String) -> Bool { last(p).contains(".") && schemeStart.first(p) == nil && noteEnd.first(p) == nil }
    for m in mdRefRe.all(body) {
        var p = grp(body, m, 3)
        if p.hasPrefix("<") && p.hasSuffix(">") { p = String(p.dropFirst().dropLast()) }
        if let h = p.firstIndex(of: "#") { p = String(p[..<h]) }
        p = decodePath(p)
        let n = grp(body, m, 2)
        if usable(p) { out.append(LocalRef(range: m.range, path: p, name: n.trimmingCharacters(in: .whitespaces).isEmpty ? last(p) : n, image: grp(body, m, 1) == "!")) }
    }
    for m in wikiRe.all(body) {
        let p = grp(body, m, 2).trimmingCharacters(in: .whitespaces)
        if usable(p) { out.append(LocalRef(range: m.range, path: p, name: last(p), image: grp(body, m, 1) == "!")) }
    }
    return out.sorted { $0.range.location < $1.range.location }
}

/// Finds the file a link means: from the note's own folder, from the top, or (as Obsidian does) by name anywhere.
func resolveRef(_ path: String, _ noteFolder: String, _ files: [String]) -> String? {
    func norm(_ p: String) -> String {
        var parts: [String] = []
        for x in p.components(separatedBy: "/") {
            if x.isEmpty || x == "." { continue }
            if x == ".." { if !parts.isEmpty { parts.removeLast() } } else { parts.append(x) }
        }
        return parts.joined(separator: "/")
    }
    // A Mac may write é as two characters, so names are compared in one form.
    func key(_ s: String) -> String { s.precomposedStringWithCanonicalMapping.lowercased() }
    func last(_ p: String) -> String { p.components(separatedBy: "/").last ?? p }
    let near = key(norm(noteFolder + "/" + path)), top = key(norm(path))
    return files.first { key($0) == near } ?? files.first { key($0) == top }
        ?? files.filter { last(key($0)) == last(top) }.min { $0.count < $1.count }
}

/// What to do with notes whose files are no longer in Drive.
enum Gone { case delete, trash, reupload }

/// A missing file means "deleted on another device" only for notes already in the Trash. A live note is never simply
/// dropped: one or two go to the Trash here, and when most are missing at once something happened to the folder, so all go up again.
func planGone(trashed: Bool, blank: Bool, missing: Int, synced: Int) -> Gone {
    if blank { return .delete }
    if missing >= 5 && missing * 2 > synced { return .reupload }
    return trashed ? .delete : .trash
}

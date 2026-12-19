import SwiftUI

struct Note: Identifiable, Equatable {
    var id: String
    var title: String
    var body: String
    var notebookId: String?
    var label: Int          // 0 = none, 1...6
    var paper: Int
    var favorite: Bool
    var quick: Bool
    var trashedAt: Int64?
    var createdAt: Int64
    var updatedAt: Int64
    var locked: Bool = false
    var tags: String = ""
}

struct Notebook: Identifiable, Equatable {
    var id: String
    var name: String
    var locked: Bool = false
    var color: Int = -1
}

extension Color {
    init(hex: UInt32) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: 1
        )
    }
}

extension NSColor {
    convenience init(hex: UInt32) {
        self.init(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
                  blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
    }
}

/// A colour that follows the light or dark appearance.
func dyn(_ light: UInt32, _ dark: UInt32) -> Color {
    Color(nsColor: NSColor(name: nil, dynamicProvider: { a in
        a.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua ? NSColor(hex: dark) : NSColor(hex: light)
    }))
}

enum Palette {
    static let blue = Color(hex: 0x257DE0)
    static let ink = dyn(0x1C2430, 0xEEF1F6)          // text on the app surface
    static let paperInk = dyn(0x1C2430, 0xE6E2DA)      // text in the editor: dark on light paper, warm off-white on dark paper
    /// Writing paper for the editor: the light papers, or deep tinted versions of them in dark mode.
    static let editorPaper: [Color] = zip([0xDCE9EC, 0xFBF1CB, 0xE9E3F5, 0xDFECDD, 0xDCE8FA, 0xF9E2DF, 0xFFFFFF, 0xF0E8DB] as [UInt32],
                                          [0x1D2729, 0x292517, 0x24212D, 0x1D281E, 0x1B2331, 0x2B1F1E, 0x1C1E22, 0x27231C] as [UInt32]).map { dyn($0.0, $0.1) }
    static let cardText = Color(hex: 0x3A424C)
    static let screen = Color(hex: 0x0E1116)
    static let gold = Color(hex: 0xE8A200)
    static let paper: [Color] = [0xDCE9EC, 0xFBF1CB, 0xE9E3F5, 0xDFECDD, 0xDCE8FA, 0xF9E2DF, 0xFFFFFF, 0xF0E8DB].map { Color(hex: $0) }
    static let labels: [Color] = [0xCF4141, 0xE2791B, 0xE8B90C, 0x2F9155, 0x257DE0, 0x8352C6].map { Color(hex: $0) }
}

func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

/// Plain-text preview of Markdown for note cards: no markers, escapes, links or fences.
func plainPreview(_ md: String) -> String {
    var inFence = false
    var out: [String] = []
    let rules: [(String, String)] = [
        ("^\\s*[-*+] \\[ \\] ", "\u{2610} "),
        ("^\\s*[-*+] \\[[xX]\\] ", "\u{2611} "),
        ("^\\s*[-*+] ", "\u{2022} "),
        ("^#{1,6}\\s+", ""),
        ("^>\\s?", ""),
        ("!\\[([^\\]]*)\\]\\([^)]*\\)", "$1"),
        ("\\[([^\\]]+)\\]\\([^)]*\\)", "$1"),
        ("\\*\\*", ""),
        ("__", ""),
        ("~~", ""),
        ("`", ""),
        ("(?<![*\\w])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![*\\w])", "$1"),
    ]
    for raw in md.components(separatedBy: "\n") {
        if raw.range(of: "^\\s*```", options: .regularExpression) != nil { inFence.toggle(); continue }
        if inFence { out.append(raw); continue }
        if raw.range(of: "^\\s*-{3,}\\s*$", options: .regularExpression) != nil { continue }
        var l = raw.replacingOccurrences(of: "\\\\([\\\\`*_{}\\[\\]()#+\\-.!|<>~])", with: "\u{1}$1", options: .regularExpression)
        for (pattern, template) in rules {
            l = l.replacingOccurrences(of: pattern, with: template, options: .regularExpression)
        }
        out.append(l.replacingOccurrences(of: "\u{1}", with: ""))
    }
    return out.joined(separator: "\n")
}

struct Version: Equatable {
    var at: Int64
    var title: String
    var body: String
    var device: String   // "mac" or "phone"
}

/// Lines added to, and removed from, the older text to get the newer one.
func lineChanges(older: String, newer: String) -> (added: [String], removed: [String]) {
    func lines(_ s: String) -> [String] {
        s.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }
    var o = lines(older)
    var added: [String] = []
    for l in lines(newer) {
        if let i = o.firstIndex(of: l) { o.remove(at: i) } else { added.append(l) }
    }
    return (added, o)
}

func whenText(_ at: Int64) -> String {
    let d = Date(timeIntervalSince1970: Double(at) / 1000)
    let f = DateFormatter()
    f.dateFormat = "HH:mm"
    let time = f.string(from: d)
    if Calendar.current.isDateInToday(d) { return "Today, \(time)" }
    if Calendar.current.isDateInYesterday(d) { return "Yesterday, \(time)" }
    f.dateFormat = "MMM d, HH:mm"
    return f.string(from: d)
}

/// True when the text has something like "Password: example-pass-123" in it.
func looksPrivate(_ text: String) -> Bool {
    text.range(of: "(?i)\\b(password|passcode|passphrase|pin|cvv|seed phrase|recovery code|api key|secret key)\\b\\s*[:=\\-]\\s*\\S{4,}",
               options: .regularExpression) != nil
}

/// Colours taken from the Mac design.
enum Mac {
    static let screen = dyn(0xF3F5F8, 0x14171C)
    static let side = dyn(0xE6EAF1, 0x1B2027)
    static let selected = Palette.blue.opacity(0.18)
    static let selectedRail = Palette.blue.opacity(0.28)
    static let muted = dyn(0x586273, 0xA9B1BE)
    static let border = Color.primary.opacity(0.12)
    static let inputBorder = Color.primary.opacity(0.2)
    static let hover = Color.primary.opacity(0.06)
    static let editorMuted = dyn(0x48525F, 0x9AA3AE)
}

struct Attachment: Identifiable, Equatable {
    var id: String
    var noteId: String
    var blob: String        // first 24 hex digits of the SHA-256 of the stored file, so equal files are kept once
    var name: String
    var mime: String
    var size: Int64
    var pages: Int
    var w: Int
    var h: Int
    var ext: String
    var updated: Int64
    var deleted: Bool = false
    var ocr: String = ""
    var isPdf: Bool { mime == "application/pdf" }
}

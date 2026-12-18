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
}

struct Notebook: Identifiable, Equatable {
    var id: String
    var name: String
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

enum Palette {
    static let blue = Color(hex: 0x257DE0)
    static let ink = Color(hex: 0x1B1F24)
    static let cardText = Color(hex: 0x3A424C)
    static let screen = Color(hex: 0x0E1116)
    static let gold = Color(hex: 0xE8A200)
    static let paper: [Color] = [0xDCE9EC, 0xFBF1CB, 0xE9E3F5, 0xDFECDD, 0xDCE8FA, 0xF9E2DF, 0xF4F4F1, 0xF0E8DB].map { Color(hex: $0) }
    static let labels: [Color] = [0xCF4141, 0xE2791B, 0xE8B90C, 0x2F9155, 0x257DE0, 0x8352C6].map { Color(hex: $0) }
}

func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

/// Plain-text preview of Markdown for note cards.
func plainPreview(_ md: String) -> String {
    md.components(separatedBy: "\n").map { line -> String in
        var l = line
        let rules: [(String, String)] = [
            ("^\\s*[-*] \\[ \\] ", "\u{2610} "),
            ("^\\s*[-*] \\[[xX]\\] ", "\u{2611} "),
            ("^\\s*[-*] ", "\u{2022} "),
            ("^#{1,6}\\s+", ""),
            ("^>\\s?", ""),
            ("\\*\\*", ""),
            ("`", ""),
            ("\\*(.+?)\\*", "$1"),
        ]
        for (pattern, template) in rules {
            l = l.replacingOccurrences(of: pattern, with: template, options: .regularExpression)
        }
        return l
    }.joined(separator: "\n")
}

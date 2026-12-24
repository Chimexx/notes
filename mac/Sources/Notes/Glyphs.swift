import SwiftUI

/// The design's outline icons on a 24 x 24 grid (absolute move, line, curve and close commands).
enum G: String {
    case menu
    case search
    case pen
    case back
    case clip
    case more
    case close
    case check
    case list
    case image
    case undo
    case redo
    case star
    case lock
    case trash
    case bolt
    case note
    case sync
    case gear
    case up
    case down
    case clock
    case plus
    case code
    case phone
    case laptop
    case tag
    case sort
    case folder
    case gridLarge, gridSmall, listThumb, listCard
    case bell, pin, cycle, cal, sparkle, tick, chevL, chevR
    case selectCircle, layout, sortLines
    case numList, highlight, indent, outdent, divider

    var d: String {
        switch self {
        case .menu: return "M 4 6 L 20 6 M 4 12 L 20 12 M 4 18 L 20 18"
        case .search: return "M 18 11 C 18 14.866 14.866 18 11 18 C 7.134 18 4 14.866 4 11 C 4 7.134 7.134 4 11 4 C 14.866 4 18 7.134 18 11 Z  M 16 16 L 21 21"
        case .pen: return "M 4 20 L 5 15.5 L 16.5 4 C 17.328 3.172 18.672 3.172 19.5 4 C 20.328 4.828 20.328 6.172 19.5 7 L 8 18.5 Z "
        case .back: return "M 15 5 L 8 12 L 15 19"
        case .clip: return "M 20 11.5 L 12 19.5 C 10.009 20.993 7.224 20.795 5.464 19.036 C 3.705 17.276 3.507 14.491 5 12.5 L 13.5 4 C 14.846 2.804 16.89 2.864 18.163 4.137 C 19.436 5.41 19.496 7.454 18.3 8.8 L 10 17 C 9.327 17.598 8.305 17.568 7.669 16.931 C 7.032 16.295 7.002 15.273 7.6 14.6 L 15 7.2"
        case .more: return "M 12 5 L 12 5.01 M 12 12 L 12 12.01 M 12 19 L 12 19.01"
        case .close: return "M 6 6 L 18 18 M 18 6 L 6 18"
        case .check: return "M 8 4 L 16 4 C 18.209 4 20 5.791 20 8 L 20 16 C 20 18.209 18.209 20 16 20 L 8 20 C 5.791 20 4 18.209 4 16 L 4 8 C 4 5.791 5.791 4 8 4 Z  M 8 12.2 L 11 15.2 L 16 9.2"
        case .list: return "M 9 6 L 20 6 M 9 12 L 20 12 M 9 18 L 20 18 M 4.5 6 L 4.5 6.01 M 4.5 12 L 4.5 12.01 M 4.5 18 L 4.5 18.01"
        case .image: return "M 6 4.5 L 18 4.5 C 19.381 4.5 20.5 5.619 20.5 7 L 20.5 17 C 20.5 18.381 19.381 19.5 18 19.5 L 6 19.5 C 4.619 19.5 3.5 18.381 3.5 17 L 3.5 7 C 3.5 5.619 4.619 4.5 6 4.5 Z  M 10.7 10 C 10.7 10.939 9.939 11.7 9 11.7 C 8.061 11.7 7.3 10.939 7.3 10 C 7.3 9.061 8.061 8.3 9 8.3 C 9.939 8.3 10.7 9.061 10.7 10 Z  M 4 17 L 9 13 L 12.5 16 L 15.5 13.5 L 20.5 17.5"
        case .undo: return "M 8 5 L 4 9 L 8 13 M 4 9 L 14 9 C 17.314 9 20 11.686 20 15 C 20 18.314 17.314 21 14 21 L 11 21"
        case .redo: return "M 16 5 L 20 9 L 16 13 M 20 9 L 10 9 C 6.686 9 4 11.686 4 15 C 4 18.314 6.686 21 10 21 L 13 21"
        case .star: return "M 12 3.5 L 14.6 8.9 L 20.5 9.7 L 16.2 13.8 L 17.2 19.7 L 12 16.9 L 6.8 19.7 L 7.8 13.8 L 3.5 9.7 L 9.4 8.9 Z "
        case .lock: return "M 7.5 10.5 L 16.5 10.5 C 17.881 10.5 19 11.619 19 13 L 19 18 C 19 19.381 17.881 20.5 16.5 20.5 L 7.5 20.5 C 6.119 20.5 5 19.381 5 18 L 5 13 C 5 11.619 6.119 10.5 7.5 10.5 Z  M 12 14.5 L 12 16.5"
        case .trash: return "M 6 7 L 7 20 L 17 20 L 18 7 M 10 11 L 10 16 M 14 11 L 14 16"
        case .bolt: return "M 13 3 L 5 13.5 L 11 13.5 L 10 21 L 18.5 10 L 12.5 10 Z "
        case .note: return "M 7.5 3.5 L 16.5 3.5 C 17.881 3.5 19 4.619 19 6 L 19 18 C 19 19.381 17.881 20.5 16.5 20.5 L 7.5 20.5 C 6.119 20.5 5 19.381 5 18 L 5 6 C 5 4.619 6.119 3.5 7.5 3.5 Z  M 9 8.5 L 15 8.5 M 9 12 L 15 12 M 9 15.5 L 12 15.5"
        case .sync: return "M 20 11 C 19.561 7.728 17.157 5.061 13.948 4.287 C 10.739 3.512 7.383 4.788 5.5 7.5 L 4 9 M 4 4 L 4 9 L 9 9 M 4 13 C 4.439 16.272 6.843 18.939 10.052 19.713 C 13.261 20.488 16.617 19.212 18.5 16.5 L 20 15 M 20 20 L 20 15 L 15 15"
        case .gear: return "M 10.14 4.53 L 10.44 2.12 L 13.56 2.12 L 13.86 4.53 L 15.97 5.4 L 17.88 3.91 L 20.09 6.12 L 18.6 8.03 L 19.47 10.14 L 21.88 10.44 L 21.88 13.56 L 19.47 13.86 L 18.6 15.97 L 20.09 17.88 L 17.88 20.09 L 15.97 18.6 L 13.86 19.47 L 13.56 21.88 L 10.44 21.88 L 10.14 19.47 L 8.03 18.6 L 6.12 20.09 L 3.91 17.88 L 5.4 15.97 L 4.53 13.86 L 2.12 13.56 L 2.12 10.44 L 4.53 10.14 L 5.4 8.03 L 3.91 6.12 L 6.12 3.91 L 8.03 5.4 Z M 15.2 12 C 15.2 13.77 13.77 15.2 12 15.2 C 10.23 15.2 8.8 13.77 8.8 12 C 8.8 10.23 10.23 8.8 12 8.8 C 13.77 8.8 15.2 10.23 15.2 12 Z"
        case .up: return "M 12 16 L 12 4.5 M 7.5 9 L 12 4.5 L 16.5 9 M 5 20 L 19 20"
        case .down: return "M 12 4 L 12 15 M 7.5 11 L 12 15.5 L 16.5 11 M 5 20 L 19 20"
        case .plus: return "M 12 5 L 12 19 M 5 12 L 19 12"
        case .selectCircle: return "M 20 12 C 20 16.418 16.418 20 12 20 C 7.582 20 4 16.418 4 12 C 4 7.582 7.582 4 12 4 C 16.418 4 20 7.582 20 12 Z M 8.5 12.2 L 11 14.7 L 15.8 9.6"
        case .layout: return "M 4.5 4.5 L 10.5 4.5 L 10.5 10.5 L 4.5 10.5 Z M 13.5 4.5 L 19.5 4.5 L 19.5 10.5 L 13.5 10.5 Z M 4.5 13.5 L 10.5 13.5 L 10.5 19.5 L 4.5 19.5 Z M 13.5 13.5 L 19.5 13.5 L 19.5 19.5 L 13.5 19.5 Z"
        case .sortLines: return "M 4 7 L 20 7 M 7 12 L 17 12 M 10 17 L 14 17"
        case .bell: return "M 6 17 L 6 11 C 6 7.7 8.7 5 12 5 C 15.3 5 18 7.7 18 11 L 18 17 L 19.5 18.5 L 4.5 18.5 Z M 10 20.5 C 10 21.6 10.9 22 12 22 C 13.1 22 14 21.6 14 20.5"
        case .pin: return "M 9 4 L 15 4 L 14 10 L 17 13 L 7 13 L 10 10 Z M 12 13 L 12 20"
        case .cycle: return "M 4 12 C 4 8 7.5 5 12 5 C 14.2 5 16 6 17 7.5 M 17 4 L 17 8 L 13 8 M 20 12 C 20 16 16.5 19 12 19 C 9.8 19 8 18 7 16.5 M 7 20 L 7 16 L 11 16"
        case .cal: return "M 5 6 L 19 6 L 19 20 L 5 20 Z M 5 10 L 19 10 M 8 4 L 8 8 M 16 4 L 16 8"
        case .sparkle: return "M 12 3 L 13.8 10.2 L 21 12 L 13.8 13.8 L 12 21 L 10.2 13.8 L 3 12 L 10.2 10.2 Z"
        case .tick: return "M 5 12.5 L 9.5 17 L 19 7.5"
        case .chevL: return "M 15 5 L 8 12 L 15 19"
        case .chevR: return "M 9 5 L 16 12 L 9 19"
        case .gridLarge: return "M 4 4 L 11 4 L 11 11 L 4 11 Z M 13 4 L 20 4 L 20 11 L 13 11 Z M 4 13 L 11 13 L 11 20 L 4 20 Z M 13 13 L 20 13 L 20 20 L 13 20 Z"
        case .gridSmall: return "M 4 4 L 8 4 L 8 8 L 4 8 Z M 10 4 L 14 4 L 14 8 L 10 8 Z M 16 4 L 20 4 L 20 8 L 16 8 Z M 4 10 L 8 10 L 8 14 L 4 14 Z M 10 10 L 14 10 L 14 14 L 10 14 Z M 16 10 L 20 10 L 20 14 L 16 14 Z M 4 16 L 8 16 L 8 20 L 4 20 Z M 10 16 L 14 16 L 14 20 L 10 20 Z M 16 16 L 20 16 L 20 20 L 16 20 Z"
        case .listThumb: return "M 4 5 L 9 5 L 9 10 L 4 10 Z M 12 6.5 L 20 6.5 M 12 8.5 L 17 8.5 M 4 14 L 9 14 L 9 19 L 4 19 Z M 12 15.5 L 20 15.5 M 12 17.5 L 17 17.5"
        case .listCard: return "M 4 4 L 20 4 L 20 11 L 4 11 Z M 4 13 L 20 13 L 20 20 L 4 20 Z"
        case .folder: return "M 3 7.5 C 3 6.4 3.9 5.5 5 5.5 L 9 5.5 L 11 8 L 19 8 C 20.1 8 21 8.9 21 10 L 21 17 C 21 18.1 20.1 19 19 19 L 5 19 C 3.9 19 3 18.1 3 17 Z"
        case .sort: return "M 7 5 L 7 19 M 3.5 15.5 L 7 19 L 10.5 15.5 M 17 19 L 17 5 M 13.5 8.5 L 17 5 L 20.5 8.5"
        case .tag: return "M 3 12 L 3 4 C 3 3.448 3.448 3 4 3 L 12 3 L 21 12 L 12 21 Z  M 8 8 L 8 8.01"
        case .numList: return "M 10 6 L 20 6 M 10 12 L 20 12 M 10 18 L 20 18 M 4.2 4.6 L 5.6 3.8 L 5.6 8.2 M 3.9 10.6 C 4.3 9.7 6.3 9.7 6.4 10.9 C 6.5 11.9 4.3 12.6 3.9 13.9 L 6.6 13.9 M 3.9 16.3 C 4.5 15.4 6.4 15.6 6.3 16.8 C 6.2 17.6 5.3 17.8 4.9 17.8 C 5.5 17.8 6.6 18.1 6.5 19.2 C 6.3 20.4 4.4 20.4 3.9 19.5"
        case .highlight: return "M 14.5 4 L 20 9.5 L 11.5 18 L 6 12.5 Z M 6 12.5 L 4.2 17.8 L 6.2 19.8 L 11.5 18 M 4 22 L 20 22"
        case .indent: return "M 11 6 L 20 6 M 11 12 L 20 12 M 11 18 L 20 18 M 4 8.5 L 7.5 12 L 4 15.5"
        case .outdent: return "M 11 6 L 20 6 M 11 12 L 20 12 M 11 18 L 20 18 M 7.5 8.5 L 4 12 L 7.5 15.5"
        case .divider: return "M 5 4 L 5 8 L 19 8 L 19 4 M 3 12 L 21 12 M 5 20 L 5 16 L 19 16 L 19 20"
        case .code: return "M 8 7 L 3 12 L 8 17 M 16 7 L 21 12 L 16 17 M 14 4 L 10 20"
        case .phone: return "M 8 3 L 16 3 L 17.5 4.5 L 17.5 19.5 L 16 21 L 8 21 L 6.5 19.5 L 6.5 4.5 Z M 11 18 L 13 18"
        case .laptop: return "M 5 6 L 19 6 L 20 7 L 20 15 L 19 16 L 5 16 L 4 15 L 4 7 Z M 2.5 19 L 21.5 19"
        case .clock: return "M 20.5 12 C 20.5 16.694 16.694 20.5 12 20.5 C 7.306 20.5 3.5 16.694 3.5 12 C 3.5 7.306 7.306 3.5 12 3.5 C 16.694 3.5 20.5 7.306 20.5 12 Z  M 12 7 L 12 12.5 L 15.5 14.5"
        }
    }

    /// A piece that moves on its own: the trash lid or the lock shackle.
    var part: String? {
        switch self {
        case .lock: return "M 8 10.5 L 8 8 C 8 5.791 9.791 4 12 4 C 14.209 4 16 5.791 16 8 L 16 10.5"
        case .trash: return "M 4 7 L 20 7 M 9 7 L 9 4.5 L 15 4.5 L 15 7"
        default: return nil
        }
    }
}

struct GlyphShape: Shape {
    let d: String

    func path(in rect: CGRect) -> Path {
        let k = rect.width / 24
        var p = Path()
        let t = d.split(separator: " ").map(String.init)
        var i = 0
        func pt() -> CGPoint {
            let x = Double(t[i]) ?? 0, y = Double(t[i + 1]) ?? 0
            i += 2
            return CGPoint(x: rect.minX + CGFloat(x) * k, y: rect.minY + CGFloat(y) * k)
        }
        while i < t.count {
            let c = t[i]; i += 1
            switch c {
            case "M": p.move(to: pt())
            case "L": p.addLine(to: pt())
            case "C": let a = pt(), b = pt(), e = pt(); p.addCurve(to: e, control1: a, control2: b)
            case "Z": p.closeSubpath()
            default: break
            }
        }
        return p
    }
}

/// One of the design's icons. `active` plays the hover and press animation: the pen tilts, the back arrow
/// slides, the paperclip rocks, the trash lid lifts and the lock shackle rises.
struct Glyph: View {
    let g: G
    var size: CGFloat = 24
    var color: Color = Palette.ink
    var active = false
    var fill = false

    private var rotation: Double {
        guard active else { return 0 }
        switch g {
        case .pen: return -12
        case .clip: return 10
        case .gear: return 60
        default: return 0
        }
    }

    private var shift: CGSize {
        guard active else { return .zero }
        let k = size / 24
        switch g {
        case .back: return CGSize(width: -3 * k, height: 0)
        case .up: return CGSize(width: 0, height: -2 * k)
        case .down: return CGSize(width: 0, height: 2 * k)
        default: return .zero
        }
    }

    var body: some View {
        let k = size / 24
        let style = StrokeStyle(lineWidth: (g == .more ? 3 : 1.8) * k, lineCap: .round, lineJoin: .round)
        ZStack {
            if fill { GlyphShape(d: g.d).fill(color) }
            GlyphShape(d: g.d).stroke(color, style: style)
            if let part = g.part {
                GlyphShape(d: part).stroke(color, style: style)
                    .rotationEffect(.degrees(g == .trash && active ? -14 : 0), anchor: UnitPoint(x: 4.0 / 24, y: 7.0 / 24))
                    .offset(y: active ? (g == .trash ? -1 : -1.5) * k : 0)
            }
        }
        .frame(width: size, height: size)
        .rotationEffect(.degrees(rotation))
        .offset(shift)
        .animation(.spring(response: 0.3, dampingFraction: 0.5), value: active)
    }
}

/// Everything shrinks to 94% while it is pressed, like the design.
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.94 : 1)
            .animation(.easeOut(duration: 0.18), value: configuration.isPressed)
    }
}

/// A 44 pt icon button with the design's hover and press animation.
struct IconButton: View {
    let g: G
    var tint: Color = Palette.ink
    var size: CGFloat = 21
    var selected: Color? = nil
    var fill = false
    var help = ""
    /// The button's width and height.
    var box: CGFloat = 44
    let action: () -> Void
    @Local var hover = false

    var body: some View {
        Button(action: action) {
            Glyph(g: g, size: size, color: tint, active: hover, fill: fill)
                .frame(width: box, height: box)
                .background(RoundedRectangle(cornerRadius: box * 0.27, style: .continuous).fill(selected ?? (hover ? Mac.hover : Color.clear)))
                .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .onHover { hover = $0 }
        .help(help)
        .accessibilityLabel(help)
    }
}

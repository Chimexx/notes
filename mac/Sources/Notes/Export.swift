import SwiftUI
import AppKit
import UniformTypeIdentifiers

/// Writes notes as .md files. A note with pictures or PDFs gets a "<name> files" folder next to it holding them,
/// and the .md links to each one. Links already in the text stay as they are.
func exportNotes(_ notes: [Note], to dir: URL, store: Store) async -> Int {
    var used = Set<String>()
    var count = 0
    func clean(_ s: String) -> String {
        let t = s.components(separatedBy: CharacterSet(charactersIn: "/\\:*?\"<>|\n")).joined(separator: " ").trimmingCharacters(in: .whitespaces)
        return t.isEmpty ? "Untitled" : String(t.prefix(80))
    }
    for n in notes {
        let first = n.body.split(separator: "\n").first(where: { !$0.trimmingCharacters(in: .whitespaces).isEmpty }).map(String.init) ?? "Untitled"
        let base = clean(n.title.isEmpty ? first.trimmingCharacters(in: CharacterSet(charactersIn: "# ")) : n.title)
        var name = base, k = 2
        while !used.insert(name.lowercased()).inserted { name = "\(base) \(k)"; k += 1 }
        var text = (n.title.isEmpty || n.body.hasPrefix("# ")) ? n.body : "# \(n.title)\n\n\(n.body)"
        let atts = await MainActor.run { store.attachments(of: n.id) }
        if !atts.isEmpty {
            let folder = "\(name) files"
            let fdir = dir.appendingPathComponent(folder, isDirectory: true)
            try? FileManager.default.createDirectory(at: fdir, withIntermediateDirectories: true)
            var taken = Set<String>()
            var links: [String] = []
            for a in atts {
                guard await SyncEngine.shared.fetchFull(a) else { continue }
                let stem = clean((a.name as NSString).deletingPathExtension)
                var fn = "\(stem).\(a.ext)", m = 2
                while !taken.insert(fn.lowercased()).inserted { fn = "\(stem) \(m).\(a.ext)"; m += 1 }
                try? FileManager.default.removeItem(at: fdir.appendingPathComponent(fn))
                guard (try? FileManager.default.copyItem(at: Attachments.fullURL(a), to: fdir.appendingPathComponent(fn))) != nil else { continue }
                let enc = { (s: String) in s.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? s }
                let link = "\(enc(folder))/\(enc(fn))"
                links.append(a.isPdf ? "- [\(fn)](\(link))" : "- ![\(fn)](\(link))")
            }
            if !links.isEmpty { text = text.trimmingCharacters(in: .whitespacesAndNewlines) + "\n\n## Attachments\n\n" + links.joined(separator: "\n") + "\n" }
        }
        try? text.write(to: dir.appendingPathComponent(name + ".md"), atomically: true, encoding: .utf8)
        count += 1
    }
    return count
}

/// A round selector: an empty ring, or a ring with a blue dot.
struct Radio: View {
    var on: Bool
    var size: CGFloat = 22
    var body: some View {
        ZStack {
            Circle().fill(on ? Color.white : Color.white.opacity(0.5))
            Circle().stroke(on ? Palette.blue : Color(hex: 0x8A94A3), lineWidth: 2)
            Circle().fill(Palette.blue).frame(width: size * 0.5, height: size * 0.5).scaleEffect(on ? 1 : 0.01).opacity(on ? 1 : 0)
        }
        .frame(width: size, height: size)
        .animation(.easeOut(duration: 0.16), value: on)
    }
}

let folderColorNames = ["Green", "Cyan", "Amber", "Orange", "Purple", "Blue"]

/// Same pick as the phone: Java's String.hashCode, so a notebook has the same colour on both.
func folderColorIndex(_ nb: Notebook) -> Int {
    var h: Int32 = 0
    for u in nb.id.utf16 { h = h &* 31 &+ Int32(u) }
    let i = nb.color >= 0 ? nb.color : Int(h & 0x7fffffff)
    return i % folderColorNames.count
}

func folderColor(_ nb: Notebook) -> Color {
    let colors: [UInt32] = [0x8BC34A, 0x4DD0E1, 0xFFC107, 0xFF8A65, 0xBA68C8, 0x64B5F6]
    return Color(hex: colors[folderColorIndex(nb)])
}

private struct FolderFront: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        let w = r.width, h = r.height
        p.move(to: CGPoint(x: 0, y: h * 0.27))
        p.addLine(to: CGPoint(x: w * 0.40, y: h * 0.27))
        p.addCurve(to: CGPoint(x: w * 0.62, y: h * 0.40), control1: CGPoint(x: w * 0.50, y: h * 0.27), control2: CGPoint(x: w * 0.52, y: h * 0.40))
        p.addLine(to: CGPoint(x: w, y: h * 0.40))
        p.addLine(to: CGPoint(x: w, y: h))
        p.addLine(to: CGPoint(x: 0, y: h))
        p.closeSubpath()
        return p
    }
}

/// A notebook drawn as a folder: coloured back, papers sticking out, and a blue frosted front with the count and name.
/// Drag a note onto it to file the note; drag another folder onto it to merge that folder into this one.
struct FolderCard: View {
    let nb: Notebook
    let count: Int
    var onDropText: (String) -> Void = { _ in }
    var selecting = false
    var isSelected = false
    let action: () -> Void
    @Local private var hover = false
    @Local private var targeted = false

    var body: some View {
        let tint = folderColor(nb)
        Group {
            ZStack(alignment: .bottomLeading) {
                ZStack {
                    Rectangle().fill(tint)
                    LinearGradient(colors: [Color.white.opacity(0.2), .clear], startPoint: .top, endPoint: .center)
                    if count > 0 {
                        // Two sheets centred in the folder; they grow a little on hover or while a note is dragged over.
                        GeometryReader { g in
                            let w = g.size.width * 0.5, h = g.size.height * 0.5
                            ZStack(alignment: .topLeading) {
                                RoundedRectangle(cornerRadius: 5, style: .continuous).fill(Color.white.opacity(0.8))
                                    .frame(width: w, height: h)
                                    .offset(x: g.size.width * 0.32, y: g.size.height * 0.21)
                                RoundedRectangle(cornerRadius: 5, style: .continuous).fill(Color.white)
                                    .frame(width: w, height: h)
                                    .offset(x: g.size.width * 0.18, y: g.size.height * 0.27)
                            }
                            .frame(width: g.size.width, height: g.size.height, alignment: .topLeading)
                            .scaleEffect(targeted ? 1.16 : (hover ? 1.08 : 1), anchor: .center)
                        }
                    }
                    FolderFront()
                        .fill(LinearGradient(colors: [Color(hex: 0x2E7FE3).opacity(0.72), Color(hex: 0x183E78).opacity(0.88)], startPoint: .top, endPoint: .bottom))
                    FolderFront().stroke(Color.white.opacity(0.13), lineWidth: 1)
                }
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                VStack(alignment: .leading, spacing: 1) {
                    Text("\(count)").font(.system(size: 10, weight: .medium)).foregroundStyle(Color.white.opacity(0.8))
                    Text(nb.name).font(.system(size: 12, weight: .semibold)).foregroundStyle(.white).lineLimit(1)
                }
                .padding(.horizontal, 10)
                .frame(width: 92, height: 44, alignment: .leading)
                if nb.locked {
                    Glyph(g: .lock, size: 14, color: Color.white.opacity(0.9))
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing).padding(8)
                }
            }
            .frame(width: 92, height: 84)
            .overlay(alignment: .topTrailing) {
                if selecting { Radio(on: isSelected, size: 18).padding(6) }
            }
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(isSelected ? Palette.blue : Color.white, lineWidth: (targeted || isSelected) ? 2 : 0))
            .shadow(color: Color.black.opacity(0.12), radius: 4, y: 2)
            .contentShape(Rectangle())
        }
        .onTapGesture(perform: action)
        .onHover { hover = $0 }
        .animation(.spring(response: 0.3, dampingFraction: 0.85), value: hover)
        .scaleEffect(targeted ? 1.04 : 1)
        .animation(.spring(response: 0.28, dampingFraction: 0.75), value: targeted)
        .onDrag({ NSItemProvider(object: "folder:\(nb.id)" as NSString) },
                preview: { FolderDragPreview(tint: folderColor(nb), name: nb.name) })
        .onDrop(of: [.plainText], isTargeted: $targeted) { providers in
            guard let p = providers.first else { return false }
            _ = p.loadObject(ofClass: NSString.self) { s, _ in
                if let s = s as? String { DispatchQueue.main.async { onDropText(s) } }
            }
            return true
        }
    }
}


/// The folder that follows the pointer while a folder is dragged onto another to merge.
struct FolderDragPreview: View {
    let tint: Color
    let name: String
    var body: some View {
        ZStack(alignment: .bottomLeading) {
            RoundedRectangle(cornerRadius: 12, style: .continuous).fill(tint)
            UnevenRoundedRectangle(bottomLeadingRadius: 12, bottomTrailingRadius: 12, style: .continuous)
                .fill(LinearGradient(colors: [Color(hex: 0x2E7FE3).opacity(0.8), Color(hex: 0x183E78).opacity(0.9)], startPoint: .top, endPoint: .bottom))
                .frame(height: 50)
            Text(name).font(.system(size: 12, weight: .semibold)).foregroundStyle(.white).lineLimit(1)
                .padding(.horizontal, 10).padding(.bottom, 14)
        }
        .frame(width: 92, height: 84)
        .rotationEffect(.degrees(3))
        .shadow(color: Color.black.opacity(0.2), radius: 8, y: 4)
        .padding(10)
    }
}

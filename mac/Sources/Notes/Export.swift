import SwiftUI
import AppKit
import UniformTypeIdentifiers

// Notes in and out as Markdown files. The format itself is in Exchange.swift.

struct ExchangeResult {
    var notes = 0, files = 0, skipped = 0, missing = 0
    private func n(_ k: Int, _ one: String, _ many: String) -> String { "\(k) \(k == 1 ? one : many)" }
    var exported: (String, String) {
        ("Exported \(n(notes, "note", "notes"))" + (files > 0 ? " and \(n(files, "file", "files"))" : ""), missing > 0 ? "\(n(missing, "file", "files")) could not be downloaded from Drive." : "")
    }
    var imported: (String, String) {
        let head = notes == 0 && skipped > 0 ? "Nothing new to import" : "Imported \(n(notes, "note", "notes"))" + (files > 0 ? " and \(n(files, "file", "files"))" : "")
        return (head, [skipped > 0 ? "\(n(skipped, "note was", "notes were")) already here." : "", missing > 0 ? "\(n(missing, "linked file was", "linked files were")) not found." : ""].filter { !$0.isEmpty }.joined(separator: " "))
    }
}

/// For sharing as text: the title, then the words, with pictures and files as their names.
func textOf(_ n: Note) -> String {
    let body = parseMd(n.body).map { l -> String in
        if let m = mediaOn(n.body, l), m.blob != nil { return "[\(m.name)]" }
        return n.body.sub(l.start, l.end)
    }.joined(separator: "\n")
    return [n.title, body].map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }.joined(separator: "\n\n")
}

private func allFiles(_ n: Note, _ all: [Attachment]) -> [Attachment] {
    var seen = Set<String>()
    let own = all.filter { $0.noteId == n.id }
    let have = Set(own.map { $0.blob })
    let rest = blobsIn(n.body).subtracting(have).compactMap { b in all.first { $0.blob == b } }
    return (own + rest).filter { seen.insert($0.blob).inserted }
}

/// Writes a folder that Obsidian and other Markdown apps can open as it is: the app's folders become folders, and each
/// has an "attachments" folder for its notes' pictures and files.
func exportNotes(_ notes: [Note], to top: URL, store: Store) async -> ExchangeResult {
    let fm = FileManager.default
    let (atts, books) = await MainActor.run { (store.attachments, store.notebooks) }
    var out = ExchangeResult()
    let lone = notes.count == 1 && allFiles(notes[0], atts).isEmpty
    var root = top
    if !lone {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HHmm"
        let base = "Notes " + f.string(from: Date())
        root = top.appendingPathComponent(base, isDirectory: true)
        var k = 2
        while fm.fileExists(atPath: root.path) { root = top.appendingPathComponent("\(base) (\(k))", isDirectory: true); k += 1 }
        guard (try? fm.createDirectory(at: root, withIntermediateDirectories: true)) != nil else { return out }
    }
    var folders: Set<String> = ["attachments"]
    let groups = Dictionary(grouping: notes) { n in books.first { $0.id == n.notebookId }?.id }
    for (nb, list) in groups.sorted(by: { ($0.key ?? "") < ($1.key ?? "") }) {
        var dir = root
        if let nb, !lone, let name = books.first(where: { $0.id == nb })?.name {
            dir = root.appendingPathComponent(freeName(safeFileName(name), "", &folders), isDirectory: true)
            try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        let attDir = dir.appendingPathComponent("attachments", isDirectory: true)
        var used = Set<String>(), usedFiles = Set<String>()
        var written: [String: String] = [:]   // blob to its name in this folder's attachments
        for n in list {
            for a in allFiles(n, atts) where written[a.blob] == nil {
                guard await SyncEngine.shared.fetchFull(a) else { out.missing += 1; continue }
                try? fm.createDirectory(at: attDir, withIntermediateDirectories: true)
                let name = freeName(safeFileName((a.name as NSString).deletingPathExtension), "." + a.ext, &usedFiles)
                guard (try? fm.copyItem(at: Attachments.fullURL(a), to: attDir.appendingPathComponent(name))) != nil else { out.missing += 1; continue }
                written[a.blob] = name
                out.files += 1
            }
            // Files that are on the note but not placed in its text are listed at the end, so nothing is left behind.
            let inText = blobsIn(n.body)
            var seen = Set<String>()
            let loose = atts.filter { $0.noteId == n.id && !inText.contains($0.blob) && seen.insert($0.blob).inserted }
            let body = ([n.body.trimmingCharacters(in: .newlines)] + loose.map { mediaMark($0.name, $0.file, $0.isImage) }).filter { !$0.isEmpty }.joined(separator: "\n\n")
            let doc = NoteDoc(title: n.title.trimmingCharacters(in: .whitespaces), body: linkOut(body, written), tags: n.tags.components(separatedBy: ","),
                              created: n.createdAt, updated: n.updatedAt, favorite: n.favorite, label: n.label, paper: n.paper, locked: n.locked, quick: n.quick)
            let shown = n.title.isEmpty ? (plainPreview(n.body).components(separatedBy: "\n").first { !$0.trimmingCharacters(in: .whitespaces).isEmpty } ?? "Untitled") : n.title
            var url = dir.appendingPathComponent(freeName(safeFileName(shown), ".md", &used))
            // Never writes over a file that is already in the folder.
            while fm.fileExists(atPath: url.path) { url = dir.appendingPathComponent(freeName(safeFileName(shown), ".md", &used)) }
            if (try? writeDoc(doc).write(to: url, atomically: true, encoding: .utf8)) != nil {
                try? fm.setAttributes([.creationDate: Dates.date(n.createdAt), .modificationDate: Dates.date(n.updatedAt)], ofItemAtPath: url.path)
                out.notes += 1
            }
        }
    }
    return out
}

private let textEnds: Set<String> = ["md", "markdown", "mdown", "txt", "text"]

/// Brings in Markdown files and whole folders: an export from this app, an Obsidian vault, or any folder of Markdown files.
func importNotes(_ picked: [URL], into notebook: String?, store: Store) async -> ExchangeResult {
    struct Found { var path: String; var url: URL }
    let fm = FileManager.default
    var out = ExchangeResult()
    var texts: [(Found, Bool, [Found])] = []   // file, whether it came with a folder, the files around it
    for u in picked {
        var isDir: ObjCBool = false
        fm.fileExists(atPath: u.path, isDirectory: &isDir)
        if !isDir.boolValue {
            // The files beside a single note are looked through too, for its pictures.
            let here = u.deletingLastPathComponent()
            let near = localFiles(here, depth: 2).filter { !textEnds.contains($0.1.pathExtension.lowercased()) }.map { Found(path: $0.0, url: $0.1) }
            texts.append((Found(path: u.lastPathComponent, url: u), false, near))
            continue
        }
        let all = localFiles(u, depth: 12).map { Found(path: $0.0, url: $0.1) }
        let others = all.filter { !textEnds.contains($0.url.pathExtension.lowercased()) }
        for f in all where textEnds.contains(f.url.pathExtension.lowercased()) { texts.append((f, true, others)) }
    }
    let (existing, books) = await MainActor.run { (store.notes, store.notebooks) }
    func key(_ t: String, _ b: String) -> String { t.trimmingCharacters(in: .whitespacesAndNewlines) + "\u{0}" + b.trimmingCharacters(in: .whitespacesAndNewlines) }
    var have = Set(existing.map { key($0.title, $0.body) })
    var folders: [String: String] = [:]
    for b in books { folders[b.name.lowercased()] = b.id }
    for (f, inFolder, others) in texts {
        guard let data = try? Data(contentsOf: f.url), data.count < 5_000_000, !data.prefix(4000).contains(0) else { continue }
        let d = readDoc(String(data: data, encoding: .utf8) ?? String(decoding: data, as: UTF8.self), f.url.deletingPathExtension().lastPathComponent)
        let id = UUID().uuidString
        let dir = (f.path as NSString).deletingLastPathComponent
        let body = NSMutableString(string: d.body)
        var files: [Attachment] = []
        for r in localRefs(d.body).reversed() {
            guard let p = resolveRef(r.path, dir, others.map { $0.path }), let hit = others.first(where: { $0.path == p }),
                  let a = Attachments.put(hit.url, noteId: id) else { out.missing += 1; continue }
            if !files.contains(where: { $0.blob == a.blob }) { files.append(a) }
            body.replaceCharacters(in: r.range, with: mediaMark(r.name, a.file, a.isImage))
        }
        let text = body as String
        if !have.insert(key(d.title, text)).inserted { out.skipped += 1; continue }
        let made = d.created ?? d.updated ?? nowMs()
        let folder = inFolder ? dir.components(separatedBy: "/").filter { !$0.isEmpty }.joined(separator: " / ") : ""
        let atts = files, known = folders[folder.lowercased()]
        let nb: String? = await MainActor.run {
            let nb = folder.isEmpty ? (inFolder ? nil : notebook) : (known ?? store.addNotebook(folder))
            store.bring(Note(id: id, title: d.title, body: text, notebookId: nb, label: d.label, paper: d.paper >= 0 ? d.paper : Int.random(in: 0..<Palette.paper.count),
                             favorite: d.favorite, quick: d.quick, trashedAt: nil, createdAt: made, updatedAt: max(d.updated ?? made, made),
                             locked: d.locked && Gate.available(), tags: d.tags.joined(separator: ", ")), atts)
            return nb
        }
        if !folder.isEmpty, let nb { folders[folder.lowercased()] = nb }
        out.notes += 1; out.files += files.count
    }
    await MainActor.run { store.finish() }
    return out
}

/// Every file under `root` as (path from root, address). Hidden folders such as .obsidian are skipped.
private func localFiles(_ root: URL, depth: Int) -> [(String, URL)] {
    var out: [(String, URL)] = []
    func walk(_ u: URL, _ path: String, _ left: Int) {
        guard left > 0, out.count < 20_000 else { return }
        let kids = (try? FileManager.default.contentsOfDirectory(at: u, includingPropertiesForKeys: [.isDirectoryKey], options: [.skipsHiddenFiles])) ?? []
        for k in kids {
            let p = path.isEmpty ? k.lastPathComponent : path + "/" + k.lastPathComponent
            if (try? k.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true { walk(k, p, left - 1) } else { out.append((p, k)) }
        }
    }
    walk(root, "", depth)
    return out
}

/// Asks for a folder and exports there.
func askAndExport(_ notes: [Note], store: Store) {
    let panel = NSOpenPanel()
    panel.canChooseFiles = false
    panel.canChooseDirectories = true
    panel.canCreateDirectories = true
    panel.prompt = "Export Here"
    panel.message = "Your notes are saved as Markdown with their pictures and files. The folder opens in Obsidian and similar apps."
    let go = {
        guard panel.runModal() == .OK, let dir = panel.url else { return }
        Task { let r = await exportNotes(notes, to: dir, store: store); await MainActor.run { tell(r.exported.0, r.exported.1) } }
    }
    // Exported files are not locked, so locked notes ask first.
    if notes.contains(where: { store.isLocked($0) }) && Gate.available() { Gate.require("Export locked notes", go) } else { go() }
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

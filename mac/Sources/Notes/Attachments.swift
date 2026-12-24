import SwiftUI
import AppKit
import PDFKit
import Vision
import CryptoKit
import UniformTypeIdentifiers

/// Pictures and PDFs on notes. Stored once per content (dedupe), pictures at most 2560 px, with a 320 px thumbnail.
enum Attachments {
    static var folder: URL {
        let u = GoogleConfig.folder.appendingPathComponent("attachments", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }
    static func fullURL(_ a: Attachment) -> URL { folder.appendingPathComponent("\(a.blob).\(a.ext)") }
    static func thumbURL(_ a: Attachment) -> URL { folder.appendingPathComponent("\(a.blob)-t.jpg") }

    static func formatSize(_ n: Int64) -> String {
        n < 1024 * 1024 ? "\(max(1, Int(n / 1024))) KB" : String(format: "%.1f MB", Double(n) / 1_048_576)
    }

    private static func jpeg(_ img: NSImage, maxSide: CGFloat, quality: Double) -> (Data, Int, Int)? {
        guard let rep = img.representations.first else { return nil }
        let w = CGFloat(rep.pixelsWide > 0 ? rep.pixelsWide : Int(img.size.width)), h = CGFloat(rep.pixelsHigh > 0 ? rep.pixelsHigh : Int(img.size.height))
        let k = min(1, maxSide / max(w, h))
        let nw = Int(w * k), nh = Int(h * k)
        guard let ctx = CGContext(data: nil, width: nw, height: nh, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue),
              let cg = img.cgImage(forProposedRect: nil, context: nil, hints: nil) else { return nil }
        ctx.setFillColor(NSColor.white.cgColor)
        ctx.fill(CGRect(x: 0, y: 0, width: nw, height: nh))
        ctx.interpolationQuality = .high
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: nw, height: nh))
        guard let out = ctx.makeImage() else { return nil }
        let data = NSBitmapImageRep(cgImage: out).representation(using: .jpeg, properties: [.compressionFactor: quality])
        return data.map { ($0, nw, nh) }
    }

    private static func recognise(_ cg: CGImage) -> String {
        var out = ""
        let req = VNRecognizeTextRequest { r, _ in
            out = (r.results as? [VNRecognizedTextObservation])?.compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n") ?? ""
        }
        req.recognitionLevel = .accurate
        try? VNImageRequestHandler(cgImage: cg).perform([req])
        return out
    }

    static let max = 50 * 1024 * 1024

    /// Adds any file to a note. `done` gets the attachment, or nil if the file is over 50 MB or could not be read.
    static func add(_ url: URL, noteId: String, store: Store, done: @escaping (Attachment?) -> Void = { _ in }) {
        DispatchQueue.global(qos: .userInitiated).async {
            let a = put(url, noteId: noteId)
            DispatchQueue.main.async {
                if let a { store.saveAttachment(a); readLater(a, store: store) }
                done(a)
            }
        }
    }

    /// Stores the file and its thumbnail on this Mac. Pictures are shrunk, animations and other files are kept as they are.
    static func put(_ url: URL, noteId: String) -> Attachment? {
        let v = try? url.resourceValues(forKeys: [.fileSizeKey, .isDirectoryKey])
        guard v?.isDirectory != true, (v?.fileSize ?? 0) <= max, let raw = try? Data(contentsOf: url) else { return nil }
        let type = UTType(filenameExtension: url.pathExtension)
        var stored = raw, w = 0, h = 0, pages = 0
        var ext = String(url.pathExtension.lowercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }.prefix(10))
        if ext.isEmpty { ext = "bin" }
        var mime = type?.preferredMIMEType ?? "application/octet-stream"
        var thumb: Data? = nil
        if ext == "pdf" {
            mime = "application/pdf"
            if let doc = PDFDocument(data: raw) {
                pages = doc.pageCount
                if let p = doc.page(at: 0) { thumb = jpeg(p.thumbnail(of: CGSize(width: 320, height: 420), for: .mediaBox), maxSide: 320, quality: 0.8)?.0 }
            }
        } else if type?.conforms(to: .image) == true, ext != "svg", let img = NSImage(data: raw), let big = jpeg(img, maxSide: 2560, quality: 0.85) {
            w = big.1; h = big.2
            if ext == "gif" { mime = "image/gif" } else { stored = big.0; ext = "jpg"; mime = "image/jpeg" }
            thumb = jpeg(img, maxSide: 480, quality: 0.8)?.0
        } else if mime.hasPrefix("image/") {
            mime = "application/octet-stream"   // a picture that cannot be read is kept as an ordinary file
        }
        let blob = SHA256.hash(data: stored).map { String(format: "%02x", $0) }.joined().prefix(24).description
        let a = Attachment(id: UUID().uuidString, noteId: noteId, blob: blob, name: url.lastPathComponent, mime: mime,
                           size: Int64(stored.count), pages: pages, w: w, h: h, ext: ext, updated: nowMs(), ocr: "")
        guard (try? stored.write(to: fullURL(a), options: .atomic)) != nil else { return nil }
        if let thumb { try? thumb.write(to: thumbURL(a)) }
        return a
    }

    /// Reading the text in a picture or PDF is slow, so it happens after the file shows.
    static func readLater(_ a: Attachment, store: Store) {
        guard a.isImage || a.isPdf else { return }
        DispatchQueue.global(qos: .utility).async {
            var ocr = ""
            if a.isPdf, let doc = PDFDocument(url: fullURL(a)) {
                var texts: [String] = []
                for i in 0..<min(doc.pageCount, 40) {
                    guard let p = doc.page(at: i) else { continue }
                    var t = p.string ?? ""
                    if t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        let img = p.thumbnail(of: CGSize(width: 1400, height: 1400 * p.bounds(for: .mediaBox).height / Swift.max(1, p.bounds(for: .mediaBox).width)), for: .mediaBox)
                        if let cg = img.cgImage(forProposedRect: nil, context: nil, hints: nil) { t = recognise(cg) }
                    }
                    texts.append(t)
                }
                ocr = texts.joined(separator: "\u{0C}")
            } else if a.isImage, let cg = NSImage(contentsOf: fullURL(a))?.cgImage(forProposedRect: nil, context: nil, hints: nil) { ocr = recognise(cg) }
            if ocr.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return }
            DispatchQueue.main.async {
                // Only if it is still there: it may have been removed meanwhile.
                guard var now = store.attachments.first(where: { $0.id == a.id }) else { return }
                now.ocr = String(ocr.prefix(60_000)); now.updated = nowMs()
                store.saveAttachment(now)
            }
        }
    }

    /// Saves a copy under its own name where the person chooses.
    static func saveAs(_ a: Attachment) {
        Task {
            guard await SyncEngine.shared.fetchFull(a) else { await MainActor.run { tell("This file could not be downloaded", "Check your connection and try again.") }; return }
            await MainActor.run {
                let p = NSSavePanel()
                p.nameFieldStringValue = (a.name as NSString).deletingPathExtension + "." + a.ext
                guard p.runModal() == .OK, let u = p.url else { return }
                try? FileManager.default.removeItem(at: u)
                do { try FileManager.default.copyItem(at: fullURL(a), to: u) } catch { tell("The file could not be saved", error.localizedDescription) }
            }
        }
    }

    /// The file under its own name, for apps that show the name.
    private static func named(_ a: Attachment) -> URL {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("Notes/\(a.blob)", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let u = dir.appendingPathComponent(safeFileName((a.name as NSString).deletingPathExtension) + "." + a.ext)
        if !FileManager.default.fileExists(atPath: u.path) { try? FileManager.default.copyItem(at: fullURL(a), to: u) }
        return FileManager.default.fileExists(atPath: u.path) ? u : fullURL(a)
    }

    static func sharable(_ list: [Attachment]) async -> [URL] {
        var out: [URL] = [], seen = Set<String>()
        for a in list where seen.insert(a.blob).inserted { if await SyncEngine.shared.fetchFull(a) { out.append(named(a)) } }
        return out
    }

    static func open(_ a: Attachment) {
        Task {
            if await SyncEngine.shared.fetchFull(a) { await MainActor.run { if !NSWorkspace.shared.open(named(a)) { tell("No app on this Mac opens this kind of file") } } }
            else { await MainActor.run { tell("This file could not be downloaded", "Check your connection and try again.") } }
        }
    }
}

/// Pictures and files that are on the note but not placed in its text, in a row above it.
struct AttachmentRow: View {
    @ObservedObject var store: Store
    let noteId: String
    var inText: Set<String> = []

    var body: some View {
        let list = store.attachments(of: noteId).filter { !inText.contains($0.blob) }
        if !list.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(list) { a in
                        Button(action: { Attachments.open(a) }) { tile(a) }
                            .buttonStyle(PressStyle())
                            .contextMenu {
                                Button("Open") { Attachments.open(a) }
                                Button("Save As\u{2026}") { Attachments.saveAs(a) }
                                Divider()
                                Button("Remove", role: .destructive) { store.removeAttachment(a) }
                            }
                    }
                }
                .padding(.vertical, 4)
            }
        }
    }

    @ViewBuilder private func tile(_ a: Attachment) -> some View {
        if !a.isImage {
            HStack(spacing: 11) {
                Text(a.ext.prefix(4).uppercased()).font(.system(size: a.ext.count > 3 ? 9.5 : 11, weight: .bold)).foregroundStyle(.white)
                    .frame(width: 38, height: 42).background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Color(nsColor: fileColor(a.ext))))
                VStack(alignment: .leading, spacing: 2) {
                    Text(a.name).font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.paperInk).lineLimit(1)
                    Text(fileLine(a)).font(.system(size: 11)).foregroundStyle(Palette.paperInk.opacity(0.65)).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 11).frame(width: 230, height: 64)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Palette.paperInk.opacity(0.08)))
        } else {
            Group {
                if let img = MediaCache.thumb(a) { Image(nsImage: img).resizable().scaledToFill() } else { Palette.paperInk.opacity(0.08) }
            }
            .frame(width: 112, height: 84).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }
}

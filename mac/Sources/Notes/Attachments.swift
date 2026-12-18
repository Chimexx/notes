import SwiftUI
import AppKit
import PDFKit
import Vision
import CryptoKit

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

    static func add(_ url: URL, noteId: String, store: Store) {
        DispatchQueue.global(qos: .utility).async {
            guard let raw = try? Data(contentsOf: url) else { return }
            let pdf = url.pathExtension.lowercased() == "pdf"
            var stored = raw, ext = "pdf", mime = "application/pdf", w = 0, h = 0, pages = 0, ocr = ""
            var thumb: Data? = nil
            if pdf {
                guard let doc = PDFDocument(data: raw) else { return }
                pages = doc.pageCount
                var texts: [String] = []
                for i in 0..<min(pages, 40) {
                    guard let p = doc.page(at: i) else { continue }
                    var t = p.string ?? ""
                    if t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        let img = p.thumbnail(of: CGSize(width: 1400, height: 1400 * p.bounds(for: .mediaBox).height / max(1, p.bounds(for: .mediaBox).width)), for: .mediaBox)
                        if let cg = img.cgImage(forProposedRect: nil, context: nil, hints: nil) { t = recognise(cg) }
                    }
                    texts.append(t)
                }
                ocr = texts.joined(separator: "\u{0C}")
                if let p = doc.page(at: 0), let t = jpeg(p.thumbnail(of: CGSize(width: 320, height: 420), for: .mediaBox), maxSide: 320, quality: 0.8) { thumb = t.0 }
            } else {
                guard let img = NSImage(data: raw), let big = jpeg(img, maxSide: 2560, quality: 0.85) else { return }
                stored = big.0; w = big.1; h = big.2; ext = "jpg"; mime = "image/jpeg"
                if let cg = NSImage(data: big.0)?.cgImage(forProposedRect: nil, context: nil, hints: nil) { ocr = recognise(cg) }
                thumb = jpeg(img, maxSide: 320, quality: 0.8)?.0
            }
            let blob = SHA256.hash(data: stored).map { String(format: "%02x", $0) }.joined().prefix(24).description
            let a = Attachment(id: UUID().uuidString, noteId: noteId, blob: blob, name: url.lastPathComponent, mime: mime,
                               size: Int64(stored.count), pages: pages, w: w, h: h, ext: ext, updated: nowMs(), ocr: ocr)
            try? stored.write(to: fullURL(a))
            if let thumb { try? thumb.write(to: thumbURL(a)) }
            DispatchQueue.main.async { store.saveAttachment(a) }
        }
    }

    static func open(_ a: Attachment) {
        Task {
            if await SyncEngine.shared.fetchFull(a) { await MainActor.run { _ = NSWorkspace.shared.open(fullURL(a)) } }
        }
    }
}

/// The pictures and PDFs of one note, shown above its text.
struct AttachmentRow: View {
    @ObservedObject var store: Store
    let noteId: String

    var body: some View {
        let list = store.attachments(of: noteId)
        if !list.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(list) { a in
                        Button(action: { Attachments.open(a) }) { tile(a) }
                            .buttonStyle(PressStyle())
                            .contextMenu { Button("Remove") { store.removeAttachment(a) } }
                    }
                }
                .padding(.vertical, 4)
            }
        }
    }

    @ViewBuilder private func tile(_ a: Attachment) -> some View {
        if a.isPdf {
            HStack(spacing: 10) {
                Text("PDF").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                    .padding(.horizontal, 6).frame(height: 22).background(RoundedRectangle(cornerRadius: 6).fill(Color(hex: 0xCF4141)))
                VStack(alignment: .leading, spacing: 2) {
                    Text(a.name).font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.paperInk).lineLimit(1)
                    Text("\(a.pages) \(a.pages == 1 ? "page" : "pages"), \(Attachments.formatSize(a.size))")
                        .font(.system(size: 11)).foregroundStyle(Palette.cardText)
                }
            }
            .padding(.horizontal, 12).frame(width: 220, height: 64)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.black.opacity(0.06)))
        } else {
            Group {
                if let img = NSImage(contentsOf: Attachments.thumbURL(a)) {
                    Image(nsImage: img).resizable().scaledToFill()
                } else {
                    Color.black.opacity(0.08)
                }
            }
            .frame(width: 112, height: 84).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }
}

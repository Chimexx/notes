import SwiftUI
import AppKit
import UniformTypeIdentifiers

// Pictures, files and link cards inside a note's text. The text keeps its line; these are drawn over the room it leaves.

/// Pictures and link details already loaded, so scrolling and typing never make them flicker. Used on the main thread.
enum MediaCache {
    private static let pictures: NSCache<NSString, NSImage> = { let c = NSCache<NSString, NSImage>(); c.countLimit = 60; return c }()
    private static var busy = Set<String>()
    private static var links: [String: LinkPreviews.Info] = [:]
    private static var asked = Set<String>()

    /// The small picture used on cards and in lists.
    static func thumb(_ a: Attachment) -> NSImage? {
        let k = "t-" + a.blob as NSString
        if let p = pictures.object(forKey: k) { return p }
        guard let p = NSImage(contentsOf: Attachments.thumbURL(a)) else { return nil }
        pictures.setObject(p, forKey: k)
        return p
    }

    /// The full picture, or its thumbnail while the full one loads. `ready` runs when something better has arrived.
    static func picture(_ a: Attachment, ready: @escaping () -> Void) -> NSImage? {
        if let p = pictures.object(forKey: a.blob as NSString) { return p }
        if busy.insert(a.blob).inserted {
            Task {
                var img: NSImage? = nil
                if await SyncEngine.shared.fetchFull(a) { img = NSImage(contentsOf: Attachments.fullURL(a)) }
                let got = img
                await MainActor.run {
                    if let got { pictures.setObject(got, forKey: a.blob as NSString); ready() }
                    else { DispatchQueue.main.asyncAfter(deadline: .now() + 20) { busy.remove(a.blob) } }
                    if got != nil { busy.remove(a.blob) }
                }
            }
        }
        return thumb(a)
    }

    static func link(_ url: String, lookUp: Bool, ready: @escaping () -> Void) -> LinkPreviews.Info? {
        if let i = links[url] { return i }
        if lookUp && asked.insert(url).inserted {
            Task { if let i = await LinkPreviews.load(url) { await MainActor.run { links[url] = i; ready() } } }
        }
        return nil
    }
}

/// One line drawn as a picture or card.
struct MediaBox {
    var md: Media
    var att: Attachment?
    var image: Bool
    var height: CGFloat
    static let gap: CGFloat = 12

    init(_ md: Media, _ att: Attachment?, image: Bool, width: CGFloat) {
        self.md = md; self.att = att; self.image = image
        if md.blob == nil { height = 72 + Self.gap }
        else if image, let a = att, a.w > 0, a.h > 0 { height = Self.fit(a, width).height + Self.gap }
        else { height = 60 + Self.gap }
    }

    static func fit(_ a: Attachment, _ width: CGFloat) -> NSSize {
        let w = CGFloat(a.w), h = CGFloat(a.h)
        let k = min(1, width / w, 460 / h)
        return NSSize(width: (w * k).rounded(), height: max(24, (h * k).rounded()))
    }

    /// Where it is drawn inside its line's rectangle.
    func rect(in line: NSRect) -> NSRect {
        let r = line.insetBy(dx: 0, dy: Self.gap / 2)
        if image, let a = att, a.w > 0, a.h > 0 { return NSRect(origin: r.origin, size: Self.fit(a, line.width)) }
        return NSRect(x: r.minX, y: r.minY, width: min(r.width, 480), height: r.height)
    }

    private func write(_ s: String, _ r: NSRect, size: CGFloat, weight: NSFont.Weight, color: NSColor, lines: Int = 1, center: Bool = false) {
        let p = NSMutableParagraphStyle()
        p.lineBreakMode = lines == 1 ? .byTruncatingTail : .byWordWrapping
        p.alignment = center ? .center : .natural
        NSAttributedString(string: s, attributes: [.font: NSFont.systemFont(ofSize: size, weight: weight), .foregroundColor: color, .paragraphStyle: p])
            .draw(with: r, options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine])
    }

    func draw(in line: NSRect, lookUp: Bool, ready: @escaping () -> Void) {
        let r = rect(in: line)
        let ink = editorInk
        NSGraphicsContext.saveGraphicsState()
        defer { NSGraphicsContext.restoreGraphicsState() }
        NSBezierPath(roundedRect: r, xRadius: 13, yRadius: 13).addClip()
        ink.withAlphaComponent(0.075).setFill()
        r.fill()
        if md.blob == nil {
            let info = MediaCache.link(md.url, lookUp: lookUp, ready: ready)
            let host = hostOf(md.url)
            let side = NSRect(x: r.minX, y: r.minY, width: info?.picture == nil ? r.height : r.height * 1.45, height: r.height)
            NSColor(hex: 0x257DE0).withAlphaComponent(0.16).setFill()
            side.fill()
            if let p = info?.picture { Self.fill(p, side) }
            else { write(String(host.prefix(1)).uppercased(), NSRect(x: side.minX, y: side.midY - 15, width: side.width, height: 30), size: 24, weight: .bold, color: NSColor(hex: 0x257DE0), center: true) }
            let x = side.maxX + 14, w = r.maxX - x - 14
            let title = info.map { $0.title.isEmpty ? "Open link" : $0.title } ?? "Open link"
            let site = info.map { $0.site.isEmpty || $0.site.lowercased() == host ? host : "\($0.site), \(host)" } ?? host
            let two = (title as NSString).size(withAttributes: [.font: NSFont.systemFont(ofSize: 14, weight: .semibold)]).width > w
            write(title, NSRect(x: x, y: r.minY + (two ? 8 : 16), width: w, height: two ? 36 : 18), size: 14, weight: .semibold, color: ink, lines: 2)
            write(site, NSRect(x: x, y: r.minY + (two ? 46 : 37), width: w, height: 16), size: 12, weight: .regular, color: ink.withAlphaComponent(0.65))
        } else if image, let a = att, a.w > 0 {
            if let p = MediaCache.picture(a, ready: ready) { p.draw(in: r, from: .zero, operation: .sourceOver, fraction: 1, respectFlipped: true, hints: [.interpolation: NSImageInterpolation.high.rawValue]) }
        } else {
            let ext = att?.ext ?? md.url.components(separatedBy: ".").last ?? ""
            let tile = NSRect(x: r.minX + 10, y: r.midY - 21, width: 38, height: 42)
            fileColor(ext).setFill()
            NSBezierPath(roundedRect: tile, xRadius: 8, yRadius: 8).fill()
            write(String(ext.prefix(4)).uppercased(), NSRect(x: tile.minX, y: tile.midY - 7, width: tile.width, height: 14), size: ext.count > 3 ? 9.5 : 11, weight: .bold, color: .white, center: true)
            let x = tile.maxX + 12, w = r.maxX - x - 12
            write(att?.name ?? md.name, NSRect(x: x, y: r.minY + 12, width: w, height: 18), size: 14, weight: .semibold, color: ink)
            write(att.map(fileLine) ?? "Waiting for this file to sync", NSRect(x: x, y: r.minY + 31, width: w, height: 16), size: 12, weight: .regular, color: ink.withAlphaComponent(0.65))
        }
    }

    private static func fill(_ p: NSImage, _ r: NSRect) {
        guard p.size.width > 0, p.size.height > 0 else { return }
        NSGraphicsContext.saveGraphicsState()
        NSBezierPath(rect: r).addClip()
        let k = max(r.width / p.size.width, r.height / p.size.height)
        let s = NSSize(width: p.size.width * k, height: p.size.height * k)
        p.draw(in: NSRect(x: r.midX - s.width / 2, y: r.midY - s.height / 2, width: s.width, height: s.height), from: .zero, operation: .sourceOver, fraction: 1, respectFlipped: true, hints: nil)
        NSGraphicsContext.restoreGraphicsState()
    }
}

func fileLine(_ a: Attachment) -> String {
    a.isPdf && a.pages > 0 ? "\(a.pages) \(a.pages == 1 ? "page" : "pages"), \(Attachments.formatSize(a.size))" : "\(a.ext.uppercased()), \(Attachments.formatSize(a.size))"
}

func fileColor(_ ext: String) -> NSColor {
    switch ext {
    case "pdf": return NSColor(hex: 0xCF4141)
    case "doc", "docx", "odt", "rtf", "pages", "txt", "md": return NSColor(hex: 0x257DE0)
    case "xls", "xlsx", "csv", "ods", "numbers": return NSColor(hex: 0x2F9155)
    case "ppt", "pptx", "odp", "key": return NSColor(hex: 0xE2791B)
    case "mp3", "m4a", "wav", "ogg", "aac", "flac", "opus", "mp4", "mov", "mkv", "webm", "3gp": return NSColor(hex: 0x8352C6)
    default: return NSColor(hex: 0x6B7584)
    }
}

/// The files on a pasteboard: copied or dragged files, or a picture copied from another app.
func filesOn(_ pb: NSPasteboard) -> [URL] {
    if let u = pb.readObjects(forClasses: [NSURL.self], options: [.urlReadingFileURLsOnly: true]) as? [URL], !u.isEmpty { return u }
    guard pb.string(forType: .string) == nil else { return [] }
    var data = pb.data(forType: .png)
    if data == nil, let t = pb.data(forType: .tiff), let rep = NSBitmapImageRep(data: t) { data = rep.representation(using: .png, properties: [:]) }
    guard let data else { return [] }
    let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd HHmmss"
    let url = FileManager.default.temporaryDirectory.appendingPathComponent("Picture \(f.string(from: Date())).png")
    return (try? data.write(to: url)) == nil ? [] : [url]
}

/// A short message about something that finished or went wrong.
func tell(_ title: String, _ text: String = "") {
    let a = NSAlert()
    a.messageText = title
    a.informativeText = text
    if let w = NSApp.keyWindow { a.beginSheetModal(for: w) } else { a.runModal() }
}

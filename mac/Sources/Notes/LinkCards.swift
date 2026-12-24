import SwiftUI
import AppKit
import CryptoKit

/// Reads the title and picture of a linked page, straight from its site. Results stay in this Mac's cache and are
/// never synced. A page that gives nothing is asked again after a day.
enum LinkPreviews {
    struct Info { var title: String; var site: String; var picture: NSImage? }

    private static var folder: URL {
        let u = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("Notes/links", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }

    static func load(_ url: String) async -> Info? {
        let key = SHA256.hash(data: Data(url.utf8)).map { String(format: "%02x", $0) }.joined().prefix(32)
        let note = folder.appendingPathComponent("\(key).json"), pic = folder.appendingPathComponent("\(key).img")
        if let d = try? Data(contentsOf: note), let had = try? JSONDecoder().decode(PageInfo.self, from: d) {
            let made = (try? FileManager.default.attributesOfItem(atPath: note.path)[.modificationDate]) as? Date ?? .distantPast
            if !had.title.isEmpty || FileManager.default.fileExists(atPath: pic.path) || Date().timeIntervalSince(made) < 86_400 { return info(had, pic) }
        }
        guard let (data, resp) = await get(url, limit: 768 * 1024, accept: "text/html,application/xhtml+xml,image/*") else { return nil }
        let final = resp.url ?? URL(string: url)!
        var page: PageInfo
        if (resp.mimeType ?? "").hasPrefix("image/") {
            page = PageInfo(title: final.lastPathComponent, site: "", image: final.absoluteString)
        } else {
            var enc = String.Encoding.utf8
            if let name = resp.textEncodingName {
                let cf = CFStringConvertIANACharSetNameToEncoding(name as CFString)
                if cf != kCFStringEncodingInvalidId { enc = String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(cf)) }
            }
            page = parsePage(String(data: data, encoding: enc) ?? String(decoding: data, as: UTF8.self), final.absoluteString)
        }
        if !page.image.isEmpty, let u = URL(string: page.image, relativeTo: final), let (img, _) = await get(u.absoluteString, limit: 6 * 1024 * 1024, accept: "image/*"),
           let i = NSImage(data: img), i.size.width >= 32, i.size.height >= 32 { try? img.write(to: pic) }
        try? JSONEncoder().encode(page).write(to: note)
        return info(page, pic)
    }

    private static func info(_ p: PageInfo, _ pic: URL) -> Info { Info(title: p.title, site: p.site, picture: NSImage(contentsOf: pic)) }

    /// Fetches at most `limit` bytes over https.
    private static func get(_ url: String, limit: Int, accept: String) async -> (Data, URLResponse)? {
        guard let u = URL(string: url.replacingOccurrences(of: "(?i)^http://", with: "https://", options: .regularExpression)), u.scheme?.lowercased() == "https" else { return nil }
        var r = URLRequest(url: u, timeoutInterval: 8)
        r.setValue("Mozilla/5.0 (compatible; NotesLinkPreview/1.0)", forHTTPHeaderField: "User-Agent")
        r.setValue(accept, forHTTPHeaderField: "Accept")
        guard let (bytes, resp) = try? await URLSession.shared.bytes(for: r), let h = resp as? HTTPURLResponse, (200..<300).contains(h.statusCode) else { return nil }
        var d = Data()
        do { for try await b in bytes { d.append(b); if d.count >= limit { break } } } catch { return nil }
        return (d, resp)
    }
}

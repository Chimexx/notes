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

/// A linked page: its picture, title and site. Clicking opens it.
private struct LinkCard: View {
    let url: String
    let lookUp: Bool
    @Local private var info: LinkPreviews.Info? = nil

    var body: some View {
        let host = hostOf(url)
        let title = info?.title ?? "", site = info?.site ?? ""
        return Button(action: { if canOpen(url), let u = URL(string: url) { NSWorkspace.shared.open(u) } }) {
            HStack(spacing: 0) {
                ZStack {
                    Palette.blue.opacity(0.16)
                    if let p = info?.picture { Image(nsImage: p).resizable().scaledToFill() }
                    else { Text(host.prefix(1).uppercased()).font(.system(size: 24, weight: .bold)).foregroundStyle(Palette.blue) }
                }
                .frame(width: info?.picture == nil ? 72 : 104, height: 72).clipped()
                VStack(alignment: .leading, spacing: 3) {
                    Text(title.isEmpty ? "Open link" : title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.paperInk).lineLimit(2)
                    Text(site.isEmpty || site.lowercased() == host ? host : "\(site), \(host)").font(.system(size: 12)).foregroundStyle(Palette.paperInk.opacity(0.65)).lineLimit(1)
                }
                .multilineTextAlignment(.leading).padding(.horizontal, 14)
                Spacer(minLength: 0)
            }
            .frame(maxWidth: 460, alignment: .leading).frame(height: 72)
            .background(Palette.paperInk.opacity(0.08))
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle()).help(url)
        .task(id: url) { if lookUp { let i = await LinkPreviews.load(url); info = i } }
    }
}

/// Cards for the links that stand on their own line in a note. A locked note's links are not looked up.
struct LinkCards: View {
    let text: String
    var lookUp = true
    var body: some View {
        let urls = cardLinks(text)
        if !urls.isEmpty {
            VStack(alignment: .leading, spacing: 8) { ForEach(urls, id: \.self) { LinkCard(url: $0, lookUp: lookUp) } }
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

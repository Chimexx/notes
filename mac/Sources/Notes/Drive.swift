import Foundation

enum SyncError: Error, LocalizedError {
    case authExpired
    case http(Int, String)
    case message(String)
    var errorDescription: String? {
        switch self {
        case .authExpired: return "Sign-in expired"
        case .http(let c, let m): return "Drive error \(c): \(m)"
        case .message(let m): return m
        }
    }
}

struct RFile { let id: String; let name: String; let modified: String }

private func enc(_ s: String) -> String {
    s.addingPercentEncoding(withAllowedCharacters: CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")) ?? s
}

/// Minimal Google Drive v3 client.
final class DriveClient {
    let token: String
    init(token: String) { self.token = token }

    private func call(_ method: String, _ url: String, contentType: String? = nil, body: Data? = nil) async throws -> Data {
        var req = URLRequest(url: URL(string: url)!)
        req.httpMethod = method
        req.timeoutInterval = 30
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        if let body {
            req.httpBody = body
            req.setValue(contentType ?? "application/json", forHTTPHeaderField: "Content-Type")
        }
        let (data, resp) = try await URLSession.shared.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 { throw SyncError.authExpired }
        guard (200..<300).contains(code) else {
            throw SyncError.http(code, String(String(data: data, encoding: .utf8)?.prefix(200) ?? ""))
        }
        return data
    }

    private func json(_ d: Data) throws -> [String: Any] {
        (try JSONSerialization.jsonObject(with: d) as? [String: Any]) ?? [:]
    }

    func folderId() async throws -> String {
        let q = "name = 'Notes' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        let d = try await call("GET", "https://www.googleapis.com/drive/v3/files?q=\(enc(q))&fields=files(id)&pageSize=1")
        if let files = try json(d)["files"] as? [[String: Any]], let id = files.first?["id"] as? String { return id }
        let meta = try JSONSerialization.data(withJSONObject: ["name": "Notes", "mimeType": "application/vnd.google-apps.folder"])
        let c = try await call("POST", "https://www.googleapis.com/drive/v3/files?fields=id", body: meta)
        guard let id = try json(c)["id"] as? String else { throw SyncError.message("Could not create the Notes folder") }
        return id
    }

    /// False when the folder is in Drive's trash or gone for good.
    func alive(_ id: String) async throws -> Bool {
        do { return try json(try await call("GET", "https://www.googleapis.com/drive/v3/files/\(id)?fields=trashed"))["trashed"] as? Bool != true }
        catch SyncError.http(let c, _) where c == 404 { return false }
    }

    func list(folder: String) async throws -> [RFile] {
        var out: [RFile] = []
        var page: String? = nil
        repeat {
            let q = "'\(folder)' in parents and trashed = false"
            var url = "https://www.googleapis.com/drive/v3/files?q=\(enc(q))&fields=nextPageToken,files(id,name,modifiedTime)&pageSize=1000"
            if let page { url += "&pageToken=\(enc(page))" }
            let j = try json(try await call("GET", url))
            for f in (j["files"] as? [[String: Any]]) ?? [] {
                if let id = f["id"] as? String, let name = f["name"] as? String, let m = f["modifiedTime"] as? String {
                    out.append(RFile(id: id, name: name, modified: m))
                }
            }
            page = j["nextPageToken"] as? String
        } while page != nil
        return out
    }

    func download(_ id: String) async throws -> String {
        let d = try await call("GET", "https://www.googleapis.com/drive/v3/files/\(id)?alt=media")
        return String(decoding: d, as: UTF8.self)
    }

    func downloadBytes(_ id: String) async throws -> Data {
        try await call("GET", "https://www.googleapis.com/drive/v3/files/\(id)?alt=media")
    }

    func createBytes(folder: String, name: String, data: Data, mime: String) async throws -> RFile {
        let b = "notes_boundary_7f3a"
        let meta = String(data: try JSONSerialization.data(withJSONObject: ["name": name, "parents": [folder]]), encoding: .utf8) ?? "{}"
        var body = Data("--\(b)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n\(meta)\r\n--\(b)\r\nContent-Type: \(mime)\r\n\r\n".utf8)
        body.append(data)
        body.append(Data("\r\n--\(b)--".utf8))
        let d = try await call("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime",
                               contentType: "multipart/related; boundary=\(b)", body: body)
        let j = try json(d)
        return RFile(id: j["id"] as? String ?? "", name: name, modified: j["modifiedTime"] as? String ?? "")
    }

    func create(folder: String, name: String, content: String, mime: String = "text/markdown") async throws -> RFile {
        let b = "notes_boundary_7f3a"
        let meta = String(data: try JSONSerialization.data(withJSONObject: ["name": name, "parents": [folder]]), encoding: .utf8) ?? "{}"
        let body = "--\(b)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n\(meta)\r\n--\(b)\r\nContent-Type: \(mime); charset=UTF-8\r\n\r\n\(content)\r\n--\(b)--"
        let d = try await call("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime",
                               contentType: "multipart/related; boundary=\(b)", body: Data(body.utf8))
        let j = try json(d)
        return RFile(id: j["id"] as? String ?? "", name: name, modified: j["modifiedTime"] as? String ?? "")
    }

    func update(id: String, name: String, content: String, mime: String = "text/markdown") async throws -> RFile {
        let d = try await call("PATCH", "https://www.googleapis.com/upload/drive/v3/files/\(id)?uploadType=media&fields=id,modifiedTime",
                               contentType: "\(mime); charset=UTF-8", body: Data(content.utf8))
        let j = try json(d)
        return RFile(id: j["id"] as? String ?? id, name: name, modified: j["modifiedTime"] as? String ?? "")
    }

    func delete(_ id: String) async throws {
        do { _ = try await call("DELETE", "https://www.googleapis.com/drive/v3/files/\(id)") }
        catch SyncError.http(let code, _) where code == 404 { }
    }
}

/// Note <-> Markdown file mapping. See shared/SYNC_FORMAT.md.
enum NoteFile {
    private static func quote(_ s: String) -> String {
        guard let d = try? JSONSerialization.data(withJSONObject: s, options: [.fragmentsAllowed]),
              let q = String(data: d, encoding: .utf8) else { return "\"\"" }
        return q
    }

    static func format(_ n: Note) -> String {
        var s = "---\n"
        s += "title: \(quote(n.title))\n"
        s += "notebook: \(n.notebookId ?? "")\n"
        s += "label: \(n.label)\n"
        s += "paper: \(n.paper)\n"
        s += "favorite: \(n.favorite)\n"
        s += "quick: \(n.quick)\n"
        s += "locked: \(n.locked)\n"
        s += "tags: \(n.tags)\n"
        s += "trashed: \(n.trashedAt.map(String.init) ?? "")\n"
        s += "created: \(n.createdAt)\n"
        s += "updated: \(n.updatedAt)\n"
        s += "---\n\n"
        return s + n.body
    }

    static func parse(id: String, text: String) -> Note? {
        guard text.hasPrefix("---\n"), let end = text.range(of: "\n---\n", range: text.index(text.startIndex, offsetBy: 3)..<text.endIndex) else { return nil }
        let head = String(text[text.index(text.startIndex, offsetBy: 4)..<end.lowerBound])
        var body = String(text[end.upperBound...])
        if body.hasPrefix("\n") { body.removeFirst() }
        var m: [String: String] = [:]
        for line in head.components(separatedBy: "\n") {
            if let i = line.firstIndex(of: ":") {
                let k = line[..<i].trimmingCharacters(in: .whitespaces)
                let v = line[line.index(after: i)...].trimmingCharacters(in: .whitespaces)
                m[k] = v
            }
        }
        var title = m["title"] ?? ""
        if title.hasPrefix("\""), let o = try? JSONSerialization.jsonObject(with: Data(title.utf8), options: [.fragmentsAllowed]) as? String {
            title = o
        }
        let now = nowMs()
        return Note(
            id: id, title: title, body: body,
            notebookId: (m["notebook"] ?? "").isEmpty ? nil : m["notebook"],
            label: Int(m["label"] ?? "") ?? 0, paper: Int(m["paper"] ?? "") ?? 0,
            favorite: m["favorite"] == "true", quick: m["quick"] == "true",
            trashedAt: Int64(m["trashed"] ?? ""),
            createdAt: Int64(m["created"] ?? "") ?? now, updatedAt: Int64(m["updated"] ?? "") ?? now,
            locked: m["locked"] == "true", tags: m["tags"] ?? "")
    }
}

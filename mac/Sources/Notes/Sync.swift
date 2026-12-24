import Foundation
import Network
import CryptoKit
import AppKit

/// Reads the OAuth client from ~/Library/Application Support/Notes/google-client.json
/// {"client_id": "...", "client_secret": "..."}   (a Desktop-app client from Google Cloud)
enum GoogleConfig {
    static var folder: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Notes", isDirectory: true)
    }
    static func load() -> (id: String, secret: String)? {
        guard let d = try? Data(contentsOf: folder.appendingPathComponent("google-client.json")),
              let root = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return nil }
        // Accepts both the short form and the file Google lets you download (wrapped in "installed").
        let j = (root["installed"] as? [String: Any]) ?? root
        guard let id = j["client_id"] as? String, let secret = j["client_secret"] as? String,
              !id.isEmpty else { return nil }
        return (id, secret)
    }
}

/// Receives Google's redirect on http://127.0.0.1:<port>.
final class Loopback {
    private var listener: NWListener?
    var onParams: (([String: String]) -> Void)?

    func start(ready: @escaping (UInt16) -> Void) throws {
        let l = try NWListener(using: .tcp, on: .any)
        listener = l
        l.stateUpdateHandler = { state in
            if case .ready = state, let p = l.port { ready(p.rawValue) }
        }
        l.newConnectionHandler = { [weak self] conn in
            conn.start(queue: .global())
            conn.receive(minimumIncompleteLength: 1, maximumLength: 8192) { data, _, _, _ in
                var params: [String: String] = [:]
                if let d = data, let s = String(data: d, encoding: .utf8),
                   let line = s.components(separatedBy: "\r\n").first {
                    let parts = line.split(separator: " ")
                    if parts.count > 1, let comps = URLComponents(string: "http://127.0.0.1" + String(parts[1])) {
                        for q in comps.queryItems ?? [] { params[q.name] = q.value ?? "" }
                    }
                }
                let html = "<html><body style='font-family:-apple-system;text-align:center;padding-top:90px'><h2>Signed in</h2><p>You can close this tab and go back to Notes.</p></body></html>"
                let resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: \(html.utf8.count)\r\nConnection: close\r\n\r\n" + html
                conn.send(content: resp.data(using: .utf8), completion: .contentProcessed { _ in conn.cancel() })
                if params["code"] != nil || params["error"] != nil {
                    self?.onParams?(params)
                    self?.listener?.cancel()
                }
            }
        }
        l.start(queue: .global())
    }

    func stop() { listener?.cancel() }
}

final class SyncEngine: ObservableObject {
    static let shared = SyncEngine()

    @Published var status = "Not signed in"
    @Published var email: String? = nil
    @Published var signedIn = false
    @Published var syncing = false
    @Published var configMissing = false

    weak var store: Store?
    private var refreshToken: String?
    private var accessToken: String?
    private var expiry = Date.distantPast
    private var running = false
    private var debounce: DispatchWorkItem?
    private var timer: Timer?

    private var tokenFile: URL { GoogleConfig.folder.appendingPathComponent("google-token.json") }

    private init() {
        if let d = try? Data(contentsOf: tokenFile),
           let j = try? JSONSerialization.jsonObject(with: d) as? [String: Any],
           let r = j["refresh_token"] as? String {
            refreshToken = r
            email = j["email"] as? String
            signedIn = true
            status = "Waiting to sync"
        }
        DispatchQueue.main.async { self.startTimer() }
    }

    private func post(_ f: @escaping () -> Void) {
        if Thread.isMainThread { f() } else { DispatchQueue.main.async(execute: f) }
    }

    private func startTimer() {
        timer = Timer.scheduledTimer(withTimeInterval: 15, repeats: true) { [weak self] _ in self?.syncNow() }
        syncNow()
    }

    /// Called after every local edit: upload about 2 seconds later.
    func kick() {
        guard signedIn else { return }
        debounce?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.syncNow() }
        debounce = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 2, execute: w)
    }

    // MARK: sign in

    func signIn() {
        guard let cfg = GoogleConfig.load() else {
            post { self.configMissing = true; self.status = "Add google-client.json first" }
            return
        }
        post { self.configMissing = false; self.status = "Waiting for Google…" }
        Task.detached { [weak self] in
            guard let self else { return }
            do { try await self.runSignIn(cfg.id, cfg.secret) }
            catch { self.post { self.status = "Sign-in failed: \(error.localizedDescription)" } }
        }
    }

    private func b64url(_ d: Data) -> String {
        d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    private func runSignIn(_ clientId: String, _ secret: String) async throws {
        let verifier = b64url(Data((0..<48).map { _ in UInt8.random(in: 0...255) }))
        let challenge = b64url(Data(SHA256.hash(data: Data(verifier.utf8))))
        let state = b64url(Data((0..<16).map { _ in UInt8.random(in: 0...255) }))
        let server = Loopback()
        var redirect = ""
        let params: [String: String] = try await withCheckedThrowingContinuation { cont in
            var done = false
            let finish: (Result<[String: String], Error>) -> Void = { r in
                DispatchQueue.main.async {
                    if done { return }
                    done = true
                    cont.resume(with: r)
                }
            }
            server.onParams = { p in finish(.success(p)) }
            do {
                try server.start { port in
                    redirect = "http://127.0.0.1:\(port)"
                    var c = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
                    c.queryItems = [
                        .init(name: "client_id", value: clientId),
                        .init(name: "redirect_uri", value: redirect),
                        .init(name: "response_type", value: "code"),
                        .init(name: "scope", value: "https://www.googleapis.com/auth/drive.file email"),
                        .init(name: "code_challenge", value: challenge),
                        .init(name: "code_challenge_method", value: "S256"),
                        .init(name: "state", value: state),
                        .init(name: "access_type", value: "offline"),
                        .init(name: "prompt", value: "consent"),
                    ]
                    DispatchQueue.main.async { NSWorkspace.shared.open(c.url!) }
                }
            } catch { finish(.failure(error)) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 180) {
                server.stop()
                finish(.failure(SyncError.message("Timed out waiting for Google")))
            }
        }
        guard params["state"] == state else { throw SyncError.message("Sign-in was not confirmed") }
        guard let code = params["code"] else { throw SyncError.message(params["error"] ?? "Cancelled") }
        let tok = try await tokenRequest([
            "code": code, "client_id": clientId, "client_secret": secret, "redirect_uri": redirect,
            "grant_type": "authorization_code", "code_verifier": verifier,
        ])
        guard let refresh = tok["refresh_token"] as? String, let access = tok["access_token"] as? String else {
            throw SyncError.message("Google did not return a refresh token")
        }
        var mail: String? = nil
        if let idt = tok["id_token"] as? String {
            let parts = idt.split(separator: ".")
            if parts.count > 1 {
                var p = String(parts[1]).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
                while p.count % 4 != 0 { p += "=" }
                if let d = Data(base64Encoded: p), let j = try? JSONSerialization.jsonObject(with: d) as? [String: Any] { mail = j["email"] as? String }
            }
        }
        self.refreshToken = refresh
        self.accessToken = access
        self.expiry = Date().addingTimeInterval((tok["expires_in"] as? Double) ?? 3000)
        try? FileManager.default.createDirectory(at: GoogleConfig.folder, withIntermediateDirectories: true)
        let data = try JSONSerialization.data(withJSONObject: ["refresh_token": refresh, "email": mail ?? ""])
        try data.write(to: tokenFile, options: .atomic)
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: tokenFile.path)
        post { self.email = mail; self.signedIn = true; self.status = "Syncing…" }
        syncNow()
    }

    private func tokenRequest(_ form: [String: String]) async throws -> [String: Any] {
        var req = URLRequest(url: URL(string: "https://oauth2.googleapis.com/token")!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        let allowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        req.httpBody = form.map { "\($0.key)=\($0.value.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")" }
            .joined(separator: "&").data(using: .utf8)
        let (data, resp) = try await URLSession.shared.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        let j = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        if code == 400, (j["error"] as? String) == "invalid_grant" { throw SyncError.authExpired }
        guard code == 200 else { throw SyncError.message("Google said \(code): \((j["error_description"] as? String) ?? (j["error"] as? String) ?? "")") }
        return j
    }

    private func validToken() async throws -> String {
        if let t = accessToken, expiry > Date().addingTimeInterval(60) { return t }
        guard let cfg = GoogleConfig.load(), let r = refreshToken else { throw SyncError.authExpired }
        let j = try await tokenRequest(["client_id": cfg.id, "client_secret": cfg.secret, "refresh_token": r, "grant_type": "refresh_token"])
        guard let t = j["access_token"] as? String else { throw SyncError.authExpired }
        accessToken = t
        expiry = Date().addingTimeInterval((j["expires_in"] as? Double) ?? 3000)
        return t
    }

    func signOut() {
        try? FileManager.default.removeItem(at: tokenFile)
        refreshToken = nil; accessToken = nil
        UserDefaults.standard.removeObject(forKey: "driveFolder")
        post { self.signedIn = false; self.email = nil; self.status = "Not signed in" }
    }

    // MARK: sync

    func syncNow() {
        guard signedIn, !running, let store else { return }
        running = true
        post { self.syncing = true }
        Task.detached { [weak self] in
            guard let self else { return }
            do {
                let token = try await self.validToken()
                try await self.cycle(DriveClient(token: token), store)
                self.post { self.status = "Synced " + Dates.time(nowMs()) }
            } catch SyncError.authExpired {
                self.post { self.signedIn = false; self.status = "Sign-in expired. Sign in again." }
            } catch {
                self.post { self.status = "Sync failed: \(String(error.localizedDescription.prefix(80)))" }
            }
            self.post { self.syncing = false }
            self.running = false
        }
    }

    private func cycle(_ api: DriveClient, _ store: Store, again: Bool = false) async throws {
        let db = store.db, keep = UserDefaults.standard
        var folder = keep.string(forKey: "driveFolder")
        if folder == nil {
            folder = try await api.folderId()
            // Another folder than last time (it was deleted, or this is another account): send everything to the new one.
            if let last = keep.string(forKey: "lastDriveFolder"), last != folder { db.forgetRemote() }
        }
        keep.set(folder, forKey: "driveFolder")
        keep.set(folder, forKey: "lastDriveFolder")
        let remote: [RFile]
        do { remote = try await api.list(folder: folder!) }
        catch SyncError.http(let code, let m) where code == 404 {
            keep.removeObject(forKey: "driveFolder")
            throw SyncError.http(code, m)
        }
        let byName = Dictionary(remote.map { ($0.name, $0) }, uniquingKeysWith: { a, _ in a })

        // 0. notes whose files are not there any more. First make sure it is not the folder itself that is gone.
        let before = db.syncRows()
        let gone = before.filter { id, row in row.driveId != nil && !row.dirty && byName["\(id).md"] == nil }
        if !gone.isEmpty, try await !api.alive(folder!) {
            keep.removeObject(forKey: "driveFolder")
            if again { throw SyncError.message("The Notes folder in Drive could not be opened") }
            return try await cycle(api, store, again: true)
        }
        if !gone.isEmpty {
            let synced = before.values.filter { $0.driveId != nil }.count
            for n in db.allNotes() where gone[n.id] != nil {
                switch planGone(trashed: n.trashedAt != nil, blank: n.title.isEmpty && n.body.isEmpty, missing: gone.count, synced: synced) {
                case .delete: db.deleteLocalOnly(n.id)
                case .trash: db.trashLocal(n.id)
                case .reupload: db.forgetRemote([n.id])
                }
            }
        }

        // 1. deletions made on this Mac
        let dead = Set(db.tombstones())
        for id in dead { try await api.delete(id); db.clearTombstone(id) }

        // 2. pull
        let meta = db.syncRows()
        for rf in remote where rf.name.hasSuffix(".md") {
            let id = String(rf.name.dropLast(3))
            let row = meta[id]
            // Deleted here a moment ago: its file is in this list, but no longer in Drive.
            if dead.contains(rf.id) || (row == nil && before[id] != nil) { continue }
            if let row, row.remoteMod == rf.modified { continue }
            guard let note = NoteFile.parse(id: id, text: try await api.download(rf.id)) else { continue }
            // Asked again now: the note may have been edited while its file was downloading.
            guard row != nil, db.isDirty(id), let mine = db.allNotes().first(where: { $0.id == id }) else {
                db.saveFromRemote(note, driveId: rf.id, remoteMod: rf.modified)
                continue
            }
            let end = CharacterSet.whitespacesAndNewlines
            if mine.title == note.title && mine.body.trimmingCharacters(in: end) == note.body.trimmingCharacters(in: end) {
                // The same words on both sides are not a conflict; the newer one's folder, colour and so on win.
                if note.updatedAt >= mine.updatedAt { db.saveFromRemote(note, driveId: rf.id, remoteMod: rf.modified) }
                else { db.markRemoteInfo(id, driveId: rf.id, remoteMod: rf.modified) }
            } else {
                // both sides changed: keep this Mac's version, save the other one as a copy
                var copy = note
                copy.id = UUID().uuidString
                copy.title = (note.title.isEmpty ? "Untitled" : note.title) + " (other device)"
                db.saveFromRemote(copy, driveId: nil, remoteMod: nil, dirty: true)
                store.adopt(copy.id, copy.body)
                db.markRemoteInfo(id, driveId: rf.id, remoteMod: rf.modified)
            }
        }
        // 4. push
        for n in db.dirtyNotes() {
            let rowNow = db.syncRows()[n.id]
            if n.title.isEmpty && n.body.isEmpty && rowNow?.driveId == nil { continue }
            let saved: RFile
            if let existing = byName["\(n.id).md"] {
                saved = try await api.update(id: existing.id, name: existing.name, content: NoteFile.format(n))
            } else {
                saved = try await api.create(folder: folder!, name: "\(n.id).md", content: NoteFile.format(n))
            }
            db.markSynced(n.id, driveId: saved.id, remoteMod: saved.modified, updatedAt: n.updatedAt)
        }
        // 5. notebooks
        try await syncNotebooks(api, db, folder!, byName["notebooks.json"])
        try await syncReminders(api, folder!, byName["reminders.json"])
        try await syncAttachments(api, db, folder!, byName)
        store.reload()
    }

    /// Reminders travel as one reminders.json, as on the phone; each reminder's newer edit wins.
    private func syncReminders(_ api: DriveClient, _ folder: String, _ file: RFile?) async throws {
        var remote: [Reminder] = []
        if let file {
            let text = try await api.download(file.id)
            if let arr = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [[String: Any]] { remote = arr.compactMap { Reminder(json: $0) } }
        }
        let merged = ReminderStore.shared.mergeRemote(remote)
        var byId: [String: Int64] = [:]
        for r in remote { byId[r.id] = r.updated }
        let needsUpload = (file == nil && !merged.isEmpty) || merged.count != remote.count || merged.contains { byId[$0.id] != $0.updated }
        if needsUpload {
            let data = try JSONSerialization.data(withJSONObject: merged.map { $0.json })
            let text = String(decoding: data, as: UTF8.self)
            if let file { _ = try await api.update(id: file.id, name: file.name, content: text, mime: "application/json") }
            else { _ = try await api.create(folder: folder, name: "reminders.json", content: text, mime: "application/json") }
        }
    }

    /// Same layout as the phone: attachments.json lists them, att-<blob>.<ext> is the file, att-<blob>-t.jpg its thumbnail.
    private func syncAttachments(_ api: DriveClient, _ db: Database, _ folder: String, _ byName: [String: RFile]) async throws {
        var local: [String: Attachment] = [:]
        for a in db.attachments(includeDeleted: true) { local[a.id] = a }
        var remoteRows: [String: Attachment] = [:]
        let index = byName["attachments.json"]
        if let index {
            let text = try await api.download(index.id)
            if let arr = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [[String: Any]] {
                for o in arr {
                    guard let id = o["id"] as? String, let noteId = o["noteId"] as? String, let blob = o["blob"] as? String else { continue }
                    func n(_ k: String) -> Int64 { (o[k] as? NSNumber)?.int64Value ?? 0 }
                    remoteRows[id] = Attachment(id: id, noteId: noteId, blob: blob, name: o["name"] as? String ?? "", mime: o["mime"] as? String ?? "",
                                                size: n("size"), pages: Int(n("pages")), w: Int(n("w")), h: Int(n("h")), ext: o["ext"] as? String ?? "",
                                                updated: n("updated"), deleted: o["deleted"] as? Bool ?? false, ocr: o["ocr"] as? String ?? "")
                }
            }
        }
        var merged = local
        for (id, r) in remoteRows { if let l = merged[id] { if r.updated > l.updated { merged[id] = r } } else { merged[id] = r } }
        for (id, r) in merged where local[id] != r { db.saveAttachment(r) }

        var names = byName
        let live = merged.values.filter { !$0.deleted }
        for a in live {
            let full = "att-\(a.blob).\(a.ext)", thumb = "att-\(a.blob)-t.jpg"
            if names[full] == nil, let data = try? Data(contentsOf: Attachments.fullURL(a)) {
                names[full] = try await api.createBytes(folder: folder, name: full, data: data, mime: a.mime)
            }
            if names[thumb] == nil, let data = try? Data(contentsOf: Attachments.thumbURL(a)) {
                names[thumb] = try await api.createBytes(folder: folder, name: thumb, data: data, mime: "image/jpeg")
            }
            if !FileManager.default.fileExists(atPath: Attachments.thumbURL(a).path), let rf = names[thumb] {
                try? await api.downloadBytes(rf.id).write(to: Attachments.thumbURL(a))
            }
        }
        // Files whose attachments were all removed. Only those: a file with no entry yet may be one the phone is still sending.
        let used = Set(live.map { $0.blob })
        for a in merged.values where a.deleted && !used.contains(a.blob) {
            for name in ["att-\(a.blob).\(a.ext)", "att-\(a.blob)-t.jpg"] {
                if let rf = names[name] { try await api.delete(rf.id); names[name] = nil }
            }
            try? FileManager.default.removeItem(at: Attachments.fullURL(a))
            try? FileManager.default.removeItem(at: Attachments.thumbURL(a))
        }

        if merged != remoteRows {
            let arr: [[String: Any]] = merged.values.sorted { $0.id < $1.id }.map {
                ["id": $0.id, "noteId": $0.noteId, "blob": $0.blob, "name": $0.name, "mime": $0.mime, "size": $0.size, "pages": $0.pages,
                 "w": $0.w, "h": $0.h, "ext": $0.ext, "updated": $0.updated, "deleted": $0.deleted, "ocr": $0.ocr]
            }
            let text = String(decoding: try JSONSerialization.data(withJSONObject: arr), as: UTF8.self)
            if let index { _ = try await api.update(id: index.id, name: index.name, content: text, mime: "application/json") }
            else { _ = try await api.create(folder: folder, name: "attachments.json", content: text, mime: "application/json") }
        }
    }

    /// Downloads the full file the first time someone opens an attachment that arrived from another device.
    func fetchFull(_ a: Attachment) async -> Bool {
        if FileManager.default.fileExists(atPath: Attachments.fullURL(a).path) { return true }
        guard let folder = UserDefaults.standard.string(forKey: "driveFolder"), let t = try? await validToken() else { return false }
        let api = DriveClient(token: t)
        guard let files = try? await api.list(folder: folder), let rf = files.first(where: { $0.name == "att-\(a.blob).\(a.ext)" }),
              let data = try? await api.downloadBytes(rf.id) else { return false }
        return (try? data.write(to: Attachments.fullURL(a), options: .atomic)) != nil
    }

    private func syncNotebooks(_ api: DriveClient, _ db: Database, _ folder: String, _ file: RFile?) async throws {
        var local: [String: Database.NbRow] = [:]
        for r in db.notebooksAll() { local[r.id] = r }
        var remoteRows: [String: Database.NbRow] = [:]
        if let file {
            let text = try await api.download(file.id)
            if let arr = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [[String: Any]] {
                for o in arr {
                    if let id = o["id"] as? String, let name = o["name"] as? String {
                        let upd = (o["updated"] as? NSNumber)?.int64Value ?? 0
                        remoteRows[id] = Database.NbRow(id: id, name: name, updated: upd, deleted: (o["deleted"] as? Bool) ?? false, locked: (o["locked"] as? Bool) ?? false, color: (o["color"] as? NSNumber)?.intValue ?? -1)
                    }
                }
            }
        }
        var merged = local
        for (id, r) in remoteRows { if let l = merged[id] { if r.updated > l.updated { merged[id] = r } } else { merged[id] = r } }
        for (id, r) in merged where local[id] != r { db.saveNotebookRow(r) }
        if merged != remoteRows {
            let arr: [[String: Any]] = merged.values.sorted { $0.id < $1.id }.map {
                ["id": $0.id, "name": $0.name, "updated": $0.updated, "deleted": $0.deleted, "locked": $0.locked, "color": $0.color]
            }
            let text = String(decoding: try JSONSerialization.data(withJSONObject: arr), as: UTF8.self)
            if let file { _ = try await api.update(id: file.id, name: file.name, content: text, mime: "application/json") }
            else { _ = try await api.create(folder: folder, name: "notebooks.json", content: text, mime: "application/json") }
        }
    }
}

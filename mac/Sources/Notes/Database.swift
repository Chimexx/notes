import Foundation
import SQLite3

private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

/// Thin SQLite wrapper. Same schema as the Android app so the sync format matches.
final class Database {
    private var db: OpaquePointer?

    init() {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Notes", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        sqlite3_open(dir.appendingPathComponent("notes.db").path, &db)
        run("""
        CREATE TABLE IF NOT EXISTS notebooks(id TEXT PRIMARY KEY, name TEXT NOT NULL,
          updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, locked INTEGER NOT NULL DEFAULT 0, color INTEGER NOT NULL DEFAULT -1)
        """)
        run("""
        CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL,
          notebook_id TEXT, label INTEGER NOT NULL DEFAULT 0, paper INTEGER NOT NULL DEFAULT 0,
          favorite INTEGER NOT NULL DEFAULT 0, quick INTEGER NOT NULL DEFAULT 0,
          locked INTEGER NOT NULL DEFAULT 0, trashed_at INTEGER,
          created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1,
          drive_id TEXT, remote_mod TEXT)
        """)
        // older databases: add the sync columns (fails harmlessly if they already exist)
        run("ALTER TABLE notes ADD COLUMN drive_id TEXT")
        run("ALTER TABLE notes ADD COLUMN remote_mod TEXT")
        run("ALTER TABLE notes ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
        run("ALTER TABLE notes ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
        run("ALTER TABLE notebooks ADD COLUMN color INTEGER NOT NULL DEFAULT -1")
        run("ALTER TABLE notebooks ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
        run("CREATE TABLE IF NOT EXISTS tombstones(drive_id TEXT PRIMARY KEY)")
        run("CREATE TABLE IF NOT EXISTS versions(note_id TEXT NOT NULL, at INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, device TEXT NOT NULL, PRIMARY KEY(note_id, at))")
        run("""
        CREATE TABLE IF NOT EXISTS attachments(id TEXT PRIMARY KEY, note_id TEXT NOT NULL, blob TEXT NOT NULL, name TEXT NOT NULL,
          mime TEXT NOT NULL, size INTEGER NOT NULL DEFAULT 0, pages INTEGER NOT NULL DEFAULT 0, w INTEGER NOT NULL DEFAULT 0,
          h INTEGER NOT NULL DEFAULT 0, ext TEXT NOT NULL, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, ocr TEXT NOT NULL DEFAULT '')
        """)
    }

    // MARK: attachments

    func attachments(includeDeleted: Bool = false) -> [Attachment] {
        var out: [Attachment] = []
        query("SELECT id,note_id,blob,name,mime,size,pages,w,h,ext,updated,deleted,ocr FROM attachments" + (includeDeleted ? "" : " WHERE deleted = 0") + " ORDER BY updated") { s in
            out.append(Attachment(id: text(s, 0), noteId: text(s, 1), blob: text(s, 2), name: text(s, 3), mime: text(s, 4),
                                  size: sqlite3_column_int64(s, 5), pages: Int(sqlite3_column_int64(s, 6)), w: Int(sqlite3_column_int64(s, 7)),
                                  h: Int(sqlite3_column_int64(s, 8)), ext: text(s, 9), updated: sqlite3_column_int64(s, 10),
                                  deleted: sqlite3_column_int64(s, 11) == 1, ocr: text(s, 12)))
        }
        return out
    }

    func saveAttachment(_ a: Attachment) {
        run("INSERT OR REPLACE INTO attachments(id,note_id,blob,name,mime,size,pages,w,h,ext,updated,deleted,ocr) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
            [a.id, a.noteId, a.blob, a.name, a.mime, a.size, a.pages, a.w, a.h, a.ext, a.updated, a.deleted, a.ocr])
    }

    private func bind(_ stmt: OpaquePointer?, _ values: [Any?]) {
        for (i, v) in values.enumerated() {
            let idx = Int32(i + 1)
            switch v {
            case let s as String: sqlite3_bind_text(stmt, idx, s, -1, transient)
            case let n as Int64: sqlite3_bind_int64(stmt, idx, n)
            case let n as Int: sqlite3_bind_int64(stmt, idx, Int64(n))
            case let b as Bool: sqlite3_bind_int64(stmt, idx, b ? 1 : 0)
            default: sqlite3_bind_null(stmt, idx)
            }
        }
    }

    func run(_ sql: String, _ values: [Any?] = []) {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return }
        bind(stmt, values)
        sqlite3_step(stmt)
        sqlite3_finalize(stmt)
    }

    func query(_ sql: String, _ values: [Any?] = [], row: (OpaquePointer) -> Void) {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return }
        bind(s, values)
        while sqlite3_step(s) == SQLITE_ROW { row(s) }
        sqlite3_finalize(s)
    }

    private func text(_ s: OpaquePointer, _ col: Int32) -> String {
        guard let c = sqlite3_column_text(s, col) else { return "" }
        return String(cString: c)
    }

    func allNotes() -> [Note] {
        var out: [Note] = []
        query("""
        SELECT id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at,locked,tags
        FROM notes ORDER BY updated_at DESC
        """) { s in
            out.append(Note(
                id: text(s, 0), title: text(s, 1), body: text(s, 2),
                notebookId: sqlite3_column_type(s, 3) == SQLITE_NULL ? nil : text(s, 3),
                label: Int(sqlite3_column_int64(s, 4)), paper: Int(sqlite3_column_int64(s, 5)),
                favorite: sqlite3_column_int64(s, 6) == 1, quick: sqlite3_column_int64(s, 7) == 1,
                trashedAt: sqlite3_column_type(s, 8) == SQLITE_NULL ? nil : sqlite3_column_int64(s, 8),
                createdAt: sqlite3_column_int64(s, 9), updatedAt: sqlite3_column_int64(s, 10),
                locked: sqlite3_column_int64(s, 11) == 1,
                tags: text(s, 12)
            ))
        }
        return out
    }

    func save(_ n: Note) {
        run("""
        INSERT INTO notes(id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at,locked,tags,dirty)
        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,1)
        ON CONFLICT(id) DO UPDATE SET title=excluded.title, body=excluded.body, notebook_id=excluded.notebook_id,
          label=excluded.label, paper=excluded.paper, favorite=excluded.favorite, quick=excluded.quick,
          trashed_at=excluded.trashed_at, updated_at=excluded.updated_at, locked=excluded.locked, tags=excluded.tags, dirty=1
        """, [n.id, n.title, n.body, n.notebookId, n.label, n.paper, n.favorite, n.quick, n.trashedAt, n.createdAt, n.updatedAt, n.locked, n.tags])
    }

    func deleteNote(_ id: String) {
        run("INSERT OR IGNORE INTO tombstones(drive_id) SELECT drive_id FROM notes WHERE id = ? AND drive_id IS NOT NULL", [id])
        run("DELETE FROM notes WHERE id = ?", [id])
    }

    // MARK: sync helpers

    struct SyncRow { var driveId: String?; var remoteMod: String?; var dirty: Bool }

    func syncRows() -> [String: SyncRow] {
        var out: [String: SyncRow] = [:]
        query("SELECT id,drive_id,remote_mod,dirty FROM notes") { s in
            out[text(s, 0)] = SyncRow(
                driveId: sqlite3_column_type(s, 1) == SQLITE_NULL ? nil : text(s, 1),
                remoteMod: sqlite3_column_type(s, 2) == SQLITE_NULL ? nil : text(s, 2),
                dirty: sqlite3_column_int64(s, 3) == 1)
        }
        return out
    }

    func dirtyNotes() -> [Note] {
        let dirty = Set(syncRows().filter { $0.value.dirty }.keys)
        return allNotes().filter { dirty.contains($0.id) }
    }

    func saveFromRemote(_ n: Note, driveId: String?, remoteMod: String?, dirty: Bool = false) {
        run("""
        INSERT OR REPLACE INTO notes(id,title,body,notebook_id,label,paper,favorite,quick,locked,tags,trashed_at,created_at,updated_at,dirty,drive_id,remote_mod)
        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """, [n.id, n.title, n.body, n.notebookId, n.label, n.paper, n.favorite, n.quick, n.locked, n.tags, n.trashedAt, n.createdAt, n.updatedAt, dirty, driveId, remoteMod])
        if !dirty { snapshot(n, device: "phone", at: n.updatedAt) }
    }

    // MARK: version history

    func versions(_ noteId: String) -> [Version] {
        var out: [Version] = []
        query("SELECT at,title,body,device FROM versions WHERE note_id = ? ORDER BY at DESC", [noteId]) { s in
            out.append(Version(at: sqlite3_column_int64(s, 0), title: text(s, 1), body: text(s, 2), device: text(s, 3)))
        }
        return out
    }

    /// Keeps a copy of the note. Edits within two minutes of each other from the same device share one version.
    func snapshot(_ n: Note, device: String, at: Int64 = nowMs(), force: Bool = false) {
        if n.title.isEmpty && n.body.isEmpty { return }
        var last: Version? = nil
        query("SELECT at,title,body,device FROM versions WHERE note_id = ? ORDER BY at DESC LIMIT 1", [n.id]) { s in
            last = Version(at: sqlite3_column_int64(s, 0), title: text(s, 1), body: text(s, 2), device: text(s, 3))
        }
        if let l = last, l.title == n.title, l.body == n.body { return }
        if let l = last, !force, l.device == device, at - l.at < 120_000, at >= l.at {
            run("UPDATE versions SET title = ?, body = ? WHERE note_id = ? AND at = ?", [n.title, n.body, n.id, l.at])
        } else {
            run("INSERT OR REPLACE INTO versions(note_id, at, title, body, device) VALUES(?,?,?,?,?)", [n.id, at, n.title, n.body, device])
        }
        run("DELETE FROM versions WHERE at < ?", [nowMs() - 30 * 24 * 3600 * 1000])
    }

    func markRemoteInfo(_ id: String, driveId: String, remoteMod: String) {
        run("UPDATE notes SET drive_id = ?, remote_mod = ? WHERE id = ?", [driveId, remoteMod, id])
    }

    /// Clears the dirty flag only if the note was not edited again while uploading.
    func markSynced(_ id: String, driveId: String, remoteMod: String, updatedAt: Int64) {
        run("UPDATE notes SET drive_id = ?, remote_mod = ?, dirty = CASE WHEN updated_at = ? THEN 0 ELSE 1 END WHERE id = ?",
            [driveId, remoteMod, updatedAt, id])
    }

    func isDirty(_ id: String) -> Bool {
        var d = false
        query("SELECT dirty FROM notes WHERE id = ?", [id]) { s in d = sqlite3_column_int64(s, 0) == 1 }
        return d
    }

    /// Forgets where notes are in Drive, so they go up again. Used when the Drive folder was lost or is another one.
    func forgetRemote(_ ids: [String]? = nil) {
        guard let ids else {
            run("UPDATE notes SET drive_id = NULL, remote_mod = NULL, dirty = 1"); run("DELETE FROM tombstones"); return
        }
        for id in ids { run("UPDATE notes SET drive_id = NULL, remote_mod = NULL, dirty = 1 WHERE id = ?", [id]) }
    }

    func trashLocal(_ id: String) {
        run("UPDATE notes SET trashed_at = ?, updated_at = ?, drive_id = NULL, remote_mod = NULL, dirty = 1 WHERE id = ?", [nowMs(), nowMs(), id])
    }

    func deleteLocalOnly(_ id: String) { run("DELETE FROM notes WHERE id = ?", [id]) }

    func tombstones() -> [String] {
        var out: [String] = []
        query("SELECT drive_id FROM tombstones") { s in out.append(text(s, 0)) }
        return out
    }

    func clearTombstone(_ id: String) { run("DELETE FROM tombstones WHERE drive_id = ?", [id]) }

    struct NbRow: Equatable { var id: String; var name: String; var updated: Int64; var deleted: Bool; var locked: Bool = false; var color: Int = -1 }

    func notebooksAll() -> [NbRow] {
        var out: [NbRow] = []
        query("SELECT id,name,updated_at,deleted,locked,color FROM notebooks") { s in
            out.append(NbRow(id: text(s, 0), name: text(s, 1), updated: sqlite3_column_int64(s, 2), deleted: sqlite3_column_int64(s, 3) == 1, locked: sqlite3_column_int64(s, 4) == 1, color: Int(sqlite3_column_int64(s, 5))))
        }
        return out
    }

    func saveNotebookRow(_ r: NbRow) {
        run("INSERT OR REPLACE INTO notebooks(id,name,updated_at,deleted,locked,color) VALUES(?,?,?,?,?,?)", [r.id, r.name, r.updated, r.deleted, r.locked, r.color])
    }

    func allNotebooks() -> [Notebook] {
        var out: [Notebook] = []
        query("SELECT id,name,locked,color FROM notebooks WHERE deleted = 0 ORDER BY name COLLATE NOCASE") { s in
            out.append(Notebook(id: text(s, 0), name: text(s, 1), locked: sqlite3_column_int64(s, 2) == 1, color: Int(sqlite3_column_int64(s, 3))))
        }
        return out
    }

    func saveNotebook(_ nb: Notebook) {
        run("INSERT OR REPLACE INTO notebooks(id,name,updated_at,deleted,locked,color) VALUES(?,?,?,0,?,?)", [nb.id, nb.name, nowMs(), nb.locked, nb.color])
    }

    func deleteNotebook(_ id: String) {
        run("UPDATE notes SET notebook_id = NULL, dirty = 1 WHERE notebook_id = ?", [id])
        run("UPDATE notebooks SET deleted = 1, updated_at = ? WHERE id = ?", [nowMs(), id])
    }
}

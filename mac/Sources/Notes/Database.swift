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
          updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)
        """)
        run("""
        CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL,
          notebook_id TEXT, label INTEGER NOT NULL DEFAULT 0, paper INTEGER NOT NULL DEFAULT 0,
          favorite INTEGER NOT NULL DEFAULT 0, quick INTEGER NOT NULL DEFAULT 0,
          locked INTEGER NOT NULL DEFAULT 0, trashed_at INTEGER,
          created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1)
        """)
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
        SELECT id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at
        FROM notes ORDER BY updated_at DESC
        """) { s in
            out.append(Note(
                id: text(s, 0), title: text(s, 1), body: text(s, 2),
                notebookId: sqlite3_column_type(s, 3) == SQLITE_NULL ? nil : text(s, 3),
                label: Int(sqlite3_column_int64(s, 4)), paper: Int(sqlite3_column_int64(s, 5)),
                favorite: sqlite3_column_int64(s, 6) == 1, quick: sqlite3_column_int64(s, 7) == 1,
                trashedAt: sqlite3_column_type(s, 8) == SQLITE_NULL ? nil : sqlite3_column_int64(s, 8),
                createdAt: sqlite3_column_int64(s, 9), updatedAt: sqlite3_column_int64(s, 10)
            ))
        }
        return out
    }

    func save(_ n: Note) {
        run("""
        INSERT OR REPLACE INTO notes(id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at,dirty)
        VALUES(?,?,?,?,?,?,?,?,?,?,?,1)
        """, [n.id, n.title, n.body, n.notebookId, n.label, n.paper, n.favorite, n.quick, n.trashedAt, n.createdAt, n.updatedAt])
    }

    func deleteNote(_ id: String) { run("DELETE FROM notes WHERE id = ?", [id]) }

    func allNotebooks() -> [Notebook] {
        var out: [Notebook] = []
        query("SELECT id,name FROM notebooks WHERE deleted = 0 ORDER BY name COLLATE NOCASE") { s in
            out.append(Notebook(id: text(s, 0), name: text(s, 1)))
        }
        return out
    }

    func saveNotebook(_ nb: Notebook) {
        run("INSERT OR REPLACE INTO notebooks(id,name,updated_at,deleted) VALUES(?,?,?,0)", [nb.id, nb.name, nowMs()])
    }

    func deleteNotebook(_ id: String) {
        run("UPDATE notes SET notebook_id = NULL, dirty = 1 WHERE notebook_id = ?", [id])
        run("UPDATE notebooks SET deleted = 1, updated_at = ? WHERE id = ?", [nowMs(), id])
    }
}

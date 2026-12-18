import SwiftUI

final class Store: ObservableObject {
    let db = Database()
    @Published var notes: [Note] = []
    @Published var notebooks: [Notebook] = []

    init() { SyncEngine.shared.store = self; reload() }

    private func changed() { reload(); SyncEngine.shared.kick() }

    func reload() {
        let n = db.allNotes(), b = db.allNotebooks()
        if Thread.isMainThread { notes = n; notebooks = b }
        else { DispatchQueue.main.async { self.notes = n; self.notebooks = b } }
    }

    func note(_ id: String) -> Note? { notes.first { $0.id == id } }

    @discardableResult
    func create(notebookId: String?, quick: Bool = false) -> Note {
        let now = nowMs()
        let n = Note(
            id: UUID().uuidString, title: "", body: "", notebookId: notebookId, label: 0,
            paper: Int.random(in: 0..<Palette.paper.count), favorite: false, quick: quick,
            trashedAt: nil, createdAt: now, updatedAt: now
        )
        db.save(n)
        changed()
        return n
    }

    func update(_ n: Note) {
        var m = n
        m.updatedAt = nowMs()
        db.save(m)
        db.snapshot(m, device: "mac")
        changed()
    }

    func versions(_ id: String) -> [Version] { db.versions(id) }

    /// Brings an older version back as the current text. The text it replaces stays in the history.
    func restoreVersion(_ id: String, _ v: Version) {
        guard var n = note(id) else { return }
        db.snapshot(n, device: "mac", force: true)
        n.title = v.title
        n.body = v.body
        n.updatedAt = nowMs()
        db.save(n)
        db.snapshot(n, device: "mac", at: nowMs() + 1, force: true)
        changed()
    }

    func trash(_ id: String) { if var n = note(id) { n.trashedAt = nowMs(); update(n) } }
    func restore(_ id: String) { if var n = note(id) { n.trashedAt = nil; update(n) } }
    func deleteForever(_ id: String) { db.deleteNote(id); changed() }
    func emptyTrash() { notes.filter { $0.trashedAt != nil }.forEach { db.deleteNote($0.id) }; changed() }
    func addNotebook(_ name: String) {
        db.saveNotebook(Notebook(id: UUID().uuidString, name: name.trimmingCharacters(in: .whitespaces)))
        changed()
    }
    func deleteNotebook(_ id: String) { db.deleteNotebook(id); changed() }
    func setNotebookLocked(_ id: String, _ locked: Bool) {
        guard var nb = notebooks.first(where: { $0.id == id }) else { return }
        nb.locked = locked
        db.saveNotebook(nb)
        changed()
    }
    /// A note is locked on its own or because its notebook is.
    func isLocked(_ n: Note) -> Bool {
        n.locked || (n.notebookId.flatMap { id in notebooks.first { $0.id == id }?.locked } ?? false)
    }
}

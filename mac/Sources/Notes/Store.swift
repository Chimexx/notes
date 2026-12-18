import SwiftUI

final class Store: ObservableObject {
    private let db = Database()
    @Published var notes: [Note] = []
    @Published var notebooks: [Notebook] = []

    init() { reload() }

    func reload() {
        notes = db.allNotes()
        notebooks = db.allNotebooks()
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
        reload()
        return n
    }

    func update(_ n: Note) {
        var m = n
        m.updatedAt = nowMs()
        db.save(m)
        reload()
    }

    func trash(_ id: String) { if var n = note(id) { n.trashedAt = nowMs(); update(n) } }
    func restore(_ id: String) { if var n = note(id) { n.trashedAt = nil; update(n) } }
    func deleteForever(_ id: String) { db.deleteNote(id); reload() }
    func emptyTrash() { notes.filter { $0.trashedAt != nil }.forEach { db.deleteNote($0.id) }; reload() }
    func addNotebook(_ name: String) {
        db.saveNotebook(Notebook(id: UUID().uuidString, name: name.trimmingCharacters(in: .whitespaces)))
        reload()
    }
    func deleteNotebook(_ id: String) { db.deleteNotebook(id); reload() }
}

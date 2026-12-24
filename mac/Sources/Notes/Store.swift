import SwiftUI

final class Store: ObservableObject {
    static let shared = Store()
    let db = Database()
    @Published var notes: [Note] = []
    @Published var notebooks: [Notebook] = []
    @Published var attachments: [Attachment] = [] {
        didSet { covers = Dictionary(attachments.filter { $0.isImage }.map { ($0.noteId, $0) }, uniquingKeysWith: { a, _ in a }) }
    }
    /// The first picture of each note, for its card.
    private(set) var covers: [String: Attachment] = [:]

    init() { SyncEngine.shared.store = self; reload() }

    private func changed() { reload(); SyncEngine.shared.kick() }

    func reload() {
        let n = db.allNotes(), b = db.allNotebooks(), a = db.attachments()
        if Thread.isMainThread { notes = n; notebooks = b; attachments = a }
        else { DispatchQueue.main.async { self.notes = n; self.notebooks = b; self.attachments = a } }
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
        adopt(m.id, m.body)
        changed()
    }

    /// Pictures and files belong to a note through its list of attachments. When text that shows them is copied into
    /// another note, that note gets its own entry, so deleting the first note never takes the file from the second.
    func adopt(_ id: String, _ body: String) {
        let need = blobsIn(body)
        if need.isEmpty { return }
        let all = db.attachments()
        for b in need.subtracting(all.filter { $0.noteId == id }.map { $0.blob }) {
            if var a = all.first(where: { $0.blob == b }) { a.id = UUID().uuidString; a.noteId = id; a.updated = nowMs(); db.saveAttachment(a) }
        }
    }

    /// Gives a copied note its own hold on the first note's files that are not placed in the text.
    func lend(from: String, to: String) {
        let all = db.attachments(), own = Set(all.filter { $0.noteId == to }.map { $0.blob })
        for var a in all where a.noteId == from && !own.contains(a.blob) { a.id = UUID().uuidString; a.noteId = to; a.updated = nowMs(); db.saveAttachment(a) }
        changed()
    }

    /// Saves a note from outside with its own dates. Call `finish` after the last one.
    func bring(_ n: Note, _ files: [Attachment]) {
        for a in files { db.saveAttachment(a) }
        db.save(n)
        db.snapshot(n, device: "mac", at: n.updatedAt)
        for a in files { Attachments.readLater(a, store: self) }
    }
    func finish() { changed() }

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
    private func dropAttachments(of id: String) {
        for var a in db.attachments() where a.noteId == id { a.deleted = true; a.updated = nowMs(); db.saveAttachment(a) }
    }
    func deleteForever(_ id: String) { dropAttachments(of: id); db.deleteNote(id); changed() }
    func emptyTrash() { notes.filter { $0.trashedAt != nil }.forEach { dropAttachments(of: $0.id); db.deleteNote($0.id) }; changed() }
    func attachments(of id: String) -> [Attachment] { attachments.filter { $0.noteId == id } }
    func saveAttachment(_ a: Attachment) { db.saveAttachment(a); reload(); SyncEngine.shared.kick() }
    func removeAttachment(_ a: Attachment) { var b = a; b.deleted = true; b.updated = nowMs(); saveAttachment(b) }
    @discardableResult
    func addNotebook(_ name: String) -> String {
        let id = UUID().uuidString
        db.saveNotebook(Notebook(id: id, name: name.trimmingCharacters(in: .whitespaces), color: Int.random(in: 0..<6)))
        changed()
        return id
    }
    /// Moves every note of one notebook into another, then removes the first.
    func mergeNotebook(_ from: String, into to: String) {
        guard from != to else { return }
        for var n in notes where n.notebookId == from { n.notebookId = to; update(n) }
        deleteNotebook(from)
    }
    func deleteNotebook(_ id: String) { db.deleteNotebook(id); changed() }
    func renameNotebook(_ id: String, _ name: String) {
        guard var nb = notebooks.first(where: { $0.id == id }) else { return }
        let t = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        nb.name = t
        db.saveNotebook(nb)
        changed()
    }
    func setNotebookColor(_ id: String, _ color: Int) {
        guard var nb = notebooks.first(where: { $0.id == id }) else { return }
        nb.color = color
        db.saveNotebook(nb)
        changed()
    }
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

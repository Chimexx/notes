import SwiftUI

/// The right-click menu of a note: in the library and in the list beside the editor.
struct NoteMenu: View {
    let store: Store
    /// The notes to act on: the one clicked, or the whole selection when the clicked one is part of it.
    let ids: [String]
    /// Runs after notes change; `removed` lists those that went to the Trash or were deleted.
    var done: (_ removed: [String]) -> Void = { _ in }

    private var notes: [Note] { ids.compactMap { store.note($0) } }

    var body: some View {
        if notes.allSatisfy({ $0.trashedAt != nil }) {
            Button("Restore") { ids.forEach(store.restore); done([]) }
            Button("Delete forever\u{2026}", role: .destructive) {
                guard confirm("Delete \(count) forever?", "This can't be undone.", button: "Delete") else { return }
                unlocked("Delete locked notes") { ids.forEach(store.deleteForever); done(ids) }
            }
        } else {
            Menu("Add to folder") {
                Button("New folder\u{2026}") {
                    guard let name = ask("New folder", placeholder: "Folder name", button: "Create") else { return }
                    unlocked("Move locked notes") { move(to: store.addNotebook(name)) }
                }
                Divider()
                Button("No folder") { unlocked("Move locked notes") { move(to: nil) } }
                ForEach(store.notebooks) { nb in
                    Button(nb.name) { unlocked("Move locked notes") { move(to: nb.id) } }
                }
            }
            Button("Add tag\u{2026}") {
                guard let tags = ask("Add tag", placeholder: "Separate several with commas", button: "Add") else { return }
                change { $0.tags = addingTags($0.tags, tags) }
            }
            Menu("Color label") {
                ForEach(0...labelNames.count, id: \.self) { label in
                    Button(action: { change { $0.label = label } }) {
                        let name = label == 0 ? "None" : labelNames[label - 1]
                        if notes.allSatisfy({ $0.label == label }) { SwiftUI.Label(name, systemImage: "checkmark") }
                        else { Text(name) }
                    }
                }
            }
            Divider()
            Button("Delete", role: .destructive) {
                unlocked("Delete locked notes") { ids.forEach(store.trash); done(ids) }
            }
        }
    }

    private var count: String { "\(ids.count) \(ids.count == 1 ? "note" : "notes")" }

    private func change(_ edit: (inout Note) -> Void) {
        for var n in notes { edit(&n); store.update(n) }
        done([])
    }

    private func move(to folder: String?) { change { $0.notebookId = folder } }

    /// Moving or deleting can take a note out from behind its lock, so a locked one asks for Touch ID first.
    private func unlocked(_ reason: String, _ run: @escaping () -> Void) {
        if notes.contains(where: { store.isLocked($0) }) { Gate.require(reason, run) } else { run() }
    }
}

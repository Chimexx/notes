import SwiftUI

enum NavSection: Hashable {
    case all, favorites, quick, trash
    case notebook(String)
}

struct ContentView: View {
    @StateObject private var store = Store()
    @Local private var section: NavSection? = .all
    @Local private var openId: String?

    var body: some View {
        NavigationSplitView {
            Sidebar(store: store, section: $section)
                .navigationSplitViewColumnWidth(min: 190, ideal: 220, max: 280)
        } detail: {
            if let id = openId, store.note(id) != nil {
                EditorView(store: store, id: id) { openId = nil }
            } else {
                Library(store: store, section: section ?? .all) { openId = $0 }
            }
        }
        .preferredColorScheme(.dark)
        .frame(minWidth: 860, minHeight: 560)
        .onChange(of: section) { openId = nil }
    }
}

struct Sidebar: View {
    @ObservedObject var store: Store
    @Binding var section: NavSection?
    @Local private var adding = false
    @Local private var newName = ""

    var body: some View {
        List(selection: $section) {
            Label("All notes", systemImage: "note.text").tag(NavSection.all)
            Label("Favorites", systemImage: "star").tag(NavSection.favorites)
            Label("Quick notes", systemImage: "bolt").tag(NavSection.quick)
            SwiftUI.Section("Notebooks") {
                ForEach(store.notebooks) { nb in
                    Label(nb.name, systemImage: "book.closed")
                        .tag(NavSection.notebook(nb.id))
                        .contextMenu {
                            Button("Delete notebook", role: .destructive) {
                                if case .notebook(let cur)? = section, cur == nb.id { section = .all }
                                store.deleteNotebook(nb.id)
                            }
                        }
                }
                if adding {
                    TextField("Notebook name", text: $newName)
                        .textFieldStyle(.plain)
                        .onSubmit {
                            if !newName.trimmingCharacters(in: .whitespaces).isEmpty { store.addNotebook(newName) }
                            newName = ""; adding = false
                        }
                } else {
                    Button { adding = true } label: { Label("New notebook", systemImage: "plus") }
                        .buttonStyle(.plain).foregroundStyle(Palette.blue)
                }
            }
            Label("Trash", systemImage: "trash").tag(NavSection.trash)
        }
        .listStyle(.sidebar)
    }
}

struct Library: View {
    @ObservedObject var store: Store
    let section: NavSection
    let onOpen: (String) -> Void
    @Local private var colorFilter = 0
    @Local private var query = ""

    private var title: String {
        switch section {
        case .all: return "All notes"
        case .favorites: return "Favorites"
        case .quick: return "Quick notes"
        case .trash: return "Trash"
        case .notebook(let id): return store.notebooks.first { $0.id == id }?.name ?? "Notes"
        }
    }

    private var visible: [Note] {
        store.notes.filter { n in
            let inSection: Bool
            switch section {
            case .trash: inSection = n.trashedAt != nil
            case .all: inSection = n.trashedAt == nil
            case .favorites: inSection = n.trashedAt == nil && n.favorite
            case .quick: inSection = n.trashedAt == nil && n.quick
            case .notebook(let id): inSection = n.trashedAt == nil && n.notebookId == id
            }
            let matchesColor = colorFilter == 0 || n.label == colorFilter
            let matchesQuery = query.isEmpty
                || n.title.localizedCaseInsensitiveContains(query)
                || n.body.localizedCaseInsensitiveContains(query)
            return inSection && matchesColor && matchesQuery
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(title).font(.system(size: 28, weight: .semibold))
                Spacer()
                if section == .trash && !visible.isEmpty {
                    Button("Empty trash", role: .destructive) { store.emptyTrash() }
                }
                if section != .trash {
                    Button {
                        var nb: String? = nil
                        if case .notebook(let id) = section { nb = id }
                        onOpen(store.create(notebookId: nb, quick: section == .quick).id)
                    } label: { Label("New note", systemImage: "plus") }
                    .keyboardShortcut("n")
                    .buttonStyle(.borderedProminent).tint(Palette.blue)
                }
            }
            .padding(.horizontal, 24).padding(.top, 20)

            HStack(spacing: 10) {
                Button("All") { colorFilter = 0 }
                    .buttonStyle(.plain)
                    .padding(.horizontal, 12).padding(.vertical, 5)
                    .background(Capsule().fill(colorFilter == 0 ? Palette.blue : Color.white.opacity(0.1)))
                ForEach(0..<Palette.labels.count, id: \.self) { i in
                    Circle().fill(Palette.labels[i]).frame(width: 22, height: 22)
                        .overlay(Circle().stroke(Color.white, lineWidth: colorFilter == i + 1 ? 2.5 : 0))
                        .onTapGesture { colorFilter = colorFilter == i + 1 ? 0 : i + 1 }
                }
                Spacer()
            }
            .padding(.horizontal, 24).padding(.vertical, 12)

            if visible.isEmpty {
                Spacer()
                Text(section == .trash ? "Trash is empty" : "No notes here yet. Press \u{2318}N to write one.")
                    .foregroundStyle(.secondary).frame(maxWidth: .infinity)
                Spacer()
            } else {
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 210), spacing: 14, alignment: .top)], spacing: 14) {
                        ForEach(visible) { n in
                            NoteCard(note: n)
                                .onTapGesture { if n.trashedAt == nil { onOpen(n.id) } }
                                .contextMenu {
                                    if n.trashedAt != nil {
                                        Button("Restore") { store.restore(n.id) }
                                        Button("Delete forever", role: .destructive) { store.deleteForever(n.id) }
                                    } else {
                                        Button(n.favorite ? "Remove from favorites" : "Add to favorites") {
                                            var m = n; m.favorite.toggle(); store.update(m)
                                        }
                                        Button("Move to trash", role: .destructive) { store.trash(n.id) }
                                    }
                                }
                        }
                    }
                    .padding(.horizontal, 24).padding(.bottom, 24)
                }
            }
        }
        .background(Palette.screen)
        .searchable(text: $query, prompt: "Search notes")
    }
}

struct NoteCard: View {
    let note: Note
    private static let fmt: DateFormatter = {
        let f = DateFormatter(); f.dateFormat = "MMM d"; return f
    }()

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if !note.title.isEmpty {
                Text(note.title).font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(2)
            }
            if !note.body.isEmpty {
                Text(plainPreview(note.body)).font(.system(size: 14)).foregroundStyle(Palette.cardText).lineLimit(7)
            }
            if note.title.isEmpty && note.body.isEmpty {
                Text("Empty note").font(.system(size: 14)).foregroundStyle(Palette.cardText)
            }
            Spacer(minLength: 6)
            HStack {
                Text(Self.fmt.string(from: Date(timeIntervalSince1970: Double(note.updatedAt) / 1000)))
                    .font(.system(size: 12)).foregroundStyle(Palette.cardText)
                Spacer()
                if note.label > 0 { Circle().fill(Palette.labels[note.label - 1]).frame(width: 10, height: 10) }
                if note.favorite { Image(systemName: "star.fill").font(.system(size: 12)).foregroundStyle(Palette.gold) }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, minHeight: 120, alignment: .topLeading)
        .background(RoundedRectangle(cornerRadius: 18).fill(Palette.paper[note.paper % Palette.paper.count]))
    }
}

struct EditorView: View {
    @ObservedObject var store: Store
    let id: String
    let onClose: () -> Void
    @Local private var title = ""
    @Local private var bodyText = ""
    @Local private var loaded = false
    @Local private var pending: DispatchWorkItem?
    @StateObject private var actions = EditorActions()

    private var note: Note? { store.note(id) }

    private func save() {
        guard var n = store.note(id) else { return }
        if n.title != title || n.body != bodyText {
            n.title = title; n.body = bodyText
            store.update(n)
        }
    }

    private func schedule() {
        pending?.cancel()
        let w = DispatchWorkItem { save() }
        pending = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6, execute: w)
    }

    private func edit(_ f: (inout Note) -> Void) {
        guard var n = store.note(id) else { return }
        n.title = title; n.body = bodyText
        f(&n)
        store.update(n)
    }

    private func closeNote() {
        pending?.cancel()
        if title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && bodyText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            store.deleteForever(id)
        } else { save() }
        onClose()
    }

    var body: some View {
        let paper = Palette.paper[(note?.paper ?? 0) % Palette.paper.count]
        VStack(spacing: 0) {
            HStack(spacing: 14) {
                Button { closeNote() } label: { Image(systemName: "chevron.left") }
                    .keyboardShortcut(.escape, modifiers: [])
                Spacer()
                tool("H") { actions.prefix("# ") }
                tool("B", bold: true) { actions.wrap("**") }
                tool("I") { actions.wrap("*") }
                tool("List") { actions.prefix("- ") }
                tool("Checklist") { actions.prefix("- [ ] ") }
                tool("Quote") { actions.prefix("> ") }
                tool("Code") { actions.wrap("`") }
                Spacer()
                Menu {
                    Button("No label") { edit { $0.label = 0 } }
                    ForEach(0..<Palette.labels.count, id: \.self) { i in
                        Button(["Red", "Orange", "Yellow", "Green", "Blue", "Purple"][i]) { edit { $0.label = i + 1 } }
                    }
                } label: {
                    Circle().fill((note?.label ?? 0) > 0 ? Palette.labels[(note?.label ?? 1) - 1] : Color.black.opacity(0.2))
                        .frame(width: 16, height: 16)
                }
                .menuStyle(.borderlessButton).fixedSize()
                Menu {
                    Button("No notebook") { edit { $0.notebookId = nil } }
                    ForEach(store.notebooks) { nb in Button(nb.name) { edit { $0.notebookId = nb.id } } }
                } label: { Image(systemName: "book.closed") }
                .menuStyle(.borderlessButton).fixedSize()
                Button { edit { $0.favorite.toggle() } } label: {
                    Image(systemName: (note?.favorite ?? false) ? "star.fill" : "star")
                        .foregroundStyle((note?.favorite ?? false) ? Palette.gold : Palette.ink.opacity(0.5))
                }
                Button {
                    pending?.cancel(); save(); store.trash(id); onClose()
                } label: { Image(systemName: "trash") }
            }
            .buttonStyle(.plain)
            .foregroundStyle(Palette.ink)
            .padding(.horizontal, 24).padding(.vertical, 14)

            TextField("Title", text: $title)
                .textFieldStyle(.plain)
                .font(.system(size: 30, weight: .semibold))
                .foregroundStyle(Palette.ink)
                .padding(.horizontal, 28)
            MarkdownEditor(text: $bodyText, actions: actions)
                .padding(.horizontal, 28).padding(.top, 8).padding(.bottom, 16)
        }
        .background(paper)
        .environment(\.colorScheme, .light)
        .onAppear {
            if !loaded, let n = note { title = n.title; bodyText = n.body; loaded = true }
        }
        .onChange(of: title) { schedule() }
        .onChange(of: bodyText) { schedule() }
    }

    private func tool(_ label: String, bold: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.system(size: 13, weight: bold ? .bold : .medium))
                .padding(.horizontal, 10).padding(.vertical, 5)
                .background(RoundedRectangle(cornerRadius: 8).fill(Palette.ink.opacity(0.08)))
        }
    }
}

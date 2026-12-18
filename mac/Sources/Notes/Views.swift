import SwiftUI

enum NavSection: Hashable {
    case all, favorites, quick, locked, attachments, trash
    case notebook(String)
}

func visibleNotes(_ store: Store, _ section: NavSection, colorFilter: Int, query: String) -> [Note] {
    store.notes.filter { n in
        let inSection: Bool
        switch section {
        case .trash: inSection = n.trashedAt != nil
        case .all: inSection = n.trashedAt == nil
        case .favorites: inSection = n.trashedAt == nil && n.favorite
        case .quick: inSection = n.trashedAt == nil && n.quick
        case .locked, .attachments: inSection = false   // arrive with locking and attachments
        case .notebook(let id): inSection = n.trashedAt == nil && n.notebookId == id
        }
        let matchesColor = colorFilter == 0 || n.label == colorFilter
        let matchesQuery = query.isEmpty
            || n.title.localizedCaseInsensitiveContains(query)
            || n.body.localizedCaseInsensitiveContains(query)
        return inSection && matchesColor && matchesQuery
    }
}

private let shortDate: DateFormatter = {
    let f = DateFormatter(); f.dateFormat = "MMM d"; return f
}()

func dateText(_ ms: Int64) -> String { shortDate.string(from: Date(timeIntervalSince1970: Double(ms) / 1000)) }

struct ContentView: View {
    @StateObject private var store = Store()
    @Local private var section: NavSection = .all
    @Local private var openId: String? = nil

    var body: some View {
        ZStack {
            AppBackground()
            HStack(spacing: 0) {
                Sidebar(store: store, section: $section, openId: $openId, compact: openId != nil)
                if let id = openId, store.note(id) != nil {
                    NoteListColumn(store: store, section: section, openId: $openId)
                    EditorView(store: store, id: id) { openId = nil }
                        .id(id)
                } else {
                    Library(store: store, section: section) { openId = $0 }
                }
            }
        }
        .preferredColorScheme(.light)
        .frame(minWidth: 960, minHeight: 600)
    }
}

// MARK: - Sidebar

struct Sidebar: View {
    @ObservedObject var store: Store
    @Binding var section: NavSection
    @Binding var openId: String?
    let compact: Bool
    @Local private var adding = false
    @Local private var newName = ""
    @Local private var showSync = false
    @ObservedObject private var sync = SyncEngine.shared

    private func count(_ s: NavSection) -> Int {
        visibleNotes(store, s, colorFilter: 0, query: "").count
    }

    private func select(_ s: NavSection) { section = s; openId = nil }

    @ViewBuilder private func selectedBackground(_ on: Bool) -> some View {
        if on {
            Color.clear.glass(RoundedRectangle(cornerRadius: 14, style: .continuous), tint: Palette.blue.opacity(0.28))
        }
    }

    private func item(_ s: NavSection, _ icon: String, _ title: String) -> some View {
        let selected = section == s
        return Button { select(s) } label: {
            HStack(spacing: 10) {
                Image(systemName: icon).font(.system(size: 14, weight: .regular)).frame(width: 20)
                if !compact {
                    Text(title).font(.system(size: 14, weight: selected ? .semibold : .regular))
                    Spacer(minLength: 4)
                    Text("\(count(s))").font(.system(size: 12)).foregroundStyle(Palette.ink.opacity(0.55))
                }
            }
            .frame(maxWidth: .infinity, alignment: compact ? .center : .leading)
            .padding(.horizontal, compact ? 0 : 12)
            .frame(height: 36)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .foregroundStyle(Palette.ink)
        .background { selectedBackground(selected) }
        .help(title)
    }

    private func commitNotebook() {
        if !newName.trimmingCharacters(in: .whitespaces).isEmpty { store.addNotebook(newName) }
        newName = ""; adding = false
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Spacer().frame(height: 30)   // room for the window buttons
            item(.all, "note.text", "All notes")
            item(.favorites, "star", "Favorites")
            item(.quick, "bolt", "Quick notes")
            item(.locked, "lock", "Locked notes")
            item(.attachments, "paperclip", "Attachments")
            item(.trash, "trash", "Trash")
            if !compact {
                Rectangle().fill(Palette.ink.opacity(0.12)).frame(height: 1).padding(.horizontal, 12).padding(.vertical, 8)
                ForEach(store.notebooks) { nb in
                    item(.notebook(nb.id), "folder", nb.name)
                        .contextMenu {
                            Button("Delete notebook", role: .destructive) {
                                if case .notebook(let cur) = section, cur == nb.id { section = .all }
                                store.deleteNotebook(nb.id)
                            }
                        }
                }
                if adding {
                    HStack(spacing: 8) {
                        Image(systemName: "folder.badge.plus").font(.system(size: 13)).foregroundStyle(Palette.ink.opacity(0.55))
                        TextField("Notebook name", text: $newName)
                            .textFieldStyle(.plain).font(.system(size: 14))
                            .onSubmit { commitNotebook() }
                        Button { newName = ""; adding = false } label: {
                            Image(systemName: "xmark.circle.fill").font(.system(size: 13)).foregroundStyle(Palette.ink.opacity(0.35))
                        }.buttonStyle(.plain)
                    }
                    .padding(.horizontal, 12).frame(height: 36)
                    .glass(Capsule())
                    .padding(.top, 4)
                } else {
                    Button { adding = true } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "plus").font(.system(size: 13, weight: .medium)).frame(width: 20)
                            Text("New notebook").font(.system(size: 14))
                            Spacer()
                        }
                        .padding(.horizontal, 12).frame(height: 36).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).foregroundStyle(Palette.blue)
                }
            }
            Spacer()
            Button { showSync = true } label: {
                HStack(spacing: 10) {
                    Image(systemName: sync.signedIn ? "arrow.triangle.2.circlepath" : "icloud.and.arrow.up")
                        .font(.system(size: 14)).frame(width: 20)
                    if !compact {
                        Text(sync.signedIn ? (sync.syncing ? "Syncing\u{2026}" : sync.status) : "Sign in to sync")
                            .font(.system(size: 12.5)).lineLimit(1)
                            .foregroundStyle(sync.signedIn ? Palette.ink.opacity(0.6) : Palette.blue)
                        Spacer()
                    }
                }
                .padding(.horizontal, compact ? 0 : 12).frame(height: 44)
                .frame(maxWidth: .infinity, alignment: compact ? .center : .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .foregroundStyle(sync.signedIn ? Palette.ink.opacity(0.6) : Palette.blue)
            .sheet(isPresented: $showSync) { SyncSheet { showSync = false } }
        }
        .padding(.horizontal, 10).padding(.vertical, 12)
        .frame(width: compact ? 72 : 236)
        .frame(maxHeight: .infinity, alignment: .top)
        .glass(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .padding(12)
    }
}

// MARK: - Library (grid)

struct FoldCorner: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: r.minX, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
        p.closeSubpath()
        return p
    }
}

struct NoteTile: View {
    let note: Note

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ZStack(alignment: .topTrailing) {
                Text(note.body.isEmpty ? "Empty note" : plainPreview(note.body))
                    .font(.system(size: 13)).foregroundStyle(Palette.cardText)
                    .lineLimit(8).padding(14)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                FoldCorner().fill(Color.white.opacity(0.5)).frame(width: 26, height: 26)
            }
            .frame(height: 150)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Palette.paper[note.paper % Palette.paper.count]))
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            Text(note.title.isEmpty ? "Untitled" : note.title)
                .font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1)
            HStack(spacing: 6) {
                Text(dateText(note.updatedAt)).font(.system(size: 12)).foregroundStyle(Palette.ink.opacity(0.55))
                Spacer()
                if note.label > 0 { Circle().fill(Palette.labels[note.label - 1]).frame(width: 9, height: 9) }
                if note.favorite { Image(systemName: "star.fill").font(.system(size: 11)).foregroundStyle(Palette.gold) }
            }
        }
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
        case .locked: return "Locked notes"
        case .attachments: return "Attachments"
        case .trash: return "Trash"
        case .notebook(let id): return store.notebooks.first { $0.id == id }?.name ?? "Notes"
        }
    }

    private var visible: [Note] { visibleNotes(store, section, colorFilter: colorFilter, query: query) }

    private func newNote() {
        var nb: String? = nil
        if case .notebook(let id) = section { nb = id }
        onOpen(store.create(notebookId: nb, quick: section == .quick).id)
    }

    private func grid(_ notes: [Note]) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 175), spacing: 18, alignment: .top)], spacing: 20) {
            ForEach(notes) { n in
                NoteTile(note: n)
                    .contentShape(Rectangle())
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
    }

    @ViewBuilder private func block(_ heading: String?, _ notes: [Note]) -> some View {
        if !notes.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                if let heading { Text(heading).font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.ink) }
                grid(notes)
            }
        }
    }

    var body: some View {
        let grouped = section == .all && query.isEmpty && colorFilter == 0
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Text(title).font(.system(size: 26, weight: .semibold)).foregroundStyle(Palette.ink)
                Text("\(visible.count)").font(.system(size: 14)).foregroundStyle(Palette.ink.opacity(0.5))
                Spacer()
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").font(.system(size: 13)).foregroundStyle(Palette.ink.opacity(0.5))
                    TextField("Search notes", text: $query).textFieldStyle(.plain).font(.system(size: 14))
                }
                .padding(.horizontal, 14).frame(width: 230, height: 36)
                .glass(Capsule())
                if section == .trash {
                    if !visible.isEmpty {
                        Button { store.emptyTrash() } label: {
                            Text("Empty trash").font(.system(size: 14, weight: .semibold)).foregroundStyle(Color(hex: 0xC93A3A))
                                .padding(.horizontal, 16).frame(height: 36)
                        }.buttonStyle(.plain).glass(Capsule())
                    }
                } else {
                    Button { newNote() } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "plus").font(.system(size: 12, weight: .semibold))
                            Text("New note").font(.system(size: 14, weight: .semibold))
                        }
                        .foregroundStyle(.white).padding(.horizontal, 16).frame(height: 36)
                    }
                    .buttonStyle(.plain).keyboardShortcut("n")
                    .glass(Capsule(), tint: Palette.blue)
                }
            }
            .padding(.top, 22).padding(.trailing, 28)

            HStack(spacing: 10) {
                Button { colorFilter = 0 } label: {
                    Text("All").font(.system(size: 13, weight: .medium))
                        .foregroundStyle(colorFilter == 0 ? Color.white : Palette.ink)
                        .padding(.horizontal, 14).frame(height: 28)
                        .background(Capsule().fill(colorFilter == 0 ? Palette.blue : Palette.ink.opacity(0.08)))
                }.buttonStyle(.plain)
                ForEach(0..<Palette.labels.count, id: \.self) { i in
                    Circle().fill(Palette.labels[i]).frame(width: 22, height: 22)
                        .overlay(Circle().stroke(Palette.ink, lineWidth: colorFilter == i + 1 ? 2 : 0).padding(-3))
                        .onTapGesture { colorFilter = colorFilter == i + 1 ? 0 : i + 1 }
                }
                Spacer()
            }
            .padding(.vertical, 16)

            if visible.isEmpty {
                Spacer()
                Text(section == .trash ? "Trash is empty" : (section == .locked || section == .attachments) ? "Nothing here yet" : "No notes here yet. Press \u{2318}N to write one.")
                    .foregroundStyle(Palette.ink.opacity(0.55)).frame(maxWidth: .infinity)
                Spacer()
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 28) {
                        if grouped {
                            block("Favorites", visible.filter { $0.favorite })
                            block("Quick notes", visible.filter { $0.quick && !$0.favorite })
                            block("Notes", visible.filter { !$0.quick && !$0.favorite })
                        } else {
                            block(nil, visible)
                        }
                    }
                    .padding(.trailing, 28).padding(.bottom, 28)
                }
            }
        }
        .padding(.leading, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

// MARK: - Note list beside the editor

struct NoteListColumn: View {
    @ObservedObject var store: Store
    let section: NavSection
    @Binding var openId: String?

    private var title: String {
        switch section {
        case .all: return "All notes"
        case .favorites: return "Favorites"
        case .quick: return "Quick notes"
        case .locked: return "Locked notes"
        case .attachments: return "Attachments"
        case .trash: return "Trash"
        case .notebook(let id): return store.notebooks.first { $0.id == id }?.name ?? "Notes"
        }
    }

    var body: some View {
        let notes = visibleNotes(store, section, colorFilter: 0, query: "")
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title).font(.system(size: 18, weight: .semibold)).foregroundStyle(Palette.ink)
                Spacer()
                Button {
                    var nb: String? = nil
                    if case .notebook(let id) = section { nb = id }
                    openId = store.create(notebookId: nb, quick: section == .quick).id
                } label: {
                    Image(systemName: "square.and.pencil").font(.system(size: 14))
                        .foregroundStyle(Palette.ink).frame(width: 32, height: 32)
                }
                .buttonStyle(.plain).glass(Circle())
            }
            .padding(.horizontal, 6).padding(.bottom, 8)
            ScrollView {
                VStack(spacing: 2) {
                    ForEach(notes) { n in
                        let selected = openId == n.id
                        Button { openId = n.id } label: {
                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 6) {
                                    Text(n.title.isEmpty ? "Untitled" : n.title)
                                        .font(.system(size: 14, weight: .semibold)).lineLimit(1)
                                    Spacer(minLength: 0)
                                    if n.label > 0 { Circle().fill(Palette.labels[n.label - 1]).frame(width: 8, height: 8) }
                                    if n.favorite { Image(systemName: "star.fill").font(.system(size: 10)).foregroundStyle(Palette.gold) }
                                }
                                Text("\(dateText(n.updatedAt))   \(plainPreview(n.body).replacingOccurrences(of: "\n", with: " "))")
                                    .font(.system(size: 12)).foregroundStyle(Palette.ink.opacity(0.6)).lineLimit(1)
                            }
                            .foregroundStyle(Palette.ink)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 12).padding(.vertical, 9)
                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .fill(selected ? Palette.blue.opacity(0.16) : Color.clear))
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .padding(.vertical, 18).padding(.horizontal, 8)
        .frame(width: 272)
        .frame(maxHeight: .infinity, alignment: .top)
    }
}

// MARK: - Editor

struct EditorView: View {
    @ObservedObject var store: Store
    let id: String
    let onClose: () -> Void
    @Local private var title = ""
    @Local private var bodyText = ""
    @Local private var loaded = false
    @Local private var pending: DispatchWorkItem? = nil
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

    private func flush() {
        pending?.cancel()
        guard store.note(id) != nil else { return }
        let blank = title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && bodyText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if blank { store.deleteForever(id) } else { save() }
    }

    private func tool(_ label: String, bold: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.system(size: 12, weight: bold ? .bold : .medium))
                .foregroundStyle(Palette.ink)
                .padding(.horizontal, 10).frame(height: 26)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func iconButton(_ name: String, tint: Color = Palette.ink, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: name).font(.system(size: 13)).foregroundStyle(tint)
                .frame(width: 30, height: 30).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    var body: some View {
        let n = note
        let paper = Palette.paper[(n?.paper ?? 0) % Palette.paper.count]
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                iconButton("chevron.left") { onClose() }
                    .glass(Circle())
                    .keyboardShortcut(.escape, modifiers: [])
                Spacer()
                HStack(spacing: 0) {
                    tool("H") { actions.prefix("# ") }
                    tool("B", bold: true) { actions.wrap("**") }
                    tool("I") { actions.wrap("*") }
                    tool("List") { actions.prefix("- ") }
                    tool("Checklist") { actions.prefix("- [ ] ") }
                    tool("Quote") { actions.prefix("> ") }
                    tool("Code") { actions.wrap("`") }
                }
                .padding(.horizontal, 6).frame(height: 36)
                .glass(Capsule())
                Spacer()
                HStack(spacing: 2) {
                    Menu {
                        Button("No label") { edit { $0.label = 0 } }
                        ForEach(0..<Palette.labels.count, id: \.self) { i in
                            Button(["Red", "Orange", "Yellow", "Green", "Blue", "Purple"][i]) { edit { $0.label = i + 1 } }
                        }
                    } label: {
                        Circle().fill((n?.label ?? 0) > 0 ? Palette.labels[(n?.label ?? 1) - 1] : Palette.ink.opacity(0.2))
                            .frame(width: 14, height: 14).frame(width: 30, height: 30)
                    }
                    .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                    Menu {
                        Button("No notebook") { edit { $0.notebookId = nil } }
                        ForEach(store.notebooks) { nb in Button(nb.name) { edit { $0.notebookId = nb.id } } }
                    } label: {
                        Image(systemName: "folder").font(.system(size: 13)).foregroundStyle(Palette.ink).frame(width: 30, height: 30)
                    }
                    .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                    iconButton((n?.favorite ?? false) ? "star.fill" : "star", tint: (n?.favorite ?? false) ? Palette.gold : Palette.ink) {
                        edit { $0.favorite.toggle() }
                    }
                    iconButton("trash") { pending?.cancel(); save(); store.trash(id); onClose() }
                }
                .padding(.horizontal, 6).frame(height: 36)
                .glass(Capsule())
            }
            .padding(.horizontal, 18).padding(.top, 16).padding(.bottom, 8)

            TextField("Title", text: $title)
                .textFieldStyle(.plain)
                .font(.system(size: 30, weight: .semibold))
                .foregroundStyle(Palette.ink)
                .padding(.horizontal, 34).padding(.top, 8)
            MarkdownEditor(text: $bodyText, actions: actions)
                .padding(.horizontal, 34).padding(.top, 8).padding(.bottom, 18)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 28, style: .continuous).fill(paper))
        .padding(12)
        .environment(\.colorScheme, .light)
        .onAppear {
            if !loaded, let nn = note { title = nn.title; bodyText = nn.body; loaded = true }
        }
        .onDisappear { flush() }
        .onChange(of: title) { schedule() }
        .onChange(of: bodyText) { schedule() }
    }
}


// MARK: - Sync sheet

struct SyncSheet: View {
    @ObservedObject private var sync = SyncEngine.shared
    let close: () -> Void

    private func pill(_ title: String, filled: Bool, danger: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.system(size: 14, weight: .semibold))
                .foregroundStyle(filled ? Color.white : (danger ? Color(hex: 0xC93A3A) : Palette.ink))
                .padding(.horizontal, 18).frame(height: 36)
        }
        .buttonStyle(.plain)
        .glass(Capsule(), tint: filled ? Palette.blue : nil)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Google Drive sync").font(.system(size: 20, weight: .semibold))
            if !sync.signedIn {
                Text("Sign in to keep your notes in step with your phone. They are saved as Markdown files in a folder named Notes in your Drive.")
                    .font(.system(size: 14)).foregroundStyle(Palette.ink.opacity(0.7)).fixedSize(horizontal: false, vertical: true)
                if sync.configMissing {
                    Text("One-time setup: put your Google client details in a file named google-client.json in the Notes folder, then try again.")
                        .font(.system(size: 13)).foregroundStyle(Color(hex: 0xC93A3A)).fixedSize(horizontal: false, vertical: true)
                    pill("Open that folder", filled: false) {
                        try? FileManager.default.createDirectory(at: GoogleConfig.folder, withIntermediateDirectories: true)
                        NSWorkspace.shared.open(GoogleConfig.folder)
                    }
                }
                Text(sync.status).font(.system(size: 12)).foregroundStyle(Palette.ink.opacity(0.5))
                pill("Continue with Google", filled: true) { sync.signIn() }
            } else {
                Text(sync.email ?? "Signed in").font(.system(size: 15, weight: .medium))
                Text(sync.syncing ? "Syncing\u{2026}" : sync.status).font(.system(size: 13)).foregroundStyle(Palette.ink.opacity(0.6))
                HStack(spacing: 10) {
                    pill("Sync now", filled: true) { sync.syncNow() }
                    pill("Sign out", filled: false, danger: true) { sync.signOut(); close() }
                }
            }
            HStack { Spacer(); pill("Done", filled: false, action: close) }
        }
        .foregroundStyle(Palette.ink)
        .padding(24).frame(width: 420)
        .environment(\.colorScheme, .light)
    }
}

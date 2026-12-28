import SwiftUI
import UniformTypeIdentifiers

// The Mac screens follow the design files MacLibrary and MacEditor: flat surfaces, a 236 pt sidebar that
// folds into a 72 pt icon rail when a note is open, a 272 pt note list, the paper, and a 248 pt inspector.

enum NavSection: Hashable {
    case all, favorites, quick, locked, attachments, trash, reminders
    case notebook(String)
}

func visibleNotes(_ store: Store, _ section: NavSection, colorFilter: Int, query: String) -> [Note] {
    store.notes.filter { n in
        let inSection: Bool
        switch section {
        case .trash: inSection = n.trashedAt != nil
        case .reminders: inSection = false
        // All notes lists the folders, then only notes in no folder; a colour filter or search looks inside folders too.
        case .all: inSection = n.trashedAt == nil && (n.notebookId == nil || colorFilter != 0 || !query.isEmpty)
        case .favorites: inSection = n.trashedAt == nil && n.favorite
        case .quick: inSection = n.trashedAt == nil && n.quick
        case .locked: inSection = n.trashedAt == nil && store.isLocked(n)
        case .attachments: inSection = n.trashedAt == nil && store.attachments.contains { $0.noteId == n.id }
        case .notebook(let id): inSection = n.trashedAt == nil && n.notebookId == id
        }
        let matchesColor = colorFilter == 0 || n.label == colorFilter
        let matchesQuery = query.isEmpty
            || n.title.localizedCaseInsensitiveContains(query)
            || n.tags.localizedCaseInsensitiveContains(query)
            || (!store.isLocked(n) && n.body.localizedCaseInsensitiveContains(query))
        return inSection && matchesColor && matchesQuery
    }
}

func dateText(_ ms: Int64) -> String { Dates.stamp(ms) }

func monthTitleFor(_ ms: Int64) -> String { monthTitle(ms) }

private func monthTitle(_ ms: Int64) -> String {
    let d = Dates.date(ms)
    return Dates.format(Calendar.current.isDate(d, equalTo: Date(), toGranularity: .year) ? "LLLL" : "LLLLyyyy", d)
}

private func sectionTitle(_ s: NavSection, _ store: Store) -> String {
    switch s {
    case .all: return "All notes"
    case .favorites: return "Favorites"
    case .quick: return "Quick notes"
    case .locked: return "Locked notes"
    case .attachments: return "Attachments"
    case .trash: return "Trash"
    case .reminders: return "Reminders"
    case .notebook(let id): return store.notebooks.first { $0.id == id }?.name ?? "Folder"
    }
}

private func notebookId(_ s: NavSection) -> String? {
    if case .notebook(let id) = s { return id }
    return nil
}

let labelNames = ["Red", "Orange", "Yellow", "Green", "Blue", "Purple"]

// MARK: - Root

struct ContentView: View {
    @StateObject private var store = Store.shared
    @Local private var section: NavSection = .all
    @Local private var openId: String?
    @Local private var showSync = false
    @Local private var showNewNotebook = false
    @Local private var showSettings = false
    @ObservedObject private var theme = ThemeStore.shared
    @ObservedObject private var remindersNav = RemindersNav.shared

    init(open: String? = nil) { _openId = Local(wrappedValue: open) }

    /// Opens a note, asking for Touch ID or the Mac password first when it is locked.
    private func openNote(_ id: String) {
        if let n = store.note(id), store.isLocked(n) {
            Gate.require("Unlock this note") { openId = id }
        } else {
            openId = id
        }
    }

    var body: some View {
        let editing = openId != nil && store.note(openId ?? "") != nil
        HStack(spacing: 0) {
            if editing {
                Rail(section: $section, openId: $openId, showSync: $showSync, showSettings: $showSettings)
                NoteListColumn(store: store, section: section, openId: $openId, open: { openNote($0) })
                EditorView(store: store, id: openId ?? "") { openId = nil }
                    .id(openId ?? "")
            } else {
                Sidebar(store: store, section: $section, openId: $openId,
                        showSync: $showSync, showNewNotebook: $showNewNotebook, showSettings: $showSettings)
                if section == .reminders {
                    RemindersView()
                } else {
                    Library(store: store, section: section, open: { openNote($0) }, pickNotebook: { section = .notebook($0) })
                }
            }
        }
        .background(AppBackground())
        .background(WindowChrome())
        .ignoresSafeArea()
        .preferredColorScheme(theme.scheme)
        .frame(minWidth: 1000, minHeight: 600 - titleRow)   // the title row is added by the window
        .onChange(of: remindersNav.open) { open in
            if open { openId = nil; section = .reminders; remindersNav.open = false }
        }
        .onChange(of: remindersNav.note) { id in
            if let id { remindersNav.note = nil; if section == .reminders { section = .all }; openNote(id) }
        }
        .sheet(isPresented: $showSync) { SyncSheet { showSync = false } }
        .sheet(isPresented: $showSettings) { SettingsSheet { showSettings = false } }
        .sheet(isPresented: $showNewNotebook) {
            NewNotebookSheet { name in
                if let name = name { store.addNotebook(name) }
                showNewNotebook = false
            }
        }
    }
}

// MARK: - Sidebar (236 pt)

private struct NavRow: View {
    let g: G
    var tint: Color? = nil
    let title: String
    var count: Int? = nil
    let selected: Bool
    let action: () -> Void
    @Local private var hover = false

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Glyph(g: g, size: 21, color: tint ?? Palette.ink, active: hover)
                Text(title)
                    .font(.system(size: 14, weight: selected ? .semibold : .medium))
                    .foregroundStyle(Palette.ink)
                    .lineLimit(1)
                Spacer(minLength: 0)
                if let c = count, c > 0 {
                    Text("\(c)").font(.system(size: 12)).foregroundStyle(Mac.muted)
                }
            }
            .padding(.horizontal, 12)
            .frame(height: 36)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(selected ? Mac.selected : (hover ? Color.black.opacity(0.045) : Color.clear)))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .onHover { hover = $0 }
    }
}

struct Sidebar: View {
    @ObservedObject var store: Store
    @Binding var section: NavSection
    @Binding var openId: String?
    @Binding var showSync: Bool
    @Binding var showNewNotebook: Bool
    @Local private var deleteAsk: Notebook? = nil
    @Local private var renaming: Notebook? = nil
    @Binding var showSettings: Bool
    @ObservedObject private var sync = SyncEngine.shared
    @ObservedObject private var reminders = ReminderStore.shared

    private var live: [Note] { store.notes.filter { $0.trashedAt == nil } }

    private func importMarkdown() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = true
        panel.canChooseDirectories = true
        panel.canChooseFiles = true
        panel.prompt = "Import"
        panel.message = "Choose Markdown files, or a whole folder such as an Obsidian vault. Pictures and files come along."
        guard panel.runModal() == .OK else { return }
        let urls = panel.urls, nb = notebookId(section)
        Task { let r = await importNotes(urls, into: nb, store: store); await MainActor.run { tell(r.imported.0, r.imported.1) } }
    }

    private func exportAllMarkdown() { askAndExport(store.notes.filter { $0.trashedAt == nil }, store: store) }

    private var syncLine: String {
        if !sync.signedIn { return "Not signed in" }
        return sync.syncing ? "Syncing\u{2026}" : sync.status
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(spacing: 2) {
                NavRow(g: .note, title: "All notes", count: live.count, selected: section == .all) { section = .all }
                NavRow(g: .star, title: "Favorites", count: live.filter { $0.favorite }.count, selected: section == .favorites) { section = .favorites }
                NavRow(g: .bolt, title: "Quick notes", count: live.filter { $0.quick }.count, selected: section == .quick) { section = .quick }
                NavRow(g: .bell, title: "Reminders", count: reminders.live.filter { !$0.completed() }.count, selected: section == .reminders) { section = .reminders }
                NavRow(g: .lock, title: "Locked notes", selected: section == .locked) { section = .locked }
                NavRow(g: .clip, title: "Attachments", selected: section == .attachments) { section = .attachments }
                NavRow(g: .trash, title: "Trash", count: store.notes.filter { $0.trashedAt != nil }.count, selected: section == .trash) { section = .trash }
            }
            Rectangle().fill(Mac.border).frame(height: 1).padding(.vertical, 10).padding(.horizontal, 4)
            ScrollView {
                VStack(spacing: 2) {
                    ForEach(store.notebooks) { nb in
                        NavRow(g: nb.locked ? .lock : .folder, tint: nb.locked ? nil : folderColor(nb), title: nb.name,
                               count: live.filter { $0.notebookId == nb.id }.count,
                               selected: section == .notebook(nb.id)) {
                            if nb.locked { Gate.require("Unlock the folder \(nb.name)") { section = .notebook(nb.id) } }
                            else { section = .notebook(nb.id) }
                        }
                            .contextMenu {
                                if nb.locked {
                                    Button("Remove folder lock") {
                                        Gate.require("Remove the lock from \(nb.name)") { store.setNotebookLocked(nb.id, false) }
                                    }
                                } else if Gate.available() {
                                    Button("Lock folder") { store.setNotebookLocked(nb.id, true) }
                                }
                                Divider()
                                Button("Rename\u{2026}") { renaming = nb }
                                Menu("Change colour") {
                                    ForEach(0..<folderColorNames.count, id: \.self) { i in
                                        Button(action: { store.setNotebookColor(nb.id, i) }) {
                                            if folderColorIndex(nb) == i { Label(folderColorNames[i], systemImage: "checkmark") }
                                            else { Text(folderColorNames[i]) }
                                        }
                                    }
                                }
                                Divider()
                                Button("Delete folder\u{2026}", role: .destructive) { deleteAsk = nb }
                            }
                    }
                    NavRow(g: .plus, title: "New folder", selected: false) { showNewNotebook = true }
                }
            }
            .sheet(item: $renaming) { nb in
                NewNotebookSheet(title: "Rename folder", initial: nb.name, button: "Save") { name in
                    if let name = name { store.renameNotebook(nb.id, name) }
                    renaming = nil
                }
            }
            .alert("Delete \(deleteAsk?.name ?? "")?", isPresented: Binding(get: { deleteAsk != nil }, set: { if !$0 { deleteAsk = nil } })) {
                Button("Delete", role: .destructive) {
                    if let nb = deleteAsk {
                        if section == .notebook(nb.id) { section = .all }
                        store.deleteNotebook(nb.id)
                    }
                    deleteAsk = nil
                }
                Button("Cancel", role: .cancel) { deleteAsk = nil }
            } message: {
                Text("Its notes stay in All notes, outside any folder.")
            }
            Spacer(minLength: 8)
            VStack(spacing: 2) {
                NavRow(g: .down, title: "Import", selected: false, action: importMarkdown)
                NavRow(g: .up, title: "Export all", selected: false, action: exportAllMarkdown)
                NavRow(g: .gear, title: "Settings", selected: false) { showSettings = true }
                SyncLine(text: syncLine) { showSync = true }
            }
        }
        .padding(.top, titleRow + 4).padding(.bottom, 14).padding(.horizontal, 10)
        .frame(width: 236)
        .frame(maxHeight: .infinity, alignment: .top)
        .flatPanel(.trailing)
    }
}

private struct SyncLine: View {
    let text: String
    let action: () -> Void
    @Local private var hover = false

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Glyph(g: .sync, size: 21, color: Mac.muted, active: hover)
                Text(text).font(.system(size: 12)).foregroundStyle(Mac.muted).lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12).frame(height: 36)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(hover ? Color.black.opacity(0.045) : Color.clear))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .onHover { hover = $0 }
    }
}

// MARK: - Icon rail (72 pt, shown while a note is open)

struct Rail: View {
    @Binding var section: NavSection
    @Binding var openId: String?
    @Binding var showSync: Bool
    @Binding var showSettings: Bool

    private func pick(_ s: NavSection) { section = s; openId = nil }

    var body: some View {
        VStack(spacing: 6) {
            IconButton(g: .note, selected: section == .all ? Mac.selectedRail : nil, help: "All notes") { pick(.all) }
            IconButton(g: .star, selected: section == .favorites ? Mac.selectedRail : nil, help: "Favorites") { pick(.favorites) }
            IconButton(g: .bolt, selected: section == .quick ? Mac.selectedRail : nil, help: "Quick notes") { pick(.quick) }
            IconButton(g: .trash, selected: section == .trash ? Mac.selectedRail : nil, help: "Trash") { pick(.trash) }
            Spacer()
            IconButton(g: .gear, tint: Mac.muted, help: "Settings") { showSettings = true }
            IconButton(g: .sync, tint: Mac.muted, help: "Sync") { showSync = true }
        }
        .padding(.top, titleRow + 4).padding(.bottom, 14)
        .frame(width: 88)   // wide enough for the three window buttons above it
        .frame(maxHeight: .infinity, alignment: .top)
        .flatPanel(.trailing)
    }
}

// MARK: - Library

private struct FoldShape: Shape {
    var cut: CGFloat
    var radius: CGFloat = 14

    var animatableData: CGFloat {
        get { cut }
        set { cut = newValue }
    }

    func path(in r: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: r.minX + radius, y: r.minY))
        if cut > 0 {
            let rr = min(5, cut / 3), k = rr / 1.41421
            p.addLine(to: CGPoint(x: r.maxX - cut - rr, y: r.minY))
            p.addQuadCurve(to: CGPoint(x: r.maxX - cut + k, y: r.minY + k), control: CGPoint(x: r.maxX - cut, y: r.minY))
            p.addLine(to: CGPoint(x: r.maxX - k, y: r.minY + cut - k))
            p.addQuadCurve(to: CGPoint(x: r.maxX, y: r.minY + cut + rr), control: CGPoint(x: r.maxX, y: r.minY + cut))
        } else {
            p.addLine(to: CGPoint(x: r.maxX - radius, y: r.minY))
            p.addArc(tangent1End: CGPoint(x: r.maxX, y: r.minY), tangent2End: CGPoint(x: r.maxX, y: r.minY + radius), radius: radius)
        }
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - radius))
        p.addArc(tangent1End: CGPoint(x: r.maxX, y: r.maxY), tangent2End: CGPoint(x: r.maxX - radius, y: r.maxY), radius: radius)
        p.addLine(to: CGPoint(x: r.minX + radius, y: r.maxY))
        p.addArc(tangent1End: CGPoint(x: r.minX, y: r.maxY), tangent2End: CGPoint(x: r.minX, y: r.maxY - radius), radius: radius)
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + radius))
        p.addArc(tangent1End: CGPoint(x: r.minX, y: r.minY), tangent2End: CGPoint(x: r.minX + radius, y: r.minY), radius: radius)
        p.closeSubpath()
        return p
    }
}

private struct FlapShape: Shape {
    var size: CGFloat
    var animatableData: CGFloat {
        get { size }
        set { size = newValue }
    }

    func path(in r: CGRect) -> Path {
        var p = Path()
        let rr = min(5, size / 3), k = rr / 1.41421
        p.move(to: CGPoint(x: r.maxX - size + k, y: r.minY + k))
        p.addLine(to: CGPoint(x: r.maxX - k, y: r.minY + size - k))
        p.addQuadCurve(to: CGPoint(x: r.maxX - rr, y: r.minY + size), control: CGPoint(x: r.maxX, y: r.minY + size))
        p.addLine(to: CGPoint(x: r.maxX - size + rr, y: r.minY + size))
        p.addQuadCurve(to: CGPoint(x: r.maxX - size, y: r.minY + size - rr), control: CGPoint(x: r.maxX - size, y: r.minY + size))
        p.addLine(to: CGPoint(x: r.maxX - size, y: r.minY + rr))
        p.addQuadCurve(to: CGPoint(x: r.maxX - size + k, y: r.minY + k), control: CGPoint(x: r.maxX - size, y: r.minY))
        p.closeSubpath()
        return p
    }
}

/// A note as a paper tile with its title and date underneath. A labelled note has a folded corner in the
/// label colour; the fold grows on hover and the tile shrinks to 94% while pressed.
enum NoteView: Int, CaseIterable, Identifiable {
    case largeGrid, smallGrid, list, simpleList
    var id: Int { rawValue }
    var label: String { ["Large grid", "Small grid", "List", "Simple list"][rawValue] }
    var glyph: G { [.gridLarge, .gridSmall, .listCard, .listThumb][rawValue] }
}

struct NoteTile: View {
    let note: Note
    let height: CGFloat
    var style: NoteView = .smallGrid
    var delay: Double = 0
    var selecting = false
    var isSelected = false
    var locked = false
    var onLong: () -> Void = {}
    var dragText = ""
    /// Paper colours of the notes that travel with this one when dragged (this note first).
    var dragPapers: [Int] = []
    let action: () -> Void
    @Local private var hover = false
    @Local private var shown = false
    @Local private var justHeld = false

    private func card(_ h: CGFloat, compact: Bool) -> some View {
        let paper = locked ? dyn(0xD9DEE7, 0x272D37) : Palette.paper[note.paper % Palette.paper.count]
        let labelled = note.label > 0
        let fold: CGFloat = compact ? 16 : (hover ? 36 : 26)
        return ZStack(alignment: .topLeading) {
            FoldShape(cut: fold).fill(paper)
            if locked {
                Glyph(g: .lock, size: compact ? 20 : 30, color: dyn(0x1C2430, 0xB9C1CE))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                if let cover = Store.shared.covers[note.id], !compact, let pic = MediaCache.thumb(cover) {
                    // A note with a picture leads with it, and keeps a line or two of its words.
                    let words = plainPreview(String(note.body.prefix(700))).trimmingCharacters(in: .whitespacesAndNewlines)
                    VStack(alignment: .leading, spacing: 0) {
                        Color.black.opacity(0.06).overlay(Image(nsImage: pic).resizable().scaledToFill()).clipped()
                        if !words.isEmpty {
                            Text(words).font(.system(size: 12)).foregroundStyle(Palette.cardText).lineLimit(2)
                                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 12).padding(.vertical, 8)
                        }
                    }
                    .clipShape(FoldShape(cut: fold))
                } else {
                Text(plainPreview(String(note.body.prefix(700))))
                    .font(.system(size: compact ? 8 : 12))
                    .lineSpacing(compact ? 1 : 3)
                    .foregroundStyle(Palette.cardText)
                    .multilineTextAlignment(.leading)
                    .padding(.leading, compact ? 7 : 12).padding(.top, compact ? 7 : 12).padding(.bottom, compact ? 4 : 10)
                    .padding(.trailing, compact ? 12 : fold)   // narrow tiles need the width for whole words
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .clipped()
                }
            }
        }
        .frame(height: h)
        // The folded corner is drawn last and solid, so no picture or words show over or through it.
        .overlay(alignment: .topTrailing) {
            ZStack {
                FlapShape(size: fold).fill(labelled ? Palette.labels[note.label - 1] : paper)
                if !labelled { FlapShape(size: fold).fill(Color.black.opacity(0.22)) }
            }
            .frame(width: fold, height: fold)
        }
        .overlay(alignment: .topLeading) {
            if selecting && !compact { Radio(on: isSelected).padding(8) }
        }
    }

    private var meta: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(note.title.isEmpty ? "Untitled" : note.title)
                .font(.system(size: 15, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1)
            HStack(spacing: 6) {
                Text(dateText(note.updatedAt)).font(.system(size: 12)).foregroundStyle(Mac.muted)
                if note.favorite { Glyph(g: .star, size: 13, color: Palette.gold, fill: true) }
                if noteHasReminder(note.id) { Glyph(g: .bell, size: 13, color: Palette.blue) }
            }
        }
    }

    var body: some View {
        Group {
            switch style {
            case .largeGrid, .smallGrid:
                VStack(spacing: 8) {
                    card(height, compact: false)
                    VStack(spacing: 2) {
                        Text(note.title.isEmpty ? "Untitled" : note.title)
                            .font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1)
                        HStack(spacing: 4) {
                            Text(dateText(note.updatedAt)).font(.system(size: 12)).foregroundStyle(Mac.muted)
                            if note.favorite { Glyph(g: .star, size: 13, color: Palette.gold, fill: true) }
                            if noteHasReminder(note.id) { Glyph(g: .bell, size: 13, color: Palette.blue) }
                        }
                    }
                }
            case .list:
                VStack(alignment: .leading, spacing: 8) {
                    card(120, compact: false)
                    meta.padding(.leading, 4)
                }
            case .simpleList:
                HStack(spacing: 14) {
                    if selecting { Radio(on: isSelected) }
                    card(64, compact: true).frame(width: 64)
                    meta
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 10).padding(.vertical, 6)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(hover ? Mac.hover : Color.clear))
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { if justHeld { justHeld = false } else { action() } }
        .onHover { hover = $0 }
        .simultaneousGesture(LongPressGesture(minimumDuration: 0.6).onEnded { _ in justHeld = true; onLong() })
        .onDrag({ NSItemProvider(object: (dragText.isEmpty ? "note:\(note.id)" : dragText) as NSString) },
                preview: { DragStack(papers: dragPapers.isEmpty ? [note.paper] : dragPapers) })
        .animation(.easeOut(duration: 0.22), value: hover)
        .opacity(shown ? 1 : 0.5)
        .scaleEffect(shown ? 1 : 0.97)
        .offset(y: shown ? 0 : 8)
        .onAppear { withAnimation(.easeOut(duration: 0.28).delay(delay)) { shown = true } }
    }
}

private struct ColorDots: View {
    @Binding var selected: Int
    var size: CGFloat = 20

    var body: some View {
        HStack(spacing: 8) {
            Chip(title: "All", on: selected == 0) { selected = 0 }
            ForEach(0..<Palette.labels.count, id: \.self) { i in
                Dot(color: Palette.labels[i], size: size, on: selected == i + 1) { selected = selected == i + 1 ? 0 : i + 1 }
            }
        }
    }

    struct Chip: View {
        let title: String
        let on: Bool
        let action: () -> Void
        var body: some View {
            Button(action: action) {
                Text(title).font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(on ? Palette.blue : Mac.muted)
                    .padding(.horizontal, 14).frame(height: 32)
                    .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(on ? Palette.blue : Mac.inputBorder, lineWidth: 1.5))
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressStyle())
        }
    }

    struct Dot: View {
        let color: Color
        let size: CGFloat
        let on: Bool
        let action: () -> Void
        @Local private var hover = false
        var body: some View {
            Button(action: action) {
                ZStack {
                    if on { Circle().stroke(Palette.ink, lineWidth: 2).frame(width: size + 8, height: size + 8) }
                    Circle().fill(color).frame(width: size, height: size)
                }
                .frame(width: size + 10, height: size + 10)
                .scaleEffect(hover ? 1.12 : 1)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressStyle())
            .onHover { hover = $0 }
            .animation(.spring(response: 0.25, dampingFraction: 0.6), value: hover)
        }
    }
}

struct Library: View {
    @ObservedObject var store: Store
    let section: NavSection
    let open: (String) -> Void
    var pickNotebook: (String) -> Void = { _ in }
    @Local private var colorFilter = 0
    @AppStorage("sortMode") private var sortRaw = 0
    @AppStorage("noteView") private var viewRaw = 1
    @Local private var query = ""
    @FocusState private var searchFocused: Bool
    @Local private var selecting = false
    @Local private var selected: Set<String> = []
    @Local private var confirmForever = false
    @Local private var confirmTrashSel = false
    @Local private var mergeFrom: String? = nil
    @Local private var selectedFolders: Set<String> = []
    @Local private var confirmFolderDelete = false
    @Local private var newFolderForSelection = false
    @Local private var mergeTo: String? = nil
    @Local private var showDetails = false

    private func endSelect() { selecting = false; selected = []; selectedFolders = [] }

    private func tapFolder(_ id: String) {
        if selecting {
            if selectedFolders.contains(id) { selectedFolders.remove(id) } else { selectedFolders.insert(id) }
        } else if NSEvent.modifierFlags.contains(.command) {
            selecting = true; selectedFolders = [id]
        } else {
            pickNotebook(id)
        }
    }

    /// Right-click on a folder: start selecting with it marked, or flip it while already selecting.
    private func markFolder(_ id: String) {
        selecting = true
        if selectedFolders.contains(id) { selectedFolders.remove(id) } else { selectedFolders.insert(id) }
    }

    /// Runs an action on the selected folders, asking for Touch ID or the password first if any of them is locked.
    private func withFolders(_ reason: String, _ run: @escaping ([Notebook]) -> Void) {
        let list = store.notebooks.filter { selectedFolders.contains($0.id) }
        if list.contains(where: { $0.locked }) { Gate.require(reason) { run(list) } } else { run(list) }
    }

    private func mergeFolders(into target: String) {
        withFolders("Merge locked folders") { list in
            for nb in list where nb.id != target { store.mergeNotebook(nb.id, into: target) }
            endSelect()
        }
    }

    private func deleteFolders() {
        withFolders("Delete locked folders") { list in
            for nb in list { store.deleteNotebook(nb.id) }
            endSelect()
        }
    }

    /// A note dropped on a folder is filed there. A folder dropped on a folder asks to merge. A folder never goes into a note.
    private func dropOnFolder(_ text: String, _ target: String) {
        if text.hasPrefix("note:") {
            withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) {
                for id in text.dropFirst(5).split(separator: ",") {
                    if var n = store.note(String(id)) { n.notebookId = target; store.update(n) }
                }
                endSelect()
            }
        } else if text.hasPrefix("folder:") {
            let from = String(text.dropFirst(7))
            if from != target { mergeFrom = from; mergeTo = target }
        }
    }

    private func move(to nb: String?) {
        for id in selected {
            if var n = store.note(id) { n.notebookId = nb; store.update(n) }
        }
        endSelect()
    }

    private func create() {
        let n = store.create(notebookId: notebookId(section))
        open(n.id)
    }

    private func grid(_ notes: [Note], columns: Int, height: CGFloat) -> some View {
        let view = NoteView(rawValue: viewRaw) ?? .smallGrid
        let cols = view == .largeGrid ? max(2, columns * 2 / 3) : (view == .smallGrid ? columns : 1)
        let h = view == .largeGrid ? max(height, 186) * 1.15 : height
        return LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 14, alignment: .top), count: cols), spacing: view == .simpleList ? 4 : (view == .list ? 18 : 16)) {
            ForEach(Array(notes.enumerated()), id: \.element.id) { i, n in
                NoteTile(note: n, height: h, style: view, delay: Double(min(i, 24)) * 0.025,
                         selecting: selecting, isSelected: selected.contains(n.id), locked: store.isLocked(n),
                         onLong: { selecting = true; selected.insert(n.id) },
                         dragText: "note:" + (selected.contains(n.id) ? selected.sorted().joined(separator: ",") : n.id),
                         dragPapers: selected.contains(n.id)
                            ? [n.paper] + selected.filter { $0 != n.id }.sorted().compactMap { store.note($0)?.paper }
                            : [n.paper]) {
                    if selecting {
                        if selected.contains(n.id) { selected.remove(n.id) } else { selected.insert(n.id) }
                    } else {
                        open(n.id)
                    }
                }
                .contextMenu {
                    NoteMenu(store: store, ids: selected.contains(n.id) ? selected.sorted() : [n.id]) { _ in endSelect() }
                }
            }
        }
    }

    private func heading(_ t: String) -> some View {
        Text(t).font(.system(size: 15, weight: .semibold)).foregroundStyle(Palette.ink)
    }

    var body: some View {
        let sort = SortMode(rawValue: sortRaw) ?? .modifiedNew
        let notes = sort.sorted(visibleNotes(store, section, colorFilter: colorFilter, query: query))
        let showTop = section == .all && query.isEmpty
        let favorites = showTop ? notes.filter { $0.favorite } : []
        let quick = showTop ? notes.filter { $0.quick && !$0.favorite } : []
        let rest = notes.filter { n in !(showTop && (n.favorite || n.quick)) }
        var months: [(String, [Note])] = []
        for n in rest {
            let t = sort.group(n)
            if let last = months.last, last.0 == t { months[months.count - 1].1.append(n) } else { months.append((t, [n])) }
        }

        return VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .center, spacing: 12) {
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    Text(sectionTitle(section, store)).font(.system(size: 24, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1).layoutPriority(1)
                    // Shown whole or not at all, never cut off with dots.
                    ViewThatFits(in: .horizontal) {
                        Text((section == .all && colorFilter == 0 ? "\(store.notebooks.count) \(store.notebooks.count == 1 ? "folder" : "folders") · " : "") + "\(notes.count) \(notes.count == 1 ? "note" : "notes")")
                            .font(.system(size: 13)).foregroundStyle(Mac.muted).lineLimit(1).fixedSize()
                        Color.clear.frame(width: 0, height: 0)
                    }
                }
                Spacer()
                HStack(spacing: 8) {
                    Glyph(g: .search, size: 18, color: searchFocused ? Palette.blue : Mac.muted)
                    TextField("Search", text: $query).textFieldStyle(.plain).font(.system(size: 14))
                        .focused($searchFocused)
                        .onExitCommand { query = ""; searchFocused = false }
                    if !query.isEmpty {
                        Button(action: { query = "" }) { Glyph(g: .close, size: 14, color: Mac.muted) }
                            .buttonStyle(.plain).help("Clear search")
                    }
                }
                .padding(.horizontal, 10).frame(width: searchFocused || !query.isEmpty ? 320 : 230, height: 36)
                .glass(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).stroke(Palette.blue.opacity(searchFocused ? 0.7 : 0), lineWidth: 1.5))
                .animation(.easeOut(duration: 0.18), value: searchFocused)
                .background(Button("") { searchFocused = true }.keyboardShortcut("f", modifiers: .command).buttonStyle(.plain).opacity(0).frame(width: 0, height: 0))
                .help("Search (⌘F)")
                // Select, View and Sort sit together in one group; New note stands apart in blue.
                HStack(spacing: 0) {
                    ToolSegment(g: selecting ? .close : .selectCircle, tint: selecting ? Palette.blue : Palette.ink,
                                help: selecting ? "Done selecting" : "Select notes") { if selecting { endSelect() } else { selecting = true } }
                    Rectangle().fill(Mac.border).frame(width: 1, height: 18)
                    ViewButton()
                    Rectangle().fill(Mac.border).frame(width: 1, height: 18)
                    SortButton(sortRaw: $sortRaw)
                }
                .glass(RoundedRectangle(cornerRadius: 12, style: .continuous))
                if section != .trash { NewNoteButton(action: create) }
            }
            .frame(height: titleRow).padding(.trailing, 30)
            ColorDots(selected: $colorFilter).padding(.top, 12).padding(.bottom, 8).padding(.trailing, 30)

            if !query.trimmingCharacters(in: .whitespaces).isEmpty {
                ScrollView {
                    SearchResults(store: store, query: query, open: open, openReminders: { RemindersNav.shared.open = true })
                        .padding(.top, 6).padding(.bottom, 30).padding(.trailing, 30)
                }
            } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 26) {
                    if section == .all && query.isEmpty && colorFilter == 0 && !store.notebooks.isEmpty {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 92, maximum: 92), spacing: 14, alignment: .leading)], alignment: .leading, spacing: 14) {
                            ForEach(store.notebooks) { nb in
                                FolderCard(nb: nb, count: store.notes.filter { $0.trashedAt == nil && $0.notebookId == nb.id }.count, onDropText: { dropOnFolder($0, nb.id) },
                                           selecting: selecting, isSelected: selectedFolders.contains(nb.id)) { tapFolder(nb.id) }
                                    .contextMenu {
                                        if !selected.isEmpty {
                                            Button("Move \(selected.count) \(selected.count == 1 ? "note" : "notes") to \(nb.name)") {
                                                withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { move(to: nb.id) }
                                            }
                                            Divider()
                                        }
                                        Button(selectedFolders.contains(nb.id) ? "Deselect" : "Select") { markFolder(nb.id) }
                                        if selecting {
                                            Button("Select all folders") { selectedFolders = Set(store.notebooks.map { $0.id }); selecting = true }
                                        }
                                    }
                            }
                        }
                        .padding(.vertical, 6).padding(.horizontal, 2)
                    }
                    if !query.isEmpty { FileHits(store: store, query: query, open: open) }
                    if notes.isEmpty && (query.isEmpty || fileHitCount(store, query) == 0) {
                        Text(section == .trash ? "Trash is empty." : "No notes here yet. Press New note to start one.")
                            .font(.system(size: 14)).foregroundStyle(Mac.muted).padding(.top, 40)
                    }
                    if !favorites.isEmpty || !quick.isEmpty {
                        HStack(alignment: .top, spacing: 28) {
                            if !favorites.isEmpty {
                                VStack(alignment: .leading, spacing: 12) {
                                    heading("Favorites")
                                    grid(favorites, columns: 3, height: 186)
                                }
                            }
                            if !quick.isEmpty {
                                VStack(alignment: .leading, spacing: 12) {
                                    heading("Quick notes")
                                    grid(quick, columns: 3, height: 186)
                                }
                            }
                        }
                    }
                    ForEach(months, id: \.0) { m in
                        VStack(alignment: .leading, spacing: 12) {
                            heading(m.0)
                            grid(m.1, columns: 6, height: 128)
                        }
                    }
                }
                .padding(.bottom, 30).padding(.trailing, 30)
            }
            }
        }
        .padding(.leading, 30)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .overlay(alignment: .bottom) {
            if selecting { selectionBar(notes) }
        }
        .onChange(of: section) { endSelect() }
        .alert("Move \(selected.count) \(selected.count == 1 ? "note" : "notes") to Trash?", isPresented: $confirmTrashSel) {
            Button("Delete", role: .destructive) { for id in selected { store.trash(id) }; endSelect() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("You can bring \(selected.count == 1 ? "it" : "them") back from Trash.")
        }
        .sheet(isPresented: $newFolderForSelection) {
            NewNotebookSheet { name in
                if let name = name, !name.trimmingCharacters(in: .whitespaces).isEmpty { move(to: store.addNotebook(name)) }
                newFolderForSelection = false
            }
        }
        .alert("Merge \(store.notebooks.first { $0.id == mergeFrom }?.name ?? "") into \(store.notebooks.first { $0.id == mergeTo }?.name ?? "")?",
               isPresented: Binding(get: { mergeFrom != nil }, set: { if !$0 { mergeFrom = nil; mergeTo = nil } })) {
            Button("Merge") { if let f = mergeFrom, let t = mergeTo { store.mergeNotebook(f, into: t) }; mergeFrom = nil; mergeTo = nil }
            Button("Cancel", role: .cancel) { mergeFrom = nil; mergeTo = nil }
        } message: {
            Text("Every note in it moves to the other folder, and it is deleted.")
        }
        .alert("Details", isPresented: $showDetails) {
            Button("Done", role: .cancel) {}
        } message: {
            Text(detailsText())
        }
        .alert("Delete \(selected.count) \(selected.count == 1 ? "note" : "notes") forever?", isPresented: $confirmForever) {
            Button("Delete", role: .destructive) { for id in selected { store.deleteForever(id) }; endSelect() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This can't be undone.")
        }
    }

    private func detailsText() -> String {
        let list = selected.compactMap { store.note($0) }
        let words = { (n: Note) in n.body.split(whereSeparator: { $0.isWhitespace }).count }
        if list.count == 1, let n = list.first {
            let nb = store.notebooks.first { $0.id == n.notebookId }?.name ?? "No folder"
            return "\(n.title.isEmpty ? "Untitled" : n.title)\nFolder: \(nb)\nCreated: \(Dates.full(n.createdAt))\nChanged: \(Dates.full(n.updatedAt))\nWords: \(words(n))\nFiles: \(store.attachments(of: n.id).count)"
        }
        return "\(list.count) notes, \(list.reduce(0) { $0 + words($1) }) words"
    }

    private func lockSelected() {
        let list = selected.compactMap { store.note($0) }
        guard !list.isEmpty else { return }
        if list.allSatisfy({ $0.locked }) {
            Gate.require("Remove the lock") { for var n in list { n.locked = false; store.update(n) }; endSelect() }
        } else if Gate.available() {
            for var n in list { n.locked = true; store.update(n) }
            endSelect()
        }
    }

    private func shareSelected() {
        let list = selected.compactMap { store.note($0) }
        guard !list.isEmpty else { return }
        let go = {
            let text = list.map(textOf).joined(separator: "\n\n")
            let files = list.flatMap { store.attachments(of: $0.id) }
            Task {
                let urls = await Attachments.sharable(files)
                await MainActor.run {
                    guard let view = NSApp.keyWindow?.contentView else { return }
                    let picker = NSSharingServicePicker(items: [text] + urls)
                    picker.show(relativeTo: NSRect(x: view.bounds.midX, y: 60, width: 1, height: 1), of: view, preferredEdge: .minY)
                }
            }
        }
        if list.contains(where: { store.isLocked($0) }) { Gate.require("Share locked notes", go) } else { go() }
    }

    private func exportSelected() {
        askAndExport(selected.compactMap { store.note($0) }, store: store)
        endSelect()
    }

    private func duplicateSelected() {
        for n in selected.compactMap({ store.note($0) }) {
            var c = store.create(notebookId: n.notebookId)
            c.title = (n.title.isEmpty ? "Untitled" : n.title) + " (copy)"
            c.body = n.body; c.label = n.label; c.paper = n.paper; c.tags = n.tags
            store.update(c)
            store.lend(from: n.id, to: c.id)
        }
        endSelect()
    }

    @ViewBuilder
    private func selectionBar(_ notes: [Note]) -> some View {
        if selectedFolders.isEmpty { noteBar(notes) } else { folderBar }
    }

    private var folderBar: some View {
        let n = selectedFolders.count
        let all = n == store.notebooks.count
        return HStack(spacing: 2) {
            Button(action: { selectedFolders = all ? [] : Set(store.notebooks.map { $0.id }) }) {
                HStack(spacing: 8) {
                    Radio(on: all, size: 20)
                    Text("\(n) \(n == 1 ? "folder" : "folders") selected").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.ink)
                }
                .padding(.horizontal, 12).frame(height: 44).contentShape(Rectangle())
            }
            .buttonStyle(PressStyle())
            Menu {
                Section("Merge into") {
                    ForEach(store.notebooks) { nb in
                        Button(nb.name) { mergeFolders(into: nb.id) }
                            .disabled(n == 1 && selectedFolders.contains(nb.id))
                    }
                }
            } label: { SlimLabel(g: .folder, title: "Merge", tint: Palette.ink) }
            .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
            .help("Move every note from the selected folders into one folder")
            SlimAction(g: .trash, title: "Delete", danger: true) { confirmFolderDelete = true }
        }
        .padding(.horizontal, 8)
        .glass(Capsule())
        .padding(.bottom, 22)
        .alert("Delete \(n) \(n == 1 ? "folder" : "folders")?", isPresented: $confirmFolderDelete) {
            Button("Delete", role: .destructive) { deleteFolders() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Their notes stay in All notes, outside any folder.")
        }
    }

    private func noteBar(_ notes: [Note]) -> some View {
        let none = selected.isEmpty
        let allFav = !none && selected.allSatisfy { store.note($0)?.favorite == true }
        let allLocked = !none && selected.allSatisfy { store.note($0)?.locked == true }
        return HStack(spacing: 2) {
            Button(action: { selected = (selected.count == notes.count) ? [] : Set(notes.map { $0.id }) }) {
                HStack(spacing: 8) {
                    Radio(on: !notes.isEmpty && selected.count == notes.count, size: 20)
                    Text(none ? "Select all" : "\(selected.count) selected").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.ink)
                }
                .padding(.horizontal, 12).frame(height: 44).contentShape(Rectangle())
            }
            .buttonStyle(PressStyle()).disabled(notes.isEmpty)
            if section == .trash {
                SlimAction(g: .redo, title: "Restore", disabled: none) { for id in selected { store.restore(id) }; endSelect() }
                SlimAction(g: .trash, title: "Delete forever", danger: true, disabled: none) { confirmForever = true }
            } else {
                Menu {
                    Button("New folder\u{2026}") { newFolderForSelection = true }
                    Divider()
                    Button("No folder") { move(to: nil) }
                    ForEach(store.notebooks) { nb in Button(nb.name) { move(to: nb.id) } }
                } label: { SlimLabel(g: .folder, title: "Move", tint: none ? Mac.muted : Palette.ink) }
                .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize().disabled(none)
                SlimAction(g: .lock, title: allLocked ? "Unlock" : "Lock", disabled: none, action: lockSelected)
                SlimAction(g: .up, title: "Share", disabled: none, action: shareSelected)
                SlimAction(g: .trash, title: "Delete", danger: true, disabled: none) { confirmTrashSel = true }
                Menu {
                    Button("Duplicate note", action: duplicateSelected)
                    Button(allFav ? "Remove from favorites" : "Add to favorites") {
                        for var n in selected.compactMap({ store.note($0) }) { n.favorite = !allFav; store.update(n) }
                        endSelect()
                    }
                    Button("Export as .md", action: exportSelected)
                    Button("Details") { showDetails = true }
                } label: { SlimLabel(g: .more, title: "More", tint: none ? Mac.muted : Palette.ink) }
                .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize().disabled(none)
            }
        }
        .padding(.horizontal, 8)
        .glass(Capsule())
        .padding(.bottom, 22)
    }
}

private struct SlimLabel: View {
    let g: G
    let title: String
    let tint: Color
    var body: some View {
        VStack(spacing: 1) {
            Glyph(g: g, size: 19, color: tint).padding(.top, 3)
            Text(title).font(.system(size: 11, weight: .medium)).foregroundStyle(tint)
        }
        .frame(minWidth: 58).frame(height: 46).contentShape(Rectangle())
    }
}

private struct SlimAction: View {
    let g: G
    let title: String
    var danger = false
    var disabled = false
    let action: () -> Void

    var body: some View {
        let tint: Color = disabled ? Mac.muted : (danger ? Color(hex: 0xE5534B) : Palette.ink)
        Button(action: action) { SlimLabel(g: g, title: title, tint: tint) }
            .buttonStyle(PressStyle()).disabled(disabled)
    }
}

private struct NewNoteButton: View {
    let action: () -> Void
    @Local private var hover = false

    var body: some View {
        Button(action: action) {
            Glyph(g: .plus, size: 20, color: .white, active: hover)
                .frame(width: 36, height: 36)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.blue))
                .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .onHover { hover = $0 }
        .help("New note")
    }
}

/// Toolbar button that opens a small list of sort orders.
/// Toolbar button that picks how notes are laid out.
private struct ViewButton: View {
    @AppStorage("noteView") private var viewRaw = 1
    @Local private var open = false

    var body: some View {
        Button(action: { open.toggle() }) {
            ToolFace(g: .layout, tint: Palette.ink)
        }
        .buttonStyle(PressStyle())
        .help("View")
        .popover(isPresented: $open, arrowEdge: .bottom) {
            VStack(alignment: .leading, spacing: 2) {
                Text("View").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted).padding(.horizontal, 10).padding(.top, 4)
                HStack(spacing: 6) {
                    ForEach(NoteView.allCases) { v in
                        let on = v.rawValue == viewRaw
                        Button(action: { viewRaw = v.rawValue; open = false }) {
                            VStack(spacing: 5) {
                                Glyph(g: v.glyph, size: 20, color: on ? Palette.blue : Palette.ink)
                                Text(v.label).font(.system(size: 11, weight: .medium)).foregroundStyle(on ? Palette.blue : Palette.ink)
                            }
                            .frame(maxWidth: .infinity).padding(.vertical, 9)
                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(on ? Palette.blue.opacity(0.14) : Color.clear))
                            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(on ? Palette.blue : Mac.inputBorder, lineWidth: 1))
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 6).padding(.bottom, 8)
            }
            .padding(8).frame(width: 340)
        }
    }
}

private struct SortButton: View {
    @Binding var sortRaw: Int
    @Local private var open = false

    var body: some View {
        Button(action: { open.toggle() }) {
            ToolFace(g: .sortLines, tint: Palette.ink)
        }
        .buttonStyle(PressStyle())
        .help("Sort notes")
        .popover(isPresented: $open, arrowEdge: .bottom) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Sort").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted).padding(.horizontal, 10)
                ForEach(SortMode.allCases) { m in
                    Button(action: { sortRaw = m.rawValue; open = false }) {
                        HStack(spacing: 10) {
                            Radio(on: m.rawValue == sortRaw, size: 16)
                            Text(m.label).font(.system(size: 13)).foregroundStyle(Palette.ink)
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 10).frame(height: 30)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(8).frame(width: 260)
        }
    }
}

// MARK: - New notebook

struct NewNotebookSheet: View {
    var title = "New folder"
    var initial = ""
    var button = "Create"
    let done: (String?) -> Void
    @Local private var name = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(title).font(.system(size: 18, weight: .semibold))
            TextField("Folder name", text: $name)
                .textFieldStyle(.plain).font(.system(size: 15))
                .padding(.horizontal, 12).frame(height: 40)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color.primary.opacity(0.06)))
                .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(Mac.inputBorder, lineWidth: 1))
                .onSubmit { create() }
            HStack(spacing: 10) {
                Spacer()
                Button(action: { done(nil) }) {
                    Text("Cancel").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink)
                        .padding(.horizontal, 16).frame(height: 36)
                        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Mac.selected))
                }.buttonStyle(PressStyle())
                Button(action: create) {
                    Text(button).font(.system(size: 14, weight: .semibold)).foregroundStyle(.white)
                        .padding(.horizontal, 16).frame(height: 36)
                        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Palette.blue))
                }.buttonStyle(PressStyle())
            }
        }
        .foregroundStyle(Palette.ink)
        .padding(22).frame(width: 360)
        .background(Mac.screen)
        .onAppear { name = initial }
    }

    private func create() {
        let t = name.trimmingCharacters(in: .whitespacesAndNewlines)
        done(t.isEmpty ? nil : t)
    }
}

// MARK: - Note list (272 pt)

struct NoteListColumn: View {
    @ObservedObject var store: Store
    let section: NavSection
    @Binding var openId: String?
    let open: (String) -> Void
    @AppStorage("sortMode") private var sortRaw = 0
    @Local private var keys = ArrowKeys()

    /// Opens the next or previous unlocked note in the list (the arrow keys, when you are not typing).
    private func step(_ by: Int, _ notes: [Note]) {
        let ids = notes.filter { !store.isLocked($0) }.map { $0.id }
        guard !ids.isEmpty else { return }
        let all = notes.map { $0.id }
        guard let cur = openId, let at = all.firstIndex(of: cur) else { open(ids[0]); return }
        var i = at + by
        while i >= 0 && i < all.count {
            if ids.contains(all[i]) { openId = all[i]; return }
            i += by
        }
    }

    var body: some View {
        let notes = (SortMode(rawValue: sortRaw) ?? .modifiedNew).sorted(visibleNotes(store, section, colorFilter: 0, query: ""))
        let _ = keys.set { step($0, notes) }
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                IconButton(g: .back, help: "Back to all notes") { openId = nil }
                Text(sectionTitle(section, store)).font(.system(size: 18, weight: .semibold)).foregroundStyle(Palette.ink)
                Spacer()
                IconButton(g: .pen, help: "New note") {
                    openId = store.create(notebookId: notebookId(section)).id
                }
            }
            .padding(.leading, 6).padding(.trailing, 8).frame(height: titleRow).padding(.bottom, 6)
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(spacing: 2) {
                        ForEach(notes) { n in
                            ListRow(note: n, locked: store.isLocked(n), selected: n.id == openId) {
                                // Leave the editor so the arrow keys move through the list.
                                NSApp.keyWindow?.makeFirstResponder(nil)
                                open(n.id)
                            }
                            .contextMenu {
                                NoteMenu(store: store, ids: [n.id]) { removed in
                                    if removed.contains(openId ?? "") { openId = nil }
                                }
                            }
                            .id(n.id)
                        }
                    }
                    .padding(.horizontal, 8).padding(.bottom, 12)
                }
                .onChange(of: openId) { id in
                    if let id { withAnimation(.easeOut(duration: 0.15)) { proxy.scrollTo(id, anchor: nil) } }
                }
            }
        }
        .onAppear { keys.start() }
        .onDisappear { keys.stop() }
        .frame(width: 272)
        .frame(maxHeight: .infinity, alignment: .top)
        .flatPanel(.trailing)
    }

    private struct ListRow: View {
        let note: Note
        let locked: Bool
        let selected: Bool
        let action: () -> Void
        @Local private var hover = false

        var body: some View {
            Button(action: action) {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(note.title.isEmpty ? "Untitled" : note.title)
                            .font(.system(size: 14, weight: .semibold)).lineLimit(1)
                        Spacer(minLength: 0)
                        if locked { Glyph(g: .lock, size: 13, color: Mac.muted) }
                        if note.favorite { Glyph(g: .star, size: 13, color: Palette.gold, fill: true) }
                        if noteHasReminder(note.id) { Glyph(g: .bell, size: 13, color: Palette.blue) }
                        if note.label > 0 { Circle().fill(Palette.labels[note.label - 1]).frame(width: 9, height: 9) }
                    }
                    Text(locked ? "\(dateText(note.updatedAt))   Locked" : "\(dateText(note.updatedAt))   \(plainPreview(note.body).replacingOccurrences(of: "\n", with: " "))")
                        .font(.system(size: 12)).foregroundStyle(Mac.muted).lineLimit(1)
                }
                .foregroundStyle(Palette.ink)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 12).padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(selected ? Mac.selected : (hover ? Color.black.opacity(0.04) : Color.clear)))
                .contentShape(Rectangle())
            }
            .buttonStyle(PressStyle())
            .onHover { hover = $0 }
        }
    }
}

// MARK: - Editor: paper plus inspector (248 pt)

struct EditorView: View {
    @ObservedObject var store: Store
    let id: String
    let onClose: () -> Void
    @Local private var pasteKeys = PasteKeys()
    @Local private var title = ""
    @Local private var bodyText = ""
    @Local private var loaded = false
    @Local private var pending: DispatchWorkItem? = nil
    @StateObject private var actions = EditorActions()
    @Local private var showHistory = false
    @Local private var remindDraft: Reminder? = nil
    @Local private var askLock = false
    @Local private var confirmTrash = false

    private var note: Note? { store.note(id) }

    /// The text as this window last read or saved it. It tells typing here apart from a change that synced in.
    @Local private var baseTitle = ""
    @Local private var baseBody = ""

    private func take(_ n: Note) { title = n.title; bodyText = n.body; baseTitle = n.title; baseBody = n.body }

    /// A change from another device shows here at once, unless there is typing here that has not been saved.
    private func refresh() {
        guard loaded, let n = note, n.title != baseTitle || n.body != baseBody else { return }
        if title == baseTitle && bodyText == baseBody { take(n) }
    }

    private func save() {
        guard var n = store.note(id), title != baseTitle || bodyText != baseBody else { return }
        baseTitle = title; baseBody = bodyText
        if n.title != title || n.body != bodyText {
            n.title = title; n.body = bodyText
            store.update(n)
            checkPrivate()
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
        baseTitle = title; baseBody = bodyText
        f(&n)
        store.update(n)
    }

    private func flush() {
        pending?.cancel()
        guard store.note(id) != nil else { return }
        let blank = title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && bodyText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if blank && store.attachments(of: id).isEmpty { store.deleteForever(id) } else { save() }
    }

    private func attachFiles() {
        let p = NSOpenPanel()
        p.allowsMultipleSelection = true
        p.canChooseDirectories = false
        p.message = "Choose pictures or any other files, up to 50 MB each"
        if p.runModal() == .OK { attach(p.urls) }
    }

    /// Adds files and places each one in the text at the cursor.
    private func attach(_ urls: [URL]) {
        guard let u = urls.first else { return }
        Attachments.add(u, noteId: id, store: store) { a in
            if let a { actions.run { insertMedia($0, mediaMark(a.name, a.file, a.isImage)) } }
            else { tell("\u{201C}\(u.lastPathComponent)\u{201D} was not added", "It is a folder, is over 50 MB, or could not be read.") }
            attach(Array(urls.dropFirst()))
        }
    }

    private func exportMarkdown() {
        pending?.cancel(); save()
        if let n = store.note(id) { askAndExport([n], store: store) }
    }

    private func textTool(_ label: String, bold: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.system(size: 17, weight: bold ? .bold : .semibold)).foregroundStyle(Palette.paperInk)
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
    }

    var body: some View {
        if showHistory {
            HistoryView(store: store, id: id) {
                if let nn = note { take(nn) }
                showHistory = false
            }
        } else {
            editorBody
        }
    }

    private func checkPrivate() {
        guard let n = note, !n.locked, looksPrivate(bodyText), Gate.available() else { return }
        if UserDefaults.standard.bool(forKey: "privateAsked." + id) { return }
        askLock = true
    }

    private var editorBody: some View {
        let n = note
        let paper = Palette.editorPaper[(n?.paper ?? 0) % Palette.editorPaper.count]
        let _ = pasteKeys.set({ [weak actions] in actions?.textView?.window }) { attach($0) }
        return HStack(spacing: 0) {
            VStack(spacing: 0) {
                // The bar gives up buttons (into its Aa menu) before it pushes the side columns out of the window.
                ViewThatFits(in: .horizontal) {
                    FormatToolbar(actions: actions, onImage: attachFiles)
                    FormatToolbar(actions: actions, compact: true, onImage: attachFiles)
                    FormatToolbar(actions: actions, compact: true, mini: true, onImage: attachFiles)
                }
                .padding(.leading, 16).padding(.trailing, 50).frame(height: titleRow)
                // Grows downwards, so a long title wraps instead of sliding out of sight.
                TextField("Title", text: $title, axis: .vertical)
                    .lineLimit(1...6)
                    .onChange(of: title) { t in
                        if t.contains(where: \.isNewline) { title = t.split(whereSeparator: \.isNewline).joined(separator: " ") }
                    }
                    .textFieldStyle(.plain)
                    .font(.system(size: 32, weight: .bold))
                    .foregroundStyle(Palette.paperInk)
                    .padding(.horizontal, 44).padding(.top, 14)
                    .onAppear {
                        // A brand new note opens with the cursor in the title.
                        guard (note?.title ?? "").isEmpty, (note?.body ?? "").isEmpty else { return }
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { focusTitleField() }
                    }
                AttachmentRow(store: store, noteId: id, inText: blobsIn(bodyText)).padding(.horizontal, 44).padding(.top, 6)
                MarkdownEditor(text: $bodyText, actions: actions, noteId: id, lookUp: !(n?.locked ?? false), files: store.attachments, onFiles: attach)
                    .padding(.horizontal, 40).padding(.top, 8).padding(.bottom, 18)
            }
            .frame(minWidth: 0, maxWidth: .infinity, maxHeight: .infinity)
            .layoutPriority(-1)   // the paper narrows first; the side columns keep their width
            .background(FoldShape(cut: 44, radius: 0).fill(paper))
            .overlay(alignment: .topTrailing) {
                // Every note has its folded corner; a label colours it.
                let l = n?.label ?? 0
                FlapShape(size: 44).fill(l > 0 ? Palette.labels[l - 1] : Palette.paperInk.opacity(0.14))
                    .frame(width: 44, height: 44)
            }

            inspector(n)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .sheet(item: Binding(get: { remindDraft }, set: { remindDraft = $0 })) { r in
            ReminderEditorSheet(initial: r, isNew: true) { remindDraft = nil }
        }
        .onAppear {
            if !loaded, let nn = note { take(nn); loaded = true }
            pasteKeys.start()
        }
        .onDisappear { pasteKeys.stop(); flush() }
        .alert("Move this note to Trash?", isPresented: $confirmTrash) {
            Button("Delete", role: .destructive) { pending?.cancel(); save(); store.trash(id); onClose() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("You can bring it back from Trash.")
        }
        .onChange(of: title) { schedule() }
        .onChange(of: bodyText) { schedule() }
        .onChange(of: note) { refresh() }
        .background(Button("") { onClose() }.keyboardShortcut(.escape, modifiers: []).opacity(0))
        .overlay {
            if askLock {
                PrivateCheck(
                    lock: { askLock = false; edit { $0.locked = true } },
                    keep: { askLock = false; UserDefaults.standard.set(true, forKey: "privateAsked." + id) }
                )
            }
        }
    }

    private func caption(_ t: String) -> some View {
        Text(t).font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted)
    }

    private func inspector(_ n: Note?) -> some View {
        let fav = n?.favorite ?? false
        return VStack(alignment: .leading, spacing: 18) {
            // Six buttons share the panel's width; Move to Trash stands a little apart from the rest.
            HStack(spacing: 0) {
                IconButton(g: .star, tint: fav ? Palette.gold : Palette.ink, fill: fav, help: fav ? "Remove from favorites" : "Add to favorites", box: 34) { edit { $0.favorite.toggle() } }
                IconButton(g: .lock, tint: (n?.locked ?? false) ? Palette.blue : Palette.ink,
                           help: (n?.locked ?? false) ? "Remove lock" : "Lock note", box: 34) {
                    if n?.locked ?? false {
                        Gate.require("Remove the lock from this note") { edit { $0.locked = false } }
                    } else if Gate.available() {
                        edit { $0.locked = true }
                    }
                }
                IconButton(g: .bell, help: "Remind me about this note", box: 34) {
                    pending?.cancel(); save()
                    var r = Reminder()
                    let first = bodyText.components(separatedBy: "\n").map { plainPreview($0).trimmingCharacters(in: .whitespaces) }.first { !$0.isEmpty } ?? ""
                    r.title = title.isEmpty ? String(first.prefix(60)) : title
                    r.noteId = id
                    remindDraft = r
                }
                IconButton(g: .clock, help: "Version history", box: 34) { pending?.cancel(); save(); showHistory = true }
                IconButton(g: .up, help: "Export as Markdown", box: 34, action: exportMarkdown)
                Spacer(minLength: 0)
                IconButton(g: .trash, tint: Color(hex: 0xE5534B), help: "Move to Trash", box: 34) { confirmTrash = true }
            }
            .padding(.horizontal, -6)   // the icons, not their padding, line up with what is below
            .frame(height: titleRow)
            VStack(alignment: .leading, spacing: 8) {
                caption("Color label")
                HStack(spacing: 0) {
                    ForEach(0..<Palette.labels.count, id: \.self) { i in
                        if i > 0 { Spacer(minLength: 0) }
                        Button(action: { edit { $0.label = $0.label == i + 1 ? 0 : i + 1 } }) {
                            ZStack {
                                if n?.label == i + 1 { Circle().stroke(Palette.ink, lineWidth: 2).frame(width: 29, height: 29) }
                                Circle().fill(Palette.labels[i]).frame(width: 23, height: 23)
                            }
                            .frame(width: 31, height: 32).contentShape(Rectangle())
                        }
                        .buttonStyle(PressStyle())
                        .help(labelNames[i])
                    }
                }
            }
            VStack(alignment: .leading, spacing: 8) {
                caption("Paper")
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 4), spacing: 8) {
                    ForEach(0..<Palette.paper.count, id: \.self) { i in
                        Button(action: { edit { $0.paper = i } }) {
                            RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Palette.editorPaper[i])
                                .frame(maxWidth: .infinity).frame(height: 28)
                                .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .stroke(n?.paper == i ? Palette.blue : Mac.inputBorder, lineWidth: n?.paper == i ? 2 : 1))
                        }
                        .buttonStyle(PressStyle())
                    }
                }
            }
            VStack(alignment: .leading, spacing: 8) {
                caption("Tags")
                TextField("", text: Binding(get: { n?.tags ?? "" }, set: { t in edit { $0.tags = t } }))
                    .textFieldStyle(.plain).foregroundStyle(Palette.ink)
                    .hint("Add tags, separated by commas", when: (n?.tags ?? "").isEmpty)
                    .font(.system(size: 13))
                    .padding(.horizontal, 10).frame(height: 36)
                    .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color.primary.opacity(0.06)))
                    .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(Mac.inputBorder, lineWidth: 1))
            }
            VStack(alignment: .leading, spacing: 8) {
                caption("Folder")
                Menu {
                    Button("No folder") { edit { $0.notebookId = nil } }
                    ForEach(store.notebooks) { nb in Button(nb.name) { edit { $0.notebookId = nb.id } } }
                } label: {
                    HStack(spacing: 10) {
                        Glyph(g: .folder, size: 18, color: store.notebooks.first { $0.id == n?.notebookId }.map(folderColor) ?? Mac.muted)
                        Text(store.notebooks.first { $0.id == n?.notebookId }?.name ?? "No folder")
                            .font(.system(size: 13)).foregroundStyle(Palette.ink).lineLimit(1)
                        Spacer(minLength: 0)
                        Glyph(g: .chevR, size: 11, color: Mac.muted).rotationEffect(.degrees(90))
                    }
                    .padding(.horizontal, 10).frame(height: 36)
                    .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color.primary.opacity(0.06)))
                    .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(Mac.inputBorder, lineWidth: 1))
                }
                // A plain button style: the borderless one drops the box and icon and keeps only the words.
                .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16).padding(.bottom, 16)
        .frame(width: 248, alignment: .leading)
        .frame(maxHeight: .infinity, alignment: .top)
        .clipped()
        .flatPanel(.leading)
    }
}


/// Puts the cursor in the editor's title field (SwiftUI's FocusState needs the full Xcode toolchain).
func focusTitleField() {
    guard let root = NSApp.keyWindow?.contentView else { return }
    func find(_ v: NSView) -> NSTextField? {
        if let t = v as? NSTextField, t.placeholderString == "Title" { return t }
        for s in v.subviews { if let f = find(s) { return f } }
        return nil
    }
    if let f = find(root) { f.window?.makeFirstResponder(f) }
}


private struct PrivateCheck: View {
    let lock: () -> Void
    let keep: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(0.25).onTapGesture { keep() }
            VStack(spacing: 10) {
                ZStack {
                    Circle().fill(Palette.blue.opacity(0.16)).frame(width: 52, height: 52)
                    Glyph(g: .lock, size: 26, color: Palette.blue)
                }
                Text("This looks like a password").font(.system(size: 18, weight: .semibold)).foregroundStyle(Palette.ink)
                Text("Lock the note so it needs Touch ID or your Mac password. Its preview is hidden until you choose.")
                    .font(.system(size: 13)).multilineTextAlignment(.center).foregroundStyle(Mac.muted).fixedSize(horizontal: false, vertical: true)
                Button(action: lock) {
                    Text("Lock this note").font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
                        .frame(maxWidth: .infinity).frame(height: 40)
                        .background(Capsule().fill(Palette.blue))
                }
                .buttonStyle(PressStyle())
                Button(action: keep) {
                    Text("Keep it unlocked").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink)
                        .frame(maxWidth: .infinity).frame(height: 40)
                        .background(Capsule().fill(Color.primary.opacity(0.08)))
                }
                .buttonStyle(PressStyle())
                Text("Checked on this Mac. Nothing is sent anywhere.").font(.system(size: 12)).foregroundStyle(Mac.muted)
            }
            .padding(22)
            .frame(width: 340)
            .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(.regularMaterial))
            .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Mac.inputBorder, lineWidth: 1))
        }
    }
}

/// Version history: what changed in the paper area, the list of versions in a 248 pt column on the right.
struct HistoryView: View {
    @ObservedObject var store: Store
    let id: String
    let onClose: () -> Void
    @Local private var sel = 0
    @Local private var restored = false

    var body: some View {
        let note = store.note(id)
        let versions = store.versions(id)
        let cur: Version? = sel < versions.count ? versions[sel] : nil
        let older: Version? = sel + 1 < versions.count ? versions[sel + 1] : nil
        let d = lineChanges(older: older?.body ?? "", newer: cur?.body ?? "")
        let paper = Palette.paper[(note?.paper ?? 0) % Palette.paper.count]
        return HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 12) {
                Text("\(cur.map { whenText($0.at) } ?? ""): what changed").font(.system(size: 14)).foregroundStyle(Color(hex: 0x42506A))
                Text((note?.title.isEmpty ?? true) ? "Untitled" : (note?.title ?? "")).font(.system(size: 28, weight: .bold)).foregroundStyle(Color(hex: 0x1C2430))
                if !d.removed.isEmpty {
                    Text(d.removed.joined(separator: "\n")).font(.system(size: 16)).foregroundStyle(Color(hex: 0x1C2430))
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 8).padding(.vertical, 3)
                        .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(Color(hex: 0xF6CFC9)))
                }
                if !d.added.isEmpty {
                    Text(d.added.joined(separator: "\n")).font(.system(size: 16)).foregroundStyle(Color(hex: 0x1C2430))
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 8).padding(.vertical, 3)
                        .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(Color(hex: 0xBFE3C9)))
                }
                if d.added.isEmpty && d.removed.isEmpty {
                    Text("No text changed.").font(.system(size: 16)).foregroundStyle(Color(hex: 0x1C2430).opacity(0.6))
                }
                Spacer()
            }
            .padding(.horizontal, 44).padding(.top, titleRow + 8)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(paper)

            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("Version history").font(.system(size: 17, weight: .semibold)).foregroundStyle(Palette.ink)
                    Spacer()
                    IconButton(g: .close, help: "Close version history", box: 34, action: onClose)
                }
                .frame(height: titleRow)
                Text("Kept for 30 days on this Mac").font(.system(size: 12)).foregroundStyle(Mac.muted)
                ScrollView {
                    VStack(spacing: 4) {
                        ForEach(0..<versions.count, id: \.self) { i in
                            let v = versions[i]
                            Button(action: { sel = i; restored = false }) {
                                HStack(spacing: 10) {
                                    Glyph(g: v.device == "mac" ? .laptop : .phone, size: 22, color: Palette.ink)
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(whenText(v.at)).font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink)
                                        Text(v.device == "mac" ? "This Mac" : "Galaxy phone").font(.system(size: 12)).foregroundStyle(Mac.muted)
                                    }
                                    Spacer(minLength: 0)
                                }
                                .padding(.horizontal, 10).frame(height: 52)
                                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(i == sel ? Mac.selected : Color.clear))
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(PressStyle())
                        }
                    }
                }
                Group {
                    if restored {
                        Text("Restored. The newer copy is still here.").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.ink)
                    } else if sel == 0 || cur == nil {
                        Text("This is the current version").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.ink)
                    } else if let c = cur {
                        Button(action: { store.restoreVersion(id, c); sel = 0; restored = true }) {
                            Text("Restore this version").font(.system(size: 14, weight: .bold)).foregroundStyle(Color(hex: 0x1C2430))
                                .frame(maxWidth: .infinity).frame(height: 40)
                                .background(Capsule().fill(Color(hex: 0xFFD95E)))
                        }
                        .buttonStyle(PressStyle())
                    }
                }
                .frame(maxWidth: .infinity).frame(height: 44)
            }
            .padding(.horizontal, 16).padding(.bottom, 16)
            .frame(width: 248)
            .frame(maxHeight: .infinity, alignment: .top)
            .flatPanel(.leading)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Button("") { onClose() }.keyboardShortcut(.escape, modifiers: []).opacity(0))
    }
}


// MARK: - Search inside pictures and PDFs

struct FileHit: Identifiable {
    var id: String
    var attachment: Attachment
    var noteTitle: String
    var snippet: String
    var page: Int
}

func fileHits(_ store: Store, _ query: String) -> [FileHit] {
    let q = query.trimmingCharacters(in: .whitespaces)
    if q.isEmpty { return [] }
    var out: [FileHit] = []
    for a in store.attachments {
        guard let n = store.note(a.noteId), n.trashedAt == nil, !store.isLocked(n) else { continue }
        let pages = a.ocr.components(separatedBy: "\u{0C}")
        var page = 0
        var snippet = ""
        for (i, t) in pages.enumerated() {
            if let r = t.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) {
                let s = t.index(r.lowerBound, offsetBy: -30, limitedBy: t.startIndex) ?? t.startIndex
                let e = t.index(r.upperBound, offsetBy: 40, limitedBy: t.endIndex) ?? t.endIndex
                snippet = t[s..<e].replacingOccurrences(of: "\n", with: " "); page = i + 1; break
            }
        }
        if snippet.isEmpty && !a.name.localizedCaseInsensitiveContains(q) { continue }
        out.append(FileHit(id: a.id, attachment: a, noteTitle: n.title.isEmpty ? "Untitled" : n.title, snippet: snippet, page: page))
    }
    return out
}

func fileHitCount(_ store: Store, _ query: String) -> Int { fileHits(store, query).count }

struct FileHits: View {
    @ObservedObject var store: Store
    let query: String
    let open: (String) -> Void

    var body: some View {
        let hits = fileHits(store, query)
        if !hits.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                Text("In pictures and files").font(.system(size: 13, weight: .semibold)).foregroundStyle(Mac.muted)
                ForEach(hits) { h in
                    Button(action: { open(h.attachment.noteId) }) {
                        HStack(spacing: 12) {
                            if let img = NSImage(contentsOf: Attachments.thumbURL(h.attachment)) {
                                Image(nsImage: img).resizable().scaledToFill().frame(width: 54, height: 54)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            VStack(alignment: .leading, spacing: 3) {
                                Text(h.attachment.isPdf ? (h.page > 0 ? "PDF, page \(h.page)" : "PDF") : "\(h.attachment.isImage ? "Image" : h.attachment.ext.uppercased()) in \(h.noteTitle)")
                                    .font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.ink)
                                if !h.snippet.isEmpty {
                                    Text((h.attachment.isPdf ? "" : "Text in the picture: ") + h.snippet)
                                        .font(.system(size: 13)).foregroundStyle(Mac.muted).lineLimit(2)
                                }
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(10)
                        .glass(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(PressStyle())
                }
            }
        }
    }
}


/// Listens for the up and down arrow keys while nothing is being typed, and passes +1 / -1 on.
final class ArrowKeys {
    var handler: (Int) -> Void = { _ in }
    private var monitor: Any?

    func set(_ h: @escaping (Int) -> Void) { handler = h }

    func start() {
        guard monitor == nil else { return }
        monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { [weak self] e in
            guard let self, e.modifierFlags.intersection([.command, .option, .control, .shift]).isEmpty else { return e }
            if NSApp.keyWindow?.firstResponder is NSText { return e }
            switch e.keyCode {
            case 125: self.handler(1); return nil
            case 126: self.handler(-1); return nil
            default: return e
            }
        }
    }

    func stop() {
        if let m = monitor { NSEvent.removeMonitor(m) }
        monitor = nil
    }

    deinit { stop() }
}


/// The face of one button in the toolbar group: an icon on a quiet hover highlight.
private struct ToolFace: View {
    let g: G
    let tint: Color
    @Local private var hover = false
    var body: some View {
        Glyph(g: g, size: 18, color: tint, active: hover)
            .frame(width: 38, height: 36)
            .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(hover ? Mac.hover : Color.clear).padding(3))
            .contentShape(Rectangle())
            .onHover { hover = $0 }
    }
}

private struct ToolSegment: View {
    let g: G
    let tint: Color
    let help: String
    let action: () -> Void
    var body: some View {
        Button(action: action) { ToolFace(g: g, tint: tint) }
            .buttonStyle(PressStyle())
            .help(help)
    }
}


/// What follows the pointer while notes are dragged: up to three fanned sheets in their paper colours,
/// with a count badge when more than one note travels.
struct DragStack: View {
    let papers: [Int]

    private func sheet(_ i: Int, _ p: Int, of n: Int) -> some View {
        let fill: Color = Palette.paper[p % Palette.paper.count]
        let tilt: Double = Double(i) * 5 - (n > 1 ? 2 : 0)
        let dx: CGFloat = CGFloat(i) * 4
        let dy: CGFloat = CGFloat(i) * -3
        return RoundedRectangle(cornerRadius: 12, style: .continuous)
            .fill(fill)
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).stroke(Color.black.opacity(0.08), lineWidth: 1))
            .frame(width: 70, height: 88)
            .rotationEffect(.degrees(tilt))
            .offset(x: dx, y: dy)
            .shadow(color: Color.black.opacity(0.18), radius: 6, y: 3)
    }

    var body: some View {
        let shown: [Int] = Array(papers.prefix(3))
        let order: [Int] = Array((0..<shown.count).reversed())
        return ZStack {
            ForEach(order, id: \.self) { i in sheet(i, shown[i], of: shown.count) }
            if papers.count > 1 {
                Text("\(papers.count)")
                    .font(.system(size: 12, weight: .bold)).foregroundStyle(.white)
                    .padding(.horizontal, 7).frame(minWidth: 22, minHeight: 22)
                    .background(Capsule().fill(Palette.blue))
                    .offset(x: 38, y: -46)
            }
        }
        .frame(width: 110, height: 120)
    }
}

import SwiftUI

// Search across everything, as on the phone: notes (titles, tags, text of unlocked notes), words found in pictures
// and PDFs, and reminders. Results are split into tabs and the matching words are highlighted.

enum SearchTab: Int, CaseIterable, Identifiable {
    case all, notes, images, pdfs, reminders
    var id: Int { rawValue }
    var title: String { ["All", "Notes", "Images", "PDFs", "Reminders"][rawValue] }
}

/// The text with every occurrence of `query` marked.
func highlighted(_ text: String, _ query: String) -> AttributedString {
    var out = AttributedString(text)
    let q = query.trimmingCharacters(in: .whitespaces)
    guard !q.isEmpty else { return out }
    var start = text.startIndex
    while let r = text.range(of: q, options: [.caseInsensitive, .diacriticInsensitive], range: start..<text.endIndex) {
        if let lo = AttributedString.Index(r.lowerBound, within: out), let hi = AttributedString.Index(r.upperBound, within: out) {
            var mark = AttributeContainer()
            mark.swiftUI.backgroundColor = Palette.blue.opacity(0.22)
            mark.swiftUI.foregroundColor = Palette.ink
            out[lo..<hi].mergeAttributes(mark)
        }
        start = r.upperBound
    }
    return out
}

/// A short piece of `text` around the first match.
func snippetAround(_ text: String, _ query: String, before: Int = 40, after: Int = 90) -> String {
    let flat = text.replacingOccurrences(of: "\n", with: " ").replacingOccurrences(of: "\u{0C}", with: " ")
    guard let r = flat.range(of: query, options: [.caseInsensitive, .diacriticInsensitive]) else { return String(flat.prefix(after + before)) }
    let s = flat.index(r.lowerBound, offsetBy: -before, limitedBy: flat.startIndex) ?? flat.startIndex
    let e = flat.index(r.upperBound, offsetBy: after, limitedBy: flat.endIndex) ?? flat.endIndex
    return (s > flat.startIndex ? "…" : "") + flat[s..<e].trimmingCharacters(in: .whitespaces) + (e < flat.endIndex ? "…" : "")
}

struct SearchResults: View {
    @ObservedObject var store: Store
    @ObservedObject private var reminders = ReminderStore.shared
    let query: String
    let open: (String) -> Void
    let openReminders: () -> Void
    @Local private var tab: SearchTab = .all

    var body: some View {
        let q = query.trimmingCharacters(in: .whitespaces)
        let notes = store.notes.filter { n in
            n.trashedAt == nil && (n.title.localizedCaseInsensitiveContains(q) || n.tags.localizedCaseInsensitiveContains(q)
                || (!store.isLocked(n) && n.body.localizedCaseInsensitiveContains(q)))
        }.sorted { $0.updatedAt > $1.updatedAt }
        let files = fileHits(store, q)
        let images = files.filter { !$0.attachment.isPdf }
        let pdfs = files.filter { $0.attachment.isPdf }
        let rems = reminders.live.filter { $0.title.localizedCaseInsensitiveContains(q) || $0.details.localizedCaseInsensitiveContains(q) }
        let counts: [SearchTab: Int] = [.all: notes.count + files.count + rems.count, .notes: notes.count, .images: images.count, .pdfs: pdfs.count, .reminders: rems.count]

        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 6) {
                ForEach(SearchTab.allCases) { t in
                    Button(action: { withAnimation(.easeOut(duration: 0.15)) { tab = t } }) {
                        HStack(spacing: 6) {
                            Text(t.title).font(.system(size: 13, weight: .semibold))
                            Text("\(counts[t] ?? 0)").font(.system(size: 11.5, weight: .semibold)).opacity(0.75)
                                .padding(.horizontal, 6).frame(height: 18)
                                .background(Capsule().fill(tab == t ? Color.white.opacity(0.22) : Mac.hover))
                        }
                        .foregroundStyle(tab == t ? Color.white : Palette.ink)
                        .padding(.horizontal, 12).frame(height: 32)
                        .background(Capsule().fill(tab == t ? Palette.blue : Mac.hover))
                        .contentShape(Capsule())
                    }
                    .buttonStyle(PressStyle())
                }
            }
            let total = counts[tab] ?? 0
            Text("\(total) \(total == 1 ? "result" : "results") for “\(q)”").font(.system(size: 13)).foregroundStyle(Mac.muted)

            if total == 0 {
                VStack(spacing: 8) {
                    Glyph(g: .search, size: 34, color: Mac.muted)
                    Text("Nothing found").font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.ink)
                    Text("Try fewer or different words. Locked notes are searched by title only.")
                        .font(.system(size: 13)).foregroundStyle(Mac.muted)
                }
                .frame(maxWidth: .infinity).padding(.top, 50)
            }
            if tab == .all || tab == .notes { ForEach(notes) { n in NoteHit(store: store, note: n, query: q) { open(n.id) } } }
            if tab == .all || tab == .images { ForEach(images) { h in FileHitRow(hit: h, query: q) { open(h.attachment.noteId) } } }
            if tab == .all || tab == .pdfs { ForEach(pdfs) { h in FileHitRow(hit: h, query: q) { open(h.attachment.noteId) } } }
            if tab == .all || tab == .reminders { ForEach(rems) { r in ReminderHit(r: r, query: q, open: openReminders) } }
        }
    }
}

private struct HitCard<Content: View>: View {
    let action: () -> Void
    @ViewBuilder let content: () -> Content
    @Local private var hover = false
    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) { content(); Spacer(minLength: 0) }
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(hover ? Mac.hover.opacity(1.8) : Mac.hover))
                .contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
        .onHover { hover = $0 }
    }
}

private struct NoteHit: View {
    @ObservedObject var store: Store
    let note: Note
    let query: String
    let action: () -> Void
    var body: some View {
        let locked = store.isLocked(note)
        let folder = store.notebooks.first { $0.id == note.notebookId }?.name
        HitCard(action: action) {
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: 10, style: .continuous).fill(locked ? dyn(0xD9DEE7, 0x272D37) : Palette.paper[note.paper % Palette.paper.count])
                if locked { Glyph(g: .lock, size: 20, color: dyn(0x1C2430, 0xB9C1CE)).frame(maxWidth: .infinity, maxHeight: .infinity) }
                else { Text(plainPreview(note.body)).font(.system(size: 7.5)).foregroundStyle(Palette.cardText).padding(7).lineLimit(6) }
            }
            .frame(width: 58, height: 58).clipped()
            VStack(alignment: .leading, spacing: 3) {
                Text(highlighted(note.title.isEmpty ? "Untitled" : note.title, query)).font(.system(size: 14.5, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1)
                if !locked && note.body.localizedCaseInsensitiveContains(query) {
                    Text(highlighted(snippetAround(plainPreview(note.body), query), query)).font(.system(size: 13)).foregroundStyle(Mac.muted).lineLimit(2)
                } else if note.tags.localizedCaseInsensitiveContains(query) {
                    Text(highlighted("Tags: " + note.tags, query)).font(.system(size: 13)).foregroundStyle(Mac.muted).lineLimit(1)
                }
                Text([folder.map { "In \($0)" } ?? "Note", dateText(note.updatedAt)].joined(separator: " · "))
                    .font(.system(size: 12)).foregroundStyle(Mac.muted)
            }
        }
    }
}

private struct FileHitRow: View {
    let hit: FileHit
    let query: String
    let action: () -> Void
    var body: some View {
        HitCard(action: action) {
            Group {
                if let img = NSImage(contentsOf: Attachments.thumbURL(hit.attachment)) {
                    Image(nsImage: img).resizable().scaledToFill()
                } else {
                    Glyph(g: hit.attachment.isImage ? .image : .note, size: 22, color: Mac.muted)
                }
            }
            .frame(width: 58, height: 58).background(Mac.hover).clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(highlighted((hit.attachment.name as NSString).deletingPathExtension, query)).font(.system(size: 14.5, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1)
                if !hit.snippet.isEmpty {
                    Text(highlighted((hit.attachment.isPdf ? "" : "Text in the picture: ") + snippetAround(hit.snippet, query, before: 30, after: 60), query))
                        .font(.system(size: 13)).foregroundStyle(Mac.muted).lineLimit(2)
                }
                Text(hit.attachment.isPdf ? (hit.page > 0 ? "PDF, page \(hit.page) · in \(hit.noteTitle)" : "PDF · in \(hit.noteTitle)") : "\(hit.attachment.isImage ? "Image" : hit.attachment.ext.uppercased()) · in \(hit.noteTitle)")
                    .font(.system(size: 12)).foregroundStyle(Mac.muted)
            }
        }
    }
}

private struct ReminderHit: View {
    let r: Reminder
    let query: String
    let open: () -> Void
    var body: some View {
        HitCard(action: open) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous).fill(r.category.color.opacity(0.18))
                Glyph(g: .bell, size: 22, color: r.category.color)
            }
            .frame(width: 58, height: 58)
            VStack(alignment: .leading, spacing: 3) {
                Text(highlighted(r.title.isEmpty ? "Reminder" : r.title, query)).font(.system(size: 14.5, weight: .semibold)).foregroundStyle(Palette.ink).lineLimit(1)
                if !r.details.isEmpty { Text(highlighted(snippetAround(r.details, query), query)).font(.system(size: 13)).foregroundStyle(Mac.muted).lineLimit(1) }
                Text("Reminder · " + whenText(r.next() ?? r.anchor, allDay: r.allDay) + (r.completed() ? " · completed" : ""))
                    .font(.system(size: 12)).foregroundStyle(Mac.muted)
            }
        }
    }
}

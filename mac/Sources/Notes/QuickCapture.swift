import SwiftUI
import AppKit
import Carbon.HIToolbox
import UniformTypeIdentifiers

/// The quick note window. It opens over any app with Control+Option+N, and the note stands alone in Quick notes.
enum QuickCapture {
    private static var panel: NSPanel?
    private static var hotKey: EventHotKeyRef?

    static func installHotkey() {
        var spec = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
        InstallEventHandler(GetApplicationEventTarget(), { _, _, _ in
            DispatchQueue.main.async { QuickCapture.show() }
            return noErr
        }, 1, &spec, nil, nil)
        let id = EventHotKeyID(signature: OSType(0x4E4F5445), id: 1)
        RegisterEventHotKey(UInt32(kVK_ANSI_N), UInt32(controlKey | optionKey), id, GetApplicationEventTarget(), 0, &hotKey)
    }

    static func show() {
        if let p = panel {
            p.makeKeyAndOrderFront(nil)
            NSApp.activate(ignoringOtherApps: true)
            return
        }
        let p = QuickPanel(contentRect: NSRect(x: 0, y: 0, width: 560, height: 380),
                           styleMask: [.titled, .fullSizeContentView, .nonactivatingPanel], backing: .buffered, defer: false)
        p.titleVisibility = .hidden
        p.titlebarAppearsTransparent = true
        p.isFloatingPanel = true
        p.level = .floating
        p.isMovableByWindowBackground = true
        p.backgroundColor = .clear
        p.hasShadow = true
        p.isReleasedWhenClosed = false
        p.standardWindowButton(.closeButton)?.isHidden = true
        p.standardWindowButton(.miniaturizeButton)?.isHidden = true
        p.standardWindowButton(.zoomButton)?.isHidden = true
        p.contentView = NSHostingView(rootView: QuickCaptureView(close: { dismiss() }))
        p.center()
        panel = p
        NSApp.activate(ignoringOtherApps: true)
        p.makeKeyAndOrderFront(nil)
    }

    static func dismiss() {
        panel?.orderOut(nil)
        panel = nil
    }
}

private final class QuickPanel: NSPanel {
    override var canBecomeKey: Bool { true }
    override func cancelOperation(_ sender: Any?) { QuickCapture.dismiss() }
}

struct QuickCaptureView: View {
    var close: () -> Void
    @Local private var title = ""
    @Local private var text = ""
    @Local private var paper = Int.random(in: 0..<Palette.paper.count)
    @Local private var locked = false
    @Local private var tags = ""
    @Local private var tagsOpen = false
    @Local private var files: [URL] = []
    @Local private var saved = false
    @StateObject private var actions = EditorActions()

    private func tool(_ label: String, bold: Bool = false, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.system(size: 16, weight: bold ? .bold : .semibold)).foregroundStyle(Palette.paperInk)
                .frame(width: 36, height: 36).contentShape(Rectangle())
        }
        .buttonStyle(PressStyle())
    }

    private func save() {
        let empty = title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && files.isEmpty
        if empty { close(); return }
        let store = Store.shared
        var n = store.create(notebookId: nil, quick: true)
        n.title = title.trimmingCharacters(in: .whitespaces)
        n.body = text
        n.paper = paper
        n.locked = locked
        n.tags = tags.trimmingCharacters(in: .whitespaces)
        store.update(n)
        for f in files { Attachments.add(f, noteId: n.id, store: store) }
        saved = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { close() }
    }

    private func attach(_ types: [String]) {
        let p = NSOpenPanel()
        p.allowedContentTypes = types.compactMap { UTType(filenameExtension: $0) }
        p.allowsMultipleSelection = true
        if p.runModal() == .OK { files += p.urls }
    }

    var body: some View {
        ZStack {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    IconButton(g: .close, tint: Palette.paperInk, help: "Close", action: close)
                    Spacer()
                    Text("Quick note").font(.system(size: 15, weight: .semibold)).foregroundStyle(Palette.paperInk)
                    Spacer()
                    Button(action: save) {
                        Text("Save").font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
                            .padding(.horizontal, 18).frame(height: 34)
                            .background(Capsule().fill(Palette.blue))
                    }
                    .buttonStyle(PressStyle()).keyboardShortcut(.return, modifiers: .command)
                }
                TextField("Title (optional)", text: $title)
                    .textFieldStyle(.plain).font(.system(size: 22, weight: .semibold)).foregroundStyle(Palette.paperInk)
                    .padding(.top, 12).padding(.horizontal, 6)
                ZStack(alignment: .topLeading) {
                    if text.isEmpty {
                        Text("Write something").font(.system(size: 16)).foregroundStyle(Palette.paperInk.opacity(0.4)).padding(.top, 8).padding(.leading, 10)
                    }
                    // The same Markdown editor as full notes: live formatting, ruled lines, tappable checkboxes.
                    MarkdownEditor(text: $text, actions: actions)
                }
                .frame(maxHeight: .infinity).padding(.horizontal, 2)
                .environment(\.colorScheme, .light)
                if tagsOpen {
                    TextField("Tags, separated by commas", text: $tags)
                        .textFieldStyle(.plain).font(.system(size: 14)).foregroundStyle(Palette.paperInk)
                        .padding(.horizontal, 10).frame(height: 34)
                        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color.black.opacity(0.07)))
                        .padding(.bottom, 6)
                }
                if !files.isEmpty {
                    Text("\(files.count) \(files.count == 1 ? "file" : "files") will be attached")
                        .font(.system(size: 12)).foregroundStyle(Palette.cardText).padding(.bottom, 6)
                }
                HStack(spacing: 2) {
                    IconButton(g: .check, tint: Palette.paperInk, help: "Checklist") { actions.prefix("- [ ] ") }
                    IconButton(g: .list, tint: Palette.paperInk, help: "List") { actions.prefix("- ") }
                    tool("H") { actions.prefix("# ") }
                    tool("B", bold: true) { actions.wrap("**") }
                    IconButton(g: .code, tint: Palette.paperInk, help: "Code") { actions.code() }
                    IconButton(g: .undo, tint: Palette.paperInk, help: "Undo") { actions.undo() }
                    IconButton(g: .redo, tint: Palette.paperInk, help: "Redo") { actions.redo() }
                    Spacer()
                }
                .padding(.bottom, 2)
                HStack(spacing: 6) {
                    IconButton(g: .image, tint: Palette.paperInk, help: "Add a picture") { attach(["png", "jpg", "jpeg", "heic", "webp"]) }
                    IconButton(g: .clip, tint: Palette.paperInk, help: "Add a PDF") { attach(["pdf"]) }
                    IconButton(g: .tag, tint: tagsOpen || !tags.isEmpty ? Palette.blue : Palette.paperInk, help: "Tags") { tagsOpen.toggle() }
                    IconButton(g: .lock, tint: locked ? Palette.blue : Palette.paperInk, help: "Lock note") {
                        if Gate.available() { locked.toggle() }
                    }
                    Spacer()
                    Text("Saves to Quick notes").font(.system(size: 12)).foregroundStyle(Palette.cardText)
                    Button(action: { paper = (paper + 1) % Palette.paper.count }) {
                        Circle().fill(Palette.paper[(paper + 1) % Palette.paper.count]).frame(width: 24, height: 24)
                            .overlay(Circle().stroke(Palette.paperInk.opacity(0.5), lineWidth: 2))
                    }
                    .buttonStyle(PressStyle()).help("Change the paper")
                }
            }
            .padding(16)
            .opacity(saved ? 0 : 1)
            if saved {
                Text("Saved to Quick notes").font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.paperInk)
                    .padding(.horizontal, 24).padding(.vertical, 14)
                    .background(Capsule().fill(Color.white.opacity(0.7)))
            }
        }
        .frame(width: 600, height: 440)
        .background(RoundedRectangle(cornerRadius: 28, style: .continuous).fill(Palette.paper[paper]))
        .overlay(RoundedRectangle(cornerRadius: 28, style: .continuous).stroke(Color.white.opacity(0.8), lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .animation(.easeOut(duration: 0.2), value: saved)
    }
}

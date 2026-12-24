import SwiftUI
import AppKit

/// `Notes --render-editor <path>` draws the editor with a sample note into <path>-light.png and <path>-dark.png
/// and quits. Used by the build checks to look at the editor without opening a window.
enum EditorSnapshot {
    static let sample = """
    # Weekend plan
    Pick up **groceries** and call *Mum* before noon. ==Don't forget== the `receipts`.
    ## Shopping
    - [x] Milk
    - [ ] Bread, and a long item that wraps onto a second line to check that the text hangs beside its box
      - [ ] Brown rice
    - Eggs
      - Free range
    1. Book the car
    2. Fill the tank
    > Little by little, one travels far.
    ```kotlin
    fun main() = println("hi")
    ```
    ---
    Back to <u>normal</u> text with ~~old~~ new ideas and a [link](https://example.com).
    https://www.example.com/share/r/abc123/
    ***Both***, __bold__ and _italic_, see www.example.org/a_b_c
    #### Small heading
    > > Nested quote
    | Item | Qty | Price |
    |---|:-:|--:|
    | Rice | 2 | 9,500 |
    | **Palm oil** | 1 | 4,200 |

    After the table
    """

    static func render(to path: String) {
        let app = NSApplication.shared
        app.setActivationPolicy(.prohibited)
        for (name, look) in [("light", NSAppearance.Name.aqua), ("dark", NSAppearance.Name.darkAqua)] {
            let actions = EditorActions()
            let host = NSHostingView(rootView: SnapshotView(actions: actions, text: sample))
            host.frame = NSRect(x: 0, y: 0, width: 760, height: 1240)
            let win = NSWindow(contentRect: host.frame, styleMask: [.borderless], backing: .buffered, defer: false)
            win.appearance = NSAppearance(named: look)
            win.contentView = host
            for _ in 0..<3 {
                host.layoutSubtreeIfNeeded()
                RunLoop.current.run(until: Date().addingTimeInterval(0.3))
            }
            guard let rep = host.bitmapImageRepForCachingDisplay(in: host.bounds) else { continue }
            host.cacheDisplay(in: host.bounds, to: rep)
            try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: path + "-" + name + ".png"))
        }
    }
}

private struct SnapshotView: View {
    @ObservedObject var actions: EditorActions
    let text: String
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            FormatToolbar(actions: actions, onImage: {}).padding(.horizontal, 22).padding(.top, 16)
            LinkCards(text: text, lookUp: false).padding(.horizontal, 44).padding(.top, 8)
            MarkdownEditor(text: .constant(text), actions: actions).padding(.horizontal, 40).padding(.top, 8)
        }
        .frame(width: 760, height: 1240)
        .background(Palette.editorPaper[1])
    }
}

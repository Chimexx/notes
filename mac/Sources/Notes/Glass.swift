import SwiftUI
import AppKit

extension View {
    /// Liquid Glass on macOS 26+, a frosted material on older systems.
    @ViewBuilder
    func glass<S: Shape>(_ shape: S, tint: Color? = nil) -> some View {
        if #available(macOS 26.0, *) {
            if let tint {
                self.glassEffect(.regular.tint(tint), in: shape)
            } else {
                self.glassEffect(.regular, in: shape)
            }
        } else {
            self.background(shape.fill(.ultraThinMaterial))
                .overlay(shape.stroke(Color.white.opacity(0.5), lineWidth: 1))
        }
    }
}

/// Lets the desktop behind the window bleed through (no hard-coded colours).
struct AppBackground: View {
    var body: some View { Vibrancy().ignoresSafeArea() }
}

private struct Vibrancy: NSViewRepresentable {
    func makeNSView(context: Context) -> NSVisualEffectView {
        let v = NSVisualEffectView()
        v.material = .underWindowBackground
        v.blendingMode = .behindWindow
        v.state = .active
        return v
    }
    func updateNSView(_ v: NSVisualEffectView, context: Context) {}
}

extension View {
    /// A floating Liquid Glass panel (sidebar, rail, note list, inspector).
    func panel() -> some View { glass(RoundedRectangle(cornerRadius: 22, style: .continuous)) }
}

extension View {
    /// A full-height, square-cornered translucent column with a hairline on one side (the design's four sections).
    func flatPanel(_ edge: Edge) -> some View {
        background(.regularMaterial)
            .overlay(alignment: edge == .trailing ? .trailing : .leading) {
                Rectangle().fill(Mac.border).frame(width: 1)
            }
    }
}

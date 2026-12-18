import SwiftUI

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

/// Soft colored backdrop so the glass panels have something to refract.
struct AppBackground: View {
    var body: some View {
        ZStack {
            LinearGradient(colors: [dyn(0xE6EFFB, 0x10151D), dyn(0xF6F7FA, 0x1A1F27)], startPoint: .topLeading, endPoint: .bottomTrailing)
            Circle().fill(Palette.blue.opacity(0.26)).frame(width: 460, height: 460).blur(radius: 90).offset(x: -420, y: -250)
            Circle().fill(Color(hex: 0xFFD95E).opacity(0.25)).frame(width: 380, height: 380).blur(radius: 90).offset(x: 440, y: 320)
            Circle().fill(Color(hex: 0x8352C6).opacity(0.10)).frame(width: 340, height: 340).blur(radius: 90).offset(x: 360, y: -300)
        }
        .ignoresSafeArea()
    }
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

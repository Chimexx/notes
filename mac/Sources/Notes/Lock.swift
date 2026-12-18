import Foundation
import LocalAuthentication

/// Locked notes ask for Touch ID, or the Mac login password, before they open.
enum Gate {
    static func available() -> Bool {
        LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
    }

    static func require(_ reason: String, _ ok: @escaping () -> Void) {
        let ctx = LAContext()
        ctx.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason) { success, _ in
            if success { DispatchQueue.main.async(execute: ok) }
        }
    }
}

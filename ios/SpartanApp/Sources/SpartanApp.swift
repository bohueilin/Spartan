import SpartanUI
import SwiftUI

/// The app itself. Its screens are SpartanUI and its rules SpartanKit, so both can be checked on a Mac
/// without Xcode.
@main
struct SpartanApp: App {
    var body: some Scene {
        WindowGroup { SpartanRoot(model: AppModel()) }
    }
}

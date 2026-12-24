import SwiftUI

@main
struct LocalForgeIOSApp: App {
    @StateObject private var core = LocalForgeCore()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(core)
                .preferredColorScheme(.dark)
        }
    }
}

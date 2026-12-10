import SwiftUI

@main
struct LakshadweepShipProgramApp: App {
    @StateObject private var store = ProgramStore()
    @State private var incomingPdfURL: URL?

    var body: some Scene {
        WindowGroup {
            ContentView(incomingPdfURL: $incomingPdfURL)
                .environmentObject(store)
                .onOpenURL { url in
                    if url.pathExtension.lowercased() == "pdf" {
                        incomingPdfURL = url
                    }
                }
        }
    }
}

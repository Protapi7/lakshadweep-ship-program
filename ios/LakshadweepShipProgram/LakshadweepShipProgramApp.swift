import SwiftUI
import BackgroundTasks

@main
struct LakshadweepShipProgramApp: App {
    @StateObject private var store = ProgramStore()
    @State private var incomingPdfURL: URL?
    @Environment(\.scenePhase) private var scenePhase

    init() {
        BGTaskScheduler.shared.register(
            forTaskWithIdentifier: NotificationManager.refreshTaskId,
            using: nil
        ) { task in
            if let refresh = task as? BGAppRefreshTask {
                NotificationManager.shared.handleBackgroundRefresh(refresh)
            } else {
                task.setTaskCompleted(success: false)
            }
        }
    }

    var body: some Scene {
        WindowGroup {
            ContentView(incomingPdfURL: $incomingPdfURL)
                .environmentObject(store)
                .onChange(of: scenePhase) { phase in
                    if phase == .active {
                        Task { await NotificationManager.shared.refresh() }
                    } else if phase == .background && NotificationManager.shared.enabled {
                        NotificationManager.shared.scheduleBackgroundRefresh()
                    }
                }
                .onOpenURL { url in
                    if url.pathExtension.lowercased() == "pdf" {
                        incomingPdfURL = url
                    }
                }
        }
    }
}

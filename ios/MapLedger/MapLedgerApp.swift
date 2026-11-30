import SwiftData
import SwiftUI

@main
struct MapLedgerApp: App {
    @UIApplicationDelegateAdaptor(QuickActionAppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            RootMapView()
                .environment(QuickActionRouter.shared)
                .onOpenURL { url in
                    QuickActionRouter.shared.handle(url: url)
                }
        }
        .modelContainer(for: [ExpenseItem.self, PlaceCategoryOverride.self, CustomPlace.self])
    }
}

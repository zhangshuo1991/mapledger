import SwiftData
import SwiftUI

/// Current on-disk schema. Future model changes must add `MapLedgerSchemaV2`
/// (etc.) and a `MigrationStage` instead of editing these models in place.
enum MapLedgerSchemaV1: VersionedSchema {
    static var versionIdentifier: Schema.Version { Schema.Version(1, 0, 0) }
    static var models: [any PersistentModel.Type] {
        [ExpenseItem.self, PlaceCategoryOverride.self, CustomPlace.self]
    }
}

enum MapLedgerMigrationPlan: SchemaMigrationPlan {
    static var schemas: [any VersionedSchema.Type] { [MapLedgerSchemaV1.self] }
    static var stages: [MigrationStage] { [] }
}

@main
struct MapLedgerApp: App {
    @UIApplicationDelegateAdaptor(QuickActionAppDelegate.self) private var appDelegate

    private let container: ModelContainer = {
        let schema = Schema(versionedSchema: MapLedgerSchemaV1.self)
        do {
            return try ModelContainer(for: schema, migrationPlan: MapLedgerMigrationPlan.self)
        } catch {
            fatalError("SwiftData store could not be opened: \(error)")
        }
    }()

    var body: some Scene {
        WindowGroup {
            RootMapView()
                .environment(QuickActionRouter.shared)
                .onOpenURL { url in
                    QuickActionRouter.shared.handle(url: url)
                }
        }
        .modelContainer(container)
    }
}

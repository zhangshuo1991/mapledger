import Foundation
import Observation
import UIKit

enum QuickActionType: String, Sendable {
    case quickPin = "com.mapledger.quick_pin"
    case quickOnline = "com.mapledger.quick_online"
}

@MainActor
@Observable
final class QuickActionRouter {
    static let shared = QuickActionRouter()

    var pendingAction: QuickActionType?

    @discardableResult
    func handle(shortcutItem: UIApplicationShortcutItem) -> Bool {
        guard let action = QuickActionType(rawValue: shortcutItem.type) else { return false }
        pendingAction = action
        return true
    }

    func handle(url: URL) {
        let host = (url.host() ?? "").lowercased()
        let path = url.path().lowercased()
        if host == "quick-pin" || path.contains("quick-pin") {
            pendingAction = .quickPin
        } else if host == "quick-online" || path.contains("quick-online") {
            pendingAction = .quickOnline
        }
    }

    func consume() -> QuickActionType? {
        defer { pendingAction = nil }
        return pendingAction
    }
}

final class QuickActionAppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        application.shortcutItems = [
            UIApplicationShortcutItem(
                type: QuickActionType.quickPin.rawValue,
                localizedTitle: "当前位置记一笔",
                localizedSubtitle: "打卡身边地点并记录金额",
                icon: UIApplicationShortcutIcon(systemImageName: "mappin.and.ellipse")
            ),
            UIApplicationShortcutItem(
                type: QuickActionType.quickOnline.rawValue,
                localizedTitle: "线上记一笔",
                localizedSubtitle: "淘宝、京东、外卖或网购",
                icon: UIApplicationShortcutIcon(systemImageName: "bag.fill")
            ),
        ]
        if let item = launchOptions?[.shortcutItem] as? UIApplicationShortcutItem {
            Task { @MainActor in
                _ = QuickActionRouter.shared.handle(shortcutItem: item)
            }
            return false
        }
        return true
    }

    func application(
        _ application: UIApplication,
        configurationForConnecting connectingSceneSession: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        if let item = options.shortcutItem {
            Task { @MainActor in
                _ = QuickActionRouter.shared.handle(shortcutItem: item)
            }
        }
        let config = UISceneConfiguration(name: "Default Configuration", sessionRole: connectingSceneSession.role)
        config.delegateClass = QuickActionSceneDelegate.self
        return config
    }
}

final class QuickActionSceneDelegate: NSObject, UIWindowSceneDelegate {
    func scene(
        _ scene: UIScene,
        willConnectTo session: UISceneSession,
        options connectionOptions: UIScene.ConnectionOptions
    ) {
        if let item = connectionOptions.shortcutItem {
            Task { @MainActor in
                _ = QuickActionRouter.shared.handle(shortcutItem: item)
            }
        }
    }

    func windowScene(
        _ windowScene: UIWindowScene,
        performActionFor shortcutItem: UIApplicationShortcutItem,
        completionHandler: @escaping (Bool) -> Void
    ) {
        Task { @MainActor in
            let handled = QuickActionRouter.shared.handle(shortcutItem: shortcutItem)
            completionHandler(handled)
        }
    }
}

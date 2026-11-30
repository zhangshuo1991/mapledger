import XCTest

final class MapLedgerUITests: XCTestCase {

    private var app = XCUIApplication()
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launch()
        allowLocationIfNeeded()
    }

    private func allowLocationIfNeeded() {
        let labels = ["使用 App 时允许", "允许一次", "Allow While Using App", "Allow Once"]
        let deadline = Date().addingTimeInterval(10)
        while Date() < deadline {
            for label in labels {
                for host in [springboard, app] {
                    let button = host.buttons[label]
                    if button.exists && button.isHittable {
                        button.tap()
                        return
                    }
                }
            }
            if !springboard.alerts.firstMatch.exists,
               !app.alerts.firstMatch.exists,
               ledgerButton.exists {
                return
            }
            usleep(250_000)
        }
    }

    private var ledgerButton: XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "本月")).firstMatch
    }

    private var pureButton: XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "足迹")).firstMatch
    }

    private var onlineButton: XCUIElement {
        app.buttons.matching(NSPredicate(format: "label == %@", "线上")).firstMatch
    }

    private var searchField: XCUIElement {
        app.textFields.matching(NSPredicate(format: "placeholderValue CONTAINS %@", "搜地点")).firstMatch
    }

    private func tapTopBar(_ labels: [String], fallback: CGVector) {
        for label in labels {
            let button = app.buttons[label]
            if button.exists && button.isHittable {
                button.tap()
                return
            }
        }
        app.coordinate(withNormalizedOffset: fallback).tap()
    }

    private func openSettings() {
        tapTopBar(["gearshape.fill", "gearshape"], fallback: CGVector(dx: 0.90, dy: 0.082))
        XCTAssertTrue(app.navigationBars["设置"].waitForExistence(timeout: 8))
    }

    private func closeSettings() {
        app.navigationBars["设置"].buttons["完成"].tap()
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 8))
    }

    private func snap(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func toastExists(timeout: TimeInterval = 6) -> Bool {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "已记录"))
            .firstMatch.waitForExistence(timeout: timeout)
    }

    func test00_Discovery() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        print("=== UI TREE START ===")
        print(app.debugDescription)
        print("=== UI TREE END ===")
        snap("00_home_tree")
    }

    func test01_HomeChrome() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        XCTAssertTrue(pureButton.exists)
        XCTAssertTrue(searchField.exists)
        XCTAssertTrue(onlineButton.exists)
        snap("01_home")
    }

    func test02_RecordOnlineExpense() {
        XCTAssertTrue(onlineButton.waitForExistence(timeout: 15))
        onlineButton.tap()
        XCTAssertTrue(app.staticTexts["线上记一笔"].waitForExistence(timeout: 8))
        snap("02_online_channel_sheet")
        app.staticTexts["淘宝"].firstMatch.tap()
        XCTAssertTrue(app.buttons["保存"].waitForExistence(timeout: 8))
        app.buttons["3"].tap()
        app.buttons["8"].tap()
        snap("03_amount_entry_38")
        app.buttons["保存"].tap()
        XCTAssertTrue(toastExists())
        snap("04_saved_toast")
    }

    func test03_LedgerList() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        ledgerButton.tap()
        XCTAssertTrue(app.navigationBars["账本"].waitForExistence(timeout: 8))
        XCTAssertTrue(app.staticTexts["总支出"].exists)
        XCTAssertTrue(app.staticTexts["淘宝"].firstMatch.exists)
        snap("05_ledger")
        app.buttons.matching(NSPredicate(format: "label == %@", "线上")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["淘宝"].firstMatch.waitForExistence(timeout: 5))
        snap("06_ledger_online_filter")
        app.buttons["完成"].tap()
    }

    func test04_SettingsBudget() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        openSettings()
        XCTAssertTrue(app.staticTexts["外观与流光"].waitForExistence(timeout: 6))
        snap("07_settings")
        let budget = app.textFields.matching(NSPredicate(format: "placeholderValue CONTAINS %@", "0 表示不设")).firstMatch
        for _ in 0..<3 where !(budget.exists && budget.isHittable) {
            app.swipeUp()
        }
        XCTAssertTrue(app.staticTexts["地图探索"].exists)
        XCTAssertTrue(app.staticTexts["离线隐私"].exists || app.staticTexts["100% 本地离线引擎"].exists)
        for _ in 0..<3 where !app.staticTexts["清理与重置"].exists {
            app.swipeUp()
        }
        XCTAssertTrue(app.staticTexts["清理与重置"].waitForExistence(timeout: 4), "缺少设置分组：清理与重置")
        snap("07b_settings_bottom")
        XCTAssertTrue(budget.waitForExistence(timeout: 5))
        for _ in 0..<3 where !budget.isHittable {
            app.swipeDown()
        }
        XCTAssertTrue(budget.isHittable)
        budget.tap()
        budget.typeText("1000")
        snap("08_settings_budget_edited")
        closeSettings()
        snap("09_home_with_budget")
        openSettings()
        XCTAssertTrue(app.textFields.matching(NSPredicate(format: "value == %@", "1000")).firstMatch.waitForExistence(timeout: 5))
        closeSettings()
    }

    func test05_PureMapMode() {
        XCTAssertTrue(pureButton.waitForExistence(timeout: 15))
        pureButton.tap()
        let banner = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "我的足迹")).firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: 5))
        snap("10_pure_mode")
        app.buttons["退出"].tap()
        XCTAssertTrue(pureButton.waitForExistence(timeout: 5))
    }

    func test06_PinOpensAmountSheet() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        tapTopBar(["mappin.and.ellipse"], fallback: CGVector(dx: 0.813, dy: 0.685))
        XCTAssertTrue(app.buttons["保存"].waitForExistence(timeout: 12))
        snap("11_pin_amount_sheet")
        app.swipeDown()
        XCTAssertFalse(app.buttons["保存"].waitForExistence(timeout: 3))
    }

    func test07_SearchAndRecord() {
        XCTAssertTrue(searchField.waitForExistence(timeout: 15))
        searchField.tap()
        searchField.typeText("淘宝")
        let result = app.staticTexts["淘宝"].firstMatch
        XCTAssertTrue(result.waitForExistence(timeout: 10))
        snap("12_search_results")
        result.tap()
        XCTAssertTrue(app.buttons["保存"].waitForExistence(timeout: 10))
        app.buttons["1"].tap()
        app.buttons["2"].tap()
        app.buttons["."].tap()
        app.buttons["5"].tap()
        snap("13_amount_entry_12_5")
        app.buttons["保存"].tap()
        XCTAssertTrue(toastExists())
    }

    func test07b_StoryWithRealData() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        tapTopBar(["topStoryButton", "point.topleft.down.to.point.bottomright.curvepath.fill", "sparkles"], fallback: CGVector(dx: 0.77, dy: 0.082))
        let expandReport = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "报告")).firstMatch
        if !app.staticTexts["足迹剧场"].waitForExistence(timeout: 3), expandReport.waitForExistence(timeout: 4) {
            expandReport.tap()
        }
        XCTAssertTrue(app.staticTexts["足迹剧场"].waitForExistence(timeout: 8))
        let metric = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "累计消费")).firstMatch
        let timeline = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "消费时间轴")).firstMatch
        XCTAssertTrue(metric.waitForExistence(timeout: 8) || timeline.waitForExistence(timeout: 5))
        sleep(1)
        snap("14b_story_real_data_report")
        app.buttons["xmark"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["足迹剧场"].waitForExistence(timeout: 5))
    }

    func test08_ClearAllAndSampleStory() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        openSettings()
        let clearButton = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "清空全部消费记录")).firstMatch
        for _ in 0..<4 where !clearButton.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(clearButton.waitForExistence(timeout: 5))
        clearButton.tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
        app.alerts.buttons["清空"].tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "已清空全部记录")).firstMatch.waitForExistence(timeout: 6))
        closeSettings()
        tapTopBar(["topStoryButton", "point.topleft.down.to.point.bottomright.curvepath.fill", "sparkles"], fallback: CGVector(dx: 0.77, dy: 0.082))
        XCTAssertTrue(app.staticTexts["足迹剧场"].waitForExistence(timeout: 8))
        let sampleBtn = app.buttons["体验上海示例漫游"]
        XCTAssertTrue(sampleBtn.waitForExistence(timeout: 8))
        snap("14_story_welcome")
        sampleBtn.tap()
        let expandReport = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "报告")).firstMatch
        if expandReport.waitForExistence(timeout: 5) {
            expandReport.tap()
        }
        let metric = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "累计消费")).firstMatch
        let timeline = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "消费时间轴")).firstMatch
        XCTAssertTrue(metric.waitForExistence(timeout: 10) || timeline.waitForExistence(timeout: 5))
        sleep(1)
        snap("15_story_sample_report")
        app.buttons["xmark"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["足迹剧场"].waitForExistence(timeout: 5))
    }

    func test09_EmptyLedger() {
        XCTAssertTrue(ledgerButton.waitForExistence(timeout: 15))
        ledgerButton.tap()
        XCTAssertTrue(app.navigationBars["账本"].waitForExistence(timeout: 8))
        let empty = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "暂无消费", "还没有记录")).firstMatch
        XCTAssertTrue(empty.waitForExistence(timeout: 5))
        snap("16_ledger_empty")
        app.buttons["完成"].tap()
    }
}

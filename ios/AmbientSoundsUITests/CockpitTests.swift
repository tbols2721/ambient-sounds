import XCTest

final class CockpitTests: XCTestCase {
    private let app = XCUIApplication()
    override func setUpWithError() throws { continueAfterFailure = false; app.launch() }
    private func visible(_ element: XCUIElement) {
        for _ in 0..<5 where !element.isHittable { app.swipeUp() }
        XCTAssertTrue(element.isHittable)
    }
    private func choose(_ category:String,_ id:String,_ title:String) {
        let group=app.buttons["category.\(category)"];visible(group);group.tap()
        let sound=app.buttons["sound.\(id)"];XCTAssertTrue(sound.waitForExistence(timeout:10));XCTAssertTrue(sound.isHittable)
        XCTAssertGreaterThanOrEqual(sound.frame.height,48); XCTAssertGreaterThanOrEqual(sound.frame.width,48)
        XCTAssertGreaterThanOrEqual(sound.frame.width, app.frame.width * 0.6)
        // Tap the native accessibility frame center, including the previously
        // inert empty label area. The sheet must dismiss before selection.
        sound.tap()
        expectation(for:NSPredicate(format:"exists == false"),evaluatedWith:sound)
        waitForExpectations(timeout:10)
        let label=app.staticTexts["selected.sound"]
        expectation(for:NSPredicate(format:"label == %@",title),evaluatedWith:label)
        waitForExpectations(timeout:30)
    }
    private func status(_ text:String, timeout:TimeInterval=25) {
        let label=app.staticTexts["playback.status"]
        expectation(for:NSPredicate(format:"label == %@",text),evaluatedWith:label)
        waitForExpectations(timeout:timeout)
    }
    func testWhatsNewAtAccessibilityTextSize() throws {
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName","UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let changes=app.buttons["whatsNew"]
        for _ in 0..<10 where !changes.isHittable { app.swipeUp() }
        XCTAssertTrue(changes.isHittable)
        XCTAssertGreaterThanOrEqual(changes.frame.height,48)
        changes.tap()
        let title=app.navigationBars["What's new"]
        XCTAssertTrue(title.waitForExistence(timeout:10))
        XCTAssertTrue(app.staticTexts["Changes in this iPhone source build. Works offline. No signed iPhone release is provided."].exists)
        func reveal(_ element:XCUIElement) {
            for _ in 0..<10 where !element.isHittable {
                XCTAssertFalse(app.staticTexts["changelog.version.0.1.0"].exists,"Android-only first release shown on iPhone")
                app.swipeUp()
            }
            XCTAssertTrue(element.isHittable)
        }
        // This version's actual source ledger must be visible, not merely an
        // informational heading that could coexist with a failed resource read.
        let current=app.staticTexts["changelog.version.0.2.1"]
        reveal(current);XCTAssertTrue(current.label.contains("0.2.1"))
        reveal(app.staticTexts["Added · Read versioned changes offline under About and What's new."])
        reveal(app.staticTexts["changelog.version.0.2.0"])
        // XCUI subscripting interprets the string as an identifier; identifiers
        // have a 128-character limit. Match the complete accessibility label.
        let priorNote = app.staticTexts.matching(NSPredicate(format:"label == %@", "Added · Initial native iPhone source candidate includes the cabin recordings, rail and noise, local settings, favorite and sleep timer. Unsigned test builds only.")).firstMatch
        reveal(priorNote)
        reveal(app.staticTexts["Dates record changes, not publication times."])
        XCTAssertFalse(app.staticTexts["changelog.version.0.1.0"].exists)
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format:"label CONTAINS %@", "First signed Android release")).firstMatch.exists)
        title.buttons["Close"].tap()
        for _ in 0..<10 where !app.buttons["transport"].isHittable { app.swipeDown() }
        XCTAssertTrue(app.buttons["transport"].isHittable)
        XCTAssertEqual(app.buttons["transport"].label,"Play")
    }
    func testActualCatalogPlaybackAndRememberedSelection() throws {
        let transport=app.buttons["transport"]
        XCTAssertEqual(transport.label,"Play")
        choose("Train","TRAIN","Deep rail")
        app.swipeDown();app.swipeDown()
        let favorite=app.buttons["favorite.toggle"];visible(favorite)
        if favorite.label == "Remove current favorite" { favorite.tap() }
        favorite.tap();XCTAssertTrue(app.buttons["favorite.select"].exists)
        visible(transport);transport.tap();status("Playing")
        let timer=app.buttons["timer"];visible(timer);timer.tap();app.buttons["15 minutes"].tap()
        app.swipeDown();app.swipeDown()
        XCTAssertTrue(app.staticTexts["timer.remaining"].waitForExistence(timeout:10))
        // Exercise native AVAudioFile decoding and exact PCM hash for BOTH
        // recordings, not a mocked placeholder, before returning to rail.
        choose("Aircraft","AIRCRAFT","737 cabin");status("Playing",timeout:45)
        choose("Aircraft","AIRCRAFT_A320","A320 cabin");status("Playing",timeout:45)
        choose("Train","TRAIN_SMOOTH","Smooth rail");status("Playing")
        choose("Noise","WHITE","White noise");status("Playing")
        choose("Noise","PINK","Pink noise");status("Playing")
        choose("Noise","BROWN","Brown noise");status("Playing")
        app.swipeDown();app.swipeDown();visible(transport);transport.tap();status("Ready")
        XCTAssertEqual(transport.label,"Play")
        app.terminate();app.launch()
        XCTAssertEqual(app.staticTexts["selected.sound"].label,"Brown noise")
        XCTAssertTrue(app.buttons["favorite.select"].exists)
        XCTAssertEqual(app.buttons["transport"].label,"Play")
        let shortcut=app.buttons["favorite.select"]
        XCTAssertGreaterThanOrEqual(shortcut.frame.height,48); XCTAssertGreaterThanOrEqual(shortcut.frame.width,app.frame.width * 0.6)
        shortcut.tap()
        XCTAssertEqual(app.staticTexts["selected.sound"].label,"Deep rail")
        XCTAssertEqual(app.buttons["transport"].label,"Play")
        let shot=XCTAttachment(screenshot:app.screenshot());shot.lifetime = .keepAlways;add(shot)
    }
}

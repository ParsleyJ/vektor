import XCTest

final class iosAppUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
        app = XCUIApplication()
        app.launch()
    }

    override func tearDownWithError() throws {
        XCUIDevice.shared.orientation = .portrait
        app.terminate()
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func elements(_ snapshot: XCUIElementSnapshot) -> [XCUIElementSnapshot] {
        [snapshot] + snapshot.children.flatMap { elements($0) }
    }

    private func findInCatalog(_ label: String) -> XCUIElement {
        let row = app.buttons["\(label), ›"].firstMatch
        guard waitForCatalogToSettle() else {
            XCTFail("Catalog did not settle before searching for: \(label)")
            return row
        }
        for _ in 0..<45 {
            if catalogRowIsVisible(row) { return row }
            app.swipeUp(velocity: .slow)
            guard waitForCatalogToSettle() else {
                XCTFail("Catalog did not settle after swiping up for: \(label)")
                return row
            }
        }
        for _ in 0..<45 {
            if catalogRowIsVisible(row) { return row }
            app.swipeDown(velocity: .slow)
            guard waitForCatalogToSettle() else {
                XCTFail("Catalog did not settle after swiping down for: \(label)")
                return row
            }
        }
        if catalogRowIsVisible(row) { return row }
        XCTFail("Catalog row not found: \(label)")
        return row
    }

    private func waitForCatalogToSettle() -> Bool {
        let deadline = Date().addingTimeInterval(8)
        while Date() < deadline {
            guard let snapshot = try? app.snapshot() else {
                Thread.sleep(forTimeInterval: 0.35)
                continue
            }
            let nodes = elements(snapshot)
            guard let window = nodes.first(where: { $0.elementType == .window && !$0.frame.isEmpty })?.frame else {
                Thread.sleep(forTimeInterval: 0.35)
                continue
            }
            let anchor = nodes.first { button in
                let frame = button.frame
                return button.elementType == .button && button.label.hasSuffix(", ›")
                    && frame.minX >= window.minX && frame.maxX <= window.maxX
                    && frame.minY >= window.minY + 40 && frame.maxY <= window.maxY - 40
            }
            if let anchor = anchor {
                let frame = anchor.frame
                let row = app.buttons.matching(identifier: anchor.label).firstMatch
                guard row.exists && row.frame == frame && row.isHittable else {
                    Thread.sleep(forTimeInterval: 0.35)
                    continue
                }
                Thread.sleep(forTimeInterval: 0.35)
                let window = app.windows.firstMatch.frame
                if row.exists && frame == row.frame
                    && frame.minX >= window.minX && frame.maxX <= window.maxX
                    && frame.minY >= window.minY + 40 && frame.maxY <= window.maxY - 40
                    && row.isHittable { return true }
            } else {
                Thread.sleep(forTimeInterval: 0.35)
            }
        }
        return false
    }

    private func catalogRowIsVisible(_ row: XCUIElement) -> Bool {
        guard row.exists else { return false }
        let frame = row.frame
        let window = app.windows.firstMatch.frame
        return frame.minX >= window.minX && frame.maxX <= window.maxX
            && frame.minY >= window.minY + 40 && frame.maxY <= window.maxY - 16
            && row.isHittable
    }

    private func open(_ label: String) {
        let row = findInCatalog(label)
        XCTAssertTrue(waitForStableRow(row), "Catalog row did not settle: \(label)")
        row.tap()
        if !app.buttons["‹ Back"].firstMatch.waitForExistence(timeout: 3) {
            XCTAssertTrue(waitForStableRow(row), "Catalog row unavailable after first tap: \(label)")
            row.tap()
        }
        XCTAssertTrue(app.buttons["‹ Back"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts[label].firstMatch.waitForExistence(timeout: 5))
    }

    private func waitForStableRow(_ row: XCUIElement) -> Bool {
        let deadline = Date().addingTimeInterval(8)
        while Date() < deadline {
            let frame = catalogRowIsVisible(row) ? row.frame : .null
            Thread.sleep(forTimeInterval: 0.35)
            if !frame.isNull && catalogRowIsVisible(row) && frame == row.frame { return true }
        }
        return false
    }

    private func back() {
        app.buttons["‹ Back"].firstMatch.tap()
    }

    private func show(_ title: String, _ screenshot: String) {
        open(title)
        capture(screenshot)
        back()
    }

    private func captureHierarchy(_ name: String) {
        let attachment = XCTAttachment(string: app.debugDescription)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func drawingSnapshot(height: CGFloat?, aspect: CGFloat?) -> (CGRect, Int)? {
        for _ in 0..<3 {
            guard let snapshot = try? app.snapshot() else { continue }
            let nodes = elements(snapshot)
            guard let window = nodes.first(where: { $0.elementType == .window && !$0.frame.isEmpty }) else { continue }
            let width = window.frame.width - 32
            let others = nodes.filter { $0.elementType == .other }
            guard let index = others.firstIndex(where: { element in
                let frame = element.frame
                guard element.elementType == .other, abs(frame.width - width) < 3,
                      frame.minY > 80, frame.height > 100 else { return false }
                if let height = height, abs(frame.height - height) > 3 { return false }
                if let aspect = aspect, abs(frame.width / frame.height - aspect) > 0.02 { return false }
                return true
            }) else { continue }
            return (others[index].frame, index)
        }
        return nil
    }

    private func drawing(height: CGFloat?, aspect: CGFloat?) -> CGRect? {
        guard let (frame, _) = drawingSnapshot(height: height, aspect: aspect) else {
            XCTFail("No drawing element with expected frame; inspect hierarchy attachment")
            return nil
        }
        return frame
    }

    private func pinchDrawing(height: CGFloat?, aspect: CGFloat?) -> XCUIElement? {
        for _ in 0..<3 {
            guard let (frame, index) = drawingSnapshot(height: height, aspect: aspect) else { continue }
            let query = app.descendants(matching: .other)
            let count = query.count
            if index < count {
                let result = query.element(boundBy: index)
                if result.exists && result.frame == frame { return result }
            }
            for candidate in 0..<count where candidate != index {
                let result = query.element(boundBy: candidate)
                if result.exists && result.frame == frame { return result }
            }
        }
        XCTFail("Could not resolve drawing element for pinch; inspect hierarchy attachment")
        return nil
    }

    private func point(_ canvas: CGRect, _ x: CGFloat, _ y: CGFloat) -> XCUICoordinate {
        app.coordinate(withNormalizedOffset: .zero).withOffset(
            CGVector(dx: canvas.minX + canvas.width * x, dy: canvas.minY + canvas.height * y)
        )
    }

    private func logContains(_ text: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    private func isOnscreenAndHittable(_ element: XCUIElement) -> Bool {
        guard element.exists else { return false }
        let frame = element.frame
        let window = app.windows.firstMatch.frame
        return !frame.isEmpty && window.contains(frame) && element.isHittable
    }

    private func editorSource() -> String {
        let showSource = app.buttons["▸ Show source"].firstMatch
        if showSource.exists { showSource.tap() }
        let source = logContains("<svg")
        XCTAssertTrue(source.waitForExistence(timeout: 5), "Editor source is not exposed as text")
        let value = source.label
        app.swipeDown(velocity: .slow)
        app.swipeDown(velocity: .slow)
        return value
    }

    private func hitch(_ name: String, action: () -> Void) {
        #if targetEnvironment(simulator)
        let note = XCTAttachment(string: "Hitch measurement not attempted on simulator.")
        note.name = "\(name)-simulator-metric-not-run"
        note.lifetime = .keepAlways
        add(note)
        action()
        #else
        if #available(iOS 26.0, *) {
            let options = XCTMeasureOptions()
            options.iterationCount = 3
            measure(metrics: [XCTHitchMetric(application: app)], options: options, block: action)
        } else {
            XCTFail("Hitch measurement requires iOS 26 or later")
        }
        #endif
    }

    private func attachStats(_ name: String) {
        guard let snapshot = try? app.snapshot() else { return }
        let labels = elements(snapshot).filter { $0.elementType == .staticText }.map(\.label).filter {
            $0.hasPrefix("fps ") || $0.hasPrefix("recomposed since mount:") || $0.contains("live slots")
        }
        if !labels.isEmpty {
            let attachment = XCTAttachment(string: labels.joined(separator: "\n"))
            attachment.name = name
            attachment.lifetime = .keepAlways
            add(attachment)
        }
    }

    private func assertRecompositions() {
        let line = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "recomposed since mount:")).firstMatch
        XCTAssertTrue(line.waitForExistence(timeout: 5), "Recomposition counts not exposed")
        let regex = try? NSRegularExpression(pattern: "\\d+=(\\d+)")
        let text = line.label
        let matches = regex?.matches(in: text, range: NSRange(text.startIndex..., in: text)) ?? []
        XCTAssertEqual(matches.count, 6, "Expected six recomposition counters: \(text)")
        for match in matches {
            guard let range = Range(match.range(at: 1), in: text) else {
                XCTFail("Invalid recomposition counter: \(text)")
                continue
            }
            XCTAssertEqual(text[range], "0", "Slot recomposed: \(text)")
        }
    }

    private func flickBoards(_ pager: CGRect) {
        for _ in 0..<8 {
            point(pager, 0.8, 0.5).press(forDuration: 0.05, thenDragTo: point(pager, 0.2, 0.5), withVelocity: .fast, thenHoldForDuration: 0)
        }
        for _ in 0..<8 {
            point(pager, 0.2, 0.5).press(forDuration: 0.05, thenDragTo: point(pager, 0.8, 0.5), withVelocity: .fast, thenHoldForDuration: 0)
        }
    }

    private func observeAnimation(_ title: String, _ name: String) {
        open(title)
        hitch(name) {
            Thread.sleep(forTimeInterval: 10)
        }
        capture(name)
        attachStats("\(name)-stats")
        back()
    }

    func testHierarchyDump() {
        continueAfterFailure = true
        captureHierarchy("01-catalog-hierarchy")
        let screens: [(String, String)] = [
            ("Text & tspan", "02-text-tspan-hierarchy"),
            ("Text on a path", "02-text-path-hierarchy"),
            ("Font family, size, weight, style", "03-fonts-hierarchy"),
            ("Baseline shift", "03-baseline-hierarchy"),
            ("Clip path", "04-clip-path-hierarchy"),
            ("Mask (luminance)", "04-mask-luminance-hierarchy"),
            ("Mask (alpha)", "04-mask-alpha-hierarchy"),
            ("Clip corners", "05-clip-corners-hierarchy"),
            ("Overlap input", "06-overlap-input-hierarchy"),
            ("Mini editor", "07-mini-editor-hierarchy"),
            ("Drag six tiles", "08-drag-six-hierarchy"),
            ("Board scroller", "08-board-scroller-hierarchy"),
            ("Pan and zoom viewer", "09-pan-zoom-hierarchy"),
            ("Morphing blob", "09-morphing-blob-hierarchy"),
            ("Animated drop shadow", "09-drop-shadow-hierarchy"),
        ]
        for (title, name) in screens {
            let row = findInCatalog(title)
            guard waitForStableRow(row) else {
                XCTFail("Catalog row did not settle: \(title)")
                continue
            }
            row.tap()
            if !app.buttons["‹ Back"].firstMatch.waitForExistence(timeout: 3), waitForStableRow(row) {
                row.tap()
            }
            guard app.buttons["‹ Back"].firstMatch.waitForExistence(timeout: 5) else {
                captureHierarchy(name)
                XCTFail("Could not open \(title)")
                app.terminate()
                app.launch()
                continue
            }
            captureHierarchy(name)
            back()
        }
    }

    func test01Scroll() throws {
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Welcome")))
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Board scroller")))
        capture("01-list-end")
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Welcome")))
        capture("01-list-start")
        XCUIDevice.shared.orientation = .landscapeLeft
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Welcome")))
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Board scroller")))
        capture("01-landscape-end")
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Welcome")))
        capture("01-portrait")
        XCTAssertTrue(catalogRowIsVisible(findInCatalog("Board scroller")))
        capture("01-portrait-end")
        for _ in 0..<45 { app.swipeDown() }
        #if targetEnvironment(simulator)
        let note = XCTAttachment(string: "Hitch measurement not attempted on simulator.")
        note.name = "01-simulator-metric-not-run"
        note.lifetime = .keepAlways
        add(note)
        #else
        if #available(iOS 26.0, *) {
            let options = XCTMeasureOptions()
            options.iterationCount = 3
            measure(metrics: [XCTHitchMetric(application: app)], options: options) {
                for _ in 0..<10 { app.swipeUp(velocity: .fast) }
                for _ in 0..<10 { app.swipeDown(velocity: .fast) }
            }
        } else {
            XCTFail("Hitch measurement requires iOS 26 or later")
        }
        #endif
    }

    func test02Text() {
        show("Text & tspan", "02-text-tspan")
        show("Text on a path", "02-text-path")
    }

    func test03Fonts() {
        show("Font family, size, weight, style", "03-fonts")
        show("Baseline shift", "03-baseline")
    }

    func test04ClipMask() {
        show("Clip path", "04-clip-path")
        show("Mask (luminance)", "04-mask-luminance")
        show("Mask (alpha)", "04-mask-alpha")
    }

    func test05ClipCorners() {
        open("Clip corners")
        captureHierarchy("05-clip-corners-hierarchy")
        guard let canvas = pinchDrawing(height: nil, aspect: 2) else { return }
        capture("05-clip-corners")
        canvas.pinch(withScale: 2, velocity: 1)
        capture("05-clip-corners-zoom")
        let crop = app.switches.firstMatch
        XCTAssertTrue(crop.waitForExistence(timeout: 5))
        crop.tap()
        capture("05-crop-mode")
        back()
    }

    func test06OverlapInput() {
        open("Overlap input")
        captureHierarchy("06-overlap-input-hierarchy")
        guard let canvas = drawing(height: nil, aspect: 2) else { return }
        point(canvas, 0.70, 0.70).tap()
        XCTAssertTrue(logContains("red card tapped").waitForExistence(timeout: 5))
        point(canvas, 0.60, 0.58).tap()
        XCTAssertTrue(logContains("blue card tapped").waitForExistence(timeout: 5))
        point(canvas, 0.90, 0.75).tap()
        XCTAssertTrue(logContains("input target placeholder").waitForExistence(timeout: 5))
        let consumes = app.switches.firstMatch
        XCTAssertTrue(consumes.waitForExistence(timeout: 5))
        consumes.tap()
        point(canvas, 0.70, 0.70).tap()
        XCTAssertTrue(logContains("red card saw the press, did not consume").waitForExistence(timeout: 5))
        let finalLog = app.staticTexts.matching(NSPredicate(format: "label ENDSWITH %@", "blue card tapped")).firstMatch
        XCTAssertTrue(finalLog.waitForExistence(timeout: 5))
        capture("06-overlap-input")
        back()
    }

    func test07MiniEditor() {
        open("Mini editor")
        captureHierarchy("07-mini-editor-hierarchy")
        guard let canvas = drawing(height: 240, aspect: nil) else { return }
        let frame = canvas
        let left = (frame.width - frame.height) / (2 * frame.width)
        let scale = frame.height / frame.width
        let initial = editorSource()
        point(canvas, left + scale * 0.325, 0.325)
            .press(forDuration: 0.2, thenDragTo: point(canvas, left + scale * 0.425, 0.4))
        capture("07-moved")
        let moved = editorSource()
        XCTAssertNotEqual(initial, moved, "Drag did not change the document")
        point(canvas, left + scale * 0.6, 0.525)
            .press(forDuration: 0.2, thenDragTo: point(canvas, left + scale * 0.675, 0.575))
        capture("07-resized")
        let resized = editorSource()
        XCTAssertNotEqual(moved, resized, "Resize did not change the document")
        point(canvas, left + scale * 0.4625, 0.175)
            .press(forDuration: 0.2, thenDragTo: point(canvas, left + scale * 0.56, 0.20))
        capture("07-rotated")
        let rotated = editorSource()
        XCTAssertNotEqual(resized, rotated, "Rotation did not change the document")
        let undo = app.buttons["Undo"].firstMatch
        let redo = app.buttons["Redo"].firstMatch
        XCTAssertTrue(undo.waitForExistence(timeout: 5))
        undo.tap()
        capture("07-undo-once")
        XCTAssertEqual(editorSource(), resized, "First undo must restore the resized document")
        undo.tap()
        capture("07-undo-twice")
        XCTAssertEqual(editorSource(), moved, "Second undo must restore the moved document")
        XCTAssertTrue(redo.waitForExistence(timeout: 5))
        redo.tap()
        capture("07-redo")
        XCTAssertEqual(editorSource(), resized, "Redo must restore the resized document")
        back()
    }

    func test08SlotsPerformance() {
        open("Drag six tiles")
        captureHierarchy("08-drag-six-hierarchy")
        guard let canvas = drawing(height: nil, aspect: 2) else { return }
        hitch("08-drag") {
            let deadline = Date().addingTimeInterval(10)
            // Draw circles as consecutive straight-drag chords; each begins where the last ended.
            let points: [(CGFloat, CGFloat)] = (0..<8).map { index in
                let angle = Double(index) * .pi / 4
                return (0.14 + 0.04 * CGFloat(cos(angle)), 0.26 + 0.08 * CGFloat(sin(angle)))
            }
            repeat {
                for index in points.indices {
                    let next = points[(index + 1) % points.count]
                    point(canvas, points[index].0, points[index].1)
                        .press(forDuration: 0.1, thenDragTo: point(canvas, next.0, next.1))
                }
                assertRecompositions()
                attachStats("08-drag-stats")
            } while Date() < deadline
        }
        capture("08-drag-six")
        back()
        open("Board scroller")
        captureHierarchy("08-board-scroller-hierarchy")
        guard let pager = drawing(height: nil, aspect: 2) else { return }
        flickBoards(pager)
        captureHierarchy("08-board-after-flick-hierarchy")
        capture("08-board-after-flick")
        let counter = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", "board ", "live slots")).firstMatch
        if !isOnscreenAndHittable(counter) {
            for _ in 0..<3 {
                app.swipeDown(velocity: .slow)
                if isOnscreenAndHittable(counter) { break }
            }
        }
        let expected = app.staticTexts.matching(NSPredicate(
            format: "label MATCHES %@", "board .*live slots 8([^0-9].*)?"
        )).firstMatch.waitForExistence(timeout: 5)
        let current = counter.exists ? counter.label : "no live slots counter exists"
        XCTAssertTrue(expected, "Expected live slots 8; current label: \(current)")
        attachStats("08-scroller-stats")
        capture("08-board-scroller")
        back()
    }

    func test08BoardHitch() {
        open("Board scroller")
        guard let pager = drawing(height: nil, aspect: 2) else { return }
        hitch("08-board") { flickBoards(pager) }
        attachStats("08-board-hitch-stats")
        back()
    }

    func test09PanZoomAnimations() {
        open("Pan and zoom viewer")
        captureHierarchy("09-pan-zoom-hierarchy")
        guard let canvas = drawing(height: 240, aspect: nil) else { return }
        guard let pinchCanvas = pinchDrawing(height: 240, aspect: nil) else { return }
        hitch("09-pan-zoom") {
            let deadline = Date().addingTimeInterval(10)
            repeat {
                point(canvas, 0.5, 0.5).press(forDuration: 0.2, thenDragTo: point(canvas, 0.6, 0.6))
                pinchCanvas.pinch(withScale: 1.5, velocity: 1)
                pinchCanvas.pinch(withScale: 0.67, velocity: -1)
            } while Date() < deadline
        }
        capture("09-pan-zoom")
        attachStats("09-pan-zoom-stats")
        back()
        open("Morphing blob")
        Thread.sleep(forTimeInterval: 10)
        capture("09-morphing-blob")
        attachStats("09-morphing-blob-stats")
        back()
        open("Animated drop shadow")
        Thread.sleep(forTimeInterval: 10)
        capture("09-drop-shadow")
        attachStats("09-drop-shadow-stats")
        back()
    }

    func test09MorphHitch() {
        observeAnimation("Morphing blob", "09-morph-hitch")
    }

    func test09ShadowHitch() {
        observeAnimation("Animated drop shadow", "09-shadow-hitch")
    }
}

import XCTest
@testable import RAMForge

final class AutomationParserTests: XCTestCase {
    func testDeepLinkRoundTrip() throws {
        var cfg = StressPreset.medium.configuration
        cfg.targetMB = 640
        cfg.threadCount = 4
        cfg.touchStrategy = .fullRandom
        cfg.accessPattern = .memcpyBench

        let url = try XCTUnwrap(cfg.toDeepLinkURL(autoStart: true))
        let parsed = try XCTUnwrap(StressConfiguration.fromDeepLinkURL(url))
        XCTAssertTrue(parsed.autoStart)
        XCTAssertEqual(parsed.config.mode, .stepRamp)
        XCTAssertEqual(parsed.config.targetMB, 640)
        XCTAssertEqual(parsed.config.threadCount, 4)
        XCTAssertEqual(parsed.config.touchStrategy, .fullRandom)
        XCTAssertEqual(parsed.config.accessPattern, .memcpyBench)
    }

    func testDeepLinkQueryOverrides() throws {
        let url = try XCTUnwrap(
            URL(string: "ramforge://run?mode=pulse&targetMB=512&duration=45&touch=page&pattern=randRead&autostart=0&export=csv")
        )
        let parsed = try XCTUnwrap(StressConfiguration.fromDeepLinkURL(url))
        XCTAssertFalse(parsed.autoStart)
        XCTAssertEqual(parsed.exportFormat, "csv")
        XCTAssertEqual(parsed.config.mode, .pulse)
        XCTAssertEqual(parsed.config.targetMB, 512)
        XCTAssertEqual(parsed.config.durationSeconds, 45)
        XCTAssertEqual(parsed.config.touchStrategy, .writePerPage)
        XCTAssertEqual(parsed.config.accessPattern, .randomRead)
    }

    @MainActor
    func testCLIArgumentsParsing() throws {
        let args = [
            "RAMForge",
            "--ramforge-auto-run",
            "--preset", "light",
            "--mode", "stepRamp",
            "--target-mb", "384",
            "--step-mb", "64",
            "--step-interval", "1.5",
            "--duration", "20",
            "--threads", "3",
            "--touch", "full",
            "--pattern", "mixed",
            "--export-format", "pdf",
            "--export-filename", "ci_run_1"
        ]

        let req = try XCTUnwrap(AutomationController.parseLaunchArguments(args))
        XCTAssertTrue(req.autoStart)
        XCTAssertEqual(req.configuration.mode, .stepRamp)
        XCTAssertEqual(req.configuration.targetMB, 384)
        XCTAssertEqual(req.configuration.stepIncrementMB, 64)
        XCTAssertEqual(req.configuration.stepIntervalSeconds, 1.5, accuracy: 0.001)
        XCTAssertEqual(req.configuration.durationSeconds, 20)
        XCTAssertEqual(req.configuration.threadCount, 3)
        XCTAssertEqual(req.configuration.touchStrategy, .fullRandom)
        XCTAssertEqual(req.configuration.accessPattern, .mixedRW)
        XCTAssertEqual(req.exportFormat, .pdf)
        XCTAssertEqual(req.exportFilename, "ci_run_1")
    }
}

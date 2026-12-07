import XCTest
@testable import RAMForge

final class CustomScriptParserTests: XCTestCase {
    func testDSLValidParsingAndCurvePreview() {
        let dsl = """
        # Comment line
        ALLOC 128MB touch=page pattern=seqWrite
        HOLD 5s
        RAMP +64MB every 2s to 256MB
        PULSE 512MB high 3s low 2s cycles 2
        CPU 60% GPU 40%
        FREE ALL
        """

        let result = CustomScriptParser.parse(dsl)
        XCTAssertTrue(result.isValid)
        XCTAssertTrue(result.errors.isEmpty)
        XCTAssertEqual(result.stages.count, 6)
        XCTAssertGreaterThan(result.estimatedDurationSeconds, 15.0)
        XCTAssertGreaterThan(result.curvePreview.count, 5)
        XCTAssertEqual(result.curvePreview.last?.plannedMB, 0.0)
    }

    func testJSONValidParsing() {
        let json = """
        [
          {"action": "alloc", "mb": 256, "touch": "full", "pattern": "mixed"},
          {"action": "hold", "seconds": 4},
          {"action": "free", "mb": 128}
        ]
        """
        let result = CustomScriptParser.parse(json)
        XCTAssertTrue(result.isValid)
        XCTAssertEqual(result.stages.count, 3)
        XCTAssertEqual(result.curvePreview.last?.plannedMB, 128.0)
    }

    func testSyntaxErrorLineReporting() {
        let badDSL = """
        ALLOC 128MB
        BADCMD 999
        HOLD oops
        """
        let result = CustomScriptParser.parse(badDSL)
        XCTAssertFalse(result.isValid)
        XCTAssertEqual(result.errors.map(\.lineNumber), [2, 3])
    }
}

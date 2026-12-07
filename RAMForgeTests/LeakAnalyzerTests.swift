import XCTest
@testable import RAMForge

final class LeakAnalyzerTests: XCTestCase {
    func testNoLeakFlatBaseline() {
        let baselines = [42.0, 42.2, 41.9, 42.1, 42.0, 42.1, 42.0]
        let analysis = LeakAnalyzer.analyze(baselinesMB: baselines)
        XCTAssertEqual(analysis.verdict, .noLeak)
        XCTAssertLessThan(abs(analysis.slopeMBPerCycle), 0.1)
    }

    func testMinorDriftVerdict() {
        let baselines = [40.0, 40.5, 41.1, 41.6, 42.2, 42.7, 43.3, 43.9, 44.5, 45.0]
        let analysis = LeakAnalyzer.analyze(baselinesMB: baselines)
        XCTAssertEqual(analysis.verdict, .minorDrift)
        XCTAssertGreaterThan(analysis.slopeMBPerCycle, 0.25)
    }

    func testSuspectedLeakLinearRegression() {
        let baselines = [50.0, 52.0, 54.1, 56.0, 58.2, 60.1, 62.0, 64.1, 66.0]
        let analysis = LeakAnalyzer.analyze(baselinesMB: baselines)
        XCTAssertEqual(analysis.verdict, .suspectedLeak)
        XCTAssertGreaterThan(analysis.slopeMBPerCycle, 1.8)
        XCTAssertGreaterThan(analysis.rSquared, 0.99)
        XCTAssertEqual(analysis.netDeltaMB, 16.0, accuracy: 0.1)
    }
}

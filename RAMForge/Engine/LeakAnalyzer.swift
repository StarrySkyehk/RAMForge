import Foundation

enum LeakAnalyzer {
    /// Computes Ordinary Least Squares linear regression across post-release memory baselines.
    static func analyze(baselinesMB: [Double]) -> LeakAnalysis {
        let n = baselinesMB.count
        guard n >= 2 else {
            return LeakAnalysis(
                baselinesMB: baselinesMB,
                slopeMBPerCycle: 0,
                rSquared: 0,
                netDeltaMB: 0,
                verdict: .noLeak
            )
        }

        let xs = (0..<n).map(Double.init)
        let meanX = xs.reduce(0, +) / Double(n)
        let meanY = baselinesMB.reduce(0, +) / Double(n)

        var sumXX = 0.0
        var sumXY = 0.0
        var sumYY = 0.0
        for i in 0..<n {
            let dx = xs[i] - meanX
            let dy = baselinesMB[i] - meanY
            sumXX += dx * dx
            sumXY += dx * dy
            sumYY += dy * dy
        }

        let slope = sumXX > 0 ? (sumXY / sumXX) : 0.0
        let rSquared: Double
        if sumXX > 0 && sumYY > 0 {
            let r = sumXY / sqrt(sumXX * sumYY)
            rSquared = min(1.0, max(0.0, r * r))
        } else {
            rSquared = 0.0
        }

        let netDelta = (baselinesMB.last ?? 0) - (baselinesMB.first ?? 0)

        let verdict: LeakVerdict
        if slope >= 1.0 && (rSquared >= 0.45 || netDelta >= 12.0) {
            verdict = .suspectedLeak
        } else if slope >= 0.25 && netDelta >= 4.0 {
            verdict = .minorDrift
        } else {
            verdict = .noLeak
        }

        return LeakAnalysis(
            baselinesMB: baselinesMB,
            slopeMBPerCycle: slope,
            rSquared: rSquared,
            netDeltaMB: netDelta,
            verdict: verdict
        )
    }
}

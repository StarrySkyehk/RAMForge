import Foundation

enum ScriptStage: Equatable, Sendable {
    case alloc(mb: Int, touch: TouchPageStrategy?, pattern: AccessPattern?)
    case hold(seconds: Double)
    case ramp(stepMB: Int, everySeconds: Double, toMB: Int)
    case pulse(peakMB: Int, highSeconds: Double, lowSeconds: Double, cycles: Int)
    case compute(cpuPercent: Int, gpuPercent: Int)
    case free(mb: Int?) // nil = FREE ALL
}

struct ScriptParseError: Identifiable, Equatable, Sendable {
    var id: Int { lineNumber }
    let lineNumber: Int
    let message: String
}

struct PlannedCurvePoint: Identifiable, Equatable, Sendable {
    var id: Double { timeSeconds }
    let timeSeconds: Double
    let plannedMB: Double
}

struct ScriptParseResult: Equatable, Sendable {
    let stages: [ScriptStage]
    let errors: [ScriptParseError]
    let estimatedDurationSeconds: Double
    let curvePreview: [PlannedCurvePoint]

    var isValid: Bool { errors.isEmpty && !stages.isEmpty }
}

private struct JSONScriptCommand: Codable {
    var action: String
    var mb: Int?
    var touch: String?
    var pattern: String?
    var seconds: Double?
    var stepMB: Int?
    var everySeconds: Double?
    var toMB: Int?
    var peakMB: Int?
    var highSeconds: Double?
    var lowSeconds: Double?
    var cycles: Int?
    var cpuPercent: Int?
    var gpuPercent: Int?
}

enum CustomScriptTemplates {
    static let stepAndPulseCombo = """
    # Step & Pulse Combo Curve
    ALLOC 128MB touch=page pattern=seqWrite
    HOLD 5s
    RAMP +64MB every 2s to 512MB
    PULSE 768MB high 3s low 2s cycles 4
    CPU 60% GPU 40%
    HOLD 5s
    FREE ALL
    """

    static let sawtoothLeakProbe = """
    # Sawtooth Leak & Fragmentation Curve
    ALLOC 256MB touch=full pattern=mixed
    HOLD 4s
    FREE 128MB
    ALLOC 384MB touch=page pattern=randRead
    HOLD 4s
    FREE ALL
    HOLD 3s
    ALLOC 512MB touch=page pattern=memcpy
    HOLD 5s
    FREE ALL
    """

    static let thermalEnduranceCurve = """
    # Thermal & Compute Joint Endurance
    ALLOC 384MB touch=page pattern=mixed
    CPU 80% GPU 70%
    HOLD 30s
    RAMP +64MB every 5s to 640MB
    HOLD 20s
    CPU 0% GPU 0%
    FREE ALL
    """
}

enum CustomScriptParser {
    static func parse(_ source: String) -> ScriptParseResult {
        let trimmed = source.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            return ScriptParseResult(
                stages: [],
                errors: [ScriptParseError(lineNumber: 1, message: "Script is empty.")],
                estimatedDurationSeconds: 0,
                curvePreview: []
            )
        }

        if trimmed.hasPrefix("[") {
            return parseJSON(trimmed)
        }
        return parseDSL(source)
    }

    private static func parseJSON(_ jsonText: String) -> ScriptParseResult {
        guard let data = jsonText.data(using: .utf8) else {
            return ScriptParseResult(
                stages: [],
                errors: [ScriptParseError(lineNumber: 1, message: "Invalid UTF-8 text.")],
                estimatedDurationSeconds: 0,
                curvePreview: []
            )
        }

        do {
            let items = try JSONDecoder().decode([JSONScriptCommand].self, from: data)
            var stages: [ScriptStage] = []
            var errors: [ScriptParseError] = []

            for (idx, item) in items.enumerated() {
                let line = idx + 1
                switch item.action.lowercased() {
                case "alloc":
                    let mb = max(1, item.mb ?? 64)
                    let touch = item.touch.flatMap { TouchPageStrategy.parse($0) }
                    let pat = item.pattern.flatMap { AccessPattern.parse($0) }
                    stages.append(.alloc(mb: mb, touch: touch, pattern: pat))
                case "hold":
                    let secs = max(0.5, item.seconds ?? 5.0)
                    stages.append(.hold(seconds: secs))
                case "ramp":
                    let step = max(1, item.stepMB ?? 64)
                    let every = max(0.2, item.everySeconds ?? 1.0)
                    let toMB = max(1, item.toMB ?? 512)
                    stages.append(.ramp(stepMB: step, everySeconds: every, toMB: toMB))
                case "pulse":
                    let peak = max(1, item.peakMB ?? 512)
                    let high = max(0.5, item.highSeconds ?? 2.0)
                    let low = max(0.5, item.lowSeconds ?? 2.0)
                    let cycles = max(1, item.cycles ?? 3)
                    stages.append(.pulse(peakMB: peak, highSeconds: high, lowSeconds: low, cycles: cycles))
                case "compute":
                    let cpu = max(0, min(100, item.cpuPercent ?? 0))
                    let gpu = max(0, min(100, item.gpuPercent ?? 0))
                    stages.append(.compute(cpuPercent: cpu, gpuPercent: gpu))
                case "free":
                    stages.append(.free(mb: item.mb.map { max(1, $0) }))
                default:
                    errors.append(ScriptParseError(lineNumber: line, message: "Unknown JSON action '\(item.action)'."))
                }
            }

            let (duration, preview) = simulateCurve(stages: stages)
            return ScriptParseResult(
                stages: stages,
                errors: errors,
                estimatedDurationSeconds: duration,
                curvePreview: preview
            )
        } catch {
            return ScriptParseResult(
                stages: [],
                errors: [ScriptParseError(lineNumber: 1, message: "JSON decode error: \(error.localizedDescription)")],
                estimatedDurationSeconds: 0,
                curvePreview: []
            )
        }
    }

    private static func parseDSL(_ source: String) -> ScriptParseResult {
        var stages: [ScriptStage] = []
        var errors: [ScriptParseError] = []

        let lines = source.components(separatedBy: .newlines)
        for (idx, rawLine) in lines.enumerated() {
            let lineNum = idx + 1
            let noComment: String
            if let hashIdx = rawLine.firstIndex(of: "#") {
                noComment = String(rawLine[..<hashIdx])
            } else {
                noComment = rawLine
            }

            let line = noComment.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty { continue }

            let tokens = line.split(whereSeparator: { $0.isWhitespace }).map(String.init)
            guard let keyword = tokens.first?.uppercased() else { continue }

            switch keyword {
            case "ALLOC":
                guard tokens.count >= 2, let mb = parseMB(tokens[1]) else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected ALLOC <N>MB"))
                    continue
                }
                var touch: TouchPageStrategy?
                var pattern: AccessPattern?
                var badOption = false
                for token in tokens.dropFirst(2) {
                    let parts = token.split(separator: "=", maxSplits: 1).map(String.init)
                    if parts.count == 2 {
                        let key = parts[0].lowercased()
                        let val = parts[1]
                        if key == "touch" {
                            if let parsed = TouchPageStrategy.parse(val) {
                                touch = parsed
                            } else {
                                errors.append(ScriptParseError(lineNumber: lineNum, message: "Invalid touch policy '\(val)'"))
                                badOption = true
                            }
                        } else if key == "pattern" {
                            if let parsed = AccessPattern.parse(val) {
                                pattern = parsed
                            } else {
                                errors.append(ScriptParseError(lineNumber: lineNum, message: "Invalid pattern '\(val)'"))
                                badOption = true
                            }
                        } else {
                            errors.append(ScriptParseError(lineNumber: lineNum, message: "Unknown option '\(key)'"))
                            badOption = true
                        }
                    } else {
                        errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected key=value option, got '\(token)'"))
                        badOption = true
                    }
                }
                if !badOption {
                    stages.append(.alloc(mb: mb, touch: touch, pattern: pattern))
                }

            case "HOLD":
                guard tokens.count == 2, let secs = parseSeconds(tokens[1]) else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected HOLD <N>s"))
                    continue
                }
                stages.append(.hold(seconds: max(0.2, secs)))

            case "RAMP":
                // RAMP +64MB every 2s to 768MB
                guard tokens.count == 6,
                      let step = parseMB(tokens[1].replacingOccurrences(of: "+", with: "")),
                      tokens[2].lowercased() == "every",
                      let every = parseSeconds(tokens[3]),
                      tokens[4].lowercased() == "to",
                      let toMB = parseMB(tokens[5]) else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected RAMP +<N>MB every <N>s to <N>MB"))
                    continue
                }
                stages.append(.ramp(stepMB: max(1, step), everySeconds: max(0.2, every), toMB: max(1, toMB)))

            case "PULSE":
                // PULSE 512MB high 3s low 2s cycles 5
                guard tokens.count == 8,
                      let peak = parseMB(tokens[1]),
                      tokens[2].lowercased() == "high",
                      let high = parseSeconds(tokens[3]),
                      tokens[4].lowercased() == "low",
                      let low = parseSeconds(tokens[5]),
                      tokens[6].lowercased() == "cycles",
                      let cycles = Int(tokens[7]), cycles > 0 else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected PULSE <N>MB high <N>s low <N>s cycles <N>"))
                    continue
                }
                stages.append(.pulse(peakMB: peak, highSeconds: max(0.2, high), lowSeconds: max(0.2, low), cycles: cycles))

            case "CPU":
                // CPU 60% GPU 40%
                if tokens.count == 4,
                   let cpu = parsePercent(tokens[1]),
                   tokens[2].uppercased() == "GPU",
                   let gpu = parsePercent(tokens[3]) {
                    stages.append(.compute(cpuPercent: cpu, gpuPercent: gpu))
                } else if tokens.count == 2, let cpu = parsePercent(tokens[1]) {
                    stages.append(.compute(cpuPercent: cpu, gpuPercent: 0))
                } else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected CPU <N>% [GPU <N>%]"))
                }

            case "GPU":
                if tokens.count == 2, let gpu = parsePercent(tokens[1]) {
                    stages.append(.compute(cpuPercent: 0, gpuPercent: gpu))
                } else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected GPU <N>%"))
                }

            case "FREE":
                guard tokens.count == 2 else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected FREE <N>MB or FREE ALL"))
                    continue
                }
                if tokens[1].uppercased() == "ALL" {
                    stages.append(.free(mb: nil))
                } else if let mb = parseMB(tokens[1]) {
                    stages.append(.free(mb: mb))
                } else {
                    errors.append(ScriptParseError(lineNumber: lineNum, message: "Expected FREE <N>MB or FREE ALL"))
                }

            default:
                errors.append(ScriptParseError(lineNumber: lineNum, message: "Unknown command '\(keyword)'"))
            }
        }

        if stages.isEmpty && errors.isEmpty {
            errors.append(ScriptParseError(lineNumber: 1, message: "No executable commands found."))
        }

        let (duration, preview) = simulateCurve(stages: stages)
        return ScriptParseResult(
            stages: stages,
            errors: errors,
            estimatedDurationSeconds: duration,
            curvePreview: preview
        )
    }

    static func simulateCurve(stages: [ScriptStage]) -> (Double, [PlannedCurvePoint]) {
        var t: Double = 0
        var currentMB: Double = 0
        var points: [PlannedCurvePoint] = [PlannedCurvePoint(timeSeconds: 0, plannedMB: 0)]

        for stage in stages {
            switch stage {
            case let .alloc(mb, _, _):
                currentMB += Double(mb)
                points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: currentMB))

            case let .hold(seconds):
                t += seconds
                points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: currentMB))

            case let .ramp(stepMB, everySeconds, toMB):
                let target = Double(toMB)
                if currentMB < target {
                    var safety = 0
                    while currentMB < target && safety < 500 {
                        safety += 1
                        t += everySeconds
                        currentMB = min(target, currentMB + Double(stepMB))
                        points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: currentMB))
                    }
                } else {
                    t += everySeconds
                    points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: currentMB))
                }

            case let .pulse(peakMB, highSeconds, lowSeconds, cycles):
                let baseline = currentMB
                let peak = max(baseline, Double(peakMB))
                for _ in 0..<cycles {
                    points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: peak))
                    t += highSeconds
                    points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: peak))
                    points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: baseline))
                    t += lowSeconds
                    points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: baseline))
                }

            case .compute:
                break

            case let .free(mb):
                if let mb {
                    currentMB = max(0, currentMB - Double(mb))
                } else {
                    currentMB = 0
                }
                points.append(PlannedCurvePoint(timeSeconds: t, plannedMB: currentMB))
            }
        }

        return (t, points)
    }

    private static func parseMB(_ token: String) -> Int? {
        let lower = token.lowercased()
        if lower.hasSuffix("gb"), let g = Double(lower.dropLast(2)), g > 0 {
            return Int((g * 1024.0).rounded())
        }
        if lower.hasSuffix("mb"), let m = Int(lower.dropLast(2)), m > 0 {
            return m
        }
        if let raw = Int(lower), raw > 0 {
            return raw
        }
        return nil
    }

    private static func parseSeconds(_ token: String) -> Double? {
        let lower = token.lowercased()
        if lower.hasSuffix("ms"), let ms = Double(lower.dropLast(2)), ms > 0 {
            return ms / 1000.0
        }
        if lower.hasSuffix("m"), let m = Double(lower.dropLast(1)), m > 0 {
            return m * 60.0
        }
        if lower.hasSuffix("s"), let s = Double(lower.dropLast(1)), s > 0 {
            return s
        }
        if let s = Double(lower), s > 0 {
            return s
        }
        return nil
    }

    private static func parsePercent(_ token: String) -> Int? {
        let clean = token.hasSuffix("%") ? String(token.dropLast()) : token
        guard let v = Int(clean), (0...100).contains(v) else { return nil }
        return v
    }
}

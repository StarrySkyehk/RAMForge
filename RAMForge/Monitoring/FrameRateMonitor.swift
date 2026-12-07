import Foundation
import QuartzCore

@MainActor
final class FrameRateMonitor {
    @MainActor
    private final class DisplayLinkProxy: NSObject {
        weak var owner: FrameRateMonitor?

        init(owner: FrameRateMonitor) {
            self.owner = owner
        }

        @objc func handleTick(_ link: CADisplayLink) {
            owner?.onDisplayTick(link)
        }
    }

    private var displayLink: CADisplayLink?
    private var proxy: DisplayLinkProxy?
    private var lastTimestamp: CFTimeInterval = 0
    private var expectedFrameDuration: CFTimeInterval = 1.0 / 60.0

    private(set) var currentFPS: Double = 60.0
    private(set) var currentFrameTimeMs: Double = 16.67
    private var pendingDroppedFrames: Int = 0
    private var pendingJankCount: Int = 0

    func start(maxRefreshRateHz: Int = 60) {
        guard displayLink == nil else { return }
        let targetHz = max(60, maxRefreshRateHz)
        expectedFrameDuration = 1.0 / Double(targetHz)
        currentFPS = Double(targetHz)
        currentFrameTimeMs = expectedFrameDuration * 1000.0

        let p = DisplayLinkProxy(owner: self)
        let link = CADisplayLink(target: p, selector: #selector(DisplayLinkProxy.handleTick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(
            minimum: 60,
            maximum: Float(targetHz),
            preferred: Float(targetHz)
        )
        link.add(to: .main, forMode: .common)
        self.proxy = p
        self.displayLink = link
        self.lastTimestamp = 0
    }

    func stop() {
        displayLink?.invalidate()
        displayLink = nil
        proxy = nil
        lastTimestamp = 0
    }

    private func onDisplayTick(_ link: CADisplayLink) {
        if lastTimestamp == 0 {
            lastTimestamp = link.timestamp
            return
        }

        let dt = link.timestamp - lastTimestamp
        lastTimestamp = link.timestamp

        guard dt > 0 && dt < 2.0 else { return }

        let targetDt = max(1.0 / 120.0, link.targetTimestamp - link.timestamp)
        let nominal = targetDt > 0 ? targetDt : expectedFrameDuration

        let instantFPS = min(120.0, max(1.0, 1.0 / dt))
        currentFPS = currentFPS * 0.7 + instantFPS * 0.3
        currentFrameTimeMs = dt * 1000.0

        let ratio = dt / nominal
        if ratio > 1.5 {
            let dropped = max(1, Int(floor(ratio)) - 1)
            pendingDroppedFrames += dropped
            if dt > nominal * 1.8 || dt > 0.035 {
                pendingJankCount += 1
            }
        }
    }

    func consumeDelta() -> (fps: Double, frameTimeMs: Double, droppedDelta: Int, jankDelta: Int) {
        let dropped = pendingDroppedFrames
        let jank = pendingJankCount
        pendingDroppedFrames = 0
        pendingJankCount = 0
        return (currentFPS, currentFrameTimeMs, dropped, jank)
    }
}

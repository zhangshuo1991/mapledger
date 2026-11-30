import CoreMotion
import Foundation
import Observation

@MainActor
@Observable
final class MotionTiltService {
    private let manager = CMMotionManager()
    var tiltX: Double = 0.0
    var tiltY: Double = 0.0
    private var activeCount = 0

    func start() {
        activeCount += 1
        guard activeCount == 1, manager.isDeviceMotionAvailable else { return }
        manager.deviceMotionUpdateInterval = 1.0 / 30.0
        manager.startDeviceMotionUpdates(to: .main) { [weak self] motion, _ in
            guard let self, let motion else { return }
            let rawX = max(-1.0, min(1.0, motion.attitude.roll / 0.65))
            let rawY = max(-1.0, min(1.0, (motion.attitude.pitch - 0.55) / 0.65))
            self.tiltX = self.tiltX * 0.72 + rawX * 0.28
            self.tiltY = self.tiltY * 0.72 + rawY * 0.28
        }
    }

    func stop() {
        activeCount = max(0, activeCount - 1)
        if activeCount == 0 && manager.isDeviceMotionActive {
            manager.stopDeviceMotionUpdates()
        }
    }
}

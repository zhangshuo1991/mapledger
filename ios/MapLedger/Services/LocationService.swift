import CoreLocation
import Foundation
import Observation

@MainActor
@Observable
final class LocationService: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var locationContinuation: CheckedContinuation<GeoCoord?, Never>?
    private var waitingForAuth = false

    var authorizationDenied: Bool = false
    var isLocating: Bool = false
    var lastLocation: GeoCoord?

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
        syncAuthState(manager.authorizationStatus)
    }

    func locate() async -> GeoCoord? {
        let status = manager.authorizationStatus
        syncAuthState(status)
        if status == .denied || status == .restricted {
            return nil
        }

        if let cont = locationContinuation {
            locationContinuation = nil
            cont.resume(returning: nil)
        }

        isLocating = true
        let coord: GeoCoord? = await withCheckedContinuation { cont in
            self.locationContinuation = cont
            if status == .notDetermined {
                self.waitingForAuth = true
                self.manager.requestWhenInUseAuthorization()
            } else {
                self.waitingForAuth = false
                self.manager.requestLocation()
            }

            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(6))
                guard let self, let pending = self.locationContinuation else { return }
                self.locationContinuation = nil
                self.waitingForAuth = false
                self.isLocating = false
                pending.resume(returning: self.lastLocation)
            }
        }
        isLocating = false
        return coord
    }

    private func syncAuthState(_ status: CLAuthorizationStatus) {
        authorizationDenied = (status == .denied || status == .restricted)
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.syncAuthState(status)
            guard self.waitingForAuth else { return }
            self.waitingForAuth = false
            switch status {
            case .authorizedWhenInUse, .authorizedAlways:
                self.manager.requestLocation()
            case .denied, .restricted:
                if let cont = self.locationContinuation {
                    self.locationContinuation = nil
                    self.isLocating = false
                    cont.resume(returning: nil)
                }
            default:
                break
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let loc = locations.last else { return }
        let coord = GeoCoord(lat: loc.coordinate.latitude, lng: loc.coordinate.longitude)
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.lastLocation = coord
            if let cont = self.locationContinuation {
                self.locationContinuation = nil
                self.isLocating = false
                cont.resume(returning: coord)
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            if let cont = self.locationContinuation {
                self.locationContinuation = nil
                self.isLocating = false
                cont.resume(returning: self.lastLocation)
            }
        }
    }
}

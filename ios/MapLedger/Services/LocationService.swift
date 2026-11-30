import CoreLocation
import Foundation
import Observation

@MainActor
@Observable
final class LocationService: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var locationContinuation: CheckedContinuation<GeoCoord?, Never>?
    private var waitingForAuth = false
    /// Bumped on every locate() so a stale 6 s timeout from an earlier request
    /// can never resume (or nil out) the continuation of a newer one.
    private var requestGeneration = 0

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

        requestGeneration += 1
        let generation = requestGeneration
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
                guard let self, self.requestGeneration == generation,
                      let pending = self.locationContinuation else { return }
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
        // CoreLocation always reports WGS-84; the app stores map-native
        // coordinates (GCJ-02 in mainland China, WGS-84 elsewhere).
        let coord = CoordinateSystem.mapNative(
            fromWGS84: GeoCoord(lat: loc.coordinate.latitude, lng: loc.coordinate.longitude)
        )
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

/// Coordinate-system helpers. Mirrors `com.mapledger.app.data.CoordSystem` on Android.
///
/// Stored coordinates are "map-native": GCJ-02 inside mainland China (where both
/// Amap and Apple Maps China render GCJ-02) and WGS-84 everywhere else, including
/// Hong Kong, Macau and Taiwan.
enum CoordinateSystem {
    static let gcj02 = "GCJ-02"
    static let wgs84 = "WGS-84"

    private static let a = 6378245.0
    private static let ee = 0.00669342162296594323

    // [north, west, south, east] boxes, identical to the Android CoordSystem tables.
    private static let inside: [[Double]] = [
        [49.2204, 79.4462, 42.8899, 96.3300],
        [54.1415, 109.6872, 39.3742, 135.0002],
        [42.8899, 73.1246, 29.5297, 124.143255],
        [29.5297, 82.9684, 26.7186, 97.0352],
        [29.5297, 97.0253, 20.414096, 124.367395],
        [20.414096, 107.975793, 17.871542, 111.744104],
    ]
    private static let outside: [[Double]] = [
        [25.398623, 119.921265, 21.785006, 122.497559], // Taiwan
        [22.284000, 101.865200, 20.098800, 106.665000], // Laos / north Vietnam
        [21.542200, 106.452500, 20.487800, 108.051000], // north Vietnam coast
        [55.817500, 109.032300, 50.325700, 119.127000], // Russia / Mongolia
        [55.817500, 127.456800, 49.557400, 137.022700], // Russia
        [44.892200, 131.266200, 42.569200, 137.022700], // Russia / Korea
        [22.500000, 113.835000, 22.150000, 114.440000], // Hong Kong
        [22.220000, 113.520000, 22.100000, 113.600000], // Macau
        [24.560000, 118.200000, 24.380000, 118.500000], // Kinmen
    ]

    private static func inBox(_ b: [Double], _ lat: Double, _ lng: Double) -> Bool {
        lat <= b[0] && lng >= b[1] && lat >= b[2] && lng <= b[3]
    }

    /// True in mainland China (GCJ-02 maps); false for HK, Macau, Taiwan and abroad.
    static func isMainlandChina(lat: Double, lng: Double) -> Bool {
        inside.contains { inBox($0, lat, lng) } && !outside.contains { inBox($0, lat, lng) }
    }

    static func system(for coord: GeoCoord) -> String {
        isMainlandChina(lat: coord.lat, lng: coord.lng) ? gcj02 : wgs84
    }

    /// WGS-84 (CoreLocation) -> the system the map renders in.
    static func mapNative(fromWGS84 c: GeoCoord) -> GeoCoord {
        isMainlandChina(lat: c.lat, lng: c.lng) ? wgs84ToGcj02(c) : c
    }

    /// Map-native -> WGS-84 (what CLGeocoder expects).
    static func wgs84(fromMapNative c: GeoCoord) -> GeoCoord {
        isMainlandChina(lat: c.lat, lng: c.lng) ? gcj02ToWgs84(c) : c
    }

    static func wgs84ToGcj02(_ c: GeoCoord) -> GeoCoord {
        let (dLat, dLng) = delta(lat: c.lat, lng: c.lng)
        return GeoCoord(lat: c.lat + dLat, lng: c.lng + dLng)
    }

    /// Iterative inverse, accurate to well under a metre.
    static func gcj02ToWgs84(_ c: GeoCoord) -> GeoCoord {
        var lat = c.lat, lng = c.lng
        for _ in 0..<10 {
            let g = wgs84ToGcj02(GeoCoord(lat: lat, lng: lng))
            let eLat = g.lat - c.lat, eLng = g.lng - c.lng
            lat -= eLat
            lng -= eLng
            if abs(eLat) < 1e-9 && abs(eLng) < 1e-9 { break }
        }
        return GeoCoord(lat: lat, lng: lng)
    }

    private static func delta(lat: Double, lng: Double) -> (Double, Double) {
        var dLat = transformLat(lng - 105.0, lat - 35.0)
        var dLng = transformLng(lng - 105.0, lat - 35.0)
        let radLat = lat / 180.0 * Double.pi
        var magic = sin(radLat)
        magic = 1 - ee * magic * magic
        let sqrtMagic = magic.squareRoot()
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * Double.pi)
        dLng = (dLng * 180.0) / (a / sqrtMagic * cos(radLat) * Double.pi)
        return (dLat, dLng)
    }

    private static func transformLat(_ x: Double, _ y: Double) -> Double {
        var r = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * abs(x).squareRoot()
        r += (20.0 * sin(6.0 * x * Double.pi) + 20.0 * sin(2.0 * x * Double.pi)) * 2.0 / 3.0
        r += (20.0 * sin(y * Double.pi) + 40.0 * sin(y / 3.0 * Double.pi)) * 2.0 / 3.0
        r += (160.0 * sin(y / 12.0 * Double.pi) + 320 * sin(y * Double.pi / 30.0)) * 2.0 / 3.0
        return r
    }

    private static func transformLng(_ x: Double, _ y: Double) -> Double {
        var r = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * abs(x).squareRoot()
        r += (20.0 * sin(6.0 * x * Double.pi) + 20.0 * sin(2.0 * x * Double.pi)) * 2.0 / 3.0
        r += (20.0 * sin(x * Double.pi) + 40.0 * sin(x / 3.0 * Double.pi)) * 2.0 / 3.0
        r += (150.0 * sin(x / 12.0 * Double.pi) + 300.0 * sin(x / 30.0 * Double.pi)) * 2.0 / 3.0
        return r
    }
}

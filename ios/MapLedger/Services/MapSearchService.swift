import CoreLocation
import Foundation
import MapKit

struct MapSearchService {
    func nearby(center: GeoCoord, radiusM: Int = 800) async throws -> [PlaceItem] {
        let primaryReq = MKLocalPointsOfInterestRequest(
            center: center.clCoordinate,
            radius: CLLocationDistance(max(radiusM, 200))
        )
        if let response = try? await MKLocalSearch(request: primaryReq).start() {
            let mapped = mapItemsToPlaces(response.mapItems, anchor: center, limit: 30)
            if !mapped.isEmpty { return mapped }
        }

        // Fallback for China regions where POI request throws placemarkNotFound
        let spanMeters = CLLocationDistance(max(radiusM * 2, 1600))
        var lastError: Error?
        for query in ["餐饮", "咖啡 超市 商场"] {
            let fallback = MKLocalSearch.Request()
            fallback.naturalLanguageQuery = query
            fallback.region = MKCoordinateRegion(
                center: center.clCoordinate,
                latitudinalMeters: spanMeters,
                longitudinalMeters: spanMeters
            )
            do {
                let res = try await MKLocalSearch(request: fallback).start()
                let mapped = mapItemsToPlaces(res.mapItems, anchor: center, limit: 30)
                if !mapped.isEmpty { return mapped }
            } catch {
                lastError = error
            }
        }
        if let lastError { throw lastError }
        return []
    }

    func searchKeyword(_ query: String, center: GeoCoord) async throws -> [PlaceItem] {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = query
        request.region = MKCoordinateRegion(
            center: center.clCoordinate,
            latitudinalMeters: 25_000,
            longitudinalMeters: 25_000
        )
        let response = try await MKLocalSearch(request: request).start()
        return mapItemsToPlaces(response.mapItems, anchor: center, limit: 25)
    }

    func searchNationwide(_ query: String, anchor: GeoCoord) async throws -> [PlaceItem] {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = query
        // Wide region centred on the user, so travellers outside China get
        // nearby hubs instead of results biased to a fixed China-wide box.
        let centerLat = min(max(anchor.lat, -70.0), 70.0)
        request.region = MKCoordinateRegion(
            center: CLLocationCoordinate2D(latitude: centerLat, longitude: anchor.lng),
            span: MKCoordinateSpan(latitudeDelta: 36.0, longitudeDelta: 48.0)
        )
        let response = try await MKLocalSearch(request: request).start()
        return mapItemsToPlaces(response.mapItems, anchor: anchor, limit: 25)
    }

    func describe(coord: GeoCoord) async -> PlaceItem {
        // `coord` is map-native (GCJ-02 in mainland China); CLGeocoder expects WGS-84.
        let wgs = CoordinateSystem.wgs84(fromMapNative: coord)
        let location = CLLocation(latitude: wgs.lat, longitude: wgs.lng)
        let fallbackName = String(format: "%.5f, %.5f", coord.lat, coord.lng)
        let id = String(format: "pin:%.5f,%.5f", coord.lat, coord.lng)

        do {
            let placemarks = try await CLGeocoder().reverseGeocodeLocation(location)
            if let pm = placemarks.first {
                let title = pm.name ?? pm.thoroughfare ?? pm.subLocality ?? fallbackName
                let addr = [pm.subLocality, pm.thoroughfare, pm.subThoroughfare]
                    .compactMap { $0 }
                    .joined()
                let category = ExpenseCategory.from(poiCategory: nil, name: title)
                return PlaceItem(
                    id: id,
                    name: title,
                    typeName: "",
                    category: category,
                    coord: coord,
                    distanceM: 0,
                    address: addr,
                    isCustom: true,
                    isOnline: false,
                    countryCode: pm.isoCountryCode ?? ""
                )
            }
        } catch {
            // Fall through to coordinate fallback
        }

        return PlaceItem(
            id: id,
            name: fallbackName,
            typeName: "",
            category: .other,
            coord: coord,
            distanceM: 0,
            address: "",
            isCustom: true,
            isOnline: false
        )
    }

    private func mapItemsToPlaces(_ items: [MKMapItem], anchor: GeoCoord, limit: Int) -> [PlaceItem] {
        var seen = Set<String>()
        return items.compactMap { item -> PlaceItem? in
            let name = item.name?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !name.isEmpty else { return nil }
            let raw = item.placemark.coordinate
            let coord = GeoCoord(lat: raw.latitude, lng: raw.longitude)
            let id = String(format: "mk:%@@%.5f,%.5f", name, coord.lat, coord.lng)
            guard seen.insert(id).inserted else { return nil }

            let dist = Int(coord.distance(to: anchor).rounded())
            let category = ExpenseCategory.from(poiCategory: item.pointOfInterestCategory, name: name)
            let addr = [
                item.placemark.subLocality,
                item.placemark.thoroughfare,
                item.placemark.subThoroughfare,
            ]
            .compactMap { $0 }
            .joined()

            return PlaceItem(
                id: id,
                name: name,
                typeName: friendlyType(item.pointOfInterestCategory, fallback: category.label),
                category: category,
                coord: coord,
                distanceM: dist,
                address: addr,
                isCustom: false,
                isOnline: false,
                countryCode: item.placemark.isoCountryCode ?? ""
            )
        }
        .sorted { $0.distanceM < $1.distanceM }
        .prefix(limit)
        .map { $0 }
    }

    private func friendlyType(_ poiCategory: MKPointOfInterestCategory?, fallback: String) -> String {
        guard let poiCategory else { return fallback }
        switch poiCategory {
        case .cafe: return "咖啡厅"
        case .bakery: return "烘焙"
        case .restaurant: return "餐厅"
        case .foodMarket: return "生鲜集市"
        case .movieTheater: return "影院"
        case .theater: return "剧场"
        case .museum: return "博物馆"
        case .park: return "公园"
        case .store: return "商店"
        case .hotel: return "酒店"
        case .hospital: return "医院"
        case .pharmacy: return "药店"
        case .publicTransport: return "公共交通"
        case .gasStation: return "加油站"
        case .parking: return "停车场"
        case .evCharger: return "充电站"
        case .library, .school, .university: return "书店/教育"
        default: return fallback
        }
    }
}

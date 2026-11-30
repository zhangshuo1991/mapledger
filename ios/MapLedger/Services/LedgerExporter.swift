import Foundation

enum LedgerExporter {
    private static let isoFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return f
    }()

    static func exportToCsv(_ expenses: [ExpenseItem]) -> String {
        var out = "\u{FEFF}id,time,scene,transitMode,tripCode,placeId,placeName,destPlaceName,placeType,category,currencyCode,originalAmount,fxRate,installment,amountYuan,amountCents,hasCoord,lat,lng,destLat,destLng,note\n"
        for e in expenses {
            let scene = e.isTransit ? "出行" : (e.isOnline ? "线上" : (e.hasCoord ? "线下" : "无坐标"))
            let time = isoFmt.string(from: e.createdAt)
            let yuan = String(format: "%.2f", Double(e.amountCents) / 100.0)
            let orig = String(format: "%.2f", Double(e.effectiveOriginalCents) / 100.0)
            let fx = String(format: "%.4f", e.fxRateSnapshot)
            let inst = e.isInstallment ? "\(e.installmentIndex)/\(e.installmentTotal)" : ""
            let latStr = e.isMapped ? String(e.lat) : ""
            let lngStr = e.isMapped ? String(e.lng) : ""
            let dLatStr = e.isTransit ? String(e.destLat) : ""
            let dLngStr = e.isTransit ? String(e.destLng) : ""
            let row = [
                e.id.uuidString,
                csvCell(time),
                scene,
                csvCell(e.transitModeRaw),
                csvCell(e.tripCode),
                csvCell(e.placeId),
                csvCell(e.placeName),
                csvCell(e.destPlaceName),
                csvCell(e.placeType),
                csvCell(e.category.label),
                csvCell(e.currencyCode),
                orig,
                fx,
                csvCell(inst),
                yuan,
                String(e.amountCents),
                e.hasCoord ? "1" : "0",
                latStr,
                lngStr,
                dLatStr,
                dLngStr,
                csvCell(e.note),
            ].joined(separator: ",")
            out.append(row)
            out.append("\n")
        }
        return out
    }

    static func exportToJson(_ expenses: [ExpenseItem]) -> String {
        let arr: [[String: Any]] = expenses.map { e in
            [
                "id": e.id.uuidString,
                "createdAt": Int64(e.createdAt.timeIntervalSince1970 * 1000),
                "time": isoFmt.string(from: e.createdAt),
                "isOnline": e.isOnline,
                "hasCoord": e.hasCoord,
                "showOnMap": e.showOnMap,
                "scene": e.isTransit ? "出行" : (e.isOnline ? "线上" : (e.hasCoord ? "线下" : "无坐标")),
                "transitMode": e.transitModeRaw,
                "tripCode": e.tripCode,
                "placeId": e.placeId,
                "placeName": e.placeName,
                "destPlaceName": e.destPlaceName,
                "placeType": e.placeType,
                "category": e.categoryRaw,
                "categoryLabel": e.category.label,
                "currencyCode": e.currencyCode,
                "originalAmountCents": e.effectiveOriginalCents,
                "fxRateSnapshot": e.fxRateSnapshot,
                "installmentGroupId": e.installmentGroupId,
                "installmentIndex": e.installmentIndex,
                "installmentTotal": e.installmentTotal,
                "installmentFeeCents": e.installmentFeeCents,
                "amountCents": e.amountCents,
                "lat": e.lat,
                "lng": e.lng,
                "destLat": e.destLat,
                "destLng": e.destLng,
                "note": e.note,
            ]
        }
        let payload: [String: Any] = [
            "app": "MapLedger",
            "platform": "iOS",
            "version": 5,
            "count": expenses.count,
            "expenses": arr,
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: payload, options: [.prettyPrinted, .sortedKeys]),
              let str = String(data: data, encoding: .utf8)
        else {
            return "{}"
        }
        return str
    }

    static func writeTempFile(content: String, filename: String) -> URL? {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(filename)
        do {
            try content.write(to: url, atomically: true, encoding: .utf8)
            return url
        } catch {
            return nil
        }
    }

    private static func csvCell(_ value: String) -> String {
        if value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r") {
            return "\"\(value.replacingOccurrences(of: "\"", with: "\"\""))\""
        }
        return value
    }
}

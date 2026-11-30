package com.mapledger.app.data

import org.junit.Assert.*
import org.junit.Test

class CoordSystemAndCsvTest {
    @Test
    fun mainlandDetectionExcludesHongKongMacauTaiwanAndNeighbours() {
        assertTrue(CoordSystem.isMainlandChina(39.9087, 116.3975))   // Beijing
        assertTrue(CoordSystem.isMainlandChina(31.2304, 121.4737))   // Shanghai
        assertTrue(CoordSystem.isMainlandChina(22.5431, 114.0579))   // Shenzhen Futian
        assertFalse(CoordSystem.isMainlandChina(22.2819, 114.1582))  // Hong Kong Central
        assertFalse(CoordSystem.isMainlandChina(22.1987, 113.5439))  // Macau
        assertFalse(CoordSystem.isMainlandChina(25.0330, 121.5654))  // Taipei
        assertFalse(CoordSystem.isMainlandChina(35.6762, 139.6503))  // Tokyo
        assertFalse(CoordSystem.isMainlandChina(37.5665, 126.9780))  // Seoul
        assertFalse(CoordSystem.isMainlandChina(40.7128, -74.0060))  // New York
    }

    @Test
    fun wgsToGcjMatchesReferenceAndRoundTrips() {
        val (lat, lng) = CoordSystem.wgs84ToGcj02(39.9087, 116.3975)
        assertEquals(39.910103, lat, 1e-5)
        assertEquals(116.403744, lng, 1e-5)
        val (bLat, bLng) = CoordSystem.gcj02ToWgs84(lat, lng)
        assertEquals(39.9087, bLat, 1e-6)
        assertEquals(116.3975, bLng, 1e-6)
        // Outside mainland: unchanged
        assertEquals(22.2819 to 114.1582, CoordSystem.wgs84ToGcj02(22.2819, 114.1582))
        assertEquals(CoordSystem.GCJ02, CoordSystem.systemFor(31.23, 121.47))
        assertEquals(CoordSystem.WGS84, CoordSystem.systemFor(35.68, 139.65))
    }

    @Test
    fun csvCellsCannotBecomeSpreadsheetFormulas() {
        assertEquals("'=HYPERLINK(\"x\")".let { "\"" + it.replace("\"", "\"\"") + "\"" }, LedgerExporter.csvCell("=HYPERLINK(\"x\")"))
        assertEquals("'+86 123", LedgerExporter.csvCell("+86 123"))
        assertEquals("'-1", LedgerExporter.csvCell("-1"))
        assertEquals("'@SUM(A1)", LedgerExporter.csvCell("@SUM(A1)"))
        assertEquals("咖啡", LedgerExporter.csvCell("咖啡"))
        assertEquals("\"a,b\"", LedgerExporter.csvCell("a,b"))
    }
}

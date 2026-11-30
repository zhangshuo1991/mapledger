package com.mapledger.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TransitMode(val label: String, val shortLabel: String, val colorLong: Long) {
    FLIGHT("飞机", "飞机", 0xFF258FF5),
    TRAIN("火车/高铁", "火车", 0xFF615CEB),
    BUS("汽车/大巴", "汽车", 0xFF0F9E94);

    companion object {
        fun from(raw: String?): TransitMode? =
            raw?.trim()?.takeIf { it.isNotEmpty() }?.let { key ->
                entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            }
    }
}

@Entity(tableName = "expenses", indices = [Index("placeId"), Index("createdAt")])
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountCents: Long,
    val category: String,
    val placeId: String,
    val placeName: String,
    val placeType: String,
    val lat: Double,
    val lng: Double,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "") val note: String = "",
    @ColumnInfo(defaultValue = "0") val isOnline: Boolean = false,
    @ColumnInfo(defaultValue = "") val transitMode: String = "",
    @ColumnInfo(defaultValue = "") val destPlaceName: String = "",
    @ColumnInfo(defaultValue = "0.0") val destLat: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val destLng: Double = 0.0,
    @ColumnInfo(defaultValue = "") val tripCode: String = "",
    @ColumnInfo(defaultValue = "1") val hasCoord: Boolean = true,
    @ColumnInfo(defaultValue = "CNY") val currencyCode: String = "CNY",
    @ColumnInfo(defaultValue = "0") val originalAmountCents: Long = 0L,
    @ColumnInfo(defaultValue = "1.0") val fxRateSnapshot: Double = 1.0,
    @ColumnInfo(defaultValue = "") val installmentGroupId: String = "",
    @ColumnInfo(defaultValue = "0") val installmentIndex: Int = 0,
    @ColumnInfo(defaultValue = "0") val installmentTotal: Int = 0,
    @ColumnInfo(defaultValue = "0") val installmentFeeCents: Long = 0L,
    @ColumnInfo(defaultValue = "1") val showOnMap: Boolean = true,
) {
    val parsedTransitMode: TransitMode? get() = TransitMode.from(transitMode)
    val isTransit: Boolean get() = parsedTransitMode != null
    val isMapped: Boolean get() = !isOnline && hasCoord && showOnMap
    val effectiveOriginalCents: Long get() = if (originalAmountCents > 0L) originalAmountCents else amountCents
    val isInstallment: Boolean get() = installmentTotal > 1 && installmentGroupId.isNotBlank()
    fun isForeignCurrency(primaryCurrency: String): Boolean =
        !currencyCode.equals(CurrencyCatalog.normalize(primaryCurrency), ignoreCase = true)
    val displayPlaceTitle: String
        get() = if (isTransit && destPlaceName.isNotBlank()) "$placeName → $destPlaceName" else placeName
}

/** The category a user chose for a place; reused next time they record there. */
@Entity(tableName = "place_overrides")
data class PlaceOverride(@PrimaryKey val placeId: String, val category: String)

/** Persistent user-created custom landmarks when map POIs miss small shops or stalls. */
@Entity(tableName = "custom_places")
data class CustomPlace(
    @PrimaryKey val placeId: String,
    val name: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val address: String = "",
    val createdAt: Long,
    val lastUsedAt: Long,
)

data class PlaceSummary(
    val placeId: String,
    val placeName: String,
    val placeType: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val visits: Int,
    val totalCents: Long,
    val lastAt: Long,
    val isOnline: Boolean = false,
    val hasCoord: Boolean = true,
)

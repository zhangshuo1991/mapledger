package com.mapledger.app.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {
    @Query("SELECT * FROM expenses ORDER BY createdAt DESC")
    fun expenses(): Flow<List<Expense>>

    @Query("SELECT * FROM expenses WHERE createdAt >= :from AND createdAt < :to ORDER BY createdAt DESC")
    fun expensesBetween(from: Long, to: Long): Flow<List<Expense>>

    @Query("SELECT * FROM expenses WHERE placeId = :placeId ORDER BY createdAt DESC")
    fun expensesAt(placeId: String): Flow<List<Expense>>

    // Name/type/category/coords come from the place's most recent record (deterministic), aggregates from all rows.
    @Query(
        """SELECT e.placeId, e.placeName, e.placeType, e.category, e.lat, e.lng, a.visits, a.totalCents, a.lastAt,
           a.isOnline, a.hasCoord
           FROM (SELECT placeId, COUNT(*) AS visits, SUM(amountCents) AS totalCents, MAX(createdAt) AS lastAt,
                 MAX(isOnline) AS isOnline, MAX(CASE WHEN showOnMap = 1 THEN hasCoord ELSE 0 END) AS hasCoord
                 FROM expenses GROUP BY placeId) a
           JOIN expenses e ON e.id = (SELECT x.id FROM expenses x WHERE x.placeId = a.placeId
                                      ORDER BY x.createdAt DESC, x.id DESC LIMIT 1)"""
    )
    fun placeSummaries(): Flow<List<PlaceSummary>>

    @Query(
        """SELECT e.placeId, e.placeName, e.placeType, e.category, e.lat, e.lng, a.visits, a.totalCents, a.lastAt,
           a.isOnline, a.hasCoord
           FROM (SELECT placeId, COUNT(*) AS visits, SUM(amountCents) AS totalCents, MAX(createdAt) AS lastAt,
                 MAX(isOnline) AS isOnline, MAX(CASE WHEN showOnMap = 1 THEN hasCoord ELSE 0 END) AS hasCoord
                 FROM expenses WHERE createdAt >= :from AND createdAt < :to GROUP BY placeId) a
           JOIN expenses e ON e.id = (SELECT x.id FROM expenses x WHERE x.placeId = a.placeId
                                      AND x.createdAt >= :from AND x.createdAt < :to
                                      ORDER BY x.createdAt DESC, x.id DESC LIMIT 1)"""
    )
    fun placeSummariesBetween(from: Long, to: Long): Flow<List<PlaceSummary>>

    @Query("SELECT COALESCE(SUM(amountCents), 0) FROM expenses WHERE createdAt >= :from")
    fun totalSince(from: Long): Flow<Long>

    @Query("SELECT COALESCE(SUM(amountCents), 0) FROM expenses WHERE createdAt >= :from AND createdAt < :to")
    fun totalBetween(from: Long, to: Long): Flow<Long>

    @Query("SELECT * FROM expenses WHERE installmentGroupId = :groupId ORDER BY installmentIndex ASC, createdAt ASC")
    suspend fun expensesByInstallmentGroup(groupId: String): List<Expense>

    @Insert
    suspend fun insert(e: Expense): Long

    @Insert
    suspend fun insertAll(list: List<Expense>)

    @Update
    suspend fun updateExpense(e: Expense)

    @Update
    suspend fun updateAll(list: List<Expense>)

    @Query("SELECT * FROM expenses")
    suspend fun allExpensesOnce(): List<Expense>

    @Delete
    suspend fun delete(e: Expense)

    @Query("DELETE FROM expenses WHERE installmentGroupId = :groupId")
    suspend fun deleteByInstallmentGroup(groupId: String)

    @Query("DELETE FROM expenses WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Upsert
    suspend fun upsertOverride(o: PlaceOverride)

    @Query("SELECT * FROM place_overrides")
    fun overrides(): Flow<List<PlaceOverride>>

    @Query("DELETE FROM place_overrides")
    suspend fun clearOverrides()

    @Upsert
    suspend fun upsertCustomPlace(c: CustomPlace)

    @Query("SELECT * FROM custom_places ORDER BY lastUsedAt DESC")
    fun customPlaces(): Flow<List<CustomPlace>>

    @Query("DELETE FROM custom_places")
    suspend fun clearCustomPlaces()

    @Query("DELETE FROM expenses")
    suspend fun clearExpenses()
}

@Database(entities = [Expense::class, PlaceOverride::class, CustomPlace::class], version = 5, exportSchema = true)
abstract class LedgerDb : RoomDatabase() {
    abstract fun dao(): LedgerDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN note TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN isOnline INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN transitMode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE expenses ADD COLUMN destPlaceName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE expenses ADD COLUMN destLat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN destLng REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN tripCode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE expenses ADD COLUMN hasCoord INTEGER NOT NULL DEFAULT 1")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS custom_places (
                        placeId TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        category TEXT NOT NULL,
                        lat REAL NOT NULL,
                        lng REAL NOT NULL,
                        address TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        lastUsedAt INTEGER NOT NULL
                    )"""
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN currencyCode TEXT NOT NULL DEFAULT 'CNY'")
                db.execSQL("ALTER TABLE expenses ADD COLUMN originalAmountCents INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN fxRateSnapshot REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN installmentGroupId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE expenses ADD COLUMN installmentIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN installmentTotal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN installmentFeeCents INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN showOnMap INTEGER NOT NULL DEFAULT 1")
            }
        }

        @Volatile private var instance: LedgerDb? = null
        fun get(ctx: Context): LedgerDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(ctx.applicationContext, LedgerDb::class.java, "ledger.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build().also { instance = it }
        }
    }
}

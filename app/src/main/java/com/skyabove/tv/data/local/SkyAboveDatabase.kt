package com.skyabove.tv.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(
    tableName = "trail_points",
    indices = [Index("icao24"), Index("timestampMs")]
)
data class TrailPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val icao24: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeFt: Double,
    val timestampMs: Long
)

@Entity(tableName = "route_cache")
data class RouteCacheEntity(
    @PrimaryKey val callsign: String,
    val airlineName: String?,
    val originIata: String?,
    val originIcao: String?,
    val originName: String?,
    val originCity: String?,
    val originLat: Double?,
    val originLon: Double?,
    val destIata: String?,
    val destIcao: String?,
    val destName: String?,
    val destCity: String?,
    val destLat: Double?,
    val destLon: Double?,
    val cachedAtEpochMs: Long
)

@Dao
interface TrailDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(points: List<TrailPointEntity>)

    @Query("SELECT * FROM trail_points WHERE timestampMs >= :sinceMs ORDER BY timestampMs ASC")
    suspend fun getRecent(sinceMs: Long): List<TrailPointEntity>

    @Query("DELETE FROM trail_points WHERE timestampMs < :olderThanMs")
    suspend fun pruneOlderThan(olderThanMs: Long)
}

@Dao
interface RouteCacheDao {
    @Query("SELECT * FROM route_cache WHERE callsign = :callsign LIMIT 1")
    suspend fun getByCallsign(callsign: String): RouteCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RouteCacheEntity)

    @Query("DELETE FROM route_cache WHERE cachedAtEpochMs < :olderThanMs")
    suspend fun pruneOlderThan(olderThanMs: Long)
}

@Database(
    entities = [TrailPointEntity::class, RouteCacheEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SkyAboveDatabase : RoomDatabase() {
    abstract fun trailDao(): TrailDao
    abstract fun routeCacheDao(): RouteCacheDao

    companion object {
        fun build(context: Context): SkyAboveDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SkyAboveDatabase::class.java,
                "skyabove_cache.db"
            ).fallbackToDestructiveMigration().build()
    }
}

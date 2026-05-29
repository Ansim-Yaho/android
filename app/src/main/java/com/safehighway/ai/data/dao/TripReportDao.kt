package com.safehighway.ai.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.safehighway.ai.data.entity.TripReportEntity

@Dao
interface TripReportDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: TripReportEntity)

    @Query("SELECT * FROM local_trip_reports WHERE trip_id = :tripId")
    suspend fun getReportByTrip(tripId: String): TripReportEntity?

    @Query("SELECT * FROM local_trip_reports ORDER BY created_at DESC LIMIT :limit")
    suspend fun getRecentReports(limit: Int = 20): List<TripReportEntity>
}

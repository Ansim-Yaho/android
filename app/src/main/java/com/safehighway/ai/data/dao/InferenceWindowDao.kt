package com.safehighway.ai.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.safehighway.ai.data.entity.InferenceWindowEntity

@Dao
interface InferenceWindowDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWindow(window: InferenceWindowEntity)

    @Query("SELECT * FROM local_inference_windows WHERE trip_id = :tripId ORDER BY captured_at ASC")
    suspend fun getWindowsByTrip(tripId: String): List<InferenceWindowEntity>

    @Query("SELECT COUNT(*) FROM local_inference_windows WHERE trip_id = :tripId AND advisory_level = 'STRONG_ALERT_CANDIDATE'")
    suspend fun getStrongAlertCandidateCount(tripId: String): Int
}
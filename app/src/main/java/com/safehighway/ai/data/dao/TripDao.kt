package com.safehighway.ai.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.safehighway.ai.data.entity.TripEntity

@Dao
interface TripDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripEntity)

    @Query("UPDATE local_trips SET end_at = :endAt WHERE trip_id = :tripId")
    suspend fun terminateTrip(tripId: String, endAt: String)

    @Query("SELECT * FROM local_trips WHERE trip_id = :tripId")
    suspend fun getTripById(tripId: String): TripEntity?

    @Query("SELECT * FROM local_trips ORDER BY created_at DESC")
    suspend fun getAllTrips(): List<TripEntity>

    @Query("SELECT * FROM local_trips WHERE end_at IS NOT NULL AND upload_consent = 1 AND batch_uploaded_at IS NULL ORDER BY created_at ASC")
    suspend fun getTripsPendingBatchUpload(): List<TripEntity>

    @Query("UPDATE local_trips SET batch_uploaded_at = :uploadedAt WHERE trip_id = :tripId")
    suspend fun markBatchUploaded(tripId: String, uploadedAt: String)
}

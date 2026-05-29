package com.safehighway.ai.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.safehighway.ai.data.dao.InferenceWindowDao
import com.safehighway.ai.data.dao.TripDao
import com.safehighway.ai.data.dao.TripReportDao
import com.safehighway.ai.data.entity.InferenceWindowEntity
import com.safehighway.ai.data.entity.TripEntity
import com.safehighway.ai.data.entity.TripReportEntity

@Database(
    entities = [TripEntity::class, InferenceWindowEntity::class, TripReportEntity::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun tripDao(): TripDao
    abstract fun inferenceWindowDao(): InferenceWindowDao
    abstract fun tripReportDao(): TripReportDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "safehighway_local_db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

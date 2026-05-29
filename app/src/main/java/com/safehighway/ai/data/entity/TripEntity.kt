package com.safehighway.ai.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "local_trips")
data class TripEntity(
    @PrimaryKey
    @ColumnInfo(name = "trip_id")
    val tripId: String,

    @ColumnInfo(name = "start_at")
    val startAt: String,

    @ColumnInfo(name = "end_at")
    val endAt: String?,

    @ColumnInfo(name = "driver_mode")
    val driverMode: String = "STANDARD",

    @ColumnInfo(name = "runtime_mode")
    val runtimeMode: String = "LOCAL_ONLY",

    @ColumnInfo(name = "online_inference_enabled")
    val onlineInferenceEnabled: Int = 0,

    @ColumnInfo(name = "voice_alert_module_installed")
    val voiceAlertModuleInstalled: Int = 1,

    @ColumnInfo(name = "strong_alert_enabled")
    val strongAlertEnabled: Int = 0, // 1차 MVP false 고정 규칙 준수

    @ColumnInfo(name = "strong_alert_user_toggle_visible")
    val strongAlertUserToggleVisible: Int = 0,

    @ColumnInfo(name = "soft_notice_enabled")
    val softNoticeEnabled: Int = 0,

    @ColumnInfo(name = "upload_consent")
    val uploadConsent: Int = 0,

    @ColumnInfo(name = "app_version")
    val appVersion: String,

    @ColumnInfo(name = "local_model_version")
    val localModelVersion: String,

    @ColumnInfo(name = "server_model_version_last")
    val serverModelVersionLast: String?,

    @ColumnInfo(name = "batch_uploaded_at")
    val batchUploadedAt: String? = null,

    @ColumnInfo(name = "created_at")
    val createdAt: String
)

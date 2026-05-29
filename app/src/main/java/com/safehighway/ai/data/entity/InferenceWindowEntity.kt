package com.safehighway.ai.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_inference_windows",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["trip_id"],
            childColumns = ["trip_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class InferenceWindowEntity(
    @PrimaryKey
    @ColumnInfo(name = "window_id")
    val windowId: String,

    @ColumnInfo(name = "trip_id", index = true)
    val tripId: String,

    @ColumnInfo(name = "captured_at")
    val capturedAt: String,

    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long = 0L,

    @ColumnInfo(name = "accel_x")
    val accelX: Float? = null,

    @ColumnInfo(name = "accel_y")
    val accelY: Float? = null,

    @ColumnInfo(name = "accel_z")
    val accelZ: Float? = null,

    @ColumnInfo(name = "gyro_x")
    val gyroX: Float? = null,

    @ColumnInfo(name = "gyro_y")
    val gyroY: Float? = null,

    @ColumnInfo(name = "gyro_z")
    val gyroZ: Float? = null,

    @ColumnInfo(name = "accel_norm")
    val accelNorm: Float? = null,

    @ColumnInfo(name = "gyro_norm")
    val gyroNorm: Float? = null,

    @ColumnInfo(name = "runtime_mode")
    val runtimeMode: String = "LOCAL_ONLY",

    @ColumnInfo(name = "local_model_version")
    val localModelVersion: String? = null,

    @ColumnInfo(name = "feature_vector_json")
    val featureVectorJson: String, // 100x8 원시 데이터의 직렬화 문자열

    @ColumnInfo(name = "local_risk_probability")
    val localRiskProbability: Double?,

    @ColumnInfo(name = "local_safety_risk_score")
    val localSafetyRiskScore: Double?,

    @ColumnInfo(name = "server_request_sent")
    val serverRequestSent: Int = 0,

    @ColumnInfo(name = "server_response_received")
    val serverResponseReceived: Int = 0,

    @ColumnInfo(name = "server_risk_probability")
    val serverRiskProbability: Double?,

    @ColumnInfo(name = "server_safety_risk_score")
    val serverSafetyRiskScore: Double?,

    @ColumnInfo(name = "server_rest_need_score")
    val serverRestNeedScore: Double?,

    @ColumnInfo(name = "server_latency_ms")
    val serverLatencyMs: Int?,

    @ColumnInfo(name = "advisory_level")
    val advisoryLevel: String = "SILENT",

    @ColumnInfo(name = "voice_alert_allowed")
    val voiceAlertAllowed: Int = 0,

    @ColumnInfo(name = "alert_delivered")
    val alertDelivered: Int = 0,

    @ColumnInfo(name = "alert_delivery_type")
    val alertDeliveryType: String = "NONE",

    @ColumnInfo(name = "suppressed_reason")
    val suppressedReason: String?, // 기본 차단값 "STRONG_ALERT_DISABLED" 적재

    @ColumnInfo(name = "latitude")
    val latitude: Double?,

    @ColumnInfo(name = "longitude")
    val longitude: Double?,

    @ColumnInfo(name = "speed_mps")
    val speedMps: Double?,

    @ColumnInfo(name = "speed_source")
    val speedSource: String? = null,

    @ColumnInfo(name = "bearing_degrees")
    val bearingDegrees: Double? = null,

    @ColumnInfo(name = "bearing_source")
    val bearingSource: String? = null,

    @ColumnInfo(name = "location_accuracy_m")
    val locationAccuracyM: Float? = null,

    @ColumnInfo(name = "driving_event_type")
    val drivingEventType: String? = null,

    @ColumnInfo(name = "driving_event_severity")
    val drivingEventSeverity: Double? = null,

    @ColumnInfo(name = "speed_delta_mps")
    val speedDeltaMps: Double? = null,

    @ColumnInfo(name = "speed_delta_seconds")
    val speedDeltaSeconds: Double? = null,

    @ColumnInfo(name = "gps_based_event")
    val gpsBasedEvent: Int = 0
)

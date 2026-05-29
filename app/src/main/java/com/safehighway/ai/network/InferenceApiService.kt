package com.safehighway.ai.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

// Historical fields kept for local DB/report compatibility. The MVP does not
// call a realtime server and stores these values as null/false for local-only trips.
data class InferenceResponseData(
    val window_id: String,
    val server_model_version: String,
    val policy_version: String,
    val risk_probability_server: Double,
    val safety_risk_score_server: Double,
    val rest_need_score_server: Double,
    val advisory_level: String,
    val alert_candidate_level: String,
    val voice_alert_module_required: Boolean,
    val voice_alert_allowed: Boolean,
    val strong_alert_enabled: Boolean,
    val alert_delivered: Boolean,
    val suppressed_reason: String,
    val message_template_id: String?,
    val message_preview: String?,
    val latency_ms: Int
)

data class BatchUploadMetadata(
    val trip_id: String,
    val start_at: String,
    val end_at: String?,
    val app_version: String,
    val model_version: String,
    val driver_mode: String,
    val runtime_mode: String,
    val strong_alert_enabled: Boolean,
    val upload_consent: Boolean
)

data class BatchUploadWindow(
    val window_id: String,
    val captured_at: String,
    val timestamp_ms: Long,
    val local_risk_probability: Double?,
    val local_safety_risk_score: Double?,
    val server_request_sent: Boolean,
    val server_response_received: Boolean,
    val server_risk_probability: Double?,
    val server_safety_risk_score: Double?,
    val server_rest_need_score: Double?,
    val advisory_level: String,
    val voice_alert_allowed: Boolean,
    val alert_delivered: Boolean,
    val alert_delivery_type: String,
    val suppressed_reason: String?,
    val latitude: Double?,
    val longitude: Double?,
    val speed_mps: Double?,
    val speed_source: String?,
    val location_accuracy_m: Float?,
    val driving_event_type: String?,
    val driving_event_severity: Double?,
    val speed_delta_mps: Double?,
    val speed_delta_seconds: Double?,
    val gps_based_event: Boolean
)

data class BatchUploadRequest(
    val metadata: BatchUploadMetadata,
    val windows: List<BatchUploadWindow>
)

data class BatchUploadResponse(
    val status: String,
    val uploaded_count: Int? = null
)

/**
 * Optional post-drive upload API. Driving-time analysis remains fully local.
 */
interface InferenceApiService {
    @POST("/api/v1/trips/batch/upload")
    suspend fun uploadTripBatch(
        @Body request: BatchUploadRequest
    ): Response<BatchUploadResponse>
}

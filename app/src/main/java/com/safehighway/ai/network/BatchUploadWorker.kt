package com.safehighway.ai.network

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.safehighway.ai.data.AppDatabase
import com.safehighway.ai.data.entity.InferenceWindowEntity
import com.safehighway.ai.data.entity.TripEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BatchUploadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    private val database = AppDatabase.getDatabase(context)
    private val client = BatchUploadClient()

    override suspend fun doWork(): Result {
        val pendingTrips = database.tripDao().getTripsPendingBatchUpload()
        if (pendingTrips.isEmpty()) return Result.success()

        var anyFailed = false
        pendingTrips.forEach { trip ->
            val windows = database.inferenceWindowDao().getWindowsByTrip(trip.tripId)
            val uploaded = client.uploadTripBatch(toRequest(trip, windows))
            if (uploaded) {
                database.tripDao().markBatchUploaded(trip.tripId, nowText())
            } else {
                anyFailed = true
            }
        }
        return if (anyFailed) Result.retry() else Result.success()
    }

    private fun toRequest(trip: TripEntity, windows: List<InferenceWindowEntity>): BatchUploadRequest {
        return BatchUploadRequest(
            metadata = BatchUploadMetadata(
                trip_id = trip.tripId,
                start_at = trip.startAt,
                end_at = trip.endAt,
                app_version = trip.appVersion,
                model_version = trip.localModelVersion,
                driver_mode = trip.driverMode,
                runtime_mode = trip.runtimeMode,
                strong_alert_enabled = trip.strongAlertEnabled == 1,
                upload_consent = trip.uploadConsent == 1
            ),
            windows = windows.map { window ->
                BatchUploadWindow(
                    window_id = window.windowId,
                    captured_at = window.capturedAt,
                    timestamp_ms = window.timestampMs,
                    local_risk_probability = window.localRiskProbability,
                    local_safety_risk_score = window.localSafetyRiskScore,
                    server_request_sent = window.serverRequestSent == 1,
                    server_response_received = window.serverResponseReceived == 1,
                    server_risk_probability = window.serverRiskProbability,
                    server_safety_risk_score = window.serverSafetyRiskScore,
                    server_rest_need_score = window.serverRestNeedScore,
                    advisory_level = window.advisoryLevel,
                    voice_alert_allowed = window.voiceAlertAllowed == 1,
                    alert_delivered = window.alertDelivered == 1,
                    alert_delivery_type = window.alertDeliveryType,
                    suppressed_reason = window.suppressedReason,
                    latitude = window.latitude,
                    longitude = window.longitude,
                    speed_mps = window.speedMps,
                    speed_source = window.speedSource,
                    location_accuracy_m = window.locationAccuracyM,
                    driving_event_type = window.drivingEventType,
                    driving_event_severity = window.drivingEventSeverity,
                    speed_delta_mps = window.speedDeltaMps,
                    speed_delta_seconds = window.speedDeltaSeconds,
                    gps_based_event = window.gpsBasedEvent == 1
                )
            }
        )
    }

    private fun nowText(): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
    }
}

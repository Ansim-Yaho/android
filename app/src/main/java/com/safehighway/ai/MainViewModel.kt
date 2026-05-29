package com.safehighway.ai

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.safehighway.ai.data.AppDatabase
import com.safehighway.ai.data.UserSettingsRepository
import com.safehighway.ai.data.entity.InferenceWindowEntity
import com.safehighway.ai.data.entity.TripEntity
import com.safehighway.ai.data.entity.TripReportEntity
import com.safehighway.ai.policy.RestNeedInputs
import com.safehighway.ai.policy.RestNeedPolicy
import com.safehighway.ai.sensor.SensorCollectorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val tag = "MainViewModel"

    private val database = AppDatabase.getDatabase(application)
    private val settingsRepository = UserSettingsRepository(application)
    private var observedTripId: String? = null

    private val _isMonitoringActive = MutableStateFlow(false)
    val isMonitoringActive: StateFlow<Boolean> = _isMonitoringActive.asStateFlow()

    private val _currentTripId = MutableStateFlow<String?>(null)
    val currentTripId: StateFlow<String?> = _currentTripId.asStateFlow()

    private val _riskCandidateCount = MutableStateFlow(0)
    val riskCandidateCount: StateFlow<Int> = _riskCandidateCount.asStateFlow()

    private val _detectedWindows = MutableStateFlow<List<InferenceWindowEntity>>(emptyList())
    val detectedWindows: StateFlow<List<InferenceWindowEntity>> = _detectedWindows.asStateFlow()

    private val _finalTripReport = MutableStateFlow<TripReportEntity?>(null)
    val finalTripReport: StateFlow<TripReportEntity?> = _finalTripReport.asStateFlow()

    private val _recentTripReports = MutableStateFlow<List<TripReportEntity>>(emptyList())
    val recentTripReports: StateFlow<List<TripReportEntity>> = _recentTripReports.asStateFlow()

    private val _selectedReportWindows = MutableStateFlow<List<InferenceWindowEntity>>(emptyList())
    val selectedReportWindows: StateFlow<List<InferenceWindowEntity>> = _selectedReportWindows.asStateFlow()

    init {
        refreshRecentReports(showLatestAsCurrent = true)
        syncWithForegroundServiceState()
    }

    fun startMonitoring() {
        if (_isMonitoringActive.value) return
        val settings = settingsRepository.get()
        if (settings.monitoringServiceActive && settings.activeTripId != null) {
            syncWithForegroundServiceState()
            return
        }
        if (!settings.backgroundMonitoringEnabled) {
            _isMonitoringActive.value = false
            return
        }

        val tripId = "TRIP_${System.currentTimeMillis()}"
        settingsRepository.updateServiceState(tripId, 0)
        _currentTripId.value = tripId
        _isMonitoringActive.value = true
        _riskCandidateCount.value = 0
        _detectedWindows.value = emptyList()
        _finalTripReport.value = null

        viewModelScope.launch(Dispatchers.IO) {
            val timestamp = formatTimestamp(System.currentTimeMillis())
            val tripEntity = TripEntity(
                tripId = tripId,
                startAt = timestamp,
                endAt = null,
                runtimeMode = "LOCAL_ONLY",
                onlineInferenceEnabled = 0,
                softNoticeEnabled = if (settings.softNoticeEnabled) 1 else 0,
                uploadConsent = if (settings.uploadConsent) 1 else 0,
                appVersion = "1.4.0",
                localModelVersion = "0.2.0-binary-risk",
                serverModelVersionLast = null,
                createdAt = timestamp
            )
            database.tripDao().insertTrip(tripEntity)

            if (!startCollectorService(tripId)) {
                settingsRepository.clearActiveMonitoring()
                _isMonitoringActive.value = false
                _currentTripId.value = null
                return@launch
            }

            observeLocalInferenceWindows(tripId)
        }
    }

    fun stopMonitoring() {
        val context = getApplication<Application>().applicationContext
        val tripId = _currentTripId.value ?: return
        _isMonitoringActive.value = false
        settingsRepository.clearActiveMonitoring()
        context.stopService(Intent(context, SensorCollectorService::class.java))

        viewModelScope.launch(Dispatchers.IO) {
            val timestamp = formatTimestamp(System.currentTimeMillis())
            database.tripDao().terminateTrip(tripId, timestamp)

            val windows = database.inferenceWindowDao().getWindowsByTrip(tripId)
            if (windows.isNotEmpty()) {
                val validScores = windows.mapNotNull { it.localSafetyRiskScore }
                val avgScore = if (validScores.isNotEmpty()) validScores.average() else 0.0
                val maxScore = validScores.maxOrNull() ?: 0.0
                val riskCandidateCount = windows.count { (it.localSafetyRiskScore ?: -1.0) >= RISK_SCORE_THRESHOLD }
                val strongAlertCandidateCount = database.inferenceWindowDao().getStrongAlertCandidateCount(tripId)
                val startMs = windows.firstOrNull()?.timestampMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
                val endMs = windows.lastOrNull()?.timestampMs?.takeIf { it > 0L } ?: startMs
                val durationMinutes = (endMs - startMs).coerceAtLeast(0L) / 60000.0
                val recentRiskCount = windows.count {
                    it.timestampMs >= endMs - TEN_MINUTES_MS && (it.localSafetyRiskScore ?: -1.0) >= RISK_SCORE_THRESHOLD
                }
                val restNeedScore = RestNeedPolicy.calculate(
                    RestNeedInputs(
                        continuousDrivingMinutes = durationMinutes,
                        timestampMs = endMs,
                        recentRiskEventCount10m = recentRiskCount,
                        riskProbabilityEma = riskProbabilityEma(windows)
                    )
                ).restNeedScore

                val reportEntity = TripReportEntity(
                    reportId = "REP_${UUID.randomUUID()}",
                    tripId = tripId,
                    avgSafetyRiskScore = avgScore,
                    maxSafetyRiskScore = maxScore,
                    riskCandidateCount = riskCandidateCount,
                    strongAlertCandidateCount = strongAlertCandidateCount,
                    strongAlertDeliveredCount = 0,
                    softNoticeCount = windows.count { it.alertDeliveryType == "STATUS_BAR" },
                    restNeedScoreMax = restNeedScore,
                    createdAt = timestamp
                )
                database.tripReportDao().insertReport(reportEntity)
                _finalTripReport.value = reportEntity
                _selectedReportWindows.value = windows
                refreshRecentReports(showLatestAsCurrent = false)
            }
            _currentTripId.value = null
            observedTripId = null
        }
    }

    fun refreshRecentReports(showLatestAsCurrent: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val reports = database.tripReportDao().getRecentReports()
            _recentTripReports.value = reports
            if (showLatestAsCurrent && !_isMonitoringActive.value && _finalTripReport.value == null) {
                reports.firstOrNull()?.let { report ->
                    _finalTripReport.value = report
                    _selectedReportWindows.value = database.inferenceWindowDao().getWindowsByTrip(report.tripId)
                }
            }
        }
    }

    fun selectTripReport(report: TripReportEntity) {
        _finalTripReport.value = report
        viewModelScope.launch(Dispatchers.IO) {
            _selectedReportWindows.value = database.inferenceWindowDao().getWindowsByTrip(report.tripId)
        }
    }

    private fun observeLocalInferenceWindows(tripId: String) {
        if (observedTripId == tripId) return
        observedTripId = tripId
        viewModelScope.launch(Dispatchers.IO) {
            try {
                while (_isMonitoringActive.value && _currentTripId.value == tripId) {
                    val currentWindows = database.inferenceWindowDao().getWindowsByTrip(tripId)
                    _detectedWindows.value = currentWindows
                    _riskCandidateCount.value = currentWindows.count { (it.localSafetyRiskScore ?: -1.0) >= RISK_SCORE_THRESHOLD }
                    delay(UI_REFRESH_INTERVAL_MS)
                }
            } finally {
                if (observedTripId == tripId) observedTripId = null
            }
        }
    }

    fun syncWithForegroundServiceState() {
        val settings = settingsRepository.get()
        val activeTripId = settings.activeTripId ?: return
        if (!settings.monitoringServiceActive) return
        if (System.currentTimeMillis() - settings.serviceHeartbeatMs > STALE_SERVICE_HEARTBEAT_MS) {
            settingsRepository.clearActiveMonitoring()
            return
        }
        _currentTripId.value = activeTripId
        _isMonitoringActive.value = true
        _finalTripReport.value = null
        _riskCandidateCount.value = 0
        if (startCollectorService(activeTripId)) {
            observeLocalInferenceWindows(activeTripId)
        } else {
            settingsRepository.clearActiveMonitoring()
            _isMonitoringActive.value = false
            _currentTripId.value = null
        }
    }

    private fun startCollectorService(tripId: String): Boolean {
        val context = getApplication<Application>().applicationContext
        return try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, SensorCollectorService::class.java).apply {
                    putExtra("EXTRA_TRIP_ID", tripId)
                }
            )
            true
        } catch (e: Exception) {
            Log.e(tag, "Failed to start sensor foreground service: ${e.message}", e)
            false
        }
    }

    private fun riskProbabilityEma(windows: List<InferenceWindowEntity>): Double {
        val probabilities = windows.mapNotNull { it.localRiskProbability }
        if (probabilities.isEmpty()) return 0.0
        var ema = probabilities.first()
        probabilities.forEach { probability ->
            ema = 0.3 * probability + 0.7 * ema
        }
        return ema
    }

    private fun formatTimestamp(timestampMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
    }

    companion object {
        private const val RISK_SCORE_THRESHOLD = 75.0
        private const val TEN_MINUTES_MS = 10L * 60L * 1000L
        private const val UI_REFRESH_INTERVAL_MS = 1000L
        private const val STALE_SERVICE_HEARTBEAT_MS = 10L * 60L * 1000L
    }
}

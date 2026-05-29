package com.safehighway.ai.data

import android.content.Context

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val runtimePermissionPromptShown: Boolean = false,
    val activeTripId: String? = null,
    val monitoringServiceActive: Boolean = false,
    val serviceWindowCount: Int = 0,
    val serviceHeartbeatMs: Long = 0L,
    val backgroundMonitoringEnabled: Boolean = true,
    val serverRealtimeInferenceEnabled: Boolean = false,
    val softNoticeEnabled: Boolean = true,
    val uploadConsent: Boolean = false
)

class UserSettingsRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(): UserSettings {
        return UserSettings(
            onboardingCompleted = preferences.getBoolean(KEY_ONBOARDING_COMPLETED, false),
            runtimePermissionPromptShown = preferences.getBoolean(KEY_RUNTIME_PERMISSION_PROMPT_SHOWN, false),
            activeTripId = preferences.getString(KEY_ACTIVE_TRIP_ID, null),
            monitoringServiceActive = preferences.getBoolean(KEY_MONITORING_SERVICE_ACTIVE, false),
            serviceWindowCount = preferences.getInt(KEY_SERVICE_WINDOW_COUNT, 0),
            serviceHeartbeatMs = preferences.getLong(KEY_SERVICE_HEARTBEAT_MS, 0L),
            backgroundMonitoringEnabled = preferences.getBoolean(KEY_BACKGROUND_MONITORING, true),
            serverRealtimeInferenceEnabled = false,
            softNoticeEnabled = preferences.getBoolean(KEY_SOFT_NOTICE, true),
            uploadConsent = preferences.getBoolean(KEY_UPLOAD_CONSENT, false)
        )
    }

    fun completeOnboarding(uploadConsent: Boolean) {
        preferences.edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, true)
            .putBoolean(KEY_UPLOAD_CONSENT, uploadConsent)
            .apply()
    }

    fun setRuntimePermissionPromptShown(value: Boolean) {
        preferences.edit().putBoolean(KEY_RUNTIME_PERMISSION_PROMPT_SHOWN, value).apply()
    }

    fun setActiveTripId(value: String?) {
        preferences.edit().putString(KEY_ACTIVE_TRIP_ID, value).apply()
    }

    fun updateServiceState(activeTripId: String, windowCount: Int) {
        preferences.edit()
            .putString(KEY_ACTIVE_TRIP_ID, activeTripId)
            .putBoolean(KEY_MONITORING_SERVICE_ACTIVE, true)
            .putInt(KEY_SERVICE_WINDOW_COUNT, windowCount)
            .putLong(KEY_SERVICE_HEARTBEAT_MS, System.currentTimeMillis())
            .apply()
    }

    fun clearActiveMonitoring() {
        preferences.edit()
            .remove(KEY_ACTIVE_TRIP_ID)
            .putBoolean(KEY_MONITORING_SERVICE_ACTIVE, false)
            .putInt(KEY_SERVICE_WINDOW_COUNT, 0)
            .putLong(KEY_SERVICE_HEARTBEAT_MS, 0L)
            .apply()
    }

    fun setBackgroundMonitoringEnabled(value: Boolean) {
        preferences.edit().putBoolean(KEY_BACKGROUND_MONITORING, value).apply()
    }

    fun setServerRealtimeInferenceEnabled(value: Boolean) {
        preferences.edit().putBoolean(KEY_SERVER_REALTIME, false).apply()
    }

    fun setSoftNoticeEnabled(value: Boolean) {
        preferences.edit().putBoolean(KEY_SOFT_NOTICE, value).apply()
    }

    fun setUploadConsent(value: Boolean) {
        preferences.edit().putBoolean(KEY_UPLOAD_CONSENT, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "safehighway_user_settings"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_RUNTIME_PERMISSION_PROMPT_SHOWN = "runtime_permission_prompt_shown"
        private const val KEY_ACTIVE_TRIP_ID = "active_trip_id"
        private const val KEY_MONITORING_SERVICE_ACTIVE = "monitoring_service_active"
        private const val KEY_SERVICE_WINDOW_COUNT = "service_window_count"
        private const val KEY_SERVICE_HEARTBEAT_MS = "service_heartbeat_ms"
        private const val KEY_BACKGROUND_MONITORING = "background_monitoring_enabled"
        private const val KEY_SERVER_REALTIME = "server_realtime_inference_enabled"
        private const val KEY_SOFT_NOTICE = "soft_notice_enabled"
        private const val KEY_UPLOAD_CONSENT = "upload_consent"
    }
}

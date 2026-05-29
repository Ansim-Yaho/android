package com.safehighway.ai.sensor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.safehighway.ai.MainActivity
import com.safehighway.ai.classifier.LocalInferenceResult
import com.safehighway.ai.classifier.TfliteSafetyClassifier
import com.safehighway.ai.data.AppDatabase
import com.safehighway.ai.data.UserSettingsRepository
import com.safehighway.ai.data.entity.InferenceWindowEntity
import com.safehighway.ai.network.InferenceResponseData
import com.safehighway.ai.policy.AlertLevel
import com.safehighway.ai.policy.DrivingEventCandidate
import com.safehighway.ai.policy.DrivingEventDetector
import com.safehighway.ai.policy.RawInferenceData
import com.safehighway.ai.policy.RuntimeAlertPolicyEngine
import com.safehighway.ai.policy.RuntimeConfig
import com.safehighway.ai.policy.RuntimeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

class SensorCollectorService : Service(), SensorEventListener, LocationListener {

    private val tag = "SensorCollectorService"

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null
    private var rotationVectorSensor: Sensor? = null
    private var locationManager: LocationManager? = null

    private val ringBuffer = SensorRingBuffer()
    private val serviceScope = CoroutineScope(Dispatchers.Default)

    private lateinit var database: AppDatabase
    private lateinit var classifier: TfliteSafetyClassifier
    private lateinit var policyEngine: RuntimeAlertPolicyEngine
    private lateinit var settingsRepository: UserSettingsRepository
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var fusedLocationCallback: LocationCallback? = null

    private var currentTripId: String = "TRIP_DEFAULT"
    private var lastAccelData = FloatArray(3)
    private var lastGyroData = FloatArray(3)
    private var lastBufferPushTime = 0L
    private var lastInferenceTime = 0L
    private var hasAccelData = false
    private var hasGyroData = false
    private val gravityEstimate = FloatArray(3)
    private var hasGravityEstimate = false
    private var latestLocation: Location? = null
    private var latestSpeedMps: Double? = null
    private var latestSpeedSource: String? = null
    private var latestBearingDegrees: Double? = null
    private var latestBearingSource: String? = null
    private var latestDeviceHeadingDegrees: Double? = null
    private var previousLocationForSpeed: Location? = null
    private var previousSpeedMps: Double? = null
    private var previousSpeedTimestampMs: Long? = null
    private var previousBearingDegrees: Double? = null
    private var previousBearingTimestampMs: Long? = null
    private var lastCalibratedRiskScore: Double? = null
    private var softNoticeEnabled = true
    private var sensorsRegistered = false
    private var fusedLocationRegistered = false
    private var windowCount = 0
    private var serviceStartedAtMs = 0L

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        database = AppDatabase.getDatabase(applicationContext)
        classifier = TfliteSafetyClassifier(applicationContext)
        settingsRepository = UserSettingsRepository(applicationContext)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        val settings = settingsRepository.get()
        softNoticeEnabled = settings.softNoticeEnabled
        policyEngine = RuntimeAlertPolicyEngine(
            RuntimeConfig(
                runtimeMode = RuntimeMode.LOCAL_ONLY,
                serverRealtimeInferenceEnabled = false,
                softNoticeEnabled = settings.softNoticeEnabled,
                strongAlertEnabled = false
            )
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_MONITORING) {
            settingsRepository.clearActiveMonitoring()
            stopSelf()
            return START_NOT_STICKY
        }
        currentTripId = intent?.getStringExtra("EXTRA_TRIP_ID")
            ?: settingsRepository.get().activeTripId
            ?: "TRIP_${System.currentTimeMillis()}"
        if (serviceStartedAtMs == 0L) {
            serviceStartedAtMs = System.currentTimeMillis()
        }
        settingsRepository.updateServiceState(currentTripId, windowCount)

        createNotificationChannel()
        if (!startSensorForeground(NotificationState(status = "버퍼 준비 중"))) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!sensorsRegistered) {
            accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            gyroscope?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            rotationVectorSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            sensorsRegistered = true
        }
        startLocationUpdatesIfPermitted()

        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                updateDeviceHeadingFromRotationVector(event.values)
                return
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                System.arraycopy(event.values, 0, lastAccelData, 0, 3)
                hasAccelData = true
            }
            Sensor.TYPE_ACCELEROMETER -> {
                updateLinearAccelerationFromRawAccelerometer(event.values)
                hasAccelData = true
            }
            Sensor.TYPE_GYROSCOPE -> {
                System.arraycopy(event.values, 0, lastGyroData, 0, 3)
                hasGyroData = true
            }
        }

        val currentTime = System.currentTimeMillis()
        if (!hasAccelData || !hasGyroData) return
        if (currentTime - lastBufferPushTime < SAMPLING_INTERVAL_MS) return

        lastBufferPushTime = currentTime
        ringBuffer.addSample(
            SensorSample(
                ax = lastAccelData[0],
                ay = lastAccelData[1],
                az = lastAccelData[2],
                gx = lastGyroData[0],
                gy = lastGyroData[1],
                gz = lastGyroData[2]
            )
        )

        if (!ringBuffer.isFull() || currentTime - lastInferenceTime < INFERENCE_INTERVAL_MS) return

        lastInferenceTime = currentTime
        val features = ringBuffer.getFlattenedFeatures()
        val latestSample = SensorSample(
            ax = lastAccelData[0],
            ay = lastAccelData[1],
            az = lastAccelData[2],
            gx = lastGyroData[0],
            gy = lastGyroData[1],
            gz = lastGyroData[2]
        )

        serviceScope.launch(Dispatchers.IO) {
            persistInferenceWindow(features, latestSample, currentTime)
        }
    }

    private fun updateLinearAccelerationFromRawAccelerometer(values: FloatArray) {
        if (!hasGravityEstimate) {
            System.arraycopy(values, 0, gravityEstimate, 0, 3)
            hasGravityEstimate = true
        }
        for (index in 0 until 3) {
            gravityEstimate[index] = GRAVITY_FILTER_ALPHA * gravityEstimate[index] +
                (1.0f - GRAVITY_FILTER_ALPHA) * values[index]
            lastAccelData[index] = values[index] - gravityEstimate[index]
        }
    }

    private fun updateDeviceHeadingFromRotationVector(values: FloatArray) {
        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        val magneticHeading = Math.toDegrees(orientation[0].toDouble())
        val trueNorthHeading = normalizeBearing(magneticHeading + geomagneticDeclinationDegrees())
        latestDeviceHeadingDegrees = smoothDeviceHeading(trueNorthHeading)
    }

    private fun geomagneticDeclinationDegrees(): Double {
        val location = latestLocation ?: return 0.0
        return try {
            GeomagneticField(
                location.latitude.toFloat(),
                location.longitude.toFloat(),
                location.altitude.toFloat(),
                location.time
            ).declination.toDouble()
        } catch (e: Exception) {
            0.0
        }
    }

    private suspend fun persistInferenceWindow(
        features: FloatArray,
        latestSample: SensorSample,
        currentTime: Long
    ) {
        val speedMps = latestSpeedMps
        val eventCandidate = DrivingEventDetector.detect(
            sample = latestSample,
            speedMps = speedMps,
            timestampMs = currentTime,
            previousSpeedMps = previousSpeedMps,
            previousSpeedTimestampMs = previousSpeedTimestampMs,
            bearingDegrees = latestBearingDegrees,
            previousBearingDegrees = previousBearingDegrees,
            previousBearingTimestampMs = previousBearingTimestampMs
        )
        if (speedMps != null) {
            previousSpeedMps = speedMps
            previousSpeedTimestampMs = currentTime
        }
        latestBearingDegrees?.let { bearing ->
            previousBearingDegrees = bearing
            previousBearingTimestampMs = currentTime
        }

        val rawLocalResult = classifier.executeLocalInference(features)
        val windowId = UUID.randomUUID().toString()
        val capturedAt = formatTimestamp(currentTime)
        val runtimeMode = currentRuntimeModeName()

        if (!rawLocalResult.isValid) {
            val fallbackScore = heuristicFallbackScore(latestSample, eventCandidate)
            val fallbackResult = LocalInferenceResult(
                riskProbabilityLocal = fallbackScore / 100.0,
                safetyRiskScoreLocal = fallbackScore,
                modelVersion = "${rawLocalResult.modelVersion}-heuristic-fallback",
                isValid = true,
                errorMessage = rawLocalResult.errorMessage
            )
            val entity = buildWindowEntity(
                windowId = windowId,
                capturedAt = capturedAt,
                currentTime = currentTime,
                latestSample = latestSample,
                localResult = fallbackResult,
                serverResult = null,
                eventCandidate = eventCandidate,
                decisionFields = DecisionFields(
                    advisoryLevel = AlertLevel.SILENT.name,
                    voiceAlertAllowed = 0,
                    alertDelivered = 0,
                    alertDeliveryType = "NONE",
                    suppressedReason = "TFLITE_UNAVAILABLE_HEURISTIC_FALLBACK: ${rawLocalResult.errorMessage ?: "unknown"}"
                ),
                runtimeMode = runtimeMode
            )
            database.inferenceWindowDao().insertWindow(entity)
            windowCount += 1
            settingsRepository.updateServiceState(currentTripId, windowCount)
            updateForegroundNotification(entity, "대체 점수 기록 중")
            Log.e(tag, "TFLite unavailable. Saved heuristic fallback score instead. reason=${rawLocalResult.errorMessage}")
            return
        }

        val localResult = calibrateLocalScore(rawLocalResult, latestSample, eventCandidate)
        val serverResult: InferenceResponseData? = null

        val rawCandidateLevel = inferCandidateLevel(serverResult, localResult.safetyRiskScoreLocal)
        val rawData = RawInferenceData(
            localSafetyRiskScore = localResult.safetyRiskScoreLocal.toFloat(),
            serverSafetyRiskScore = (serverResult?.safety_risk_score_server ?: localResult.safetyRiskScoreLocal).toFloat(),
            serverRestNeedScore = (serverResult?.rest_need_score_server ?: 0.0).toFloat(),
            rawAlertCandidateLevel = rawCandidateLevel,
            messageTemplateId = if (rawCandidateLevel == AlertLevel.SOFT_NOTICE) "T_SOFT_01" else null,
            messagePreview = if (rawCandidateLevel == AlertLevel.SOFT_NOTICE) {
                "위험 후보 구간이 감지되었습니다. 운행 후 리포트에서 확인하세요."
            } else {
                null
            }
        )
        val decision = policyEngine.evaluatePolicyGate(rawData)
        maybeShowSoftNotice(decision.alertDeliveryType, decision.messagePreview)

        val entity = buildWindowEntity(
            windowId = windowId,
            capturedAt = capturedAt,
            currentTime = currentTime,
            latestSample = latestSample,
            localResult = localResult,
            serverResult = serverResult,
            eventCandidate = eventCandidate,
            decisionFields = DecisionFields(
                advisoryLevel = decision.advisoryLevel,
                voiceAlertAllowed = decision.voiceAlertAllowed,
                alertDelivered = decision.alertDelivered,
                alertDeliveryType = decision.alertDeliveryType,
                suppressedReason = decision.suppressedReason
            ),
            runtimeMode = runtimeMode
        )
        database.inferenceWindowDao().insertWindow(entity)
        windowCount += 1
        settingsRepository.updateServiceState(currentTripId, windowCount)
        updateForegroundNotification(entity, "수집 중")
        Log.d(
            tag,
            "Saved local inference window. score=${localResult.safetyRiskScoreLocal}, speed=${entity.speedMps}, speedSource=${entity.speedSource}, bearing=${entity.bearingDegrees}, bearingSource=${entity.bearingSource}, event=${eventCandidate.eventType}"
        )
    }

    private fun buildWindowEntity(
        windowId: String,
        capturedAt: String,
        currentTime: Long,
        latestSample: SensorSample,
        localResult: LocalInferenceResult,
        serverResult: InferenceResponseData?,
        eventCandidate: DrivingEventCandidate,
        decisionFields: DecisionFields,
        runtimeMode: String
    ): InferenceWindowEntity {
        val hasValidLocalResult = localResult.isValid
        return InferenceWindowEntity(
            windowId = windowId,
            tripId = currentTripId,
            capturedAt = capturedAt,
            timestampMs = currentTime,
            accelX = latestSample.ax,
            accelY = latestSample.ay,
            accelZ = latestSample.az,
            gyroX = latestSample.gx,
            gyroY = latestSample.gy,
            gyroZ = latestSample.gz,
            accelNorm = latestSample.accelNorm,
            gyroNorm = latestSample.gyroNorm,
            runtimeMode = runtimeMode,
            localModelVersion = localResult.modelVersion,
            featureVectorJson = "",
            localRiskProbability = if (hasValidLocalResult) localResult.riskProbabilityLocal else null,
            localSafetyRiskScore = if (hasValidLocalResult) localResult.safetyRiskScoreLocal else null,
            serverRequestSent = 0,
            serverResponseReceived = if (serverResult != null) 1 else 0,
            serverRiskProbability = serverResult?.risk_probability_server,
            serverSafetyRiskScore = serverResult?.safety_risk_score_server,
            serverRestNeedScore = serverResult?.rest_need_score_server,
            serverLatencyMs = serverResult?.latency_ms,
            advisoryLevel = decisionFields.advisoryLevel,
            voiceAlertAllowed = decisionFields.voiceAlertAllowed,
            alertDelivered = decisionFields.alertDelivered,
            alertDeliveryType = decisionFields.alertDeliveryType,
            suppressedReason = decisionFields.suppressedReason,
            latitude = latestLocation?.latitude,
            longitude = latestLocation?.longitude,
            speedMps = latestSpeedMps,
            speedSource = latestSpeedSource,
            bearingDegrees = latestBearingDegrees,
            bearingSource = latestBearingSource,
            locationAccuracyM = latestLocation?.takeIf { it.hasAccuracy() }?.accuracy,
            drivingEventType = eventCandidate.eventType,
            drivingEventSeverity = eventCandidate.severity,
            speedDeltaMps = eventCandidate.speedDeltaMps,
            speedDeltaSeconds = eventCandidate.speedDeltaSeconds,
            gpsBasedEvent = if (eventCandidate.gpsBased) 1 else 0
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onLocationChanged(location: Location) {
        latestLocation = location
        updateSpeedFromLocation(location)
    }

    @Deprecated("Deprecated in Android SDK")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) = Unit

    override fun onTaskRemoved(rootIntent: Intent?) {
        updateNotification(
            createNotification(
                NotificationState(
                    status = "백그라운드 기록 중",
                    detail = "최근 앱에서 지워도 foreground service가 가능한 범위에서 계속 기록합니다."
                )
            )
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        if (sensorsRegistered) {
            sensorManager.unregisterListener(this)
            sensorsRegistered = false
        }
        stopFusedLocationUpdates()
        locationManager?.removeUpdates(this)
        classifier.closeClassifier()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun inferCandidateLevel(serverResult: InferenceResponseData?, localSafetyRiskScore: Double): AlertLevel {
        return when (serverResult?.alert_candidate_level) {
            AlertLevel.SOFT_NOTICE.name -> AlertLevel.SOFT_NOTICE
            AlertLevel.STRONG_ALERT_CANDIDATE.name -> AlertLevel.STRONG_ALERT_CANDIDATE
            AlertLevel.STRONG_ALERT_DELIVERED.name -> AlertLevel.STRONG_ALERT_CANDIDATE
            AlertLevel.SILENT.name -> AlertLevel.SILENT
            else -> if (localSafetyRiskScore >= LOCAL_STRONG_CANDIDATE_THRESHOLD) {
                AlertLevel.STRONG_ALERT_CANDIDATE
            } else {
                AlertLevel.SILENT
            }
        }
    }

    private fun currentRuntimeModeName(): String {
        return RuntimeMode.LOCAL_ONLY.name
    }

    private fun maybeShowSoftNotice(alertDeliveryType: String, message: String?) {
        if (!softNoticeEnabled || alertDeliveryType != "STATUS_BAR") return
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SafeHighway AI")
            .setContentText(message ?: "위험 후보 구간이 감지되었습니다. 운행 후 리포트에서 확인하세요.")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(SOFT_NOTICE_NOTIFICATION_ID, notification)
    }

    private fun updateForegroundNotification(entity: InferenceWindowEntity, status: String) {
        val scoreText = entity.localSafetyRiskScore?.let { "${formatScore(it)}점" } ?: "AI 실패"
        val speedText = entity.speedMps?.let { "${formatScore(it * 3.6)}km/h" } ?: "GPS 없음"
        val eventText = entity.drivingEventType?.let { eventLabel(it) } ?: "이벤트 없음"
        val bearingText = entity.bearingDegrees?.let { "${directionLabel(it)} ${formatScore(it)}°" }
        val detail = if (entity.localSafetyRiskScore == null && entity.suppressedReason != null) {
            "AI 실패 · ${entity.suppressedReason.take(120)} · $speedText · window ${windowCount}개"
        } else {
            null
        }
        updateNotification(
            createNotification(
                NotificationState(
                    status = status,
                    score = scoreText,
                    speed = speedText,
                    bearing = bearingText,
                    event = eventText,
                    windowCount = windowCount,
                    detail = detail
                )
            )
        )
    }

    private fun updateNotification(notification: Notification) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    private fun startSensorForeground(state: NotificationState): Boolean {
        val type = if (canStartLocationForeground()) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, createNotification(state), type)
            true
        } catch (e: Exception) {
            Log.e(tag, "startForeground failed: ${e.message}", e)
            false
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val serviceChannel = NotificationChannel(
            CHANNEL_ID,
            "SafeHighway AI 주행 모니터링",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(serviceChannel)
    }

    private fun createNotification(state: NotificationState): Notification {
        val headline = listOfNotNull(
            state.speed,
            state.bearing,
            state.score?.let { "AI $it" }
        ).joinToString("  |  ").ifEmpty { "센서 버퍼 준비 중" }
        val detail = state.detail ?: listOfNotNull(
            state.event,
            state.windowCount?.let { "저장 window ${it}개" },
            "로컬 AI 전용"
        ).joinToString("  |  ")

        val pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            pendingIntentFlags
        )
        val stopIntent = Intent(this, SensorCollectorService::class.java).apply {
            action = ACTION_STOP_MONITORING
        }
        val stopIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            stopIntentFlags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(headline)
            .setContentText(detail)
            .setStyle(
                NotificationCompat.InboxStyle()
                    .addLine("속도  ${state.speed ?: "GPS 대기"}")
                    .addLine("방향  ${state.bearing ?: "이동 방향 대기"}")
                    .addLine("AI    ${state.score ?: state.status}")
                    .addLine("상태  $detail")
            )
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(contentIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "종료", stopPendingIntent)
            .setSubText("로컬 AI · 주행 기록")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setColor(0xFF0B6E4F.toInt())
            .setWhen(serviceStartedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    private fun startLocationUpdatesIfPermitted() {
        val fineGranted = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarseGranted = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!fineGranted && !coarseGranted) {
            Log.w(tag, "Location permission missing. GPS fields will remain null.")
            return
        }

        try {
            startFusedLocationUpdates()
            val manager = locationManager ?: return
            val lastKnown = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (lastKnown != null) {
                latestLocation = lastKnown
                updateSpeedFromLocation(lastKnown)
            }
            if (fineGranted && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    LOCATION_MIN_TIME_MS,
                    LOCATION_MIN_DISTANCE_M,
                    this
                )
            }
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    LOCATION_MIN_TIME_MS,
                    LOCATION_MIN_DISTANCE_M,
                    this
                )
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to start location updates: ${e.message}", e)
        }
    }

    private fun startFusedLocationUpdates() {
        if (fusedLocationRegistered || !hasLocationPermission()) return
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_MIN_TIME_MS)
                .setMinUpdateIntervalMillis(500L)
                .setMinUpdateDistanceMeters(0.0f)
                .setWaitForAccurateLocation(false)
                .build()
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    result.lastLocation?.let { location ->
                        latestLocation = location
                        updateSpeedFromLocation(location)
                        Log.d(
                            tag,
                            "Fused location update: provider=${location.provider}, acc=${if (location.hasAccuracy()) location.accuracy else null}, speed=${if (location.hasSpeed()) location.speed else null}, bearing=${if (location.hasBearing()) location.bearing else null}"
                        )
                    }
                }
            }
            fusedLocationCallback = callback
            fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                if (location != null) {
                    latestLocation = location
                    updateSpeedFromLocation(location)
                }
            }
            fusedLocationClient.requestLocationUpdates(request, callback, mainLooper)
            fusedLocationRegistered = true
        } catch (e: SecurityException) {
            Log.e(tag, "Fused location permission denied: ${e.message}", e)
        } catch (e: Exception) {
            Log.e(tag, "Failed to start fused location updates: ${e.message}", e)
        }
    }

    private fun stopFusedLocationUpdates() {
        val callback = fusedLocationCallback ?: return
        fusedLocationClient.removeLocationUpdates(callback)
        fusedLocationCallback = null
        fusedLocationRegistered = false
    }

    private fun hasLocationPermission(): Boolean {
        return hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun canStartLocationForeground(): Boolean {
        if (!hasLocationPermission()) return false
        val manager = locationManager ?: return false
        return try {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        } catch (e: Exception) {
            false
        }
    }

    private fun eventLabel(eventType: String): String {
        return when (eventType) {
            "HARSH_BRAKING_CANDIDATE" -> "급감속 후보"
            "HARSH_ACCELERATION_CANDIDATE" -> "급가속 후보"
            "SHARP_TURN_CANDIDATE" -> "급회전 후보"
            "MOTION_SPIKE_CANDIDATE" -> "흔들림 후보"
            else -> eventType
        }
    }

    private fun updateSpeedFromLocation(location: Location) {
        val previous = previousLocationForSpeed
        val distanceM = previous?.distanceTo(location)?.toDouble()
        val providerSpeed = providerSpeedOrNull(location)
        if (previous != null && distanceM != null && isLikelyStationaryJitter(previous, location, distanceM, providerSpeed)) {
            setStationarySpeed()
        } else if (providerSpeed != null) {
            latestSpeedMps = smoothSpeed(providerSpeed)
            latestSpeedSource = "LOCATION_PROVIDER_SPEED"
        } else if (previous != null) {
            val deltaSeconds = elapsedSeconds(previous, location)
            if (deltaSeconds in 0.5..10.0) {
                val travelledM = distanceM ?: previous.distanceTo(location).toDouble()
                if (isUsableDistance(previous, location, travelledM)) {
                    val derivedSpeed = (travelledM / deltaSeconds).coerceIn(0.0, MAX_REASONABLE_SPEED_MPS)
                    latestSpeedMps = smoothSpeed(derivedSpeed)
                    latestSpeedSource = "LOCATION_DISTANCE_TIME"
                } else if (latestSpeedMps == null || travelledM <= stationaryRadius(previous, location)) {
                    setStationarySpeed()
                }
            }
        } else if (latestSpeedMps == null) {
            setStationarySpeed()
        }

        updateBearingFromLocation(previous, location)
        previousLocationForSpeed = location
    }

    private fun providerSpeedOrNull(location: Location): Double? {
        if (!location.hasSpeed()) return null
        if (location.hasAccuracy() && location.accuracy > MAX_SPEED_LOCATION_ACCURACY_M) return null
        val speed = location.speed.toDouble().coerceIn(0.0, MAX_REASONABLE_SPEED_MPS)
        if (location.hasSpeedAccuracy()) {
            val speedAccuracy = location.speedAccuracyMetersPerSecond
            if (speed < MIN_TRUSTED_PROVIDER_SPEED_MPS && speedAccuracy > STATIONARY_SPEED_ACCURACY_MPS) return null
            if (speedAccuracy > allowedSpeedAccuracy(speed)) return null
        } else if (speed < MIN_TRUSTED_PROVIDER_SPEED_MPS) {
            return null
        }
        return if (speed < MIN_TRUSTED_PROVIDER_SPEED_MPS) 0.0 else speed
    }

    private fun smoothSpeed(candidate: Double): Double {
        val previous = latestSpeedMps ?: return candidate
        if (abs(candidate - previous) < SPEED_JITTER_MPS) return previous
        return SPEED_SMOOTHING_ALPHA * candidate + (1.0 - SPEED_SMOOTHING_ALPHA) * previous
    }

    private fun elapsedSeconds(previous: Location, current: Location): Double {
        val elapsedNanos = current.elapsedRealtimeNanos - previous.elapsedRealtimeNanos
        if (elapsedNanos > 0L) return elapsedNanos / 1_000_000_000.0
        return (current.time - previous.time) / 1000.0
    }

    private fun isUsableDistance(previous: Location, current: Location, distanceM: Double): Boolean {
        val minDistance = maxOf(
            MIN_DISTANCE_FOR_DERIVED_SPEED_M,
            stationaryRadius(previous, current) * 1.15
        )
        return distanceM >= minDistance
    }

    private fun setStationarySpeed() {
        latestSpeedMps = 0.0
        latestSpeedSource = "LOCATION_STATIONARY"
    }

    private fun isLikelyStationaryJitter(
        previous: Location,
        current: Location,
        distanceM: Double,
        providerSpeed: Double?
    ): Boolean {
        val lowSpeed = providerSpeed == null || providerSpeed <= GPS_NOISE_SPEED_MPS
        return lowSpeed && distanceM <= stationaryRadius(previous, current)
    }

    private fun stationaryRadius(previous: Location, current: Location): Double {
        val previousAccuracy = previous.takeIf { it.hasAccuracy() }?.accuracy?.toDouble() ?: 0.0
        val currentAccuracy = current.takeIf { it.hasAccuracy() }?.accuracy?.toDouble() ?: 0.0
        return maxOf(
            STATIONARY_DISTANCE_M,
            currentAccuracy * CURRENT_ACCURACY_STATIONARY_RATIO,
            (previousAccuracy + currentAccuracy) * COMBINED_ACCURACY_STATIONARY_RATIO
        ).coerceAtMost(MAX_STATIONARY_RADIUS_M)
    }

    private fun allowedSpeedAccuracy(speedMps: Double): Double {
        return when {
            speedMps < LOW_SPEED_GATE_MPS -> STATIONARY_SPEED_ACCURACY_MPS
            speedMps < CITY_SPEED_GATE_MPS -> CITY_SPEED_ACCURACY_MPS
            else -> maxOf(HIGHWAY_SPEED_ACCURACY_MPS, speedMps * HIGHWAY_SPEED_ACCURACY_RATIO)
        }
    }

    private fun updateBearingFromLocation(previous: Location?, current: Location) {
        val speed = latestSpeedMps ?: 0.0
        if (speed < BEARING_MIN_SPEED_MPS) {
            val deviceHeading = latestDeviceHeadingDegrees
            if (deviceHeading != null) {
                latestBearingDegrees = deviceHeading
                latestBearingSource = "DEVICE_COMPASS_HEADING"
            } else {
                latestBearingDegrees = null
                latestBearingSource = "LOCATION_BEARING_WAITING_FOR_MOVEMENT"
            }
            return
        }
        val providerBearing = providerBearingOrNull(current, speed)
        if (providerBearing != null) {
            latestBearingDegrees = smoothBearing(providerBearing)
            latestBearingSource = "LOCATION_PROVIDER_BEARING"
            return
        }
        if (previous != null && speed >= BEARING_MIN_SPEED_MPS) {
            val distanceM = previous.distanceTo(current).toDouble()
            if (isUsableBearingDistance(current, distanceM)) {
                latestBearingDegrees = smoothBearing(normalizeBearing(previous.bearingTo(current).toDouble()))
                latestBearingSource = "LOCATION_BEARING_TO"
            }
        }
    }

    private fun providerBearingOrNull(location: Location, speedMps: Double): Double? {
        if (!location.hasBearing()) return null
        if (speedMps < BEARING_MIN_SPEED_MPS) return null
        if (location.hasAccuracy() && location.accuracy > MAX_BEARING_LOCATION_ACCURACY_M) return null
        if (location.hasBearingAccuracy() && location.bearingAccuracyDegrees > MAX_BEARING_ACCURACY_DEGREES) return null
        return normalizeBearing(location.bearing.toDouble())
    }

    private fun isUsableBearingDistance(location: Location, distanceM: Double): Boolean {
        val minDistance = if (location.hasAccuracy()) {
            (location.accuracy * 0.5f).coerceAtLeast(MIN_DISTANCE_FOR_BEARING_M.toFloat()).toDouble()
        } else {
            MIN_DISTANCE_FOR_BEARING_M
        }
        return distanceM >= minDistance
    }

    private fun smoothBearing(candidate: Double): Double {
        val previous = latestBearingDegrees ?: return candidate
        val delta = shortestBearingDelta(previous, candidate)
        if (abs(delta) < BEARING_JITTER_DEGREES) return previous
        return normalizeBearing(previous + delta * BEARING_SMOOTHING_ALPHA)
    }

    private fun smoothDeviceHeading(candidate: Double): Double {
        val previous = latestDeviceHeadingDegrees ?: return candidate
        val delta = shortestBearingDelta(previous, candidate)
        if (abs(delta) < DEVICE_HEADING_JITTER_DEGREES) return previous
        return normalizeBearing(previous + delta * DEVICE_HEADING_SMOOTHING_ALPHA)
    }

    private fun shortestBearingDelta(from: Double, to: Double): Double {
        return ((to - from + 540.0) % 360.0) - 180.0
    }

    private fun normalizeBearing(value: Double): Double {
        return ((value % 360.0) + 360.0) % 360.0
    }

    private fun directionLabel(bearing: Double): String {
        val labels = arrayOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")
        val index = ((normalizeBearing(bearing) + 22.5) / 45.0).toInt() % labels.size
        return labels[index]
    }

    private fun formatTimestamp(timestampMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
    }

    private fun formatScore(value: Double): String = String.format("%.1f", value)

    private fun calibrateLocalScore(
        rawResult: LocalInferenceResult,
        sample: SensorSample,
        eventCandidate: DrivingEventCandidate
    ): LocalInferenceResult {
        val heuristicScore = heuristicFallbackScore(sample, eventCandidate)
        val speedFactor = when {
            eventCandidate.gpsBased -> 1.0
            latestSpeedMps == null -> 0.75
            (latestSpeedMps ?: 0.0) < LOW_SPEED_GATE_MPS -> 0.35
            (latestSpeedMps ?: 0.0) < CITY_SPEED_GATE_MPS -> 0.75
            else -> 1.0
        }
        val eventFloor = when (eventCandidate.eventType) {
            "HARSH_BRAKING_CANDIDATE" -> 82.0
            "HARSH_ACCELERATION_CANDIDATE" -> 74.0
            "SHARP_TURN_CANDIDATE" -> 68.0
            "MOTION_SPIKE_CANDIDATE" -> 62.0
            else -> 0.0
        } * speedFactor
        val blended = maxOf(
            rawResult.safetyRiskScoreLocal,
            rawResult.safetyRiskScoreLocal * 0.55 + heuristicScore * speedFactor * 0.45,
            eventFloor
        ).coerceIn(0.0, 100.0)
        val idleCap = idleScoreCap(sample, eventCandidate)
        val capped = idleCap?.let { blended.coerceAtMost(it) } ?: blended
        val previous = lastCalibratedRiskScore
        val smoothed = if (previous == null || eventCandidate.eventType != null) {
            capped
        } else {
            CALIBRATED_SCORE_ALPHA * capped + (1.0 - CALIBRATED_SCORE_ALPHA) * previous
        }.coerceIn(0.0, 100.0)
        lastCalibratedRiskScore = smoothed
        return rawResult.copy(
            riskProbabilityLocal = smoothed / 100.0,
            safetyRiskScoreLocal = smoothed,
            modelVersion = "${rawResult.modelVersion}-local-calibrated"
        )
    }

    private fun idleScoreCap(sample: SensorSample, eventCandidate: DrivingEventCandidate): Double? {
        if (eventCandidate.eventType != null) return null
        val calmMotion = sample.accelNorm < IDLE_ACCEL_NORM && sample.gyroNorm < IDLE_GYRO_NORM
        if (!calmMotion) return null
        val speed = latestSpeedMps
        return when {
            speed == null -> dynamicIdleCap(sample, IDLE_UNKNOWN_SPEED_BASE_CAP)
            speed < WALKING_SPEED_MPS -> dynamicIdleCap(sample, IDLE_STOPPED_BASE_CAP)
            speed < LOW_SPEED_GATE_MPS -> dynamicIdleCap(sample, IDLE_LOW_SPEED_BASE_CAP)
            else -> null
        }
    }

    private fun dynamicIdleCap(sample: SensorSample, baseCap: Double): Double {
        val accelPart = sample.accelNorm.toDouble().coerceIn(0.0, IDLE_ACCEL_NORM.toDouble()) * 3.0
        val gyroPart = sample.gyroNorm.toDouble().coerceIn(0.0, IDLE_GYRO_NORM.toDouble()) * 10.0
        val previousPart = (lastCalibratedRiskScore ?: baseCap).coerceIn(0.0, 40.0) * 0.08
        return (baseCap + accelPart + gyroPart + previousPart).coerceIn(baseCap, baseCap + 10.0)
    }

    private fun heuristicFallbackScore(sample: SensorSample, eventCandidate: DrivingEventCandidate): Double {
        val accelStress = ((sample.accelNorm.toDouble() / 5.0) * 45.0).coerceIn(0.0, 45.0)
        val gyroStress = (sample.gyroNorm.toDouble() * 12.0).coerceIn(0.0, 35.0)
        val eventStress = when (eventCandidate.eventType) {
            "HARSH_BRAKING_CANDIDATE" -> 35.0
            "HARSH_ACCELERATION_CANDIDATE" -> 25.0
            "SHARP_TURN_CANDIDATE" -> 28.0
            "MOTION_SPIKE_CANDIDATE" -> 20.0
            else -> 0.0
        }
        return min(100.0, accelStress + gyroStress + eventStress)
    }

    private data class DecisionFields(
        val advisoryLevel: String,
        val voiceAlertAllowed: Int,
        val alertDelivered: Int,
        val alertDeliveryType: String,
        val suppressedReason: String?
    )

    private data class NotificationState(
        val status: String,
        val score: String? = null,
        val speed: String? = null,
        val bearing: String? = null,
        val event: String? = null,
        val windowCount: Int? = null,
        val detail: String? = null
    )

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val SOFT_NOTICE_NOTIFICATION_ID = 1002
        private const val CHANNEL_ID = "safehighway_sensor_channel"
        private const val SAMPLING_INTERVAL_MS = 50L
        private const val INFERENCE_INTERVAL_MS = 1000L
        private const val GRAVITY_FILTER_ALPHA = 0.8f
        private const val LOCATION_MIN_TIME_MS = 1000L
        private const val LOCATION_MIN_DISTANCE_M = 0.0f
        private const val LOCAL_STRONG_CANDIDATE_THRESHOLD = 75.0
        private const val MAX_REASONABLE_SPEED_MPS = 70.0
        private const val MAX_SPEED_LOCATION_ACCURACY_M = 35.0f
        private const val MIN_DISTANCE_FOR_DERIVED_SPEED_M = 6.0
        private const val STATIONARY_DISTANCE_M = 2.0
        private const val MAX_STATIONARY_RADIUS_M = 22.0
        private const val CURRENT_ACCURACY_STATIONARY_RATIO = 0.65
        private const val COMBINED_ACCURACY_STATIONARY_RATIO = 0.35
        private const val STATIONARY_SPEED_MPS = 0.45
        private const val MIN_TRUSTED_PROVIDER_SPEED_MPS = 0.9
        private const val GPS_NOISE_SPEED_MPS = 2.2
        private const val STATIONARY_SPEED_ACCURACY_MPS = 0.75
        private const val CITY_SPEED_ACCURACY_MPS = 1.6
        private const val HIGHWAY_SPEED_ACCURACY_MPS = 2.5
        private const val HIGHWAY_SPEED_ACCURACY_RATIO = 0.20
        private const val MIN_DISTANCE_FOR_BEARING_M = 5.0
        private const val BEARING_MIN_SPEED_MPS = 1.5
        private const val MAX_BEARING_LOCATION_ACCURACY_M = 35.0f
        private const val MAX_BEARING_ACCURACY_DEGREES = 35.0f
        private const val BEARING_JITTER_DEGREES = 3.0
        private const val BEARING_SMOOTHING_ALPHA = 0.55
        private const val DEVICE_HEADING_JITTER_DEGREES = 2.0
        private const val DEVICE_HEADING_SMOOTHING_ALPHA = 0.25
        private const val SPEED_JITTER_MPS = 0.35
        private const val SPEED_SMOOTHING_ALPHA = 0.55
        private const val LOW_SPEED_GATE_MPS = 2.0
        private const val CITY_SPEED_GATE_MPS = 8.0
        private const val CALIBRATED_SCORE_ALPHA = 0.45
        private const val IDLE_ACCEL_NORM = 1.2f
        private const val IDLE_GYRO_NORM = 0.35f
        private const val WALKING_SPEED_MPS = 0.8
        private const val IDLE_STOPPED_BASE_CAP = 18.0
        private const val IDLE_LOW_SPEED_BASE_CAP = 24.0
        private const val IDLE_UNKNOWN_SPEED_BASE_CAP = 28.0
        private const val ACTION_STOP_MONITORING = "com.safehighway.ai.action.STOP_MONITORING"
    }
}

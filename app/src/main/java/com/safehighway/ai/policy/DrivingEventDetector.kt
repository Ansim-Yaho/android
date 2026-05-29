package com.safehighway.ai.policy

import com.safehighway.ai.sensor.SensorSample
import kotlin.math.abs
import kotlin.math.max

data class DrivingEventCandidate(
    val eventType: String?,
    val severity: Double?,
    val speedDeltaMps: Double?,
    val speedDeltaSeconds: Double?,
    val gpsBased: Boolean
)

object DrivingEventDetector {
    private const val MOTION_SPIKE_ACCEL_NORM = 17.5
    private const val MOTION_SPIKE_GYRO_NORM = 2.6
    private const val SPEED_EVENT_MIN_MPS = 3.0
    private const val MIN_SPEED_DELTA_MPS = 1.2
    private const val TURN_EVENT_MIN_MPS = 2.0

    fun detect(
        sample: SensorSample,
        speedMps: Double?,
        timestampMs: Long,
        previousSpeedMps: Double?,
        previousSpeedTimestampMs: Long?,
        bearingDegrees: Double? = null,
        previousBearingDegrees: Double? = null,
        previousBearingTimestampMs: Long? = null
    ): DrivingEventCandidate {
        val previousSpeed = previousSpeedMps
        val previousTimestamp = previousSpeedTimestampMs
        val accelNorm = sample.accelNorm.toDouble()
        val gyroNorm = sample.gyroNorm.toDouble()
        if (speedMps != null && previousSpeed != null && previousTimestamp != null && timestampMs > previousTimestamp) {
            val deltaSeconds = (timestampMs - previousTimestamp) / 1000.0
            val activeSpeed = max(speedMps, previousSpeed)
            if (deltaSeconds in 0.5..4.0 && activeSpeed >= SPEED_EVENT_MIN_MPS) {
                val deltaSpeed = speedMps - previousSpeed
                val acceleration = deltaSpeed / deltaSeconds
                val brakingThreshold = harshBrakingThreshold(activeSpeed)
                val accelThreshold = harshAccelerationThreshold(activeSpeed)
                if (deltaSpeed <= -MIN_SPEED_DELTA_MPS && acceleration <= brakingThreshold) {
                    return DrivingEventCandidate(
                        eventType = "HARSH_BRAKING_CANDIDATE",
                        severity = abs(acceleration / brakingThreshold),
                        speedDeltaMps = deltaSpeed,
                        speedDeltaSeconds = deltaSeconds,
                        gpsBased = true
                    )
                }
                if (deltaSpeed >= MIN_SPEED_DELTA_MPS && acceleration >= accelThreshold) {
                    return DrivingEventCandidate(
                        eventType = "HARSH_ACCELERATION_CANDIDATE",
                        severity = acceleration / accelThreshold,
                        speedDeltaMps = deltaSpeed,
                        speedDeltaSeconds = deltaSeconds,
                        gpsBased = true
                    )
                }
            }
        }

        val bearingTurn = bearingTurnCandidate(
            speedMps = speedMps,
            gyroNorm = gyroNorm,
            timestampMs = timestampMs,
            bearingDegrees = bearingDegrees,
            previousBearingDegrees = previousBearingDegrees,
            previousBearingTimestampMs = previousBearingTimestampMs
        )
        if (bearingTurn != null) return bearingTurn

        val gyroOnlyThreshold = gyroOnlyTurnThreshold(speedMps)
        if (gyroOnlyThreshold != null && gyroNorm >= gyroOnlyThreshold) {
            return DrivingEventCandidate(
                eventType = "SHARP_TURN_CANDIDATE",
                severity = gyroNorm / gyroOnlyThreshold,
                speedDeltaMps = null,
                speedDeltaSeconds = null,
                gpsBased = false
            )
        }

        if (accelNorm >= MOTION_SPIKE_ACCEL_NORM || gyroNorm >= MOTION_SPIKE_GYRO_NORM) {
            return DrivingEventCandidate(
                eventType = "MOTION_SPIKE_CANDIDATE",
                severity = max(accelNorm / MOTION_SPIKE_ACCEL_NORM, gyroNorm / MOTION_SPIKE_GYRO_NORM),
                speedDeltaMps = null,
                speedDeltaSeconds = null,
                gpsBased = false
            )
        }

        return DrivingEventCandidate(
            eventType = null,
            severity = null,
            speedDeltaMps = null,
            speedDeltaSeconds = null,
            gpsBased = false
        )
    }

    private fun harshBrakingThreshold(speedMps: Double): Double {
        return when {
            speedMps >= 25.0 -> -2.4
            speedMps >= 12.0 -> -2.8
            else -> -3.3
        }
    }

    private fun harshAccelerationThreshold(speedMps: Double): Double {
        return when {
            speedMps >= 25.0 -> 2.3
            speedMps >= 12.0 -> 2.7
            else -> 3.2
        }
    }

    private fun bearingTurnCandidate(
        speedMps: Double?,
        gyroNorm: Double,
        timestampMs: Long,
        bearingDegrees: Double?,
        previousBearingDegrees: Double?,
        previousBearingTimestampMs: Long?
    ): DrivingEventCandidate? {
        val speed = speedMps ?: return null
        val bearing = bearingDegrees ?: return null
        val previousBearing = previousBearingDegrees ?: return null
        val previousTimestamp = previousBearingTimestampMs ?: return null
        if (speed < TURN_EVENT_MIN_MPS || timestampMs <= previousTimestamp) return null

        val deltaSeconds = (timestampMs - previousTimestamp) / 1000.0
        if (deltaSeconds !in 0.5..4.0) return null

        val bearingDelta = abs(shortestBearingDelta(previousBearing, bearing))
        if (bearingDelta < minimumBearingDelta(speed)) return null

        val turnRate = bearingDelta / deltaSeconds
        val turnRateThreshold = bearingTurnRateThreshold(speed)
        val gyroSupportThreshold = bearingTurnGyroSupportThreshold(speed)
        if (turnRate >= turnRateThreshold && gyroNorm >= gyroSupportThreshold) {
            return DrivingEventCandidate(
                eventType = "SHARP_TURN_CANDIDATE",
                severity = max(turnRate / turnRateThreshold, gyroNorm / gyroSupportThreshold),
                speedDeltaMps = null,
                speedDeltaSeconds = deltaSeconds,
                gpsBased = true
            )
        }
        return null
    }

    private fun shortestBearingDelta(from: Double, to: Double): Double {
        return ((to - from + 540.0) % 360.0) - 180.0
    }

    private fun minimumBearingDelta(speedMps: Double): Double {
        return when {
            speedMps >= 22.0 -> 8.0
            speedMps >= 12.0 -> 12.0
            speedMps >= 5.0 -> 18.0
            else -> 25.0
        }
    }

    private fun bearingTurnRateThreshold(speedMps: Double): Double {
        return when {
            speedMps >= 22.0 -> 18.0
            speedMps >= 12.0 -> 28.0
            speedMps >= 5.0 -> 45.0
            else -> 70.0
        }
    }

    private fun bearingTurnGyroSupportThreshold(speedMps: Double): Double {
        return when {
            speedMps >= 22.0 -> 0.35
            speedMps >= 12.0 -> 0.45
            speedMps >= 5.0 -> 0.58
            else -> 0.85
        }
    }

    private fun gyroOnlyTurnThreshold(speedMps: Double?): Double? {
        val speed = speedMps ?: return null
        return when {
            speed >= 22.0 -> 0.75
            speed >= 12.0 -> 0.95
            speed >= 5.0 -> 1.25
            speed >= TURN_EVENT_MIN_MPS -> 1.55
            else -> null
        }
    }
}

package com.safehighway.ai.policy

import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

data class RestNeedInputs(
    val continuousDrivingMinutes: Double,
    val timestampMs: Long,
    val recentRiskEventCount10m: Int,
    val riskProbabilityEma: Double
)

data class RestNeedBreakdown(
    val continuousDrivingScore: Double,
    val nightTimeScore: Double,
    val recentRiskEventScore: Double,
    val riskProbabilityScore: Double,
    val restNeedScore: Double
)

object RestNeedPolicy {
    fun calculate(inputs: RestNeedInputs, zoneId: ZoneId = ZoneId.systemDefault()): RestNeedBreakdown {
        val continuous = continuousDrivingScore(inputs.continuousDrivingMinutes)
        val night = nightTimeScore(inputs.timestampMs, zoneId)
        val recentRisk = min(100.0, inputs.recentRiskEventCount10m * 25.0)
        val probability = min(100.0, max(0.0, inputs.riskProbabilityEma * 100.0))
        val total = 0.35 * continuous + 0.20 * night + 0.25 * recentRisk + 0.20 * probability
        return RestNeedBreakdown(
            continuousDrivingScore = continuous,
            nightTimeScore = night,
            recentRiskEventScore = recentRisk,
            riskProbabilityScore = probability,
            restNeedScore = total.coerceIn(0.0, 100.0)
        )
    }

    private fun continuousDrivingScore(minutes: Double): Double {
        return when {
            minutes <= 60.0 -> linear(minutes, 0.0, 60.0, 0.0, 30.0)
            minutes <= 120.0 -> linear(minutes, 60.0, 120.0, 30.0, 70.0)
            else -> min(100.0, linear(minutes, 120.0, 180.0, 70.0, 100.0))
        }
    }

    private fun nightTimeScore(timestampMs: Long, zoneId: ZoneId): Double {
        val hour = Instant.ofEpochMilli(timestampMs).atZone(zoneId).hour
        return when (hour) {
            in 0..4 -> 100.0
            22, 23 -> 60.0
            else -> 0.0
        }
    }

    private fun linear(x: Double, x0: Double, x1: Double, y0: Double, y1: Double): Double {
        val ratio = ((x - x0) / (x1 - x0)).coerceIn(0.0, 1.0)
        return y0 + ratio * (y1 - y0)
    }
}

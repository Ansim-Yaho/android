package com.safehighway.ai.sensor

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.sqrt

/**
 * 산출물 스펙(F-103)에 정의된 가속도, 자이로스코프 및 파생 피처 쌍 데이터 모델
 */
data class SensorSample(
    val ax: Float, val ay: Float, val az: Float,
    val gx: Float, val gy: Float, val gz: Float
) {
    // 가속도 및 자이로 Norm 파생 피처 계산 (F-103 요구사항)
    val accelNorm: Float = sqrt(ax * ax + ay * ay + az * az)
    val gyroNorm: Float = sqrt(gx * gx + gy * gy + gz * gz)

    /**
     * feature_spec.json에 명시된 8개 피처 순서를 엄격히 준수하여 배열화 (F-103)
     * 순서: accel_x, accel_y, accel_z, gyro_x, gyro_y, gyro_z, accel_norm, gyro_norm
     */
    fun toFeatureArray(): FloatArray {
        return floatArrayOf(ax, ay, az, gx, gy, gz, accelNorm, gyroNorm)
    }
}

/**
 * 20Hz 기준 최근 5초(총 100 Timestep)의 센서 윈도우를 관리하는 고성능 스레드 안전 링 버퍼 (F-102)
 */
class SensorRingBuffer(
    private val targetHz: Int = 20,
    private val windowSeconds: Int = 5
) {
    private val maxCapacity = targetHz * windowSeconds // 100 timesteps 고정

    // 백그라운드 센서 수집 스레드와 추론 스레드 간의 경합을 막기 위해 스레드 안전한 큐 사용
    private val buffer = ConcurrentLinkedQueue<SensorSample>()

    /**
     * 새로운 센서 샘플을 버퍼에 추가하고, 100개가 넘어가면 가장 오래된 데이터를 밀어냄 (F-102)
     */
    fun addSample(sample: SensorSample) {
        buffer.add(sample)
        while (buffer.size > maxCapacity) {
            buffer.poll()
        }
    }

    /**
     * TFLite 모델 추론을 돌리기에 충분한 100개의 타임스텝이 채워졌는지 확인
     */
    fun isFull(): Boolean = buffer.size >= maxCapacity

    /**
     * TFLite 모델 입력 데이터 쉐입 [1, 100, 8]에 밀어넣을 수 있도록
     * 1차원 Flattened FloatArray(800개 원소)로 변환하는 핵심 최적화 함수 (F-201)
     */
    fun getFlattenedFeatures(): FloatArray {
        val samples = buffer.toList()
        val features = FloatArray(maxCapacity * 8) // 100 * 8 = 800

        for (i in 0 until maxCapacity) {
            // 네트워크/센서 일시 지연 등으로 100개가 채워지지 않은 초반 온보딩 상태인 경우,
            // 에러 방지를 위해 직전 샘플로 패딩(Padding) 처리하여 인프라 안정성 확보 (NF-102)
            val sample = samples.getOrNull(i) ?: samples.lastOrNull()
            val sampleFeatures = sample?.toFeatureArray() ?: FloatArray(8)

            System.arraycopy(sampleFeatures, 0, features, i * 8, 8)
        }
        return features
    }

    fun clear() {
        buffer.clear()
    }

    fun getCurrentSize(): Int = buffer.size
}
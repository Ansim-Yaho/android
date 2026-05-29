package com.safehighway.ai.policy

/**
 * 산출물 명세서 v3.1에 정의된 런타임 운영 모드 (Runtime Mode)
 */
enum class RuntimeMode {
    LOCAL_ONLY,
    HYBRID_SHADOW,
    HYBRID_SOFT_NOTICE,
    HYBRID_STRONG_ALERT
}

/**
 * 산출물 명세서 v3.1에 정의된 알림 후보 단계 (Alert Level)
 */
enum class AlertLevel {
    SILENT,
    SOFT_NOTICE,
    STRONG_ALERT_CANDIDATE,
    STRONG_ALERT_DELIVERED
}

/**
 * 명세서 5항의 공통 Feature Flag 설정을 반영한 프로덕션 데이터 모델
 */
data class RuntimeConfig(
    val runtimeMode: RuntimeMode = RuntimeMode.LOCAL_ONLY,
    val serverRealtimeInferenceEnabled: Boolean = false,
    val localInferenceEnabled: Boolean = true,
    val voiceAlertModuleInstalled: Boolean = true,
    val strongAlertEnabled: Boolean = false, // 1차 MVP 원칙: 무조건 false 고정
    val strongAlertUserToggleVisible: Boolean = false,
    val softNoticeEnabled: Boolean = true,
    val postDriveReportEnabled: Boolean = true,
    val policyVersion: String = "alert-policy-v3.1"
)

/**
 * TFLite 또는 실시간 서버 추론 파이프라인에서 넘어오는 원시 추론 데이터 스냅샷
 */
data class RawInferenceData(
    val localSafetyRiskScore: Float,
    val serverSafetyRiskScore: Float,
    val serverRestNeedScore: Float,
    val rawAlertCandidateLevel: AlertLevel,
    val messageTemplateId: String? = null,
    val messagePreview: String? = null
)

/**
 * 최종 의사결정 결과물 데이터 모델 (로컬 Room DB의 local_inference_windows 테이블 스펙과 100% 매칭)
 */
data class PolicyDecision(
    val advisoryLevel: String,           // SILENT, SOFT_NOTICE, STRONG_ALERT_CANDIDATE
    val voiceAlertAllowed: Int,          // 실제 음성 출력 허용 여부 (1이면 허용, 0이면 차단)
    val alertDelivered: Int,             // 실제 알림 발생 여부
    val alertDeliveryType: String,       // NONE, STATUS_BAR, VOICE, VIBRATION
    val suppressedReason: String?,       // STRONG_ALERT_DISABLED, COOLDOWN 등
    val messageTemplateId: String?,
    val messagePreview: String?
)

/**
 * 실제 상용 서빙 정책을 관장하는 무결성 검증 엔진 (Strong Alert Gate) (F-402)
 */
class RuntimeAlertPolicyEngine(private val config: RuntimeConfig) {

    /**
     * 추론 스코어와 런타임 설정을 비교하여 최종 출력 상태를 결정하는 핵심 비즈니스 로직 (F-402, F-403)
     */
    fun evaluatePolicyGate(data: RawInferenceData): PolicyDecision {
        val candidate = data.rawAlertCandidateLevel

        // 1. 강한 음성 경고 후보군(STRONG_ALERT_CANDIDATE) 검증 로직 처리
        if (candidate == AlertLevel.STRONG_ALERT_CANDIDATE) {

            // 핵심 정책 규칙 평가: strong_alert_enabled가 false이거나 상시 쉐도우 모드인 경우 게이트 차단 (F-403)
            if (!config.strongAlertEnabled || config.runtimeMode == RuntimeMode.HYBRID_SHADOW) {
                return PolicyDecision(
                    advisoryLevel = "STRONG_ALERT_CANDIDATE",
                    voiceAlertAllowed = 0, // 차단
                    alertDelivered = 0,    // 미발생
                    alertDeliveryType = "NONE",
                    suppressedReason = "STRONG_ALERT_DISABLED", // 명세서 요구 상수 보존 (F-404)
                    messageTemplateId = data.messageTemplateId,
                    messagePreview = data.messagePreview
                )
            }
        }

        // 2. 제한 테스트용 소프트 알림(SOFT_NOTICE) 처리 규칙 평가
        if (candidate == AlertLevel.SOFT_NOTICE) {
            if (config.softNoticeEnabled && config.runtimeMode == RuntimeMode.HYBRID_SOFT_NOTICE) {
                return PolicyDecision(
                    advisoryLevel = "SOFT_NOTICE",
                    voiceAlertAllowed = 0, // 소프트 노티스는 음성 출력이 아닌 상태바 노출 방식이므로 0 처리
                    alertDelivered = 1,
                    alertDeliveryType = "STATUS_BAR",
                    suppressedReason = null,
                    messageTemplateId = data.messageTemplateId,
                    messagePreview = data.messagePreview
                )
            } else {
                return PolicyDecision(
                    advisoryLevel = "SOFT_NOTICE",
                    voiceAlertAllowed = 0,
                    alertDelivered = 0,
                    alertDeliveryType = "NONE",
                    suppressedReason = "SOFT_NOTICE_DISABLED",
                    messageTemplateId = data.messageTemplateId,
                    messagePreview = data.messagePreview
                )
            }
        }

        // 3. 안정 주행 조건(SILENT) 상태 리턴
        return PolicyDecision(
            advisoryLevel = "SILENT",
            voiceAlertAllowed = 0,
            alertDelivered = 0,
            alertDeliveryType = "NONE",
            suppressedReason = null,
            messageTemplateId = null,
            messagePreview = null
        )
    }
}

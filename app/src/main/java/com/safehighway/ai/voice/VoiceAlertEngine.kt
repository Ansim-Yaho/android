package com.safehighway.ai.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import com.safehighway.ai.policy.PolicyDecision
import java.util.Locale

/**
 * 상용 배포 기준 하드웨어 TTS 리소스 누수 방지 로직이 탑재된 음성 경고 출력 모듈 (F-401)
 */
class VoiceAlertEngine(private val context: Context) : TextToSpeech.OnInitListener {

    private val TAG = "VoiceAlertEngine"
    private var tts: TextToSpeech? = null
    private var isTtsReady = false

    init {
        // 백그라운드 구동에 유연한 상용 TTS 커널 인스턴스 초기화
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.KOREAN)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e(TAG, "한국어 TTS 음성 데이터 파일이 기기에 누락되어 있어 초기화에 실패했습니다.")
            } else {
                isTtsReady = true
                Log.d(TAG, "VoiceAlertEngine 하드웨어 바인딩 완료 - 상용 배포 가동 준비")
            }
        } else {
            Log.e(TAG, "TextToSpeech 엔진 전역 자원 할당 실패 status: $status")
        }
    }

    /**
     * 외부에서 직접적인 스트리밍 스트링 호출 절대 불가능 (F-401 통제 준수)
     * 반드시 RuntimeAlertPolicyEngine의 최종 결정 스냅샷을 파라미터로 받아서 검증 필터를 거침 (F-402)
     */
    fun requestVoiceAlert(decision: PolicyDecision) {
        // v3.1 핵심 차단 게이트 작동: 1차 MVP 정책값에 의해 voiceAlertAllowed가 0(차단)이면 로그만 남기고 탈출 (F-403)
        if (decision.voiceAlertAllowed != 1) {
            Log.w(TAG, "알림 게이트 차단 상태 [policy gate: closed]. 실제 오디오 신호가 발생하지 않습니다. 사유: ${decision.suppressedReason}")
            return
        }

        // 게이트가 열려있더라도 (개발자 특수 빌드 등) 실제 TTS 인프라 준비 여부를 2차 크래시 검증 후 안전하게 재생
        val textToSpeak = decision.messagePreview
        if (!textToSpeak.isNullOrEmpty() && isTtsReady) {
            Log.i(TAG, "오디오 출력 게이트 승인 완료 - 음성 스트리밍 재생 실행: $textToSpeak")
            tts?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, "safehighway_alert_stream_id")
        } else {
            Log.e(TAG, "음성 출력이 차단되었습니다. 사유: TTS 엔진 미준비 상태이거나 메시지 포맷 결함")
        }
    }

    /**
     * 액티비티 또는 서비스 라이프사이클 종료 시 가비지 컬렉터 메모리 누수(Memory Leak) 및
     * 오디오 채널 점유를 즉시 완벽히 반환하는 전처리 소멸 함수 (NF-101 최적화 만족)
     */
    fun shutdownEngine() {
        Log.d(TAG, "VoiceAlertEngine 시스템 오디오 자원 완벽 해제")
        tts?.let {
            it.stop()
            it.shutdown()
        }
        isTtsReady = false
        tts = null
    }
}
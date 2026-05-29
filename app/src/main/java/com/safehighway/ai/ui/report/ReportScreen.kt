package com.safehighway.ai.ui.report

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safehighway.ai.data.entity.InferenceWindowEntity
import com.safehighway.ai.data.entity.TripReportEntity

@Composable
fun ReportScreen(
    reportEntity: TripReportEntity?,
    reportHistory: List<TripReportEntity>,
    windowList: List<InferenceWindowEntity>,
    onSelectReport: (TripReportEntity) -> Unit
) {
    val notableWindows = notableWindowLogs(windowList)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "주행 기록",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            HorizontalDivider()
        }

        if (reportEntity == null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    Text(
                        text = "아직 완료된 주행 기록이 없습니다. 주행을 종료하면 이 화면에 요약이 저장됩니다.",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            item { ReportSummaryCard(reportEntity, windowList) }
            if (windowList.isNotEmpty()) {
                item { ScoreTrendCard(windowList) }
            }
            item { DrivingAdviceCard(reportEntity, windowList) }
        }

        if (reportHistory.isNotEmpty()) {
            item {
                Text(
                    text = "최근 주행",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(reportHistory) { report ->
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectReport(report) }
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = report.createdAt, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(text = safetyLabel(report.avgSafetyRiskScore), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = "평균 ${formatScore(report.avgSafetyRiskScore)}점 · 최고 ${formatScore(report.maxSafetyRiskScore)}점 · 위험 후보 ${report.riskCandidateCount}건",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (notableWindows.isNotEmpty()) {
            item {
                Text(
                    text = "확인해볼 구간",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Text(
                    text = "점수가 높거나 급가속, 급감속, 급회전 후보가 있었던 구간입니다.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(notableWindows) { window ->
                WindowLogCard(window)
            }
        }
    }
}

@Composable
private fun ScoreTrendCard(windows: List<InferenceWindowEntity>) {
    val points = windows
        .sortedBy { it.timestampMs }
        .mapNotNull { it.localSafetyRiskScore }
        .takeLast(60)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "안전 점수 추이", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            ) {
                val gridColor = Color(0xFFE3EAF4)
                val lineColor = Color(0xFF0B66D8)
                val warningColor = Color(0xFFE88600)
                repeat(4) { index ->
                    val y = size.height * index / 3f
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.2f)
                }
                val warningY = size.height * 0.25f
                drawLine(warningColor.copy(alpha = 0.5f), Offset(0f, warningY), Offset(size.width, warningY), strokeWidth = 2f)
                if (points.size >= 2) {
                    val path = Path()
                    points.forEachIndexed { index, score ->
                        val x = size.width * index / (points.lastIndex.coerceAtLeast(1)).toFloat()
                        val y = size.height - (score.toFloat().coerceIn(0f, 100f) / 100f * size.height)
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, lineColor, style = Stroke(width = 4f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@Composable
private fun ReportSummaryCard(reportEntity: TripReportEntity, windows: List<InferenceWindowEntity>) {
    val durationMinutes = tripDurationMinutes(windows)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricRow("안전 상태", safetyLabel(reportEntity.avgSafetyRiskScore))
            MetricRow("주행 시간", durationMinutes?.let { "${formatScore(it)}분" } ?: "-")
            MetricRow("평균 안전 점수", "${formatScore(reportEntity.avgSafetyRiskScore)}점")
            MetricRow("최고 주의 점수", "${formatScore(reportEntity.maxSafetyRiskScore)}점", emphasize = true)
            MetricRow("휴식 필요도 최고값", "${formatScore(reportEntity.restNeedScoreMax ?: 0.0)}점")
        }
    }
}

@Composable
private fun DrivingAdviceCard(reportEntity: TripReportEntity, windows: List<InferenceWindowEntity>) {
    val eventCounts = windows.mapNotNull { it.drivingEventType }.groupingBy { it }.eachCount()
    val message = adviceText(reportEntity, eventCounts)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricRow("위험 후보 구간", "${reportEntity.riskCandidateCount}건")
            MetricRow("급감속 후보", "${eventCounts["HARSH_BRAKING_CANDIDATE"] ?: 0}건")
            MetricRow("급가속 후보", "${eventCounts["HARSH_ACCELERATION_CANDIDATE"] ?: 0}건")
            MetricRow("급회전 후보", "${eventCounts["SHARP_TURN_CANDIDATE"] ?: 0}건")
            HorizontalDivider()
            Text(
                text = message,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WindowLogCard(window: InferenceWindowEntity) {
    val score = window.localSafetyRiskScore
    val scoreText = if (score == null) "점수 없음" else "${formatScore(score)}점"
    val scoreColor = when {
        score == null -> MaterialTheme.colorScheme.error
        score >= RISK_SCORE_WARNING_THRESHOLD -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = window.capturedAt, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(text = scoreText, fontSize = 12.sp, color = scoreColor, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = listOfNotNull(
                    window.speedMps?.let { "속도 ${formatScore(it * 3.6)}km/h" },
                    window.bearingDegrees?.let { "방향 ${directionText(it)}" },
                    "흔들림 ${formatNullable(window.accelNorm)}",
                    "회전 ${formatNullable(window.gyroNorm)}"
                ).joinToString(" · "),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (window.drivingEventType != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "이벤트: ${eventText(window)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = windowAdviceText(window),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val localFailureReason = window.suppressedReason
            if (localFailureReason != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "로컬 AI 오류: ${summarizeLocalAiFailure(localFailureReason)} / 원문: ${extractLocalAiFailureDetail(localFailureReason).take(MAX_ERROR_TEXT_LENGTH)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (false && (localFailureReason?.startsWith("LOCAL_MODEL_UNAVAILABLE") == true ||
                localFailureReason?.startsWith("TFLITE_UNAVAILABLE_HEURISTIC_FALLBACK") == true)
            ) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "TFLite 추론 실패 기록입니다. 앱은 임시 대체 점수로 저장했습니다.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String, emphasize: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, fontSize = 14.sp)
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (emphasize) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun formatScore(value: Double): String = String.format("%.1f", value)

private fun formatNullable(value: Float?): String = value?.let { String.format("%.2f", it) } ?: "-"

private fun eventText(window: InferenceWindowEntity): String {
    val label = when (window.drivingEventType) {
        "HARSH_BRAKING_CANDIDATE" -> "급감속 후보"
        "HARSH_ACCELERATION_CANDIDATE" -> "급가속 후보"
        "SHARP_TURN_CANDIDATE" -> "급회전 후보"
        "MOTION_SPIKE_CANDIDATE" -> "흔들림 후보"
        else -> window.drivingEventType ?: "-"
    }
    val source = when (window.drivingEventType) {
        "SHARP_TURN_CANDIDATE" -> if (window.gpsBasedEvent == 1) "방향/센서 기반" else "자이로 기반"
        "HARSH_BRAKING_CANDIDATE", "HARSH_ACCELERATION_CANDIDATE" -> "속도 변화 기반"
        else -> "센서 기반"
    }
    val severity = window.drivingEventSeverity?.let { " · 강도 ${String.format("%.1f", it)}" } ?: ""
    return "$label · $source$severity"
}

private fun summarizeLocalAiFailure(reason: String): String {
    return when {
        reason.contains("compressed", ignoreCase = true) -> "모델 asset 압축 문제"
        reason.contains("Select TensorFlow", ignoreCase = true) -> "TFLite Select TF 연산자 미지원"
        reason.contains("Op type not registered", ignoreCase = true) -> "TFLite 연산자 등록 실패"
        reason.contains("Cannot copy", ignoreCase = true) -> "모델 입력/출력 버퍼 크기 불일치"
        reason.contains("Cannot convert", ignoreCase = true) -> "모델 입력 타입 변환 실패"
        reason.contains("shape", ignoreCase = true) -> "모델 입력 shape 불일치"
        reason.contains("not initialized", ignoreCase = true) -> "TFLite interpreter 초기화 실패"
        reason.contains("not finite", ignoreCase = true) -> "TFLite 출력값 NaN/Infinity"
        reason.contains("TFLITE_UNAVAILABLE_HEURISTIC_FALLBACK", ignoreCase = true) -> "TFLite 실패로 대체 점수 저장"
        reason.contains("LOCAL_MODEL_UNAVAILABLE", ignoreCase = true) -> "로컬 모델 사용 불가"
        else -> "TFLite 초기화/추론 실패"
    }
}

private fun extractLocalAiFailureDetail(reason: String): String {
    return reason
        .removePrefix("TFLITE_UNAVAILABLE_HEURISTIC_FALLBACK:")
        .removePrefix("LOCAL_MODEL_UNAVAILABLE:")
        .trim()
        .ifEmpty { reason }
}

private fun notableWindowLogs(windows: List<InferenceWindowEntity>): List<InferenceWindowEntity> {
    return windows
        .filter { window ->
            (window.localSafetyRiskScore ?: 0.0) >= 55.0 || window.drivingEventType != null
        }
        .sortedWith(compareByDescending<InferenceWindowEntity> { it.localSafetyRiskScore ?: 0.0 }.thenByDescending { it.timestampMs })
        .take(MAX_WINDOW_LOG_ROWS)
}

private fun tripDurationMinutes(windows: List<InferenceWindowEntity>): Double? {
    val ordered = windows.sortedBy { it.timestampMs }.filter { it.timestampMs > 0L }
    val start = ordered.firstOrNull()?.timestampMs ?: return null
    val end = ordered.lastOrNull()?.timestampMs ?: return null
    return ((end - start).coerceAtLeast(0L) / 60000.0).takeIf { it > 0.0 }
}

private fun safetyLabel(score: Double): String {
    return when {
        score < 35.0 -> "안정"
        score < 55.0 -> "보통"
        score < 75.0 -> "주의"
        else -> "위험 후보"
    }
}

private fun adviceText(report: TripReportEntity, eventCounts: Map<String, Int>): String {
    return when {
        report.riskCandidateCount == 0 && report.maxSafetyRiskScore < 55.0 -> "이번 주행은 큰 주의 구간 없이 안정적으로 기록되었습니다."
        (eventCounts["HARSH_BRAKING_CANDIDATE"] ?: 0) > 0 -> "급감속 후보가 있었습니다. 앞차와의 간격이 갑자기 줄어든 구간이었는지 확인해보세요."
        (eventCounts["SHARP_TURN_CANDIDATE"] ?: 0) > 0 -> "급회전 후보가 있었습니다. 속도 변화가 적어도 회전 움직임이 큰 구간은 주의 구간으로 봅니다."
        report.maxSafetyRiskScore >= 75.0 -> "점수가 높게 올라간 구간이 있습니다. 아래 확인해볼 구간에서 당시 속도와 이벤트를 확인해보세요."
        else -> "일부 주의 구간이 있었지만 강한 경고 대상은 아닙니다. 반복되는 패턴이 있는지 최근 주행과 비교해보세요."
    }
}

private fun windowAdviceText(window: InferenceWindowEntity): String {
    return when (window.drivingEventType) {
        "HARSH_BRAKING_CANDIDATE" -> "앞차 간격, 신호 변화, 끼어들기 상황이 있었는지 확인하면 도움이 됩니다."
        "HARSH_ACCELERATION_CANDIDATE" -> "출발 직후나 합류 구간에서 가속이 급했는지 확인해보세요."
        "SHARP_TURN_CANDIDATE" -> "속도가 크게 변하지 않아도 회전 움직임이 커지면 탑승자가 위험하게 느낄 수 있습니다."
        "MOTION_SPIKE_CANDIDATE" -> "노면 충격, 방지턱, 휴대폰 거치 흔들림이 있었는지 확인해보세요."
        else -> "점수가 높게 나온 구간입니다. 속도, 방향, 흔들림 값을 함께 확인해보세요."
    }
}

private fun directionText(bearing: Double): String {
    val labels = arrayOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")
    val normalized = ((bearing % 360.0) + 360.0) % 360.0
    val index = ((normalized + 22.5) / 45.0).toInt() % labels.size
    return labels[index]
}

private const val RISK_SCORE_WARNING_THRESHOLD = 75.0
private const val MAX_WINDOW_LOG_ROWS = 8
private const val MAX_ERROR_TEXT_LENGTH = 240

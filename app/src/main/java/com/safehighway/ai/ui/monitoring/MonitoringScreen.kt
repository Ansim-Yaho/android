package com.safehighway.ai.ui.monitoring

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.safehighway.ai.R
import com.safehighway.ai.data.entity.InferenceWindowEntity

@Composable
fun MonitoringScreen(
    isActive: Boolean,
    currentRiskCandidateCount: Int,
    collectedWindowCount: Int,
    latestWindow: InferenceWindowEntity?
) {
    val context = LocalContext.current
    val latestScore = latestWindow?.localSafetyRiskScore
    val score = latestScore ?: 0.0
    val speedKmh = latestWindow?.speedMps?.times(3.6)
    val bearing = latestWindow?.bearingDegrees
    val hasGps = latestWindow?.latitude != null && latestWindow.longitude != null
    val hasLocationPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val gpsStatus = when {
        hasGps -> "GPS 수신"
        !hasLocationPermission -> "GPS 권한 없음"
        isActive -> "GPS 수신 대기"
        else -> "GPS 없음"
    }
    val scoreText = when {
        latestWindow == null -> "--"
        latestScore == null -> "실패"
        else -> formatScore(latestScore)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7FBFF))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppHeader()

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "실시간 안전 운행 모니터링",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF101828)
            )
            Text(
                text = "로컬 안전 기록 모드",
                fontSize = 13.sp,
                color = Color(0xFF324A6D),
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        ScoreCard(scoreText = scoreText, score = score, isActive = isActive)

        QuietRecordingCard(isActive = isActive)

        Surface(
            color = Color(0xFFEAF4FF),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFF0B66D8))
                Text(
                    text = "주의 후보가 감지되면 상태바와 리포트에서 확인할 수 있습니다.",
                    fontSize = 12.sp,
                    color = Color(0xFF164A8B)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            MetricCard(
                title = "속도",
                value = speedKmh?.let { "${formatScore(it)}km/h" } ?: "-",
                helper = speedSourceText(latestWindow).takeIf { it != "-" } ?: gpsStatus,
                modifier = Modifier.weight(1f),
                icon = { Icon(Icons.Default.Speed, contentDescription = null) }
            )
            MetricCard(
                title = "방향",
                value = bearing?.let { "${directionText(it)} ${formatScore(it)}°" } ?: "-",
                helper = bearingSourceText(latestWindow),
                modifier = Modifier.weight(1f),
                icon = { Icon(Icons.Default.Navigation, contentDescription = null) }
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            MetricCard(
                title = "저장 기록",
                value = "${collectedWindowCount}개",
                helper = latestWindow?.capturedAt ?: "최근 기록 없음",
                modifier = Modifier.weight(1f),
                icon = { Icon(Icons.Default.Timeline, contentDescription = null) }
            )
            MetricCard(
                title = "주의 후보",
                value = "${currentRiskCandidateCount}건",
                helper = "75점 이상 기준",
                modifier = Modifier.weight(1f),
                isWarning = currentRiskCandidateCount > 0,
                icon = { Icon(Icons.Default.Security, contentDescription = null) }
            )
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = "최근 상태", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                HorizontalDivider()
                MonitoringRow("운전 이벤트", eventText(latestWindow))
                MonitoringRow("가속도 변화", latestWindow?.accelNorm?.let { formatScore(it.toDouble()) } ?: "-")
                MonitoringRow("회전 변화", latestWindow?.gyroNorm?.let { formatScore(it.toDouble()) } ?: "-")
                MonitoringRow("위치 정확도", latestWindow?.locationAccuracyM?.let { "${formatScore(it.toDouble())} m" } ?: "-")
                if (!hasLocationPermission) {
                    Text(
                        text = "속도와 방향을 더 정확히 보려면 위치 권한을 허용해야 합니다.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AppHeader() {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = Color(0xFFEAF4FF), shape = RoundedCornerShape(12.dp)) {
                Image(
                    painter = painterResource(id = R.drawable.app_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .padding(4.dp)
                        .size(34.dp)
                )
            }
            Text(text = "안심하이웨이 AI", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B3A78))
        }
        Icon(Icons.Default.Notifications, contentDescription = null, tint = Color(0xFF1B2B4A))
    }
}

@Composable
private fun ScoreCard(scoreText: String, score: Double, isActive: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Safety Risk Score", fontSize = 14.sp, color = Color(0xFF53627C))
                Icon(
                    Icons.Default.Info,
                    contentDescription = null,
                    tint = Color(0xFF8090A8),
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(text = scoreText, fontSize = 58.sp, fontWeight = FontWeight.Bold, color = scoreColor(score))
                Text(text = " /100", fontSize = 22.sp, color = Color(0xFF667085), modifier = Modifier.padding(bottom = 10.dp))
            }
            LinearProgressIndicator(
                progress = { (score / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = scoreColor(score),
                trackColor = Color(0xFFE8EEF6)
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = "0", fontSize = 12.sp, color = Color(0xFF667085))
                Text(text = "50", fontSize = 12.sp, color = Color(0xFF667085))
                Text(text = "100", fontSize = 12.sp, color = Color(0xFF667085))
            }
            Text(
                text = if (isActive) riskLabel(score) else "대기 중",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = scoreColor(score),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun QuietRecordingCard(isActive: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = Color(0xFF0B66D8),
            shape = RoundedCornerShape(50)
        ) {
            Box(
                modifier = Modifier
                    .background(Brush.linearGradient(listOf(Color(0xFF0B66D8), Color(0xFF07A6C8))))
                    .padding(16.dp)
            ) {
                Icon(Icons.Default.Timeline, contentDescription = null, tint = Color.White)
            }
        }
        Column(modifier = Modifier.padding(start = 14.dp)) {
            Text(
                text = if (isActive) "조용히 기록 중" else "기록 대기 중",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0B3A78)
            )
            Text(
                text = if (isActive) "안전 운전을 응원합니다." else "주행 시작을 누르면 기록합니다.",
                fontSize = 12.sp,
                color = Color(0xFF667085)
            )
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    helper: String,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false,
    icon: @Composable (() -> Unit)? = null
) {
    Card(
        modifier = modifier.defaultMinSize(minHeight = 94.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = Color(0xFFEAF4FF), shape = RoundedCornerShape(50)) {
                Box(modifier = Modifier.padding(9.dp)) {
                    if (icon != null) {
                        icon()
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = title, fontSize = 12.sp, color = Color(0xFF667085))
                Text(
                    text = value,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isWarning) MaterialTheme.colorScheme.error else Color(0xFF101828),
                    maxLines = 2
                )
                Text(text = helper, fontSize = 11.sp, color = Color(0xFF667085), maxLines = 2)
            }
        }
    }
}

@Composable
private fun MonitoringRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, fontSize = 14.sp, color = Color(0xFF667085))
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF101828),
            textAlign = TextAlign.End,
            maxLines = 2,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun eventText(window: InferenceWindowEntity?): String {
    val type = window?.drivingEventType ?: return "-"
    val source = when (type) {
        "SHARP_TURN_CANDIDATE" -> if (window.gpsBasedEvent == 1) "방향/센서 기반" else "자이로 기반"
        "HARSH_BRAKING_CANDIDATE", "HARSH_ACCELERATION_CANDIDATE" -> "속도 변화 기반"
        else -> "센서 기반"
    }
    val label = when (type) {
        "HARSH_BRAKING_CANDIDATE" -> "급감속 후보"
        "HARSH_ACCELERATION_CANDIDATE" -> "급가속 후보"
        "SHARP_TURN_CANDIDATE" -> "급회전 후보"
        "MOTION_SPIKE_CANDIDATE" -> "흔들림 후보"
        else -> type
    }
    return "$label · $source"
}

private fun bearingSourceText(window: InferenceWindowEntity?): String {
    return when (window?.bearingSource) {
        "LOCATION_PROVIDER_BEARING" -> "위치 방향"
        "LOCATION_BEARING_TO" -> "이동 방향"
        "DEVICE_COMPASS_HEADING" -> "휴대폰 방향"
        "LOCATION_BEARING_WAITING_FOR_MOVEMENT" -> "이동 시 방향 표시"
        null -> "-"
        else -> window.bearingSource
    }
}

private fun speedSourceText(window: InferenceWindowEntity?): String {
    return when (window?.speedSource) {
        "LOCATION_PROVIDER_SPEED" -> "위치 속도"
        "LOCATION_DISTANCE_TIME" -> "이동 거리 계산"
        "LOCATION_STATIONARY" -> "정지 추정"
        null -> "-"
        else -> window.speedSource
    }
}

private fun directionText(bearing: Double): String {
    val labels = arrayOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")
    val normalized = ((bearing % 360.0) + 360.0) % 360.0
    val index = ((normalized + 22.5) / 45.0).toInt() % labels.size
    return labels[index]
}

@Composable
private fun scoreColor(score: Double): Color {
    return when {
        score >= 75.0 -> MaterialTheme.colorScheme.error
        score >= 55.0 -> Color(0xFFE88600)
        else -> Color(0xFF0B66D8)
    }
}

private fun riskLabel(score: Double): String {
    return when {
        score >= 75.0 -> "높은 주의"
        score >= 55.0 -> "주의"
        score > 0.0 -> "낮은 위험"
        else -> "기록 준비 중"
    }
}

private fun formatScore(value: Double): String = String.format("%.1f", value)

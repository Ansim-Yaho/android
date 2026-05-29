package com.safehighway.ai.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safehighway.ai.classifier.TfliteSafetyClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DeveloperScreen() {
    val context = LocalContext.current
    val tfliteDiagnostic = remember { mutableStateOf("TFLite diagnostic: checking...") }

    LaunchedEffect(Unit) {
        tfliteDiagnostic.value = withContext(Dispatchers.IO) {
            val classifier = TfliteSafetyClassifier(context.applicationContext)
            try {
                val result = classifier.executeNormalizedInference(FloatArray(100 * 8))
                buildString {
                    appendLine("TFLite ready: ${classifier.isReady()}")
                    appendLine("model_version: ${classifier.modelVersionName()}")
                    appendLine(classifier.tensorSummary())
                    appendLine("self_test_valid: ${result.isValid}")
                    appendLine("risk_probability: ${String.format("%.6f", result.riskProbabilityLocal)}")
                    appendLine("safety_risk_score: ${String.format("%.2f", result.safetyRiskScoreLocal)}")
                    if (!result.isValid) {
                        appendLine("error: ${result.errorMessage ?: classifier.initializationErrorMessage() ?: "unknown"}")
                    }
                }
            } finally {
                classifier.closeClassifier()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1E1E1E))
            .padding(24.dp)
    ) {
        Text(
            text = "SYSTEM METRICS (DEVELOPER MODE)",
            color = Color(0xFF00FF00),
            fontSize = 16.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(vertical = 16.dp)
        )

        val debugConsoleLines = listOf(
            "VoiceAlertEngine: installed",
            "strong_alert_enabled: false",
            "policy gate: closed",
            "last suppressed reason: STRONG_ALERT_DISABLED"
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp), // 💡 .png -> .dp 수정 완료
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black)
                .padding(16.dp)
        ) {
            debugConsoleLines.forEach { line ->
                Text(
                    text = line,
                    color = Color(0xFF00FF00),
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Text(
                text = tfliteDiagnostic.value,
                color = Color(0xFF00FF00),
                fontSize = 14.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

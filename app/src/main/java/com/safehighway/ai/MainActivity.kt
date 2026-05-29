package com.safehighway.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.safehighway.ai.data.UserSettingsRepository
import com.safehighway.ai.data.entity.InferenceWindowEntity
import com.safehighway.ai.ui.theme.SafeHighwayAITheme
import com.safehighway.ai.ui.monitoring.MonitoringScreen
import com.safehighway.ai.ui.onboarding.OnboardingScreen
import com.safehighway.ai.ui.report.ReportScreen
import com.safehighway.ai.ui.settings.SettingsScreen

enum class AppScreen {
    ONBOARDING,
    MONITORING,
    REPORT,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private lateinit var settingsRepository: UserSettingsRepository
    private var pendingMonitoringStartAfterPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsRepository = UserSettingsRepository(applicationContext)

        setContent {
            SafeHighwayAITheme {
                var currentScreen by remember {
                    mutableStateOf(
                        if (settingsRepository.get().onboardingCompleted) {
                            AppScreen.MONITORING
                        } else {
                            AppScreen.ONBOARDING
                        }
                    )
                }

                val isMonitoringActive by viewModel.isMonitoringActive.collectAsState()
                val riskCandidateCount by viewModel.riskCandidateCount.collectAsState()
                val detectedWindows by viewModel.detectedWindows.collectAsState()
                val finalTripReport by viewModel.finalTripReport.collectAsState()
                val recentTripReports by viewModel.recentTripReports.collectAsState()
                val selectedReportWindows by viewModel.selectedReportWindows.collectAsState()

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (currentScreen == AppScreen.ONBOARDING) {
                        OnboardingScreen(
                            onConsentComplete = { uploadConsent ->
                                settingsRepository.completeOnboarding(uploadConsent)
                                requestMissingRuntimePermissions()
                                currentScreen = AppScreen.MONITORING
                            }
                        )
                    } else {
                        Scaffold(
                            bottomBar = {
                                NavigationBar {
                                    NavigationBarItem(
                                        selected = currentScreen == AppScreen.MONITORING,
                                        onClick = { currentScreen = AppScreen.MONITORING },
                                        label = { Text("주행") },
                                        icon = { Icon(Icons.Default.Home, contentDescription = "주행") }
                                    )
                                    NavigationBarItem(
                                        selected = currentScreen == AppScreen.REPORT,
                                        onClick = { currentScreen = AppScreen.REPORT },
                                        label = { Text("리포트") },
                                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "리포트") }
                                    )
                                    NavigationBarItem(
                                        selected = currentScreen == AppScreen.SETTINGS,
                                        onClick = { currentScreen = AppScreen.SETTINGS },
                                        label = { Text("설정") },
                                        icon = { Icon(Icons.Default.Settings, contentDescription = "설정") }
                                    )
                                }
                            }
                        ) { paddingValues ->
                            Box(modifier = Modifier.padding(paddingValues)) {
                                when (currentScreen) {
                                    AppScreen.MONITORING -> MonitoringScreenWithControls(
                                        isActive = isMonitoringActive,
                                        currentRiskCandidateCount = riskCandidateCount,
                                        detectedWindows = detectedWindows,
                                        onToggleMonitoring = { active ->
                                            if (active) {
                                                if (requestMissingRuntimePermissions()) {
                                                    pendingMonitoringStartAfterPermission = true
                                                } else {
                                                    viewModel.startMonitoring()
                                                }
                                            } else {
                                                pendingMonitoringStartAfterPermission = false
                                                viewModel.stopMonitoring()
                                            }
                                        }
                                    )
                                    AppScreen.REPORT -> ReportScreen(
                                        reportEntity = finalTripReport,
                                        reportHistory = recentTripReports,
                                        windowList = selectedReportWindows,
                                        onSelectReport = viewModel::selectTripReport
                                    )
                                    AppScreen.SETTINGS -> SettingsScreen()
                                    AppScreen.ONBOARDING -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::settingsRepository.isInitialized) {
            viewModel.syncWithForegroundServiceState()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.syncWithForegroundServiceState()
    }

    private fun requestMissingRuntimePermissions(): Boolean {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQUEST_PERMISSIONS_CODE)
        }
        settingsRepository.setRuntimePermissionPromptShown(true)
        return missing.isNotEmpty()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSIONS_CODE || !pendingMonitoringStartAfterPermission) return
        pendingMonitoringStartAfterPermission = false
        viewModel.startMonitoring()
    }

    companion object {
        private const val REQUEST_PERMISSIONS_CODE = 4301
    }
}

@Composable
fun MonitoringScreenWithControls(
    isActive: Boolean,
    currentRiskCandidateCount: Int,
    detectedWindows: List<InferenceWindowEntity>,
    onToggleMonitoring: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(modifier = Modifier.weight(1f)) {
            MonitoringScreen(
                isActive = isActive,
                currentRiskCandidateCount = currentRiskCandidateCount,
                collectedWindowCount = detectedWindows.size,
                latestWindow = detectedWindows.maxByOrNull { it.timestampMs }
            )
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isActive) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.18f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
                }
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isActive) "분석 상태: 작동 중" else "분석 상태: 대기 중",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isActive) {
                            "속도, 방향, 안전 점수를 기록하고 있습니다."
                        } else {
                            "주행 시작을 누르면 안전 기록을 시작합니다."
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { onToggleMonitoring(!isActive) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(text = if (isActive) "주행 종료" else "주행 시작", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

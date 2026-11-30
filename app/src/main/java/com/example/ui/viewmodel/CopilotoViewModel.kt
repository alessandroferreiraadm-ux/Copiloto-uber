package com.example.ui.viewmodel

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.prefs.ThemePreference
import com.example.data.prefs.UserSettingsRepository
import com.example.data.prefs.WorkbenchSettings
import com.example.data.telemetry.AccessibilityTelemetryStore
import com.example.data.telemetry.TelemetryState
import com.example.domain.ReportFormatter
import com.example.domain.SystemAuthStatus
import com.example.domain.TargetAppInfo
import com.example.service.CopilotoAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CopilotoViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = UserSettingsRepository(application)

    val settings: StateFlow<WorkbenchSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WorkbenchSettings()
    )

    val telemetry: StateFlow<TelemetryState> = AccessibilityTelemetryStore.state

    private val _systemStatus = MutableStateFlow(SystemAuthStatus())
    val systemStatus: StateFlow<SystemAuthStatus> = _systemStatus.asStateFlow()

    init {
        refreshSystemStatus()
        viewModelScope.launch {
            settings.collect {
                refreshSystemStatus()
            }
        }
        viewModelScope.launch {
            telemetry.collect { state ->
                _systemStatus.value = _systemStatus.value.copy(
                    isServiceConnected = state.serviceConnected
                )
            }
        }
    }

    fun refreshSystemStatus() {
        val ctx = getApplication<Application>()
        val targetPkg = settings.value.targetPackage
        val enabledInSettings = isAccessibilityServiceEnabled(ctx)
        val targetInfo = queryTargetPackageInfo(ctx, targetPkg)

        _systemStatus.value = SystemAuthStatus(
            isEnabledInSystemSettings = enabledInSettings,
            isServiceConnected = telemetry.value.serviceConnected,
            targetApp = targetInfo
        )
    }

    fun setReferenceScreenActive(active: Boolean) {
        AccessibilityTelemetryStore.setReferenceModeActive(active)
    }

    fun resetReferenceTest() {
        AccessibilityTelemetryStore.resetReferenceTest()
    }

    fun buildDiagnosticReport(): String {
        refreshSystemStatus()
        return ReportFormatter.buildFullReport(_systemStatus.value, telemetry.value)
    }

    fun testOfflineParser(rawText: String) {
        AccessibilityTelemetryStore.testOfflineParse(rawText)
    }

    fun clearLogs() {
        AccessibilityTelemetryStore.clearLogs()
    }

    fun resetDiagnostics() {
        AccessibilityTelemetryStore.resetDiagnostics()
    }

    fun setIncludeNotImportantViews(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setIncludeNotImportantViews(enabled) }
    }

    fun setInspectAllWindows(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setInspectAllWindows(enabled) }
    }

    fun setPreserveLastValidOffer(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setPreserveLastValidOffer(enabled) }
    }

    fun setThrottleUiMs(ms: Int) {
        viewModelScope.launch { settingsRepository.setThrottleUiMs(ms) }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { settingsRepository.setThemePreference(theme) }
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, CopilotoAccessibilityService::class.java)
        val expectedFlat = expectedComponent.flattenToString()
        val expectedShort = expectedComponent.flattenToShortString()

        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()

        val inSecureSetting = enabledServices
            .split(':')
            .any { it.equals(expectedFlat, ignoreCase = true) || it.equals(expectedShort, ignoreCase = true) }

        if (inSecureSetting) return true

        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val activeList = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
        return activeList.any { info ->
            val svcInfo = info.resolveInfo?.serviceInfo
            svcInfo?.packageName == context.packageName &&
                svcInfo.name == CopilotoAccessibilityService::class.java.name
        }
    }

    private fun queryTargetPackageInfo(context: Context, packageName: String): TargetAppInfo {
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            TargetAppInfo(
                packageName = packageName,
                isInstalled = true,
                versionName = info.versionName
            )
        }.getOrElse {
            TargetAppInfo(
                packageName = packageName,
                isInstalled = false,
                versionName = null
            )
        }
    }
}

package com.legacybridge.app.ui.state

import com.legacybridge.app.platform.InstalledGameItem
import com.legacybridge.app.shizuku.ExternalDataSummary
import com.legacybridge.core.doctor.CrashSignatureMatch
import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.CompatibilityVerdict
import com.legacybridge.core.model.DeviceProfile
import com.legacybridge.core.model.PatchOptions
import com.legacybridge.core.model.PatchResult
import com.legacybridge.core.model.PatchStep
import java.io.File

enum class AppTab {
    WORKBENCH,
    PATCHER,
    RUNTIME,
    DOCTOR,
}

data class LegacyBridgeUiState(
    val activeTab: AppTab = AppTab.WORKBENCH,
    val darkTheme: Boolean = true,
    val deviceProfile: DeviceProfile = DeviceProfile(
        apiLevel = 35,
        androidRelease = "15",
        modelName = "Android Device",
        supportedAbis = listOf("arm64-v8a"),
        supported32BitAbis = emptyList(),
        supported64BitAbis = listOf("arm64-v8a"),
        pageSizeBytes = 16384,
        shizukuAvailable = false,
        shizukuPermissionGranted = false,
        maxRefreshRateHz = 120,
    ),
    val isScanning: Boolean = false,
    val selectedSourceFile: File? = null,
    val selectedSplitFiles: List<File> = emptyList(),
    val inspectionReport: ApkInspectionReport? = null,
    val verdict: CompatibilityVerdict? = null,
    val patchOptions: PatchOptions = PatchOptions(),
    val isPatching: Boolean = false,
    val currentPatchStep: PatchStep? = null,
    val patchStepMessage: String = "",
    val patchResult: PatchResult? = null,
    val externalDataSummary: ExternalDataSummary = ExternalDataSummary(),
    val hasSavedBackupForPackage: Boolean = false,
    val installedGames: List<InstalledGameItem> = emptyList(),
    val showOnlyLegacyApps: Boolean = true,
    val runtimeSearchQuery: String = "",
    val selectedRuntimePackage: String? = null,
    val doctorTargetPackage: String = "",
    val doctorLogInput: String = "",
    val doctorMatches: List<CrashSignatureMatch> = emptyList(),
    val isCapturingLogcat: Boolean = false,
    val isRunningShizukuOp: Boolean = false,
    val shizukuOpStatus: String = "",
    val bannerMessage: String? = null,
)

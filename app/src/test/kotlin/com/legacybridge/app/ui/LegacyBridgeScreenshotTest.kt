package com.legacybridge.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.legacybridge.app.platform.InstalledGameItem
import com.legacybridge.app.ui.state.AppTab
import com.legacybridge.app.ui.state.LegacyBridgeUiState
import com.legacybridge.core.doctor.CrashSignatureCatalog
import com.legacybridge.core.inspect.CompatibilityVerdictEngine
import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.DeviceProfile
import com.legacybridge.core.model.ElfAlignmentStatus
import com.legacybridge.core.model.ElfLibraryReport
import com.legacybridge.core.model.GameEngine
import com.legacybridge.core.model.PatchResult
import com.legacybridge.core.model.SignatureInfo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "vi-rVN-w412dp-h915dp-420dpi")
class LegacyBridgeScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val flagshipDevice = DeviceProfile(
        apiLevel = 36,
        androidRelease = "16",
        modelName = "Pixel 9 Pro · Tensor G4",
        supportedAbis = listOf("arm64-v8a"),
        supported32BitAbis = emptyList(),
        supported64BitAbis = listOf("arm64-v8a"),
        pageSizeBytes = 16384,
        shizukuAvailable = true,
        shizukuPermissionGranted = true,
        maxRefreshRateHz = 120,
    )

    private val legacy64Report = ApkInspectionReport(
        sourceFileName = "shadowblade_classic_2017.xapk",
        sourceSizeBytes = 418_200_000L,
        isXapkOrBundle = true,
        packageName = "com.retro.shadowblade",
        appLabel = "ShadowBlade Classic",
        versionName = "1.4.2",
        versionCode = 142,
        minSdkVersion = 16,
        targetSdkVersion = 22,
        nativeAbis = setOf("arm64-v8a", "armeabi-v7a"),
        gameEngine = GameEngine.UNITY,
        elfReports = listOf(
            ElfLibraryReport("lib/arm64-v8a/libunity.so", "arm64-v8a", true, 0x1000, ElfAlignmentStatus.PATCHABLE_HEADER_ONLY, false, true),
            ElfLibraryReport("lib/arm64-v8a/libil2cpp.so", "arm64-v8a", true, 0x1000, ElfAlignmentStatus.REQUIRES_COMPAT_MODE, false, true),
            ElfLibraryReport("lib/arm64-v8a/libmain.so", "arm64-v8a", true, 0x4000, ElfAlignmentStatus.ALIGNED_16KB, true, true),
        ),
        signatureInfo = SignatureInfo(verified = true, v1 = true, v2 = false, v3 = false),
        extractNativeLibs = false,
        hasApacheHttpLegacy = false,
        hasPageSizeCompat = false,
        hasRequestLegacyExternalStorage = false,
        hasUsesCleartextTraffic = false,
        maxAspectRatio = null,
        obbEntries = listOf("main.142.com.retro.shadowblade.obb"),
    )

    private val arm32OnlyReport = legacy64Report.copy(
        sourceFileName = "novastrike_2013.apk",
        packageName = "com.gameloft.novastrike",
        appLabel = "NovaStrike 2013",
        versionName = "1.0.9",
        targetSdkVersion = 19,
        nativeAbis = setOf("armeabi-v7a"),
        gameEngine = GameEngine.GAMELOFT,
        elfReports = listOf(
            ElfLibraryReport("lib/armeabi-v7a/libnovastrike.so", "armeabi-v7a", false, 0x1000, ElfAlignmentStatus.REQUIRES_COMPAT_MODE, false, false),
        ),
        obbEntries = emptyList(),
    )

    private val sampleInstalledGames = listOf(
        InstalledGameItem(
            packageName = "com.retro.shadowblade",
            label = "ShadowBlade Classic",
            versionName = "1.4.2",
            targetSdkVersion = 22,
            minSdkVersion = 16,
            sourceApkPath = "/data/app/shadowblade/base.apk",
            isGameCategory = true,
            isLegacyTarget = true,
            currentDriver = "native",
            currentFpsCap = 60,
            currentDownscale = "0.8",
        ),
        InstalledGameItem(
            packageName = "com.classic.driftlegends",
            label = "Drift Legends 2016",
            versionName = "2.1.0",
            targetSdkVersion = 23,
            minSdkVersion = 15,
            sourceApkPath = "/data/app/drift/base.apk",
            isGameCategory = true,
            isLegacyTarget = true,
        ),
        InstalledGameItem(
            packageName = "com.indie.pixeldungeon",
            label = "Dungeon Relic HD",
            versionName = "1.8.4",
            targetSdkVersion = 26,
            minSdkVersion = 14,
            sourceApkPath = "/data/app/relic/base.apk",
            isGameCategory = true,
            isLegacyTarget = true,
        ),
    )

    @Test
    fun capture_01_workbench_diagnosed_dark() {
        val verdict = CompatibilityVerdictEngine.evaluate(legacy64Report, flagshipDevice)
        val state = LegacyBridgeUiState(
            activeTab = AppTab.WORKBENCH,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            inspectionReport = legacy64Report,
            verdict = verdict,
            patchOptions = verdict.recommendedPatchOptions,
            installedGames = sampleInstalledGames,
        )
        renderAndCapture(state, "01_workbench_diagnosed_dark.png")
    }

    @Test
    fun capture_02_workbench_arm32_wall_dark() {
        val verdict = CompatibilityVerdictEngine.evaluate(arm32OnlyReport, flagshipDevice)
        val state = LegacyBridgeUiState(
            activeTab = AppTab.WORKBENCH,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            inspectionReport = arm32OnlyReport,
            verdict = verdict,
            installedGames = sampleInstalledGames,
        )
        renderAndCapture(state, "02_workbench_arm32_wall_dark.png")
    }

    @Test
    fun capture_03_patcher_screen_dark() {
        val verdict = CompatibilityVerdictEngine.evaluate(legacy64Report, flagshipDevice)
        val state = LegacyBridgeUiState(
            activeTab = AppTab.PATCHER,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            selectedSourceFile = File("icey_playstore_base.apk"),
            inspectionReport = legacy64Report.copy(
                appLabel = "ICEY",
                packageName = "com.fantablade.icey",
                sourceFileName = "base.apk + 2 splits",
            ),
            verdict = verdict,
            patchOptions = verdict.recommendedPatchOptions.copy(
                spoofAndroidVersionInDex = true,
                spoofSdkInt = 31,
                spoofReleaseString = "12",
                bumpTargetSdk = true,
                targetSdkValue = 28,
            ),
            patchResult = PatchResult(
                outputApk = File("icey_patched.apk"),
                extractedObbFiles = listOf(File("main.142.com.fantablade.icey.obb")),
                splitApks = listOf(File("signed_split_config.arm64_v8a.apk"), File("signed_split_config.xxhdpi.apk")),
                appliedPatches = listOf(
                    "targetSdkVersion: 22 -> 28",
                    "DEX spoofed 14 Build.VERSION site(s) -> Android 12 (API 31)",
                    "android:pageSizeCompat=enabled(32)",
                    "Co-signed 2 companion Split APK(s) for multi-APK install",
                    "Re-signed APK (v1+v2+v3)",
                ),
                patchedElfCount = 1,
                compatOnlyElfCount = 1,
                spoofedDexSites = 14,
                signatureVerified = true,
                verifiedSchemes = "v1+v2+v3",
            ),
        )
        renderAndCapture(state, "03_patcher_screen_dark.png")
    }

    @Test
    fun capture_04_runtime_tuner_dark() {
        val state = LegacyBridgeUiState(
            activeTab = AppTab.RUNTIME,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            installedGames = sampleInstalledGames,
            selectedRuntimePackage = "com.retro.shadowblade",
        )
        renderAndCapture(state, "04_runtime_tuner_dark.png")
    }

    @Test
    fun capture_05_crash_doctor_dark() {
        val sampleLog = """
            12-05 19:12:04.101 E/PackageInstaller: Failure [INSTALL_FAILED_DEPRECATED_SDK_VERSION: targetSdk=22]
            12-05 19:13:20.415 E/AndroidRuntime: java.lang.ClassNotFoundException: org.apache.http.client.HttpClient
            12-05 19:13:22.008 E/libEGL: ANGLE eglCreateContext failed with EGL_BAD_CONFIG
        """.trimIndent()
        val state = LegacyBridgeUiState(
            activeTab = AppTab.DOCTOR,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            doctorTargetPackage = "com.retro.shadowblade",
            doctorLogInput = sampleLog,
            doctorMatches = CrashSignatureCatalog.analyzeLog(sampleLog),
        )
        renderAndCapture(state, "05_crash_doctor_dark.png")
    }

    @Test
    fun capture_06_workbench_light_mode() {
        val verdict = CompatibilityVerdictEngine.evaluate(legacy64Report, flagshipDevice)
        val state = LegacyBridgeUiState(
            activeTab = AppTab.WORKBENCH,
            darkTheme = false,
            deviceProfile = flagshipDevice,
            inspectionReport = legacy64Report,
            verdict = verdict,
            installedGames = sampleInstalledGames,
        )
        renderAndCapture(state, "06_workbench_light_mode.png")
    }

    @Test
    @Config(sdk = [34], qualifiers = "vi-rVN-w840dp-h520dp-320dpi")
    fun capture_07_tablet_landscape_rail() {
        val verdict = CompatibilityVerdictEngine.evaluate(legacy64Report, flagshipDevice)
        val state = LegacyBridgeUiState(
            activeTab = AppTab.WORKBENCH,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            inspectionReport = legacy64Report,
            verdict = verdict,
            installedGames = sampleInstalledGames,
        )
        renderAndCapture(state, "07_tablet_landscape_rail.png")
    }

    @Test
    fun capture_08_workbench_empty_state_dark() {
        val state = LegacyBridgeUiState(
            activeTab = AppTab.WORKBENCH,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            installedGames = sampleInstalledGames,
        )
        renderAndCapture(state, "08_workbench_empty_state_dark.png")
    }

    @Test
    fun capture_09_patcher_dex_spoof_options_dark() {
        val verdict = CompatibilityVerdictEngine.evaluate(legacy64Report, flagshipDevice)
        val state = LegacyBridgeUiState(
            activeTab = AppTab.PATCHER,
            darkTheme = true,
            deviceProfile = flagshipDevice,
            selectedSourceFile = File("icey_playstore_base.apk"),
            inspectionReport = legacy64Report.copy(
                appLabel = "ICEY",
                packageName = "com.fantablade.icey",
                sourceFileName = "base.apk + 2 splits",
            ),
            verdict = verdict,
            patchOptions = verdict.recommendedPatchOptions.copy(
                spoofAndroidVersionInDex = true,
                spoofSdkInt = 31,
                spoofReleaseString = "12",
                bumpTargetSdk = true,
                targetSdkValue = 28,
            ),
        )
        renderAndCapture(state, "09_patcher_dex_spoof_options_dark.png")
    }

    private fun renderAndCapture(state: LegacyBridgeUiState, fileName: String) {
        composeRule.setContent {
            LegacyBridgeApp(
                state = state,
                onSelectTab = {},
                onToggleTheme = {},
                onClearBanner = {},
                onPickApk = {},
                onConnectShizuku = {},
                onInspectInstalledGame = { _, _ -> },
                onUpdatePatchOptions = {},
                onApplyOsSpoofPreset = {},
                onRunPatch = {},
                onReplacePreservingData = {},
                onInstallViaShizuku = {},
                onInstallPatchedNative = {},
                onBackupGameData = {},
                onRestoreGameData = {},
                onDeployObb = {},
                onRuntimeFilterChange = {},
                onRuntimeSearchChange = {},
                onSelectRuntimeGame = {},
                onApplyRuntimeProfile = { _, _, _, _ -> },
                onGrantStorage = {},
                onLaunchGame = {},
                onDoctorPackageChange = {},
                onDoctorLogChange = {},
                onCaptureLogcat = {},
                onAnalyzeLog = {},
                onApplyDoctorFix = {},
            )
        }
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/$fileName")
    }
}

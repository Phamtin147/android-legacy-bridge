package com.legacybridge.core.inspect

import com.legacybridge.core.doctor.CrashSignatureCatalog
import com.legacybridge.core.doctor.DoctorFixAction
import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.CompatibilityTier
import com.legacybridge.core.model.DeviceProfile
import com.legacybridge.core.model.ElfAlignmentStatus
import com.legacybridge.core.model.ElfLibraryReport
import com.legacybridge.core.model.GameEngine
import com.legacybridge.core.model.GateKind
import com.legacybridge.core.model.GateStatus
import com.legacybridge.core.model.SignatureInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityVerdictAndDoctorTest {

    private val flagship64Only16KbDevice = DeviceProfile(
        apiLevel = 36,
        androidRelease = "16",
        modelName = "Snapdragon 8 Elite Flagship",
        supportedAbis = listOf("arm64-v8a"),
        supported32BitAbis = emptyList(),
        supported64BitAbis = listOf("arm64-v8a"),
        pageSizeBytes = 16384,
        shizukuAvailable = true,
        shizukuPermissionGranted = true,
        maxRefreshRateHz = 120,
    )

    @Test
    fun `detects Tier D hardware wall for 32-bit-only game on 64-bit-only SoC`() {
        val apk = sampleReport(nativeAbis = setOf("armeabi-v7a"), targetSdk = 21)
        val verdict = CompatibilityVerdictEngine.evaluate(apk, flagship64Only16KbDevice)

        assertEquals(CompatibilityTier.TIER_D_ARM32_HARDWARE_WALL, verdict.tier)
        val archGate = verdict.gates.first { it.kind == GateKind.ARCHITECTURE_GATE }
        assertEquals(GateStatus.BLOCKED, archGate.status)
        assertTrue(verdict.arm32BridgeTargets.any { it.name.contains("Project V7") })
        assertTrue(verdict.arm32BridgeTargets.any { it.name.contains("ZettaBridge") })
    }

    @Test
    fun `recommends Tier A Shizuku bypass without bumping targetSdk when 64-bit and aligned`() {
        val apk = sampleReport(
            nativeAbis = setOf("arm64-v8a"),
            targetSdk = 21,
            elfReports = listOf(
                ElfLibraryReport("lib/arm64-v8a/libgame.so", "arm64-v8a", true, 0x4000, ElfAlignmentStatus.ALIGNED_16KB, true, true),
            ),
            signatureInfo = SignatureInfo(verified = true, v1 = true, v2 = true, v3 = true),
            hasApacheHttpLegacy = true,
            extractNativeLibs = true,
            hasUsesCleartextTraffic = true,
        )
        val verdict = CompatibilityVerdictEngine.evaluate(apk, flagship64Only16KbDevice)

        assertEquals(CompatibilityTier.TIER_A_SHIZUKU_BYPASS, verdict.tier)
        assertTrue(verdict.preferShizukuDirectInstall)
        assertFalse("Must preserve original targetSdk when Shizuku bypass is available", verdict.recommendedPatchOptions.bumpTargetSdk)
    }

    @Test
    fun `recommends Tier B binary patch when 4KB ELF conflicts with 16KB kernel`() {
        val apk = sampleReport(
            nativeAbis = setOf("arm64-v8a"),
            targetSdk = 22,
            elfReports = listOf(
                ElfLibraryReport("lib/arm64-v8a/libunity.so", "arm64-v8a", true, 0x1000, ElfAlignmentStatus.PATCHABLE_HEADER_ONLY, false, true),
            ),
        )
        val verdict = CompatibilityVerdictEngine.evaluate(apk, flagship64Only16KbDevice)

        assertEquals(CompatibilityTier.TIER_B_BINARY_PATCH, verdict.tier)
        assertTrue(verdict.recommendedPatchOptions.enableAndroid16PageSizeCompat)
        assertTrue(verdict.recommendedPatchOptions.patchSafeElf16KbHeaders)
        assertTrue(verdict.recommendedPatchOptions.alignZip16Kb)
    }

    @Test
    fun `Crash Doctor accurately classifies classic Android 14-16 failure logs`() {
        val log = """
            05-12 19:10:01.102 E/PackageInstaller: Failure [INSTALL_FAILED_DEPRECATED_SDK_VERSION: App package must target at least SDK version 24]
            05-12 19:11:12.400 E/AndroidRuntime: java.lang.ClassNotFoundException: Didn't find class "org.apache.http.client.HttpClient"
            05-12 19:11:14.011 E/libEGL: ANGLE eglCreateContext failed with EGL_BAD_CONFIG
            05-12 19:11:15.222 E/linker: dlopen failed: LOAD segment not aligned to 16 KB (16384)
        """.trimIndent()

        val matches = CrashSignatureCatalog.analyzeLog(log)
        val actions = matches.map { it.fixAction }.toSet()
        assertTrue(DoctorFixAction.SHIZUKU_BYPASS_SDK_INSTALL in actions)
        assertTrue(DoctorFixAction.PATCH_APACHE_HTTP_LEGACY in actions)
        assertTrue(DoctorFixAction.TUNE_FORCE_NATIVE_GLES in actions)
        assertTrue(DoctorFixAction.PATCH_16KB_COMPAT_AND_ALIGN in actions)
    }

    private fun sampleReport(
        nativeAbis: Set<String>,
        targetSdk: Int,
        elfReports: List<ElfLibraryReport> = emptyList(),
        signatureInfo: SignatureInfo = SignatureInfo(true, true, false, false),
        hasApacheHttpLegacy: Boolean = false,
        extractNativeLibs: Boolean? = null,
        hasUsesCleartextTraffic: Boolean = false,
    ) = ApkInspectionReport(
        sourceFileName = "sample.apk",
        sourceSizeBytes = 25_000_000L,
        isXapkOrBundle = false,
        packageName = "com.example.classic",
        appLabel = "Classic Title",
        versionName = "1.2",
        versionCode = 12,
        minSdkVersion = 14,
        targetSdkVersion = targetSdk,
        nativeAbis = nativeAbis,
        gameEngine = GameEngine.UNITY,
        elfReports = elfReports,
        signatureInfo = signatureInfo,
        extractNativeLibs = extractNativeLibs,
        hasApacheHttpLegacy = hasApacheHttpLegacy,
        hasPageSizeCompat = false,
        hasRequestLegacyExternalStorage = false,
        hasUsesCleartextTraffic = hasUsesCleartextTraffic,
        maxAspectRatio = null,
        obbEntries = emptyList(),
    )
}

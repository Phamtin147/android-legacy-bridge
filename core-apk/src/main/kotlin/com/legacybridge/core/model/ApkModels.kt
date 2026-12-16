package com.legacybridge.core.model

import java.io.File

enum class GameEngine(val displayName: String) {
    UNITY("Unity Engine"),
    UNREAL("Unreal Engine"),
    COCOS2DX("Cocos2d-x"),
    GODOT("Godot Engine"),
    LIBGDX("libGDX"),
    GAMELOFT("Gameloft Legacy Engine"),
    MONODROID("Xamarin / Mono"),
    NATIVE_NDK("Native C/C++ (NDK)"),
    JAVA_ANDROID("Java / Dalvik SDK"),
}

enum class ElfAlignmentStatus {
    ALIGNED_16KB,
    PATCHABLE_HEADER_ONLY,
    REQUIRES_COMPAT_MODE,
    INVALID_OR_UNREADABLE,
}

data class ElfSegmentInfo(
    val offset: Long,
    val vaddr: Long,
    val memSize: Long,
    val fileSize: Long,
    val flags: Int,
    val align: Long,
)

data class ElfLibraryReport(
    val entryPath: String,
    val abi: String,
    val is64Bit: Boolean,
    val minLoadAlign: Long,
    val status: ElfAlignmentStatus,
    val zipOffsetAligned16Kb: Boolean,
    val isStoredUncompressed: Boolean,
    val segments: List<ElfSegmentInfo> = emptyList(),
)

data class SignatureInfo(
    val verified: Boolean,
    val v1: Boolean,
    val v2: Boolean,
    val v3: Boolean,
    val errorSummary: String? = null,
)

data class ApkInspectionReport(
    val sourceFileName: String,
    val sourceSizeBytes: Long,
    val isXapkOrBundle: Boolean,
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val versionCode: Long,
    val minSdkVersion: Int,
    val targetSdkVersion: Int,
    val nativeAbis: Set<String>,
    val gameEngine: GameEngine,
    val elfReports: List<ElfLibraryReport>,
    val signatureInfo: SignatureInfo,
    val extractNativeLibs: Boolean?,
    val hasApacheHttpLegacy: Boolean,
    val hasPageSizeCompat: Boolean,
    val hasRequestLegacyExternalStorage: Boolean,
    val hasUsesCleartextTraffic: Boolean,
    val maxAspectRatio: Float?,
    val obbEntries: List<String>,
    val splitApkCount: Int = 0,
    val hasLegacyUnityJniBridge: Boolean = false,
) {
    val hasArm64: Boolean get() = nativeAbis.contains("arm64-v8a")
    val hasArm32Only: Boolean
        get() = nativeAbis.isNotEmpty() &&
            !hasArm64 &&
            !nativeAbis.contains("x86_64") &&
            nativeAbis.any { it.startsWith("armeabi") }

    val unaligned64BitElfs: List<ElfLibraryReport>
        get() = elfReports.filter {
            it.abi == "arm64-v8a" && it.status != ElfAlignmentStatus.ALIGNED_16KB
        }
}

enum class GateKind {
    INSTALL_GATE,
    ARCHITECTURE_GATE,
    BINARY_16KB_GATE,
    RUNTIME_GRAPHICS_GATE,
}

enum class GateStatus {
    PASS,
    WARNING,
    BLOCKED,
}

data class GateDiagnostic(
    val kind: GateKind,
    val status: GateStatus,
    val titleKey: String,
    val summary: String,
    val detail: String,
)

enum class CompatibilityTier {
    TIER_A_SHIZUKU_BYPASS,
    TIER_B_BINARY_PATCH,
    TIER_C_RUNTIME_TUNE,
    TIER_D_ARM32_HARDWARE_WALL,
}

enum class IssueSeverity {
    INFO,
    WARNING,
    CRITICAL,
}

data class CompatibilityIssue(
    val code: String,
    val severity: IssueSeverity,
    val title: String,
    val description: String,
    val fixHint: String,
)

data class Arm32BridgeTarget(
    val name: String,
    val projectUrl: String,
    val mechanism: String,
    val bestFor: String,
)

data class PatchOptions(
    val bumpTargetSdk: Boolean = false,
    val targetSdkValue: Int = 24,
    val spoofAndroidVersionInDex: Boolean = false,
    val spoofSdkInt: Int = 31,
    val spoofReleaseString: String = "12",
    val patchUnityJniBridgeDefaultMethods: Boolean = true,
    val injectApacheHttpLegacy: Boolean = true,
    val forceExtractNativeLibs: Boolean = true,
    val enableAndroid16PageSizeCompat: Boolean = true,
    val patchSafeElf16KbHeaders: Boolean = true,
    val alignZip16Kb: Boolean = true,
    val enableLegacyStorageFlags: Boolean = true,
    val enableCleartextTraffic: Boolean = true,
    val fixAspectRatioAndResizeable: Boolean = true,
    val resignV1V2V3: Boolean = true,
)

data class CompatibilityVerdict(
    val tier: CompatibilityTier,
    val gates: List<GateDiagnostic>,
    val issues: List<CompatibilityIssue>,
    val recommendedPatchOptions: PatchOptions,
    val preferShizukuDirectInstall: Boolean,
    val arm32BridgeTargets: List<Arm32BridgeTarget> = emptyList(),
)

enum class PatchStep {
    EXTRACTING_BUNDLE,
    PATCHING_MANIFEST,
    SPOOFING_DEX_ANDROID_VERSION,
    PATCHING_UNITY_JNIBRIDGE,
    PATCHING_ELF_HEADERS,
    ALIGNING_ZIP_16KB,
    SIGNING_APKSIG,
    VERIFYING_SIGNATURE,
    COMPLETED,
}

data class PatchResult(
    val outputApk: File,
    val extractedObbFiles: List<File>,
    val splitApks: List<File>,
    val appliedPatches: List<String>,
    val patchedElfCount: Int,
    val compatOnlyElfCount: Int,
    val spoofedDexSites: Int = 0,
    val patchedUnityProxyClasses: Int = 0,
    val signatureVerified: Boolean,
    val verifiedSchemes: String,
)

data class XapkContents(
    val baseApk: File,
    val splitApks: List<File>,
    val obbFiles: List<File>,
    val packageNameHint: String?,
)

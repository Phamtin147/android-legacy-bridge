package com.legacybridge.core.inspect

import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.Arm32BridgeTarget
import com.legacybridge.core.model.CompatibilityIssue
import com.legacybridge.core.model.CompatibilityTier
import com.legacybridge.core.model.CompatibilityVerdict
import com.legacybridge.core.model.DeviceProfile
import com.legacybridge.core.model.ElfAlignmentStatus
import com.legacybridge.core.model.GateDiagnostic
import com.legacybridge.core.model.GateKind
import com.legacybridge.core.model.GateStatus
import com.legacybridge.core.model.IssueSeverity
import com.legacybridge.core.model.PatchOptions

/**
 * Evaluates a scanned APK/XAPK against the live Android device hardware & OS profile across
 * 4 deterministic gates: Install Gate, Architecture Gate, Binary/16KB Gate, and Runtime Gate.
 */
object CompatibilityVerdictEngine {

    private val defaultArm32Targets = listOf(
        Arm32BridgeTarget(
            name = "Project V7 (GPL-3.0)",
            projectUrl = "https://github.com/Jacqueb-1337/project-v7",
            mechanism = "64-bit host wrapper + ARM32 translation runtime",
            bestFor = "Unity 4.x / Cocos2d-x classic 32-bit titles",
        ),
        Arm32BridgeTarget(
            name = "ZettaBridge",
            projectUrl = "https://github.com/ZailoxTT/ZettaBridge",
            mechanism = "Userspace ARM32-to-ARM64 Dynarmic recompiler & NativeActivity launcher",
            bestFor = "NDK / NativeActivity & Unity IL2CPP 32-bit games (non-root)",
        ),
        Arm32BridgeTarget(
            name = "Tango32 / Mango (Root)",
            projectUrl = "https://github.com/ionTrix/Tango32",
            mechanism = "System-level ARM32-to-ARM64 native bridge via secondary zygote",
            bestFor = "Rooted Snapdragon 8 Gen 3 / 8 Elite devices needing near-native speed",
        ),
    )

    fun evaluate(
        report: ApkInspectionReport,
        device: DeviceProfile,
    ): CompatibilityVerdict {
        val issues = mutableListOf<CompatibilityIssue>()

        // 1. ARCHITECTURE GATE (32-bit vs 64-bit-only hardware check)
        val isArm32HardwareWall = report.hasArm32Only && !device.supports32BitArm
        val archGate = when {
            isArm32HardwareWall -> {
                issues += CompatibilityIssue(
                    code = "ARM32_ONLY_ON_64BIT_SOC",
                    severity = IssueSeverity.CRITICAL,
                    title = "Game 32-bit thuần trên CPU 64-bit-only",
                    description = "APK chỉ chứa thư viện ${report.nativeAbis.joinToString()} (thiếu arm64-v8a), trong khi CPU ${device.modelName} đã loại bỏ phần cứng AArch32.",
                    fixHint = "Không thể chạy native bằng vá manifest. Chuyển sang Project V7, ZettaBridge hoặc container Android 32-bit.",
                )
                GateDiagnostic(
                    kind = GateKind.ARCHITECTURE_GATE,
                    status = GateStatus.BLOCKED,
                    titleKey = "gate_arch",
                    summary = "Bị chặn phần cứng (32-bit-only)",
                    detail = "APK: ${report.nativeAbis.joinToString()} · Máy: ${device.supportedAbis.joinToString()}",
                )
            }
            report.nativeAbis.isEmpty() -> GateDiagnostic(
                kind = GateKind.ARCHITECTURE_GATE,
                status = GateStatus.PASS,
                titleKey = "gate_arch",
                summary = "Thuần Java/Dalvik (không phụ thuộc ABI)",
                detail = "Tương thích mọi CPU ARM64 / ARM32.",
            )
            report.hasArm64 -> GateDiagnostic(
                kind = GateKind.ARCHITECTURE_GATE,
                status = GateStatus.PASS,
                titleKey = "gate_arch",
                summary = "Có thư viện 64-bit (arm64-v8a)",
                detail = "ABI hỗ trợ: ${report.nativeAbis.joinToString()}",
            )
            else -> GateDiagnostic(
                kind = GateKind.ARCHITECTURE_GATE,
                status = GateStatus.WARNING,
                titleKey = "gate_arch",
                summary = "Chạy chế độ tương thích 32-bit phần cứng",
                detail = "Thiết bị vẫn hỗ trợ ${device.supported32BitAbis.joinToString()}.",
            )
        }

        // 2. INSTALL GATE (Android 14+ targetSdkVersion block & v1-only signatures)
        val blockedByLowSdk = device.blocksLowTargetSdk && report.targetSdkVersion < device.minimumInstallTargetSdk
        val missingModernSig = !report.signatureInfo.v2 && !report.signatureInfo.v3
        if (blockedByLowSdk) {
            issues += CompatibilityIssue(
                code = "LOW_TARGET_SDK_BLOCK",
                severity = IssueSeverity.CRITICAL,
                title = "targetSdkVersion=${report.targetSdkVersion} bị Android ${device.androidRelease} chặn cài",
                description = "Android ${device.androidRelease} (API ${device.apiLevel}) từ chối cài đặt APK có targetSdk dưới ${device.minimumInstallTargetSdk}.",
                fixHint = if (device.shizukuPermissionGranted) {
                    "Dùng Shizuku cài với --bypass-low-target-sdk-block (giữ nguyên hành vi runtime cũ của game)."
                } else {
                    "Cấp quyền Shizuku để cài vượt rào SDK gốc, hoặc nâng targetSdk lên ${device.minimumInstallTargetSdk} bằng trình vá APK."
                },
            )
        }
        if (missingModernSig) {
            issues += CompatibilityIssue(
                code = "LEGACY_V1_SIGNATURE",
                severity = IssueSeverity.WARNING,
                title = "Thiếu chữ ký APK Scheme v2/v3",
                description = "APK hiện chỉ có chữ ký v1 cũ hoặc chưa xác thực, dễ bị PackageInstaller từ chối.",
                fixHint = "Ký lại đồng thời v1 + v2 + v3 bằng apksig tích hợp.",
            )
        }
        val installGate = when {
            blockedByLowSdk || missingModernSig -> GateDiagnostic(
                kind = GateKind.INSTALL_GATE,
                status = if (blockedByLowSdk && !device.shizukuPermissionGranted) GateStatus.BLOCKED else GateStatus.WARNING,
                titleKey = "gate_install",
                summary = if (blockedByLowSdk) {
                    "Chặn targetSdk ${report.targetSdkVersion} (yêu cầu >= ${device.minimumInstallTargetSdk})"
                } else {
                    "Chữ ký v1 cũ, cần ký lại v2/v3"
                },
                detail = if (device.shizukuPermissionGranted) {
                    "Shizuku sẵn sàng vượt rào --bypass-low-target-sdk-block."
                } else {
                    "Có thể cài bằng Shizuku hoặc vá targetSdk + ký lại v2/v3."
                },
            )
            else -> GateDiagnostic(
                kind = GateKind.INSTALL_GATE,
                status = GateStatus.PASS,
                titleKey = "gate_install",
                summary = "Đạt chuẩn cài đặt (targetSdk ${report.targetSdkVersion}, v2/v3)",
                detail = "minSdk ${report.minSdkVersion} · targetSdk ${report.targetSdkVersion}",
            )
        }

        // 3. BINARY / 16KB / MANIFEST GATE
        val unaligned64 = report.unaligned64BitElfs
        val has16KbRisk = device.is16KbPageDevice && unaligned64.isNotEmpty()
        val hasUnityJniBridgeRisk = report.hasLegacyUnityJniBridge
        val unityJniBridgeCritical = hasUnityJniBridgeRisk && device.apiLevel >= 37
        val needsApacheHttp = !report.hasApacheHttpLegacy && report.targetSdkVersion <= 28
        val needsExtractNative = report.nativeAbis.isNotEmpty() && report.extractNativeLibs != true
        val needsCleartext = !report.hasUsesCleartextTraffic && report.targetSdkVersion <= 27

        if (hasUnityJniBridgeRisk) {
            issues += CompatibilityIssue(
                code = "LEGACY_UNITY_JNIBRIDGE_DEFAULT_METHOD",
                severity = if (unityJniBridgeCritical) IssueSeverity.CRITICAL else IssueSeverity.WARNING,
                title = "Unity JNIBridge cũ xung đột default method trên Android ${device.androidRelease}",
                description = "Game dùng Unity cũ có bitter.jnibridge.JNIBridge chưa hỗ trợ Java 8 default interface method. Trên Android 17 (API 37), ServiceConnection.onServiceConnected(ComponentName, IBinder, IBinderSession) gây crash NoSuchMethodError ngay khi mở game.",
                fixHint = "Bật mô-đun \"Vá Proxy default method Unity (Android 17 / JNIBridge)\" trong Trình vá APK.",
            )
        }

        if (has16KbRisk) {
            val patchableCount = unaligned64.count { it.status == ElfAlignmentStatus.PATCHABLE_HEADER_ONLY }
            issues += CompatibilityIssue(
                code = "ELF_4KB_ON_16KB_KERNEL",
                severity = IssueSeverity.CRITICAL,
                title = "${unaligned64.size} thư viện .so chưa căn lề 16KB",
                description = "Thiết bị đang dùng nhân 16KB page size. Có $patchableCount file nâng header an toàn và ${unaligned64.size - patchableCount} file cần bật android:pageSizeCompat + extractNativeLibs.",
                fixHint = "Áp dụng bản vá 16KB ZIP align + pageSizeCompat=\"true\" + extractNativeLibs=\"true\".",
            )
        }
        if (needsApacheHttp) {
            issues += CompatibilityIssue(
                code = "MISSING_APACHE_HTTP_LEGACY",
                severity = IssueSeverity.WARNING,
                title = "Chưa khai báo org.apache.http.legacy",
                description = "Game targetSdk <= 28 thường gọi Apache HTTP, dễ gây ClassNotFoundException trên Android đời cao.",
                fixHint = "Tự động bơm <uses-library org.apache.http.legacy required=\"false\"/>.",
            )
        }
        if (needsExtractNative) {
            issues += CompatibilityIssue(
                code = "EXTRACT_NATIVE_LIBS_FALSE",
                severity = IssueSeverity.WARNING,
                title = "android:extractNativeLibs chưa bật",
                description = "Giải nén thư viện .so ra đĩa giúp tránh lỗi mmap trên trang bộ nhớ 16KB và ZIP không căn lề.",
                fixHint = "Đặt android:extractNativeLibs=\"true\".",
            )
        }
        if (report.obbEntries.isNotEmpty()) {
            issues += CompatibilityIssue(
                code = "OBB_DEPLOYMENT_NEEDED",
                severity = IssueSeverity.INFO,
                title = "Kèm ${report.obbEntries.size} tệp dữ liệu OBB",
                description = "Android 11–16 chặn truy cập trực tiếp /Android/obb. Cần triển khai tự động qua Shizuku.",
                fixHint = "Dùng Shizuku chép thẳng vào /sdcard/Android/obb/${report.packageName}/.",
            )
        }

        val binaryGate = when {
            has16KbRisk || unityJniBridgeCritical -> GateDiagnostic(
                kind = GateKind.BINARY_16KB_GATE,
                status = GateStatus.BLOCKED,
                titleKey = "gate_binary",
                summary = if (unityJniBridgeCritical) {
                    "Unity JNIBridge crash trên Android ${device.androidRelease} (default method)"
                } else {
                    "Xung đột nhân 16KB (${unaligned64.size} file .so 4KB)"
                },
                detail = if (unityJniBridgeCritical) {
                    "Cần vá DEX bitter.jnibridge.JNIBridge để xử lý ServiceConnection Android 17."
                } else {
                    "Cần bật pageSizeCompat + extractNativeLibs + căn lề ZIP 16KB."
                },
            )
            hasUnityJniBridgeRisk || needsApacheHttp || needsExtractNative || needsCleartext || report.obbEntries.isNotEmpty() -> GateDiagnostic(
                kind = GateKind.BINARY_16KB_GATE,
                status = GateStatus.WARNING,
                titleKey = "gate_binary",
                summary = if (hasUnityJniBridgeRisk) {
                    "Cần vá Unity JNIBridge + cờ tương thích Manifest"
                } else {
                    "Cần vá cờ tương thích Manifest / OBB"
                },
                detail = "Engine: ${report.gameEngine.displayName} · OBB: ${report.obbEntries.size}",
            )
            else -> GateDiagnostic(
                kind = GateKind.BINARY_16KB_GATE,
                status = GateStatus.PASS,
                titleKey = "gate_binary",
                summary = "Thư viện nhị phân & Manifest ổn định",
                detail = "Engine: ${report.gameEngine.displayName} · Page: ${device.pageSizeBytes / 1024}KB",
            )
        }

        // 4. RUNTIME & GRAPHICS GATE
        val highRefreshRisk = device.maxRefreshRateHz >= 90 && report.targetSdkVersion <= 28
        val angleRisk = device.apiLevel >= 35 && report.targetSdkVersion <= 29
        if (highRefreshRisk) {
            issues += CompatibilityIssue(
                code = "HIGH_REFRESH_RATE_PHYSICS",
                severity = IssueSeverity.INFO,
                title = "Màn hình ${device.maxRefreshRateHz}Hz có thể gây lệch tốc độ game cũ",
                description = "Nhiều game cũ khóa bước vật lý theo 60Hz.",
                fixHint = "Giới hạn 60 FPS qua `cmd game set --fps 60` trong tab Tinh chỉnh.",
            )
        }
        if (angleRisk) {
            issues += CompatibilityIssue(
                code = "ANDROID15_ANGLE_DRIVER",
                severity = IssueSeverity.INFO,
                title = "Android ${device.androidRelease} có thể dùng ANGLE thay Native GLES",
                description = "Nếu gặp màn hình đen hoặc crash GLES, chuyển driver của game về `native`.",
                fixHint = "Đổi driver sang Native OpenGL ES trong tab Tinh chỉnh.",
            )
        }

        val runtimeGate = if (highRefreshRisk || angleRisk) {
            GateDiagnostic(
                kind = GateKind.RUNTIME_GRAPHICS_GATE,
                status = GateStatus.WARNING,
                titleKey = "gate_runtime",
                summary = "Khuyến nghị tinh chỉnh FPS 60 / Native GLES",
                detail = "Màn hình ${device.maxRefreshRateHz}Hz · Android ${device.androidRelease}",
            )
        } else {
            GateDiagnostic(
                kind = GateKind.RUNTIME_GRAPHICS_GATE,
                status = GateStatus.PASS,
                titleKey = "gate_runtime",
                summary = "Đồ họa & nhịp khung hình sẵn sàng",
                detail = "Hỗ trợ theo dõi Crash Doctor thời gian thực.",
            )
        }

        val preferShizukuDirect = !isArm32HardwareWall &&
            device.shizukuPermissionGranted &&
            blockedByLowSdk &&
            !has16KbRisk &&
            !unityJniBridgeCritical &&
            !missingModernSig

        val needsPatch = !isArm32HardwareWall && (
            has16KbRisk ||
                hasUnityJniBridgeRisk ||
                missingModernSig ||
                (blockedByLowSdk && !device.shizukuPermissionGranted) ||
                needsApacheHttp ||
                needsExtractNative ||
                needsCleartext
            )

        val tier = when {
            isArm32HardwareWall -> CompatibilityTier.TIER_D_ARM32_HARDWARE_WALL
            preferShizukuDirect -> CompatibilityTier.TIER_A_SHIZUKU_BYPASS
            needsPatch -> CompatibilityTier.TIER_B_BINARY_PATCH
            else -> CompatibilityTier.TIER_C_RUNTIME_TUNE
        }

        val recommendedPatch = PatchOptions(
            // Preserve original targetSdk when Shizuku is available so legacy runtime checks stay relaxed!
            bumpTargetSdk = blockedByLowSdk && !device.shizukuPermissionGranted,
            targetSdkValue = maxOf(device.minimumInstallTargetSdk, 24),
            patchUnityJniBridgeDefaultMethods = hasUnityJniBridgeRisk,
            injectApacheHttpLegacy = needsApacheHttp,
            forceExtractNativeLibs = report.nativeAbis.isNotEmpty(),
            enableAndroid16PageSizeCompat = device.apiLevel >= 35 || unaligned64.isNotEmpty(),
            patchSafeElf16KbHeaders = unaligned64.any { it.status == ElfAlignmentStatus.PATCHABLE_HEADER_ONLY },
            alignZip16Kb = true,
            enableLegacyStorageFlags = report.targetSdkVersion <= 29,
            enableCleartextTraffic = needsCleartext,
            fixAspectRatioAndResizeable = report.targetSdkVersion <= 28,
            resignV1V2V3 = true,
        )

        return CompatibilityVerdict(
            tier = tier,
            gates = listOf(installGate, archGate, binaryGate, runtimeGate),
            issues = issues,
            recommendedPatchOptions = recommendedPatch,
            preferShizukuDirectInstall = preferShizukuDirect,
            arm32BridgeTargets = if (isArm32HardwareWall) defaultArm32Targets else emptyList(),
        )
    }
}

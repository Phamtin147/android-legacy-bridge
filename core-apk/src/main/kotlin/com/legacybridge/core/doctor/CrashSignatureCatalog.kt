package com.legacybridge.core.doctor

enum class DoctorFixAction {
    SHIZUKU_BYPASS_SDK_INSTALL,
    PATCH_APACHE_HTTP_LEGACY,
    PATCH_EXTRACT_NATIVE_LIBS,
    PATCH_16KB_COMPAT_AND_ALIGN,
    PATCH_RESIGN_V2_V3,
    PATCH_CLEARTEXT_HTTP,
    PATCH_STORAGE_AND_DEPLOY_OBB,
    TUNE_FORCE_NATIVE_GLES,
    TUNE_LIMIT_60_FPS,
    HANDOFF_ARM32_TRANSLATOR,
    KEEP_LOW_TARGET_SDK_VIA_SHIZUKU,
    PATCH_UNITY_JNIBRIDGE_DEFAULT_METHODS,
}

data class CrashSignatureMatch(
    val id: String,
    val titleVi: String,
    val titleEn: String,
    val rootCauseVi: String,
    val rootCauseEn: String,
    val fixLabelVi: String,
    val fixLabelEn: String,
    val fixAction: DoctorFixAction,
    val matchedExcerpt: String,
)

object CrashSignatureCatalog {
    private data class Rule(
        val id: String,
        val regex: Regex,
        val titleVi: String,
        val titleEn: String,
        val rootCauseVi: String,
        val rootCauseEn: String,
        val fixLabelVi: String,
        val fixLabelEn: String,
        val fixAction: DoctorFixAction,
    )

    private val rules: List<Rule> = listOf(
        Rule(
            id = "unity_jnibridge_default_method",
            regex = Regex("NoSuchMethodError:.*public default|bitter\\.jnibridge\\.JNIBridge|android\\.app\\.IBinderSession", RegexOption.IGNORE_CASE),
            titleVi = "Lỗi Unity JNIBridge xung đột default method trên Android 17",
            titleEn = "Legacy Unity JNIBridge default interface method crash (Android 17)",
            rootCauseVi = "Android 17 (API 37) bổ sung default method mới như ServiceConnection.onServiceConnected(ComponentName, IBinder, IBinderSession). Lớp bitter.jnibridge.JNIBridge trong Unity 4/5/2017–2019 không hỗ trợ default interface method nên văng NoSuchMethodError ngay khi khởi chạy.",
            rootCauseEn = "Android 17 (API 37) added new default interface methods such as ServiceConnection.onServiceConnected(ComponentName, IBinder, IBinderSession). Legacy Unity's bitter.jnibridge.JNIBridge proxy does not handle default methods and throws NoSuchMethodError on launch.",
            fixLabelVi = "Vá Unity JNIBridge default method",
            fixLabelEn = "Patch Unity JNIBridge default methods",
            fixAction = DoctorFixAction.PATCH_UNITY_JNIBRIDGE_DEFAULT_METHODS,
        ),
        Rule(
            id = "deprecated_sdk_block",
            regex = Regex("INSTALL_FAILED_DEPRECATED_SDK_VERSION|App package must target at least SDK version", RegexOption.IGNORE_CASE),
            titleVi = "Android 14+ chặn cài đặt do targetSdkVersion quá thấp",
            titleEn = "Android 14+ blocked install due to low targetSdkVersion",
            rootCauseVi = "Hệ điều hành từ chối APK có targetSdkVersion dưới 23/24. Cài qua Shizuku với cờ --bypass-low-target-sdk-block sẽ giữ nguyên toàn bộ hành vi tương thích gốc của game.",
            rootCauseEn = "The OS rejects APKs targeting below SDK 23/24. Installing via Shizuku with --bypass-low-target-sdk-block preserves original legacy runtime behavior.",
            fixLabelVi = "Cài vượt rào SDK qua Shizuku",
            fixLabelEn = "Bypass SDK block via Shizuku",
            fixAction = DoctorFixAction.SHIZUKU_BYPASS_SDK_INSTALL,
        ),
        Rule(
            id = "no_matching_abis",
            regex = Regex("INSTALL_FAILED_NO_MATCHING_ABIS|ABI armeabi-v7a is not supported|32-bit.*not supported", RegexOption.IGNORE_CASE),
            titleVi = "Rào cản phần cứng: Game 32-bit trên CPU 64-bit thuần",
            titleEn = "Hardware wall: 32-bit game on 64-bit-only CPU",
            rootCauseVi = "Chip xử lý trên máy đã loại bỏ hoàn toàn chế độ thực thi ARM 32-bit (AArch32) trong khi APK chỉ có lib/armeabi-v7a.",
            rootCauseEn = "This SoC physically dropped AArch32 execution while the APK only ships lib/armeabi-v7a libraries.",
            fixLabelVi = "Mở hướng dẫn dịch nhị phân ARM32",
            fixLabelEn = "Open ARM32 translator handoff",
            fixAction = DoctorFixAction.HANDOFF_ARM32_TRANSLATOR,
        ),
        Rule(
            id = "elf_16kb_alignment",
            regex = Regex("16 KB|16384|LOAD segment.*not aligned|p_align|EINVAL.*mmap|zip entry.*not aligned", RegexOption.IGNORE_CASE),
            titleVi = "Lỗi căn lề bộ nhớ 16KB trên nhân Android 15/16",
            titleEn = "16KB page size alignment failure on Android 15/16",
            rootCauseVi = "Thư viện .so trong game được biên dịch căn lề 4KB cũ, không khớp trang bộ nhớ 16KB của nhân mới.",
            rootCauseEn = "Native .so libraries are 4KB-aligned and fail mmap on 16KB page-size kernels.",
            fixLabelVi = "Vá pageSizeCompat & căn lề ZIP 16KB",
            fixLabelEn = "Patch pageSizeCompat & 16KB ZIP align",
            fixAction = DoctorFixAction.PATCH_16KB_COMPAT_AND_ALIGN,
        ),
        Rule(
            id = "apache_http_missing",
            regex = Regex("ClassNotFoundException.*org\\.apache\\.http|NoClassDefFoundError.*org\\.apache\\.http", RegexOption.IGNORE_CASE),
            titleVi = "Thiếu thư viện hệ thống org.apache.http.legacy",
            titleEn = "Missing org.apache.http.legacy system library",
            rootCauseVi = "Android 9+ đã gỡ Apache HTTP khỏi classpath mặc định. Cần khai báo <uses-library org.apache.http.legacy> trong AndroidManifest.",
            rootCauseEn = "Android 9+ removed Apache HTTP from the boot classpath. Declaring <uses-library org.apache.http.legacy> restores it.",
            fixLabelVi = "Bơm org.apache.http.legacy vào APK",
            fixLabelEn = "Inject org.apache.http.legacy patch",
            fixAction = DoctorFixAction.PATCH_APACHE_HTTP_LEGACY,
        ),
        Rule(
            id = "extract_native_libs",
            regex = Regex("UnsatisfiedLinkError|dlopen failed.*library.*not found|couldn't find \".*\\.so\"", RegexOption.IGNORE_CASE),
            titleVi = "Không nạp được thư viện native (.so)",
            titleEn = "Failed to load native library (.so)",
            rootCauseVi = "Hệ thống không giải nén hoặc không ánh xạ được file .so từ APK (thường do thiếu android:extractNativeLibs=\"true\" hoặc thiếu split ABI).",
            rootCauseEn = "The linker could not load a native .so from the APK (commonly fixed by setting android:extractNativeLibs=\"true\").",
            fixLabelVi = "Bật extractNativeLibs=\"true\" & Vá lại",
            fixLabelEn = "Enable extractNativeLibs & Repatch",
            fixAction = DoctorFixAction.PATCH_EXTRACT_NATIVE_LIBS,
        ),
        Rule(
            id = "v1_signature_rejected",
            regex = Regex("INSTALL_PARSE_FAILED_NO_CERTIFICATES|Targeting R\\+.*requires.*APK Signature Scheme v2", RegexOption.IGNORE_CASE),
            titleVi = "Chữ ký APK v1 cũ bị Android 11+ từ chối",
            titleEn = "Legacy v1-only APK signature rejected",
            rootCauseVi = "APK chỉ được ký bằng JAR Signature v1 cũ. Android đời cao yêu cầu chữ ký APK Signature Scheme v2/v3.",
            rootCauseEn = "The APK uses legacy v1 signing only; modern Android requires APK Signature Scheme v2/v3.",
            fixLabelVi = "Ký lại APK chuẩn v1/v2/v3",
            fixLabelEn = "Re-sign APK with v1/v2/v3",
            fixAction = DoctorFixAction.PATCH_RESIGN_V2_V3,
        ),
        Rule(
            id = "cleartext_http_blocked",
            regex = Regex("Cleartext HTTP traffic to .* not permitted|UnknownServiceException.*CLEARTEXT", RegexOption.IGNORE_CASE),
            titleVi = "Kết nối HTTP không mã hóa của game bị chặn",
            titleEn = "Cleartext HTTP traffic blocked by Android 9+",
            rootCauseVi = "Game cũ tải tài nguyên/DLC qua giao thức http:// thuần, bị chính sách bảo mật mặc định của Android chặn.",
            rootCauseEn = "The game fetches assets over plain http://, blocked by Android's default network policy.",
            fixLabelVi = "Bật usesCleartextTraffic=\"true\"",
            fixLabelEn = "Enable usesCleartextTraffic",
            fixAction = DoctorFixAction.PATCH_CLEARTEXT_HTTP,
        ),
        Rule(
            id = "scoped_storage_obb",
            regex = Regex("Permission denied.*/Android/obb|EACCES.*/storage/emulated|FileNotFoundException.*\\.obb", RegexOption.IGNORE_CASE),
            titleVi = "Lỗi quyền truy cập dữ liệu OBB / Scoped Storage",
            titleEn = "Scoped Storage / OBB access denied",
            rootCauseVi = "Android 11–16 siết chặt thư mục /Android/obb và bộ nhớ chung, khiến game không tìm thấy tệp dữ liệu mở rộng.",
            rootCauseEn = "Android 11–16 restricts /Android/obb and legacy storage paths needed by old game assets.",
            fixLabelVi = "Cấp quyền Storage & triển khai OBB",
            fixLabelEn = "Grant Storage & Deploy OBB",
            fixAction = DoctorFixAction.PATCH_STORAGE_AND_DEPLOY_OBB,
        ),
        Rule(
            id = "gles_angle_crash",
            regex = Regex("libEGL|ANGLE|EGL_BAD_CONFIG|EGL_BAD_MATCH|eglCreateContext.*failed|Adreno-GSL|Mali.*GLES", RegexOption.IGNORE_CASE),
            titleVi = "Lỗi khởi tạo ngữ cảnh đồ họa OpenGL ES / ANGLE",
            titleEn = "OpenGL ES / ANGLE graphics context crash",
            rootCauseVi = "Trình dịch ANGLE (GLES-on-Vulkan) mặc định trên Android 15/16 không tương thích lệnh GLES 1.x/2.0 cũ của game.",
            rootCauseEn = "System ANGLE GLES-on-Vulkan translation conflicts with legacy OpenGL ES calls in this game.",
            fixLabelVi = "Chuyển sang Driver Native OpenGL ES",
            fixLabelEn = "Switch to Native OpenGL ES driver",
            fixAction = DoctorFixAction.TUNE_FORCE_NATIVE_GLES,
        ),
        Rule(
            id = "pending_intent_or_receiver_strict",
            regex = Regex("FLAG_IMMUTABLE|FLAG_MUTABLE|RECEIVER_EXPORTED|RECEIVER_NOT_EXPORTED|FileUriExposedException", RegexOption.IGNORE_CASE),
            titleVi = "Crash do nâng targetSdkVersion kích hoạt kiểm tra nghiêm ngặt",
            titleEn = "Crash caused by strict modern targetSdk runtime checks",
            rootCauseVi = "Khi nâng targetSdk lên cao (31–34+), Android ép PendingIntent/BroadcastReceiver/FileUri tuân thủ luật mới làm game cũ văng ngay. Giải pháp đúng là giữ targetSdk gốc và cài bằng Shizuku bypass.",
            rootCauseEn = "Bumping targetSdk to 31+ enforces PendingIntent/Receiver/FileUri rules that old games violate. Keep original targetSdk and install via Shizuku bypass instead.",
            fixLabelVi = "Giữ nguyên targetSdk gốc & cài qua Shizuku",
            fixLabelEn = "Keep original targetSdk via Shizuku",
            fixAction = DoctorFixAction.KEEP_LOW_TARGET_SDK_VIA_SHIZUKU,
        ),
        Rule(
            id = "high_refresh_frame_pacing",
            regex = Regex("Choreographer.*Skipped [0-9]{2,} frames|SurfaceFlinger.*refresh|FrameTracker.*120", RegexOption.IGNORE_CASE),
            titleVi = "Xung đột nhịp khung hình trên màn hình tần số quét cao",
            titleEn = "High refresh rate frame pacing anomaly",
            rootCauseVi = "Game cũ khóa logic vật lý theo 30/60Hz có thể giật hoặc chạy nhanh bất thường trên màn 120Hz.",
            rootCauseEn = "Classic engines tied to 30/60Hz timers often stutter or run fast on 120Hz panels.",
            fixLabelVi = "Khóa 60 FPS qua Game Mode",
            fixLabelEn = "Cap to 60 FPS via Game Mode",
            fixAction = DoctorFixAction.TUNE_LIMIT_60_FPS,
        ),
    )

    fun analyzeLog(rawLog: String): List<CrashSignatureMatch> {
        if (rawLog.isBlank()) return emptyList()
        val lines = rawLog.lines()
        val matches = mutableListOf<CrashSignatureMatch>()

        for (rule in rules) {
            val matchedLine = lines.firstOrNull { rule.regex.containsMatchIn(it) } ?: continue
            matches += CrashSignatureMatch(
                id = rule.id,
                titleVi = rule.titleVi,
                titleEn = rule.titleEn,
                rootCauseVi = rule.rootCauseVi,
                rootCauseEn = rule.rootCauseEn,
                fixLabelVi = rule.fixLabelVi,
                fixLabelEn = rule.fixLabelEn,
                fixAction = rule.fixAction,
                matchedExcerpt = matchedLine.trim().take(220),
            )
        }
        return matches
    }
}

<p align="center">
  <img src="assets/app_icon.png" alt="Android Legacy Bridge Icon" width="128" height="128" />
</p>

<h1 align="center">Android Legacy Bridge</h1>

<p align="center">
  <strong>Ứng dụng Android (Kotlin + Jetpack Compose) giúp chẩn đoán, vá tương thích APK/ELF 16KB, vá Unity JNIBridge (Android 17), cài vượt rào targetSdk thấp qua Shizuku, triển khai OBB, tinh chỉnh GPU/FPS và phân tích lỗi Crash cho các game Android cũ trên Android 12–17 (Không cần Root).</strong>
</p>

<p align="center">
  <a href="https://github.com/Phamtin147/android-legacy-bridge/releases"><img src="https://img.shields.io/badge/Release-v1.3.0-22C55E?style=flat-square" alt="Release v1.3.0" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%20--%2017%20(API%2026--37)-38BDF8?style=flat-square" alt="Android API 26-37" />
  <img src="https://img.shields.io/badge/Kotlin-2.1.10-7F52FF?style=flat-square" alt="Kotlin 2.1.10" />
  <img src="https://img.shields.io/badge/License-MIT-94A3B8?style=flat-square" alt="MIT License" />
</p>

---

## Tại sao game Android cũ không chạy được trên Android đời cao?

Trên Android 12, 13, 14, 15 và 16, một tựa game cũ có thể bị chặn bởi **4 lớp rào cản độc lập**. **Android Legacy Bridge** kiểm tra trực tiếp cả 4 lớp này trên phần cứng thật của máy trước khi đưa ra phương án xử lý chính xác:

| Lớp rào cản | Nguyên nhân kỹ thuật trên Android 12–16 | Cách Android Legacy Bridge xử lý (Không cần Root) |
| :--- | :--- | :--- |
| **1. Cổng cài đặt (`Install Gate`)** | Android 14 chặn `targetSdkVersion < 23`, Android 15/16 chặn `< 24` (`INSTALL_FAILED_DEPRECATED_SDK_VERSION`); Android 11+ từ chối chữ ký v1 cũ (`INSTALL_PARSE_FAILED_NO_CERTIFICATES`). | **Chế độ Shizuku**: Cài đặt trực tiếp bằng cờ gốc `pm install-create --bypass-low-target-sdk-block -r -g` để giữ nguyên hành vi runtime gốc của game. **Chế độ độc lập**: Vá `targetSdkVersion` + ký lại `v1 + v2 + v3` bằng `apksig`. |
| **2. Cổng nhị phân & Trang nhớ 16KB (`Binary / 16KB Gate`)** | Nhân 16KB page size trên Android 15/16 làm crash thư viện `.so` căn lề 4KB; thiếu `org.apache.http.legacy` gây `ClassNotFoundException`; thiếu `extractNativeLibs="true"`; Scoped Storage chặn truy cập `/Android/obb`. | Vá trực tiếp binary `AndroidManifest.xml` bằng **REAndroid/ARSCLib 1.4.0** (không cần `apktool`/`aapt2`), ghi đúng enum AOSP Android 16 `android:pageSizeCompat="enabled"` (`32`), nâng header `PT_LOAD` ELF 16KB an toàn, căn lề ZIP `.so` đúng `16384` byte, xả nén `.xapk`/`.apks` và chép `.obb` tự động. |
| **3. Cổng đồ họa & hiển thị (`Runtime / GPU Gate`)** | Màn hình 120Hz làm game cũ chạy nhanh gấp đôi (2x physics); trình dịch **ANGLE (GLES-on-Vulkan)** gây màn hình đen; màn hình dài 20:9 làm lệch tọa độ chạm. | Can thiệp từng game qua Shizuku `UserService`: đổi driver `Native OpenGL ES` / `ANGLE` (`angle_gl_driver_selection_pkgs`), khóa `60 FPS` / `30 FPS` và tỷ lệ độ phân giải (`cmd game set --fps --downscale`), vá `maxAspectRatio=2.4`, và bắt `logcat` qua **Bác sĩ Crash**. |
| **4. Cổng kiến trúc CPU (`32-bit ABI Gate`)** | Các chip flagship mới (Snapdragon 8 Gen 3 / 8 Elite, Dimensity 9300/9400, Tensor G2–G5) đã loại bỏ vật lý tập lệnh ARM 32-bit (`AArch32`). Game chỉ có `lib/armeabi-v7a` sẽ không thể chạy native bằng cách vá manifest. | Phát hiện chính xác 100% ở bước quét đầu tiên, chỉ rõ từng thư viện thiếu `arm64-v8a` và bàn giao 1 chạm sang các trình dịch nhị phân ARM32 chuyên dụng (**Project V7**, **ZettaBridge**, **Tango32 / Mango**). |

---

## Giao diện thực tế (Kết xuất Jetpack Compose + Material 3)

Thiết kế theo phong cách **Dark Technical Workbench** (hỗ trợ đầy đủ cả giao diện Tối OLED, giao diện Sáng và bố cục `NavigationRail` trên máy tính bảng / màn hình ngang), sử dụng 100% icon vector **Lucide Icons**.

| Chẩn đoán 4 Cổng (Dark) | Rào cản phần cứng 32-bit (Tier D) | Trình vá nhị phân & Ký lại APK |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01_workbench_diagnosed_dark.png" width="260" alt="Chẩn đoán 4 cổng tương thích" /> | <img src="docs/screenshots/02_workbench_arm32_wall_dark.png" width="260" alt="Cảnh báo phần cứng 32-bit" /> | <img src="docs/screenshots/03_patcher_screen_dark.png" width="260" alt="Trình vá nhị phân APK" /> |

| Tinh chỉnh GPU / FPS / Downscale | Bác sĩ Crash (Logcat Parser) | Chế độ Sáng (Light Mode) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/04_runtime_tuner_dark.png" width="260" alt="Tinh chỉnh GPU và FPS" /> | <img src="docs/screenshots/05_crash_doctor_dark.png" width="260" alt="Bác sĩ phân tích lỗi Crash" /> | <img src="docs/screenshots/06_workbench_light_mode.png" width="260" alt="Giao diện chế độ sáng" /> |

<p align="center">
  <img src="docs/screenshots/07_tablet_landscape_rail.png" width="680" alt="Bố cục màn hình ngang với NavigationRail" />
</p>

---

## Kiến trúc hệ thống

Dự án tách bạch hoàn toàn lõi xử lý nhị phân thuần JVM (`:core-apk`) khỏi tầng dịch vụ Android / Shizuku / Jetpack Compose (`:app`):

```mermaid
flowchart TD
    Input["Chon file APK / XAPK / APKS hoac Game da cai"] --> Inspector["Core Inspector (ApkInspector + ElfAlignmentAnalyzer)"]
    Device["Device Telemetry (API, ABI 32/64, PageSize 4KB/16KB, Shizuku)"] --> Verdict["CompatibilityVerdictEngine (4 Cong Chuan Doan)"]
    Inspector --> Verdict

    Verdict -->|"Tang A: Chan SDK thap / OBB"| Shizuku["Shizuku UserService (pm install --bypass-low-target-sdk-block)"]
    Verdict -->|"Tang B: Loi Manifest / 16KB / Chu ky v1"| Patcher["ApkPatchPipeline (ARSCLib + ELF 16KB + ZipAlign 16KB + apksig)"]
    Verdict -->|"Tang C: Do hoa ANGLE / 120Hz"| Tuner["Runtime Tuner (angle_gl_driver + cmd game fps/downscale)"]
    Verdict -->|"Tang D: 32-bit thuan tren CPU 64-bit-only"| Arm32["Ban giao trinh dich nhi phan (Project V7 / ZettaBridge)"]

    Patcher --> Shizuku
    Patcher --> NativeInstaller["Trinh cai dat Android mac dinh (FileProvider)"]
    Shizuku --> Doctor["Crash Doctor (Logcat 11 Signature Rules)"]
    Tuner --> Doctor
    Doctor -->|"1-cham ap dung ban va"| Patcher
```

---

## Tính năng chi tiết

### 1. Chẩn đoán APK / XAPK / APKS & Phần cứng (`Workbench`)
- Đọc trực tiếp thông số thật của điện thoại: `Build.VERSION.SDK_INT`, `Build.SUPPORTED_32_BIT_ABIS`, kích thước trang nhân Linux (`Os.sysconf(_SC_PAGESIZE)` phát hiện 4KB vs 16KB), tần số quét tối đa và trạng thái Shizuku.
- Quét trực tiếp cấu trúc nhị phân APK/XAPK không cần `aapt2` hay `apktool`: nhận diện Game Engine (`Unity`, `Unreal`, `Cocos2d-x`, `Godot`, `libGDX`, `Gameloft`), ABI nhị phân, kiểm tra chữ ký `v1/v2/v3`, phân tích từng đoạn `PT_LOAD` của mọi file `.so` (phân biệt file đã đạt 16KB, file có thể nâng `p_align = 0x4000` an toàn, và file chồng lấn trang `RX/RW` bắt buộc giữ nguyên kèm `pageSizeCompat`).

### 2. Trình vá tương thích nhị phân trực tiếp trên máy (`Patcher`)
- **Vá Unity `JNIBridge` default interface method cho Android 17 (`UnityJniBridgePatcher`)**: Tự động phát hiện và bọc lại `bitter.jnibridge.JNIBridge$a.invoke` trong bytecode DEX bằng `LBJniBridgeCompat` (DEX 035) để xử lý các Java 8 `default` interface method mới trên Android 17 (API 37) — tiêu biểu là `ServiceConnection.onServiceConnected(ComponentName, IBinder, IBinderSession)` gây crash `NoSuchMethodError` ngay khi mở trên mọi game Unity 4.x / 5.x / 2017–2019 (như ICEY).
- **Giả mạo phiên bản Android trong bytecode DEX (`DexSdkSpoofer` dùng `smali-dexlib2`)**: Tự động chuyển hướng các lệnh đọc `Build.VERSION.SDK_INT` và `Build.VERSION.RELEASE` trong mã game (giữ nguyên AndroidX/Material) về **Android 11 / 12 / 13** để vượt lỗi *"Không hỗ trợ phiên bản Android này"* (ví dụ ICEY trên One UI 7/8/9).
- **Hỗ trợ trọn bộ Split APK từ Google Play Store**: Tự động trích xuất `base.apk` cùng toàn bộ `splitSourceDirs` của game đã cài, ký đồng bộ v1+v2+v3 và cài đặt đa Split trực tiếp qua Android `PackageInstaller.Session` (hoặc Shizuku).
- Bơm `<uses-library android:name="org.apache.http.legacy" android:required="false" />`.
- Bật `android:extractNativeLibs="true"`, `android:requestLegacyExternalStorage="true"`, `android:preserveLegacyExternalStorage="true"`, `android:usesCleartextTraffic="true"`.
- Ghi thuộc tính chính thức của Android 16 `android:pageSizeCompat="enabled"` (`0x010106ab` = enum `32`).
- Nâng `android:maxAspectRatio="2.4"` & `android:resizeableActivity="true"` sửa lỗi khung hình dài 20:9.
- Căn lề ZIP chuẩn `16384` byte cho file `.so` không nén (`ApkZipAligner`) và ký lại đồng thời **Scheme v1 + v2 + v3** bằng khóa cục bộ RSA-2048 (`apksig`), tự xác thực bằng `ApkVerifier`.
- Giải nén và ký lại đồng bộ cả Split APKs & tệp `.obb` từ định dạng `.xapk` / `.apks`.

### 3. Tinh chỉnh Runtime không cần Root (`Runtime Tuner`)
- Quản lý danh sách game cũ đã cài (`targetSdk < 30`) hoặc toàn bộ ứng dụng người dùng.
- Chuyển đổi driver đồ họa theo từng package (`default` / `native` OpenGL ES / `angle` Vulkan) an toàn không ghi đè thiết lập của app khác.
- Thiết lập `cmd game set --fps <30|60> --downscale <0.6..1.0> <package>` sửa lỗi vật lý 120Hz và tối ưu độ nét.
- Cấp nhanh `MANAGE_EXTERNAL_STORAGE` / `LEGACY_STORAGE` và triển khai OBB vào `/sdcard/Android/obb/<package>/`.

### 4. Bác sĩ Crash (`Crash Doctor`)
- Thu thập `logcat` lọc theo package qua Shizuku hoặc cho phép dán trực tiếp thông báo lỗi thủ công (kể cả khi không cài Shizuku).
- Nhận diện 12 nhóm chữ ký lỗi game cũ kinh điển (bao gồm lỗi `NoSuchMethodError` Unity `JNIBridge` trên Android 17) và ánh xạ trực tiếp sang nút sửa 1 chạm.

---

## Cài đặt & Sử dụng

### Tải file APK biên dịch sẵn
1. Tải tệp `AndroidLegacyBridge-v1.0.0-debug.apk` tại mục [Releases](https://github.com/Phamtin147/android-legacy-bridge/releases).
2. Cài trực tiếp lên điện thoại Android 8.0–16 (bật cho phép cài đặt từ nguồn này).
3. *(Tùy chọn, khuyến nghị)* Cài **Shizuku** từ Play Store / GitHub, bật qua **Gỡ lỗi không dây (Wireless Debugging)** rồi bấm **Kết nối Shizuku** ngay trên màn hình chính để mở khóa tính năng cài vượt rào `targetSdk`, chép OBB, đổi driver ANGLE/GLES và giới hạn FPS.

### Tự biên dịch từ mã nguồn

Yêu cầu: **JDK 17** và **Android SDK (API 35/36)**.

```bash
# 1. Clone dự án
git clone https://github.com/Phamtin147/android-legacy-bridge.git
cd android-legacy-bridge

# 2. Chạy toàn bộ unit test lõi nhị phân (:core-apk) và kiểm thử UI (:app)
./gradlew :core-apk:test :app:testDebugUnitTest

# 3. Biên dịch tệp Debug APK
./gradlew :app:assembleDebug
# Kết quả: app/build/outputs/apk/debug/app-debug.apk
```

Cài trực tiếp sang điện thoại qua ADB:
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Cấu trúc mã nguồn

```text
android-legacy-bridge/
├── core-apk/                     # Lõi phân tích & vá nhị phân thuần Kotlin/JVM (không phụ thuộc Android)
│   └── src/main/kotlin/com/legacybridge/core/
│       ├── elf/                  # ElfAlignmentAnalyzer (ELF32/ELF64 PT_LOAD 16KB)
│       ├── inspect/              # ApkInspector, CompatibilityVerdictEngine (4 Cổng)
│       ├── patch/                # ManifestPatcher (ARSCLib), ApkZipAligner, ApkResigner (apksig), XapkBundleExtractor
│       └── doctor/               # CrashSignatureCatalog (11 mẫu lỗi crash)
├── app/                          # Ứng dụng Android Jetpack Compose + Material 3 + Shizuku AIDL
│   └── src/main/
│       ├── aidl/                 # ILegacyBridgeShellService.aidl
│       └── kotlin/com/legacybridge/app/
│           ├── shizuku/          # LegacyBridgeShellService (UID 2000), ShizukuBridgeManager
│           ├── platform/         # DeviceTelemetryProvider, InstalledGamesRepository, NativePackageInstaller
│           └── ui/               # Theme tokens, 4 màn hình Compose, ViewModel
├── assets/app_icon.png           # Biểu tượng ứng dụng 512x512
├── docs/screenshots/             # Ảnh chụp kết xuất Jetpack Compose thực tế (Roborazzi)
├── DESIGN.md & PRODUCT.md        # Tài liệu hệ thống thiết kế & đặc tả sản phẩm
└── .github/workflows/            # CI tự động chạy test và build APK trên GitHub Actions
```

## Giấy phép

Phát hành theo giấy phép [MIT License](LICENSE).

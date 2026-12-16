package com.legacybridge.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.Zap
import com.legacybridge.app.ui.components.TelemetryChip
import com.legacybridge.app.ui.state.LegacyBridgeUiState
import com.legacybridge.app.ui.theme.LocalLegacySemanticColors
import com.legacybridge.core.model.PatchOptions

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PatcherScreen(
    state: LegacyBridgeUiState,
    onPickApk: () -> Unit,
    onUpdateOptions: ((PatchOptions) -> PatchOptions) -> Unit,
    onApplyOsSpoofPreset: () -> Unit,
    onRunPatch: () -> Unit,
    onReplacePreservingData: () -> Unit,
    onInstallPatchedShizuku: () -> Unit,
    onInstallPatchedNative: () -> Unit,
    onBackupGameData: () -> Unit,
    onRestoreGameData: () -> Unit,
    onDeployObb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current
    val opts = state.patchOptions
    val report = state.inspectionReport

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "patcher_header") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, semantic.border),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = report?.appLabel ?: "Chưa chọn tệp nguồn",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = report?.let { "${it.sourceFileName} · targetSdk ${it.targetSdkVersion}" }
                                    ?: "Hỗ trợ .apk, .xapk và .apks (không cần Root)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onPickApk,
                            modifier = Modifier.heightIn(min = 44.dp),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.border),
                        ) {
                            Icon(Lucide.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Đổi tệp")
                        }
                    }
                }
            }

            if (state.isPatching || state.isRunningShizukuOp) {
                item(key = "patch_progress") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, semantic.border),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = state.shizukuOpStatus.ifBlank { state.patchStepMessage }.ifBlank { "Đang xử lý..." },
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = semantic.telemetry,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            state.patchResult?.let { res ->
                item(key = "patch_result") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = semantic.passContainer,
                        border = BorderStroke(1.dp, semantic.pass.copy(alpha = 0.5f)),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Lucide.CircleCheck,
                                    contentDescription = null,
                                    tint = semantic.onPassContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Đã xuất tệp APK tương thích",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = semantic.onPassContainer,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = res.outputApk.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = semantic.onPassContainer,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TelemetryChip(
                                    label = "SIG: ${res.verifiedSchemes.uppercase()}",
                                    tint = semantic.onPassContainer,
                                    bg = MaterialTheme.colorScheme.surfaceContainer,
                                )
                                if (res.patchedUnityProxyClasses > 0) {
                                    TelemetryChip(
                                        label = "JNIBRIDGE: ${res.patchedUnityProxyClasses}",
                                        tint = semantic.pass,
                                        bg = MaterialTheme.colorScheme.surfaceContainer,
                                    )
                                }
                                if (res.spoofedDexSites > 0) {
                                    TelemetryChip(
                                        label = "DEX SPOOF: ${res.spoofedDexSites}",
                                        tint = semantic.telemetry,
                                        bg = MaterialTheme.colorScheme.surfaceContainer,
                                    )
                                } else if (res.patchedUnityProxyClasses == 0) {
                                    TelemetryChip(
                                        label = "ELF16K: ${res.patchedElfCount} patched",
                                        tint = semantic.telemetry,
                                        bg = MaterialTheme.colorScheme.surfaceContainer,
                                    )
                                }
                                if (res.splitApks.isNotEmpty()) {
                                    TelemetryChip(
                                        label = "SPLITS: ${res.splitApks.size}",
                                        tint = semantic.warning,
                                        bg = MaterialTheme.colorScheme.surfaceContainer,
                                    )
                                } else if (res.extractedObbFiles.isNotEmpty()) {
                                    TelemetryChip(
                                        label = "OBB: ${res.extractedObbFiles.size}",
                                        tint = semantic.warning,
                                        bg = MaterialTheme.colorScheme.surfaceContainer,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            res.appliedPatches.forEach { change ->
                                Text(
                                    text = "• $change",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantic.onPassContainer.copy(alpha = 0.9f),
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            if (state.deviceProfile.shizukuPermissionGranted) {
                                Button(
                                    onClick = onReplacePreservingData,
                                    enabled = !state.isRunningShizukuOp,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Icon(Lucide.Zap, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Cài thay thế trọn gói (Giữ OBB & Data)")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (state.deviceProfile.shizukuPermissionGranted) {
                                    OutlinedButton(
                                        onClick = onInstallPatchedShizuku,
                                        enabled = !state.isRunningShizukuOp,
                                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                        shape = MaterialTheme.shapes.small,
                                        border = BorderStroke(1.dp, semantic.pass.copy(alpha = 0.5f)),
                                    ) {
                                        Text("Cài đè Shizuku", color = semantic.onPassContainer, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                OutlinedButton(
                                    onClick = onInstallPatchedNative,
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, semantic.pass.copy(alpha = 0.5f)),
                                ) {
                                    Icon(Lucide.Download, contentDescription = null, modifier = Modifier.size(15.dp), tint = semantic.onPassContainer)
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Cài mặc định", color = semantic.onPassContainer, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (state.deviceProfile.shizukuPermissionGranted) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onBackupGameData,
                                        enabled = !state.isRunningShizukuOp,
                                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                        shape = MaterialTheme.shapes.small,
                                        border = BorderStroke(1.dp, semantic.pass.copy(alpha = 0.4f)),
                                    ) {
                                        Icon(Lucide.HardDrive, contentDescription = null, modifier = Modifier.size(14.dp), tint = semantic.onPassContainer)
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Sao lưu OBB/Data", color = semantic.onPassContainer, style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = onRestoreGameData,
                                        enabled = !state.isRunningShizukuOp,
                                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                        shape = MaterialTheme.shapes.small,
                                        border = BorderStroke(1.dp, semantic.pass.copy(alpha = 0.4f)),
                                    ) {
                                        Text("Khôi phục OBB/Data", color = semantic.onPassContainer, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (res.extractedObbFiles.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = onDeployObb,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, semantic.pass.copy(alpha = 0.5f)),
                                ) {
                                    Icon(Lucide.HardDrive, contentDescription = null, modifier = Modifier.size(15.dp), tint = semantic.onPassContainer)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Chép ${res.extractedObbFiles.size} OBB từ XAPK vào /Android/obb/", color = semantic.onPassContainer)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "os_spoof_preset") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, semantic.telemetry.copy(alpha = 0.45f)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.ShieldCheck,
                                contentDescription = null,
                                tint = semantic.telemetry,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Sửa nhanh game báo \"Không hỗ trợ phiên bản Android này\"",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "Bật sẵn vá Unity JNIBridge (lỗi crash ServiceConnection Android 17) + giả mạo Build.VERSION.SDK_INT -> Android 12 + gom trọn Split APK từ Play Store.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onApplyOsSpoofPreset,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.telemetry.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = "Áp dụng bộ vá Spoof Android 12",
                                style = MaterialTheme.typography.labelLarge,
                                color = semantic.telemetry,
                            )
                        }
                    }
                }
            }

            item(key = "patch_options_title") {
                Text(
                    text = "Mô-đun vá nhị phân (ARSCLib + DEX Spoof + ELF 16KB)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            item(key = "patch_options_list") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, semantic.border),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        PatchToggleRow(
                            title = "Vá Proxy default method Unity (Android 17 / JNIBridge)",
                            description = "Sửa bitter.jnibridge.JNIBridge trong DEX để xử lý Java 8 default interface method (khắc phục crash NoSuchMethodError ServiceConnection.onServiceConnected trên Android 17).",
                            checked = opts.patchUnityJniBridgeDefaultMethods,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(patchUnityJniBridgeDefaultMethods = v) } },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Giả mạo phiên bản Android trong DEX (SDK_INT -> ${opts.spoofSdkInt})",
                            description = "Sửa lệnh đọc Build.VERSION.SDK_INT & RELEASE trong bytecode DEX của game (bỏ qua AndroidX) để vượt lỗi chặn Android đời cao.",
                            checked = opts.spoofAndroidVersionInDex,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(spoofAndroidVersionInDex = v) } },
                        )
                        if (opts.spoofAndroidVersionInDex) {
                            val spoofTargets = listOf(
                                Triple(30, "11", "Android 11"),
                                Triple(31, "12", "Android 12"),
                                Triple(33, "13", "Android 13"),
                            )
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                            ) {
                                spoofTargets.forEachIndexed { idx, (api, rel, label) ->
                                    SegmentedButton(
                                        selected = opts.spoofSdkInt == api,
                                        onClick = {
                                            onUpdateOptions {
                                                it.copy(spoofSdkInt = api, spoofReleaseString = rel)
                                            }
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(idx, spoofTargets.size),
                                    ) {
                                        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Nâng targetSdkVersion tối thiểu (API ${opts.targetSdkValue})",
                            description = "Tắt hộp thoại cảnh báo của One UI / Android 15-16 và cho phép cài không cần Shizuku.",
                            checked = opts.bumpTargetSdk,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(bumpTargetSdk = v) } },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Bơm thư viện org.apache.http.legacy",
                            description = "Chặn crash ClassNotFoundException cho game cũ gọi Apache HTTP trên Android 9–16.",
                            checked = opts.injectApacheHttpLegacy,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(injectApacheHttpLegacy = v) } },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Bật android:extractNativeLibs=\"true\"",
                            description = "Giải nén file .so ra bộ nhớ trong khi cài, tránh lỗi ánh xạ trực tiếp từ tệp nén.",
                            checked = opts.forceExtractNativeLibs,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(forceExtractNativeLibs = v) } },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Chế độ tương thích 16KB Android 16 (pageSizeCompat)",
                            description = "Ghi cờ enum 32 (enabled) theo chuẩn AOSP Android 16 và căn lề ZIP .so đúng 16384 byte.",
                            checked = opts.enableAndroid16PageSizeCompat,
                            onCheckedChange = { v ->
                                onUpdateOptions {
                                    it.copy(enableAndroid16PageSizeCompat = v, alignZip16Kb = v)
                                }
                            },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Nâng header ELF PT_LOAD lên 16KB an toàn",
                            description = "Chỉ nâng p_align = 0x4000 cho file .so thỏa điều kiện không chồng lấn trang RX/RW.",
                            checked = opts.patchSafeElf16KbHeaders,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(patchSafeElf16KbHeaders = v) } },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Mở cờ Legacy Storage & Cleartext HTTP",
                            description = "Bật requestLegacyExternalStorage và usesCleartextTraffic để game tải dữ liệu cũ.",
                            checked = opts.enableLegacyStorageFlags && opts.enableCleartextTraffic,
                            onCheckedChange = { v ->
                                onUpdateOptions {
                                    it.copy(enableLegacyStorageFlags = v, enableCleartextTraffic = v)
                                }
                            },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Mở rộng tỷ lệ màn hình 20:9 & Resizeable",
                            description = "Thêm maxAspectRatio=2.4 giúp khắc phục lỗi lệch nút bấm hoặc cắt viền màn hình dài.",
                            checked = opts.fixAspectRatioAndResizeable,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(fixAspectRatioAndResizeable = v) } },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                        PatchToggleRow(
                            title = "Ký lại APK chuẩn Scheme v1 + v2 + v3 (apksig)",
                            description = "Xóa chữ ký cũ lỗi thời và ký lại bằng khóa cục bộ RSA-2048 đạt chuẩn Android 11–16.",
                            checked = opts.resignV1V2V3,
                            onCheckedChange = { v -> onUpdateOptions { it.copy(resignV1V2V3 = v) } },
                        )
                    }
                }
            }
        }

        // Sticky bottom action bar so users can execute the patch immediately without scrolling past all toggles
        HorizontalDivider(thickness = 1.dp, color = semantic.border)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Button(
                onClick = onRunPatch,
                enabled = !state.isPatching && state.selectedSourceFile != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Lucide.Wrench, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.isPatching) "Đang vá và ký lại APK..." else "Bắt đầu vá & ký lại APK",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun PatchToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

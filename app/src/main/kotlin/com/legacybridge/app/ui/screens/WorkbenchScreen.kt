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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.FileArchive
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Package
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.Zap
import com.legacybridge.app.platform.InstalledGameItem
import com.legacybridge.app.ui.components.Arm32HardwareWallPanel
import com.legacybridge.app.ui.components.CompatibilityGateMatrix
import com.legacybridge.app.ui.components.HardwareTelemetryStrip
import com.legacybridge.app.ui.components.TelemetryChip
import com.legacybridge.app.ui.state.LegacyBridgeUiState
import com.legacybridge.app.ui.theme.LocalLegacySemanticColors
import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.CompatibilityTier
import com.legacybridge.core.model.ElfAlignmentStatus
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkbenchScreen(
    state: LegacyBridgeUiState,
    onPickApk: () -> Unit,
    onConnectShizuku: () -> Unit,
    onInspectInstalledGame: (String, List<String>) -> Unit,
    onInstallViaShizuku: () -> Unit,
    onOpenPatcher: () -> Unit,
    onOpenRuntime: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "telemetry") {
            HardwareTelemetryStrip(
                device = state.deviceProfile,
                onConnectShizuku = onConnectShizuku,
            )
        }

        val report = state.inspectionReport
        val verdict = state.verdict

        if (report == null) {
            item(key = "intake_bar") {
                Button(
                    onClick = onPickApk,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Lucide.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Chọn tệp APK / XAPK",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        if (state.isScanning) {
            item(key = "scanning") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, semantic.border),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            text = "Đang giải mã AndroidManifest, ELF PT_LOAD và chữ ký APK...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                }
            }
        }

        if (report == null || verdict == null) {
            item(key = "empty_workbench") {
                EmptyWorkbenchGuide(
                    legacyGames = state.installedGames.filter { it.isLegacyTarget || it.isGameCategory }.take(5),
                    onInspectInstalledGame = onInspectInstalledGame,
                )
            }
        } else {
            item(key = "apk_identity") {
                ApkIdentityPanel(report = report, onPickAnother = onPickApk)
            }

            if (verdict.tier == CompatibilityTier.TIER_D_ARM32_HARDWARE_WALL) {
                item(key = "arm32_wall") {
                    Arm32HardwareWallPanel(
                        targets = verdict.arm32BridgeTargets,
                        missingAbis = report.nativeAbis,
                    )
                }
            } else {
                item(key = "verdict_cta") {
                    VerdictActionPanel(
                        tier = verdict.tier,
                        shizukuReady = state.deviceProfile.shizukuPermissionGranted,
                        busy = state.isRunningShizukuOp,
                        onInstallViaShizuku = onInstallViaShizuku,
                        onOpenPatcher = onOpenPatcher,
                        onOpenRuntime = onOpenRuntime,
                    )
                }
            }

            item(key = "gate_matrix_heading") {
                Text(
                    text = "Ma trận 4 cổng tương thích",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            item(key = "gate_matrix") {
                CompatibilityGateMatrix(gates = verdict.gates)
            }

            if (report.elfReports.isNotEmpty()) {
                item(key = "elf_table_heading") {
                    Text(
                        text = "Phân tích thư viện nhị phân (.so / 16KB ELF)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                item(key = "elf_table") {
                    ElfInspectionTable(report = report)
                }
            }
        }
    }
}

@Composable
private fun EmptyWorkbenchGuide(
    legacyGames: List<InstalledGameItem>,
    onInspectInstalledGame: (String, List<String>) -> Unit,
) {
    val semantic = LocalLegacySemanticColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, semantic.border),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Lucide.FileArchive,
                    contentDescription = null,
                    tint = semantic.telemetry,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Bàn chẩn đoán game Android cũ",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Chọn bất kỳ tệp .apk, .xapk hoặc .apks nào để kiểm tra trực tiếp 4 lớp rào cản: Cổng targetSdk Android 14+, kiến trúc ARM32/ARM64, căn lề trang nhớ 16KB của file .so, và cấu hình đồ họa ANGLE/FPS.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (legacyGames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 1.dp, color = semantic.border)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Hoặc kiểm tra nhanh game đã cài trên máy",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                legacyGames.forEachIndexed { idx, game ->
                    Surface(
                        onClick = { onInspectInstalledGame(game.sourceApkPath, game.splitApkPaths) },
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = game.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${game.packageName} · targetSdk ${game.targetSdkVersion}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Lucide.ArrowRight,
                                contentDescription = "Chẩn đoán ${game.label}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (idx < legacyGames.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApkIdentityPanel(
    report: ApkInspectionReport,
    onPickAnother: () -> Unit,
) {
    val semantic = LocalLegacySemanticColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, semantic.border),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Lucide.Package,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = report.appLabel,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${report.packageName} · v${report.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onPickAnother,
                    modifier = Modifier.heightIn(min = 38.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, semantic.border),
                ) {
                    Icon(Lucide.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Đổi tệp", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TelemetryChip(
                    label = "SDK ${report.minSdkVersion} -> ${report.targetSdkVersion}",
                    tint = if (report.targetSdkVersion < 24) semantic.warning else semantic.telemetry,
                    bg = if (report.targetSdkVersion < 24) semantic.warningContainer else semantic.telemetryContainer,
                )
                TelemetryChip(
                    label = report.gameEngine.displayName,
                    tint = MaterialTheme.colorScheme.onSurface,
                    bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
                TelemetryChip(
                    label = formatFileSize(report.sourceSizeBytes),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
                if (report.nativeAbis.isEmpty()) {
                    TelemetryChip(
                        label = "DEX-ONLY",
                        tint = semantic.pass,
                        bg = semantic.passContainer,
                    )
                } else {
                    report.nativeAbis.forEach { abi ->
                        val is64 = abi.contains("64")
                        TelemetryChip(
                            label = abi,
                            tint = if (is64) semantic.pass else semantic.warning,
                            bg = if (is64) semantic.passContainer else semantic.warningContainer,
                        )
                    }
                }
                if (report.obbEntries.isNotEmpty()) {
                    TelemetryChip(
                        label = "${report.obbEntries.size} OBB",
                        tint = semantic.telemetry,
                        bg = semantic.telemetryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun VerdictActionPanel(
    tier: CompatibilityTier,
    shizukuReady: Boolean,
    busy: Boolean,
    onInstallViaShizuku: () -> Unit,
    onOpenPatcher: () -> Unit,
    onOpenRuntime: () -> Unit,
) {
    val semantic = LocalLegacySemanticColors.current
    val (title, subtitle, tint) = when (tier) {
        CompatibilityTier.TIER_A_SHIZUKU_BYPASS -> Triple(
            "Tầng A · Cài vượt rào trực tiếp qua Shizuku",
            "Giữ nguyên targetSdk gốc để game không crash do luật runtime mới, cài thẳng bằng --bypass-low-target-sdk-block.",
            semantic.pass,
        )
        CompatibilityTier.TIER_B_BINARY_PATCH -> Triple(
            "Tầng B · Khuyến nghị vá tương thích nhị phân",
            "Tự động vá Manifest, org.apache.http.legacy, pageSizeCompat Android 16, căn lề ZIP/ELF 16KB và ký lại v1+v2+v3.",
            semantic.warning,
        )
        CompatibilityTier.TIER_C_RUNTIME_TUNE -> Triple(
            "Tầng C · Sẵn sàng cài đặt & tinh chỉnh GPU/FPS",
            "Gói cài đặt đạt chuẩn. Nếu bị màn hình đen hoặc chạy nhanh trên màn 120Hz, chỉnh Native GLES & 60 FPS.",
            semantic.telemetry,
        )
        CompatibilityTier.TIER_D_ARM32_HARDWARE_WALL -> Triple(
            "Tầng D · Chặn phần cứng 32-bit (ARMv7-only)",
            "Không thể vá chạy native trên CPU 64-bit thuần. Xem danh sách bộ dịch ARM32 bên dưới.",
            semantic.blocked,
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.5f)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (tier != CompatibilityTier.TIER_D_ARM32_HARDWARE_WALL) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (shizukuReady && tier == CompatibilityTier.TIER_A_SHIZUKU_BYPASS) {
                        Button(
                            onClick = onInstallViaShizuku,
                            enabled = !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(Lucide.Zap, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cài vượt rào Shizuku")
                        }
                    } else {
                        Button(
                            onClick = onOpenPatcher,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(Lucide.Wrench, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mở trình vá APK")
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenRuntime,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, semantic.border),
                    ) {
                        Icon(Lucide.SlidersHorizontal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("GPU / FPS")
                    }
                }
            }
        }
    }
}

@Composable
private fun ElfInspectionTable(report: ApkInspectionReport) {
    val semantic = LocalLegacySemanticColors.current
    val shown = report.elfReports.take(8)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, semantic.border),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            shown.forEachIndexed { idx, elf ->
                val (statusLabel, fg, bg) = when (elf.status) {
                    ElfAlignmentStatus.ALIGNED_16KB -> Triple("16KB OK", semantic.onPassContainer, semantic.passContainer)
                    ElfAlignmentStatus.PATCHABLE_HEADER_ONLY -> Triple("Vá 0x4000", semantic.onWarningContainer, semantic.warningContainer)
                    ElfAlignmentStatus.REQUIRES_COMPAT_MODE -> Triple("CompatMode", semantic.onBlockedContainer, semantic.blockedContainer)
                    ElfAlignmentStatus.INVALID_OR_UNREADABLE -> Triple("Không rõ", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceContainerHigh)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = elf.entryPath.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${elf.abi} · p_align=0x${elf.minLoadAlign.toString(16)} · ZIP16K=${if (elf.zipOffsetAligned16Kb) "OK" else "NO"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TelemetryChip(label = statusLabel, tint = fg, bg = bg)
                }
                if (idx < shown.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = semantic.border)
                }
            }
            if (report.elfReports.size > shown.size) {
                HorizontalDivider(thickness = 1.dp, color = semantic.border)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Lucide.Layers, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "Còn ${report.elfReports.size - shown.size} thư viện .so khác trong gói APK",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
    else "${(bytes / 1024L).coerceAtLeast(1L)} KB"
}

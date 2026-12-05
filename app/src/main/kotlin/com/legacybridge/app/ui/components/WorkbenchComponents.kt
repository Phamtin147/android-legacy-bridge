package com.legacybridge.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.TriangleAlert
import com.legacybridge.app.ui.theme.LocalLegacySemanticColors
import com.legacybridge.core.model.Arm32BridgeTarget
import com.legacybridge.core.model.DeviceProfile
import com.legacybridge.core.model.GateDiagnostic
import com.legacybridge.core.model.GateKind
import com.legacybridge.core.model.GateStatus

/**
 * Signature product element: Live Hardware Telemetry Strip showing exact OS & silicon
 * constraints affecting legacy Android games on this device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HardwareTelemetryStrip(
    device: DeviceProfile,
    onConnectShizuku: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, semantic.border),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Lucide.Cpu,
                        contentDescription = null,
                        tint = semantic.telemetry,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = device.modelName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                ShizukuStatusChip(
                    ready = device.shizukuPermissionGranted,
                    alive = device.shizukuAvailable,
                    onClick = onConnectShizuku,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TelemetryChip(
                    label = "A${device.androidRelease} · API ${device.apiLevel}",
                    tint = semantic.telemetry,
                    bg = semantic.telemetryContainer,
                )
                TelemetryChip(
                    label = if (device.supports32BitArm) "ARM32+64" else "ARM64-ONLY",
                    tint = if (device.supports32BitArm) semantic.pass else semantic.warning,
                    bg = if (device.supports32BitArm) semantic.passContainer else semantic.warningContainer,
                )
                TelemetryChip(
                    label = "${device.pageSizeBytes / 1024}KB PAGE",
                    tint = if (device.is16KbPageDevice) semantic.warning else semantic.telemetry,
                    bg = if (device.is16KbPageDevice) semantic.warningContainer else semantic.telemetryContainer,
                )
                TelemetryChip(
                    label = "${device.maxRefreshRateHz}Hz",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            }
        }
    }
}

@Composable
private fun ShizukuStatusChip(
    ready: Boolean,
    alive: Boolean,
    onClick: () -> Unit,
) {
    val semantic = LocalLegacySemanticColors.current
    val fg = when {
        ready -> semantic.onPassContainer
        alive -> semantic.onWarningContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val bg = when {
        ready -> semantic.passContainer
        alive -> semantic.warningContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val label = when {
        ready -> "Shizuku bật"
        alive -> "Cấp quyền"
        else -> "Kết nối Shizuku"
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(1.dp, if (ready) semantic.pass.copy(alpha = 0.4f) else semantic.border),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (ready) Lucide.ShieldCheck else Lucide.Terminal,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TelemetryChip(
    label: String,
    tint: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
fun GateStatusBadge(status: GateStatus) {
    val semantic = LocalLegacySemanticColors.current
    val (icon, text, fg, bg) = when (status) {
        GateStatus.PASS -> Quad(Lucide.CircleCheck, "Đạt", semantic.onPassContainer, semantic.passContainer)
        GateStatus.WARNING -> Quad(Lucide.TriangleAlert, "Cần chỉnh", semantic.onWarningContainer, semantic.warningContainer)
        GateStatus.BLOCKED -> Quad(Lucide.CircleAlert, "Bị chặn", semantic.onBlockedContainer, semantic.blockedContainer)
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * Single flat panel divided by 1dp rules (zero nested cards) displaying the 4 compatibility gates.
 */
@Composable
fun CompatibilityGateMatrix(
    gates: List<GateDiagnostic>,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, semantic.border),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            gates.forEachIndexed { idx, gate ->
                val icon = when (gate.kind) {
                    GateKind.INSTALL_GATE -> Lucide.ShieldCheck
                    GateKind.ARCHITECTURE_GATE -> Lucide.Cpu
                    GateKind.BINARY_16KB_GATE -> Lucide.Layers
                    GateKind.RUNTIME_GRAPHICS_GATE -> Lucide.Monitor
                }
                val title = when (gate.kind) {
                    GateKind.INSTALL_GATE -> "Cổng cài đặt (SDK & Chữ ký)"
                    GateKind.ARCHITECTURE_GATE -> "Cổng kiến trúc CPU (32/64-bit)"
                    GateKind.BINARY_16KB_GATE -> "Cổng nhị phân & Trang 16KB"
                    GateKind.RUNTIME_GRAPHICS_GATE -> "Cổng đồ họa & Tần số quét"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        GateStatusBadge(gate.status)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = gate.summary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = gate.detail,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (idx < gates.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = semantic.border)
                }
            }
        }
    }
}

@Composable
fun Arm32HardwareWallPanel(
    targets: List<Arm32BridgeTarget>,
    missingAbis: Set<String>,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current
    val uriHandler = LocalUriHandler.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = semantic.blockedContainer,
        border = BorderStroke(1.dp, semantic.blocked.copy(alpha = 0.55f)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Lucide.ShieldAlert,
                    contentDescription = null,
                    tint = semantic.onBlockedContainer,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Rào cản phần cứng CPU 64-bit thuần",
                    style = MaterialTheme.typography.titleMedium,
                    color = semantic.onBlockedContainer,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Tệp này chỉ chứa thư viện 32-bit (${missingAbis.joinToString()}) và không có arm64-v8a. CPU trên máy đã loại bỏ tập lệnh AArch32 nên vá Manifest không thể chạy native. Hãy dùng bộ dịch nhị phân ARM32 -> ARM64 chuyên dụng bên dưới:",
                style = MaterialTheme.typography.bodyMedium,
                color = semantic.onBlockedContainer.copy(alpha = 0.92f),
            )
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = semantic.blocked.copy(alpha = 0.25f))
            targets.forEachIndexed { idx, target ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = target.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = semantic.onBlockedContainer,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = { runCatching { uriHandler.openUri(target.projectUrl) } },
                            modifier = Modifier.heightIn(min = 40.dp),
                            border = BorderStroke(1.dp, semantic.blocked.copy(alpha = 0.45f)),
                        ) {
                            Icon(
                                imageVector = Lucide.ExternalLink,
                                contentDescription = null,
                                tint = semantic.onBlockedContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Mở dự án",
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.onBlockedContainer,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = target.mechanism,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.onBlockedContainer.copy(alpha = 0.85f),
                    )
                    Text(
                        text = "Phù hợp: ${target.bestFor}",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.onBlockedContainer.copy(alpha = 0.72f),
                    )
                }
                if (idx < targets.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = semantic.blocked.copy(alpha = 0.2f))
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

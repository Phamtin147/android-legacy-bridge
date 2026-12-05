package com.legacybridge.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.FolderKey
import com.composables.icons.lucide.Gamepad2
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SlidersHorizontal
import com.legacybridge.app.platform.InstalledGameItem
import com.legacybridge.app.ui.components.TelemetryChip
import com.legacybridge.app.ui.state.LegacyBridgeUiState
import com.legacybridge.app.ui.theme.LocalLegacySemanticColors

@Composable
fun RuntimeTunerScreen(
    state: LegacyBridgeUiState,
    onFilterChange: (Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectGame: (String) -> Unit,
    onApplyProfile: (pkg: String, driver: String, fps: Int, downscale: String) -> Unit,
    onGrantStorage: (String) -> Unit,
    onLaunchGame: (String) -> Unit,
    onInspectInstalled: (String, List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current
    val filtered = remember(state.installedGames, state.showOnlyLegacyApps, state.runtimeSearchQuery) {
        state.installedGames.filter { game ->
            val passFilter = !state.showOnlyLegacyApps || game.isLegacyTarget || game.isGameCategory
            val q = state.runtimeSearchQuery.trim().lowercase()
            val passQuery = q.isEmpty() ||
                game.label.lowercase().contains(q) ||
                game.packageName.lowercase().contains(q)
            passFilter && passQuery
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "runtime_search") {
            OutlinedTextField(
                value = state.runtimeSearchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Tìm tên game hoặc package ID...") },
                leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                shape = MaterialTheme.shapes.small,
            )
        }

        item(key = "runtime_filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.showOnlyLegacyApps,
                    onClick = { onFilterChange(true) },
                    label = { Text("Game & App cũ (< API 30)") },
                )
                FilterChip(
                    selected = !state.showOnlyLegacyApps,
                    onClick = { onFilterChange(false) },
                    label = { Text("Tất cả ứng dụng (${state.installedGames.size})") },
                )
            }
        }

        if (filtered.isEmpty()) {
            item(key = "runtime_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, semantic.border),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Chưa tìm thấy game phù hợp",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Thử chuyển bộ lọc sang \"Tất cả ứng dụng\" hoặc cài game cũ ở tab Chẩn đoán.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.packageName }) { game ->
                RuntimeGamePanel(
                    game = game,
                    expanded = state.selectedRuntimePackage == game.packageName,
                    shizukuReady = state.deviceProfile.shizukuPermissionGranted,
                    busy = state.isRunningShizukuOp,
                    onSelect = { onSelectGame(game.packageName) },
                    onApplyProfile = onApplyProfile,
                    onGrantStorage = { onGrantStorage(game.packageName) },
                    onLaunchGame = { onLaunchGame(game.packageName) },
                    onInspectInstalled = { onInspectInstalled(game.sourceApkPath, game.splitApkPaths) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuntimeGamePanel(
    game: InstalledGameItem,
    expanded: Boolean,
    shizukuReady: Boolean,
    busy: Boolean,
    onSelect: () -> Unit,
    onApplyProfile: (String, String, Int, String) -> Unit,
    onGrantStorage: () -> Unit,
    onLaunchGame: () -> Unit,
    onInspectInstalled: () -> Unit,
) {
    val semantic = LocalLegacySemanticColors.current
    var driver by remember(game.packageName) { mutableStateOf(game.currentDriver) }
    var fps by remember(game.packageName) { mutableIntStateOf(game.currentFpsCap) }
    var downscale by remember(game.packageName) { mutableStateOf(game.currentDownscale) }

    Surface(
        onClick = onSelect,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else semantic.border),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Lucide.Gamepad2,
                        contentDescription = null,
                        tint = if (game.isLegacyTarget) semantic.warning else semantic.telemetry,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = game.label,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = game.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                TelemetryChip(
                    label = "SDK ${game.targetSdkVersion}",
                    tint = if (game.isLegacyTarget) semantic.warning else semantic.telemetry,
                    bg = if (game.isLegacyTarget) semantic.warningContainer else semantic.telemetryContainer,
                )
            }

            if (expanded) {
                HorizontalDivider(thickness = 1.dp, color = semantic.border)
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 1. Graphics Driver Selector (ANGLE vs Native GLES)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Trình điều khiển đồ họa (OpenGL ES / ANGLE)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val driverOpts = listOf("default" to "Mặc định", "native" to "Native GLES", "angle" to "ANGLE")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            driverOpts.forEachIndexed { idx, (key, label) ->
                                SegmentedButton(
                                    selected = driver == key,
                                    onClick = { driver = key },
                                    shape = SegmentedButtonDefaults.itemShape(idx, driverOpts.size),
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }

                    // 2. FPS Cap Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Giới hạn nhịp khung hình (chống lỗi vật lý 120Hz)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val fpsOpts = listOf(0 to "Mặc định", 60 to "60 FPS", 30 to "30 FPS")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            fpsOpts.forEachIndexed { idx, (valFps, label) ->
                                SegmentedButton(
                                    selected = fps == valFps,
                                    onClick = { fps = valFps },
                                    shape = SegmentedButtonDefaults.itemShape(idx, fpsOpts.size),
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }

                    // 3. Resolution Downscale Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Tỷ lệ độ phân giải (cmd game --downscale)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val scales = listOf("1.0", "0.8", "0.7", "0.6")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            scales.forEachIndexed { idx, scale ->
                                SegmentedButton(
                                    selected = downscale == scale,
                                    onClick = { downscale = scale },
                                    shape = SegmentedButtonDefaults.itemShape(idx, scales.size),
                                ) {
                                    Text("${scale}x", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onApplyProfile(game.packageName, driver, fps, downscale) },
                            enabled = shizukuReady && !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(Lucide.SlidersHorizontal, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (shizukuReady) "Áp dụng" else "Cần Shizuku")
                        }
                        OutlinedButton(
                            onClick = onLaunchGame,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.border),
                        ) {
                            Icon(Lucide.Play, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mở game")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onGrantStorage,
                            enabled = shizukuReady && !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.border),
                        ) {
                            Icon(Lucide.FolderKey, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cấp quyền Storage", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onInspectInstalled,
                            modifier = Modifier.heightIn(min = 44.dp),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.border),
                        ) {
                            Text("Chẩn đoán APK", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

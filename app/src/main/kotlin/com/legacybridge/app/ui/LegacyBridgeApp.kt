package com.legacybridge.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Wrench
import com.legacybridge.app.R
import com.legacybridge.app.ui.screens.CrashDoctorScreen
import com.legacybridge.app.ui.screens.PatcherScreen
import com.legacybridge.app.ui.screens.RuntimeTunerScreen
import com.legacybridge.app.ui.screens.WorkbenchScreen
import com.legacybridge.app.ui.state.AppTab
import com.legacybridge.app.ui.state.LegacyBridgeUiState
import com.legacybridge.app.ui.theme.LegacyBridgeTheme
import com.legacybridge.app.ui.theme.LocalLegacySemanticColors
import com.legacybridge.core.doctor.DoctorFixAction
import com.legacybridge.core.model.PatchOptions

private data class NavDestination(
    val tab: AppTab,
    val labelRes: Int,
    val icon: ImageVector,
)

private val destinations = listOf(
    NavDestination(AppTab.WORKBENCH, R.string.nav_workbench, Lucide.Cpu),
    NavDestination(AppTab.PATCHER, R.string.nav_patcher, Lucide.Wrench),
    NavDestination(AppTab.RUNTIME, R.string.nav_runtime, Lucide.SlidersHorizontal),
    NavDestination(AppTab.DOCTOR, R.string.nav_doctor, Lucide.Activity),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegacyBridgeApp(
    state: LegacyBridgeUiState,
    onSelectTab: (AppTab) -> Unit,
    onToggleTheme: () -> Unit,
    onClearBanner: () -> Unit,
    onPickApk: () -> Unit,
    onConnectShizuku: () -> Unit,
    onInspectInstalledGame: (String, List<String>) -> Unit,
    onUpdatePatchOptions: ((PatchOptions) -> PatchOptions) -> Unit,
    onApplyOsSpoofPreset: () -> Unit,
    onRunPatch: () -> Unit,
    onReplacePreservingData: () -> Unit,
    onInstallViaShizuku: (Boolean) -> Unit,
    onInstallPatchedNative: () -> Unit,
    onBackupGameData: () -> Unit,
    onRestoreGameData: () -> Unit,
    onDeployObb: () -> Unit,
    onRuntimeFilterChange: (Boolean) -> Unit,
    onRuntimeSearchChange: (String) -> Unit,
    onSelectRuntimeGame: (String) -> Unit,
    onApplyRuntimeProfile: (String, String, Int, String) -> Unit,
    onGrantStorage: (String) -> Unit,
    onLaunchGame: (String) -> Unit,
    onDoctorPackageChange: (String) -> Unit,
    onDoctorLogChange: (String) -> Unit,
    onCaptureLogcat: () -> Unit,
    onAnalyzeLog: () -> Unit,
    onApplyDoctorFix: (DoctorFixAction) -> Unit,
) {
    LegacyBridgeTheme(darkTheme = state.darkTheme) {
        val snackbarHostState = remember { SnackbarHostState() }
        val semantic = LocalLegacySemanticColors.current

        LaunchedEffect(state.bannerMessage) {
            val msg = state.bannerMessage
            if (!msg.isNullOrBlank()) {
                snackbarHostState.showSnackbar(msg)
                onClearBanner()
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    Column {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                titleContentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.brand_mark),
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(7.dp)),
                                    )
                                    Text(
                                        text = stringResource(R.string.brand_full_name),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            },
                            actions = {
                                IconButton(onClick = onToggleTheme) {
                                    Icon(
                                        imageVector = if (state.darkTheme) Lucide.Sun else Lucide.Moon,
                                        contentDescription = stringResource(R.string.action_toggle_theme),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                        )
                        HorizontalDivider(thickness = 1.dp, color = semantic.border)
                    }
                },
                bottomBar = {
                    if (!useNavRail) {
                        Box {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                tonalElevation = 0.dp,
                            ) {
                                destinations.forEach { dest ->
                                    NavigationBarItem(
                                        selected = state.activeTab == dest.tab,
                                        onClick = { onSelectTab(dest.tab) },
                                        icon = {
                                            Icon(
                                                imageVector = dest.icon,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(dest.labelRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                            )
                                        },
                                    )
                                }
                            }
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = semantic.border,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            destinations.forEach { dest ->
                                NavigationRailItem(
                                    selected = state.activeTab == dest.tab,
                                    onClick = { onSelectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = dest.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(dest.labelRes),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                )
                            }
                        }
                        VerticalDivider(
                            thickness = 1.dp,
                            color = semantic.border,
                            modifier = Modifier.fillMaxHeight(),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                        when (state.activeTab) {
                            AppTab.WORKBENCH -> WorkbenchScreen(
                                state = state,
                                onPickApk = onPickApk,
                                onConnectShizuku = onConnectShizuku,
                                onInspectInstalledGame = onInspectInstalledGame,
                                onInstallViaShizuku = { onInstallViaShizuku(false) },
                                onOpenPatcher = { onSelectTab(AppTab.PATCHER) },
                                onOpenRuntime = { onSelectTab(AppTab.RUNTIME) },
                            )
                            AppTab.PATCHER -> PatcherScreen(
                                state = state,
                                onPickApk = onPickApk,
                                onUpdateOptions = onUpdatePatchOptions,
                                onApplyOsSpoofPreset = onApplyOsSpoofPreset,
                                onRunPatch = onRunPatch,
                                onReplacePreservingData = onReplacePreservingData,
                                onInstallPatchedShizuku = { onInstallViaShizuku(true) },
                                onInstallPatchedNative = onInstallPatchedNative,
                                onBackupGameData = onBackupGameData,
                                onRestoreGameData = onRestoreGameData,
                                onDeployObb = onDeployObb,
                            )
                            AppTab.RUNTIME -> RuntimeTunerScreen(
                                state = state,
                                onFilterChange = onRuntimeFilterChange,
                                onSearchChange = onRuntimeSearchChange,
                                onSelectGame = onSelectRuntimeGame,
                                onApplyProfile = onApplyRuntimeProfile,
                                onGrantStorage = onGrantStorage,
                                onLaunchGame = onLaunchGame,
                                onInspectInstalled = onInspectInstalledGame,
                            )
                            AppTab.DOCTOR -> CrashDoctorScreen(
                                state = state,
                                onPackageChange = onDoctorPackageChange,
                                onLogChange = onDoctorLogChange,
                                onCaptureLogcat = onCaptureLogcat,
                                onAnalyzeLog = onAnalyzeLog,
                                onApplyFix = onApplyDoctorFix,
                            )
                        }
                        }
                    }
                }
            }
        }
    }
}

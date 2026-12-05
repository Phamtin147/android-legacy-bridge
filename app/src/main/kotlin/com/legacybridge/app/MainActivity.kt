package com.legacybridge.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.legacybridge.app.ui.LegacyBridgeApp
import com.legacybridge.app.ui.state.LegacyBridgeViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: LegacyBridgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val filePicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    viewModel.inspectUri(uri)
                }
            }

            LegacyBridgeApp(
                state = state,
                onSelectTab = viewModel::selectTab,
                onToggleTheme = viewModel::toggleTheme,
                onClearBanner = viewModel::clearBanner,
                onPickApk = {
                    filePicker.launch(
                        arrayOf(
                            "application/vnd.android.package-archive",
                            "application/zip",
                            "application/octet-stream",
                            "*/*",
                        ),
                    )
                },
                onConnectShizuku = viewModel::requestShizukuPermission,
                onInspectInstalledGame = viewModel::inspectInstalledGame,
                onUpdatePatchOptions = viewModel::updatePatchOptions,
                onApplyOsSpoofPreset = viewModel::applyOsVersionSpoofPreset,
                onRunPatch = viewModel::runCompatibilityPatch,
                onReplacePreservingData = viewModel::replaceInstalledGamePreservingData,
                onInstallViaShizuku = viewModel::installViaShizuku,
                onInstallPatchedNative = viewModel::installPatchedNative,
                onBackupGameData = viewModel::backupCurrentGameData,
                onRestoreGameData = viewModel::restoreCurrentGameData,
                onDeployObb = viewModel::deployExtractedObbs,
                onRuntimeFilterChange = viewModel::setRuntimeFilter,
                onRuntimeSearchChange = viewModel::setRuntimeSearch,
                onSelectRuntimeGame = viewModel::selectRuntimePackage,
                onApplyRuntimeProfile = viewModel::applyRuntimeProfile,
                onGrantStorage = viewModel::grantLegacyStorage,
                onLaunchGame = viewModel::launchInstalledGame,
                onDoctorPackageChange = viewModel::updateDoctorPackage,
                onDoctorLogChange = viewModel::updateDoctorLogInput,
                onCaptureLogcat = viewModel::captureLiveLogcat,
                onAnalyzeLog = viewModel::analyzeCurrentDoctorLog,
                onApplyDoctorFix = viewModel::applyDoctorFix,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val dataUri = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW) {
            viewModel.inspectUri(dataUri)
        }
    }
}

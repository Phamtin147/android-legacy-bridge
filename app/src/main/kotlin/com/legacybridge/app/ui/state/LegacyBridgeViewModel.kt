package com.legacybridge.app.ui.state

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.legacybridge.app.platform.DeviceTelemetryProvider
import com.legacybridge.app.platform.InstalledGamesRepository
import com.legacybridge.app.platform.NativePackageInstaller
import com.legacybridge.app.shizuku.ShizukuBridgeManager
import com.legacybridge.core.doctor.CrashSignatureCatalog
import com.legacybridge.core.doctor.DoctorFixAction
import com.legacybridge.core.inspect.ApkInspector
import com.legacybridge.core.inspect.CompatibilityVerdictEngine
import com.legacybridge.core.model.PatchOptions
import com.legacybridge.core.patch.ApkPatchPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LegacyBridgeViewModel(application: Application) : AndroidViewModel(application) {

    private val shizuku = ShizukuBridgeManager(application)
    private val _uiState = MutableStateFlow(LegacyBridgeUiState())
    val uiState: StateFlow<LegacyBridgeUiState> = _uiState.asStateFlow()

    init {
        shizuku.register()
        viewModelScope.launch {
            shizuku.status.collect { status ->
                val profile = DeviceTelemetryProvider.collect(getApplication(), status)
                _uiState.update { state ->
                    val updatedVerdict = state.inspectionReport?.let {
                        CompatibilityVerdictEngine.evaluate(it, profile)
                    }
                    state.copy(
                        deviceProfile = profile,
                        verdict = updatedVerdict,
                    )
                }
            }
        }
        refreshInstalledGames()
    }

    override fun onCleared() {
        shizuku.unregister()
        super.onCleared()
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleTheme() {
        _uiState.update { it.copy(darkTheme = !it.darkTheme) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    fun requestShizukuPermission() {
        val started = shizuku.requestPermission()
        if (!started) {
            postMessage("Không tìm thấy dịch vụ Shizuku đang chạy. Hãy mở app Shizuku và khởi chạy qua Wireless Debugging trước.")
        }
    }

    fun refreshInstalledGames() {
        viewModelScope.launch {
            val games = InstalledGamesRepository.loadUserApps(getApplication())
            _uiState.update { state ->
                state.copy(
                    installedGames = games,
                    selectedRuntimePackage = state.selectedRuntimePackage ?: games.firstOrNull()?.packageName,
                    doctorTargetPackage = state.doctorTargetPackage.ifBlank { games.firstOrNull()?.packageName.orEmpty() },
                )
            }
        }
    }

    fun inspectUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, patchResult = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val copied = copyUriToWorkFile(uri)
                    val report = ApkInspector.inspect(copied, File(getApplication<Application>().cacheDir, "inspect"))
                    copied to report
                }
            }
            result.onSuccess { (file, report) ->
                val verdict = CompatibilityVerdictEngine.evaluate(report, _uiState.value.deviceProfile)
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        selectedSourceFile = file,
                        selectedSplitFiles = emptyList(),
                        inspectionReport = report,
                        verdict = verdict,
                        patchOptions = verdict.recommendedPatchOptions,
                        doctorTargetPackage = report.packageName,
                        bannerMessage = "Đã phân tích xong ${report.appLabel} (${report.packageName})",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        bannerMessage = "Không thể đọc tệp APK/XAPK: ${err.message ?: err.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    private fun sharedExternalDir(subDir: String): File {
        val base = getApplication<Application>().getExternalFilesDir(subDir)
            ?: File(getApplication<Application>().filesDir, subDir)
        if (!base.exists()) base.mkdirs()
        return base
    }

    private fun backupRootPath(): String = sharedExternalDir("backups").absolutePath

    fun inspectInstalledGame(apkPath: String, splitPaths: List<String> = emptyList()) {
        if (apkPath.isBlank()) {
            postMessage("Không tìm thấy đường dẫn APK gốc của ứng dụng này.")
            return
        }
        val origBase = File(apkPath)
        if (!origBase.exists()) {
            postMessage("Không thể truy cập trực tiếp APK nguồn: $apkPath")
            return
        }
        val origSplits = splitPaths.map { File(it) }.filter { it.exists() && it.isFile }
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, activeTab = AppTab.WORKBENCH, patchResult = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val report = ApkInspector.inspect(
                        file = origBase,
                        tempWorkDir = File(getApplication<Application>().cacheDir, "inspect"),
                        extraSplitApks = origSplits,
                    )
                    // Stage local copies so uninstalling the Play Store app never deletes our source APKs!
                    val stageDir = File(sharedExternalDir("staged"), report.packageName).apply {
                        deleteRecursively()
                        mkdirs()
                    }
                    val stagedBase = File(stageDir, "${report.packageName}_base.apk")
                    origBase.copyTo(stagedBase, overwrite = true)
                    val stagedSplits = origSplits.mapIndexed { idx, sp ->
                        val dst = File(stageDir, "split_${idx}_${sp.name}")
                        sp.copyTo(dst, overwrite = true)
                        dst
                    }
                    Triple(report, stagedBase, stagedSplits)
                }
            }
            result.onSuccess { (report, stagedBase, stagedSplits) ->
                val verdict = CompatibilityVerdictEngine.evaluate(report, _uiState.value.deviceProfile)
                val extData = if (_uiState.value.deviceProfile.shizukuPermissionGranted) {
                    shizuku.inspectExternalData(report.packageName)
                } else {
                    com.legacybridge.app.shizuku.ExternalDataSummary()
                }
                val hasBackup = File(backupRootPath(), report.packageName).let {
                    it.exists() && (it.listFiles()?.isNotEmpty() == true)
                }
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        selectedSourceFile = stagedBase,
                        selectedSplitFiles = stagedSplits,
                        inspectionReport = report,
                        verdict = verdict,
                        patchOptions = verdict.recommendedPatchOptions,
                        externalDataSummary = extData,
                        hasSavedBackupForPackage = hasBackup,
                        doctorTargetPackage = report.packageName,
                        bannerMessage = buildString {
                            append("Đã chẩn đoán ${report.appLabel}")
                            if (stagedSplits.isNotEmpty()) append(" (+${stagedSplits.size} Split APK)")
                            if (extData.obbFileCount > 0) append(" · Có ${extData.obbFileCount} OBB")
                        },
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        bannerMessage = "Lỗi chẩn đoán APK đã cài: ${err.message}",
                    )
                }
            }
        }
    }

    fun updatePatchOptions(transform: (PatchOptions) -> PatchOptions) {
        _uiState.update { it.copy(patchOptions = transform(it.patchOptions)) }
    }

    fun applyOsVersionSpoofPreset() {
        _uiState.update { state ->
            state.copy(
                patchOptions = state.patchOptions.copy(
                    bumpTargetSdk = true,
                    targetSdkValue = 28,
                    spoofAndroidVersionInDex = true,
                    spoofSdkInt = 31,
                    spoofReleaseString = "12",
                    patchUnityJniBridgeDefaultMethods = true,
                    injectApacheHttpLegacy = true,
                    forceExtractNativeLibs = true,
                    enableAndroid16PageSizeCompat = true,
                    patchSafeElf16KbHeaders = true,
                    alignZip16Kb = true,
                    enableLegacyStorageFlags = true,
                    enableCleartextTraffic = true,
                    fixAspectRatioAndResizeable = true,
                    resignV1V2V3 = true,
                ),
                bannerMessage = "Đã bật cấu hình giả mạo Android 12 (DEX Spoof) + targetSdk 28 cho game báo không hỗ trợ Android mới.",
            )
        }
    }

    fun runCompatibilityPatch() {
        val source = _uiState.value.selectedSourceFile
        if (source == null || !source.exists()) {
            postMessage("Hãy chọn tệp APK hoặc XAPK trước khi vá.")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isPatching = true, patchResult = null, patchStepMessage = "Đang khởi tạo...") }
            val outDir = sharedExternalDir("patched")
            val keystore = File(getApplication<Application>().filesDir, "keys/legacybridge_local.p12")
            val opts = _uiState.value.patchOptions
            val splits = _uiState.value.selectedSplitFiles
            val pkgName = _uiState.value.inspectionReport?.packageName

            // Auto-backup existing OBB & Android/data before user ever touches Uninstall!
            if (!pkgName.isNullOrBlank() && _uiState.value.deviceProfile.shizukuPermissionGranted) {
                _uiState.update { it.copy(patchStepMessage = "Đang sao lưu an toàn OBB & Android/data trước khi vá...") }
                val ext = shizuku.inspectExternalData(pkgName)
                if (ext.hasExternalContent) {
                    val bRes = shizuku.backupExternalData(pkgName, backupRootPath())
                    _uiState.update {
                        it.copy(
                            externalDataSummary = ext,
                            hasSavedBackupForPackage = bRes.isSuccess,
                        )
                    }
                }
            }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ApkPatchPipeline.execute(
                        inputFile = source,
                        outputDir = outDir,
                        keystoreFile = keystore,
                        options = opts,
                        extraSplitApks = splits,
                        outputBaseName = pkgName,
                        onProgress = { step, msg ->
                            _uiState.update { s -> s.copy(currentPatchStep = step, patchStepMessage = msg) }
                        },
                    )
                }
            }

            result.onSuccess { patchRes ->
                _uiState.update {
                    it.copy(
                        isPatching = false,
                        patchResult = patchRes,
                        bannerMessage = "Vá hoàn tất (${patchRes.verifiedSchemes}): ${patchRes.outputApk.name}",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isPatching = false,
                        bannerMessage = "Vá APK thất bại: ${err.message ?: err.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    fun replaceInstalledGamePreservingData() {
        val state = _uiState.value
        val pkg = state.inspectionReport?.packageName
        if (pkg.isNullOrBlank()) {
            postMessage("Chưa xác định được package của game.")
            return
        }
        val apksToInstall: List<String> = if (state.patchResult != null) {
            listOf(state.patchResult.outputApk.absolutePath) + state.patchResult.splitApks.map { it.absolutePath }
        } else {
            postMessage("Hãy bấm Vá & ký lại APK trước khi cài thay thế.")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true, shizukuOpStatus = "Bắt đầu thay thế trọn gói...") }
            val res = shizuku.replaceInstalledGamePreservingData(
                packageName = pkg,
                apkPaths = apksToInstall,
                backupRootDir = backupRootPath(),
                bypassLowTargetSdk = true,
                onStep = { stepMsg ->
                    _uiState.update { it.copy(shizukuOpStatus = stepMsg) }
                },
            )
            _uiState.update { it.copy(isRunningShizukuOp = false, shizukuOpStatus = "") }
            res.onSuccess { msg ->
                _uiState.update { it.copy(hasSavedBackupForPackage = true) }
                postMessage(msg)
                refreshInstalledGames()
            }.onFailure { err ->
                postMessage(err.message ?: "Thay thế trọn gói thất bại.")
            }
        }
    }

    fun backupCurrentGameData() {
        val pkg = _uiState.value.inspectionReport?.packageName
        if (pkg.isNullOrBlank()) {
            postMessage("Chưa chọn game để sao lưu.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true, shizukuOpStatus = "Đang sao lưu OBB & Data...") }
            val res = shizuku.backupExternalData(pkg, backupRootPath())
            val ext = shizuku.inspectExternalData(pkg)
            _uiState.update {
                it.copy(
                    isRunningShizukuOp = false,
                    shizukuOpStatus = "",
                    externalDataSummary = ext,
                    hasSavedBackupForPackage = res.isSuccess || it.hasSavedBackupForPackage,
                )
            }
            res.onSuccess { postMessage(it) }.onFailure { postMessage(it.message ?: "Lỗi sao lưu OBB/Data") }
        }
    }

    fun restoreCurrentGameData() {
        val pkg = _uiState.value.inspectionReport?.packageName
        if (pkg.isNullOrBlank()) {
            postMessage("Chưa chọn game để khôi phục.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true, shizukuOpStatus = "Đang khôi phục OBB & Data...") }
            val res = shizuku.restoreExternalData(pkg, backupRootPath())
            runCatching { shizuku.grantLegacyStorage(pkg) }
            _uiState.update { it.copy(isRunningShizukuOp = false, shizukuOpStatus = "") }
            res.onSuccess { postMessage(it) }.onFailure { postMessage(it.message ?: "Lỗi khôi phục OBB/Data") }
        }
    }

    fun installViaShizuku(usePatchedOutput: Boolean) {
        val state = _uiState.value
        val apksToInstall: List<String> = if (usePatchedOutput && state.patchResult != null) {
            listOf(state.patchResult.outputApk.absolutePath) + state.patchResult.splitApks.map { it.absolutePath }
        } else {
            val raw = state.selectedSourceFile ?: run {
                postMessage("Chưa chọn tệp APK để cài đặt.")
                return
            }
            listOf(raw.absolutePath) + state.selectedSplitFiles.map { it.absolutePath }
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true) }
            val res = shizuku.installApks(
                apkPaths = apksToInstall,
                bypassLowTargetSdk = true,
                grantAllPermissions = true,
            )
            _uiState.update { it.copy(isRunningShizukuOp = false) }
            res.onSuccess { msg ->
                postMessage("Cài đặt thành công qua Shizuku: $msg")
                refreshInstalledGames()
            }.onFailure { err ->
                val rawErr = err.message.orEmpty()
                val matches = CrashSignatureCatalog.analyzeLog(rawErr)
                if (matches.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            doctorLogInput = rawErr,
                            doctorMatches = matches,
                            bannerMessage = "Cài thất bại — Bác sĩ Crash đã phân tích nguyên nhân.",
                        )
                    }
                } else {
                    postMessage("Cài qua Shizuku thất bại: $rawErr")
                }
            }
        }
    }

    fun installPatchedNative() {
        val state = _uiState.value
        val files = if (state.patchResult != null) {
            listOf(state.patchResult.outputApk) + state.patchResult.splitApks
        } else {
            val base = state.selectedSourceFile ?: run {
                postMessage("Chưa có tệp APK để cài đặt.")
                return
            }
            listOf(base) + state.selectedSplitFiles
        }
        NativePackageInstaller.launchSystemInstaller(getApplication(), files).onFailure { err ->
            postMessage("Không thể mở trình cài đặt Android: ${err.message}")
        }
    }

    fun deployExtractedObbs() {
        val pkg = _uiState.value.inspectionReport?.packageName
        val obbs = _uiState.value.patchResult?.extractedObbFiles.orEmpty()
        if (pkg.isNullOrBlank() || obbs.isEmpty()) {
            postMessage("Không có tệp OBB nào đã được giải nén.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true) }
            val outcomes = obbs.map { obb -> shizuku.deployObb(obb.absolutePath, pkg, obb.name) }
            _uiState.update { it.copy(isRunningShizukuOp = false) }
            val failed = outcomes.firstOrNull { it.isFailure }
            if (failed != null) {
                postMessage("Lỗi triển khai OBB: ${failed.exceptionOrNull()?.message}")
            } else {
                postMessage("Đã chép ${obbs.size} tệp OBB vào /sdcard/Android/obb/$pkg/")
            }
        }
    }

    fun setRuntimeFilter(onlyLegacy: Boolean) {
        _uiState.update { it.copy(showOnlyLegacyApps = onlyLegacy) }
    }

    fun setRuntimeSearch(query: String) {
        _uiState.update { it.copy(runtimeSearchQuery = query) }
    }

    fun selectRuntimePackage(pkg: String) {
        _uiState.update { it.copy(selectedRuntimePackage = pkg) }
    }

    fun applyRuntimeProfile(
        packageName: String,
        driver: String,
        fpsCap: Int,
        downscale: String,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true) }
            val drvRes = shizuku.setAngleDriver(packageName, driver)
            val gameRes = shizuku.setGameInterventions(packageName, fpsCap, downscale, "standard")
            _uiState.update { state ->
                val updatedList = state.installedGames.map { item ->
                    if (item.packageName == packageName) {
                        item.copy(currentDriver = driver, currentFpsCap = fpsCap, currentDownscale = downscale)
                    } else item
                }
                state.copy(isRunningShizukuOp = false, installedGames = updatedList)
            }
            val msg = buildString {
                drvRes.onSuccess { append(it) }.onFailure { append("Driver: ${it.message}") }
                append(" · ")
                gameRes.onSuccess { append(it) }.onFailure { append("GameMode: ${it.message}") }
            }
            postMessage(msg)
        }
    }

    fun grantLegacyStorage(packageName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningShizukuOp = true) }
            val res = shizuku.grantLegacyStorage(packageName)
            _uiState.update { it.copy(isRunningShizukuOp = false) }
            res.onSuccess { postMessage(it) }.onFailure { postMessage(it.message ?: "Lỗi cấp quyền") }
        }
    }

    fun launchInstalledGame(packageName: String) {
        if (!NativePackageInstaller.launchApp(getApplication(), packageName)) {
            postMessage("Không tìm thấy Launcher Activity cho $packageName")
        }
    }

    fun updateDoctorPackage(pkg: String) {
        _uiState.update { it.copy(doctorTargetPackage = pkg) }
    }

    fun updateDoctorLogInput(log: String) {
        _uiState.update { it.copy(doctorLogInput = log) }
    }

    fun analyzeCurrentDoctorLog() {
        val raw = _uiState.value.doctorLogInput
        val matches = CrashSignatureCatalog.analyzeLog(raw)
        _uiState.update {
            it.copy(
                doctorMatches = matches,
                bannerMessage = if (matches.isEmpty()) {
                    "Không thấy mẫu lỗi game cũ quen thuộc trong đoạn log này."
                } else {
                    "Phát hiện ${matches.size} nguyên nhân lỗi tương thích."
                },
            )
        }
    }

    fun captureLiveLogcat() {
        val pkg = _uiState.value.doctorTargetPackage.trim()
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingLogcat = true) }
            val res = shizuku.capturePackageLogcat(pkg)
            res.onSuccess { logText ->
                val matches = CrashSignatureCatalog.analyzeLog(logText)
                _uiState.update {
                    it.copy(
                        isCapturingLogcat = false,
                        doctorLogInput = logText,
                        doctorMatches = matches,
                        bannerMessage = "Đã thu thập Logcat (${matches.size} chẩn đoán).",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCapturingLogcat = false,
                        bannerMessage = err.message ?: "Không thể đọc Logcat.",
                    )
                }
            }
        }
    }

    fun applyDoctorFix(action: DoctorFixAction) {
        val targetPkg = _uiState.value.doctorTargetPackage.trim()
        when (action) {
            DoctorFixAction.SHIZUKU_BYPASS_SDK_INSTALL,
            DoctorFixAction.KEEP_LOW_TARGET_SDK_VIA_SHIZUKU -> {
                updatePatchOptions { it.copy(bumpTargetSdk = false) }
                _uiState.update { it.copy(activeTab = AppTab.WORKBENCH) }
                postMessage("Đã tắt nâng targetSdk để giữ hành vi gốc — hãy dùng Cài vượt rào qua Shizuku.")
            }
            DoctorFixAction.PATCH_APACHE_HTTP_LEGACY -> {
                updatePatchOptions { it.copy(injectApacheHttpLegacy = true) }
                _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
            }
            DoctorFixAction.PATCH_EXTRACT_NATIVE_LIBS -> {
                updatePatchOptions { it.copy(forceExtractNativeLibs = true) }
                _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
            }
            DoctorFixAction.PATCH_16KB_COMPAT_AND_ALIGN -> {
                updatePatchOptions {
                    it.copy(
                        enableAndroid16PageSizeCompat = true,
                        forceExtractNativeLibs = true,
                        patchSafeElf16KbHeaders = true,
                        alignZip16Kb = true,
                    )
                }
                _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
            }
            DoctorFixAction.PATCH_RESIGN_V2_V3 -> {
                updatePatchOptions { it.copy(resignV1V2V3 = true) }
                _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
            }
            DoctorFixAction.PATCH_CLEARTEXT_HTTP -> {
                updatePatchOptions { it.copy(enableCleartextTraffic = true) }
                _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
            }
            DoctorFixAction.PATCH_STORAGE_AND_DEPLOY_OBB -> {
                if (targetPkg.isNotBlank() && _uiState.value.deviceProfile.shizukuPermissionGranted) {
                    grantLegacyStorage(targetPkg)
                } else {
                    updatePatchOptions { it.copy(enableLegacyStorageFlags = true) }
                    _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
                }
            }
            DoctorFixAction.TUNE_FORCE_NATIVE_GLES -> {
                if (targetPkg.isNotBlank()) {
                    applyRuntimeProfile(targetPkg, driver = "native", fpsCap = 60, downscale = "1.0")
                } else {
                    _uiState.update { it.copy(activeTab = AppTab.RUNTIME) }
                }
            }
            DoctorFixAction.TUNE_LIMIT_60_FPS -> {
                if (targetPkg.isNotBlank()) {
                    applyRuntimeProfile(targetPkg, driver = "default", fpsCap = 60, downscale = "1.0")
                } else {
                    _uiState.update { it.copy(activeTab = AppTab.RUNTIME) }
                }
            }
            DoctorFixAction.HANDOFF_ARM32_TRANSLATOR -> {
                _uiState.update { it.copy(activeTab = AppTab.WORKBENCH) }
            }
            DoctorFixAction.PATCH_UNITY_JNIBRIDGE_DEFAULT_METHODS -> {
                updatePatchOptions { it.copy(patchUnityJniBridgeDefaultMethods = true) }
                _uiState.update { it.copy(activeTab = AppTab.PATCHER) }
                postMessage("Đã bật mô-đun vá Unity JNIBridge (Android 17 default method) — hãy bấm Bắt đầu vá & ký lại APK.")
            }
        }
    }

    private fun postMessage(msg: String) {
        _uiState.update { it.copy(bannerMessage = msg) }
    }

    private fun copyUriToWorkFile(uri: Uri): File {
        val resolver = getApplication<Application>().contentResolver
        var fileName = "selected_game.apk"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) fileName = cursor.getString(idx) ?: fileName
            }
        }
        val cleanName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val workDir = File(getApplication<Application>().cacheDir, "work").apply { mkdirs() }
        val target = File(workDir, cleanName)
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
        } ?: error("Không thể mở luồng tệp từ URI")
        return target
    }
}

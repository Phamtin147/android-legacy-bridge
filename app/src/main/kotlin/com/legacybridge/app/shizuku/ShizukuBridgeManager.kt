package com.legacybridge.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.legacybridge.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.coroutines.resume

data class ExternalDataSummary(
    val obbFileCount: Int = 0,
    val obbBytes: Long = 0L,
    val dataBytes: Long = 0L,
) {
    val hasExternalContent: Boolean get() = obbFileCount > 0 || obbBytes > 0L || dataBytes > 0L
}

data class ShizukuStatus(
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val serviceBound: Boolean = false,
)

class ShizukuBridgeManager(private val context: Context) {

    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var shellService: ILegacyBridgeShellService? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refreshStatus() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        _status.value = ShizukuStatus(binderAlive = false, permissionGranted = false, serviceBound = false)
    }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        val granted = grantResult == PackageManager.PERMISSION_GRANTED
        _status.value = _status.value.copy(permissionGranted = granted)
    }

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, LegacyBridgeShellService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("shell_bridge")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private var activeConnection: ServiceConnection? = null

    fun register() {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
            refreshStatus()
        }
    }

    fun unregister() {
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            activeConnection?.let { Shizuku.unbindUserService(userServiceArgs, it, true) }
        }
        shellService = null
        activeConnection = null
    }

    fun refreshStatus(): ShizukuStatus {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val next = ShizukuStatus(
            binderAlive = alive,
            permissionGranted = granted,
            serviceBound = shellService != null && alive,
        )
        _status.value = next
        return next
    }

    fun requestPermission(requestCode: Int = 1042): Boolean {
        return runCatching {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
                return true
            }
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    private suspend fun ensureService(): ILegacyBridgeShellService? = withContext(Dispatchers.IO) {
        shellService?.let { return@withContext it }
        val st = refreshStatus()
        if (!st.binderAlive || !st.permissionGranted) return@withContext null

        withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine { cont ->
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        val iface = ILegacyBridgeShellService.Stub.asInterface(service)
                        shellService = iface
                        _status.value = _status.value.copy(serviceBound = true)
                        if (cont.isActive) cont.resume(iface)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        shellService = null
                        _status.value = _status.value.copy(serviceBound = false)
                    }
                }
                activeConnection = conn
                runCatching {
                    Shizuku.bindUserService(userServiceArgs, conn)
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun installApks(
        apkPaths: List<String>,
        bypassLowTargetSdk: Boolean = true,
        grantAllPermissions: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext Result.failure(
            IllegalStateException("Shizuku chưa chạy hoặc chưa được cấp quyền."),
        )
        runCatching {
            val files = apkPaths.map { File(it) }
            val missing = files.firstOrNull { !it.exists() || !it.isFile }
            if (missing != null) error("Không tìm thấy tệp APK nguồn: ${missing.name}")

            // Stream over Binder ParcelFileDescriptor so UID 2000 (Shizuku shell) NEVER hits
            // EACCES / FileNotFound on app-private files!
            val fds = files.map { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
            val sizes = files.map { it.length() }.toLongArray()
            try {
                val out = svc.installApkFds(fds.toTypedArray(), sizes, bypassLowTargetSdk, grantAllPermissions)
                if (out.startsWith("ERROR:")) error(out) else out
            } finally {
                fds.forEach { runCatching { it.close() } }
            }
        }
    }

    suspend fun inspectExternalData(packageName: String): ExternalDataSummary = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext ExternalDataSummary()
        val raw = runCatching { svc.inspectAppExternalData(packageName) }.getOrDefault("")
        if (!raw.contains("OBB_COUNT=")) return@withContext ExternalDataSummary()
        val map = raw.split('|').mapNotNull {
            val parts = it.split('=')
            if (parts.size == 2) parts[0] to parts[1].toLongOrNull() else null
        }.toMap()
        ExternalDataSummary(
            obbFileCount = (map["OBB_COUNT"] ?: 0L).toInt(),
            obbBytes = map["OBB_BYTES"] ?: 0L,
            dataBytes = map["DATA_BYTES"] ?: 0L,
        )
    }

    suspend fun backupExternalData(packageName: String, backupRootDir: String): Result<String> =
        withContext(Dispatchers.IO) {
            val svc = ensureService() ?: return@withContext Result.failure(
                IllegalStateException("Cần Shizuku để sao lưu /Android/obb và /Android/data."),
            )
            runCatching {
                val out = svc.backupAppExternalData(packageName, backupRootDir)
                if (out.startsWith("ERROR:")) error(out) else out
            }
        }

    suspend fun restoreExternalData(packageName: String, backupRootDir: String): Result<String> =
        withContext(Dispatchers.IO) {
            val svc = ensureService() ?: return@withContext Result.failure(
                IllegalStateException("Cần Shizuku để khôi phục /Android/obb và /Android/data."),
            )
            runCatching {
                val out = svc.restoreAppExternalData(packageName, backupRootDir)
                if (out.startsWith("ERROR:")) error(out) else out
            }
        }

    /**
     * Atomic Play Store replacement flow (zero data loss!):
     * 1. Backup /sdcard/Android/obb/<pkg> and /sdcard/Android/data/<pkg>
     * 2. Uninstall conflicting Play Store signature
     * 3. Stream-install patched base + ALL co-signed split APKs via ParcelFileDescriptor
     * 4. Restore OBB & external data
     * 5. Auto-grant Legacy Storage & MANAGE_EXTERNAL_STORAGE
     */
    suspend fun replaceInstalledGamePreservingData(
        packageName: String,
        apkPaths: List<String>,
        backupRootDir: String,
        bypassLowTargetSdk: Boolean = true,
        onStep: (String) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext Result.failure(
            IllegalStateException("Cần Shizuku để thay thế trọn gói mà vẫn giữ OBB & Data."),
        )
        runCatching {
            onStep("1/5 Đang sao lưu /Android/obb & /Android/data...")
            val backupOut = svc.backupAppExternalData(packageName, backupRootDir)
            if (backupOut.startsWith("ERROR:")) error("Sao lưu thất bại (đã hủy gỡ cài đặt để bảo vệ dữ liệu): $backupOut")

            onStep("2/5 Đang gỡ chữ ký gốc bị xung đột...")
            val uninstallOut = svc.uninstallPackage(packageName)
            if (uninstallOut.startsWith("ERROR:")) error("Không thể gỡ bản gốc: $uninstallOut")

            onStep("3/5 Đang cài đặt APK đã vá (kèm toàn bộ Split APK)...")
            val installRes = installApks(apkPaths, bypassLowTargetSdk = bypassLowTargetSdk, grantAllPermissions = true)
            installRes.getOrElse { err ->
                // Restore backup even if install fails so user never loses OBB!
                runCatching { svc.restoreAppExternalData(packageName, backupRootDir) }
                error("Cài bản vá thất bại (OBB/Data vẫn được giữ an toàn trong bản sao lưu): ${err.message}")
            }

            onStep("4/5 Đang khôi phục nguyên vẹn OBB & Data...")
            val restoreOut = svc.restoreAppExternalData(packageName, backupRootDir)
            if (restoreOut.startsWith("ERROR:")) error("Cài xong nhưng khôi phục OBB/Data gặp lỗi: $restoreOut")

            onStep("5/5 Đang cấp quyền bộ nhớ Legacy Storage...")
            runCatching { svc.grantLegacyStorageAccess(packageName) }

            "Hoàn tất thay thế trọn gói! $restoreOut"
        }
    }

    suspend fun deployObb(
        sourceObbPath: String,
        packageName: String,
        obbFileName: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext Result.failure(
            IllegalStateException("Cần Shizuku để ghi dữ liệu vào /Android/obb/."),
        )
        runCatching {
            val out = svc.deployObbFile(sourceObbPath, packageName, obbFileName)
            if (out.startsWith("ERROR:")) error(out) else out
        }
    }

    suspend fun setAngleDriver(packageName: String, mode: String): Result<String> = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext Result.failure(
            IllegalStateException("Cần Shizuku để đổi driver OpenGL ES / ANGLE."),
        )
        runCatching {
            val out = svc.setAngleDriver(packageName, mode)
            if (out.startsWith("ERROR:")) error(out) else out
        }
    }

    suspend fun getAngleDriver(packageName: String): String = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext "default"
        runCatching { svc.getAngleDriver(packageName) }.getOrDefault("default")
    }

    suspend fun setGameInterventions(
        packageName: String,
        fps: Int,
        downscale: String,
        mode: String = "standard",
    ): Result<String> = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext Result.failure(
            IllegalStateException("Cần Shizuku để áp dụng cmd game (FPS & Downscale)."),
        )
        runCatching {
            val out = svc.setGameInterventions(packageName, fps, downscale, mode)
            if (out.startsWith("ERROR:")) error(out) else out
        }
    }

    suspend fun grantLegacyStorage(packageName: String): Result<String> = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext Result.failure(
            IllegalStateException("Cần Shizuku để cấp quyền Legacy Storage."),
        )
        runCatching {
            val out = svc.grantLegacyStorageAccess(packageName)
            if (out.startsWith("ERROR:")) error(out) else out
        }
    }

    suspend fun capturePackageLogcat(packageName: String, maxLines: Int = 350): Result<String> =
        withContext(Dispatchers.IO) {
            val svc = ensureService() ?: return@withContext Result.failure(
                IllegalStateException("Cần Shizuku để đọc Logcat thời gian thực."),
            )
            runCatching { svc.capturePackageLogcat(packageName, maxLines) }
        }
}

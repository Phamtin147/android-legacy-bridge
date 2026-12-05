package com.legacybridge.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.legacybridge.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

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
            val out = svc.installApksBypassSdk(apkPaths.toTypedArray(), bypassLowTargetSdk, grantAllPermissions)
            if (out.startsWith("ERROR:")) error(out) else out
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

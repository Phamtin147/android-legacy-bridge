package com.legacybridge.app.platform

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.view.Display
import com.legacybridge.app.shizuku.ShizukuStatus
import com.legacybridge.core.model.DeviceProfile
import kotlin.math.roundToInt

object DeviceTelemetryProvider {

    fun collect(context: Context, shizukuStatus: ShizukuStatus): DeviceProfile {
        val pageSize = runCatching {
            Os.sysconf(OsConstants._SC_PAGESIZE).toInt()
        }.getOrDefault(4096)

        val refreshRate = runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            display?.supportedModes?.maxOfOrNull { it.refreshRate }?.roundToInt()
                ?: display?.refreshRate?.roundToInt()
                ?: 60
        }.getOrDefault(60)

        val model = listOfNotNull(Build.MANUFACTURER, Build.MODEL)
            .joinToString(" ")
            .replaceFirstChar { it.uppercase() }
            .ifBlank { "Android Device" }

        return DeviceProfile(
            apiLevel = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
            modelName = model,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            supported32BitAbis = Build.SUPPORTED_32_BIT_ABIS.toList(),
            supported64BitAbis = Build.SUPPORTED_64_BIT_ABIS.toList(),
            pageSizeBytes = pageSize,
            shizukuAvailable = shizukuStatus.binderAlive,
            shizukuPermissionGranted = shizukuStatus.permissionGranted,
            gpuRenderer = Build.HARDWARE ?: "SoC GPU",
            maxRefreshRateHz = refreshRate,
        )
    }
}

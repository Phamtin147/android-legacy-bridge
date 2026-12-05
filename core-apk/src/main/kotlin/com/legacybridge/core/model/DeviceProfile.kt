package com.legacybridge.core.model

data class DeviceProfile(
    val apiLevel: Int,
    val androidRelease: String,
    val modelName: String,
    val supportedAbis: List<String>,
    val supported32BitAbis: List<String>,
    val supported64BitAbis: List<String>,
    val pageSizeBytes: Int,
    val shizukuAvailable: Boolean,
    val shizukuPermissionGranted: Boolean,
    val gpuRenderer: String = "Unknown GPU",
    val maxRefreshRateHz: Int = 60,
) {
    val supports32BitArm: Boolean
        get() = supported32BitAbis.any { it.startsWith("armeabi") }

    val supports64BitArm: Boolean
        get() = supported64BitAbis.contains("arm64-v8a")

    val is16KbPageDevice: Boolean
        get() = pageSizeBytes >= 16384

    val blocksLowTargetSdk: Boolean
        get() = apiLevel >= 34

    val minimumInstallTargetSdk: Int
        get() = when {
            apiLevel >= 35 -> 24
            apiLevel >= 34 -> 23
            else -> 1
        }
}

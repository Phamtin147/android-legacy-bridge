package com.legacybridge.app.platform

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledGameItem(
    val packageName: String,
    val label: String,
    val versionName: String,
    val targetSdkVersion: Int,
    val minSdkVersion: Int,
    val sourceApkPath: String,
    val splitApkPaths: List<String> = emptyList(),
    val isGameCategory: Boolean,
    val isLegacyTarget: Boolean,
    val currentDriver: String = "default",
    val currentFpsCap: Int = 0,
    val currentDownscale: String = "1.0",
)

object InstalledGamesRepository {

    suspend fun loadUserApps(context: Context): List<InstalledGameItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }

        packages.mapNotNull { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem || pkgInfo.packageName == context.packageName) return@mapNotNull null

            val isGame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appInfo.category == ApplicationInfo.CATEGORY_GAME
            } else {
                @Suppress("DEPRECATION")
                (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            }

            val targetSdk = appInfo.targetSdkVersion
            val minSdk = appInfo.minSdkVersion
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkgInfo.packageName)

            InstalledGameItem(
                packageName = pkgInfo.packageName,
                label = label,
                versionName = pkgInfo.versionName ?: "1.0",
                targetSdkVersion = targetSdk,
                minSdkVersion = minSdk,
                sourceApkPath = appInfo.sourceDir ?: "",
                splitApkPaths = appInfo.splitSourceDirs?.toList().orEmpty(),
                isGameCategory = isGame,
                isLegacyTarget = targetSdk < 30,
            )
        }.sortedWith(
            compareByDescending<InstalledGameItem> { it.isGameCategory }
                .thenByDescending { it.isLegacyTarget }
                .thenBy { it.targetSdkVersion }
                .thenBy { it.label.lowercase() },
        )
    }
}

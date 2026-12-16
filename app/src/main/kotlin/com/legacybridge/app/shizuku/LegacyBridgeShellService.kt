package com.legacybridge.app.shizuku

import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.system.exitProcess

/**
 * Runs inside a Shizuku-spawned isolated process (shell UID 2000 or root UID 0).
 *
 * v1.2.0 upgrades:
 * - Supports streaming APKs over Binder ParcelFileDescriptor (`installApkFds`),
 *   completely eliminating UID 2000 "File not found / EACCES" errors on app-private files.
 * - Full OBB & External Data inspection, backup, restore, and clean uninstall so
 *   re-signed Play Store games (like ICEY) retain 100% of their assets & saves!
 */
class LegacyBridgeShellService : ILegacyBridgeShellService.Stub() {

    private val pkgRegex = Regex("^[a-zA-Z0-9._]+$")
    private val driverModes = setOf("native", "angle", "default")
    private val gameModes = setOf("standard", "performance", "battery")

    override fun destroy() {
        exitProcess(0)
    }

    override fun installApksBypassSdk(
        apkPaths: Array<out String>?,
        bypassLowTargetSdk: Boolean,
        grantAllPermissions: Boolean,
    ): String {
        val paths = apkPaths?.filter { it.isNotBlank() } ?: return "ERROR: No APK files provided"
        if (paths.isEmpty()) return "ERROR: No APK files provided"

        val files = paths.map { File(it) }
        val missing = files.firstOrNull { !it.exists() || !it.isFile }
        if (missing != null) return "ERROR: File not found: ${missing.absolutePath}"

        return runInstallSession(
            bypassLowTargetSdk = bypassLowTargetSdk,
            grantAllPermissions = grantAllPermissions,
            count = files.size,
            sizeAt = { files[it].length() },
            openStreamAt = { FileInputStream(files[it]) },
            nameAt = { files[it].name },
        )
    }

    override fun installApkFds(
        fds: Array<out ParcelFileDescriptor>?,
        sizes: LongArray?,
        bypassLowTargetSdk: Boolean,
        grantAllPermissions: Boolean,
    ): String {
        if (fds.isNullOrEmpty() || sizes == null || fds.size != sizes.size) {
            return "ERROR: Invalid APK descriptor array"
        }
        return try {
            runInstallSession(
                bypassLowTargetSdk = bypassLowTargetSdk,
                grantAllPermissions = grantAllPermissions,
                count = fds.size,
                sizeAt = { sizes[it] },
                openStreamAt = { ParcelFileDescriptor.AutoCloseInputStream(fds[it]) },
                nameAt = { "split_$it.apk" },
            )
        } finally {
            fds.forEach { runCatching { it.close() } }
        }
    }

    private fun runInstallSession(
        bypassLowTargetSdk: Boolean,
        grantAllPermissions: Boolean,
        count: Int,
        sizeAt: (Int) -> Long,
        openStreamAt: (Int) -> InputStream,
        nameAt: (Int) -> String,
    ): String {
        val createCmd = mutableListOf("pm", "install-create", "-r")
        if (bypassLowTargetSdk) createCmd += "--bypass-low-target-sdk-block"
        if (grantAllPermissions) createCmd += "-g"

        val createOut = exec(createCmd)
        val sessionId = Regex("\\[(\\d+)\\]").find(createOut)?.groupValues?.getOrNull(1)
            ?: return "ERROR: Failed to create install session: $createOut"

        return try {
            for (idx in 0 until count) {
                val size = sizeAt(idx)
                val writeCmd = listOf(
                    "pm",
                    "install-write",
                    "-S",
                    size.toString(),
                    sessionId,
                    "split_$idx.apk",
                    "-",
                )
                val writeOut = openStreamAt(idx).use { stream ->
                    execWithStdinStream(writeCmd, stream)
                }
                if (!writeOut.contains("Success", ignoreCase = true)) {
                    exec(listOf("pm", "install-abandon", sessionId))
                    return "ERROR: install-write failed for ${nameAt(idx)}: $writeOut"
                }
            }
            val commitOut = exec(listOf("pm", "install-commit", sessionId))
            if (commitOut.contains("Success", ignoreCase = true)) {
                "SUCCESS: $commitOut"
            } else {
                "ERROR: $commitOut"
            }
        } catch (ex: Throwable) {
            runCatching { exec(listOf("pm", "install-abandon", sessionId)) }
            "ERROR: ${ex.message ?: ex.javaClass.simpleName}"
        }
    }

    override fun inspectAppExternalData(packageName: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName)) {
            return "ERROR: Invalid package name"
        }
        val obbDir = File("/sdcard/Android/obb/$packageName")
        val dataDir = File("/sdcard/Android/data/$packageName")
        val obbFiles = if (obbDir.exists()) obbDir.listFiles()?.filter { it.isFile }.orEmpty() else emptyList()
        val obbBytes = obbFiles.sumOf { it.length() }
        val dataBytes = dirSizeBytes(dataDir)
        return "OBB_COUNT=${obbFiles.size}|OBB_BYTES=$obbBytes|DATA_BYTES=$dataBytes"
    }

    override fun backupAppExternalData(packageName: String?, backupRootDir: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName) || backupRootDir.isNullOrBlank()) {
            return "ERROR: Invalid backup parameters"
        }
        val obbSrc = "/sdcard/Android/obb/$packageName"
        val dataSrc = "/sdcard/Android/data/$packageName"
        val pkgBackup = "$backupRootDir/$packageName"
        val obbDst = "$pkgBackup/obb"
        val dataDst = "$pkgBackup/data"

        val backedUpParts = mutableListOf<String>()
        if (File(obbSrc).exists() && (File(obbSrc).list()?.isNotEmpty() == true)) {
            exec(listOf("rm", "-rf", obbDst))
            exec(listOf("mkdir", "-p", obbDst))
            val cpOut = exec(listOf("cp", "-rf", "$obbSrc/.", obbDst))
            val count = File(obbDst).listFiles()?.size ?: 0
            val mb = dirSizeBytes(File(obbDst)) / (1024.0 * 1024.0)
            if (count == 0) return "ERROR: Failed to backup OBB ($cpOut)"
            backedUpParts += "OBB ($count file, ${"%.1f".format(mb)} MB)"
        }
        if (File(dataSrc).exists() && (File(dataSrc).list()?.isNotEmpty() == true)) {
            exec(listOf("rm", "-rf", dataDst))
            exec(listOf("mkdir", "-p", dataDst))
            exec(listOf("cp", "-rf", "$dataSrc/.", dataDst))
            val mb = dirSizeBytes(File(dataDst)) / (1024.0 * 1024.0)
            backedUpParts += "Data (${"%.1f".format(mb)} MB)"
        }

        return if (backedUpParts.isEmpty()) {
            "SUCCESS: Không có tệp OBB/Data ngoài cần sao lưu cho $packageName"
        } else {
            "SUCCESS: Đã sao lưu ${backedUpParts.joinToString(" + ")} vào $pkgBackup"
        }
    }

    override fun restoreAppExternalData(packageName: String?, backupRootDir: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName) || backupRootDir.isNullOrBlank()) {
            return "ERROR: Invalid restore parameters"
        }
        val pkgBackup = "$backupRootDir/$packageName"
        val obbBackup = "$pkgBackup/obb"
        val dataBackup = "$pkgBackup/data"
        val obbTarget = "/sdcard/Android/obb/$packageName"
        val dataTarget = "/sdcard/Android/data/$packageName"

        val restored = mutableListOf<String>()
        if (File(obbBackup).exists() && (File(obbBackup).list()?.isNotEmpty() == true)) {
            exec(listOf("mkdir", "-p", obbTarget))
            exec(listOf("cp", "-rf", "$obbBackup/.", obbTarget))
            exec(listOf("chmod", "-R", "0775", obbTarget))
            val count = File(obbTarget).listFiles()?.size ?: 0
            restored += "OBB ($count file)"
        }
        if (File(dataBackup).exists() && (File(dataBackup).list()?.isNotEmpty() == true)) {
            exec(listOf("mkdir", "-p", dataTarget))
            exec(listOf("cp", "-rf", "$dataBackup/.", dataTarget))
            exec(listOf("chmod", "-R", "0775", dataTarget))
            restored += "Android/data"
        }

        return if (restored.isEmpty()) {
            "SUCCESS: Không tìm thấy bản sao lưu OBB/Data nào cho $packageName"
        } else {
            "SUCCESS: Đã khôi phục ${restored.joinToString(" + ")} cho $packageName"
        }
    }

    override fun uninstallPackage(packageName: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName)) {
            return "ERROR: Invalid package name"
        }
        val out = exec(listOf("pm", "uninstall", packageName))
        return if (out.contains("Success", ignoreCase = true) || out.contains("not installed", ignoreCase = true)) {
            "SUCCESS: $out"
        } else {
            "ERROR: $out"
        }
    }

    override fun deployObbFile(
        sourceObbPath: String?,
        packageName: String?,
        obbFileName: String?,
    ): String {
        if (sourceObbPath.isNullOrBlank() || packageName.isNullOrBlank() || obbFileName.isNullOrBlank()) {
            return "ERROR: Missing OBB parameters"
        }
        if (!pkgRegex.matches(packageName)) return "ERROR: Invalid package name"
        val safeObbName = File(obbFileName).name
        val source = File(sourceObbPath)
        if (!source.exists()) return "ERROR: Source OBB missing: $sourceObbPath"

        val targetDir = "/sdcard/Android/obb/$packageName"
        val mkdirOut = exec(listOf("mkdir", "-p", targetDir))
        val targetFile = "$targetDir/$safeObbName"
        val cpOut = exec(listOf("cp", "-f", source.absolutePath, targetFile))
        val check = exec(listOf("ls", "-lh", targetFile))
        return if (check.contains(safeObbName)) {
            "SUCCESS: Deployed to $targetFile"
        } else {
            "ERROR: OBB copy failed ($mkdirOut $cpOut $check)"
        }
    }

    override fun setAngleDriver(packageName: String?, driverMode: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName)) {
            return "ERROR: Invalid package name"
        }
        val mode = driverMode?.lowercase()?.trim() ?: "default"
        if (mode !in driverModes) return "ERROR: Unsupported driver mode: $mode"

        val existingPkgs = parseCsvSetting(exec(listOf("settings", "get", "global", "angle_gl_driver_selection_pkgs")))
        val existingVals = parseCsvSetting(exec(listOf("settings", "get", "global", "angle_gl_driver_selection_values")))

        val map = LinkedHashMap<String, String>()
        for (i in existingPkgs.indices) {
            val v = existingVals.getOrNull(i) ?: "default"
            map[existingPkgs[i]] = v
        }

        if (mode == "default") {
            map.remove(packageName)
        } else {
            map[packageName] = mode
        }

        if (map.isEmpty()) {
            exec(listOf("settings", "delete", "global", "angle_gl_driver_selection_pkgs"))
            exec(listOf("settings", "delete", "global", "angle_gl_driver_selection_values"))
            return "SUCCESS: Restored system default GLES/ANGLE driver for $packageName"
        }

        val pkgsCsv = map.keys.joinToString(",")
        val valsCsv = map.values.joinToString(",")
        exec(listOf("settings", "put", "global", "angle_gl_driver_selection_pkgs", pkgsCsv))
        exec(listOf("settings", "put", "global", "angle_gl_driver_selection_values", valsCsv))
        return "SUCCESS: Set GL driver for $packageName -> $mode"
    }

    override fun getAngleDriver(packageName: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName)) return "default"
        val existingPkgs = parseCsvSetting(exec(listOf("settings", "get", "global", "angle_gl_driver_selection_pkgs")))
        val existingVals = parseCsvSetting(exec(listOf("settings", "get", "global", "angle_gl_driver_selection_values")))
        val idx = existingPkgs.indexOf(packageName)
        return if (idx >= 0) existingVals.getOrElse(idx) { "default" } else "default"
    }

    override fun setGameInterventions(
        packageName: String?,
        fps: Int,
        downscaleFactor: String?,
        gameMode: String?,
    ): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName)) {
            return "ERROR: Invalid package name"
        }
        val outputs = mutableListOf<String>()

        val setCmd = mutableListOf("cmd", "game", "set")
        if (fps > 0) {
            setCmd += listOf("--fps", fps.toString())
        } else {
            setCmd += listOf("--fps", "disable")
        }
        if (!downscaleFactor.isNullOrBlank() && downscaleFactor != "1.0" && downscaleFactor != "disable") {
            setCmd += listOf("--downscale", downscaleFactor)
        } else {
            setCmd += listOf("--downscale", "disable")
        }
        setCmd += packageName
        outputs += exec(setCmd)

        val mode = gameMode?.lowercase()?.trim()
        if (mode != null && mode in gameModes) {
            outputs += exec(listOf("cmd", "game", "mode", mode, packageName))
        }

        val joined = outputs.joinToString(" | ").trim()
        return if (joined.contains("Error", ignoreCase = true) || joined.contains("Exception", ignoreCase = true)) {
            "WARNING: $joined"
        } else {
            "SUCCESS: Applied Game Mode ($fps FPS, scale=${downscaleFactor ?: "1.0"}) to $packageName"
        }
    }

    override fun grantLegacyStorageAccess(packageName: String?): String {
        if (packageName.isNullOrBlank() || !pkgRegex.matches(packageName)) {
            return "ERROR: Invalid package name"
        }
        val ops = listOf(
            listOf("appops", "set", packageName, "MANAGE_EXTERNAL_STORAGE", "allow"),
            listOf("appops", "set", packageName, "LEGACY_STORAGE", "allow"),
            listOf("pm", "grant", packageName, "android.permission.READ_EXTERNAL_STORAGE"),
            listOf("pm", "grant", packageName, "android.permission.WRITE_EXTERNAL_STORAGE"),
        )
        val out = ops.map { exec(it) }.filter { it.isNotBlank() }.joinToString("; ")
        return "SUCCESS: Granted legacy storage policies for $packageName${if (out.isNotEmpty()) " ($out)" else ""}"
    }

    override fun capturePackageLogcat(packageName: String?, maxLines: Int): String {
        val safeLines = maxLines.coerceIn(50, 3000)
        val mainRaw = exec(listOf("logcat", "-d", "-v", "time", "-t", safeLines.toString()))
        val crashRaw = exec(listOf("logcat", "-b", "crash", "-d", "-v", "time", "-t", "150"))
        val combined = buildString {
            if (mainRaw.isNotBlank()) appendLine(mainRaw)
            if (crashRaw.isNotBlank()) {
                appendLine("--- CRASH BUFFER ---")
                appendLine(crashRaw)
            }
        }
        if (packageName.isNullOrBlank()) return combined.trim()
        val pkgLower = packageName.lowercase()
        val filtered = combined.lineSequence()
            .filter { line ->
                val l = line.lowercase()
                l.contains(pkgLower) ||
                    l.contains("androidruntime") ||
                    l.contains("fatal") ||
                    l.contains("nosuchmethoderror") ||
                    l.contains("jnibridge") ||
                    l.contains("serviceconnection") ||
                    l.contains("unity") ||
                    l.contains("linker") ||
                    l.contains("libegl") ||
                    l.contains("packageinstaller")
            }
            .toList()
        return if (filtered.isEmpty()) combined.lines().takeLast(150).joinToString("\n")
        else filtered.takeLast(300).joinToString("\n")
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun parseCsvSetting(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return emptyList()
        return trimmed.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun exec(command: List<String>): String {
        val pb = ProcessBuilder(command).redirectErrorStream(true)
        val process = pb.start()
        val out = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return out.trim()
    }

    private fun execWithStdinStream(command: List<String>, inputStream: InputStream): String {
        val pb = ProcessBuilder(command).redirectErrorStream(true)
        val process = pb.start()
        process.outputStream.use { os ->
            inputStream.copyTo(os, bufferSize = 64 * 1024)
        }
        val out = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return out.trim()
    }
}

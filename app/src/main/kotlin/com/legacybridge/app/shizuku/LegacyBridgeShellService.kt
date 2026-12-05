package com.legacybridge.app.shizuku

import java.io.File
import java.io.FileInputStream
import kotlin.system.exitProcess

/**
 * Runs inside a Shizuku-spawned isolated process (shell UID 2000 or root UID 0).
 * Uses strict ProcessBuilder argument arrays (zero shell string injection) to execute
 * Android platform compatibility commands without requiring Root.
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

        // Multi-APK & single-APK session install via `pm install-create` / `install-write` / `install-commit`
        // so both standalone APKs and XAPK split bundles work identically and stream from app-private dirs.
        val createCmd = mutableListOf("pm", "install-create", "-r")
        if (bypassLowTargetSdk) createCmd += "--bypass-low-target-sdk-block"
        if (grantAllPermissions) createCmd += "-g"

        val createOut = exec(createCmd)
        val sessionId = Regex("\\[(\\d+)\\]").find(createOut)?.groupValues?.getOrNull(1)
            ?: return "ERROR: Failed to create install session: $createOut"

        return try {
            files.forEachIndexed { idx, apkFile ->
                val writeCmd = listOf(
                    "pm",
                    "install-write",
                    "-S",
                    apkFile.length().toString(),
                    sessionId,
                    "split_$idx.apk",
                    "-",
                )
                val writeOut = execWithStdinFile(writeCmd, apkFile)
                if (!writeOut.contains("Success", ignoreCase = true)) {
                    exec(listOf("pm", "install-abandon", sessionId))
                    return "ERROR: install-write failed for ${apkFile.name}: $writeOut"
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
        val safeLines = maxLines.coerceIn(50, 800)
        val raw = exec(listOf("logcat", "-d", "-v", "time", "-t", safeLines.toString()))
        if (packageName.isNullOrBlank()) return raw
        val pkgLower = packageName.lowercase()
        val filtered = raw.lineSequence()
            .filter { line ->
                val l = line.lowercase()
                l.contains(pkgLower) ||
                    l.contains("androidruntime") ||
                    l.contains("fatal") ||
                    l.contains("linker") ||
                    l.contains("libegl") ||
                    l.contains("packageinstaller")
            }
            .toList()
        return if (filtered.isEmpty()) raw.lines().takeLast(120).joinToString("\n")
        else filtered.takeLast(250).joinToString("\n")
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

    private fun execWithStdinFile(command: List<String>, inputFile: File): String {
        val pb = ProcessBuilder(command).redirectErrorStream(true)
        val process = pb.start()
        FileInputStream(inputFile).use { fis ->
            process.outputStream.use { os ->
                fis.copyTo(os, bufferSize = 64 * 1024)
            }
        }
        val out = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return out.trim()
    }
}

package com.legacybridge.core.patch

import com.legacybridge.core.model.XapkContents
import java.io.File
import java.util.zip.ZipFile

/**
 * Unpacks .xapk / .apks / .apkm bundle archives into base APK, split APKs, and .obb expansion files.
 */
object XapkBundleExtractor {
    private val pkgRegex = Regex("\"package_name\"\\s*:\\s*\"([^\"]+)\"")

    fun isBundleArchive(file: File): Boolean {
        val lower = file.name.lowercase()
        if (lower.endsWith(".xapk") || lower.endsWith(".apks") || lower.endsWith(".apkm")) {
            return true
        }
        return runCatching {
            ZipFile(file).use { zip ->
                zip.getEntry("AndroidManifest.xml") == null &&
                    zip.entries().asSequence().any { it.name.endsWith(".apk", ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    fun extract(bundleFile: File, workDir: File): XapkContents {
        if (!workDir.exists()) workDir.mkdirs()
        val apksDir = File(workDir, "apks").apply { mkdirs() }
        val obbDir = File(workDir, "obb").apply { mkdirs() }

        val extractedApks = mutableListOf<File>()
        val extractedObbs = mutableListOf<File>()
        var packageNameHint: String? = null

        ZipFile(bundleFile).use { zip ->
            val manifestEntry = zip.getEntry("manifest.json")
            if (manifestEntry != null) {
                val json = zip.getInputStream(manifestEntry).bufferedReader().use { it.readText() }
                packageNameHint = pkgRegex.find(json)?.groupValues?.getOrNull(1)
            }

            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val cleanName = File(entry.name).name
                when {
                    cleanName.endsWith(".apk", ignoreCase = true) -> {
                        val out = File(apksDir, cleanName)
                        zip.getInputStream(entry).use { input ->
                            out.outputStream().use { output -> input.copyTo(output) }
                        }
                        extractedApks += out
                    }
                    cleanName.endsWith(".obb", ignoreCase = true) -> {
                        val out = File(obbDir, cleanName)
                        zip.getInputStream(entry).use { input ->
                            out.outputStream().use { output -> input.copyTo(output) }
                        }
                        extractedObbs += out
                    }
                }
            }
        }

        require(extractedApks.isNotEmpty()) {
            "No APK files found inside archive: ${bundleFile.name}"
        }

        val baseApk = selectBaseApk(extractedApks, packageNameHint)
        val splits = extractedApks.filter { it != baseApk }
        return XapkContents(
            baseApk = baseApk,
            splitApks = splits,
            obbFiles = extractedObbs,
            packageNameHint = packageNameHint,
        )
    }

    private fun selectBaseApk(apks: List<File>, packageNameHint: String?): File {
        if (apks.size == 1) return apks.first()
        apks.firstOrNull { it.name.equals("base.apk", ignoreCase = true) }?.let { return it }
        if (!packageNameHint.isNullOrBlank()) {
            apks.firstOrNull { it.name.equals("$packageNameHint.apk", ignoreCase = true) }?.let { return it }
        }
        apks.firstOrNull { !it.name.startsWith("config.", ignoreCase = true) && !it.name.startsWith("split_", ignoreCase = true) }
            ?.let { return it }
        return apks.maxBy { it.length() }
    }
}

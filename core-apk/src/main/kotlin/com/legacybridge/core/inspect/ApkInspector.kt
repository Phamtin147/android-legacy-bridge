package com.legacybridge.core.inspect

import com.legacybridge.core.elf.ElfAlignmentAnalyzer
import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.ElfLibraryReport
import com.legacybridge.core.model.GameEngine
import com.legacybridge.core.patch.AndroidAttrIds
import com.legacybridge.core.patch.ApkResigner
import com.legacybridge.core.patch.ApkZipAligner
import com.legacybridge.core.patch.UnityJniBridgePatcher
import com.legacybridge.core.patch.XapkBundleExtractor
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Inspects any .apk, .xapk, or .apks archive without invoking external binaries (no aapt2/apktool).
 */
object ApkInspector {

    fun inspect(
        file: File,
        tempWorkDir: File = File(System.getProperty("java.io.tmpdir"), "legacybridge-inspect"),
        extraSplitApks: List<File> = emptyList(),
    ): ApkInspectionReport {
        require(file.exists() && file.isFile) { "Input file does not exist: ${file.absolutePath}" }

        val isBundle = XapkBundleExtractor.isBundleArchive(file) || extraSplitApks.isNotEmpty()
        val obbEntries = mutableListOf<String>()
        var splitCount = extraSplitApks.size
        var extractedTempDir: File? = null

        val targetApk: File = if (XapkBundleExtractor.isBundleArchive(file)) {
            val dir = File(tempWorkDir, "bundle_${System.nanoTime()}").apply { mkdirs() }
            extractedTempDir = dir
            val contents = XapkBundleExtractor.extract(file, dir)
            obbEntries += contents.obbFiles.map { it.name }
            splitCount += contents.splitApks.size
            contents.baseApk
        } else {
            file
        }

        try {
            val manifestMeta = readManifestMetadata(targetApk)
            val offsets = ApkZipAligner.readEntryDataOffsets(targetApk)

            val nativeAbis = linkedSetOf<String>()
            val elfReports = mutableListOf<ElfLibraryReport>()
            val soNames = mutableSetOf<String>()
            var hasLegacyUnityJniBridge = false

            ZipFile(targetApk).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (!hasLegacyUnityJniBridge && name.matches(Regex("^classes\\d*\\.dex$"))) {
                        val rawDex = zip.getInputStream(entry).use { it.readBytes() }
                        if (UnityJniBridgePatcher.inspectDexForLegacyJniBridge(rawDex)) {
                            hasLegacyUnityJniBridge = true
                        }
                    } else if (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true)) {
                        val parts = name.split('/')
                        if (parts.size >= 3) {
                            val abi = parts[1]
                            val libFileName = parts.last().lowercase()
                            nativeAbis += abi
                            soNames += libFileName
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            val offsetPair = offsets[name]
                            val isStored = entry.method == ZipEntry.STORED
                            val dataOffset = offsetPair?.second ?: -1L
                            elfReports += ElfAlignmentAnalyzer.analyze(
                                entryPath = name,
                                abi = abi,
                                bytes = bytes,
                                zipDataOffset = dataOffset,
                                isStoredUncompressed = isStored,
                            )
                        }
                    }
                }
            }

            // Also scan split APKs (either inside XAPK/APKS bundles or installed Play Store splitSourceDirs)
            val allSplitsToScan = buildList {
                if (extractedTempDir != null) {
                    File(extractedTempDir, "apks").listFiles()
                        ?.filter { it != targetApk && it.name.endsWith(".apk", ignoreCase = true) }
                        ?.let { addAll(it) }
                }
                addAll(extraSplitApks.filter { it.exists() && it.isFile })
            }
            for (split in allSplitsToScan) {
                runCatching {
                    ZipFile(split).use { zip ->
                        val e = zip.entries()
                        while (e.hasMoreElements()) {
                            val entry = e.nextElement()
                            if (!entry.isDirectory && entry.name.startsWith("lib/") && entry.name.endsWith(".so")) {
                                val parts = entry.name.split('/')
                                if (parts.size >= 3) {
                                    nativeAbis += parts[1]
                                    soNames += parts.last().lowercase()
                                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                                    elfReports += ElfAlignmentAnalyzer.analyze(
                                        entryPath = "${split.name}!/${entry.name}",
                                        abi = parts[1],
                                        bytes = bytes,
                                        isStoredUncompressed = entry.method == ZipEntry.STORED,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val engine = detectGameEngine(soNames, nativeAbis)
            val sigInfo = ApkResigner.verifyApk(targetApk)

            return ApkInspectionReport(
                sourceFileName = file.name,
                sourceSizeBytes = file.length(),
                isXapkOrBundle = isBundle,
                packageName = manifestMeta.packageName,
                appLabel = manifestMeta.appLabel.ifBlank { file.nameWithoutExtension },
                versionName = manifestMeta.versionName,
                versionCode = manifestMeta.versionCode,
                minSdkVersion = manifestMeta.minSdkVersion,
                targetSdkVersion = manifestMeta.targetSdkVersion,
                nativeAbis = nativeAbis,
                gameEngine = engine,
                elfReports = elfReports,
                signatureInfo = sigInfo,
                extractNativeLibs = manifestMeta.extractNativeLibs,
                hasApacheHttpLegacy = manifestMeta.hasApacheHttpLegacy,
                hasPageSizeCompat = manifestMeta.hasPageSizeCompat,
                hasRequestLegacyExternalStorage = manifestMeta.hasRequestLegacyExternalStorage,
                hasUsesCleartextTraffic = manifestMeta.hasUsesCleartextTraffic,
                maxAspectRatio = manifestMeta.maxAspectRatio,
                obbEntries = obbEntries,
                splitApkCount = splitCount,
                hasLegacyUnityJniBridge = hasLegacyUnityJniBridge,
            )
        } finally {
            extractedTempDir?.deleteRecursively()
        }
    }

    private data class ManifestMeta(
        val packageName: String,
        val appLabel: String,
        val versionName: String,
        val versionCode: Long,
        val minSdkVersion: Int,
        val targetSdkVersion: Int,
        val extractNativeLibs: Boolean?,
        val hasApacheHttpLegacy: Boolean,
        val hasPageSizeCompat: Boolean,
        val hasRequestLegacyExternalStorage: Boolean,
        val hasUsesCleartextTraffic: Boolean,
        val maxAspectRatio: Float?,
    )

    private fun readManifestMetadata(apkFile: File): ManifestMeta {
        ApkModule.loadApkFile(apkFile).use { apk ->
            val manifest: AndroidManifestBlock = apk.androidManifest
                ?: throw IllegalStateException("AndroidManifest.xml not found in ${apkFile.name}")
            val pkg = manifest.packageName ?: "unknown.package"
            val versionName = manifest.versionName ?: "1.0"
            val versionCode = manifest.versionCode?.toLong() ?: 1L
            val minSdk = manifest.minSdkVersion ?: 1
            val targetSdk = manifest.targetSdkVersion ?: minSdk

            val appElem: ResXmlElement? = manifest.applicationElement
            val label = resolveLabel(apk, appElem, pkg)

            val extractNativeLibs = appElem?.searchAttributeByResourceId(AndroidAttrIds.EXTRACT_NATIVE_LIBS)?.valueAsBoolean
            val usesCleartext = appElem?.searchAttributeByResourceId(AndroidAttrIds.USES_CLEARTEXT_TRAFFIC)?.valueAsBoolean ?: false
            val requestLegacyStorage = appElem?.searchAttributeByResourceId(AndroidAttrIds.REQUEST_LEGACY_EXTERNAL_STORAGE)?.valueAsBoolean ?: false

            val pageSizeAttr = appElem?.searchAttributeByResourceId(AndroidAttrIds.PAGE_SIZE_COMPAT)
            val hasPageSizeCompat = pageSizeAttr != null && (
                pageSizeAttr.data == AndroidAttrIds.PAGE_SIZE_COMPAT_ENABLED ||
                    (pageSizeAttr.valueType == ValueType.BOOLEAN && pageSizeAttr.valueAsBoolean)
                )

            val maxAspectAttr = appElem?.searchAttributeByResourceId(AndroidAttrIds.MAX_ASPECT_RATIO)
            val maxAspectRatio = if (maxAspectAttr != null && maxAspectAttr.valueType == ValueType.FLOAT) {
                Float.fromBits(maxAspectAttr.data)
            } else {
                null
            }

            var hasApacheHttp = false
            if (appElem != null) {
                val libs = appElem.getElements("uses-library")
                while (libs.hasNext()) {
                    val libElem = libs.next()
                    val nameAttr = libElem.searchAttributeByResourceId(AndroidAttrIds.NAME)
                    if (nameAttr?.valueAsString == AndroidAttrIds.APACHE_HTTP_LEGACY_LIB) {
                        hasApacheHttp = true
                        break
                    }
                }
            }

            return ManifestMeta(
                packageName = pkg,
                appLabel = label,
                versionName = versionName,
                versionCode = versionCode,
                minSdkVersion = minSdk,
                targetSdkVersion = targetSdk,
                extractNativeLibs = extractNativeLibs,
                hasApacheHttpLegacy = hasApacheHttp,
                hasPageSizeCompat = hasPageSizeCompat,
                hasRequestLegacyExternalStorage = requestLegacyStorage,
                hasUsesCleartextTraffic = usesCleartext,
                maxAspectRatio = maxAspectRatio,
            )
        }
    }

    private fun resolveLabel(apk: ApkModule, appElem: ResXmlElement?, fallbackPkg: String): String {
        val labelAttr = appElem?.searchAttributeByName("label") ?: return fallbackPkg
        return when (labelAttr.valueType) {
            ValueType.STRING -> labelAttr.valueAsString ?: fallbackPkg
            ValueType.REFERENCE -> runCatching {
                val table = apk.tableBlock ?: return@runCatching fallbackPkg
                val entry = table.getResource(labelAttr.data)?.get()?.resValue
                entry?.valueAsString ?: fallbackPkg
            }.getOrDefault(fallbackPkg)
            else -> fallbackPkg
        }
    }

    internal fun detectGameEngine(soNames: Set<String>, nativeAbis: Set<String>): GameEngine {
        return when {
            soNames.any { it.contains("libunity") || it.contains("libil2cpp") || it.contains("libmono") && !it.contains("monodroid") } ->
                GameEngine.UNITY
            soNames.any { it.contains("libue4") || it.contains("libunreal") } ->
                GameEngine.UNREAL
            soNames.any { it.contains("libcocos") || it.contains("libgame") && soNames.any { s -> s.contains("cocos") } } ->
                GameEngine.COCOS2DX
            soNames.any { it.contains("libgodot") } ->
                GameEngine.GODOT
            soNames.any { it.contains("libgdx") } ->
                GameEngine.LIBGDX
            soNames.any { it.contains("gameloft") || it.contains("libgl") && it.contains("loft") } ->
                GameEngine.GAMELOFT
            soNames.any { it.contains("libmonodroid") } ->
                GameEngine.MONODROID
            nativeAbis.isNotEmpty() -> GameEngine.NATIVE_NDK
            else -> GameEngine.JAVA_ANDROID
        }
    }
}

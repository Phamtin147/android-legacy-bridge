package com.legacybridge.core.patch

import com.legacybridge.core.elf.ElfAlignmentAnalyzer
import com.legacybridge.core.model.ElfAlignmentStatus
import com.legacybridge.core.model.PatchOptions
import com.legacybridge.core.model.PatchResult
import com.legacybridge.core.model.PatchStep
import java.io.File
import java.util.zip.ZipFile

/**
 * Full end-to-end on-device APK/XAPK compatibility patching pipeline:
 * 1. Extract .xapk/.apks bundle (if applicable)
 * 2. Patch binary AndroidManifest.xml via ARSCLib
 * 3. Safely upgrade 16KB-congruent ELF PT_LOAD p_align headers (never corrupting overlapping segments)
 * 4. Align APK ZIP entries (16KB for uncompressed .so, 4B for other STORED entries) & strip old META-INF
 * 5. Sign APK with Scheme v1 + v2 + v3 via Google apksig
 * 6. Verify output APK signature via apksig ApkVerifier
 */
object ApkPatchPipeline {

    fun execute(
        inputFile: File,
        outputDir: File,
        keystoreFile: File,
        options: PatchOptions,
        extraSplitApks: List<File> = emptyList(),
        outputBaseName: String? = null,
        onProgress: (PatchStep, String) -> Unit = { _, _ -> },
    ): PatchResult {
        outputDir.mkdirs()
        val workDir = File(outputDir, ".work_${System.nanoTime()}").apply { mkdirs() }

        try {
            val isBundle = XapkBundleExtractor.isBundleArchive(inputFile)
            val baseInputApk: File
            val splitApks = mutableListOf<File>()
            val obbFiles = mutableListOf<File>()

            if (isBundle) {
                onProgress(PatchStep.EXTRACTING_BUNDLE, "Extracting ${inputFile.name}")
                val bundleDir = File(outputDir, "${inputFile.nameWithoutExtension}_bundle").apply { mkdirs() }
                val extracted = XapkBundleExtractor.extract(inputFile, bundleDir)
                baseInputApk = extracted.baseApk
                obbFiles += extracted.obbFiles
                splitApks += extracted.splitApks
            } else {
                baseInputApk = inputFile
                splitApks += extraSplitApks.filter { it.exists() && it.isFile }
            }

            onProgress(PatchStep.PATCHING_MANIFEST, "Patching binary AndroidManifest.xml")
            val manifestPatchedApk = File(workDir, "01_manifest_patched.apk")
            val manifestSummary = ManifestPatcher.patchManifest(
                inputApk = baseInputApk,
                outputApk = manifestPatchedApk,
                options = options,
            )

            val appliedPatches = manifestSummary.appliedChanges.toMutableList()
            val entryOverrides = linkedMapOf<String, ByteArray>()
            var patchedElfCount = 0
            var compatOnlyElfCount = 0
            var spoofedDexSites = 0
            var patchedUnityProxyClasses = 0

            if (options.spoofAndroidVersionInDex || options.patchUnityJniBridgeDefaultMethods) {
                var maxDexIndex = 1
                var overflowHelperDex: ByteArray? = null
                val dexRegex = Regex("^classes(\\d*)\\.dex$")

                if (options.spoofAndroidVersionInDex) {
                    onProgress(
                        PatchStep.SPOOFING_DEX_ANDROID_VERSION,
                        "Spoofing Build.VERSION.SDK_INT -> API ${options.spoofSdkInt} (Android ${options.spoofReleaseString})",
                    )
                }
                if (options.patchUnityJniBridgeDefaultMethods) {
                    onProgress(
                        PatchStep.PATCHING_UNITY_JNIBRIDGE,
                        "Patching Unity JNIBridge default interface methods (Android 17+)",
                    )
                }

                ZipFile(manifestPatchedApk).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val match = dexRegex.matchEntire(entry.name) ?: continue
                        val idx = match.groupValues[1].toIntOrNull() ?: 1
                        if (idx > maxDexIndex) maxDexIndex = idx

                        var currentDex = entryOverrides[entry.name] ?: zip.getInputStream(entry).use { it.readBytes() }
                        var dexModified = false

                        if (options.spoofAndroidVersionInDex) {
                            val outcome = DexSdkSpoofer.spoofDexBytes(
                                dexBytes = currentDex,
                                spoofSdkInt = options.spoofSdkInt,
                                spoofRelease = options.spoofReleaseString,
                            )
                            if (outcome.modifiedBytes != null && outcome.totalReplacements > 0) {
                                currentDex = outcome.modifiedBytes
                                spoofedDexSites += outcome.totalReplacements
                                dexModified = true
                            }
                        }

                        if (options.patchUnityJniBridgeDefaultMethods) {
                            val jniOutcome = UnityJniBridgePatcher.patchDexBytes(currentDex)
                            if (jniOutcome.modifiedBytes != null && jniOutcome.patchedProxyClasses > 0) {
                                currentDex = jniOutcome.modifiedBytes
                                patchedUnityProxyClasses += jniOutcome.patchedProxyClasses
                                if (jniOutcome.overflowHelperDexBytes != null) {
                                    overflowHelperDex = jniOutcome.overflowHelperDexBytes
                                }
                                dexModified = true
                            }
                        }

                        if (dexModified) {
                            entryOverrides[entry.name] = currentDex
                        }
                    }
                }

                if (overflowHelperDex != null) {
                    entryOverrides["classes${maxDexIndex + 1}.dex"] = overflowHelperDex!!
                }

                if (options.spoofAndroidVersionInDex) {
                    if (spoofedDexSites > 0) {
                        appliedPatches += "DEX spoofed $spoofedDexSites Build.VERSION site(s) -> Android ${options.spoofReleaseString} (API ${options.spoofSdkInt})"
                    } else {
                        appliedPatches += "DEX version check scan complete (0 direct Java Build.VERSION sites)"
                    }
                }
                if (options.patchUnityJniBridgeDefaultMethods && patchedUnityProxyClasses > 0) {
                    appliedPatches += "Patched $patchedUnityProxyClasses Unity JNIBridge proxy class(es) for Android 17 default methods"
                }
            }

            if (options.patchSafeElf16KbHeaders) {
                onProgress(PatchStep.PATCHING_ELF_HEADERS, "Analyzing native ELF PT_LOAD alignment")
                ZipFile(manifestPatchedApk).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        if (entry.name.startsWith("lib/") && entry.name.endsWith(".so", ignoreCase = true)) {
                            val abi = entry.name.split('/').getOrNull(1).orEmpty()
                            val raw = zip.getInputStream(entry).use { it.readBytes() }
                            val report = ElfAlignmentAnalyzer.analyze(entry.name, abi, raw)
                            when (report.status) {
                                ElfAlignmentStatus.PATCHABLE_HEADER_ONLY -> {
                                    val patched = ElfAlignmentAnalyzer.patchHeaderTo16KbIfSafe(raw, entry.name, abi)
                                    if (patched != null) {
                                        entryOverrides[entry.name] = patched
                                        patchedElfCount++
                                    }
                                }
                                ElfAlignmentStatus.REQUIRES_COMPAT_MODE -> compatOnlyElfCount++
                                else -> Unit
                            }
                        }
                    }
                }
                if (patchedElfCount > 0) {
                    appliedPatches += "Upgraded $patchedElfCount ELF PT_LOAD header(s) to 16KB (0x4000)"
                }
                if (compatOnlyElfCount > 0) {
                    appliedPatches += "Preserved $compatOnlyElfCount legacy .so via pageSizeCompat + extractNativeLibs"
                }
            }

            onProgress(PatchStep.ALIGNING_ZIP_16KB, "Aligning ZIP boundaries (16KB for .so)")
            val alignedApk = File(workDir, "02_aligned.apk")
            ApkZipAligner.alignApk(
                inputApk = manifestPatchedApk,
                outputApk = alignedApk,
                alignSoTo16Kb = options.alignZip16Kb,
                stripOldSignatures = options.resignV1V2V3,
                overrideEntries = entryOverrides,
            )
            if (options.alignZip16Kb) {
                appliedPatches += "ZIP aligned (.so at 16KB boundary)"
            }

            val safeBase = (outputBaseName ?: inputFile.nameWithoutExtension)
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .ifBlank { "patched_game" }
            val finalName = "${safeBase}_patched.apk"
            val finalApk = File(outputDir, finalName)
            val signedSplitsOutDir = File(outputDir, "${safeBase}_splits").apply {
                if (splitApks.isNotEmpty()) mkdirs()
            }

            val signedSplits = mutableListOf<File>()
            if (options.resignV1V2V3) {
                onProgress(PatchStep.SIGNING_APKSIG, "Signing APK with Scheme v1 + v2 + v3")
                val sigInfo = ApkResigner.signApk(
                    inputApk = alignedApk,
                    outputApk = finalApk,
                    keystoreFile = keystoreFile,
                    minSdkVersion = manifestSummary.effectiveMinSdk,
                )

                // Re-sign all companion Split APKs (e.g. Play Store split_config.arm64_v8a.apk)
                // with the exact same local RSA-2048 signing key and 16KB .so alignment!
                for (split in splitApks) {
                    val splitElfOverrides = linkedMapOf<String, ByteArray>()
                    if (options.patchSafeElf16KbHeaders) {
                        ZipFile(split).use { sz ->
                            val se = sz.entries()
                            while (se.hasMoreElements()) {
                                val entry = se.nextElement()
                                if (!entry.isDirectory && entry.name.startsWith("lib/") && entry.name.endsWith(".so")) {
                                    val abi = entry.name.split('/').getOrNull(1).orEmpty()
                                    val raw = sz.getInputStream(entry).use { it.readBytes() }
                                    val patched = ElfAlignmentAnalyzer.patchHeaderTo16KbIfSafe(raw, entry.name, abi)
                                    if (patched != null) {
                                        splitElfOverrides[entry.name] = patched
                                        patchedElfCount++
                                    }
                                }
                            }
                        }
                    }
                    val splitAligned = File(workDir, "aligned_${split.name}")
                    val splitSigned = File(signedSplitsOutDir, "signed_${split.name}")
                    ApkZipAligner.alignApk(
                        inputApk = split,
                        outputApk = splitAligned,
                        alignSoTo16Kb = options.alignZip16Kb,
                        stripOldSignatures = true,
                        overrideEntries = splitElfOverrides,
                    )
                    ApkResigner.signApk(splitAligned, splitSigned, keystoreFile, manifestSummary.effectiveMinSdk)
                    signedSplits += splitSigned
                }
                if (signedSplits.isNotEmpty()) {
                    appliedPatches += "Co-signed ${signedSplits.size} companion Split APK(s) for multi-APK install"
                }

                onProgress(PatchStep.VERIFYING_SIGNATURE, "Verifying output APK signature")
                val schemes = buildList {
                    if (sigInfo.v1) add("v1")
                    if (sigInfo.v2) add("v2")
                    if (sigInfo.v3) add("v3")
                }.joinToString("+").ifEmpty { "unverified" }
                appliedPatches += "Re-signed APK ($schemes)"

                onProgress(PatchStep.COMPLETED, "Patch complete")
                return PatchResult(
                    outputApk = finalApk,
                    extractedObbFiles = obbFiles,
                    splitApks = signedSplits,
                    appliedPatches = appliedPatches,
                    patchedElfCount = patchedElfCount,
                    compatOnlyElfCount = compatOnlyElfCount,
                    spoofedDexSites = spoofedDexSites,
                    patchedUnityProxyClasses = patchedUnityProxyClasses,
                    signatureVerified = sigInfo.verified,
                    verifiedSchemes = schemes,
                )
            } else {
                alignedApk.copyTo(finalApk, overwrite = true)
                onProgress(PatchStep.COMPLETED, "Patch complete (unsigned)")
                return PatchResult(
                    outputApk = finalApk,
                    extractedObbFiles = obbFiles,
                    splitApks = splitApks,
                    appliedPatches = appliedPatches,
                    patchedElfCount = patchedElfCount,
                    compatOnlyElfCount = compatOnlyElfCount,
                    spoofedDexSites = spoofedDexSites,
                    patchedUnityProxyClasses = patchedUnityProxyClasses,
                    signatureVerified = false,
                    verifiedSchemes = "unsigned",
                )
            }
        } finally {
            workDir.deleteRecursively()
        }
    }
}

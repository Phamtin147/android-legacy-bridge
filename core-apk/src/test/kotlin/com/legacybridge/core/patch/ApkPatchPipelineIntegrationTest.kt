package com.legacybridge.core.patch

import com.legacybridge.core.elf.ElfAlignmentAnalyzerTest
import com.legacybridge.core.elf.ElfAlignmentAnalyzerTest.Companion.TestSegment
import com.legacybridge.core.inspect.ApkInspector
import com.legacybridge.core.model.ElfAlignmentStatus
import com.legacybridge.core.model.GameEngine
import com.legacybridge.core.model.PatchOptions
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkPatchPipelineIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `end-to-end binary APK patch upgrades manifest, safe ELF headers, 16KB ZIP alignment, and verifies v1 v2 v3 signature`() {
        val rawApk = tempFolder.newFile("classic_game_2015.apk")
        buildMinimalLegacyApk(
            outFile = rawApk,
            packageName = "com.classic.retrogame",
            minSdk = 14,
            targetSdk = 19,
        )

        val beforeReport = ApkInspector.inspect(rawApk, tempFolder.newFolder("inspect1"))
        assertEquals("com.classic.retrogame", beforeReport.packageName)
        assertEquals(19, beforeReport.targetSdkVersion)
        assertEquals(GameEngine.UNITY, beforeReport.gameEngine)
        assertEquals(false, beforeReport.hasApacheHttpLegacy)
        assertEquals(false, beforeReport.hasPageSizeCompat)
        assertEquals(false, beforeReport.signatureInfo.verified)

        val outDir = tempFolder.newFolder("out")
        val keystore = File(tempFolder.newFolder("ks"), "local.p12")

        val options = PatchOptions(
            bumpTargetSdk = true,
            targetSdkValue = 24,
            injectApacheHttpLegacy = true,
            forceExtractNativeLibs = true,
            enableAndroid16PageSizeCompat = true,
            patchSafeElf16KbHeaders = true,
            alignZip16Kb = true,
            enableLegacyStorageFlags = true,
            enableCleartextTraffic = true,
            fixAspectRatioAndResizeable = true,
            resignV1V2V3 = true,
        )

        val result = ApkPatchPipeline.execute(
            inputFile = rawApk,
            outputDir = outDir,
            keystoreFile = keystore,
            options = options,
        )

        assertTrue("Output APK must be cryptographically verified", result.signatureVerified)
        assertEquals(1, result.patchedElfCount)
        assertEquals(1, result.compatOnlyElfCount)
        assertTrue(result.verifiedSchemes.contains("v2"))
        assertTrue(result.verifiedSchemes.contains("v3"))

        // Re-inspect patched APK to verify every single binary mutation survived signing
        val afterReport = ApkInspector.inspect(result.outputApk, tempFolder.newFolder("inspect2"))
        assertEquals(24, afterReport.targetSdkVersion)
        assertEquals(true, afterReport.extractNativeLibs)
        assertEquals(true, afterReport.hasApacheHttpLegacy)
        assertEquals(true, afterReport.hasPageSizeCompat)
        assertEquals(true, afterReport.hasUsesCleartextTraffic)
        assertEquals(true, afterReport.hasRequestLegacyExternalStorage)
        assertEquals(2.4f, afterReport.maxAspectRatio ?: 0f, 0.01f)
        assertTrue(afterReport.signatureInfo.verified)
        assertTrue(afterReport.signatureInfo.v2)
        assertTrue(afterReport.signatureInfo.v3)

        val unityElf = afterReport.elfReports.first { it.entryPath.endsWith("libunity.so") }
        assertEquals(ElfAlignmentStatus.ALIGNED_16KB, unityElf.status)
        assertTrue("Stored .so entry must be 16KB aligned in ZIP", unityElf.zipOffsetAligned16Kb)

        val overlapElf = afterReport.elfReports.first { it.entryPath.endsWith("liboverlap.so") }
        assertEquals(ElfAlignmentStatus.REQUIRES_COMPAT_MODE, overlapElf.status)
        assertTrue("Stored .so entry must still be 16KB aligned in ZIP", overlapElf.zipOffsetAligned16Kb)
    }

    @Test
    fun `extracts and patches xapk archive with obb expansion file`() {
        val innerApk = tempFolder.newFile("inner.apk")
        buildMinimalLegacyApk(innerApk, "com.classic.xapkgame", 16, 21)

        val xapkFile = tempFolder.newFile("classic_bundle.xapk")
        ZipOutputStream(FileOutputStream(xapkFile)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"package_name":"com.classic.xapkgame","name":"Classic XAPK"}""".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("com.classic.xapkgame.apk"))
            zos.write(innerApk.readBytes())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("Android/obb/com.classic.xapkgame/main.100.com.classic.xapkgame.obb"))
            zos.write("OBB_PAYLOAD_TEST".toByteArray())
            zos.closeEntry()
        }

        val inspect = ApkInspector.inspect(xapkFile, tempFolder.newFolder("xapk_inspect"))
        assertTrue(inspect.isXapkOrBundle)
        assertEquals(1, inspect.obbEntries.size)
        assertEquals("main.100.com.classic.xapkgame.obb", inspect.obbEntries.first())

        val result = ApkPatchPipeline.execute(
            inputFile = xapkFile,
            outputDir = tempFolder.newFolder("xapk_out"),
            keystoreFile = File(tempFolder.newFolder("xapk_ks"), "local.p12"),
            options = PatchOptions(bumpTargetSdk = true, targetSdkValue = 24),
        )
        assertTrue(result.signatureVerified)
        assertEquals(1, result.extractedObbFiles.size)
        assertTrue(result.extractedObbFiles.first().exists())
    }

    private fun buildMinimalLegacyApk(
        outFile: File,
        packageName: String,
        minSdk: Int,
        targetSdk: Int,
    ) {
        val manifest = AndroidManifestBlock()
        manifest.packageName = packageName
        manifest.versionCode = 100
        manifest.versionName = "1.0.5"
        manifest.minSdkVersion = minSdk
        manifest.targetSdkVersion = targetSdk
        manifest.orCreateApplicationElement
        manifest.refresh()

        val manifestBytes = manifest.bytes

        val safeElf = ElfAlignmentAnalyzerTest.buildTestElf64(
            listOf(
                TestSegment(0x0000L, 0x0000L, 0x2000L, flags = 5, align = 0x1000L),
                TestSegment(0x4000L, 0x4000L, 0x1000L, flags = 6, align = 0x1000L),
            ),
        )
        val overlapElf = ElfAlignmentAnalyzerTest.buildTestElf64(
            listOf(
                TestSegment(0x0000L, 0x0000L, 0x1800L, flags = 5, align = 0x1000L),
                TestSegment(0x2000L, 0x2000L, 0x1000L, flags = 6, align = 0x1000L),
            ),
        )

        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(manifestBytes)
            zos.closeEntry()

            // Minimal placeholder classes.dex (non-empty for apksig)
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("dex\n035\u0000".toByteArray() + ByteArray(64))
            zos.closeEntry()

            writeStored(zos, "lib/arm64-v8a/libunity.so", safeElf)
            writeStored(zos, "lib/arm64-v8a/liboverlap.so", overlapElf)
        }
    }

    private fun writeStored(zos: ZipOutputStream, name: String, data: ByteArray) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            crc = CRC32().apply { update(data) }.value
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }
}

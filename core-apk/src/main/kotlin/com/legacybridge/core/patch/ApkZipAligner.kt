package com.legacybridge.core.patch

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin APK ZIP aligner equivalent to `zipalign -P 16 -f 4`.
 *
 * - Strips stale META-INF signature artifacts (*.SF, *.RSA, *.DSA, *.EC, MANIFEST.MF)
 *   so apksig writes clean v1/v2/v3 signatures.
 * - Aligns every STORED (uncompressed) native .so entry to a 16384-byte (16KB) file boundary
 *   for Android 15/16 16KB page-size compatibility, and other STORED entries to 4 bytes.
 * - Computes exact local-header byte offsets using a CountingOutputStream so padding bytes
 *   inside the ZIP extra field land the payload on the exact required boundary.
 */
object ApkZipAligner {
    const val ALIGN_16KB = 16384
    const val ALIGN_4B = 4

    private val SIGNATURE_META_REGEX = Regex(
        "^META-INF/(MANIFEST\\.MF|.*\\.(SF|RSA|DSA|EC|SIG))$",
        RegexOption.IGNORE_CASE,
    )

    fun alignApk(
        inputApk: File,
        outputApk: File,
        alignSoTo16Kb: Boolean = true,
        stripOldSignatures: Boolean = true,
        overrideEntries: Map<String, ByteArray> = emptyMap(),
    ) {
        outputApk.parentFile?.mkdirs()
        val countingOut = CountingOutputStream(BufferedOutputStream(FileOutputStream(outputApk), 64 * 1024))
        val zos = ZipOutputStream(countingOut)
        zos.setLevel(6)

        ZipFile(inputApk).use { zip ->
            val entries = zip.entries()
            val writtenNames = mutableSetOf<String>()

            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (stripOldSignatures && SIGNATURE_META_REGEX.matches(name)) {
                    continue
                }
                if (!writtenNames.add(name)) continue

                val overrideBytes = overrideEntries[name]
                val data = overrideBytes ?: if (entry.isDirectory) {
                    ByteArray(0)
                } else {
                    zip.getInputStream(entry).use { it.readBytes() }
                }

                val keepStored = !entry.isDirectory && (
                    entry.method == ZipEntry.STORED ||
                        name.endsWith(".arsc", ignoreCase = true)
                    )

                writeAlignedEntry(
                    zos = zos,
                    countingOut = countingOut,
                    name = name,
                    data = data,
                    isDirectory = entry.isDirectory,
                    stored = keepStored,
                    alignment = when {
                        !keepStored -> 1
                        alignSoTo16Kb && name.endsWith(".so", ignoreCase = true) -> ALIGN_16KB
                        else -> ALIGN_4B
                    },
                )
            }

            // Write any brand-new override entries not present in the original APK
            for ((name, data) in overrideEntries) {
                if (writtenNames.add(name)) {
                    writeAlignedEntry(
                        zos = zos,
                        countingOut = countingOut,
                        name = name,
                        data = data,
                        isDirectory = false,
                        stored = false,
                        alignment = 1,
                    )
                }
            }
        }

        zos.finish()
        zos.close()
    }

    /**
     * Reads the exact payload start offset inside the APK for every entry by scanning
     * Local File Headers (0x04034b50). Used for inspection and unit verification.
     */
    fun readEntryDataOffsets(apkFile: File): Map<String, Pair<Int, Long>> {
        val result = LinkedHashMap<String, Pair<Int, Long>>()
        apkFile.inputStream().buffered().use { raw ->
            val all = raw.readBytes()
            // Walk via ZipFile names + Local File Header offsets from Central Directory
            val eocdOffset = findEocdOffset(all) ?: return result
            val cdSize = readUInt32LE(all, eocdOffset + 12)
            val cdOffset = readUInt32LE(all, eocdOffset + 16)
            var pos = cdOffset.toInt()
            val cdEnd = (cdOffset + cdSize).toInt().coerceAtMost(all.size)

            while (pos + 46 <= cdEnd && readUInt32LE(all, pos) == 0x02014b50L) {
                val method = readUInt16LE(all, pos + 10)
                val nameLen = readUInt16LE(all, pos + 28)
                val extraLen = readUInt16LE(all, pos + 30)
                val commentLen = readUInt16LE(all, pos + 32)
                val localHeaderOff = readUInt32LE(all, pos + 42).toInt()
                val name = String(all, pos + 46, nameLen, Charsets.UTF_8)

                if (localHeaderOff + 30 <= all.size && readUInt32LE(all, localHeaderOff) == 0x04034b50L) {
                    val lfhNameLen = readUInt16LE(all, localHeaderOff + 26)
                    val lfhExtraLen = readUInt16LE(all, localHeaderOff + 28)
                    val dataOffset = localHeaderOff.toLong() + 30L + lfhNameLen + lfhExtraLen
                    result[name] = method to dataOffset
                }
                pos += 46 + nameLen + extraLen + commentLen
            }
        }
        return result
    }

    private fun writeAlignedEntry(
        zos: ZipOutputStream,
        countingOut: CountingOutputStream,
        name: String,
        data: ByteArray,
        isDirectory: Boolean,
        stored: Boolean,
        alignment: Int,
    ) {
        zos.flush()
        val outEntry = ZipEntry(name)
        outEntry.time = 0L // deterministic timestamp

        if (isDirectory) {
            outEntry.method = ZipEntry.STORED
            outEntry.size = 0
            outEntry.compressedSize = 0
            outEntry.crc = 0
            zos.putNextEntry(outEntry)
            zos.closeEntry()
            return
        }

        if (stored) {
            val crc = CRC32().apply { update(data) }.value
            outEntry.method = ZipEntry.STORED
            outEntry.size = data.size.toLong()
            outEntry.compressedSize = data.size.toLong()
            outEntry.crc = crc

            if (alignment > 1) {
                val nameByteLen = name.toByteArray(Charsets.UTF_8).size
                val headerEndWithoutExtra = countingOut.bytesWritten + 30L + nameByteLen
                val rem = (headerEndWithoutExtra % alignment).toInt()
                val padding = if (rem == 0) 0 else (alignment - rem)
                if (padding > 0) {
                    // Use valid zero-filled ZIP extra field padding (compatible with zipalign & apksig)
                    outEntry.extra = ByteArray(padding)
                }
            }
        } else {
            outEntry.method = ZipEntry.DEFLATED
        }

        zos.putNextEntry(outEntry)
        if (data.isNotEmpty()) {
            zos.write(data)
        }
        zos.closeEntry()
        zos.flush()
    }

    private fun findEocdOffset(data: ByteArray): Int? {
        val minOffset = (data.size - 65557).coerceAtLeast(0)
        for (i in (data.size - 22) downTo minOffset) {
            if (data[i] == 0x50.toByte() &&
                data[i + 1] == 0x4b.toByte() &&
                data[i + 2] == 0x05.toByte() &&
                data[i + 3] == 0x06.toByte()
            ) {
                return i
            }
        }
        return null
    }

    private fun readUInt16LE(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun readUInt32LE(b: ByteArray, off: Int): Long {
        return (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)
    }

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten += 1
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }
    }
}

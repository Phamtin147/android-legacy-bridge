package com.legacybridge.core.elf

import com.legacybridge.core.model.ElfAlignmentStatus
import com.legacybridge.core.model.ElfLibraryReport
import com.legacybridge.core.model.ElfSegmentInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin ELF32/ELF64 analyzer and safe 16KB PT_LOAD alignment patcher.
 *
 * Unlike naive tools that blindly overwrite p_align to 0x4000 (which breaks Android's
 * dynamic linker when two PT_LOAD segments with conflicting RX/RW flags overlap the
 * same 16KB virtual page or when p_offset % 16KB != p_vaddr % 16KB), this analyzer
 * mathematically verifies safety before classifying a library as PATCHABLE_HEADER_ONLY.
 */
object ElfAlignmentAnalyzer {
    private const val PAGE_SIZE_16KB = 0x4000L
    private const val PT_LOAD = 1

    private const val ELFCLASS32 = 1
    private const val ELFCLASS64 = 2
    private const val ELFDATA2LSB = 1
    private const val ELFDATA2MSB = 2

    fun analyze(
        entryPath: String,
        abi: String,
        bytes: ByteArray,
        zipDataOffset: Long = -1L,
        isStoredUncompressed: Boolean = false,
    ): ElfLibraryReport {
        val zipAligned = !isStoredUncompressed || (zipDataOffset >= 0 && zipDataOffset % PAGE_SIZE_16KB == 0L)
        if (bytes.size < 52 ||
            bytes[0] != 0x7f.toByte() ||
            bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() ||
            bytes[3] != 'F'.code.toByte()
        ) {
            return ElfLibraryReport(
                entryPath = entryPath,
                abi = abi,
                is64Bit = abi.contains("64"),
                minLoadAlign = 0L,
                status = ElfAlignmentStatus.INVALID_OR_UNREADABLE,
                zipOffsetAligned16Kb = zipAligned,
                isStoredUncompressed = isStoredUncompressed,
            )
        }

        val elfClass = bytes[4].toInt() and 0xFF
        val elfData = bytes[5].toInt() and 0xFF
        val order = when (elfData) {
            ELFDATA2LSB -> ByteOrder.LITTLE_ENDIAN
            ELFDATA2MSB -> ByteOrder.BIG_ENDIAN
            else -> return invalidReport(entryPath, abi, zipAligned, isStoredUncompressed)
        }

        val buf = ByteBuffer.wrap(bytes).order(order)
        val is64Bit: Boolean
        val phOff: Long
        val phEntSize: Int
        val phNum: Int

        when (elfClass) {
            ELFCLASS64 -> {
                if (bytes.size < 64) return invalidReport(entryPath, abi, zipAligned, isStoredUncompressed)
                is64Bit = true
                phOff = buf.getLong(32)
                phEntSize = buf.getShort(54).toInt() and 0xFFFF
                phNum = buf.getShort(56).toInt() and 0xFFFF
            }
            ELFCLASS32 -> {
                is64Bit = false
                phOff = buf.getInt(28).toLong() and 0xFFFFFFFFL
                phEntSize = buf.getShort(42).toInt() and 0xFFFF
                phNum = buf.getShort(44).toInt() and 0xFFFF
            }
            else -> return invalidReport(entryPath, abi, zipAligned, isStoredUncompressed)
        }

        if (phOff < 0 || phEntSize <= 0 || phNum <= 0) {
            return invalidReport(entryPath, abi, zipAligned, isStoredUncompressed)
        }

        val loadSegments = mutableListOf<ElfSegmentInfo>()
        for (i in 0 until phNum) {
            val base = phOff + i.toLong() * phEntSize
            if (base < 0 || base + phEntSize > bytes.size) break
            val b = base.toInt()
            val pType = buf.getInt(b)
            if (pType != PT_LOAD) continue

            if (is64Bit) {
                if (phEntSize < 56) break
                val pFlags = buf.getInt(b + 4)
                val pOffset = buf.getLong(b + 8)
                val pVaddr = buf.getLong(b + 16)
                val pFileSz = buf.getLong(b + 32)
                val pMemSz = buf.getLong(b + 40)
                val pAlign = buf.getLong(b + 48)
                loadSegments += ElfSegmentInfo(pOffset, pVaddr, pMemSz, pFileSz, pFlags, pAlign)
            } else {
                if (phEntSize < 32) break
                val pOffset = buf.getInt(b + 4).toLong() and 0xFFFFFFFFL
                val pVaddr = buf.getInt(b + 8).toLong() and 0xFFFFFFFFL
                val pFileSz = buf.getInt(b + 16).toLong() and 0xFFFFFFFFL
                val pMemSz = buf.getInt(b + 20).toLong() and 0xFFFFFFFFL
                val pFlags = buf.getInt(b + 24)
                val pAlign = buf.getInt(b + 28).toLong() and 0xFFFFFFFFL
                loadSegments += ElfSegmentInfo(pOffset, pVaddr, pMemSz, pFileSz, pFlags, pAlign)
            }
        }

        if (loadSegments.isEmpty()) {
            return invalidReport(entryPath, abi, zipAligned, isStoredUncompressed)
        }

        val minAlign = loadSegments.minOf { it.align }
        val allCongruent16Kb = loadSegments.all { (it.offset and 0x3FFFL) == (it.vaddr and 0x3FFFL) }
        val hasConflictingPageOverlap = hasConflicting16KbPageOverlap(loadSegments)

        val status = when {
            minAlign >= PAGE_SIZE_16KB && allCongruent16Kb && !hasConflictingPageOverlap ->
                ElfAlignmentStatus.ALIGNED_16KB
            allCongruent16Kb && !hasConflictingPageOverlap ->
                ElfAlignmentStatus.PATCHABLE_HEADER_ONLY
            else ->
                ElfAlignmentStatus.REQUIRES_COMPAT_MODE
        }

        return ElfLibraryReport(
            entryPath = entryPath,
            abi = abi,
            is64Bit = is64Bit,
            minLoadAlign = minAlign,
            status = status,
            zipOffsetAligned16Kb = zipAligned,
            isStoredUncompressed = isStoredUncompressed,
            segments = loadSegments,
        )
    }

    /**
     * Upgrades PT_LOAD p_align headers to 0x4000 ONLY if the ELF satisfies
     * mathematical 16KB congruence and zero conflicting virtual-page overlap.
     * Returns a newly patched ByteArray or null if patching would be unsafe or unnecessary.
     */
    fun patchHeaderTo16KbIfSafe(bytes: ByteArray, entryPath: String = "", abi: String = "arm64-v8a"): ByteArray? {
        val report = analyze(entryPath, abi, bytes)
        if (report.status != ElfAlignmentStatus.PATCHABLE_HEADER_ONLY) return null

        val copy = bytes.copyOf()
        val elfClass = copy[4].toInt() and 0xFF
        val elfData = copy[5].toInt() and 0xFF
        val order = if (elfData == ELFDATA2MSB) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val buf = ByteBuffer.wrap(copy).order(order)

        val is64Bit = elfClass == ELFCLASS64
        val phOff = if (is64Bit) buf.getLong(32) else (buf.getInt(28).toLong() and 0xFFFFFFFFL)
        val phEntSize = if (is64Bit) (buf.getShort(54).toInt() and 0xFFFF) else (buf.getShort(42).toInt() and 0xFFFF)
        val phNum = if (is64Bit) (buf.getShort(56).toInt() and 0xFFFF) else (buf.getShort(44).toInt() and 0xFFFF)

        var modified = false
        for (i in 0 until phNum) {
            val b = (phOff + i.toLong() * phEntSize).toInt()
            if (buf.getInt(b) != PT_LOAD) continue
            if (is64Bit) {
                val cur = buf.getLong(b + 48)
                if (cur < PAGE_SIZE_16KB) {
                    buf.putLong(b + 48, PAGE_SIZE_16KB)
                    modified = true
                }
            } else {
                val cur = buf.getInt(b + 28).toLong() and 0xFFFFFFFFL
                if (cur < PAGE_SIZE_16KB) {
                    buf.putInt(b + 28, PAGE_SIZE_16KB.toInt())
                    modified = true
                }
            }
        }
        return if (modified) copy else null
    }

    private fun hasConflicting16KbPageOverlap(segments: List<ElfSegmentInfo>): Boolean {
        val pageFlags = mutableMapOf<Long, Int>()
        for (seg in segments) {
            if (seg.memSize <= 0L) continue
            val startPage = seg.vaddr ushr 14
            val endPage = (seg.vaddr + seg.memSize - 1L) ushr 14
            val maxPagesToInspect = minOf(endPage, startPage + 4096L)
            for (p in startPage..maxPagesToInspect) {
                val existing = pageFlags[p]
                if (existing != null && existing != seg.flags) {
                    return true
                }
                pageFlags[p] = seg.flags
            }
            if (endPage > maxPagesToInspect) {
                val existing = pageFlags[endPage]
                if (existing != null && existing != seg.flags) return true
                pageFlags[endPage] = seg.flags
            }
        }
        return false
    }

    private fun invalidReport(
        entryPath: String,
        abi: String,
        zipAligned: Boolean,
        isStored: Boolean,
    ) = ElfLibraryReport(
        entryPath = entryPath,
        abi = abi,
        is64Bit = abi.contains("64"),
        minLoadAlign = 0L,
        status = ElfAlignmentStatus.INVALID_OR_UNREADABLE,
        zipOffsetAligned16Kb = zipAligned,
        isStoredUncompressed = isStored,
    )
}

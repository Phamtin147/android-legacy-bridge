package com.legacybridge.core.elf

import com.legacybridge.core.model.ElfAlignmentStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ElfAlignmentAnalyzerTest {

    @Test
    fun `detects already 16KB aligned ELF64`() {
        val elf = buildTestElf64(
            segments = listOf(
                TestSegment(offset = 0x0000L, vaddr = 0x0000L, memSize = 0x2000L, flags = 5, align = 0x4000L),
                TestSegment(offset = 0x4000L, vaddr = 0x4000L, memSize = 0x1000L, flags = 6, align = 0x4000L),
            ),
        )
        val report = ElfAlignmentAnalyzer.analyze("lib/arm64-v8a/libok.so", "arm64-v8a", elf)
        assertEquals(ElfAlignmentStatus.ALIGNED_16KB, report.status)
        assertEquals(0x4000L, report.minLoadAlign)
        assertNull(ElfAlignmentAnalyzer.patchHeaderTo16KbIfSafe(elf))
    }

    @Test
    fun `safely patches 4KB p_align header when segments are congruent and non-overlapping on 16KB pages`() {
        val elf = buildTestElf64(
            segments = listOf(
                TestSegment(offset = 0x0000L, vaddr = 0x0000L, memSize = 0x2500L, flags = 5, align = 0x1000L),
                TestSegment(offset = 0x4000L, vaddr = 0x4000L, memSize = 0x1200L, flags = 6, align = 0x1000L),
            ),
        )
        val before = ElfAlignmentAnalyzer.analyze("lib/arm64-v8a/libunity.so", "arm64-v8a", elf)
        assertEquals(ElfAlignmentStatus.PATCHABLE_HEADER_ONLY, before.status)

        val patched = ElfAlignmentAnalyzer.patchHeaderTo16KbIfSafe(elf)
        assertNotNull(patched)
        val after = ElfAlignmentAnalyzer.analyze("lib/arm64-v8a/libunity.so", "arm64-v8a", patched!!)
        assertEquals(ElfAlignmentStatus.ALIGNED_16KB, after.status)
        assertEquals(0x4000L, after.minLoadAlign)
    }

    @Test
    fun `refuses unsafe header patch when RX and RW segments share a 16KB virtual page`() {
        val elf = buildTestElf64(
            segments = listOf(
                // RX ends at 0x1800, RW starts at 0x2000 -> both live inside virtual page 0 [0x0000..0x3FFF]!
                TestSegment(offset = 0x0000L, vaddr = 0x0000L, memSize = 0x1800L, flags = 5, align = 0x1000L),
                TestSegment(offset = 0x2000L, vaddr = 0x2000L, memSize = 0x1000L, flags = 6, align = 0x1000L),
            ),
        )
        val report = ElfAlignmentAnalyzer.analyze("lib/arm64-v8a/liblegacy.so", "arm64-v8a", elf)
        assertEquals(ElfAlignmentStatus.REQUIRES_COMPAT_MODE, report.status)
        assertNull(ElfAlignmentAnalyzer.patchHeaderTo16KbIfSafe(elf))
    }

    companion object {
        data class TestSegment(
            val offset: Long,
            val vaddr: Long,
            val memSize: Long,
            val flags: Int,
            val align: Long,
        )

        fun buildTestElf64(segments: List<TestSegment>): ByteArray {
            val phOff = 64L
            val phEntSize = 56
            val totalSize = (phOff + segments.size * phEntSize + 256).toInt()
            val bytes = ByteArray(totalSize)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            // ELF magic + ELFCLASS64 + ELFDATA2LSB + EV_CURRENT
            bytes[0] = 0x7f
            bytes[1] = 'E'.code.toByte()
            bytes[2] = 'L'.code.toByte()
            bytes[3] = 'F'.code.toByte()
            bytes[4] = 2 // 64-bit
            bytes[5] = 1 // little endian
            bytes[6] = 1 // version

            buf.putShort(16, 3) // ET_DYN
            buf.putShort(18, 183) // EM_AARCH64
            buf.putInt(20, 1) // EV_CURRENT
            buf.putLong(32, phOff) // e_phoff
            buf.putShort(52, 64) // e_ehsize
            buf.putShort(54, phEntSize.toShort()) // e_phentsize
            buf.putShort(56, segments.size.toShort()) // e_phnum

            segments.forEachIndexed { idx, seg ->
                val b = (phOff + idx * phEntSize).toInt()
                buf.putInt(b, 1) // PT_LOAD
                buf.putInt(b + 4, seg.flags)
                buf.putLong(b + 8, seg.offset)
                buf.putLong(b + 16, seg.vaddr)
                buf.putLong(b + 24, seg.vaddr) // p_paddr
                buf.putLong(b + 32, seg.memSize) // p_filesz
                buf.putLong(b + 40, seg.memSize) // p_memsz
                buf.putLong(b + 48, seg.align)
            }
            return bytes
        }
    }
}

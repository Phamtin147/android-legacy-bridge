package com.legacybridge.core.patch

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DexSdkSpooferTest {

    @Test
    fun `spoofs Build VERSION SDK_INT and RELEASE in game class while leaving AndroidX classes untouched`() {
        val originalDex = buildSampleDex()
        val outcome = DexSdkSpoofer.spoofDexBytes(
            dexBytes = originalDex,
            spoofSdkInt = 31,
            spoofRelease = "12",
        )

        assertNotNull(outcome.modifiedBytes)
        assertEquals(1, outcome.sdkIntReplacements)
        assertEquals(1, outcome.releaseReplacements)

        val parsed = DexBackedDexFile.fromInputStream(
            Opcodes.getDefault(),
            ByteArrayInputStream(outcome.modifiedBytes!!).buffered(),
        )

        // 1. Game class MUST now contain CONST_16(31) and CONST_STRING("12")
        val gameCls = parsed.classes.first { it.type == "Lcom/fantablade/icey/VersionGate;" }
        val gameInsns = gameCls.directMethods.first().implementation!!.instructions.toList()
        assertEquals(Opcode.CONST_16, gameInsns[0].opcode)
        assertEquals(31, (gameInsns[0] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals(Opcode.CONST_STRING, gameInsns[1].opcode)
        assertEquals("12", ((gameInsns[1] as ReferenceInstruction).reference as StringReference).string)

        // 2. AndroidX class MUST keep original SGET Build.VERSION.SDK_INT untouched
        val androidxCls = parsed.classes.first { it.type == "Landroidx/core/os/BuildCompat;" }
        val androidxInsns = androidxCls.directMethods.first().implementation!!.instructions.toList()
        assertTrue(androidxInsns[0].opcode == Opcode.SGET)
    }

    private fun buildSampleDex(): ByteArray {
        val sdkIntField = ImmutableFieldReference("Landroid/os/Build\$VERSION;", "SDK_INT", "I")
        val releaseField = ImmutableFieldReference("Landroid/os/Build\$VERSION;", "RELEASE", "Ljava/lang/String;")

        val gameMethod = ImmutableMethod(
            "Lcom/fantablade/icey/VersionGate;",
            "checkOs",
            emptyList(),
            "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            null,
            null,
            ImmutableMethodImplementation(
                2,
                listOf(
                    ImmutableInstruction21c(Opcode.SGET, 0, sdkIntField),
                    ImmutableInstruction21c(Opcode.SGET_OBJECT, 1, releaseField),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                ),
                null,
                null,
            ),
        )
        val gameCls = ImmutableClassDef(
            "Lcom/fantablade/icey/VersionGate;",
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            null,
            "VersionGate.java",
            null,
            null,
            null,
            listOf(gameMethod),
            null,
        )

        val androidxMethod = ImmutableMethod(
            "Landroidx/core/os/BuildCompat;",
            "isAtLeastT",
            emptyList(),
            "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            null,
            null,
            ImmutableMethodImplementation(
                1,
                listOf(
                    ImmutableInstruction21c(Opcode.SGET, 0, sdkIntField),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                ),
                null,
                null,
            ),
        )
        val androidxCls = ImmutableClassDef(
            "Landroidx/core/os/BuildCompat;",
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            null,
            "BuildCompat.java",
            null,
            null,
            null,
            listOf(androidxMethod),
            null,
        )

        val pool = DexPool(Opcodes.getDefault())
        pool.internClass(gameCls)
        pool.internClass(androidxCls)
        val store = MemoryDataStore(8192)
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }
}

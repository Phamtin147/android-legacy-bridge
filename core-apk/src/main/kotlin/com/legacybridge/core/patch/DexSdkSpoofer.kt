package com.legacybridge.core.patch

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21s
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import java.io.ByteArrayInputStream

/**
 * On-device DEX bytecode rewriter using Google's official `smali-dexlib2`.
 *
 * Rewrites `sget vA, Landroid/os/Build$VERSION;->SDK_INT:I` -> `const/16 vA, <spoofSdkInt>`
 * and `sget-object vA, Landroid/os/Build$VERSION;->RELEASE:Ljava/lang/String;` -> `const-string vA, "<release>"`
 * strictly in application/game classes (skipping AndroidX / Material / Kotlin stdlib classes)
 * so legacy games that refuse to launch on Android 14/15/16 see a compatible OS version
 * (e.g. Android 12 / API 31) without changing register count or needing Root/LSPatch.
 */
object DexSdkSpoofer {
    private const val BUILD_VERSION_TYPE = "Landroid/os/Build\$VERSION;"

    private val EXCLUDED_PREFIXES = listOf(
        "Landroidx/",
        "Landroid/support/",
        "Lcom/google/android/material/",
        "Lkotlin/",
        "Lkotlinx/",
        "Lbitter/jnibridge/",
    )

    data class DexSpoofOutcome(
        val modifiedBytes: ByteArray?,
        val sdkIntReplacements: Int,
        val releaseReplacements: Int,
    ) {
        val totalReplacements: Int get() = sdkIntReplacements + releaseReplacements
    }

    fun spoofDexBytes(
        dexBytes: ByteArray,
        spoofSdkInt: Int,
        spoofRelease: String,
    ): DexSpoofOutcome {
        if (dexBytes.size < 40 ||
            dexBytes[0] != 'd'.code.toByte() ||
            dexBytes[1] != 'e'.code.toByte() ||
            dexBytes[2] != 'x'.code.toByte()
        ) {
            return DexSpoofOutcome(null, 0, 0)
        }

        val dexFile = DexBackedDexFile.fromInputStream(
            Opcodes.getDefault(),
            ByteArrayInputStream(dexBytes).buffered(),
        )

        var sdkCount = 0
        var releaseCount = 0
        val newClasses = ArrayList<ClassDef>(dexFile.classes.size)

        for (cls in dexFile.classes) {
            val type = cls.type
            if (EXCLUDED_PREFIXES.any { type.startsWith(it) }) {
                newClasses += cls
                continue
            }

            var classChanged = false
            val newDirectMethods = mutableListOf<Method>()
            val newVirtualMethods = mutableListOf<Method>()

            for (m in cls.directMethods) {
                val (rewritten, s, r) = rewriteMethod(m, spoofSdkInt, spoofRelease)
                if (s > 0 || r > 0) {
                    classChanged = true
                    sdkCount += s
                    releaseCount += r
                }
                newDirectMethods += rewritten
            }
            for (m in cls.virtualMethods) {
                val (rewritten, s, r) = rewriteMethod(m, spoofSdkInt, spoofRelease)
                if (s > 0 || r > 0) {
                    classChanged = true
                    sdkCount += s
                    releaseCount += r
                }
                newVirtualMethods += rewritten
            }

            if (classChanged) {
                newClasses += ImmutableClassDef(
                    cls.type,
                    cls.accessFlags,
                    cls.superclass,
                    cls.interfaces,
                    cls.sourceFile,
                    cls.annotations,
                    cls.staticFields,
                    cls.instanceFields,
                    newDirectMethods,
                    newVirtualMethods,
                )
            } else {
                newClasses += cls
            }
        }

        if (sdkCount == 0 && releaseCount == 0) {
            return DexSpoofOutcome(null, 0, 0)
        }

        val outDex = ImmutableDexFile(dexFile.opcodes, newClasses)
        val pool = DexPool(dexFile.opcodes)
        for (cls in outDex.classes) {
            pool.internClass(cls)
        }
        val store = MemoryDataStore(dexBytes.size + 4096)
        pool.writeTo(store)
        val exactBytes = store.data.copyOf(store.size)
        return DexSpoofOutcome(
            modifiedBytes = exactBytes,
            sdkIntReplacements = sdkCount,
            releaseReplacements = releaseCount,
        )
    }

    private fun rewriteMethod(
        method: Method,
        spoofSdkInt: Int,
        spoofRelease: String,
    ): Triple<Method, Int, Int> {
        val impl: MethodImplementation = method.implementation ?: return Triple(method, 0, 0)
        var sdkHits = 0
        var relHits = 0
        val rewrittenInsns = mutableListOf<Instruction>()

        for (insn in impl.instructions) {
            if (insn is ReferenceInstruction && insn is OneRegisterInstruction) {
                val ref = insn.reference
                if (ref is FieldReference && ref.definingClass == BUILD_VERSION_TYPE) {
                    when {
                        insn.opcode == Opcode.SGET && ref.name == "SDK_INT" && ref.type == "I" -> {
                            // Format 21c (vAA 0..255) -> Format 21s CONST_16 (vAA 0..255, exact same code unit size = 2!)
                            rewrittenInsns += ImmutableInstruction21s(
                                Opcode.CONST_16,
                                insn.registerA,
                                spoofSdkInt,
                            )
                            sdkHits++
                            continue
                        }
                        insn.opcode == Opcode.SGET_OBJECT && ref.name == "RELEASE" && ref.type == "Ljava/lang/String;" -> {
                            // Format 21c SGET_OBJECT -> Format 21c CONST_STRING (exact same code unit size = 2!)
                            rewrittenInsns += ImmutableInstruction21c(
                                Opcode.CONST_STRING,
                                insn.registerA,
                                ImmutableStringReference(spoofRelease),
                            )
                            relHits++
                            continue
                        }
                    }
                }
            }
            rewrittenInsns += insn
        }

        if (sdkHits == 0 && relHits == 0) {
            return Triple(method, 0, 0)
        }

        val newImpl = ImmutableMethodImplementation(
            impl.registerCount,
            rewrittenInsns,
            impl.tryBlocks,
            impl.debugItems,
        )
        val newMethod = ImmutableMethod(
            method.definingClass,
            method.name,
            method.parameters,
            method.returnType,
            method.accessFlags,
            method.annotations,
            method.hiddenApiRestrictions,
            newImpl,
        )
        return Triple(newMethod, sdkHits, relHits)
    }
}

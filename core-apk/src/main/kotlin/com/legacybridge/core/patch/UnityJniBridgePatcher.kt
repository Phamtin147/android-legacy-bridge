package com.legacybridge.core.patch

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableExceptionHandler
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableTryBlock
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import java.io.ByteArrayInputStream

/**
 * Patches legacy Unity `bitter.jnibridge.JNIBridge$a` (or any `Lbitter/jnibridge/`
 * `InvocationHandler`) in DEX bytecode so Java 8+ `default` interface methods introduced in
 * newer Android releases — notably Android 17 (API 37)'s
 * `ServiceConnection.onServiceConnected(ComponentName, IBinder, IBinderSession)` — do not
 * crash the game with `java.lang.NoSuchMethodError`.
 *
 * Strategy:
 * 1. Move the original `invoke(Object, Method, Object[])` untouched (preserving all register
 *    allocations, `monitor-enter`/`monitor-exit`, and try/catch ranges) into a private direct
 *    method `__lbOrigInvoke(Object, Method, Object[])`.
 * 2. Replace `invoke` with a minimal 7-instruction wrapper that delegates to `__lbOrigInvoke`
 *    and catches `NoSuchMethodError`, forwarding it to `LBJniBridgeCompat.invokeDefault(...)`.
 * 3. Embed `Lbitter/jnibridge/LBJniBridgeCompat;` (DEX 035) into the same DEX (or return its
 *    standalone DEX bytes for overflow multi-DEX insertion if the primary DEX hits 64K refs).
 */
object UnityJniBridgePatcher {

    private const val JNIBRIDGE_PREFIX = "Lbitter/jnibridge/"
    private const val INVOCATION_HANDLER = "Ljava/lang/reflect/InvocationHandler;"
    private const val COMPAT_HELPER_TYPE = "Lbitter/jnibridge/LBJniBridgeCompat;"
    private const val COMPAT_DEX_RESOURCE = "/com/legacybridge/core/patch/lb_jnibridge_compat.dex"
    private const val ORIG_INVOKE_RENAMED = "__lbOrigInvoke"
    private val INVOKE_PARAMS = listOf(
        "Ljava/lang/Object;",
        "Ljava/lang/reflect/Method;",
        "[Ljava/lang/Object;",
    )
    private const val OBJECT_TYPE = "Ljava/lang/Object;"
    private const val NO_SUCH_METHOD_ERROR = "Ljava/lang/NoSuchMethodError;"
    private val JNIBRIDGE_MARKER_BYTES = "bitter/jnibridge/".toByteArray(Charsets.US_ASCII)

    data class UnityJniBridgeOutcome(
        val modifiedBytes: ByteArray?,
        val patchedProxyClasses: Int,
        val overflowHelperDexBytes: ByteArray? = null,
    )

    /**
     * Fast check used by [com.legacybridge.core.inspect.ApkInspector] to detect whether a DEX
     * contains a legacy Unity `bitter.jnibridge` `InvocationHandler` lacking `Method.isDefault()`
     * fallback handling (vulnerable to Android 17 `ServiceConnection.onServiceConnected` crash).
     */
    fun inspectDexForLegacyJniBridge(dexBytes: ByteArray): Boolean {
        if (!looksLikeDexWithJniBridge(dexBytes)) return false
        return runCatching {
            val dexFile = DexBackedDexFile.fromInputStream(
                Opcodes.getDefault(),
                ByteArrayInputStream(dexBytes).buffered(),
            )
            dexFile.classes.any { cls ->
                isTargetJniBridgeProxyClass(cls) &&
                    !alreadyPatchedByLegacyBridge(cls) &&
                    !alreadyHandlesDefaultMethods(cls)
            }
        }.getOrDefault(false)
    }

    fun patchDexBytes(dexBytes: ByteArray): UnityJniBridgeOutcome {
        if (!looksLikeDexWithJniBridge(dexBytes)) {
            return UnityJniBridgeOutcome(null, 0)
        }

        val dexFile = DexBackedDexFile.fromInputStream(
            Opcodes.getDefault(),
            ByteArrayInputStream(dexBytes).buffered(),
        )

        var patchedCount = 0
        var hasCompatClass = false
        val newClasses = ArrayList<ClassDef>(dexFile.classes.size + 1)

        for (cls in dexFile.classes) {
            if (cls.type == COMPAT_HELPER_TYPE) {
                hasCompatClass = true
                newClasses += cls
                continue
            }

            if (isTargetJniBridgeProxyClass(cls) && !alreadyPatchedByLegacyBridge(cls)) {
                val rewritten = wrapProxyClass(cls)
                if (rewritten != null) {
                    newClasses += rewritten
                    patchedCount++
                    continue
                }
            }
            newClasses += cls
        }

        if (patchedCount == 0) {
            return UnityJniBridgeOutcome(null, 0)
        }

        val compatDexBytes = loadCompatHelperDexBytes()
        val compatClassDef: ClassDef? = if (!hasCompatClass) {
            val helperDex = DexBackedDexFile.fromInputStream(
                Opcodes.getDefault(),
                ByteArrayInputStream(compatDexBytes).buffered(),
            )
            helperDex.classes.firstOrNull { it.type == COMPAT_HELPER_TYPE }
                ?: error("Embedded LBJniBridgeCompat DEX is missing $COMPAT_HELPER_TYPE")
        } else {
            null
        }

        // First try embedding LBJniBridgeCompat directly in the same DEX (ideal for single-DEX APKs).
        val embeddedAttempt = runCatching {
            val classesWithHelper = if (compatClassDef != null) newClasses + compatClassDef else newClasses
            writeDex(dexFile.opcodes, classesWithHelper, dexBytes.size + compatDexBytes.size + 4096)
        }
        if (embeddedAttempt.isSuccess) {
            return UnityJniBridgeOutcome(
                modifiedBytes = embeddedAttempt.getOrThrow(),
                patchedProxyClasses = patchedCount,
                overflowHelperDexBytes = null,
            )
        }

        // Fallback if the target DEX is right at the 65,536 method/type limit:
        // write the wrapped proxy class without the helper class and emit helper as an extra classesN.dex.
        val splitBytes = writeDex(dexFile.opcodes, newClasses, dexBytes.size + 4096)
        return UnityJniBridgeOutcome(
            modifiedBytes = splitBytes,
            patchedProxyClasses = patchedCount,
            overflowHelperDexBytes = if (!hasCompatClass) compatDexBytes else null,
        )
    }

    internal fun loadCompatHelperDexBytes(): ByteArray {
        val stream = UnityJniBridgePatcher::class.java.getResourceAsStream(COMPAT_DEX_RESOURCE)
            ?: error("Missing embedded compatibility DEX resource: $COMPAT_DEX_RESOURCE")
        return stream.use { it.readBytes() }
    }

    private fun writeDex(opcodes: Opcodes, classes: List<ClassDef>, initialCapacity: Int): ByteArray {
        val outDex = ImmutableDexFile(opcodes, classes)
        val pool = DexPool(opcodes)
        for (cls in outDex.classes) {
            pool.internClass(cls)
        }
        val store = MemoryDataStore(initialCapacity)
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }

    private fun looksLikeDexWithJniBridge(dexBytes: ByteArray): Boolean {
        if (dexBytes.size < 40 ||
            dexBytes[0] != 'd'.code.toByte() ||
            dexBytes[1] != 'e'.code.toByte() ||
            dexBytes[2] != 'x'.code.toByte()
        ) {
            return false
        }
        return indexOfBytes(dexBytes, JNIBRIDGE_MARKER_BYTES) >= 0
    }

    private fun isTargetJniBridgeProxyClass(cls: ClassDef): Boolean {
        if (!cls.type.startsWith(JNIBRIDGE_PREFIX)) return false
        if (cls.type == COMPAT_HELPER_TYPE) return false
        if (!cls.interfaces.contains(INVOCATION_HANDLER)) return false
        return cls.virtualMethods.any { isInvocationHandlerInvoke(it) && it.implementation != null }
    }

    private fun alreadyPatchedByLegacyBridge(cls: ClassDef): Boolean {
        return cls.directMethods.any { it.name == ORIG_INVOKE_RENAMED }
    }

    private fun alreadyHandlesDefaultMethods(cls: ClassDef): Boolean {
        val methods = cls.directMethods + cls.virtualMethods
        for (m in methods) {
            val impl = m.implementation ?: continue
            for (insn in impl.instructions) {
                if (insn is ReferenceInstruction) {
                    val ref = insn.reference
                    if (ref is MethodReference &&
                        ref.definingClass == "Ljava/lang/reflect/Method;" &&
                        ref.name == "isDefault"
                    ) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun isInvocationHandlerInvoke(m: Method): Boolean {
        if (m.name != "invoke") return false
        if (m.returnType != OBJECT_TYPE) return false
        val paramTypes = m.parameterTypes
        if (paramTypes.size != 3) return false
        return paramTypes[0].toString() == INVOKE_PARAMS[0] &&
            paramTypes[1].toString() == INVOKE_PARAMS[1] &&
            paramTypes[2].toString() == INVOKE_PARAMS[2]
    }

    private fun wrapProxyClass(cls: ClassDef): ClassDef? {
        val virtualList = cls.virtualMethods.toList()
        val origIndex = virtualList.indexOfFirst { isInvocationHandlerInvoke(it) && it.implementation != null }
        if (origIndex < 0) return null
        val origInvoke = virtualList[origIndex]

        val privateFlags = (origInvoke.accessFlags and
            AccessFlags.PUBLIC.value.inv() and
            AccessFlags.PROTECTED.value.inv()) or AccessFlags.PRIVATE.value

        val renamedOrigMethod = ImmutableMethod(
            origInvoke.definingClass,
            ORIG_INVOKE_RENAMED,
            origInvoke.parameters,
            origInvoke.returnType,
            privateFlags,
            origInvoke.annotations,
            origInvoke.hiddenApiRestrictions,
            origInvoke.implementation,
        )

        val origRef = ImmutableMethodReference(
            cls.type,
            ORIG_INVOKE_RENAMED,
            INVOKE_PARAMS,
            OBJECT_TYPE,
        )
        val compatRef = ImmutableMethodReference(
            COMPAT_HELPER_TYPE,
            "invokeDefault",
            listOf(OBJECT_TYPE, "Ljava/lang/reflect/Method;", "[Ljava/lang/Object;", NO_SUCH_METHOD_ERROR),
            OBJECT_TYPE,
        )

        // registers = 5: v0 = scratch, v1 = p0 (this), v2 = p1 (proxy), v3 = p2 (method), v4 = p3 (args)
        // 0x0000 (3 units): invoke-direct {v1, v2, v3, v4}, <cls>.__lbOrigInvoke(...)
        // 0x0003 (1 unit):  move-result-object v0
        // 0x0004 (1 unit):  return-object v0
        // 0x0005 (1 unit):  move-exception v0
        // 0x0006 (3 units): invoke-static {v2, v3, v4, v0}, LBJniBridgeCompat.invokeDefault(...)
        // 0x0009 (1 unit):  move-result-object v0
        // 0x000a (1 unit):  return-object v0
        val wrapperInsns = listOf(
            ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 4, 1, 2, 3, 4, 0, origRef),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            ImmutableInstruction11x(Opcode.MOVE_EXCEPTION, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 2, 3, 4, 0, 0, compatRef),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
        )
        val tryBlock = ImmutableTryBlock(
            0,
            3,
            listOf(ImmutableExceptionHandler(NO_SUCH_METHOD_ERROR, 5)),
        )
        val wrapperImpl = ImmutableMethodImplementation(
            5,
            wrapperInsns,
            listOf(tryBlock),
            null,
        )
        val wrapperMethod = ImmutableMethod(
            origInvoke.definingClass,
            origInvoke.name,
            origInvoke.parameters,
            origInvoke.returnType,
            origInvoke.accessFlags,
            origInvoke.annotations,
            origInvoke.hiddenApiRestrictions,
            wrapperImpl,
        )

        val newDirectMethods = cls.directMethods.toMutableList().apply { add(renamedOrigMethod) }
        val newVirtualMethods = virtualList.mapIndexed { idx, m ->
            if (idx == origIndex) wrapperMethod else m
        }

        return ImmutableClassDef(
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
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        val limit = haystack.size - needle.size
        val first = needle[0]
        var i = 0
        while (i <= limit) {
            if (haystack[i] == first) {
                var match = true
                for (j in 1 until needle.size) {
                    if (haystack[i + j] != needle[j]) {
                        match = false
                        break
                    }
                }
                if (match) return i
            }
            i++
        }
        return -1
    }
}

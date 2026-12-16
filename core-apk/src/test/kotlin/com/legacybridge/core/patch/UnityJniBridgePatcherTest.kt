package com.legacybridge.core.patch

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.legacybridge.core.doctor.CrashSignatureCatalog
import com.legacybridge.core.doctor.DoctorFixAction
import com.legacybridge.core.inspect.CompatibilityVerdictEngine
import com.legacybridge.core.model.ApkInspectionReport
import com.legacybridge.core.model.CompatibilityTier
import com.legacybridge.core.model.DeviceProfile
import com.legacybridge.core.model.GameEngine
import com.legacybridge.core.model.GateKind
import com.legacybridge.core.model.GateStatus
import com.legacybridge.core.model.SignatureInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class UnityJniBridgePatcherTest {

    @Test
    fun `embedded compat helper DEX is valid DEX 035 without invoke-polymorphic`() {
        val bytes = UnityJniBridgePatcher.loadCompatHelperDexBytes()
        assertTrue(bytes.size > 512)
        assertEquals("dex\n035\u0000", String(bytes, 0, 8, Charsets.US_ASCII))

        val dex = DexBackedDexFile.fromInputStream(Opcodes.getDefault(), ByteArrayInputStream(bytes).buffered())
        val compat = dex.classes.first { it.type == "Lbitter/jnibridge/LBJniBridgeCompat;" }
        for (m in compat.directMethods + compat.virtualMethods) {
            val insns = m.implementation?.instructions ?: continue
            for (insn in insns) {
                assertFalse(
                    "Compat DEX must stay DEX 035 compatible (no invoke-polymorphic)",
                    insn.opcode == Opcode.INVOKE_POLYMORPHIC || insn.opcode == Opcode.INVOKE_POLYMORPHIC_RANGE,
                )
            }
        }
    }

    @Test
    fun `detects and wraps legacy Unity JNIBridge proxy cleanly and idempotently`() {
        val legacyDex = buildLegacyUnityJniBridgeDex()
        assertTrue(UnityJniBridgePatcher.inspectDexForLegacyJniBridge(legacyDex))

        val outcome = UnityJniBridgePatcher.patchDexBytes(legacyDex)
        assertEquals(1, outcome.patchedProxyClasses)
        assertNotNull(outcome.modifiedBytes)
        assertNull(outcome.overflowHelperDexBytes)

        val patchedBytes = outcome.modifiedBytes!!
        // Once patched, inspection must report no remaining vulnerable legacy proxy
        assertFalse(UnityJniBridgePatcher.inspectDexForLegacyJniBridge(patchedBytes))

        val parsed = DexBackedDexFile.fromInputStream(
            Opcodes.getDefault(),
            ByteArrayInputStream(patchedBytes).buffered(),
        )
        assertTrue(parsed.classes.any { it.type == "Lbitter/jnibridge/LBJniBridgeCompat;" })

        val proxyCls = parsed.classes.first { it.type == "Lbitter/jnibridge/JNIBridge\$a;" }
        val renamedOrig = proxyCls.directMethods.firstOrNull { it.name == "__lbOrigInvoke" }
        assertNotNull("Original invoke must be preserved as private __lbOrigInvoke", renamedOrig)
        assertTrue((renamedOrig!!.accessFlags and AccessFlags.PRIVATE.value) != 0)

        val wrapper = proxyCls.virtualMethods.first { it.name == "invoke" }
        val wrapperImpl = wrapper.implementation!!
        assertEquals(5, wrapperImpl.registerCount)
        assertEquals(1, wrapperImpl.tryBlocks.size)
        val tryBlock = wrapperImpl.tryBlocks.first()
        assertEquals(0, tryBlock.startCodeAddress)
        assertEquals(3, tryBlock.codeUnitCount)
        assertEquals("Ljava/lang/NoSuchMethodError;", tryBlock.exceptionHandlers.first().exceptionType)
        assertEquals(5, tryBlock.exceptionHandlers.first().handlerCodeAddress)

        val calledMethods = wrapperImpl.instructions
            .filterIsInstance<ReferenceInstruction>()
            .mapNotNull { it.reference as? MethodReference }
            .map { "${it.definingClass}->${it.name}" }
        assertTrue(calledMethods.contains("Lbitter/jnibridge/JNIBridge\$a;->__lbOrigInvoke"))
        assertTrue(calledMethods.contains("Lbitter/jnibridge/LBJniBridgeCompat;->invokeDefault"))

        // Idempotent: re-patching must be a no-op
        val secondRun = UnityJniBridgePatcher.patchDexBytes(patchedBytes)
        assertEquals(0, secondRun.patchedProxyClasses)
        assertNull(secondRun.modifiedBytes)
    }

    @Test
    fun `crash doctor detects Android 17 ServiceConnection default method crash on Unity 5`() {
        val log = """
            java.lang.Error: FATAL EXCEPTION [main]
            Unity version     : 5.6.6f2
            Caused by: java.lang.NoSuchMethodError: public default void android.content.ServiceConnection.onServiceConnected(android.content.ComponentName,android.os.IBinder,android.app.IBinderSession)
                at bitter.jnibridge.JNIBridge.invoke(Native Method)
                at bitter.jnibridge.JNIBridge${'$'}a.invoke(SourceFile:20)
        """.trimIndent()

        val matches = CrashSignatureCatalog.analyzeLog(log)
        assertTrue(matches.any { it.id == "unity_jnibridge_default_method" })
        assertEquals(
            DoctorFixAction.PATCH_UNITY_JNIBRIDGE_DEFAULT_METHODS,
            matches.first { it.id == "unity_jnibridge_default_method" }.fixAction,
        )
    }

    @Test
    fun `verdict engine blocks binary gate on Android 17 when legacy Unity JNIBridge is detected`() {
        val android17Tab = DeviceProfile(
            apiLevel = 37,
            androidRelease = "17",
            modelName = "Samsung SM-X133",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            supported32BitAbis = listOf("armeabi-v7a"),
            supported64BitAbis = listOf("arm64-v8a"),
            pageSizeBytes = 4096,
            shizukuAvailable = true,
            shizukuPermissionGranted = true,
            maxRefreshRateHz = 90,
        )
        val iceyReport = ApkInspectionReport(
            sourceFileName = "base.apk",
            sourceSizeBytes = 31_349_545L,
            isXapkOrBundle = false,
            packageName = "com.fantablade.icey",
            appLabel = "ICEY",
            versionName = "1.1.1",
            versionCode = 19,
            minSdkVersion = 16,
            targetSdkVersion = 28,
            nativeAbis = setOf("armeabi-v7a"),
            gameEngine = GameEngine.UNITY,
            elfReports = emptyList(),
            signatureInfo = SignatureInfo(verified = true, v1 = true, v2 = true, v3 = true),
            extractNativeLibs = true,
            hasApacheHttpLegacy = true,
            hasPageSizeCompat = true,
            hasRequestLegacyExternalStorage = true,
            hasUsesCleartextTraffic = true,
            maxAspectRatio = 2.6f,
            obbEntries = emptyList(),
            hasLegacyUnityJniBridge = true,
        )

        val verdict = CompatibilityVerdictEngine.evaluate(iceyReport, android17Tab)
        assertEquals(CompatibilityTier.TIER_B_BINARY_PATCH, verdict.tier)
        assertEquals(GateStatus.BLOCKED, verdict.gates.first { it.kind == GateKind.BINARY_16KB_GATE }.status)
        assertTrue(verdict.recommendedPatchOptions.patchUnityJniBridgeDefaultMethods)
    }

    private fun buildLegacyUnityJniBridgeDex(): ByteArray {
        val invokeParams = listOf(
            ImmutableMethodParameter("Ljava/lang/Object;", null, "proxy"),
            ImmutableMethodParameter("Ljava/lang/reflect/Method;", null, "method"),
            ImmutableMethodParameter("[Ljava/lang/Object;", null, "args"),
        )
        val invokeMethod = ImmutableMethod(
            "Lbitter/jnibridge/JNIBridge\$a;",
            "invoke",
            invokeParams,
            "Ljava/lang/Object;",
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
            null,
            null,
            ImmutableMethodImplementation(
                5,
                listOf(
                    ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                    ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
                ),
                null,
                null,
            ),
        )
        val cls = ImmutableClassDef(
            "Lbitter/jnibridge/JNIBridge\$a;",
            AccessFlags.FINAL.value,
            "Ljava/lang/Object;",
            listOf("Ljava/lang/reflect/InvocationHandler;"),
            null,
            null,
            null,
            null,
            null,
            listOf(invokeMethod),
        )
        val pool = DexPool(Opcodes.getDefault())
        pool.internClass(cls)
        val store = MemoryDataStore(8192)
        pool.writeTo(store)
        return store.data.copyOf(store.size)
    }
}

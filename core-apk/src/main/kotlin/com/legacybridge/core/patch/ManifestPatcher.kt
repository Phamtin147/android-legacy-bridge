package com.legacybridge.core.patch

import com.legacybridge.core.model.PatchOptions
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.value.ValueType
import java.io.File

/**
 * Directly modifies binary `AndroidManifest.xml` inside an APK using REAndroid/ARSCLib
 * without decompiling resources or invoking `aapt2`.
 */
object ManifestPatcher {

    data class ManifestPatchSummary(
        val appliedChanges: List<String>,
        val effectiveMinSdk: Int,
    )

    fun patchManifest(
        inputApk: File,
        outputApk: File,
        options: PatchOptions,
    ): ManifestPatchSummary {
        val applied = mutableListOf<String>()
        var minSdk = 14

        ApkModule.loadApkFile(inputApk).use { apk ->
            val manifest: AndroidManifestBlock = apk.androidManifest
                ?: throw IllegalStateException("AndroidManifest.xml missing in ${inputApk.name}")

            minSdk = (manifest.minSdkVersion ?: 14).coerceAtLeast(14)
            val rootElem: ResXmlElement = manifest.manifestElement
                ?: throw IllegalStateException("Root <manifest> element missing")
            val appElem: ResXmlElement = manifest.orCreateApplicationElement

            if (options.bumpTargetSdk) {
                val currentTarget = manifest.targetSdkVersion ?: minSdk
                if (currentTarget < options.targetSdkValue) {
                    val usesSdk = rootElem.getElement("uses-sdk") ?: rootElem.newElement("uses-sdk")
                    val attr = usesSdk.getOrCreateAndroidAttribute("targetSdkVersion", AndroidAttrIds.TARGET_SDK_VERSION)
                    attr.setTypeAndData(ValueType.DEC, options.targetSdkValue)
                    applied += "targetSdkVersion: $currentTarget -> ${options.targetSdkValue}"
                }
            }

            if (options.forceExtractNativeLibs) {
                val attr = appElem.getOrCreateAndroidAttribute("extractNativeLibs", AndroidAttrIds.EXTRACT_NATIVE_LIBS)
                attr.setValueAsBoolean(true)
                applied += "android:extractNativeLibs=true"
            }

            if (options.enableAndroid16PageSizeCompat) {
                val attr = appElem.getOrCreateAndroidAttribute("pageSizeCompat", AndroidAttrIds.PAGE_SIZE_COMPAT)
                // Android 16 enum value 32 = PAGE_SIZE_APP_COMPAT_FLAG_MANIFEST_OVERRIDE_ENABLED
                attr.setTypeAndData(ValueType.DEC, AndroidAttrIds.PAGE_SIZE_COMPAT_ENABLED)
                applied += "android:pageSizeCompat=enabled(32)"
            }

            if (options.enableLegacyStorageFlags) {
                val reqAttr = appElem.getOrCreateAndroidAttribute(
                    "requestLegacyExternalStorage",
                    AndroidAttrIds.REQUEST_LEGACY_EXTERNAL_STORAGE,
                )
                reqAttr.setValueAsBoolean(true)
                val preserveAttr = appElem.getOrCreateAndroidAttribute(
                    "preserveLegacyExternalStorage",
                    AndroidAttrIds.PRESERVE_LEGACY_EXTERNAL_STORAGE,
                )
                preserveAttr.setValueAsBoolean(true)
                applied += "Legacy External Storage flags enabled"
            }

            if (options.enableCleartextTraffic) {
                val attr = appElem.getOrCreateAndroidAttribute(
                    "usesCleartextTraffic",
                    AndroidAttrIds.USES_CLEARTEXT_TRAFFIC,
                )
                attr.setValueAsBoolean(true)
                applied += "android:usesCleartextTraffic=true"
            }

            if (options.fixAspectRatioAndResizeable) {
                val resizeAttr = appElem.getOrCreateAndroidAttribute(
                    "resizeableActivity",
                    AndroidAttrIds.RESIZEABLE_ACTIVITY,
                )
                resizeAttr.setValueAsBoolean(true)

                val aspectAttr = appElem.getOrCreateAndroidAttribute(
                    "maxAspectRatio",
                    AndroidAttrIds.MAX_ASPECT_RATIO,
                )
                aspectAttr.setTypeAndData(ValueType.FLOAT, java.lang.Float.floatToRawIntBits(2.6f))

                // Also override per-<activity> resizeableActivity / maxAspectRatio (Unity/Cocos
                // games often hardcode resizeableActivity="false" on UnityPlayerActivity which
                // overrides <application> on foldables & 21:9/23:9 displays like Z Fold 4!)
                var patchedActivities = 0
                val activities = appElem.getElements("activity")
                while (activities.hasNext()) {
                    val act = activities.next()
                    act.getOrCreateAndroidAttribute("resizeableActivity", AndroidAttrIds.RESIZEABLE_ACTIVITY)
                        .setValueAsBoolean(true)
                    act.getOrCreateAndroidAttribute("maxAspectRatio", AndroidAttrIds.MAX_ASPECT_RATIO)
                        .setTypeAndData(ValueType.FLOAT, java.lang.Float.floatToRawIntBits(2.6f))
                    patchedActivities++
                }

                ensureMetaDataFloat(appElem, "android.max_aspect", 2.6f)
                ensureMetaDataBool(appElem, "android.notch_support", true)
                applied += "Aspect ratio (2.6) & resizeableActivity enabled on app + $patchedActivities activity(ies)"
            }

            if (options.injectApacheHttpLegacy) {
                val alreadyExists = hasUsesLibrary(appElem, AndroidAttrIds.APACHE_HTTP_LEGACY_LIB)
                if (!alreadyExists) {
                    val usesLib = appElem.newElement("uses-library")
                    val nameAttr = usesLib.getOrCreateAndroidAttribute("name", AndroidAttrIds.NAME)
                    nameAttr.setValueAsString(AndroidAttrIds.APACHE_HTTP_LEGACY_LIB)
                    val reqAttr = usesLib.getOrCreateAndroidAttribute("required", AndroidAttrIds.REQUIRED)
                    reqAttr.setValueAsBoolean(false)
                    applied += "Injected <uses-library org.apache.http.legacy>"
                }
            }

            manifest.refresh()
            outputApk.parentFile?.mkdirs()
            apk.writeApk(outputApk)
        }

        return ManifestPatchSummary(
            appliedChanges = applied,
            effectiveMinSdk = minSdk,
        )
    }

    private fun hasUsesLibrary(appElem: ResXmlElement, libraryName: String): Boolean {
        val it = appElem.getElements("uses-library")
        while (it.hasNext()) {
            val elem = it.next()
            val nameAttr = elem.searchAttributeByResourceId(AndroidAttrIds.NAME)
            if (nameAttr?.valueAsString == libraryName) return true
        }
        return false
    }

    private fun ensureMetaDataBool(appElem: ResXmlElement, key: String, boolVal: Boolean) {
        val it = appElem.getElements("meta-data")
        while (it.hasNext()) {
            val elem = it.next()
            val nameAttr = elem.searchAttributeByResourceId(AndroidAttrIds.NAME)
            if (nameAttr?.valueAsString == key) {
                val valAttr = elem.getOrCreateAndroidAttribute("value", AndroidAttrIds.VALUE)
                valAttr.setValueAsBoolean(boolVal)
                return
            }
        }
        val meta = appElem.newElement("meta-data")
        meta.getOrCreateAndroidAttribute("name", AndroidAttrIds.NAME).setValueAsString(key)
        meta.getOrCreateAndroidAttribute("value", AndroidAttrIds.VALUE).setValueAsBoolean(boolVal)
    }

    private fun ensureMetaDataFloat(appElem: ResXmlElement, key: String, floatVal: Float) {
        val it = appElem.getElements("meta-data")
        while (it.hasNext()) {
            val elem = it.next()
            val nameAttr = elem.searchAttributeByResourceId(AndroidAttrIds.NAME)
            if (nameAttr?.valueAsString == key) {
                val valAttr = elem.getOrCreateAndroidAttribute("value", AndroidAttrIds.VALUE)
                valAttr.setTypeAndData(ValueType.FLOAT, java.lang.Float.floatToRawIntBits(floatVal))
                return
            }
        }
        val meta = appElem.newElement("meta-data")
        meta.getOrCreateAndroidAttribute("name", AndroidAttrIds.NAME).setValueAsString(key)
        meta.getOrCreateAndroidAttribute("value", AndroidAttrIds.VALUE)
            .setTypeAndData(ValueType.FLOAT, java.lang.Float.floatToRawIntBits(floatVal))
    }
}

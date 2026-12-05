package com.legacybridge.core.patch

/**
 * Exact AOSP Android 16 (API 36) framework attribute resource IDs
 * extracted directly from `platforms/android-36/android.jar` (`android.R$attr`)
 * and `attrs_manifest.xml`.
 */
object AndroidAttrIds {
    const val NAME = 0x01010003                           // 16842755
    const val VALUE = 0x01010024                          // 16842788
    const val MIN_SDK_VERSION = 0x0101020c                // 16843276
    const val TARGET_SDK_VERSION = 0x01010270             // 16843376
    const val REQUIRED = 0x0101028e                       // 16843406
    const val EXTRACT_NATIVE_LIBS = 0x010104ea            // 16844010
    const val USES_CLEARTEXT_TRAFFIC = 0x010104ec         // 16844012
    const val RESIZEABLE_ACTIVITY = 0x010104f6            // 16844022
    const val MAX_ASPECT_RATIO = 0x01010560               // 16844128
    const val REQUEST_LEGACY_EXTERNAL_STORAGE = 0x01010603 // 16844291
    const val PRESERVE_LEGACY_EXTERNAL_STORAGE = 0x01010614 // 16844308
    const val PAGE_SIZE_COMPAT = 0x010106ab               // 16844459

    // From Android 16 attrs_manifest.xml:
    // ApplicationInfo.PAGE_SIZE_APP_COMPAT_FLAG_MANIFEST_OVERRIDE_ENABLED = 32
    const val PAGE_SIZE_COMPAT_ENABLED = 32
    const val PAGE_SIZE_COMPAT_DISABLED = 64

    const val APACHE_HTTP_LEGACY_LIB = "org.apache.http.legacy"
}

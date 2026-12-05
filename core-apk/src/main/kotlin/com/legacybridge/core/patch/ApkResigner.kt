package com.legacybridge.core.patch

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.legacybridge.core.model.SignatureInfo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * On-device & JVM APK v1/v2/v3 signer built on Google's official `apksig` library.
 * Generates and persists a local RSA-2048 PKCS12 keystore using pure standard-JDK/Android
 * crypto APIs (no sun.security.* and no BouncyCastle dependency).
 */
object ApkResigner {
    private const val KEY_ALIAS = "legacybridge_local"
    private val STORE_PASSWORD = charArrayOf('l', 'e', 'g', 'a', 'c', 'y', 'b', 'r', 'i', 'd', 'g', 'e')

    data class SigningMaterial(
        val privateKey: PrivateKey,
        val certificate: X509Certificate,
    )

    fun loadOrCreateLocalKey(keystoreFile: File): SigningMaterial {
        val ks = KeyStore.getInstance("PKCS12")
        if (keystoreFile.exists() && keystoreFile.length() > 0) {
            keystoreFile.inputStream().use { ks.load(it, STORE_PASSWORD) }
            val key = ks.getKey(KEY_ALIAS, STORE_PASSWORD) as PrivateKey
            val cert = ks.getCertificate(KEY_ALIAS) as X509Certificate
            return SigningMaterial(key, cert)
        }

        val keyGen = KeyPairGenerator.getInstance("RSA")
        keyGen.initialize(2048, SecureRandom())
        val pair = keyGen.generateKeyPair()
        val cert = buildSelfSignedX509v3(pair, commonName = "Android Legacy Bridge Local")

        ks.load(null, STORE_PASSWORD)
        ks.setKeyEntry(KEY_ALIAS, pair.private, STORE_PASSWORD, arrayOf(cert))
        keystoreFile.parentFile?.mkdirs()
        keystoreFile.outputStream().use { ks.store(it, STORE_PASSWORD) }
        return SigningMaterial(pair.private, cert)
    }

    fun signApk(
        inputApk: File,
        outputApk: File,
        keystoreFile: File,
        minSdkVersion: Int = 14,
    ): SignatureInfo {
        val material = loadOrCreateLocalKey(keystoreFile)
        val signerConfig = ApkSigner.SignerConfig.Builder(
            KEY_ALIAS,
            material.privateKey,
            listOf(material.certificate),
        ).build()

        outputApk.parentFile?.mkdirs()
        val signer = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setMinSdkVersion(minSdkVersion.coerceAtLeast(14))
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setCreatedBy("Android Legacy Bridge")
            .build()
        signer.sign()

        return verifyApk(outputApk)
    }

    fun verifyApk(apkFile: File): SignatureInfo {
        return runCatching {
            val result = ApkVerifier.Builder(apkFile)
                .setMinCheckedPlatformVersion(14)
                .build()
                .verify()
            val err = result.allErrors.firstOrNull()?.toString()
            SignatureInfo(
                verified = result.isVerified,
                v1 = result.isVerifiedUsingV1Scheme,
                v2 = result.isVerifiedUsingV2Scheme,
                v3 = result.isVerifiedUsingV3Scheme,
                errorSummary = err,
            )
        }.getOrElse { ex ->
            SignatureInfo(
                verified = false,
                v1 = false,
                v2 = false,
                v3 = false,
                errorSummary = ex.message ?: ex.javaClass.simpleName,
            )
        }
    }

    /**
     * Minimal RFC 5280 X.509 v3 self-signed DER certificate builder (SHA256withRSA).
     * 100% compatible with both Android ART and OpenJDK 17 without internal APIs.
     */
    internal fun buildSelfSignedX509v3(keyPair: KeyPair, commonName: String): X509Certificate {
        val sha256WithRsaAlgId = derSequence(
            // OID 1.2.840.113549.1.1.11 (sha256WithRSAEncryption) + NULL
            derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)),
            derNull(),
        )

        val now = System.currentTimeMillis() - 60_000L
        val notBefore = Date(now)
        val notAfter = Date(now + 25L * 365L * 24L * 3600L * 1000L) // 25 years

        val serial = BigInteger(63, SecureRandom()).abs().max(BigInteger.ONE)
        val name = derSequence(
            derSet(
                derSequence(
                    derOid(intArrayOf(2, 5, 4, 3)), // CN
                    derUtf8String(commonName),
                ),
            ),
            derSet(
                derSequence(
                    derOid(intArrayOf(2, 5, 4, 10)), // O
                    derUtf8String("Android Legacy Bridge"),
                ),
            ),
        )

        val validity = derSequence(
            derGeneralizedTime(notBefore),
            derGeneralizedTime(notAfter),
        )

        val tbsCert = derSequence(
            derExplicitTag(0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sha256WithRsaAlgId,
            name, // issuer
            validity,
            name, // subject
            keyPair.public.encoded, // SubjectPublicKeyInfo (already valid DER!)
        )

        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(keyPair.private)
        sig.update(tbsCert)
        val signatureBytes = sig.sign()

        val fullCertDer = derSequence(
            tbsCert,
            sha256WithRsaAlgId,
            derBitString(signatureBytes),
        )

        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
        cert.verify(keyPair.public)
        return cert
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 0x80 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun derSequence(vararg items: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        items.forEach { body.write(it) }
        return derTag(0x30, body.toByteArray())
    }

    private fun derSet(vararg items: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        items.forEach { body.write(it) }
        return derTag(0x31, body.toByteArray())
    }

    private fun derExplicitTag(tagNumber: Int, inner: ByteArray): ByteArray {
        return derTag(0xA0 or tagNumber, inner)
    }

    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun derUtf8String(value: String): ByteArray = derTag(0x0C, value.toByteArray(Charsets.UTF_8))

    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0 // 0 unused bits
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derTag(0x03, content)
    }

    private fun derGeneralizedTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTag(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun derOid(components: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(components[0] * 40 + components[1])
        for (i in 2 until components.size) {
            var v = components[i]
            val stack = IntArray(5)
            var count = 0
            stack[count++] = v and 0x7F
            v = v ushr 7
            while (v > 0) {
                stack[count++] = (v and 0x7F) or 0x80
                v = v ushr 7
            }
            for (j in count - 1 downTo 0) {
                out.write(stack[j])
            }
        }
        return derTag(0x06, out.toByteArray())
    }
}

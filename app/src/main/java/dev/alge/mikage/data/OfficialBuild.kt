package dev.alge.mikage.data

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Tells Mikage's own builds (signed with Mikage's signing key) apart from rebuilds published
 * elsewhere. Anyone can build the open-source code, but only Mikage's builds carry this certificate.
 *
 * The certificate is read from the copy that is running, so it follows whatever key Mikage is
 * signed with (Mikage's release key, or the standard debug key a developer signs with locally)
 * without needing an update in the source. A copy signed with any other key — for instance a fork
 * built from Mikage's code under a different name — is not a Mikage build, and the in-app updater
 * refuses to install it.
 */
object OfficialBuild {
    /** SHA-256 of the certificate this copy of Mikage is signed with (uppercase hex, no separators). */
    fun certSha256(context: Context): String? = signers(context).firstOrNull()?.let { sha256Hex(it) }

    /** True when this copy is signed with a real key (not the public, passwordless debug one). */
    fun isOfficial(context: Context): Boolean {
        val cert = certSha256(context) ?: return false
        return cert != ANDROID_DEBUG
    }

    /** The certificates that signed this copy's APK, whatever the phone's Android version. */
    fun signers(context: Context): List<X509Certificate> = runCatching<List<X509Certificate>> {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty()
        }
        signatures.mapNotNull(::toCertificate)
    }.getOrDefault(emptyList())

    /** SHA-256 of one signer certificate as uppercase hex. */
    fun sha256Hex(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02X".format(it) }

    private fun toCertificate(sig: Signature): X509Certificate? =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(sig.toByteArray())) as? X509Certificate

    /**
     * The shared debug keystore every Android developer gets by default (`~/.android/debug.keystore`,
     * password `android`). Its private key is public, so a build signed with it can never be trusted
     * as an official release of anything.
     */
    private const val ANDROID_DEBUG = "243FEF002B9DF5C005A583A0CCDA1BD323F1CBA40F45A5477CEAD6F6D30BAB3E"

    /** A stand-in signer for unit tests, which have no APK of their own to read. */
    const val CERT_FOR_TESTS = "0F1E2D3C4B5A69788796A5B4C3D2E1F00F1E2D3C4B5A69788796A5B4C3D2E1F0"
}

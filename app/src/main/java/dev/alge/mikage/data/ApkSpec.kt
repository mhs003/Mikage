package dev.alge.mikage.data

import android.content.Context

/**
 * Which official APK to download and how to check it. One download and verify path serves both
 * Mikage and Lab, and each spec only ever accepts its own asset name, package and signing key.
 */
data class ApkSpec(
    /** Exact release asset name, for example `app-release.apk`. */
    val assetName: String,
    /** The package the archive must declare. */
    val packageName: String,
    /** SHA-256 of the only certificate allowed to sign it (hex, any case, colons ignored). */
    val certSha256: String,
    /** True when the archive must be newer than the installed copy of [packageName]. */
    val requireNewer: Boolean,
)

object ApkSpecs {
    /**
     * Mikage itself. Its key is the one this copy is signed with, so an update installs over any
     * Mikage release (and nothing signed by anyone else). Null when the signer can't be read.
     */
    fun mikage(context: Context): ApkSpec? =
        OfficialBuild.certSha256(context)?.let {
            ApkSpec(assetName = UpdateChecker.MIKAGE_ASSET, packageName = "dev.alge.mikage", certSha256 = it, requireNewer = true)
        }

    /** Stand-in for [mikage] in unit tests, which have no installed APK to read a key from. */
    val MIKAGE_FOR_TESTS = ApkSpec("app-release.apk", "dev.alge.mikage", OfficialBuild.CERT_FOR_TESTS, true)

    /** Mikage Lab: its own package and its own key. Any version may be installed. */
    val LAB = ApkSpec(
        assetName = "Mikage_Lab.apk",
        packageName = "com.twinndroid.lab",
        certSha256 = "13E9674F4EBCC39822992A4DFEC523CB551E04C72C05C5927AC88493598B300A",
        requireNewer = false,
    )
}

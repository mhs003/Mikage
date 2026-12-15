package dev.alge.mikage.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ApkSpecTest {

    private val labCert = "13E9674F4EBCC39822992A4DFEC523CB551E04C72C05C5927AC88493598B300A"
    private val other = "AB".repeat(32)

    @Test
    fun specsHoldTheExpectedValues() {
        assertEquals(ApkSpec("app-release.apk", "dev.alge.mikage", OfficialBuild.CERT_FOR_TESTS, true), ApkSpecs.MIKAGE_FOR_TESTS)
        assertEquals(ApkSpec("Mikage_Lab.apk", "com.twinndroid.lab", labCert, false), ApkSpecs.LAB)
    }

    @Test
    fun labKeyIsNeverAcceptedForMikage() {
        assertEquals(VerifyResult.WrongSigner, UpdateDownloader.judge(listOf(labCert), 1, null, ApkSpecs.MIKAGE_FOR_TESTS))
    }

    @Test
    fun mikageKeyIsNeverAcceptedForLab() {
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 1, null, ApkSpecs.LAB),
        )
    }

    @Test
    fun labAcceptsItsKeyInAnyFormat() {
        val colonsLower = labCert.chunked(2).joinToString(":").lowercase()
        assertEquals(VerifyResult.Ok, UpdateDownloader.judge(listOf(colonsLower), 1, null, ApkSpecs.LAB))
    }

    @Test
    fun everySignerMustMatch() {
        assertEquals(VerifyResult.WrongSigner, UpdateDownloader.judge(listOf(labCert, other), 1, null, ApkSpecs.LAB))
    }

    @Test
    fun noSignerFails() {
        assertEquals(VerifyResult.WrongSigner, UpdateDownloader.judge(emptyList(), 1, null, ApkSpecs.LAB))
    }

    @Test
    fun mikageNeedsANewerVersion() {
        assertEquals(
            VerifyResult.NotNewer,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 14, 14, ApkSpecs.MIKAGE_FOR_TESTS),
        )
        assertEquals(
            VerifyResult.Ok,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 15, 14, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    @Test
    fun nullInstalledVersionMeansNothingInstalled() {
        assertEquals(
            VerifyResult.Ok,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 15, null, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    // Mikage's spec takes its key from the running APK, so the asset's own signer is what decides.
    @Test
    fun aLabAssetIsNotAMikageUpdate() {
        val labCert = "13E9674F4EBCC39822992A4DFEC523CB551E04C72C05C5927AC88493598B300A"
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(labCert), 15, 14, ApkSpecs.MIKAGE_FOR_TESTS),
        )
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 15, 14, ApkSpecs.LAB),
        )
    }

    @Test
    fun aMikageAssetIsNotALabInstall() {
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 1, null, ApkSpecs.LAB),
        )
    }

    @Test
    fun labDoesNotNeedANewerVersion() {
        assertEquals(VerifyResult.Ok, UpdateDownloader.judge(listOf(labCert), 1, 5, ApkSpecs.LAB))
    }
}

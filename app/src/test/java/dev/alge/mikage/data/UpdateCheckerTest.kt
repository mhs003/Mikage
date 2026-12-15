package dev.alge.mikage.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    private val good =
        "https://github.com/mhs003/Mikage/releases/download/3.0.1/Mikage.apk"

    private fun release(vararg assets: Pair<String, String>): JsonObject = buildJsonObject {
        putJsonArray("assets") {
            for ((n, u) in assets) add(buildJsonObject { put("name", n); put("browser_download_url", u) })
        }
    }

    private val labGood =
        "https://github.com/mhs003/Mikage/releases/download/3.0.0/Mikage_Lab.apk"

    private fun pickTd(r: JsonObject) = UpdateChecker.pickAsset(r, ApkSpecs.MIKAGE_FOR_TESTS.assetName)

    @Test
    fun pickAssetTakesLabWhenBothAreAttached() {
        val r = release("Mikage.apk" to good, "Mikage_Lab.apk" to labGood)
        assertEquals(labGood, UpdateChecker.pickAsset(r, ApkSpecs.LAB.assetName))
        assertEquals(good, UpdateChecker.pickAsset(r, ApkSpecs.MIKAGE_FOR_TESTS.assetName))
    }

    @Test
    fun pickAssetRefusesBadLabAssets() {
        val lab = ApkSpecs.LAB.assetName
        assertNull(UpdateChecker.pickAsset(release("Mikage_Lab.apk.zip" to labGood + ".zip"), lab))
        assertNull(
            UpdateChecker.pickAsset(
                release("Mikage_Lab.apk" to labGood.replace("mhs003/Mikage", "someone-else/Mikage")),
                lab,
            ),
        )
        // A Mikage-only release has no Lab to offer.
        assertNull(UpdateChecker.pickAsset(release("Mikage.apk" to good), lab))
    }

    @Test
    fun lookupSeparatesFailedFromNotAttached() {
        val lab = ApkSpecs.LAB.assetName
        assertEquals(AssetLookup.Failed, UpdateChecker.lookup(null, lab))
        assertEquals(AssetLookup.NotAttached, UpdateChecker.lookup(release("Mikage.apk" to good), lab))
        assertEquals(AssetLookup.Found(labGood), UpdateChecker.lookup(release("Mikage_Lab.apk" to labGood), lab))
    }

    @Test
    fun officialUrlIsPerAssetName() {
        assertTrue(UpdateChecker.isOfficialAssetUrl(labGood, "Mikage_Lab.apk"))
        assertFalse(UpdateChecker.isOfficialAssetUrl(labGood, "Mikage.apk"))
        assertFalse(UpdateChecker.isOfficialAssetUrl(good, "Mikage_Lab.apk"))
    }

    @Test
    fun labUrlTricksAreRefusedToo() {
        val base = "https://github.com/mhs003/Mikage/releases/download/x/Mikage_Lab.apk"
        val tricks = listOf(
            "https://github.com@evil.io/mhs003/Mikage/releases/download/x/Mikage_Lab.apk",
            "https://github.com:8443/mhs003/Mikage/releases/download/x/Mikage_Lab.apk",
            "https://github.com/mhs003/Mikage/releases/download/../Mikage_Lab.apk",
            "https://github.com/mhs003/Mikage/releases/download/%2e%2e/Mikage_Lab.apk",
            "https://github.com/mhs003/Mikage/releases/download/x/Mikage_Lab%2Eapk",
            "$base?a=b",
            "$base#f",
            " $base",
            base.replace("https://", "http://"),
            base.replace("/x/", "//"),
            base.replace("/x/", "/a/b/"),
            base.replace("mhs003/Mikage", "mhs003/Mikage-evil"),
        )
        for (url in tricks) {
            assertFalse("should refuse <$url>", UpdateChecker.isOfficialAssetUrl(url, "Mikage_Lab.apk"))
            assertFalse("should refuse <$url>", UpdateChecker.isOfficialAssetUrl(url, "Mikage.apk"))
        }
    }

    @Test
    fun pickApkTakesExactNameAndOfficialUrl() {
        assertEquals(good, pickTd(release("Mikage.apk" to good)))
    }

    @Test
    fun pickApkAcceptsRealWorldTags() {
        for (tag in listOf("3.0.1", "v3.0.1", "3.0.1-rc1")) {
            val url = good.replace("3.0.1/", "$tag/")
            assertEquals(url, pickTd(release("Mikage.apk" to url)))
        }
    }

    @Test
    fun pickApkSkipsLabAndTakesTheRealOne() {
        val lab = good.replace("Mikage.apk", "Mikage_Lab.apk")
        assertEquals(
            good,
            pickTd(release("Mikage_Lab.apk" to lab, "Mikage.apk" to good)),
        )
    }

    @Test
    fun pickApkRefusesLookalikes() {
        val bad = listOf(
            "Mikage.apk.zip" to good.replace("Mikage.apk", "Mikage.apk.zip"),
            "mikage.apk" to good.replace("Mikage.apk", "mikage.apk"),
            "Mikage.apk" to good.replace("mhs003/Mikage", "someone-else/Mikage"),
            "Mikage.apk" to good.replace("https://", "http://"),
            "Mikage.apk" to "https://github.com.evil.io/mhs003/Mikage/releases/download/x/Mikage.apk",
        )
        for ((name, url) in bad) {
            assertNull("should refuse $name $url", pickTd(release(name to url)))
        }
    }

    @Test
    fun pickApkRefusesUrlTricks() {
        val tricks = listOf(
            // userinfo: the real host is evil.io
            "https://github.com@evil.io/mhs003/Mikage/releases/download/x/Mikage.apk",
            "https://github.com:pw@evil.io/mhs003/Mikage/releases/download/x/Mikage.apk",
            "https://starlightjulie@github.com/mhs003/Mikage/releases/download/x/Mikage.apk",
            // other port
            "https://github.com:8443/mhs003/Mikage/releases/download/x/Mikage.apk",
            "https://github.com:443/mhs003/Mikage/releases/download/x/Mikage.apk",
            // dot segments climbing out of the prefix
            "https://github.com/mhs003/Mikage/releases/download/../../../../evil/x/releases/download/x/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/x/../Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/./Mikage.apk",
            // percent-encoded dots, slashes and letters
            "https://github.com/mhs003/Mikage/releases/download/%2e%2e/%2e%2e/evil/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/x%2FMikage.apk",
            "https://github.com/mhs003/Mik%61ge/releases/download/x/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/x/Mikage%2Eapk",
            // case in host or path
            "https://GitHub.com/mhs003/Mikage/releases/download/x/Mikage.apk",
            "https://github.com/StarlightJulie/Mikage/releases/download/x/Mikage.apk",
            // query or fragment tacked on
            "https://github.com/mhs003/Mikage/releases/download/x/Mikage.apk?a=b",
            "https://github.com/mhs003/Mikage/releases/download/x/Mikage.apk#frag",
            // backslash, whitespace, control chars
            "https://github.com\\@evil.io/mhs003/Mikage/releases/download/x/Mikage.apk",
            " https://github.com/mhs003/Mikage/releases/download/x/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/x/Mikage.apk ",
            // wrong schemes, empty tag, extra path depth
            "ftp://github.com/mhs003/Mikage/releases/download/x/Mikage.apk",
            "//github.com/mhs003/Mikage/releases/download/x/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download//Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/a/b/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/download/Mikage.apk",
            // sibling repo with the same prefix text
            "https://github.com/mhs003/Mikage-evil/releases/download/x/Mikage.apk",
            "https://github.com/mhs003/Mikage/releases/downloadx/x/Mikage.apk",
            "",
        )
        for (name in listOf("Mikage.apk", "Mikage_Lab.apk")) {
            for (trick in tricks) {
                val url = trick.replace("Mikage.apk", name)
                assertFalse("should refuse <$url> for $name", UpdateChecker.isOfficialAssetUrl(url, name))
                assertNull("should refuse <$url> for $name", UpdateChecker.pickAsset(release(name to url), name))
            }
        }
    }

    @Test
    fun unknownAssetNamesAreRefused() {
        val empty = "https://github.com/mhs003/Mikage/releases/download/x/"
        assertFalse(UpdateChecker.isOfficialAssetUrl(empty, ""))
        assertNull(UpdateChecker.pickAsset(release("" to empty), ""))
        val renamed = ApkSpecs.LAB.copy(assetName = "Other.apk")
        val url = "https://github.com/mhs003/Mikage/releases/download/x/Other.apk"
        assertFalse(UpdateChecker.isOfficialAssetUrl(url, renamed.assetName))
        assertNull(UpdateChecker.pickAsset(release("Other.apk" to url), renamed.assetName))
    }

    @Test
    fun pickApkIgnoresLabAsset() {
        val lab = good.replace("Mikage.apk", "Mikage_Lab.apk")
        assertNull(pickTd(release("Mikage_Lab.apk" to lab)))
    }

    @Test
    fun pickApkHandlesMissingOrOddAssets() {
        assertNull(pickTd(Json.parseToJsonElement("{}").jsonObject))
        assertNull(pickTd(Json.parseToJsonElement("""{"assets":"x"}""").jsonObject))
        assertNull(pickTd(Json.parseToJsonElement("""{"assets":[1,{"name":"Mikage.apk"}]}""").jsonObject))
        assertNull(pickTd(Json.parseToJsonElement("""{"assets":[{"name":"Mikage.apk","browser_download_url":null}]}""").jsonObject))
    }

    @Test
    fun pickApkIgnoresAnEvilAssetAndTakesALaterGoodOne() {
        val evil = "https://evil.io/mhs003/Mikage/releases/download/x/Mikage.apk"
        assertEquals(
            good,
            pickTd(release("Mikage.apk" to evil, "Mikage.apk" to good)),
        )
    }

    @Test
    fun judgeAcceptsOfficialNewer() {
        assertEquals(
            VerifyResult.Ok,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    @Test
    fun judgeRefusesOtherSigner() {
        val other = "AB".repeat(32)
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(other), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS, other), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    @Test
    fun judgeRefusesNoSigner() {
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(emptyList(), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    @Test
    fun judgeRefusesSameOrOlder() {
        assertEquals(
            VerifyResult.NotNewer,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 14, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
        assertEquals(
            VerifyResult.NotNewer,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 13, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    @Test
    fun judgeChecksSignerBeforeVersion() {
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf("AB".repeat(32)), 14, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
    }

    @Test
    fun judgeIsCaseInsensitiveAndIgnoresColons() {
        val lower = OfficialBuild.CERT_FOR_TESTS.lowercase()
        assertEquals(
            VerifyResult.Ok,
            UpdateDownloader.judge(listOf(lower), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
        val colons = OfficialBuild.CERT_FOR_TESTS.chunked(2).joinToString(":")
        assertEquals(
            VerifyResult.Ok,
            UpdateDownloader.judge(listOf(colons), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS),
        )
        assertEquals(
            VerifyResult.Ok,
            UpdateDownloader.judge(listOf(OfficialBuild.CERT_FOR_TESTS), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS.copy(certSha256 = colons.lowercase())),
        )
    }

    @Test
    fun judgeRefusesEmptyExpected() {
        assertEquals(
            VerifyResult.WrongSigner,
            UpdateDownloader.judge(listOf(""), 15, 14L, ApkSpecs.MIKAGE_FOR_TESTS.copy(certSha256 = "")),
        )
    }
}

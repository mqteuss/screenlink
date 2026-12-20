package app.screenlink.android

import app.screenlink.android.data.ApkSigningIdentity
import app.screenlink.android.data.AppUpdateManager
import app.screenlink.android.data.UpdateCheckResult
import app.screenlink.android.data.UpdateInstallResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateVersionTest {

    @Test
    fun newerPatchMinorAndMajorVersionsReturnTrue() {
        assertTrue(AppUpdateManager.isNewerVersion("1.0.19", "1.0.18"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.0.19", "1.0.18"))
        assertTrue(AppUpdateManager.isNewerVersion("V1.1.0", "1.0.18"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0", "1.99.99"))
        assertTrue(AppUpdateManager.isNewerVersion("1.1", "1.0.99"))
        assertTrue(AppUpdateManager.isNewerVersion("1.0.18.1", "1.0.18"))
    }

    @Test
    fun equalOrOlderVersionsReturnFalse() {
        assertFalse(AppUpdateManager.isNewerVersion("1.0.18", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.0.18", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.18.0", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.17", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("0.9.99", "1.0.18"))
    }

    @Test
    fun suffixesAndWhitespaceAreHandledSafely() {
        assertTrue(AppUpdateManager.isNewerVersion("  v1.0.19-beta.1  ", "1.0.18"))
        assertTrue(AppUpdateManager.isNewerVersion("1.0.19+build.42", "1.0.18-rc1"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.0.18-beta", "1.0.18"))
    }

    @Test
    fun invalidVersionsReturnFalse() {
        assertFalse(AppUpdateManager.isNewerVersion("", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("latest", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.x", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("1.-1.0", "1.0.18"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.19", "invalid"))
    }

    @Test
    fun parseReleaseResponseReturnsUnavailableOnNon2xxHttpCodes() {
        val result503 = AppUpdateManager.parseReleaseResponse(503, "", "1.0.18")
        assertTrue(result503 is UpdateCheckResult.Unavailable)
        assertEquals(503, (result503 as UpdateCheckResult.Unavailable).httpCode)

        val result429 = AppUpdateManager.parseReleaseResponse(429, "rate limited", "1.0.18")
        assertTrue(result429 is UpdateCheckResult.Unavailable)
        assertEquals(429, (result429 as UpdateCheckResult.Unavailable).httpCode)
    }

    @Test
    fun parseReleaseResponseRejectsBlankMalformedAndInvalidTag() {
        assertTrue(AppUpdateManager.parseReleaseResponse(200, "   ", "1.0.18") is UpdateCheckResult.InvalidRelease)
        assertTrue(AppUpdateManager.parseReleaseResponse(200, "{bad json", "1.0.18") is UpdateCheckResult.InvalidRelease)
        assertTrue(AppUpdateManager.parseReleaseResponse(200, "not-an-object", "1.0.18") is UpdateCheckResult.InvalidRelease)
        assertTrue(AppUpdateManager.parseReleaseResponse(200, """{"tag_name":""}""", "1.0.18") is UpdateCheckResult.InvalidRelease)
        assertTrue(AppUpdateManager.parseReleaseResponse(200, """{"tag_name":"latest"}""", "1.0.18") is UpdateCheckResult.InvalidRelease)
    }

    @Test
    fun parseReleaseResponseRejectsMissingAssetOrNonHttpsUrl() {
        val missingAsset = """
            {
              "tag_name": "v1.0.19",
              "html_url": "https://github.com/mqteuss/screenlink/releases/tag/v1.0.19",
              "assets": [
                {"name": "ScreenLink-Setup.exe", "browser_download_url": "https://example.com/setup.exe", "size": 100}
              ]
            }
        """.trimIndent()
        assertTrue(AppUpdateManager.parseReleaseResponse(200, missingAsset, "1.0.18") is UpdateCheckResult.InvalidRelease)

        val httpAsset = """
            {
              "tag_name": "v1.0.19",
              "html_url": "https://github.com/mqteuss/screenlink/releases/tag/v1.0.19",
              "assets": [
                {"name": "ScreenLink-Android.apk", "browser_download_url": "http://example.com/app.apk", "size": 100}
              ]
            }
        """.trimIndent()
        assertTrue(AppUpdateManager.parseReleaseResponse(200, httpAsset, "1.0.18") is UpdateCheckResult.InvalidRelease)
    }

    @Test
    fun parseReleaseResponseReturnsUpToDateOnlyWhenValidSameOrOlderVersion() {
        val same = """{"tag_name": "v1.0.18", "assets": []}"""
        val result = AppUpdateManager.parseReleaseResponse(200, same, "1.0.18")
        assertTrue(result is UpdateCheckResult.UpToDate)
        assertEquals("1.0.18", (result as UpdateCheckResult.UpToDate).latestVersion)
    }

    @Test
    fun parseReleaseResponseReturnsAvailableForValidNewerHttpsRelease() {
        val valid = """
            {
              "tag_name": "v1.0.19",
              "html_url": "https://github.com/mqteuss/screenlink/releases/tag/v1.0.19",
              "assets": [
                {
                  "name": "ScreenLink-Android.apk",
                  "browser_download_url": "https://github.com/mqteuss/screenlink/releases/download/v1.0.19/ScreenLink-Android.apk",
                  "size": 12345678
                }
              ]
            }
        """.trimIndent()
        val result = AppUpdateManager.parseReleaseResponse(200, valid, "1.0.18")
        assertTrue(result is UpdateCheckResult.Available)
        val update = (result as UpdateCheckResult.Available).update
        assertEquals("1.0.19", update.version)
        assertFalse(update.requiresVersionCodeCheck)
        assertEquals(12345678L, update.sizeBytes)
        assertTrue(update.downloadUrl.startsWith("https://"))
    }

    @Test
    fun evaluateApkCompatibilityValidatesPackageAndVersionCode() {
        assertNull(
            AppUpdateManager.evaluateApkCompatibility(
                archivePackageName = "app.screenlink.android",
                currentPackageName = "app.screenlink.android",
                archiveVersionCode = 19L,
                currentVersionCode = 18L
            )
        )
        assertEquals(
            UpdateInstallResult.INVALID_APK,
            AppUpdateManager.evaluateApkCompatibility(
                archivePackageName = null,
                currentPackageName = "app.screenlink.android",
                archiveVersionCode = 19L,
                currentVersionCode = 18L
            )
        )
        assertEquals(
            UpdateInstallResult.INVALID_APK,
            AppUpdateManager.evaluateApkCompatibility(
                archivePackageName = "app.screenlink.android",
                currentPackageName = "app.screenlink.android",
                archiveVersionCode = null,
                currentVersionCode = 18L
            )
        )
        assertEquals(
            UpdateInstallResult.INCOMPATIBLE_PACKAGE,
            AppUpdateManager.evaluateApkCompatibility(
                archivePackageName = "com.evil.clone",
                currentPackageName = "app.screenlink.android",
                archiveVersionCode = 99L,
                currentVersionCode = 18L
            )
        )
        assertEquals(
            UpdateInstallResult.VERSION_NOT_NEWER,
            AppUpdateManager.evaluateApkCompatibility(
                archivePackageName = "app.screenlink.android",
                currentPackageName = "app.screenlink.android",
                archiveVersionCode = 18L,
                currentVersionCode = 18L
            )
        )
        assertEquals(
            UpdateInstallResult.VERSION_NOT_NEWER,
            AppUpdateManager.evaluateApkCompatibility(
                archivePackageName = "app.screenlink.android",
                currentPackageName = "app.screenlink.android",
                archiveVersionCode = 17L,
                currentVersionCode = 18L
            )
        )
    }

    @Test
    fun sameVersionNameOffersOnlyAVersionCodeCheckWhenTheReleaseHasAnApk() {
        val release = """
            {
              "tag_name": "v1.0.20",
              "html_url": "https://updates.example.invalid/release",
              "assets": [
                {"id": 44, "name": "ScreenLink-Android.apk", "browser_download_url": "https://updates.example.invalid/screenlink.apk", "size": 12000}
              ]
            }
        """.trimIndent()

        val result = AppUpdateManager.parseReleaseResponse(200, release, "1.0.20")
        assertTrue(result is UpdateCheckResult.Available)
        val update = (result as UpdateCheckResult.Available).update
        assertTrue(update.requiresVersionCodeCheck)
        assertEquals(44L, update.releaseAssetId)
        assertEquals("1.0.20", update.version)

        val older = release.replace("v1.0.20", "v1.0.19")
        assertTrue(AppUpdateManager.parseReleaseResponse(200, older, "1.0.20") is UpdateCheckResult.UpToDate)
    }

    @Test
    fun installedAndArchiveLongVersionCodesDecideWhetherThePackageIsNewer() {
        val signer = ApkSigningIdentity(setOf("stable-release"))
        val installedCode = 4_294_967_313L

        assertNull(evaluateSignerPreflight(signer, signer, installedCode + 1, installedCode))
        assertEquals(
            UpdateInstallResult.VERSION_NOT_NEWER,
            evaluateSignerPreflight(signer, signer, installedCode, installedCode)
        )
        assertEquals(
            UpdateInstallResult.VERSION_NOT_NEWER,
            evaluateSignerPreflight(signer, signer, installedCode - 1, installedCode)
        )
    }

    @Test
    fun unrelatedSigningIdentitiesAndDifferentMultipleSignerSetsAreRejected() {
        val installed = ApkSigningIdentity(setOf("release"))
        assertEquals(
            UpdateInstallResult.INCOMPATIBLE_SIGNATURE,
            evaluateSignerPreflight(ApkSigningIdentity(setOf("internal")), installed)
        )
        val pair = ApkSigningIdentity(setOf("release", "release-partner"))
        assertEquals(UpdateInstallResult.INCOMPATIBLE_SIGNATURE, evaluateSignerPreflight(installed, pair))
        assertEquals(
            UpdateInstallResult.INCOMPATIBLE_SIGNATURE,
            evaluateSignerPreflight(ApkSigningIdentity(setOf("release", "another-partner")), pair)
        )
        assertNull(evaluateSignerPreflight(ApkSigningIdentity(linkedSetOf("release-partner", "release")), pair))
    }

    @Test
    fun reportedSigningHistoryAndUnknownSigningDataAreLeftToTheNativeInstaller() {
        val original = ApkSigningIdentity(setOf("original"))
        val rotated = ApkSigningIdentity(setOf("rotated"), setOf("original", "rotated"))

        assertNull(evaluateSignerPreflight(rotated, original))
        assertNull(evaluateSignerPreflight(original, rotated))
        assertNull(evaluateSignerPreflight(null, original))
        assertNull(evaluateSignerPreflight(original, ApkSigningIdentity(emptySet())))
        assertEquals(
            UpdateInstallResult.INCOMPATIBLE_SIGNATURE,
            evaluateSignerPreflight(rotated, ApkSigningIdentity(setOf("unrelated")))
        )
    }

    private fun evaluateSignerPreflight(
        archive: ApkSigningIdentity?,
        installed: ApkSigningIdentity?,
        archiveCode: Long = 21L,
        installedCode: Long = 20L
    ): UpdateInstallResult? = AppUpdateManager.evaluateApkCompatibility(
        archivePackageName = "app.screenlink.android",
        currentPackageName = "app.screenlink.android",
        archiveVersionCode = archiveCode,
        currentVersionCode = installedCode,
        archiveSigning = archive,
        currentSigning = installed
    )
}

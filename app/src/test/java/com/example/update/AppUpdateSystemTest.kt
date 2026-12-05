package com.example.update

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ui.theme.AiVideoStudioTheme
import com.example.ui.update.AppUpdatePromptDialog
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sha256Of(bytes: ByteArray): String =
        UpdateManifestUtils.computeSha256Hex(ByteArrayInputStream(bytes))

    @Test
    fun `manifest version comparison forced update and normalization work accurately`() {
        val currentCode = 10L
        val currentName = "1.2.0"

        val validSha = sha256Of("sample-apk-bytes".toByteArray())

        val newerCodeManifest = AppReleaseManifest(
            versionCode = 11L,
            versionName = "1.2.1",
            minSupportedVersionCode = 5L,
            mandatory = false,
            releaseNotes = "Bug fixes",
            apkUrl = "https://github.com/myorg/ai-video-studio/releases/download/v1.2.1/app.apk",
            sha256 = validSha
        )
        assertTrue(UpdateManifestUtils.isUpdateAvailable(currentCode, currentName, newerCodeManifest))
        assertFalse(UpdateManifestUtils.isForcedUpdate(currentCode, newerCodeManifest))

        // Same versionCode but higher semantic versionName triggers update
        val newerPatchManifest = newerCodeManifest.copy(versionCode = 10L, versionName = "1.2.3")
        assertTrue(UpdateManifestUtils.isUpdateAvailable(currentCode, currentName, newerPatchManifest))

        // Older or same version does not trigger update
        val sameManifest = newerCodeManifest.copy(versionCode = 10L, versionName = "1.2.0")
        assertFalse(UpdateManifestUtils.isUpdateAvailable(currentCode, currentName, sameManifest))

        // Insecure http URL is never accepted
        val insecureManifest = newerCodeManifest.copy(apkUrl = "http://github.com/myorg/repo/app.apk")
        assertFalse(UpdateManifestUtils.isUpdateAvailable(currentCode, currentName, insecureManifest))

        // Forced if mandatory == true OR installedVersionCode < minSupportedVersionCode
        assertTrue(UpdateManifestUtils.isForcedUpdate(currentCode, newerCodeManifest.copy(mandatory = true)))
        assertTrue(UpdateManifestUtils.isForcedUpdate(currentCode, newerCodeManifest.copy(minSupportedVersionCode = 11L)))

        // Pick newer between Firestore and GitHub
        val older = newerCodeManifest.copy(versionCode = 11L)
        val newer = newerCodeManifest.copy(versionCode = 14L, versionName = "1.5.0")
        assertEquals(14L, UpdateManifestUtils.pickNewerManifest(older, newer)?.versionCode)

        // GitHub owner/repo slug normalizes to releases/latest/download/version.json
        assertEquals(
            "https://github.com/rabnawaz/ai-video-studio/releases/latest/download/version.json",
            UpdateManifestUtils.normalizeGitHubVersionJsonUrl("rabnawaz/ai-video-studio")
        )
    }

    @Test
    fun `version json serialization round trip preserves fields and rejects invalid checksums`() {
        val validSha = sha256Of("release-binary".toByteArray())
        val original = AppReleaseManifest(
            versionCode = 42L,
            versionName = "2.4.0",
            minSupportedVersionCode = 20L,
            mandatory = true,
            releaseNotes = "Critical media security fix + 4K export stability",
            apkUrl = "https://github.com/studio/app/releases/download/v2.4.0/studio.apk",
            sha256 = validSha,
            fileSizeBytes = 34_000_000L,
            githubOwnerRepo = "studio/app",
            publishedByEmail = ADMIN_PUBLISHER_EMAIL,
            publishedAtEpochMs = 1765000000000L
        )
        val raw = UpdateManifestUtils.buildVersionJsonString(original)
        val parsed = UpdateManifestUtils.parseGitHubVersionJson(raw)

        assertEquals(original.versionCode, parsed.versionCode)
        assertEquals(original.versionName, parsed.versionName)
        assertEquals(original.minSupportedVersionCode, parsed.minSupportedVersionCode)
        assertEquals(original.mandatory, parsed.mandatory)
        assertEquals(original.releaseNotes, parsed.releaseNotes)
        assertEquals(original.apkUrl, parsed.apkUrl)
        assertEquals(original.sha256, parsed.sha256)
        assertEquals(original.fileSizeBytes, parsed.fileSizeBytes)

        var rejectedBadSha = false
        try {
            UpdateManifestUtils.parseGitHubVersionJson(raw.replace(validSha, "not-a-sha"))
        } catch (_: IllegalArgumentException) {
            rejectedBadSha = true
        }
        assertTrue(rejectedBadSha)
    }

    @Test
    fun `evaluateUpdates checks GitHub Releases version json and picks newest over Firestore`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val validSha = sha256Of("apk-v9".toByteArray())
        val ghManifest = AppReleaseManifest(
            versionCode = 9L,
            versionName = "3.0.0",
            minSupportedVersionCode = 5L,
            mandatory = true,
            releaseNotes = "GitHub v3 release",
            apkUrl = "https://github.com/myuser/repo/releases/download/v3.0.0/app.apk",
            sha256 = validSha
        )
        val versionJson = UpdateManifestUtils.buildVersionJsonString(ghManifest)

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(versionJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(context, client)
        val firestoreOlder = ghManifest.copy(versionCode = 5L, versionName = "2.0.0", mandatory = false)
        val result = manager.evaluateUpdates(firestoreOlder, "myuser/repo")

        assertTrue(result is UpdateAvailability.UpdateAvailable)
        val available = result as UpdateAvailability.UpdateAvailable
        assertEquals(9L, available.manifest.versionCode)
        assertEquals("3.0.0", available.manifest.versionName)
        assertTrue(available.isForced)
        assertEquals("Firestore + GitHub", available.sourceLabel)
    }

    @Test
    fun `downloadAndVerifyUpdate blocks insecure http and deletes APK on SHA256 tampering`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedBytes = "authentic-signed-apk-content".toByteArray()
        val tamperedBytes = "tampered-evil-apk-content".toByteArray()
        val expectedSha = sha256Of(expectedBytes)

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(tamperedBytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            })
            .build()

        val manager = AppUpdateManager(context, client)

        // 1. HTTP URL is blocked immediately before network transfer
        val insecureState = manager.downloadAndVerifyUpdate(
            manifest = AppReleaseManifest(
                versionCode = 20L,
                versionName = "2.0",
                apkUrl = "http://insecure.example.com/app.apk",
                sha256 = expectedSha
            ),
            onState = {}
        )
        assertTrue(insecureState is UpdateDownloadState.Error)
        assertTrue((insecureState as UpdateDownloadState.Error).message.contains("https://"))

        // 2. Tampered download fails SHA-256 verification and deletes APK file from updates folder
        val states = mutableListOf<UpdateDownloadState>()
        val result = manager.downloadAndVerifyUpdate(
            manifest = AppReleaseManifest(
                versionCode = 20L,
                versionName = "2.0",
                apkUrl = "https://github.com/myuser/repo/releases/download/v2.0/app.apk",
                sha256 = expectedSha,
                fileSizeBytes = expectedBytes.size.toLong()
            ),
            onState = { states += it }
        )
        assertTrue(result is UpdateDownloadState.Error)
        assertTrue((result as UpdateDownloadState.Error).message.contains("SHA-256 verification failed"))
        assertTrue(states.any { it is UpdateDownloadState.VerifyingIntegrity })

        val updatesDir = File(context.filesDir, "studio/updates")
        val remainingApks = updatesDir.listFiles()?.filter { it.extension == "apk" }.orEmpty()
        assertTrue("Tampered APK must be deleted", remainingApks.isEmpty())
    }

    @Test
    fun `downloadAndVerifyUpdate verifies valid SHA256 and launches FileProvider installer intent`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val validApkPayload = ByteArray(4096) { (it % 127).toByte() }
        val expectedSha = sha256Of(validApkPayload)

        val updatesDir = File(context.filesDir, "studio/updates").apply { mkdirs() }
        val targetApk = File(updatesDir, "ai_video_studio_v99.apk")

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(validApkPayload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            })
            .build()

        // 1. Real PackageManager rejects non-APK binary even if SHA-256 matches, and deletes file
        val strictManager = AppUpdateManager(context, client)
        val rejectedNonApk = strictManager.downloadAndVerifyUpdate(
            manifest = AppReleaseManifest(
                versionCode = 99L,
                versionName = "9.9.0",
                apkUrl = "https://github.com/myuser/repo/releases/download/v9.9.0/app.apk",
                sha256 = expectedSha,
                fileSizeBytes = validApkPayload.size.toLong()
            ),
            onState = {}
        )
        assertTrue(rejectedNonApk is UpdateDownloadState.Error)
        assertFalse("Corrupt non-APK file must not remain on disk", targetApk.exists())

        // 2. When package archive matches app ID & signing cert, SHA-256 passes -> ReadyToInstall/PermissionRequired + FileProvider intent
        val validatedManager = AppUpdateManager(
            context = context,
            httpClient = client,
            apkArchiveValidator = { _, _ -> null }
        )
        val downloadResult = validatedManager.downloadAndVerifyUpdate(
            manifest = AppReleaseManifest(
                versionCode = 99L,
                versionName = "9.9.0",
                apkUrl = "https://github.com/myuser/repo/releases/download/v9.9.0/app.apk",
                sha256 = expectedSha,
                fileSizeBytes = validApkPayload.size.toLong()
            ),
            onState = {}
        )

        assertTrue(UpdateManifestUtils.verifyFileSha256(targetApk, expectedSha))
        assertTrue(
            downloadResult is UpdateDownloadState.ReadyToInstall ||
                downloadResult is UpdateDownloadState.PermissionRequired
        )

        val installerIntent = validatedManager.buildOfficialInstallerIntent(targetApk)
        assertEquals(Intent.ACTION_VIEW, installerIntent.action)
        assertEquals("application/vnd.android.package-archive", installerIntent.type)
        assertEquals("content", installerIntent.data?.scheme)
        assertEquals("${context.packageName}.fileprovider", installerIntent.data?.authority)
        assertTrue((installerIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        // Ensure SHA-256 fails immediately if file digest is computed against wrong hash
        assertFalse(UpdateManifestUtils.verifyFileSha256(targetApk, sha256Of("wrong".toByteArray())))
    }

    @Test
    fun `showUpdateAvailableNotification posts high priority notification with deep link`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val manifest = AppReleaseManifest(
            versionCode = 12L,
            versionName = "2.1.0",
            releaseNotes = "Faster AI Voice + 1080p transitions",
            apkUrl = "https://github.com/org/repo/releases/download/v2.1.0/app.apk",
            sha256 = sha256Of("v210".toByteArray())
        )

        val posted = UpdateNotificationHelper.showUpdateAvailableNotification(
            context = app,
            manifest = manifest,
            currentVersionName = "1.0",
            isForced = false
        )
        assertTrue(posted)

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)
        assertEquals(1, shadowNm.allNotifications.size)
        val notification = shadowNm.allNotifications.first()
        val extrasTitle = notification.extras.getString(android.app.Notification.EXTRA_TITLE)
        val extrasText = notification.extras.getString(android.app.Notification.EXTRA_TEXT)
        assertTrue(extrasTitle.orEmpty().contains("2.1.0"))
        assertTrue(extrasText.orEmpty().contains("1.0"))
        assertNotNull(notification.contentIntent)
    }

    @Test
    fun `AppUpdatePromptDialog shows versions release notes Update Now and hides Later when forced`() {
        var updateClicked = false
        var laterClicked = false

        val optionalUpdate = UpdateAvailability.UpdateAvailable(
            manifest = AppReleaseManifest(
                versionCode = 5L,
                versionName = "1.5.0",
                releaseNotes = "New Urdu voice pack and smoother transitions",
                apkUrl = "https://github.com/org/repo/releases/download/v1.5.0/app.apk",
                sha256 = sha256Of("v150".toByteArray()),
                fileSizeBytes = 15_728_640L
            ),
            currentVersionCode = 1L,
            currentVersionName = "1.0",
            isForced = false,
            sourceLabel = "GitHub Releases"
        )

        composeRule.setContent {
            AiVideoStudioTheme(darkTheme = true) {
                AppUpdatePromptDialog(
                    update = optionalUpdate,
                    downloadState = UpdateDownloadState.Idle,
                    onUpdateNow = { updateClicked = true },
                    onLater = { laterClicked = true },
                    onCancelDownload = {},
                    onInstallApk = {},
                    onOpenInstallPermissionSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("update_current_version").assertIsDisplayed()
        composeRule.onNodeWithText("v1.0 (1)").assertIsDisplayed()
        composeRule.onNodeWithTag("update_latest_version").assertIsDisplayed()
        composeRule.onNodeWithText("v1.5.0 (5)").assertIsDisplayed()
        composeRule.onNodeWithText("New Urdu voice pack and smoother transitions").assertIsDisplayed()
        composeRule.onNodeWithTag("update_now_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("update_later_button").performScrollTo().assertIsDisplayed().performClick()

        assertTrue(updateClicked)
        assertTrue(laterClicked)
    }

    @Test
    fun `AppUpdatePromptDialog hides Later button on forced critical update`() {
        composeRule.setContent {
            AiVideoStudioTheme(darkTheme = true) {
                AppUpdatePromptDialog(
                    update = UpdateAvailability.UpdateAvailable(
                        manifest = AppReleaseManifest(
                            versionCode = 6L,
                            versionName = "2.0.0",
                            mandatory = true,
                            releaseNotes = "Critical security update",
                            apkUrl = "https://github.com/org/repo/releases/download/v2.0.0/app.apk",
                            sha256 = sha256Of("v200".toByteArray())
                        ),
                        currentVersionCode = 1L,
                        currentVersionName = "1.0",
                        isForced = true,
                        sourceLabel = "Firebase Firestore"
                    ),
                    downloadState = UpdateDownloadState.Idle,
                    onUpdateNow = {},
                    onLater = {},
                    onCancelDownload = {},
                    onInstallApk = {},
                    onOpenInstallPermissionSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Critical Update Required").assertIsDisplayed()
        composeRule.onNodeWithTag("update_now_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("update_later_button").assertDoesNotExist()
    }
}

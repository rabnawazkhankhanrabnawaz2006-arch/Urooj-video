package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val TAG = "AppUpdateManager"
private const val VERSION_JSON_TIMEOUT_MS = 15_000L

class AppUpdateManager(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
    private val apkArchiveValidator: ((File, Long) -> String?)? = null
) {
    private val updatesDir: File
        get() = File(context.filesDir, "studio/updates").apply { mkdirs() }

    @Suppress("DEPRECATION")
    fun getInstalledAppInfo(): InstalledAppInfo {
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageInfo(context.packageName, flags)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                pkgInfo.versionCode.toLong()
            }
            val name = pkgInfo.versionName ?: BuildConfig.VERSION_NAME
            val certHash = extractSigningCertSha256(pkgInfo)
            InstalledAppInfo(
                packageName = context.packageName,
                versionCode = code,
                versionName = name,
                signingCertSha256 = certHash
            )
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to BuildConfig version info", e)
            InstalledAppInfo(
                packageName = BuildConfig.APPLICATION_ID,
                versionCode = BuildConfig.VERSION_CODE.toLong(),
                versionName = BuildConfig.VERSION_NAME,
                signingCertSha256 = ""
            )
        }
    }

    @Suppress("DEPRECATION")
    fun extractSigningCertSha256(pkgInfo: PackageInfo): String {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo ?: return ""
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        } else {
            pkgInfo.signatures
        }
        val firstBytes = signatures?.firstOrNull()?.toByteArray() ?: return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(firstBytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    suspend fun fetchGitHubVersionJson(rawUrlOrRepo: String): Result<AppReleaseManifest> =
        withContext(Dispatchers.IO) {
            val normalized = UpdateManifestUtils.normalizeGitHubVersionJsonUrl(rawUrlOrRepo)
            if (!UpdateManifestUtils.isValidHttpsUrl(normalized)) {
                return@withContext Result.failure(
                    IllegalArgumentException("GitHub version.json URL must be a valid https:// URL or owner/repo.")
                )
            }
            try {
                withTimeout(VERSION_JSON_TIMEOUT_MS) {
                    val req = Request.Builder()
                        .url(normalized)
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .header("Accept", "application/json")
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            return@use Result.failure(
                                IllegalStateException("GitHub version.json HTTP ${resp.code}")
                            )
                        }
                        if (!resp.request.url.isHttps) {
                            return@use Result.failure(
                                SecurityException("Redirect downgraded to non-HTTPS connection.")
                            )
                        }
                        Result.success(UpdateManifestUtils.parseGitHubVersionJson(body))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "GitHub version.json check failed", e)
                Result.failure(e)
            }
        }

    suspend fun evaluateUpdates(
        firestoreManifest: AppReleaseManifest?,
        githubUrlOrRepo: String
    ): UpdateAvailability {
        val installed = getInstalledAppInfo()
        val githubResult = if (githubUrlOrRepo.isNotBlank()) {
            fetchGitHubVersionJson(githubUrlOrRepo)
        } else {
            null
        }
        val githubManifest = githubResult?.getOrNull()

        val validFirestore = firestoreManifest?.takeIf {
            UpdateManifestUtils.isValidHttpsUrl(it.apkUrl) && UpdateManifestUtils.isValidSha256Hex(it.sha256)
        }
        val bestManifest = UpdateManifestUtils.pickNewerManifest(validFirestore, githubManifest)

        if (bestManifest == null) {
            val ghErr = githubResult?.exceptionOrNull()
            return if (ghErr != null && firestoreManifest == null) {
                UpdateAvailability.CheckFailed(ghErr.localizedMessage ?: "Unable to fetch update manifest.")
            } else {
                UpdateAvailability.UpToDate(
                    currentVersionCode = installed.versionCode,
                    currentVersionName = installed.versionName,
                    checkedAtMs = System.currentTimeMillis(),
                    sourceLabel = if (validFirestore != null) "Firestore" else "Local"
                )
            }
        }

        val sourceLabel = when {
            bestManifest == githubManifest && validFirestore != null -> "Firestore + GitHub"
            bestManifest == githubManifest -> "GitHub Releases"
            else -> "Firebase Firestore"
        }

        return if (UpdateManifestUtils.isUpdateAvailable(installed.versionCode, installed.versionName, bestManifest)) {
            UpdateAvailability.UpdateAvailable(
                manifest = bestManifest,
                currentVersionCode = installed.versionCode,
                currentVersionName = installed.versionName,
                isForced = UpdateManifestUtils.isForcedUpdate(installed.versionCode, bestManifest),
                sourceLabel = sourceLabel
            )
        } else {
            UpdateAvailability.UpToDate(
                currentVersionCode = installed.versionCode,
                currentVersionName = installed.versionName,
                checkedAtMs = System.currentTimeMillis(),
                sourceLabel = sourceLabel
            )
        }
    }

    suspend fun downloadAndVerifyUpdate(
        manifest: AppReleaseManifest,
        onState: (UpdateDownloadState) -> Unit
    ): UpdateDownloadState = withContext(Dispatchers.IO) {
        if (!UpdateManifestUtils.isValidHttpsUrl(manifest.apkUrl)) {
            val err = UpdateDownloadState.Error("Blocked insecure or invalid APK URL (must start with https://).")
            onState(err)
            return@withContext err
        }
        if (!UpdateManifestUtils.isValidSha256Hex(manifest.sha256)) {
            val err = UpdateDownloadState.Error("Manifest is missing a valid 64-char SHA-256 checksum.")
            onState(err)
            return@withContext err
        }

        // Remove stale APKs from previous attempts
        updatesDir.listFiles()?.filter { it.extension.equals("apk", ignoreCase = true) }?.forEach {
            runCatching { it.delete() }
        }

        val targetApk = File(updatesDir, "ai_video_studio_v${manifest.versionCode}.apk")

        try {
            onState(UpdateDownloadState.Downloading(0f, 0L, manifest.fileSizeBytes))
            val req = Request.Builder()
                .url(manifest.apkUrl)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = UpdateDownloadState.Error("Download failed with HTTP ${resp.code}.")
                    onState(err)
                    return@withContext err
                }
                if (!resp.request.url.isHttps) {
                    val err = UpdateDownloadState.Error("Security block: APK download redirected to non-HTTPS URL.")
                    onState(err)
                    return@withContext err
                }

                val body = resp.body ?: run {
                    val err = UpdateDownloadState.Error("Empty APK download response.")
                    onState(err)
                    return@withContext err
                }
                val contentLength = body.contentLength().takeIf { it > 0L } ?: manifest.fileSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                var lastEmitAt = 0L

                body.byteStream().use { input ->
                    FileOutputStream(targetApk).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitAt >= 120L) {
                                lastEmitAt = now
                                val progress = if (contentLength > 0L) {
                                    (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                onState(UpdateDownloadState.Downloading(progress, downloaded, contentLength))
                            }
                        }
                    }
                }
            }

            onState(UpdateDownloadState.VerifyingIntegrity)

            val shaMatches = UpdateManifestUtils.verifyFileSha256(targetApk, manifest.sha256)
            if (!shaMatches) {
                runCatching { targetApk.delete() }
                val err = UpdateDownloadState.Error(
                    "SHA-256 verification failed! The downloaded APK was deleted for your security."
                )
                onState(err)
                return@withContext err
            }

            val pkgProblem = if (apkArchiveValidator != null) {
                apkArchiveValidator.invoke(targetApk, manifest.versionCode)
            } else {
                verifyApkPackageCompatibility(targetApk, manifest.versionCode)
            }
            if (pkgProblem != null) {
                runCatching { targetApk.delete() }
                val err = UpdateDownloadState.Error(pkgProblem)
                onState(err)
                return@withContext err
            }

            val finalState = if (canRequestPackageInstalls()) {
                UpdateDownloadState.ReadyToInstall(targetApk, manifest.sha256.lowercase())
            } else {
                UpdateDownloadState.PermissionRequired(
                    apkFile = targetApk,
                    message = "SHA-256 verified! Grant 'Install unknown apps' permission for Urooj Video Maker to launch Android's official installer."
                )
            }
            onState(finalState)
            finalState
        } catch (e: CancellationException) {
            runCatching { targetApk.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { targetApk.delete() }
            Log.e(TAG, "OTA download failed", e)
            val err = UpdateDownloadState.Error(e.localizedMessage ?: "APK download failed.")
            onState(err)
            err
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApkPackageCompatibility(apkFile: File, expectedMinVersionCode: Long): String? {
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } ?: return "Downloaded file is not a valid Android APK archive."

            if (archiveInfo.packageName != context.packageName) {
                return "Security mismatch: APK applicationId (${archiveInfo.packageName}) does not match ${context.packageName}."
            }
            val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                archiveInfo.versionCode.toLong()
            }
            if (archiveCode < expectedMinVersionCode) {
                return "Downloaded APK versionCode ($archiveCode) is older than manifest ($expectedMinVersionCode)."
            }

            val installedCert = getInstalledAppInfo().signingCertSha256
            val archiveCert = extractSigningCertSha256(archiveInfo)
            if (installedCert.isNotBlank() && archiveCert.isNotBlank() && !installedCert.equals(archiveCert, ignoreCase = true)) {
                return "Signing certificate mismatch! Update APKs must be signed with the exact same keystore so user data & login are preserved."
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "Archive verification warning", e)
            null
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun buildOfficialInstallerIntent(apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun launchOfficialPackageInstaller(apkFile: File): Result<Unit> {
        return try {
            require(apkFile.exists()) { "Verified APK file no longer exists on disk." }
            if (!canRequestPackageInstalls()) {
                context.startActivity(buildUnknownSourcesSettingsIntent())
                return Result.failure(
                    IllegalStateException("Allow 'Install unknown apps' in Settings, then tap Install Update.")
                )
            }
            context.startActivity(buildOfficialInstallerIntent(apkFile))
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed launching official Android Package Installer", e)
            Result.failure(e)
        }
    }
}

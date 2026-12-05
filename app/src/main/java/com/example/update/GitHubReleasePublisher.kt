package com.example.update

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

private const val TAG = "GitHubReleasePublisher"

class GitHubReleasePublisher(
    private val context: Context,
    private val updateManager: AppUpdateManager,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()
) {
    @Suppress("DEPRECATION")
    suspend fun inspectSignedApk(uri: Uri): Result<PickedApkInspection> = withContext(Dispatchers.IO) {
        try {
            val adminDir = File(context.cacheDir, "admin_apk").apply { mkdirs() }
            adminDir.listFiles()?.forEach { runCatching { it.delete() } }

            val fileName = queryDisplayName(uri) ?: "app-release.apk"
            val tempFile = File(adminDir, fileName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IllegalStateException("Unable to read selected APK file."))

            if (!tempFile.exists() || tempFile.length() < 1024L) {
                return@withContext Result.failure(IllegalArgumentException("Selected file is too small to be a valid APK."))
            }

            val sha256 = tempFile.inputStream().use { UpdateManifestUtils.computeSha256Hex(it) }
            val installed = updateManager.getInstalledAppInfo()

            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(tempFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(tempFile.absolutePath, flags)
            }

            if (pkgInfo == null) {
                return@withContext Result.success(
                    PickedApkInspection(
                        fileName = fileName,
                        tempFile = tempFile,
                        packageName = "",
                        packageMatches = false,
                        versionCode = installed.versionCode + 1,
                        versionName = "",
                        sha256 = sha256,
                        fileSizeBytes = tempFile.length(),
                        signingCertSha256 = "",
                        signingCertMatches = false,
                        inspectionError = "Could not parse APK manifest metadata cleanly; verify this is a signed Android APK."
                    )
                )
            }

            val apkCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                pkgInfo.versionCode.toLong()
            }
            val apkName = pkgInfo.versionName ?: "1.0"
            val apkCertSha256 = updateManager.extractSigningCertSha256(pkgInfo)
            val pkgMatches = pkgInfo.packageName == installed.packageName
            val certMatches = installed.signingCertSha256.isBlank() ||
                apkCertSha256.isBlank() ||
                installed.signingCertSha256.equals(apkCertSha256, ignoreCase = true)

            Result.success(
                PickedApkInspection(
                    fileName = fileName,
                    tempFile = tempFile,
                    packageName = pkgInfo.packageName,
                    packageMatches = pkgMatches,
                    versionCode = apkCode,
                    versionName = apkName,
                    sha256 = sha256,
                    fileSizeBytes = tempFile.length(),
                    signingCertSha256 = apkCertSha256,
                    signingCertMatches = certMatches
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "APK inspection failed", e)
            Result.failure(e)
        }
    }

    suspend fun uploadApkAndVersionJsonToGitHub(
        ownerRepo: String,
        githubToken: String,
        manifest: AppReleaseManifest,
        apkFile: File
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            val cleanRepo = ownerRepo.trim().removePrefix("https://github.com/").trim('/')
            require(cleanRepo.contains('/')) { "Repository must be in owner/repo format." }
            require(githubToken.isNotBlank()) { "GitHub Personal Access Token is required for direct API upload." }
            require(apkFile.exists()) { "Signed APK file not found." }

            val tag = "v${manifest.versionName}"
            val releaseJson = JSONObject().apply {
                put("tag_name", tag)
                put("name", "Urooj Video Maker $tag")
                put("body", manifest.releaseNotes)
                put("draft", false)
                put("prerelease", false)
            }.toString()

            // Create release or fetch existing release by tag
            var releaseObj = executeGitHubJsonRequest(
                method = "POST",
                url = "https://api.github.com/repos/$cleanRepo/releases",
                token = githubToken,
                jsonBody = releaseJson
            ).getOrElse {
                executeGitHubJsonRequest(
                    method = "GET",
                    url = "https://api.github.com/repos/$cleanRepo/releases/tags/$tag",
                    token = githubToken,
                    jsonBody = null
                ).getOrThrow()
            }

            val uploadUrlTemplate = releaseObj.getString("upload_url").substringBefore("{")
            val apkAssetName = "AI-Video-Studio-v${manifest.versionName}.apk"
            val uploadedApkUrl = uploadAsset(
                uploadBaseUrl = uploadUrlTemplate,
                assetName = apkAssetName,
                contentType = "application/vnd.android.package-archive",
                token = githubToken,
                file = apkFile
            ).getOrThrow()

            val updatedManifest = manifest.copy(
                apkUrl = uploadedApkUrl,
                githubOwnerRepo = cleanRepo
            )
            val versionJsonStr = UpdateManifestUtils.buildVersionJsonString(updatedManifest)
            val versionJsonFile = File(context.cacheDir, "admin_apk/version.json").apply {
                parentFile?.mkdirs()
                writeText(versionJsonStr)
            }

            val uploadedVersionJsonUrl = uploadAsset(
                uploadBaseUrl = uploadUrlTemplate,
                assetName = "version.json",
                contentType = "application/json",
                token = githubToken,
                file = versionJsonFile
            ).getOrThrow()

            Result.success(uploadedApkUrl to uploadedVersionJsonUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "GitHub release upload failed", e)
            Result.failure(e)
        }
    }

    private fun executeGitHubJsonRequest(
        method: String,
        url: String,
        token: String,
        jsonBody: String?
    ): Result<JSONObject> {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer ${token.trim()}")
            .header("X-GitHub-Api-Version", "2022-11-28")

        if (method == "POST" && jsonBody != null) {
            builder.post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.get()
        }

        return httpClient.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                Result.failure(IllegalStateException("GitHub API HTTP ${resp.code}: $raw"))
            } else {
                Result.success(JSONObject(raw))
            }
        }
    }

    private fun uploadAsset(
        uploadBaseUrl: String,
        assetName: String,
        contentType: String,
        token: String,
        file: File
    ): Result<String> {
        val uploadReq = Request.Builder()
            .url("$uploadBaseUrl?name=$assetName")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer ${token.trim()}")
            .post(file.asRequestBody(contentType.toMediaType()))
            .build()

        return httpClient.newCall(uploadReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                Result.failure(IllegalStateException("GitHub Asset Upload ($assetName) HTTP ${resp.code}: $raw"))
            } else {
                Result.success(JSONObject(raw).getString("browser_download_url"))
            }
        }
    }

    suspend fun exportVersionJsonToDownloads(manifest: AppReleaseManifest): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                val jsonText = UpdateManifestUtils.buildVersionJsonString(manifest)
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "version_v${manifest.versionName}.json")
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Urooj Video Maker")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Files.getContentUri("external")
                }
                val uri = resolver.insert(collection, values)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to create Downloads entry."))
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonText.toByteArray(Charsets.UTF_8))
                } ?: return@withContext Result.failure(IllegalStateException("Unable to write version.json."))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Result.success(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }
}

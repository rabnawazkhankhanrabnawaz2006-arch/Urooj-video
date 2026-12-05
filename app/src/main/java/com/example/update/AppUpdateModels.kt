package com.example.update

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

const val ADMIN_PUBLISHER_EMAIL = "rabnawazkhankhanrabnawaz2006@gmail.com"
const val EXTRA_OPEN_UPDATE_DIALOG = "extra_open_update_dialog"

@Keep
@IgnoreExtraProperties
data class AppReleaseManifest(
    val versionCode: Long = 1L,
    val versionName: String = "1.0",
    val minSupportedVersionCode: Long = 1L,
    val mandatory: Boolean = false,
    val releaseNotes: String = "",
    val apkUrl: String = "",
    val sha256: String = "",
    val fileSizeBytes: Long = 0L,
    val githubOwnerRepo: String = "",
    val publishedByEmail: String = "",
    val publishedAtEpochMs: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class InstalledAppInfo(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val signingCertSha256: String
)

sealed interface UpdateAvailability {
    data class UpToDate(
        val currentVersionCode: Long,
        val currentVersionName: String,
        val checkedAtMs: Long,
        val sourceLabel: String
    ) : UpdateAvailability

    data class UpdateAvailable(
        val manifest: AppReleaseManifest,
        val currentVersionCode: Long,
        val currentVersionName: String,
        val isForced: Boolean,
        val sourceLabel: String
    ) : UpdateAvailability

    data class CheckFailed(
        val message: String
    ) : UpdateAvailability
}

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val progress: Float,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : UpdateDownloadState
    data object VerifyingIntegrity : UpdateDownloadState
    data class ReadyToInstall(
        val apkFile: File,
        val verifiedSha256: String
    ) : UpdateDownloadState
    data class PermissionRequired(
        val apkFile: File,
        val message: String
    ) : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

data class PickedApkInspection(
    val fileName: String,
    val tempFile: File,
    val packageName: String,
    val packageMatches: Boolean,
    val versionCode: Long,
    val versionName: String,
    val sha256: String,
    val fileSizeBytes: Long,
    val signingCertSha256: String,
    val signingCertMatches: Boolean,
    val inspectionError: String? = null
)

data class AdminPublishState(
    val isInspecting: Boolean = false,
    val isPublishing: Boolean = false,
    val pickedApk: PickedApkInspection? = null,
    val generatedVersionJson: String = "",
    val publishedApkUrl: String = "",
    val publishedVersionJsonUrl: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

object UpdateManifestUtils {
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val GITHUB_REPO_SLUG_REGEX = Regex("^[a-zA-Z0-9._-]+/[a-zA-Z0-9._-]+$")

    fun isValidHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = false)) return false
        return try {
            val uri = URI(trimmed)
            uri.scheme == "https" && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun isValidSha256Hex(sha256: String): Boolean = SHA256_REGEX.matches(sha256.trim())

    fun normalizeGitHubVersionJsonUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        if (GITHUB_REPO_SLUG_REGEX.matches(trimmed)) {
            return "https://github.com/$trimmed/releases/latest/download/version.json"
        }
        val ghRepoMatch = Regex("^https://github\\.com/([^/]+/[^/]+)/?$").find(trimmed)
        if (ghRepoMatch != null) {
            return "https://github.com/${ghRepoMatch.groupValues[1]}/releases/latest/download/version.json"
        }
        return trimmed
    }

    fun compareSemanticVersions(versionA: String, versionB: String): Int {
        val partsA = versionA.trim().removePrefix("v").split(".", "-", "+")
            .mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        val partsB = versionB.trim().removePrefix("v").split(".", "-", "+")
            .mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val a = partsA.getOrElse(i) { 0 }
            val b = partsB.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isUpdateAvailable(
        installedVersionCode: Long,
        installedVersionName: String,
        candidate: AppReleaseManifest
    ): Boolean {
        if (!isValidHttpsUrl(candidate.apkUrl) || !isValidSha256Hex(candidate.sha256)) return false
        if (candidate.versionCode > installedVersionCode) return true
        if (candidate.versionCode == installedVersionCode) {
            return compareSemanticVersions(candidate.versionName, installedVersionName) > 0
        }
        return false
    }

    fun isForcedUpdate(
        installedVersionCode: Long,
        candidate: AppReleaseManifest
    ): Boolean {
        return candidate.mandatory || installedVersionCode < candidate.minSupportedVersionCode
    }

    fun pickNewerManifest(
        first: AppReleaseManifest?,
        second: AppReleaseManifest?
    ): AppReleaseManifest? {
        if (first == null) return second
        if (second == null) return first
        return when {
            second.versionCode > first.versionCode -> second
            second.versionCode < first.versionCode -> first
            compareSemanticVersions(second.versionName, first.versionName) > 0 -> second
            second.mandatory && !first.mandatory -> second
            else -> first
        }
    }

    fun parseGitHubVersionJson(rawJson: String): AppReleaseManifest {
        val obj = JSONObject(rawJson)
        val versionCode = obj.getLong("versionCode")
        val versionName = obj.getString("versionName").trim()
        val minSupported = obj.optLong("minSupportedVersionCode", 1L).coerceIn(1L, versionCode)
        val mandatory = obj.optBoolean("mandatory", false)
        val releaseNotes = obj.optString("releaseNotes", "").trim()
        val apkUrl = obj.getString("apkUrl").trim()
        val sha256 = obj.getString("sha256").trim().lowercase()
        val fileSizeBytes = obj.optLong("fileSizeBytes", 0L)
        val githubRepo = obj.optString("githubOwnerRepo", "").trim()
        val publishedBy = obj.optString("publishedByEmail", "").trim()
        val publishedAtMs = obj.optLong("publishedAtEpochMs", 0L)

        require(versionCode >= 1L) { "versionCode must be >= 1" }
        require(versionName.isNotEmpty()) { "versionName cannot be blank" }
        require(isValidHttpsUrl(apkUrl)) { "apkUrl must be a valid HTTPS URL" }
        require(isValidSha256Hex(sha256)) { "sha256 must be a valid 64-character hex digest" }

        return AppReleaseManifest(
            versionCode = versionCode,
            versionName = versionName,
            minSupportedVersionCode = minSupported,
            mandatory = mandatory,
            releaseNotes = releaseNotes.ifBlank { "Bug fixes and performance improvements." },
            apkUrl = apkUrl,
            sha256 = sha256,
            fileSizeBytes = fileSizeBytes,
            githubOwnerRepo = githubRepo,
            publishedByEmail = publishedBy,
            publishedAtEpochMs = publishedAtMs
        )
    }

    fun buildVersionJsonString(manifest: AppReleaseManifest): String {
        return JSONObject().apply {
            put("versionCode", manifest.versionCode)
            put("versionName", manifest.versionName)
            put("minSupportedVersionCode", manifest.minSupportedVersionCode.coerceIn(1L, manifest.versionCode))
            put("mandatory", manifest.mandatory)
            put("releaseNotes", manifest.releaseNotes)
            put("apkUrl", manifest.apkUrl)
            put("sha256", manifest.sha256.lowercase())
            put("fileSizeBytes", manifest.fileSizeBytes)
            put("githubOwnerRepo", manifest.githubOwnerRepo)
            put("publishedByEmail", manifest.publishedByEmail)
            put("publishedAtEpochMs", manifest.publishedAtEpochMs)
        }.toString(2)
    }

    fun computeSha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyFileSha256(file: File, expectedSha256: String): Boolean {
        if (!file.exists() || !isValidSha256Hex(expectedSha256)) return false
        val actual = file.inputStream().use { computeSha256Hex(it) }
        return MessageDigest.isEqual(
            actual.lowercase().toByteArray(Charsets.US_ASCII),
            expectedSha256.trim().lowercase().toByteArray(Charsets.US_ASCII)
        )
    }
}

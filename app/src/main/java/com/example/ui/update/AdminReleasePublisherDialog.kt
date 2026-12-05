package com.example.ui.update

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.screens.GradientPrimaryButton
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldActive
import com.example.update.AdminPublishState
import com.example.update.AppReleaseManifest
import com.example.update.InstalledAppInfo
import com.example.update.UpdateManifestUtils

@Composable
fun AdminReleasePublisherDialog(
    installedInfo: InstalledAppInfo,
    adminState: AdminPublishState,
    releaseHistory: List<AppReleaseManifest>,
    defaultGithubUrlOrRepo: String,
    onDismiss: () -> Unit,
    onInspectApkUri: (Uri) -> Unit,
    onPublishToGitHubAndFirestore: (
        ownerRepo: String,
        githubToken: String,
        versionCode: Long,
        versionName: String,
        minSupportedCode: Long,
        mandatory: Boolean,
        releaseNotes: String
    ) -> Unit,
    onPublishManualUrlToFirestore: (
        versionCode: Long,
        versionName: String,
        minSupportedCode: Long,
        mandatory: Boolean,
        releaseNotes: String,
        apkUrl: String,
        sha256: String,
        fileSizeBytes: Long,
        ownerRepo: String
    ) -> Unit,
    onExportVersionJson: (AppReleaseManifest) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val picked = adminState.pickedApk

    var versionCodeText by remember(picked?.versionCode) {
        mutableStateOf((picked?.versionCode ?: (installedInfo.versionCode + 1)).toString())
    }
    var versionNameText by remember(picked?.versionName) {
        mutableStateOf(picked?.versionName?.ifBlank { "1.1.0" } ?: "1.1.0")
    }
    var minSupportedText by remember { mutableStateOf("1") }
    var mandatory by remember { mutableStateOf(false) }
    var releaseNotes by remember { mutableStateOf("• Performance improvements\n• Bug fixes and studio upgrades") }

    var ownerRepo by remember(defaultGithubUrlOrRepo) {
        val extracted = Regex("github\\.com/([^/]+/[^/]+)").find(defaultGithubUrlOrRepo)?.groupValues?.getOrNull(1)
            ?: defaultGithubUrlOrRepo.takeIf { it.contains('/') && !it.startsWith("http") }.orEmpty()
        mutableStateOf(extracted)
    }
    var githubToken by remember { mutableStateOf("") }
    var manualApkUrl by remember(adminState.publishedApkUrl) {
        mutableStateOf(adminState.publishedApkUrl)
    }
    var manualSha256 by remember(picked?.sha256) {
        mutableStateOf(picked?.sha256.orEmpty())
    }
    var manualSizeText by remember(picked?.fileSizeBytes) {
        mutableStateOf((picked?.fileSizeBytes ?: 0L).toString())
    }

    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onInspectApkUri(uri)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Admin OTA Release Publisher", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "App ID: ${installedInfo.packageName} • Current v${installedInfo.versionName} (${installedInfo.versionCode})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close admin publisher")
                    }
                }

                // Step 1: Select Signed APK
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Inspect Signed Release APK", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Select your signed .apk to automatically verify applicationId, signing certificate match, versionCode, and SHA-256.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                            enabled = !adminState.isInspecting && !adminState.isPublishing,
                            modifier = Modifier.fillMaxWidth().testTag("admin_pick_apk_button")
                        ) {
                            Icon(Icons.Rounded.Android, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (picked == null) "Select Signed .APK File" else "Selected: ${picked.fileName}")
                        }

                        if (adminState.isInspecting) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Computing SHA-256 & inspecting APK signature...")
                            }
                        }

                        if (picked != null) {
                            val certOk = picked.packageMatches && picked.signingCertMatches && picked.inspectionError == null
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (certOk) EmeraldActive.copy(alpha = 0.14f) else AmberWarning.copy(alpha = 0.14f)
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (certOk) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = if (certOk) EmeraldActive else AmberWarning,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (certOk) "Package ID & Signing Cert Match Installed App ✓"
                                            else picked.inspectionError ?: "Warning: Package ID or Signing Cert mismatch!",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (certOk) EmeraldActive else AmberWarning
                                        )
                                    }
                                    Text(
                                        text = "Size: ${"%.2f".format(picked.fileSizeBytes / (1024f * 1024f))} MB • SHA-256: ${picked.sha256}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                // Step 2: Version Metadata & Release Notes
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("2. Version Metadata & Release Notes", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = versionCodeText,
                                onValueChange = { versionCodeText = it.filter(Char::isDigit) },
                                label = { Text("versionCode") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("admin_version_code_input")
                            )
                            OutlinedTextField(
                                value = versionNameText,
                                onValueChange = { versionNameText = it },
                                label = { Text("versionName") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("admin_version_name_input")
                            )
                            OutlinedTextField(
                                value = minSupportedText,
                                onValueChange = { minSupportedText = it.filter(Char::isDigit) },
                                label = { Text("minCode") },
                                singleLine = true,
                                modifier = Modifier.weight(0.8f)
                            )
                        }
                        OutlinedTextField(
                            value = releaseNotes,
                            onValueChange = { releaseNotes = it },
                            label = { Text("Release Notes (shown to all users)") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("admin_release_notes_input")
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Force Critical Security Update", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Hides 'Later' button so users must update before continuing.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = mandatory, onCheckedChange = { mandatory = it })
                        }
                    }
                }

                // Step 3: Publish via GitHub Releases (Free) + Firebase Firestore Notification
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("3. Publish Free via GitHub Releases & Firestore", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = ownerRepo,
                            onValueChange = { ownerRepo = it },
                            label = { Text("GitHub Repository (owner/repo)") },
                            placeholder = { Text("e.g., myuser/ai-video-studio") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = githubToken,
                            onValueChange = { githubToken = it },
                            label = { Text("Optional GitHub Token (for direct APK + version.json upload)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (picked != null && githubToken.isNotBlank() && ownerRepo.contains('/')) {
                            GradientPrimaryButton(
                                text = if (adminState.isPublishing) "Uploading & Publishing..." else "Upload APK to GitHub & Notify All Users",
                                icon = Icons.Rounded.CloudUpload,
                                enabled = !adminState.isPublishing,
                                modifier = Modifier.fillMaxWidth().testTag("admin_github_publish_button")
                            ) {
                                onPublishToGitHubAndFirestore(
                                    ownerRepo,
                                    githubToken,
                                    versionCodeText.toLongOrNull() ?: (installedInfo.versionCode + 1),
                                    versionNameText,
                                    minSupportedText.toLongOrNull() ?: 1L,
                                    mandatory,
                                    releaseNotes
                                )
                            }
                        }

                        Text("Or paste an already-uploaded GitHub Releases HTTPS APK URL:", style = MaterialTheme.typography.labelLarge)
                        OutlinedTextField(
                            value = manualApkUrl,
                            onValueChange = { manualApkUrl = it },
                            label = { Text("Signed APK HTTPS URL") },
                            placeholder = { Text("https://github.com/user/repo/releases/download/v1.1.0/app.apk") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("admin_apk_url_input")
                        )
                        OutlinedTextField(
                            value = manualSha256,
                            onValueChange = { manualSha256 = it },
                            label = { Text("APK SHA-256 (64 hex chars)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("admin_sha256_input")
                        )

                        val previewManifest = AppReleaseManifest(
                            versionCode = versionCodeText.toLongOrNull() ?: (installedInfo.versionCode + 1),
                            versionName = versionNameText.ifBlank { "1.1.0" },
                            minSupportedVersionCode = minSupportedText.toLongOrNull() ?: 1L,
                            mandatory = mandatory,
                            releaseNotes = releaseNotes,
                            apkUrl = manualApkUrl.ifBlank {
                                if (ownerRepo.contains('/')) "https://github.com/${ownerRepo.trim()}/releases/download/v$versionNameText/AI-Video-Studio-v$versionNameText.apk" else ""
                            },
                            sha256 = manualSha256,
                            fileSizeBytes = manualSizeText.toLongOrNull() ?: 1024L,
                            githubOwnerRepo = ownerRepo
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(UpdateManifestUtils.buildVersionJsonString(previewManifest)))
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy JSON")
                            }
                            OutlinedButton(
                                onClick = { onExportVersionJson(previewManifest) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save version.json")
                            }
                        }

                        GradientPrimaryButton(
                            text = if (adminState.isPublishing) "Publishing..." else "Publish Live Update to All Users",
                            icon = Icons.Rounded.Publish,
                            enabled = !adminState.isPublishing,
                            modifier = Modifier.fillMaxWidth().testTag("admin_publish_live_button")
                        ) {
                            onPublishManualUrlToFirestore(
                                previewManifest.versionCode,
                                previewManifest.versionName,
                                previewManifest.minSupportedVersionCode,
                                previewManifest.mandatory,
                                previewManifest.releaseNotes,
                                manualApkUrl,
                                manualSha256,
                                manualSizeText.toLongOrNull() ?: 0L,
                                ownerRepo
                            )
                        }
                    }
                }

                if (adminState.errorMessage != null || adminState.statusMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (adminState.errorMessage != null)
                            MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        else EmeraldActive.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = adminState.errorMessage ?: adminState.statusMessage.orEmpty(),
                            color = if (adminState.errorMessage != null) MaterialTheme.colorScheme.error else EmeraldActive,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (releaseHistory.isNotEmpty()) {
                    Text("Published Releases Archive (${releaseHistory.size})", style = MaterialTheme.typography.titleMedium)
                    releaseHistory.take(5).forEach { rel ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "v${rel.versionName} (${rel.versionCode})" + if (rel.mandatory) " • MANDATORY" else "",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = rel.releaseNotes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

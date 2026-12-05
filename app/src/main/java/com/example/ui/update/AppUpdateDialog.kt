package com.example.ui.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.screens.GradientPrimaryButton
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldActive
import com.example.update.UpdateAvailability
import com.example.update.UpdateDownloadState
import java.io.File

@Composable
fun AppUpdatePromptDialog(
    update: UpdateAvailability.UpdateAvailable,
    downloadState: UpdateDownloadState,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (File) -> Unit,
    onOpenInstallPermissionSettings: () -> Unit
) {
    val manifest = update.manifest
    val isDownloading = downloadState is UpdateDownloadState.Downloading ||
        downloadState is UpdateDownloadState.VerifyingIntegrity

    Dialog(
        onDismissRequest = {
            if (!update.isForced && !isDownloading) onLater()
        },
        properties = DialogProperties(
            dismissOnBackPress = !update.isForced && !isDownloading,
            dismissOnClickOutside = !update.isForced && !isDownloading,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (update.isForced) AmberWarning else MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(8.dp)
                .testTag("app_update_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        if (update.isForced) AmberWarning else MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.secondary
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (update.isForced) Icons.Rounded.Security else Icons.Rounded.SystemUpdate,
                            contentDescription = "App update icon",
                            tint = Color.White
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (update.isForced) "Critical Update Required" else "Update Available",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Source: ${update.sourceLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                // Current vs Latest version comparison card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Column {
                            Text("Installed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "v${update.currentVersionName} (${update.currentVersionCode})",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.testTag("update_current_version")
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "to",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Latest Release", style = MaterialTheme.typography.labelMedium, color = EmeraldActive)
                            Text(
                                text = "v${manifest.versionName} (${manifest.versionCode})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldActive,
                                modifier = Modifier.testTag("update_latest_version")
                            )
                        }
                    }
                }

                // Release Notes
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Release Notes", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = manifest.releaseNotes.ifBlank { "Performance, stability, and AI rendering improvements." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("update_release_notes")
                        )
                    }
                }

                // Integrity & Size Transparency
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    val mbText = if (manifest.fileSizeBytes > 0) {
                        "${"%.1f".format(manifest.fileSizeBytes / (1024f * 1024f))} MB • "
                    } else ""
                    Text(
                        text = "${mbText}SHA-256: ${manifest.sha256.take(16)}...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Download / Verify / Install Progress Section
                when (downloadState) {
                    is UpdateDownloadState.Idle -> Unit
                    is UpdateDownloadState.Downloading -> {
                        val pct = (downloadState.progress * 100).toInt().coerceIn(0, 100)
                        val dlMb = downloadState.bytesDownloaded / (1024f * 1024f)
                        val totMb = downloadState.totalBytes / (1024f * 1024f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Downloading APK over HTTPS...", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = if (totMb > 0f) "$pct% (${"%.1f".format(dlMb)} / ${"%.1f".format(totMb)} MB)" else "${"%.1f".format(dlMb)} MB",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            LinearProgressIndicator(
                                progress = { downloadState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                    is UpdateDownloadState.VerifyingIntegrity -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Verifying SHA-256 integrity & signature...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is UpdateDownloadState.ReadyToInstall -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldActive.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, EmeraldActive.copy(alpha = 0.4f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldActive)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "APK verified cleanly via SHA-256! Tap Install Update to launch Android's official Package Installer.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                    is UpdateDownloadState.PermissionRequired -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AmberWarning.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(downloadState.message, style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = onOpenInstallPermissionSettings) {
                                        Text("Allow in Settings")
                                    }
                                    Button(onClick = { onInstallApk(downloadState.apkFile) }) {
                                        Text("Install Now")
                                    }
                                }
                            }
                        }
                    }
                    is UpdateDownloadState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(downloadState.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                // Action Buttons: Update Now & Later (Later hidden on critical forced updates)
                when (downloadState) {
                    is UpdateDownloadState.Downloading -> {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Cancel Download")
                        }
                    }
                    is UpdateDownloadState.ReadyToInstall -> {
                        GradientPrimaryButton(
                            text = "Install Update (Android Installer)",
                            icon = Icons.Rounded.InstallMobile,
                            modifier = Modifier.fillMaxWidth().testTag("update_install_button")
                        ) {
                            onInstallApk(downloadState.apkFile)
                        }
                        if (!update.isForced) {
                            TextButton(
                                onClick = onLater,
                                modifier = Modifier.fillMaxWidth().testTag("update_later_button")
                            ) {
                                Text("Later")
                            }
                        }
                    }
                    else -> {
                        GradientPrimaryButton(
                            text = if (downloadState is UpdateDownloadState.Error) "Retry Update Now" else "Update Now",
                            icon = Icons.Rounded.SystemUpdate,
                            enabled = downloadState !is UpdateDownloadState.VerifyingIntegrity,
                            modifier = Modifier.fillMaxWidth().testTag("update_now_button")
                        ) {
                            onUpdateNow()
                        }
                        if (!update.isForced) {
                            TextButton(
                                onClick = onLater,
                                modifier = Modifier.fillMaxWidth().testTag("update_later_button")
                            ) {
                                Text("Later")
                            }
                        } else {
                            Text(
                                text = "Critical security update: your current build must be updated to continue safely.",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberWarning
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateAvailableSlimBanner(
    update: UpdateAvailability.UpdateAvailable,
    onOpenUpdateDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Update v${update.manifest.versionName} Available",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Installed v${update.currentVersionName} -> v${update.manifest.versionName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onOpenUpdateDialog,
                modifier = Modifier.testTag("banner_update_now_button")
            ) {
                Text("Update")
            }
        }
    }
}

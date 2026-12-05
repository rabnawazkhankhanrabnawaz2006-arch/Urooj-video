package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.UiStrings
import com.example.data.ProjectStatus
import com.example.data.ProjectType
import com.example.data.UserProfile
import com.example.data.VideoProject
import com.example.ui.EngineCapabilityStatus
import com.example.ui.UiState
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldActive
import com.example.ui.update.UpdateAvailableSlimBanner
import com.example.update.UpdateAvailability
import java.io.File

data class StudioToolShortcut(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun DashboardScreen(
    strings: UiStrings,
    profileState: UiState<UserProfile?>,
    projectsState: UiState<List<VideoProject>>,
    localStorageBytes: Long,
    capabilities: List<EngineCapabilityStatus>,
    updateAvailability: UpdateAvailability? = null,
    onOpenUpdateDialog: () -> Unit = {},
    onOpenCreateTab: (Int) -> Unit,
    onOpenScriptVoiceTab: (Int) -> Unit,
    onOpenEditor: (VideoProject?) -> Unit,
    onOpenLibrary: () -> Unit,
    onPlayProject: (VideoProject) -> Unit,
    modifier: Modifier = Modifier
) {
    val projects = (projectsState as? UiState.Success)?.data.orEmpty()
    val profile = (profileState as? UiState.Success)?.data
    val completedCount = projects.count { it.status == ProjectStatus.COMPLETED.name }
    val processingCount = projects.count {
        it.status == ProjectStatus.GENERATING_SCRIPT.name ||
            it.status == ProjectStatus.GENERATING_SCENES.name ||
            it.status == ProjectStatus.RENDERING_VIDEO.name
    }

    val quotaBytes = (profile?.storageQuotaBytes ?: 2_147_483_648L).coerceAtLeast(1L)
    val usedMb = localStorageBytes / (1024f * 1024f)
    val quotaGb = quotaBytes / (1024f * 1024f * 1024f)
    val storageFraction = (localStorageBytes.toFloat() / quotaBytes.toFloat()).coerceIn(0f, 1f)

    val tools = listOf(
        StudioToolShortcut(strings.generateVideo, "Multi-scene storyboard + MP4", Icons.Rounded.AutoAwesome, MaterialTheme.colorScheme.primary, "tool_text_to_video") { onOpenCreateTab(0) },
        StudioToolShortcut(strings.imageToVideo, "Gallery photos to motion film", Icons.Rounded.Image, MaterialTheme.colorScheme.secondary, "tool_image_to_video") { onOpenCreateTab(1) },
        StudioToolShortcut("Long Video", "5–30 min chaptered pipelines", Icons.Rounded.Timelapse, MaterialTheme.colorScheme.tertiary, "tool_long_video") { onOpenCreateTab(2) },
        StudioToolShortcut(strings.aiScript, "YouTube, Docs & Islamic scripts", Icons.Rounded.Description, MaterialTheme.colorScheme.primary, "tool_ai_script") { onOpenScriptVoiceTab(0) },
        StudioToolShortcut(strings.aiVoice, "Urdu, Arabic, Hindi & English", Icons.Rounded.GraphicEq, MaterialTheme.colorScheme.secondary, "tool_ai_voice") { onOpenScriptVoiceTab(1) },
        StudioToolShortcut("Thumbnails", "AI cover art & cutout lab", Icons.Rounded.PhotoSizeSelectLarge, MaterialTheme.colorScheme.tertiary, "tool_thumbnails") { onOpenScriptVoiceTab(2) },
        StudioToolShortcut(strings.navEditor, "Trim, merge, filters & captions", Icons.Rounded.Tune, MaterialTheme.colorScheme.primary, "tool_editor") { onOpenEditor(projects.firstOrNull()) }
    )

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier.fillMaxSize()
    ) {
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_studio_hero_1796475789077),
                        contentDescription = "Urooj Video Maker banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Column(
                        verticalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .padding(18.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Welcome back, ${profile?.displayName?.ifBlank { "Creator" } ?: "Creator"}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Text(
                                    text = strings.appTitle,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }

                        GradientPrimaryButton(
                            text = "Start New Video Project",
                            icon = Icons.Rounded.MovieCreation,
                            modifier = Modifier.testTag("dashboard_new_video_button")
                        ) {
                            onOpenCreateTab(0)
                        }
                    }
                }
            }
        }

        if (updateAvailability is UpdateAvailability.UpdateAvailable) {
            item {
                UpdateAvailableSlimBanner(
                    update = updateAvailability,
                    onOpenUpdateDialog = onOpenUpdateDialog
                )
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                StatTile(
                    label = strings.totalProjects,
                    value = projects.size.toString(),
                    icon = Icons.Rounded.MovieCreation,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = strings.completedVideos,
                    value = completedCount.toString(),
                    icon = Icons.Rounded.CheckCircle,
                    accent = EmeraldActive,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = strings.processingJobs,
                    value = processingCount.toString(),
                    icon = Icons.Rounded.HourglassTop,
                    accent = AmberWarning,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Storage,
                                contentDescription = strings.storageUsed,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.storageUsed, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "${"%.1f".format(usedMb)} MB / ${"%.1f".format(quotaGb)} GB",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { storageFraction.coerceAtLeast(0.02f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.tertiary,
                        trackColor = MaterialTheme.colorScheme.surface
                    )
                }
            }
        }

        item {
            Text(
                text = strings.quickActions,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(tools) { tool ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .width(156.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = tool.onClick)
                            .testTag(tool.testTag)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(tool.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = tool.icon,
                                    contentDescription = tool.title,
                                    tint = tool.accent
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = tool.subtitle,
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

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = strings.recentProjects,
                    style = MaterialTheme.typography.titleLarge
                )
                TextButton(onClick = onOpenLibrary) {
                    Text("View All")
                }
            }

            when (projectsState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = projectsState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    if (projects.isEmpty()) {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_empty_timeline_1796475788635),
                                    contentDescription = "Empty studio timeline",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(80.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text("No projects yet", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Generate your first AI script, storyboard, or MP4 video from the Create tab.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            projects.take(4).forEach { project ->
                                RecentProjectRow(
                                    project = project,
                                    onPlay = { onPlayProject(project) },
                                    onOpenEditor = { onOpenEditor(project) }
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = strings.serviceStatusTitle,
                        style = MaterialTheme.typography.titleLarge
                    )
                    capabilities.forEach { cap ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cap.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    cap.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (cap.isActive) EmeraldActive.copy(alpha = 0.16f) else AmberWarning.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = cap.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (cap.isActive) EmeraldActive else AmberWarning,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentProjectRow(
    project: VideoProject,
    onPlay: () -> Unit,
    onOpenEditor: () -> Unit
) {
    val hasVideo = project.localVideoPath.isNotBlank() && File(project.localVideoPath).exists()
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenEditor)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (project.localThumbnailPath.isNotBlank() && File(project.localThumbnailPath).exists()) {
                    AsyncImage(
                        model = File(project.localThumbnailPath),
                        contentDescription = project.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MovieCreation,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${ProjectType.fromRaw(project.projectType).label} • ${project.aspectRatio} • ${formatDurationSec(project.renderedDurationSec)}/${formatDurationSec(project.targetDurationSec)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (hasVideo) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onPlay)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play ${project.title}",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

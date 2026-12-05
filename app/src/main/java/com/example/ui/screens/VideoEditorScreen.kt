package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.RangeSlider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.AspectRatioOption
import com.example.data.ColorFilter
import com.example.data.ExportResolution
import com.example.data.TransitionType
import com.example.data.VideoProject
import com.example.data.VideoScene
import com.example.ui.StudioJobState
import com.example.ui.VoiceUiState
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoEditorScreen(
    projects: List<VideoProject>,
    selectedProject: VideoProject?,
    scenes: List<VideoScene>,
    voiceState: VoiceUiState,
    jobState: StudioJobState,
    is4kSupported: Boolean,
    onSelectProject: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    onRenderEditor: (
        project: VideoProject?,
        scenes: List<VideoScene>,
        pickedImages: List<Uri>,
        aspectRatio: AspectRatioOption,
        resolution: ExportResolution,
        colorFilter: ColorFilter,
        transition: TransitionType,
        subtitleEnabled: Boolean,
        customCaption: String,
        textOverlay: String,
        speedMultiplier: Float,
        trimStartSec: Int,
        trimEndSec: Int,
        audioFilePath: String,
        audioUri: Uri?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val pickedImages = remember { mutableStateListOf<Uri>() }
    var pickedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var attachSynthesizedVoice by remember { mutableStateOf(voiceState.synthesizedPath != null) }

    var selectedAspect by remember(selectedProject?.id) {
        mutableStateOf(AspectRatioOption.fromRatio(selectedProject?.aspectRatio ?: "16:9"))
    }
    var selectedResolution by remember(selectedProject?.id) {
        mutableStateOf(ExportResolution.fromLabel(selectedProject?.resolution ?: "1080p"))
    }
    var selectedFilter by remember(selectedProject?.id) {
        mutableStateOf(ColorFilter.fromLabel(selectedProject?.filterName ?: "Natural"))
    }
    var selectedTransition by remember { mutableStateOf(TransitionType.CROSSFADE) }
    var subtitlesEnabled by remember(selectedProject?.id) {
        mutableStateOf(selectedProject?.subtitleEnabled ?: true)
    }
    var customCaption by remember { mutableStateOf("") }
    var textOverlay by remember { mutableStateOf("") }
    var speedMultiplier by remember { mutableFloatStateOf(1.0f) }

    val rawTotalSec = (scenes.filter { it.localImagePath.isNotBlank() }.sumOf { it.durationSec.toInt() } +
        pickedImages.size * 5).coerceAtLeast(1)
    var trimStartSec by remember(rawTotalSec) { mutableIntStateOf(0) }
    var trimEndSec by remember(rawTotalSec) { mutableIntStateOf(rawTotalSec) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(8)
    ) { uris ->
        if (uris.isNotEmpty()) pickedImages.addAll(uris)
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pickedAudioUri = uri
            attachSynthesizedVoice = false
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize()
    ) {
        item {
            Text("Studio Video Editor", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Trim & merge clips, apply transitions, filters, AI voiceovers, text overlays, and export MP4.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (projects.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    projects.take(10).forEach { proj ->
                        FilterChip(
                            selected = selectedProject?.id == proj.id,
                            onClick = { onSelectProject(proj.id) },
                            label = { Text(proj.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }
        }

        // Video Monitor Card
        item {
            val playablePath = selectedProject?.localVideoPath?.takeIf { it.isNotBlank() && File(it).exists() }
                ?: jobState.lastRenderedVideoPath?.takeIf { it.isNotBlank() && File(it).exists() }
            val previewThumb = selectedProject?.localThumbnailPath?.takeIf { it.isNotBlank() && File(it).exists() }
                ?: scenes.firstOrNull { it.localImagePath.isNotBlank() }?.localImagePath

            Card(
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    if (previewThumb != null && File(previewThumb).exists()) {
                        AsyncImage(
                            model = File(previewThumb),
                            contentDescription = "Editor monitor preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (pickedImages.isNotEmpty()) {
                        AsyncImage(
                            model = pickedImages.first(),
                            contentDescription = "Picked image preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.25f),
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.78f)
                                    )
                                )
                            )
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (playablePath != null) {
                            Button(
                                onClick = {
                                    onPlayVideo(playablePath, selectedProject?.title ?: "Studio Mix")
                                },
                                modifier = Modifier.testTag("editor_play_monitor_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Preview Rendered MP4")
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.MovieCreation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Monitor Ready • ${scenes.count { it.localImagePath.isNotBlank() } + pickedImages.size} clips",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        // Timeline Clips Track
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Timeline Track (${rawTotalSec}s)", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = {
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.testTag("editor_add_clips_button")
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Merge Clips")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            val readyScenes = scenes.filter { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
            if (readyScenes.isEmpty() && pickedImages.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Select a project above or tap Merge Clips to add images to the timeline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(readyScenes) { idx, scene ->
                        TimelineClipTile(
                            model = File(scene.localImagePath),
                            label = "S${idx + 1} • ${scene.durationSec}s"
                        )
                    }
                    itemsIndexed(pickedImages) { idx, uri ->
                        TimelineClipTile(
                            model = uri,
                            label = "Clip ${idx + 1} • 5s"
                        )
                    }
                }
            }
        }

        // Trim & Speed Controls
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Trim Window: ${trimStartSec}s – ${trimEndSec}s (of ${rawTotalSec}s)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (rawTotalSec > 1) {
                        RangeSlider(
                            value = trimStartSec.toFloat()..trimEndSec.toFloat(),
                            onValueChange = { range ->
                                trimStartSec = range.start.toInt().coerceIn(0, rawTotalSec - 1)
                                trimEndSec = range.endInclusive.toInt().coerceIn(trimStartSec + 1, rawTotalSec)
                            },
                            valueRange = 0f..rawTotalSec.toFloat()
                        )
                    }

                    Text("Playback Speed: ${speedMultiplier}x", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            FilterChip(
                                selected = speedMultiplier == spd,
                                onClick = { speedMultiplier = spd },
                                label = { Text("${spd}x") }
                            )
                        }
                    }

                    Text("Clip Transition", style = MaterialTheme.typography.titleMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        TransitionType.entries.forEach { t ->
                            FilterChip(
                                selected = selectedTransition == t,
                                onClick = { selectedTransition = t },
                                label = { Text(t.label) }
                            )
                        }
                    }

                    Text("Cinematic Color Filter", style = MaterialTheme.typography.titleMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        ColorFilter.entries.forEach { f ->
                            FilterChip(
                                selected = selectedFilter == f,
                                onClick = { selectedFilter = f },
                                label = { Text(f.label) }
                            )
                        }
                    }
                }
            }
        }

        // Audio, Subtitles, Text Overlay & Export Format
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Audio Track (Voiceover / Background Music)", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (voiceState.synthesizedPath != null) {
                            FilterChip(
                                selected = attachSynthesizedVoice,
                                onClick = {
                                    attachSynthesizedVoice = !attachSynthesizedVoice
                                    if (attachSynthesizedVoice) pickedAudioUri = null
                                },
                                leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Synthesized Voice (${voiceState.synthesizedDurationSec}s)") }
                            )
                        }
                        OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (pickedAudioUri != null) "Music/Audio Attached" else "Pick Music/Audio")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Burned-in Subtitles", style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(checked = subtitlesEnabled, onCheckedChange = { subtitlesEnabled = it })
                    }

                    if (subtitlesEnabled) {
                        OutlinedTextField(
                            value = customCaption,
                            onValueChange = { customCaption = it },
                            label = { Text("Custom Subtitle Override (blank uses scene captions)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = textOverlay,
                        onValueChange = { textOverlay = it },
                        label = { Text("Top Badge / Text Overlay") },
                        placeholder = { Text("e.g., Urooj Video Maker • Episode 1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Export Aspect Ratio & Resolution", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectRatioOption.entries.forEach { ar ->
                            FilterChip(selected = selectedAspect == ar, onClick = { selectedAspect = ar }, label = { Text(ar.ratio) })
                        }
                        ExportResolution.entries.forEach { res ->
                            val label = if (res == ExportResolution.UHD_4K && !is4kSupported) "4K (1080p fallback)" else res.label
                            FilterChip(selected = selectedResolution == res, onClick = { selectedResolution = res }, label = { Text(label) })
                        }
                    }
                }
            }
        }

        item {
            val activeAudioPath = when {
                attachSynthesizedVoice && voiceState.synthesizedPath != null -> voiceState.synthesizedPath
                selectedProject?.localAudioPath?.isNotBlank() == true -> selectedProject.localAudioPath
                else -> ""
            }
            GradientPrimaryButton(
                text = if (jobState.isRunning) "Rendering Timeline..." else "Export Edited MP4",
                icon = Icons.Rounded.Tune,
                enabled = !jobState.isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_export_button")
            ) {
                onRenderEditor(
                    selectedProject,
                    scenes,
                    pickedImages.toList(),
                    selectedAspect,
                    selectedResolution,
                    selectedFilter,
                    selectedTransition,
                    subtitlesEnabled,
                    customCaption,
                    textOverlay,
                    speedMultiplier,
                    trimStartSec,
                    trimEndSec,
                    activeAudioPath,
                    pickedAudioUri
                )
            }
        }
    }
}

@Composable
private fun TimelineClipTile(model: Any, label: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(96.dp)
    ) {
        AsyncImage(
            model = model,
            contentDescription = label,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

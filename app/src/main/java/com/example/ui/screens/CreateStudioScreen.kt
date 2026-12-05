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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.AspectRatioOption
import com.example.data.CameraMotion
import com.example.data.ColorFilter
import com.example.data.ExportResolution
import com.example.data.PlatformPreset
import com.example.data.SceneStatus
import com.example.data.VideoProject
import com.example.data.VideoScene
import com.example.data.VisualStyle
import com.example.ui.StudioJobState
import com.example.ui.UiState
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldActive
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateStudioScreen(
    initialTab: Int,
    jobState: StudioJobState,
    activeProject: VideoProject?,
    activeScenes: List<VideoScene>,
    suggestionsState: UiState<List<String>>,
    customEndpoint: String,
    onLoadSuggestions: (VisualStyle) -> Unit,
    onStartTextToVideo: (
        prompt: String,
        style: VisualStyle,
        aspect: AspectRatioOption,
        preset: PlatformPreset,
        resolution: ExportResolution,
        durationSec: Int,
        sceneCount: Int,
        characterBible: String,
        voiceLang: String,
        voiceGender: String,
        includeVoice: Boolean,
        subtitles: Boolean,
        filter: ColorFilter
    ) -> Unit,
    onRegenerateScene: (VideoProject, VideoScene) -> Unit,
    onStartImageToVideo: (
        title: String,
        uris: List<Uri>,
        motionsDesc: List<String>,
        cameraMotions: List<CameraMotion>,
        style: VisualStyle,
        aspect: AspectRatioOption,
        resolution: ExportResolution,
        secondsPerImage: Int,
        aiVariations: Boolean,
        filter: ColorFilter
    ) -> Unit,
    onDispatchCloudWorker: (VideoProject) -> Unit,
    onOpenInEditor: (VideoProject) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    val tabs = listOf("Text to Video", "Image to Video", "Long Video")

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("create_tab_$index")
                )
            }
        }

        when (selectedTab) {
            0 -> TextToVideoTab(
                jobState = jobState,
                activeProject = activeProject,
                activeScenes = activeScenes,
                suggestionsState = suggestionsState,
                onLoadSuggestions = onLoadSuggestions,
                onStart = onStartTextToVideo,
                onRegenerateScene = onRegenerateScene,
                onOpenInEditor = onOpenInEditor,
                onPlayVideo = onPlayVideo
            )
            1 -> ImageToVideoTab(
                jobState = jobState,
                onStart = onStartImageToVideo
            )
            2 -> LongVideoTab(
                jobState = jobState,
                activeProject = activeProject,
                activeScenes = activeScenes,
                customEndpoint = customEndpoint,
                onStart = onStartTextToVideo,
                onRegenerateScene = onRegenerateScene,
                onDispatchCloudWorker = onDispatchCloudWorker,
                onOpenInEditor = onOpenInEditor,
                onPlayVideo = onPlayVideo
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextToVideoTab(
    jobState: StudioJobState,
    activeProject: VideoProject?,
    activeScenes: List<VideoScene>,
    suggestionsState: UiState<List<String>>,
    onLoadSuggestions: (VisualStyle) -> Unit,
    onStart: (
        String, VisualStyle, AspectRatioOption, PlatformPreset, ExportResolution,
        Int, Int, String, String, String, Boolean, Boolean, ColorFilter
    ) -> Unit,
    onRegenerateScene: (VideoProject, VideoScene) -> Unit,
    onOpenInEditor: (VideoProject) -> Unit,
    onPlayVideo: (String, String) -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    var characterBible by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf(VisualStyle.CINEMATIC) }
    var selectedPreset by remember { mutableStateOf(PlatformPreset.YOUTUBE) }
    var selectedAspect by remember { mutableStateOf(AspectRatioOption.LANDSCAPE_16_9) }
    var selectedResolution by remember { mutableStateOf(ExportResolution.FHD_1080P) }
    var durationSec by remember { mutableIntStateOf(24) }
    var sceneCount by remember { mutableIntStateOf(4) }
    var includeVoice by remember { mutableStateOf(true) }
    var voiceLang by remember { mutableStateOf("en-US") }
    var voiceGender by remember { mutableStateOf("Female") }
    var subtitlesEnabled by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf(ColorFilter.TEAL_ORANGE) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Describe your video scene or story") },
                placeholder = { Text("e.g., A lone astronaut walking across glowing purple crystal dunes at dusk...") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("t2v_prompt_input")
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onLoadSuggestions(selectedStyle) },
                    modifier = Modifier.testTag("t2v_suggestions_button")
                ) {
                    Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("AI Prompt Ideas")
                }
                Text(
                    text = "${prompt.length}/4000",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when (suggestionsState) {
                is UiState.Loading -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                is UiState.Error -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = suggestionsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                is UiState.Success -> {
                    if (suggestionsState.data.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestionsState.data.forEach { idea ->
                                FilterChip(
                                    selected = false,
                                    onClick = { prompt = idea },
                                    label = {
                                        Text(idea, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Visual Style", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                VisualStyle.entries.forEach { style ->
                    FilterChip(
                        selected = selectedStyle == style,
                        onClick = { selectedStyle = style },
                        label = { Text(style.label) }
                    )
                }
            }
        }

        item {
            Text("Platform Preset & Aspect Ratio", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PlatformPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = {
                            selectedPreset = preset
                            selectedAspect = preset.defaultAspect
                        },
                        label = { Text("${preset.label} (${preset.defaultAspect.ratio})") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AspectRatioOption.entries.forEach { aspect ->
                    FilterChip(
                        selected = selectedAspect == aspect,
                        onClick = { selectedAspect = aspect },
                        label = { Text(aspect.ratio) }
                    )
                }
                ExportResolution.entries.forEach { res ->
                    FilterChip(
                        selected = selectedResolution == res,
                        onClick = { selectedResolution = res },
                        label = { Text(res.label) }
                    )
                }
            }
        }

        item {
            Text("Duration (${durationSec}s) & Connected Scenes ($sceneCount)", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 24, 30, 45, 60).forEach { sec ->
                    FilterChip(
                        selected = durationSec == sec,
                        onClick = { durationSec = sec },
                        label = { Text("${sec}s") }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 4, 6, 8).forEach { cnt ->
                    FilterChip(
                        selected = sceneCount == cnt,
                        onClick = { sceneCount = cnt },
                        label = { Text("$cnt Scenes") }
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = characterBible,
                onValueChange = { characterBible = it },
                label = { Text("Character & World Consistency Bible (optional)") },
                placeholder = { Text("Keep character outfit, face, and lighting identical across scenes...") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("AI Voiceover Narration", style = MaterialTheme.typography.titleMedium)
                        Switch(checked = includeVoice, onCheckedChange = { includeVoice = it })
                    }
                    if (includeVoice) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            listOf("en-US" to "English", "ur-PK" to "Urdu", "ar-SA" to "Arabic", "hi-IN" to "Hindi", "es-ES" to "Spanish").forEach { (code, name) ->
                                FilterChip(
                                    selected = voiceLang == code,
                                    onClick = { voiceLang = code },
                                    label = { Text(name) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Female", "Male").forEach { g ->
                                FilterChip(selected = voiceGender == g, onClick = { voiceGender = g }, label = { Text(g) })
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Automatic Burned-in Subtitles", style = MaterialTheme.typography.titleMedium)
                        Switch(checked = subtitlesEnabled, onCheckedChange = { subtitlesEnabled = it })
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        ColorFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }
            }
        }

        item {
            GradientPrimaryButton(
                text = if (jobState.isRunning) "Generation Running..." else "Generate Multi-Scene AI Video",
                icon = Icons.Rounded.AutoAwesome,
                enabled = !jobState.isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("t2v_generate_button")
            ) {
                onStart(
                    prompt, selectedStyle, selectedAspect, selectedPreset, selectedResolution,
                    durationSec, sceneCount, characterBible, voiceLang, voiceGender,
                    includeVoice, subtitlesEnabled, selectedFilter
                )
            }
        }

        if (activeProject != null && activeScenes.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Storyboard Scenes (${activeScenes.size})",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    if (activeProject.localVideoPath.isNotBlank() && File(activeProject.localVideoPath).exists()) {
                        TextButton(onClick = { onPlayVideo(activeProject.localVideoPath, activeProject.title) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Play")
                        }
                    }
                    TextButton(onClick = { onOpenInEditor(activeProject) }) {
                        Text("Editor")
                    }
                }
            }
            itemsIndexed(activeScenes, key = { idx, s -> s.id.ifBlank { "scene_$idx" } }) { idx, scene ->
                ScenePreviewCard(
                    index = idx,
                    scene = scene,
                    isJobRunning = jobState.isRunning,
                    onRegenerate = { onRegenerateScene(activeProject, scene) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImageToVideoTab(
    jobState: StudioJobState,
    onStart: (
        String, List<Uri>, List<String>, List<CameraMotion>,
        VisualStyle, AspectRatioOption, ExportResolution, Int, Boolean, ColorFilter
    ) -> Unit
) {
    var title by remember { mutableStateOf("") }
    val selectedUris = remember { mutableStateListOf<Uri>() }
    val motionDescriptions = remember { mutableStateListOf<String>() }
    val cameraMotions = remember { mutableStateListOf<CameraMotion>() }
    var selectedStyle by remember { mutableStateOf(VisualStyle.CINEMATIC) }
    var selectedAspect by remember { mutableStateOf(AspectRatioOption.LANDSCAPE_16_9) }
    var selectedResolution by remember { mutableStateOf(ExportResolution.FHD_1080P) }
    var secondsPerImage by remember { mutableIntStateOf(4) }
    var aiContinuations by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(ColorFilter.NONE) }

    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8)
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedUris.clear()
            motionDescriptions.clear()
            cameraMotions.clear()
            uris.forEach { uri ->
                selectedUris.add(uri)
                motionDescriptions.add("Smooth cinematic camera drift")
                cameraMotions.add(CameraMotion.KEN_BURNS)
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Story Title") },
                placeholder = { Text("e.g., Sunset Mountains Motion Reel") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("i2v_pick_images_button")
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (selectedUris.isEmpty()) "Pick 1–8 Images from Gallery"
                    else "Selected ${selectedUris.size} Image(s) — Tap to Change"
                )
            }
        }

        itemsIndexed(selectedUris) { idx, uri ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = uri,
                            contentDescription = "Selected image ${idx + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Frame ${idx + 1}", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = motionDescriptions.getOrElse(idx) { "" },
                                onValueChange = { if (idx < motionDescriptions.size) motionDescriptions[idx] = it },
                                label = { Text("Motion description") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        CameraMotion.entries.forEach { motion ->
                            FilterChip(
                                selected = cameraMotions.getOrNull(idx) == motion,
                                onClick = { if (idx < cameraMotions.size) cameraMotions[idx] = motion },
                                label = { Text(motion.label) }
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Seconds per Image: ${secondsPerImage}s", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = secondsPerImage.toFloat(),
                        onValueChange = { secondsPerImage = it.toInt() },
                        valueRange = 2f..10f,
                        steps = 7
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Generate AI Continuation Frames", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Uses Gemini Nano Banana to synthesize next-angle shots matching each photo.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = aiContinuations, onCheckedChange = { aiContinuations = it })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectRatioOption.entries.forEach { ar ->
                            FilterChip(selected = selectedAspect == ar, onClick = { selectedAspect = ar }, label = { Text(ar.ratio) })
                        }
                        ExportResolution.entries.forEach { res ->
                            FilterChip(selected = selectedResolution == res, onClick = { selectedResolution = res }, label = { Text(res.label) })
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        ColorFilter.entries.forEach { f ->
                            FilterChip(selected = selectedFilter == f, onClick = { selectedFilter = f }, label = { Text(f.label) })
                        }
                    }
                }
            }
        }

        item {
            GradientPrimaryButton(
                text = if (jobState.isRunning) "Rendering Video..." else "Animate & Render MP4",
                icon = Icons.Rounded.Image,
                enabled = !jobState.isRunning && selectedUris.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("i2v_render_button")
            ) {
                onStart(
                    title,
                    selectedUris.toList(),
                    motionDescriptions.toList(),
                    cameraMotions.toList(),
                    selectedStyle,
                    selectedAspect,
                    selectedResolution,
                    secondsPerImage,
                    aiContinuations,
                    selectedFilter
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LongVideoTab(
    jobState: StudioJobState,
    activeProject: VideoProject?,
    activeScenes: List<VideoScene>,
    customEndpoint: String,
    onStart: (
        String, VisualStyle, AspectRatioOption, PlatformPreset, ExportResolution,
        Int, Int, String, String, String, Boolean, Boolean, ColorFilter
    ) -> Unit,
    onRegenerateScene: (VideoProject, VideoScene) -> Unit,
    onDispatchCloudWorker: (VideoProject) -> Unit,
    onOpenInEditor: (VideoProject) -> Unit,
    onPlayVideo: (String, String) -> Unit
) {
    var topic by remember { mutableStateOf("") }
    var targetMinutes by remember { mutableIntStateOf(5) }
    var sceneCount by remember { mutableIntStateOf(12) }
    var selectedStyle by remember { mutableStateOf(VisualStyle.DOCUMENTARY) }
    var languageCode by remember { mutableStateOf("en-US") }
    var voiceGender by remember { mutableStateOf("Male") }
    var characterBible by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = AmberWarning.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f))
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberWarning)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Honest Long-Form Pipeline (5–30 min)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Gemini divides your topic into multi-scene chapters with consistent character & environment continuity, TTS narration, and subtitles. On-device rendering builds an MP4 from the completed scenes and reports the exact actual rendered duration (never fakes a 30-min file). Connect an HTTPS Cloud Render Worker in Settings for server-side full-length encoding.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = topic,
                onValueChange = { topic = it },
                label = { Text("Long-Form Documentary / Story Topic") },
                placeholder = { Text("e.g., The Golden Age of Astronomy in Baghdad: Al-Khwarizmi to Ibn al-Haytham") },
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("long_video_topic_input")
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = characterBible,
                onValueChange = { characterBible = it },
                label = { Text("Recurring Characters & Setting Continuity") },
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Text("Target Runtime", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 20, 30).forEach { mins ->
                    FilterChip(
                        selected = targetMinutes == mins,
                        onClick = { targetMinutes = mins },
                        label = { Text("$mins min") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text("Scenes Batch Size", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(8, 12, 18, 24).forEach { cnt ->
                    FilterChip(
                        selected = sceneCount == cnt,
                        onClick = { sceneCount = cnt },
                        label = { Text("$cnt Scenes") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                VisualStyle.entries.forEach { s ->
                    FilterChip(selected = selectedStyle == s, onClick = { selectedStyle = s }, label = { Text(s.label) })
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf("en-US" to "English", "ur-PK" to "Urdu", "ar-SA" to "Arabic", "hi-IN" to "Hindi").forEach { (code, label) ->
                    FilterChip(selected = languageCode == code, onClick = { languageCode = code }, label = { Text(label) })
                }
                listOf("Male", "Female").forEach { g ->
                    FilterChip(selected = voiceGender == g, onClick = { voiceGender = g }, label = { Text(g) })
                }
            }
        }

        item {
            GradientPrimaryButton(
                text = if (jobState.isRunning) "Pipeline Running..." else "Launch $targetMinutes-Min Multi-Scene Job",
                icon = Icons.Rounded.Timelapse,
                enabled = !jobState.isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("long_video_start_button")
            ) {
                onStart(
                    topic, selectedStyle, AspectRatioOption.LANDSCAPE_16_9, PlatformPreset.YOUTUBE,
                    ExportResolution.FHD_1080P, targetMinutes * 60, sceneCount, characterBible,
                    languageCode, voiceGender, true, true, ColorFilter.NONE
                )
            }

            if (activeProject != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onDispatchCloudWorker(activeProject) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (customEndpoint.startsWith("https://")) "Dispatch to Cloud Render Worker"
                        else "Cloud Render Worker (Awaiting Endpoint in Settings)"
                    )
                }
            }
        }

        if (activeProject != null && activeScenes.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Timeline (${activeScenes.size} scenes) • ${formatDurationSec(activeProject.renderedDurationSec)} / ${formatDurationSec(activeProject.targetDurationSec)}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (activeProject.localVideoPath.isNotBlank() && File(activeProject.localVideoPath).exists()) {
                        TextButton(onClick = { onPlayVideo(activeProject.localVideoPath, activeProject.title) }) {
                            Text("Play")
                        }
                    }
                    TextButton(onClick = { onOpenInEditor(activeProject) }) {
                        Text("Editor")
                    }
                }
            }
            itemsIndexed(activeScenes, key = { idx, s -> s.id.ifBlank { "lscene_$idx" } }) { idx, scene ->
                ScenePreviewCard(
                    index = idx,
                    scene = scene,
                    isJobRunning = jobState.isRunning,
                    onRegenerate = { onRegenerateScene(activeProject, scene) }
                )
            }
        }
    }
}

@Composable
fun ScenePreviewCard(
    index: Int,
    scene: VideoScene,
    isJobRunning: Boolean,
    onRegenerate: () -> Unit
) {
    val status = SceneStatus.fromRaw(scene.status)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (scene.localImagePath.isNotBlank() && File(scene.localImagePath).exists()) {
                        AsyncImage(
                            model = File(scene.localImagePath),
                            contentDescription = scene.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (status == SceneStatus.GENERATING) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${index + 1}. ${scene.title}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = when (status) {
                                SceneStatus.READY -> EmeraldActive.copy(alpha = 0.16f)
                                SceneStatus.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                                else -> MaterialTheme.colorScheme.primaryContainer
                            }
                        ) {
                            Text(
                                text = status.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (status) {
                                    SceneStatus.READY -> EmeraldActive
                                    SceneStatus.FAILED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = scene.narrationText.ifBlank { scene.visualPrompt },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (scene.errorMessage.isNotBlank()) {
                        Text(
                            text = scene.errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${scene.durationSec}s • ${CameraMotion.fromRaw(scene.cameraMotion).label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                OutlinedButton(
                    onClick = onRegenerate,
                    enabled = !isJobRunning,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate scene", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Regenerate")
                }
            }
        }
    }
}

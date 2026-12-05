package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AspectRatioOption
import com.example.data.PlatformPreset
import com.example.data.ScriptCategory
import com.example.data.VideoProject
import com.example.data.VideoScene
import com.example.media.VoiceLanguageOption
import com.example.ui.StudioJobState
import com.example.ui.ThumbnailUiState
import com.example.ui.VoiceUiState

@Composable
fun ScriptAndVoiceScreen(
    initialTab: Int,
    jobState: StudioJobState,
    activeProject: VideoProject?,
    activeScenes: List<VideoScene>,
    voiceState: VoiceUiState,
    supportedVoiceLanguages: List<VoiceLanguageOption>,
    isSpeaking: Boolean,
    thumbnailState: ThumbnailUiState,
    onGenerateScript: (String, ScriptCategory, Int, String, Int) -> Unit,
    onOpenInEditor: (VideoProject) -> Unit,
    onUpdateVoiceConfig: (String?, String?, Float?, Float?) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onStopVoice: () -> Unit,
    onSynthesizeVoice: (String) -> Unit,
    onExportVoice: () -> Unit,
    onGenerateThumbnail: (String, String, PlatformPreset) -> Unit,
    onDecodeUri: (android.net.Uri) -> Bitmap?,
    onRemoveBackground: (Bitmap, AspectRatioOption) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var voiceScriptDraft by remember { mutableStateOf("") }
    val tabs = listOf("AI Script", "AI Voice", "Thumbnails")

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("script_voice_tab_$idx")
                )
            }
        }

        when (selectedTab) {
            0 -> ScriptWriterTab(
                jobState = jobState,
                activeProject = activeProject,
                activeScenes = activeScenes,
                onGenerateScript = onGenerateScript,
                onSendToVoice = { scriptText ->
                    voiceScriptDraft = scriptText
                    selectedTab = 1
                },
                onOpenInEditor = onOpenInEditor
            )
            1 -> VoiceStudioTab(
                initialText = voiceScriptDraft,
                voiceState = voiceState,
                supportedLanguages = supportedVoiceLanguages,
                isSpeaking = isSpeaking,
                onUpdateConfig = onUpdateVoiceConfig,
                onPreview = onPreviewVoice,
                onStop = onStopVoice,
                onSynthesize = onSynthesizeVoice,
                onExportDownloads = onExportVoice
            )
            2 -> ThumbnailAndCutoutTab(
                thumbnailState = thumbnailState,
                onGenerateThumbnail = onGenerateThumbnail,
                onDecodeUri = onDecodeUri,
                onRemoveBackground = onRemoveBackground
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScriptWriterTab(
    jobState: StudioJobState,
    activeProject: VideoProject?,
    activeScenes: List<VideoScene>,
    onGenerateScript: (String, ScriptCategory, Int, String, Int) -> Unit,
    onSendToVoice: (String) -> Unit,
    onOpenInEditor: (VideoProject) -> Unit
) {
    var topic by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ScriptCategory.YOUTUBE_STORY) }
    var targetMinutes by remember { mutableIntStateOf(3) }
    var languageCode by remember { mutableStateOf("en-US") }
    var sceneCount by remember { mutableIntStateOf(5) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Script Category", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ScriptCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat.label) }
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = topic,
                onValueChange = { topic = it },
                label = { Text("Video Topic or Message") },
                placeholder = { Text("e.g., Patience and Gratitude in Hard Times, or How Black Holes Bend Time") },
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("script_topic_input")
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf(1, 3, 5, 10, 20).forEach { mins ->
                    FilterChip(selected = targetMinutes == mins, onClick = { targetMinutes = mins }, label = { Text("$mins min") })
                }
                listOf(4, 6, 10, 14).forEach { cnt ->
                    FilterChip(selected = sceneCount == cnt, onClick = { sceneCount = cnt }, label = { Text("$cnt Scenes") })
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf("en-US" to "English", "ur-PK" to "Urdu", "ar-SA" to "Arabic", "hi-IN" to "Hindi", "es-ES" to "Spanish").forEach { (code, label) ->
                    FilterChip(selected = languageCode == code, onClick = { languageCode = code }, label = { Text(label) })
                }
            }
        }

        item {
            GradientPrimaryButton(
                text = if (jobState.isRunning) "Writing Script..." else "Generate Script & Scene Breakdown",
                icon = Icons.Rounded.Description,
                enabled = !jobState.isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("script_generate_button")
            ) {
                onGenerateScript(topic, category, targetMinutes, languageCode, sceneCount)
            }
        }

        if (activeProject != null && activeProject.scriptText.isNotBlank()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(activeProject.title, style = MaterialTheme.typography.titleLarge)
                        if (activeProject.characterBible.isNotBlank()) {
                            Text(
                                text = "Visual Continuity: ${activeProject.characterBible}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Text(
                            text = activeProject.scriptText,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onSendToVoice(activeProject.scriptText) }) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Voiceover")
                            }
                            OutlinedButton(onClick = { onOpenInEditor(activeProject) }) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Editor")
                            }
                        }
                    }
                }
            }

            itemsIndexed(activeScenes) { idx, scene ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Scene ${idx + 1}: ${scene.title} (${scene.durationSec}s)", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Visual: ${scene.visualPrompt}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Narration: ${scene.narrationText}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceStudioTab(
    initialText: String,
    voiceState: VoiceUiState,
    supportedLanguages: List<VoiceLanguageOption>,
    isSpeaking: Boolean,
    onUpdateConfig: (String?, String?, Float?, Float?) -> Unit,
    onPreview: (String) -> Unit,
    onStop: () -> Unit,
    onSynthesize: (String) -> Unit,
    onExportDownloads: () -> Unit
) {
    var text by remember(initialText) {
        mutableStateOf(initialText.ifBlank { "Welcome to Urooj Video Maker. Transform your ideas into cinema-grade narrated videos." })
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Voiceover Script Text") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_text_input")
            )
        }

        item {
            Text("Language (Urdu, Arabic, Hindi, English & more)", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                supportedLanguages.forEach { lang ->
                    FilterChip(
                        selected = voiceState.selectedLanguage == lang.tag,
                        onClick = { onUpdateConfig(lang.tag, null, null, null) },
                        label = { Text("${lang.nativeLabel} (${lang.tag})") }
                    )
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
                    Text("Voice Gender", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Female", "Male").forEach { gender ->
                            FilterChip(
                                selected = voiceState.selectedGender == gender,
                                onClick = { onUpdateConfig(null, gender, null, null) },
                                label = { Text(gender) }
                            )
                        }
                    }

                    Text("Speed: ${"%.2fx".format(voiceState.speed)}", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = voiceState.speed,
                        onValueChange = { onUpdateConfig(null, null, it, null) },
                        valueRange = 0.5f..2.0f
                    )

                    Text("Pitch: ${"%.2fx".format(voiceState.pitch)}", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = voiceState.pitch,
                        onValueChange = { onUpdateConfig(null, null, null, it) },
                        valueRange = 0.5f..1.5f
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { if (isSpeaking) onStop() else onPreview(text) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("voice_preview_button")
                ) {
                    Icon(if (isSpeaking) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSpeaking) "Stop Preview" else "Preview Voice")
                }

                GradientPrimaryButton(
                    text = if (voiceState.isSynthesizing) "Synthesizing..." else "Generate WAV",
                    icon = Icons.Rounded.GraphicEq,
                    enabled = !voiceState.isSynthesizing,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_synthesize_button")
                ) {
                    onSynthesize(text)
                }
            }
        }

        if (voiceState.errorMessage != null || voiceState.statusMessage != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (voiceState.errorMessage != null)
                            MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = voiceState.errorMessage ?: voiceState.statusMessage.orEmpty(),
                            color = if (voiceState.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        if (voiceState.synthesizedPath != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(onClick = onExportDownloads, modifier = Modifier.testTag("voice_export_button")) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Download WAV (${voiceState.synthesizedDurationSec}s)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThumbnailAndCutoutTab(
    thumbnailState: ThumbnailUiState,
    onGenerateThumbnail: (String, String, PlatformPreset) -> Unit,
    onDecodeUri: (android.net.Uri) -> Bitmap?,
    onRemoveBackground: (Bitmap, AspectRatioOption) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var concept by remember { mutableStateOf("") }
    var preset by remember { mutableStateOf(PlatformPreset.YOUTUBE) }
    var pickedCutoutBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedCutoutBitmap = onDecodeUri(uri)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("AI Thumbnail Generator", style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Video Title") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = concept,
                onValueChange = { concept = it },
                label = { Text("Thumbnail Visual Concept") },
                placeholder = { Text("e.g., Dramatic glowing portal opening over ancient desert ruins") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(PlatformPreset.YOUTUBE, PlatformPreset.TIKTOK, PlatformPreset.INSTAGRAM).forEach { p ->
                    FilterChip(
                        selected = preset == p,
                        onClick = { preset = p },
                        label = { Text("${p.label} ${p.defaultAspect.ratio}") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            GradientPrimaryButton(
                text = if (thumbnailState.isGenerating) "Generating Artwork..." else "Generate AI Thumbnail",
                icon = Icons.Rounded.PhotoSizeSelectLarge,
                enabled = !thumbnailState.isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thumbnail_generate_button")
            ) {
                onGenerateThumbnail(title, concept, preset)
            }
        }

        if (thumbnailState.isGenerating) {
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }

        if (thumbnailState.errorMessage != null) {
            item {
                Text(
                    text = thumbnailState.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (thumbnailState.thumbnailBitmap != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Image(
                        bitmap = thumbnailState.thumbnailBitmap.asImageBitmap(),
                        contentDescription = "Generated AI thumbnail",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("AI Background Removal Lab", style = MaterialTheme.typography.titleLarge)
            Text(
                "Pick any photo via Photo Picker to isolate the subject onto a clean dark studio backdrop.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick Photo")
                }
                Button(
                    onClick = {
                        val bmp = pickedCutoutBitmap ?: thumbnailState.thumbnailBitmap
                        if (bmp != null) onRemoveBackground(bmp, preset.defaultAspect)
                    },
                    enabled = !thumbnailState.isGenerating && (pickedCutoutBitmap != null || thumbnailState.thumbnailBitmap != null),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Remove BG")
                }
            }
        }

        if (thumbnailState.cutoutBitmap != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                ) {
                    Image(
                        bitmap = thumbnailState.cutoutBitmap.asImageBitmap(),
                        contentDescription = "Background removed subject cutout",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .background(MaterialTheme.colorScheme.background)
                    )
                }
            }
        }
    }
}

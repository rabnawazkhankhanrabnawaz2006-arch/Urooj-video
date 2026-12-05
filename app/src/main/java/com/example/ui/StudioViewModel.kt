package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiStudioService
import com.example.ai.GeneratedScenePlan
import com.example.core.StudioPreferences
import com.example.core.UserPreferencesRepository
import com.example.data.AspectRatioOption
import com.example.data.CameraMotion
import com.example.data.ColorFilter
import com.example.data.ExportResolution
import com.example.data.GenerationHistory
import com.example.data.PlatformPreset
import com.example.data.ProjectStatus
import com.example.data.ProjectType
import com.example.data.SceneStatus
import com.example.data.ScriptCategory
import com.example.data.StudioRepository
import com.example.data.TransitionType
import com.example.data.UserProfile
import com.example.data.VideoProject
import com.example.data.VideoScene
import com.example.data.VisualStyle
import com.example.media.CompositorClip
import com.example.media.VideoCompositorEngine
import com.example.media.VideoRenderRequest
import com.example.media.VoiceSynthesisEngine
import com.example.update.ADMIN_PUBLISHER_EMAIL
import com.example.update.AdminPublishState
import com.example.update.AppReleaseManifest
import com.example.update.AppUpdateManager
import com.example.update.GitHubReleasePublisher
import com.example.update.InstalledAppInfo
import com.example.update.UpdateAvailability
import com.example.update.UpdateDownloadState
import com.example.update.UpdateManifestUtils
import com.example.update.UpdateNotificationHelper
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "StudioViewModel"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class StudioJobState(
    val isRunning: Boolean = false,
    val title: String = "",
    val phaseLabel: String = "",
    val progress: Float = 0f,
    val activeProjectId: String? = null,
    val errorMessage: String? = null,
    val completedMessage: String? = null,
    val lastRenderedVideoPath: String? = null,
    val lastRenderedDurationSec: Int = 0,
    val lastTargetDurationSec: Int = 0
)

data class VoiceUiState(
    val selectedLanguage: String = "en-US",
    val selectedGender: String = "Female",
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val isSynthesizing: Boolean = false,
    val synthesizedPath: String? = null,
    val synthesizedDurationSec: Int = 0,
    val synthesizedBytes: Long = 0L,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

data class ThumbnailUiState(
    val isGenerating: Boolean = false,
    val thumbnailBitmap: Bitmap? = null,
    val cutoutBitmap: Bitmap? = null,
    val savedThumbnailPath: String? = null,
    val errorMessage: String? = null
)

data class EngineCapabilityStatus(
    val name: String,
    val description: String,
    val isActive: Boolean,
    val badge: String
)

class StudioViewModel(
    private val appContext: Context,
    private val repository: StudioRepository,
    private val aiService: AiStudioService,
    val voiceEngine: VoiceSynthesisEngine,
    val compositor: VideoCompositorEngine,
    private val prefsRepo: UserPreferencesRepository,
    val updateManager: AppUpdateManager,
    private val releasePublisher: GitHubReleasePublisher,
    private val currentUserId: String,
    currentUser: FirebaseUser?
) : ViewModel() {

    private var activeGenerationJob: Job? = null
    private var updateDownloadJob: Job? = null

    val installedAppInfo: InstalledAppInfo = updateManager.getInstalledAppInfo()

    val isCurrentUserAdmin: Boolean = currentUser?.email?.equals(ADMIN_PUBLISHER_EMAIL, ignoreCase = true) == true &&
        currentUser.isEmailVerified

    val preferences: StateFlow<StudioPreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), StudioPreferences())

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load profile"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val projectsState: StateFlow<UiState<List<VideoProject>>> = repository.observeProjects(currentUserId)
        .map<List<VideoProject>, UiState<List<VideoProject>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load projects"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val historyState: StateFlow<UiState<List<GenerationHistory>>> = repository.observeHistory(currentUserId)
        .map<List<GenerationHistory>, UiState<List<GenerationHistory>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load history"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    private val activeReleaseManifest: StateFlow<AppReleaseManifest?> = repository.observeActiveReleaseManifest()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val releaseHistoryState: StateFlow<List<AppReleaseManifest>> = repository.observeReleaseHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activeScenesState: StateFlow<List<VideoScene>> = _selectedProjectId
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(emptyList())
            else repository.observeScenes(currentUserId, pid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Scene observation error", firestoreError ?: error)
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _jobState = MutableStateFlow(StudioJobState())
    val jobState: StateFlow<StudioJobState> = _jobState.asStateFlow()

    private val _suggestionsState = MutableStateFlow<UiState<List<String>>>(UiState.Success(emptyList()))
    val suggestionsState: StateFlow<UiState<List<String>>> = _suggestionsState.asStateFlow()

    private val _voiceState = MutableStateFlow(VoiceUiState())
    val voiceState: StateFlow<VoiceUiState> = _voiceState.asStateFlow()

    private val _thumbnailState = MutableStateFlow(ThumbnailUiState())
    val thumbnailState: StateFlow<ThumbnailUiState> = _thumbnailState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _localStorageBytes = MutableStateFlow(compositor.computeStudioStorageBytes())
    val localStorageBytes: StateFlow<Long> = _localStorageBytes.asStateFlow()

    private val _updateAvailability = MutableStateFlow<UpdateAvailability?>(null)
    val updateAvailability: StateFlow<UpdateAvailability?> = _updateAvailability.asStateFlow()

    private val _isCheckingUpdates = MutableStateFlow(false)
    val isCheckingUpdates: StateFlow<Boolean> = _isCheckingUpdates.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private val _updateDownloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val updateDownloadState: StateFlow<UpdateDownloadState> = _updateDownloadState.asStateFlow()

    private val _adminPublishState = MutableStateFlow(AdminPublishState())
    val adminPublishState: StateFlow<AdminPublishState> = _adminPublishState.asStateFlow()

    init {
        UpdateNotificationHelper.ensureChannel(appContext)
        if (currentUser != null) {
            viewModelScope.launch {
                val prefs = prefsRepo.preferences.first()
                repository.ensureUserProfile(currentUser, prefs.uiLanguage, prefs.darkThemeEnabled)
                syncStorageMetric()
            }
        }
        // Live real-time listener on Firestore manifest + GitHub version.json config changes
        viewModelScope.launch {
            combine(
                activeReleaseManifest,
                prefsRepo.preferences.map { it.githubVersionJsonUrl }.distinctUntilChanged()
            ) { manifest, ghUrl ->
                manifest to ghUrl
            }.collect { (manifest, ghUrl) ->
                evaluateAndNotifyUpdate(manifest, ghUrl, manual = false)
            }
        }
        // Periodic background check while app is active (every 6 hours)
        viewModelScope.launch {
            while (isActive) {
                delay(6 * 3_600_000L)
                checkForUpdatesNow(manual = false)
            }
        }
    }

    fun getEngineCapabilities(customEndpoint: String): List<EngineCapabilityStatus> {
        val supports4k = compositor.is4kEncodingSupported()
        return listOf(
            EngineCapabilityStatus(
                name = "Gemini Script & Storyboard AI",
                description = "Firebase AI Logic (gemini-4-hydrogen + 3.5-flash-lite failover)",
                isActive = true,
                badge = "ACTIVE"
            ),
            EngineCapabilityStatus(
                name = "AI Scene Image, Thumbnail & Cutout",
                description = "Firebase AI Logic (gemini-nano-banana-2.1 • requires Blaze quota)",
                isActive = true,
                badge = "ACTIVE"
            ),
            EngineCapabilityStatus(
                name = "Multi-Scene MP4 Compositor & Editor",
                description = if (supports4k) "Hardware H.264/AAC (720p, 1080p, 4K)" else "Hardware H.264/AAC (720p, 1080p • 4K unsupported on device)",
                isActive = true,
                badge = "ACTIVE"
            ),
            EngineCapabilityStatus(
                name = "AI Multi-Language Voice Studio",
                description = "Android Neural TextToSpeech (Urdu, Arabic, Hindi, English + WAV export)",
                isActive = voiceEngine.isReady.value,
                badge = if (voiceEngine.isReady.value) "ACTIVE" else "INIT"
            ),
            EngineCapabilityStatus(
                name = "Cloud Auth & Firestore Sync",
                description = "Google Sign-In + Cloud Firestore project & history sync",
                isActive = true,
                badge = "ACTIVE"
            ),
            EngineCapabilityStatus(
                name = "Free OTA App Update Engine",
                description = "GitHub Releases version.json + Firestore live push + SHA-256 verification",
                isActive = true,
                badge = "ACTIVE"
            ),
            EngineCapabilityStatus(
                name = "Firebase Storage Cloud Media Upload",
                description = "Local workspace + MediaStore Movies/Downloads active; cloud bucket upload requires manual Firebase Console setup",
                isActive = false,
                badge = "LOCAL EXPORT"
            ),
            EngineCapabilityStatus(
                name = "Remote Long-Form Cloud Video Worker",
                description = if (customEndpoint.startsWith("https://")) "Connected: $customEndpoint" else "Optional HTTPS endpoint not configured in Settings",
                isActive = customEndpoint.startsWith("https://"),
                badge = if (customEndpoint.startsWith("https://")) "ACTIVE" else "AWAITING API"
            )
        )
    }

    fun selectProject(projectId: String?) {
        _selectedProjectId.value = projectId
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun clearJobBanner() {
        _jobState.value = _jobState.value.copy(errorMessage = null, completedMessage = null)
    }

    fun cancelActiveJob() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _jobState.value = _jobState.value.copy(
            isRunning = false,
            phaseLabel = "Cancelled by user",
            errorMessage = "Job cancelled."
        )
    }

    fun loadPromptSuggestions(style: VisualStyle) {
        viewModelScope.launch {
            _suggestionsState.value = UiState.Loading
            aiService.generatePromptSuggestions(style.label)
                .onSuccess { list -> _suggestionsState.value = UiState.Success(list) }
                .onFailure { err ->
                    _suggestionsState.value = UiState.Error(err.localizedMessage ?: "Failed to load suggestions.")
                }
        }
    }

    fun startTextToVideoGeneration(
        prompt: String,
        style: VisualStyle,
        aspectRatio: AspectRatioOption,
        platformPreset: PlatformPreset,
        resolution: ExportResolution,
        targetDurationSec: Int,
        sceneCount: Int,
        characterBible: String,
        voiceLanguage: String,
        voiceGender: String,
        includeVoiceover: Boolean,
        subtitleEnabled: Boolean,
        colorFilter: ColorFilter
    ) {
        if (prompt.isBlank()) {
            _snackbarMessage.value = "Please describe the video scene or story prompt."
            return
        }
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            var projectId: String? = null
            try {
                _jobState.value = StudioJobState(
                    isRunning = true,
                    title = "Generating AI Video",
                    phaseLabel = "Creating storyboard with Gemini...",
                    progress = 0.08f
                )

                val blueprintResult = aiService.generateVideoBlueprint(
                    prompt = prompt,
                    style = style,
                    targetDurationSec = targetDurationSec,
                    sceneCount = sceneCount,
                    languageCode = voiceLanguage,
                    existingCharacterBible = characterBible
                ) { partial ->
                    _jobState.value = _jobState.value.copy(phaseLabel = partial)
                }

                val blueprint = blueprintResult.getOrElse { err ->
                    _jobState.value = _jobState.value.copy(
                        isRunning = false,
                        errorMessage = err.localizedMessage ?: "Storyboard generation failed."
                    )
                    return@launch
                }

                val newProject = VideoProject(
                    title = blueprint.title,
                    projectType = if (targetDurationSec >= 300) ProjectType.LONG_VIDEO.name else ProjectType.TEXT_TO_VIDEO.name,
                    status = ProjectStatus.GENERATING_SCENES.name,
                    prompt = prompt,
                    visualStyle = style.label,
                    aspectRatio = aspectRatio.ratio,
                    platformPreset = platformPreset.label,
                    resolution = resolution.label,
                    targetDurationSec = targetDurationSec.toLong(),
                    characterBible = blueprint.characterBible,
                    scriptText = blueprint.fullScript,
                    voiceLanguage = voiceLanguage,
                    voiceGender = voiceGender,
                    subtitleEnabled = subtitleEnabled,
                    filterName = colorFilter.label,
                    sceneCount = blueprint.scenes.size.toLong(),
                    progressPercent = 15L
                )

                projectId = repository.createProject(newProject).getOrElse { err ->
                    _jobState.value = _jobState.value.copy(
                        isRunning = false,
                        errorMessage = "Firestore save failed: ${err.localizedMessage}"
                    )
                    return@launch
                }
                _selectedProjectId.value = projectId
                _jobState.value = _jobState.value.copy(activeProjectId = projectId)

                val sceneModels = blueprint.scenes.mapIndexed { idx, plan ->
                    plan.toVideoScene(currentUserId, projectId, idx.toLong())
                }
                val sceneIds = repository.replaceScenes(projectId, sceneModels).getOrElse { err ->
                    _jobState.value = _jobState.value.copy(
                        isRunning = false,
                        errorMessage = "Failed saving scenes: ${err.localizedMessage}"
                    )
                    return@launch
                }

                val readyClips = mutableListOf<CompositorClip>()
                var firstThumbPath = ""
                var completedCount = 0

                for (i in blueprint.scenes.indices) {
                    val sceneId = sceneIds.getOrNull(i) ?: continue
                    val plan = blueprint.scenes[i]
                    val pct = 0.2f + (0.55f * (i.toFloat() / blueprint.scenes.size.coerceAtLeast(1)))
                    _jobState.value = _jobState.value.copy(
                        phaseLabel = "Generating artwork for Scene ${i + 1}/${blueprint.scenes.size}: ${plan.title}",
                        progress = pct
                    )
                    repository.updateSceneFields(projectId, sceneId, mapOf("status" to SceneStatus.GENERATING.name))

                    val imgResult = aiService.generateSceneImage(
                        visualPrompt = plan.visualPrompt,
                        characterBible = blueprint.characterBible,
                        style = style,
                        aspectRatio = aspectRatio
                    )

                    val bmp = imgResult.getOrNull()
                    if (bmp != null) {
                        val imgFile = compositor.saveBitmapToStudioFile(bmp, "scenes", "scene_${projectId}_$i")
                        if (firstThumbPath.isEmpty()) {
                            firstThumbPath = imgFile.absolutePath
                        }
                        completedCount++
                        repository.updateSceneFields(
                            projectId,
                            sceneId,
                            mapOf(
                                "status" to SceneStatus.READY.name,
                                "localImagePath" to imgFile.absolutePath,
                                "errorMessage" to ""
                            )
                        )
                        readyClips.add(
                            CompositorClip(
                                imagePath = imgFile.absolutePath,
                                durationSec = plan.durationSec,
                                cameraMotion = plan.cameraMotion,
                                transitionType = plan.transitionType,
                                subtitleText = plan.subtitleText.ifBlank { plan.narrationText }
                            )
                        )
                        bmp.recycle()
                    } else {
                        val errMsg = imgResult.exceptionOrNull()?.localizedMessage ?: "Scene image failed."
                        repository.updateSceneFields(
                            projectId,
                            sceneId,
                            mapOf(
                                "status" to SceneStatus.FAILED.name,
                                "errorMessage" to errMsg.take(500)
                            )
                        )
                    }

                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "completedScenes" to completedCount.toLong(),
                            "progressPercent" to (pct * 100).toLong().coerceIn(0L, 95L),
                            "localThumbnailPath" to firstThumbPath
                        )
                    )
                }

                if (readyClips.isEmpty()) {
                    val failMsg = "No scene images could be generated. Check Firebase Blaze quota / App Check and retry."
                    repository.updateProjectFields(
                        projectId,
                        mapOf("status" to ProjectStatus.FAILED.name, "errorMessage" to failMsg)
                    )
                    _jobState.value = _jobState.value.copy(isRunning = false, errorMessage = failMsg)
                    return@launch
                }

                var audioPath = ""
                if (includeVoiceover && blueprint.fullScript.isNotBlank()) {
                    _jobState.value = _jobState.value.copy(
                        phaseLabel = "Synthesizing AI voiceover ($voiceLanguage)...",
                        progress = 0.78f
                    )
                    val synth = voiceEngine.synthesizeToWav(
                        text = blueprint.fullScript,
                        languageTag = voiceLanguage,
                        gender = voiceGender,
                        speed = _voiceState.value.speed,
                        pitch = _voiceState.value.pitch,
                        outputNamePrefix = "proj_$projectId"
                    )
                    synth.onSuccess { res ->
                        audioPath = res.file.absolutePath
                    }
                }

                _jobState.value = _jobState.value.copy(
                    phaseLabel = "Encoding ${resolution.label} MP4...",
                    progress = 0.85f
                )
                repository.updateProjectFields(
                    projectId,
                    mapOf("status" to ProjectStatus.RENDERING_VIDEO.name, "localAudioPath" to audioPath)
                )

                val renderResult = compositor.renderMp4(
                    VideoRenderRequest(
                        title = blueprint.title,
                        clips = readyClips,
                        aspectRatio = aspectRatio,
                        resolution = resolution,
                        colorFilter = colorFilter,
                        subtitleEnabled = subtitleEnabled,
                        audioFilePath = audioPath
                    )
                ) { frac, label ->
                    _jobState.value = _jobState.value.copy(
                        progress = 0.85f + frac * 0.14f,
                        phaseLabel = label
                    )
                }

                renderResult.onSuccess { out ->
                    repository.updateProjectFields(
                        projectId,
                        mapOf(
                            "status" to ProjectStatus.COMPLETED.name,
                            "renderedDurationSec" to out.renderedDurationSec.toLong(),
                            "progressPercent" to 100L,
                            "localVideoPath" to out.file.absolutePath,
                            "localAudioPath" to audioPath,
                            "localThumbnailPath" to firstThumbPath,
                            "errorMessage" to out.resolutionNote.take(500)
                        )
                    )
                    repository.recordHistory(
                        GenerationHistory(
                            projectId = projectId,
                            actionType = "VIDEO_EXPORT",
                            title = blueprint.title,
                            detail = "${readyClips.size} scenes • ${out.width}x${out.height} • ${out.renderedDurationSec}s" +
                                if (out.resolutionNote.isNotBlank()) " (${out.resolutionNote})" else "",
                            status = "SUCCESS",
                            outputFormat = "MP4 ${resolution.label}",
                            durationSec = out.renderedDurationSec.toLong(),
                            fileSizeBytes = out.fileSizeBytes,
                            localOutputPath = out.file.absolutePath
                        )
                    )
                    syncStorageMetric()
                    val durationNotice = if (out.renderedDurationSec < targetDurationSec) {
                        "Rendered ${out.renderedDurationSec}s MP4 (${readyClips.size} scenes). Target was ${targetDurationSec}s — add or extend scenes in Editor to match full length."
                    } else {
                        "Rendered ${out.renderedDurationSec}s MP4 (${out.width}x${out.height})!"
                    }
                    _jobState.value = _jobState.value.copy(
                        isRunning = false,
                        progress = 1f,
                        phaseLabel = "Completed",
                        completedMessage = durationNotice,
                        lastRenderedVideoPath = out.file.absolutePath,
                        lastRenderedDurationSec = out.renderedDurationSec,
                        lastTargetDurationSec = targetDurationSec
                    )
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: "MP4 encoding failed."
                    repository.updateProjectFields(
                        projectId,
                        mapOf("status" to ProjectStatus.FAILED.name, "errorMessage" to msg.take(500))
                    )
                    _jobState.value = _jobState.value.copy(isRunning = false, errorMessage = msg)
                }
            } catch (e: CancellationException) {
                if (projectId != null) {
                    repository.updateProjectFields(
                        projectId,
                        mapOf("status" to ProjectStatus.FAILED.name, "errorMessage" to "Job cancelled.")
                    )
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Text-to-video pipeline error", e)
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    errorMessage = e.localizedMessage ?: "Generation failed."
                )
            }
        }
    }

    fun regenerateSingleScene(project: VideoProject, scene: VideoScene) {
        viewModelScope.launch {
            _jobState.value = StudioJobState(
                isRunning = true,
                title = "Regenerating Scene",
                phaseLabel = "Rendering artwork for ${scene.title}...",
                progress = 0.4f,
                activeProjectId = project.id
            )
            repository.updateSceneFields(project.id, scene.id, mapOf("status" to SceneStatus.GENERATING.name))
            val result = aiService.generateSceneImage(
                visualPrompt = scene.visualPrompt,
                characterBible = project.characterBible,
                style = VisualStyle.fromLabel(project.visualStyle),
                aspectRatio = AspectRatioOption.fromRatio(project.aspectRatio)
            )
            result.onSuccess { bmp ->
                val file = compositor.saveBitmapToStudioFile(bmp, "scenes", "regen_${project.id}_${scene.orderIndex}")
                repository.updateSceneFields(
                    project.id,
                    scene.id,
                    mapOf(
                        "status" to SceneStatus.READY.name,
                        "localImagePath" to file.absolutePath,
                        "errorMessage" to ""
                    )
                )
                syncStorageMetric()
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    progress = 1f,
                    completedMessage = "Regenerated ${scene.title}! Re-render in Editor to update MP4."
                )
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Failed to regenerate scene."
                repository.updateSceneFields(
                    project.id,
                    scene.id,
                    mapOf("status" to SceneStatus.FAILED.name, "errorMessage" to msg.take(500))
                )
                _jobState.value = _jobState.value.copy(isRunning = false, errorMessage = msg)
            }
        }
    }

    fun startImageToVideo(
        title: String,
        imageUris: List<Uri>,
        motionDescriptions: List<String>,
        cameraMotions: List<CameraMotion>,
        style: VisualStyle,
        aspectRatio: AspectRatioOption,
        resolution: ExportResolution,
        secondsPerImage: Int,
        generateAiVariations: Boolean,
        colorFilter: ColorFilter
    ) {
        if (imageUris.isEmpty()) {
            _snackbarMessage.value = "Select at least one image from your gallery."
            return
        }
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            _jobState.value = StudioJobState(
                isRunning = true,
                title = "Image to Video",
                phaseLabel = "Preparing ${imageUris.size} source image(s)...",
                progress = 0.1f
            )
            val safeTitle = title.trim().ifEmpty { "Image Story ${System.currentTimeMillis() % 1000}" }
            val projectId = repository.createProject(
                VideoProject(
                    title = safeTitle,
                    projectType = ProjectType.IMAGE_TO_VIDEO.name,
                    status = ProjectStatus.GENERATING_SCENES.name,
                    prompt = motionDescriptions.joinToString(" | ").take(4000),
                    visualStyle = style.label,
                    aspectRatio = aspectRatio.ratio,
                    resolution = resolution.label,
                    targetDurationSec = (imageUris.size * secondsPerImage).toLong(),
                    sceneCount = imageUris.size.toLong(),
                    filterName = colorFilter.label
                )
            ).getOrElse { err ->
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    errorMessage = err.localizedMessage ?: "Failed creating project."
                )
                return@launch
            }
            _selectedProjectId.value = projectId

            val clips = mutableListOf<CompositorClip>()
            val scenes = mutableListOf<VideoScene>()
            var thumbPath = ""

            for (idx in imageUris.indices) {
                val uri = imageUris[idx]
                val motionDesc = motionDescriptions.getOrElse(idx) { "Smooth cinematic camera motion" }
                val motion = cameraMotions.getOrElse(idx) { CameraMotion.KEN_BURNS }
                val sourceBmp = compositor.decodeScaledBitmapFromUri(uri, 1280)
                if (sourceBmp == null) continue

                val savedOriginal = compositor.saveBitmapToStudioFile(sourceBmp, "scenes", "i2v_src_${projectId}_$idx")
                if (thumbPath.isEmpty()) thumbPath = savedOriginal.absolutePath

                scenes.add(
                    VideoScene(
                        userId = currentUserId,
                        projectId = projectId,
                        orderIndex = scenes.size.toLong(),
                        title = "Frame ${idx + 1}",
                        visualPrompt = motionDesc,
                        subtitleText = "",
                        cameraMotion = motion.name,
                        transitionType = TransitionType.CROSSFADE.name,
                        durationSec = secondsPerImage.toLong(),
                        status = SceneStatus.READY.name,
                        localImagePath = savedOriginal.absolutePath
                    )
                )
                clips.add(
                    CompositorClip(
                        imagePath = savedOriginal.absolutePath,
                        durationSec = secondsPerImage,
                        cameraMotion = motion,
                        transitionType = TransitionType.CROSSFADE,
                        subtitleText = ""
                    )
                )

                if (generateAiVariations) {
                    _jobState.value = _jobState.value.copy(
                        phaseLabel = "Generating AI continuation frame ${idx + 1}/${imageUris.size}...",
                        progress = 0.25f + 0.45f * (idx + 1f) / imageUris.size
                    )
                    aiService.generateImageFromReference(
                        referenceBitmap = sourceBmp,
                        motionInstruction = motionDesc,
                        style = style,
                        aspectRatio = aspectRatio
                    ).onSuccess { aiBmp ->
                        val savedAi = compositor.saveBitmapToStudioFile(aiBmp, "scenes", "i2v_ai_${projectId}_$idx")
                        aiBmp.recycle()
                        scenes.add(
                            VideoScene(
                                userId = currentUserId,
                                projectId = projectId,
                                orderIndex = scenes.size.toLong(),
                                title = "AI Continuation ${idx + 1}",
                                visualPrompt = motionDesc,
                                cameraMotion = CameraMotion.ZOOM_IN.name,
                                transitionType = TransitionType.CROSSFADE.name,
                                durationSec = secondsPerImage.toLong(),
                                status = SceneStatus.READY.name,
                                localImagePath = savedAi.absolutePath
                            )
                        )
                        clips.add(
                            CompositorClip(
                                imagePath = savedAi.absolutePath,
                                durationSec = secondsPerImage,
                                cameraMotion = CameraMotion.ZOOM_IN,
                                transitionType = TransitionType.CROSSFADE,
                                subtitleText = ""
                            )
                        )
                    }.onFailure { err ->
                        _snackbarMessage.value = "AI continuation skipped for frame ${idx + 1}: ${err.localizedMessage}"
                    }
                }
                sourceBmp.recycle()
            }

            if (clips.isEmpty()) {
                _jobState.value = _jobState.value.copy(isRunning = false, errorMessage = "Unable to decode selected images.")
                return@launch
            }

            repository.replaceScenes(projectId, scenes)
            _jobState.value = _jobState.value.copy(phaseLabel = "Rendering MP4...", progress = 0.78f)
            val renderOut = compositor.renderMp4(
                VideoRenderRequest(
                    title = safeTitle,
                    clips = clips,
                    aspectRatio = aspectRatio,
                    resolution = resolution,
                    colorFilter = colorFilter,
                    subtitleEnabled = false
                )
            ) { f, label ->
                _jobState.value = _jobState.value.copy(progress = 0.78f + f * 0.22f, phaseLabel = label)
            }

            renderOut.onSuccess { out ->
                repository.updateProjectFields(
                    projectId,
                    mapOf(
                        "status" to ProjectStatus.COMPLETED.name,
                        "sceneCount" to scenes.size.toLong(),
                        "completedScenes" to scenes.size.toLong(),
                        "renderedDurationSec" to out.renderedDurationSec.toLong(),
                        "progressPercent" to 100L,
                        "localVideoPath" to out.file.absolutePath,
                        "localThumbnailPath" to thumbPath
                    )
                )
                repository.recordHistory(
                    GenerationHistory(
                        projectId = projectId,
                        actionType = "VIDEO_EXPORT",
                        title = safeTitle,
                        detail = "Image-to-Video • ${clips.size} clips • ${out.renderedDurationSec}s",
                        status = "SUCCESS",
                        outputFormat = "MP4 ${resolution.label}",
                        durationSec = out.renderedDurationSec.toLong(),
                        fileSizeBytes = out.fileSizeBytes,
                        localOutputPath = out.file.absolutePath
                    )
                )
                syncStorageMetric()
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    progress = 1f,
                    completedMessage = "Image-to-Video rendered (${out.renderedDurationSec}s MP4)!",
                    lastRenderedVideoPath = out.file.absolutePath,
                    lastRenderedDurationSec = out.renderedDurationSec
                )
            }.onFailure { err ->
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    errorMessage = err.localizedMessage ?: "Failed rendering Image-to-Video."
                )
            }
        }
    }

    fun generateScriptProject(
        topic: String,
        category: ScriptCategory,
        targetMinutes: Int,
        languageCode: String,
        sceneCount: Int
    ) {
        if (topic.isBlank()) {
            _snackbarMessage.value = "Enter a topic for the AI Script Writer."
            return
        }
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            _jobState.value = StudioJobState(
                isRunning = true,
                title = "Writing ${category.label} Script",
                phaseLabel = "Connecting to Gemini...",
                progress = 0.2f
            )
            val result = aiService.generateScript(
                topic = topic,
                category = category,
                targetMinutes = targetMinutes,
                languageCode = languageCode,
                sceneCount = sceneCount
            ) { msg ->
                _jobState.value = _jobState.value.copy(phaseLabel = msg, progress = 0.55f)
            }

            result.onSuccess { script ->
                val projectId = repository.createProject(
                    VideoProject(
                        title = script.title,
                        projectType = ProjectType.SCRIPT_ONLY.name,
                        status = ProjectStatus.COMPLETED.name,
                        prompt = topic,
                        visualStyle = VisualStyle.DOCUMENTARY.label,
                        targetDurationSec = (targetMinutes * 60).toLong(),
                        characterBible = script.characterBible,
                        scriptText = script.fullScript,
                        voiceLanguage = languageCode,
                        sceneCount = script.scenes.size.toLong(),
                        progressPercent = 100L
                    )
                ).getOrNull()

                if (projectId != null) {
                    _selectedProjectId.value = projectId
                    val sceneModels = script.scenes.mapIndexed { idx, plan ->
                        plan.toVideoScene(currentUserId, projectId, idx.toLong())
                    }
                    repository.replaceScenes(projectId, sceneModels)
                    repository.recordHistory(
                        GenerationHistory(
                            projectId = projectId,
                            actionType = "SCRIPT_GEN",
                            title = script.title,
                            detail = "${category.label} • ${script.scenes.size} scenes",
                            status = "SUCCESS",
                            outputFormat = "SCRIPT",
                            durationSec = (targetMinutes * 60).toLong()
                        )
                    )
                }
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    progress = 1f,
                    activeProjectId = projectId,
                    completedMessage = "Script & ${script.scenes.size} scenes saved to Library!"
                )
            }.onFailure { err ->
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    errorMessage = err.localizedMessage ?: "Script generation failed."
                )
            }
        }
    }

    fun updateVoiceConfig(language: String? = null, gender: String? = null, speed: Float? = null, pitch: Float? = null) {
        val current = _voiceState.value
        _voiceState.value = current.copy(
            selectedLanguage = language ?: current.selectedLanguage,
            selectedGender = gender ?: current.selectedGender,
            speed = speed ?: current.speed,
            pitch = pitch ?: current.pitch
        )
    }

    fun previewVoice(text: String) {
        val v = _voiceState.value
        val warning = voiceEngine.speakPreview(text, v.selectedLanguage, v.selectedGender, v.speed, v.pitch)
        if (warning != null) {
            _voiceState.value = v.copy(statusMessage = warning, errorMessage = null)
        } else {
            _voiceState.value = v.copy(statusMessage = "Playing live voice preview...", errorMessage = null)
        }
    }

    fun synthesizeVoiceToFile(text: String) {
        if (text.isBlank()) {
            _voiceState.value = _voiceState.value.copy(errorMessage = "Enter text to generate speech audio.")
            return
        }
        viewModelScope.launch {
            val v = _voiceState.value
            _voiceState.value = v.copy(isSynthesizing = true, errorMessage = null, statusMessage = "Synthesizing WAV...")
            val result = voiceEngine.synthesizeToWav(
                text = text,
                languageTag = v.selectedLanguage,
                gender = v.selectedGender,
                speed = v.speed,
                pitch = v.pitch
            )
            result.onSuccess { audio ->
                repository.recordHistory(
                    GenerationHistory(
                        actionType = "VOICE_SYNTH",
                        title = "AI Voiceover (${v.selectedLanguage} • ${v.selectedGender})",
                        detail = "${audio.durationSec}s WAV • ${audio.fileSizeBytes / 1024} KB",
                        status = "SUCCESS",
                        outputFormat = "WAV",
                        durationSec = audio.durationSec.toLong(),
                        fileSizeBytes = audio.fileSizeBytes,
                        localOutputPath = audio.file.absolutePath
                    )
                )
                syncStorageMetric()
                _voiceState.value = _voiceState.value.copy(
                    isSynthesizing = false,
                    synthesizedPath = audio.file.absolutePath,
                    synthesizedDurationSec = audio.durationSec,
                    synthesizedBytes = audio.fileSizeBytes,
                    statusMessage = "Audio ready (${audio.durationSec}s WAV). Tap Save to Downloads or attach in Editor."
                )
            }.onFailure { err ->
                _voiceState.value = _voiceState.value.copy(
                    isSynthesizing = false,
                    errorMessage = err.localizedMessage ?: "Voice synthesis failed."
                )
            }
        }
    }

    fun exportSynthesizedVoiceToDownloads() {
        val path = _voiceState.value.synthesizedPath ?: return
        viewModelScope.launch {
            voiceEngine.exportAudioToDownloads(File(path), "AI_Voice_${System.currentTimeMillis() % 10000}")
                .onSuccess { _snackbarMessage.value = "Saved WAV audio to Downloads/Urooj Video Maker!" }
                .onFailure { _snackbarMessage.value = "Export failed: ${it.localizedMessage}" }
        }
    }

    fun generateThumbnail(title: String, concept: String, preset: PlatformPreset) {
        if (title.isBlank() && concept.isBlank()) {
            _thumbnailState.value = _thumbnailState.value.copy(errorMessage = "Enter a title or visual concept.")
            return
        }
        viewModelScope.launch {
            _thumbnailState.value = _thumbnailState.value.copy(isGenerating = true, errorMessage = null)
            aiService.generateThumbnail(
                title = title.ifBlank { concept.take(40) },
                conceptPrompt = concept.ifBlank { title },
                preset = preset,
                aspectRatio = preset.defaultAspect
            ).onSuccess { bmp ->
                val saved = compositor.saveBitmapToStudioFile(bmp, "thumbnails", "thumb")
                repository.recordHistory(
                    GenerationHistory(
                        actionType = "THUMBNAIL_GEN",
                        title = "${preset.label} Thumbnail",
                        detail = title.ifBlank { concept.take(60) },
                        status = "SUCCESS",
                        outputFormat = "PNG",
                        fileSizeBytes = saved.length(),
                        localOutputPath = saved.absolutePath
                    )
                )
                syncStorageMetric()
                _thumbnailState.value = _thumbnailState.value.copy(
                    isGenerating = false,
                    thumbnailBitmap = bmp,
                    savedThumbnailPath = saved.absolutePath
                )
            }.onFailure { err ->
                _thumbnailState.value = _thumbnailState.value.copy(
                    isGenerating = false,
                    errorMessage = err.localizedMessage ?: "Thumbnail generation failed."
                )
            }
        }
    }

    fun removeBackgroundFromImage(sourceBitmap: Bitmap, aspectRatio: AspectRatioOption) {
        viewModelScope.launch {
            _thumbnailState.value = _thumbnailState.value.copy(isGenerating = true, errorMessage = null)
            aiService.removeBackground(sourceBitmap, aspectRatio)
                .onSuccess { cutout ->
                    val saved = compositor.saveBitmapToStudioFile(cutout, "thumbnails", "cutout")
                    syncStorageMetric()
                    _thumbnailState.value = _thumbnailState.value.copy(
                        isGenerating = false,
                        cutoutBitmap = cutout,
                        savedThumbnailPath = saved.absolutePath
                    )
                }
                .onFailure { err ->
                    _thumbnailState.value = _thumbnailState.value.copy(
                        isGenerating = false,
                        errorMessage = err.localizedMessage ?: "Background removal failed."
                    )
                }
        }
    }

    fun renderEditedProject(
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
    ) {
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val clips = mutableListOf<CompositorClip>()
            scenes.filter { it.localImagePath.isNotBlank() }.forEach { scene ->
                val file = File(scene.localImagePath)
                if (file.exists()) {
                    clips.add(
                        CompositorClip(
                            imagePath = file.absolutePath,
                            durationSec = scene.durationSec.toInt().coerceAtLeast(1),
                            cameraMotion = CameraMotion.fromRaw(scene.cameraMotion),
                            transitionType = transition,
                            subtitleText = customCaption.ifBlank { scene.subtitleText.ifBlank { scene.narrationText } }
                        )
                    )
                }
            }
            pickedImages.forEachIndexed { idx, uri ->
                val bmp = compositor.decodeScaledBitmapFromUri(uri, 1280)
                if (bmp != null) {
                    val saved = compositor.saveBitmapToStudioFile(bmp, "scenes", "editor_clip_$idx")
                    bmp.recycle()
                    clips.add(
                        CompositorClip(
                            imagePath = saved.absolutePath,
                            durationSec = 5,
                            cameraMotion = CameraMotion.KEN_BURNS,
                            transitionType = transition,
                            subtitleText = customCaption
                        )
                    )
                }
            }

            if (clips.isEmpty()) {
                _snackbarMessage.value = "Load a project with generated scenes or add gallery images first."
                return@launch
            }

            _jobState.value = StudioJobState(
                isRunning = true,
                title = "Rendering Editor Timeline",
                phaseLabel = "Preparing ${clips.size} timeline clips...",
                progress = 0.08f,
                activeProjectId = project?.id
            )

            val renderTitle = project?.title ?: "Editor Mix ${System.currentTimeMillis() % 1000}"
            val result = compositor.renderMp4(
                VideoRenderRequest(
                    title = renderTitle,
                    clips = clips,
                    aspectRatio = aspectRatio,
                    resolution = resolution,
                    colorFilter = colorFilter,
                    subtitleEnabled = subtitleEnabled,
                    textOverlay = textOverlay,
                    speedMultiplier = speedMultiplier,
                    trimStartSec = trimStartSec,
                    trimEndSec = trimEndSec,
                    audioFilePath = audioFilePath,
                    audioUri = audioUri
                )
            ) { pct, msg ->
                _jobState.value = _jobState.value.copy(progress = pct, phaseLabel = msg)
            }

            result.onSuccess { out ->
                val targetProjectId = project?.id
                    ?: repository.createProject(
                        VideoProject(
                            title = renderTitle,
                            projectType = ProjectType.EDITOR_MIX.name,
                            status = ProjectStatus.COMPLETED.name,
                            aspectRatio = aspectRatio.ratio,
                            resolution = resolution.label,
                            renderedDurationSec = out.renderedDurationSec.toLong(),
                            targetDurationSec = out.renderedDurationSec.toLong(),
                            filterName = colorFilter.label,
                            subtitleEnabled = subtitleEnabled,
                            sceneCount = clips.size.toLong(),
                            completedScenes = clips.size.toLong(),
                            progressPercent = 100L,
                            localVideoPath = out.file.absolutePath
                        )
                    ).getOrNull()

                if (project != null) {
                    repository.updateProjectFields(
                        project.id,
                        mapOf(
                            "status" to ProjectStatus.COMPLETED.name,
                            "aspectRatio" to aspectRatio.ratio,
                            "resolution" to resolution.label,
                            "filterName" to colorFilter.label,
                            "subtitleEnabled" to subtitleEnabled,
                            "renderedDurationSec" to out.renderedDurationSec.toLong(),
                            "progressPercent" to 100L,
                            "localVideoPath" to out.file.absolutePath,
                            "errorMessage" to out.resolutionNote.take(500)
                        )
                    )
                }

                repository.recordHistory(
                    GenerationHistory(
                        projectId = targetProjectId.orEmpty(),
                        actionType = "EDITOR_RENDER",
                        title = renderTitle,
                        detail = "${clips.size} clips • ${out.renderedDurationSec}s • ${colorFilter.label}",
                        status = "SUCCESS",
                        outputFormat = "MP4 ${resolution.label}",
                        durationSec = out.renderedDurationSec.toLong(),
                        fileSizeBytes = out.fileSizeBytes,
                        localOutputPath = out.file.absolutePath
                    )
                )
                syncStorageMetric()
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    progress = 1f,
                    activeProjectId = targetProjectId,
                    completedMessage = "Exported ${out.renderedDurationSec}s MP4 (${out.width}x${out.height})!",
                    lastRenderedVideoPath = out.file.absolutePath,
                    lastRenderedDurationSec = out.renderedDurationSec
                )
            }.onFailure { err ->
                _jobState.value = _jobState.value.copy(
                    isRunning = false,
                    errorMessage = err.localizedMessage ?: "Editor export failed."
                )
            }
        }
    }

    fun exportVideoToMovies(videoPath: String, title: String) {
        val file = File(videoPath)
        if (!file.exists()) {
            _snackbarMessage.value = "Rendered MP4 file not found on device."
            return
        }
        viewModelScope.launch {
            compositor.exportVideoToMovies(file, title)
                .onSuccess { _snackbarMessage.value = "Saved MP4 to Movies/Urooj Video Maker!" }
                .onFailure { _snackbarMessage.value = "Export failed: ${it.localizedMessage}" }
        }
    }

    fun shareVideo(videoPath: String) {
        val file = File(videoPath)
        if (!file.exists()) {
            _snackbarMessage.value = "MP4 file not found on device."
            return
        }
        compositor.shareFile(file, "video/mp4")
    }

    fun renameProject(projectId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameProject(projectId, newTitle)
                .onSuccess { _snackbarMessage.value = "Project renamed." }
                .onFailure { _snackbarMessage.value = "Rename failed: ${it.localizedMessage}" }
        }
    }

    fun deleteProject(project: VideoProject) {
        viewModelScope.launch {
            if (project.localVideoPath.isNotBlank()) File(project.localVideoPath).delete()
            if (project.localAudioPath.isNotBlank()) File(project.localAudioPath).delete()
            if (project.localThumbnailPath.isNotBlank()) File(project.localThumbnailPath).delete()
            repository.deleteProject(project.id)
                .onSuccess {
                    if (_selectedProjectId.value == project.id) _selectedProjectId.value = null
                    syncStorageMetric()
                    _snackbarMessage.value = "Deleted ${project.title}."
                }
                .onFailure { _snackbarMessage.value = "Delete failed: ${it.localizedMessage}" }
        }
    }

    fun dispatchProjectToCustomServer(project: VideoProject) {
        val endpoint = preferences.value.customRenderEndpoint
        if (!endpoint.startsWith("https://")) {
            _snackbarMessage.value = "Configure an HTTPS Custom Render Server URL in Settings first."
            return
        }
        viewModelScope.launch {
            _snackbarMessage.value = "Submitting job to $endpoint..."
            aiService.submitCustomServerRenderJob(
                endpointUrl = endpoint,
                projectTitle = project.title,
                prompt = project.prompt,
                durationSec = project.targetDurationSec.toInt(),
                aspectRatio = project.aspectRatio,
                resolution = project.resolution
            ).onSuccess { resp ->
                _snackbarMessage.value = "Server accepted job: ${resp.take(80)}"
            }.onFailure { err ->
                _snackbarMessage.value = "Server dispatch failed: ${err.localizedMessage}"
            }
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDarkTheme(enabled)
            repository.updateUserPreferences(preferences.value.uiLanguage, enabled)
        }
    }

    fun setUiLanguage(code: String) {
        viewModelScope.launch {
            prefsRepo.setUiLanguage(code)
            repository.updateUserPreferences(code, preferences.value.darkThemeEnabled)
        }
    }

    fun saveCustomRenderEndpoint(url: String) {
        viewModelScope.launch {
            prefsRepo.setCustomRenderEndpoint(url)
            _snackbarMessage.value = if (url.isBlank()) "Cleared custom render endpoint." else "Saved custom render endpoint."
        }
    }

    fun checkForUpdatesNow(manual: Boolean = true) {
        viewModelScope.launch {
            val prefs = prefsRepo.preferences.first()
            evaluateAndNotifyUpdate(activeReleaseManifest.value, prefs.githubVersionJsonUrl, manual = manual)
        }
    }

    private suspend fun evaluateAndNotifyUpdate(
        firestoreManifest: AppReleaseManifest?,
        githubUrlOrRepo: String,
        manual: Boolean
    ) {
        _isCheckingUpdates.value = true
        try {
            val effectiveGithubUrl = githubUrlOrRepo.ifBlank {
                firestoreManifest?.githubOwnerRepo.orEmpty()
            }
            val result = updateManager.evaluateUpdates(firestoreManifest, effectiveGithubUrl)
            _updateAvailability.value = result
            prefsRepo.setLastUpdateCheckMs(System.currentTimeMillis())

            when (result) {
                is UpdateAvailability.UpdateAvailable -> {
                    val prefs = prefsRepo.preferences.first()
                    if (!manual && result.manifest.versionCode > prefs.lastNotifiedVersionCode) {
                        UpdateNotificationHelper.showUpdateAvailableNotification(
                            context = appContext,
                            manifest = result.manifest,
                            currentVersionName = result.currentVersionName,
                            isForced = result.isForced
                        )
                        prefsRepo.setLastNotifiedVersionCode(result.manifest.versionCode)
                    }
                    if (manual || result.isForced || result.manifest.versionCode > prefs.dismissedUpdateVersionCode) {
                        _showUpdateDialog.value = true
                    }
                }
                is UpdateAvailability.UpToDate -> {
                    if (manual) {
                        _snackbarMessage.value = "Urooj Video Maker v${result.currentVersionName} is up to date."
                    }
                }
                is UpdateAvailability.CheckFailed -> {
                    if (manual) {
                        _snackbarMessage.value = "Update check: ${result.message}"
                    }
                }
            }
        } finally {
            _isCheckingUpdates.value = false
        }
    }

    fun openUpdateDialog() {
        if (_updateAvailability.value is UpdateAvailability.UpdateAvailable) {
            _showUpdateDialog.value = true
        } else {
            checkForUpdatesNow(manual = true)
        }
    }

    fun dismissUpdatePrompt() {
        val current = _updateAvailability.value as? UpdateAvailability.UpdateAvailable
        if (current?.isForced == true) return
        _showUpdateDialog.value = false
        if (current != null) {
            viewModelScope.launch {
                prefsRepo.setDismissedUpdateVersionCode(current.manifest.versionCode)
            }
        }
    }

    fun startUpdateDownloadAndVerify() {
        val update = _updateAvailability.value as? UpdateAvailability.UpdateAvailable ?: return
        if (updateDownloadJob?.isActive == true) return
        updateDownloadJob = viewModelScope.launch {
            val result = updateManager.downloadAndVerifyUpdate(update.manifest) { state ->
                _updateDownloadState.value = state
            }
            if (result is UpdateDownloadState.ReadyToInstall) {
                installDownloadedApk(result.apkFile)
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _updateDownloadState.value = UpdateDownloadState.Idle
    }

    fun installDownloadedApk(file: File) {
        updateManager.launchOfficialPackageInstaller(file)
            .onSuccess {
                _snackbarMessage.value = "Opening Android Package Installer..."
            }
            .onFailure { err ->
                _updateDownloadState.value = UpdateDownloadState.PermissionRequired(
                    apkFile = file,
                    message = err.localizedMessage ?: "Allow 'Install unknown apps' in Settings to continue."
                )
            }
    }

    fun openUnknownSourcesSettings() {
        runCatching {
            appContext.startActivity(updateManager.buildUnknownSourcesSettingsIntent())
        }.onFailure {
            _snackbarMessage.value = "Open Android Settings > Apps > Urooj Video Maker > Install unknown apps."
        }
    }

    fun saveGithubVersionJsonUrl(rawInput: String) {
        val normalized = UpdateManifestUtils.normalizeGitHubVersionJsonUrl(rawInput)
        if (rawInput.isNotBlank() && !UpdateManifestUtils.isValidHttpsUrl(normalized)) {
            _snackbarMessage.value = "Enter a valid GitHub owner/repo or https://.../version.json URL."
            return
        }
        viewModelScope.launch {
            prefsRepo.setGithubVersionJsonUrl(normalized)
            _snackbarMessage.value = if (normalized.isBlank()) {
                "Cleared GitHub Releases URL."
            } else {
                "Saved GitHub update feed."
            }
            checkForUpdatesNow(manual = true)
        }
    }

    fun inspectAdminApk(uri: Uri) {
        viewModelScope.launch {
            _adminPublishState.value = _adminPublishState.value.copy(
                isInspecting = true,
                statusMessage = null,
                errorMessage = null
            )
            releasePublisher.inspectSignedApk(uri)
                .onSuccess { inspection ->
                    _adminPublishState.value = _adminPublishState.value.copy(
                        isInspecting = false,
                        pickedApk = inspection,
                        statusMessage = "Inspected ${inspection.fileName} (${inspection.packageName})."
                    )
                }
                .onFailure { err ->
                    _adminPublishState.value = _adminPublishState.value.copy(
                        isInspecting = false,
                        errorMessage = err.localizedMessage ?: "Failed to inspect selected APK."
                    )
                }
        }
    }

    fun publishAdminToGitHubAndFirestore(
        ownerRepo: String,
        githubToken: String,
        versionCode: Long,
        versionName: String,
        minSupportedCode: Long,
        mandatory: Boolean,
        releaseNotes: String
    ) {
        val picked = _adminPublishState.value.pickedApk
        if (picked == null || !picked.tempFile.exists()) {
            _adminPublishState.value = _adminPublishState.value.copy(errorMessage = "Select a signed APK file first.")
            return
        }
        if (!picked.packageMatches || !picked.signingCertMatches) {
            _adminPublishState.value = _adminPublishState.value.copy(
                errorMessage = "Blocked publish: APK applicationId or signing certificate does not match this app."
            )
            return
        }
        viewModelScope.launch {
            _adminPublishState.value = _adminPublishState.value.copy(
                isPublishing = true,
                statusMessage = null,
                errorMessage = null
            )
            val draftManifest = AppReleaseManifest(
                versionCode = versionCode,
                versionName = versionName.trim().ifBlank { "1.0" },
                minSupportedVersionCode = minSupportedCode.coerceIn(1L, versionCode),
                mandatory = mandatory,
                releaseNotes = releaseNotes.trim(),
                apkUrl = "",
                sha256 = picked.sha256,
                fileSizeBytes = picked.fileSizeBytes,
                githubOwnerRepo = ownerRepo.trim(),
                publishedByEmail = ADMIN_PUBLISHER_EMAIL,
                publishedAtEpochMs = System.currentTimeMillis()
            )
            releasePublisher.uploadApkAndVersionJsonToGitHub(
                ownerRepo = ownerRepo,
                githubToken = githubToken,
                manifest = draftManifest,
                apkFile = picked.tempFile
            ).onSuccess { (apkUrl, versionJsonUrl) ->
                val finalManifest = draftManifest.copy(
                    apkUrl = apkUrl,
                    githubOwnerRepo = UpdateManifestUtils.normalizeGitHubVersionJsonUrl(ownerRepo)
                )
                repository.publishReleaseManifest(finalManifest)
                    .onSuccess {
                        if (preferences.value.githubVersionJsonUrl.isBlank()) {
                            prefsRepo.setGithubVersionJsonUrl(
                                UpdateManifestUtils.normalizeGitHubVersionJsonUrl(ownerRepo)
                            )
                        }
                        _adminPublishState.value = _adminPublishState.value.copy(
                            isPublishing = false,
                            publishedApkUrl = apkUrl,
                            publishedVersionJsonUrl = versionJsonUrl,
                            generatedVersionJson = UpdateManifestUtils.buildVersionJsonString(finalManifest),
                            statusMessage = "Published v${finalManifest.versionName} (${finalManifest.versionCode}) to GitHub Releases & notified all users!"
                        )
                    }
                    .onFailure { fsErr ->
                        _adminPublishState.value = _adminPublishState.value.copy(
                            isPublishing = false,
                            publishedApkUrl = apkUrl,
                            publishedVersionJsonUrl = versionJsonUrl,
                            errorMessage = "Uploaded to GitHub, but Firestore publish failed: ${fsErr.localizedMessage}"
                        )
                    }
            }.onFailure { err ->
                _adminPublishState.value = _adminPublishState.value.copy(
                    isPublishing = false,
                    errorMessage = err.localizedMessage ?: "GitHub release upload failed."
                )
            }
        }
    }

    fun publishAdminManualUrlToFirestore(
        versionCode: Long,
        versionName: String,
        minSupportedCode: Long,
        mandatory: Boolean,
        releaseNotes: String,
        apkUrl: String,
        sha256: String,
        fileSizeBytes: Long,
        ownerRepo: String
    ) {
        if (!UpdateManifestUtils.isValidHttpsUrl(apkUrl)) {
            _adminPublishState.value = _adminPublishState.value.copy(errorMessage = "APK URL must be a valid https:// URL.")
            return
        }
        if (!UpdateManifestUtils.isValidSha256Hex(sha256)) {
            _adminPublishState.value = _adminPublishState.value.copy(errorMessage = "SHA-256 must be a valid 64-character hex checksum.")
            return
        }
        viewModelScope.launch {
            _adminPublishState.value = _adminPublishState.value.copy(
                isPublishing = true,
                statusMessage = null,
                errorMessage = null
            )
            val manifest = AppReleaseManifest(
                versionCode = versionCode,
                versionName = versionName.trim().ifBlank { "1.0" },
                minSupportedVersionCode = minSupportedCode.coerceIn(1L, versionCode),
                mandatory = mandatory,
                releaseNotes = releaseNotes.trim().ifBlank { "Performance and stability improvements." },
                apkUrl = apkUrl.trim(),
                sha256 = sha256.trim().lowercase(),
                fileSizeBytes = fileSizeBytes.coerceAtLeast(1024L),
                githubOwnerRepo = ownerRepo.trim(),
                publishedByEmail = ADMIN_PUBLISHER_EMAIL,
                publishedAtEpochMs = System.currentTimeMillis()
            )
            repository.publishReleaseManifest(manifest)
                .onSuccess {
                    if (preferences.value.githubVersionJsonUrl.isBlank() && ownerRepo.contains('/')) {
                        prefsRepo.setGithubVersionJsonUrl(
                            UpdateManifestUtils.normalizeGitHubVersionJsonUrl(ownerRepo)
                        )
                    }
                    _adminPublishState.value = _adminPublishState.value.copy(
                        isPublishing = false,
                        publishedApkUrl = manifest.apkUrl,
                        generatedVersionJson = UpdateManifestUtils.buildVersionJsonString(manifest),
                        statusMessage = "Published live release v${manifest.versionName} (${manifest.versionCode}) to Firestore for all users!"
                    )
                }
                .onFailure { err ->
                    _adminPublishState.value = _adminPublishState.value.copy(
                        isPublishing = false,
                        errorMessage = err.localizedMessage ?: "Firestore publish failed."
                    )
                }
        }
    }

    fun exportAdminVersionJson(manifest: AppReleaseManifest) {
        viewModelScope.launch {
            releasePublisher.exportVersionJsonToDownloads(manifest)
                .onSuccess {
                    _adminPublishState.value = _adminPublishState.value.copy(
                        statusMessage = "Saved version_v${manifest.versionName}.json to Downloads/Urooj Video Maker!"
                    )
                }
                .onFailure { err ->
                    _adminPublishState.value = _adminPublishState.value.copy(
                        errorMessage = err.localizedMessage ?: "Failed to save version.json."
                    )
                }
        }
    }

    private fun syncStorageMetric() {
        viewModelScope.launch {
            val bytes = compositor.computeStudioStorageBytes()
            _localStorageBytes.value = bytes
            repository.updateStorageUsage(bytes)
        }
    }

    override fun onCleared() {
        super.onCleared()
        updateDownloadJob?.cancel()
        voiceEngine.shutdown()
    }
}

private fun GeneratedScenePlan.toVideoScene(
    userId: String,
    projectId: String,
    orderIndex: Long
): VideoScene = VideoScene(
    userId = userId,
    projectId = projectId,
    orderIndex = orderIndex,
    title = title,
    visualPrompt = visualPrompt,
    narrationText = narrationText,
    subtitleText = subtitleText,
    cameraMotion = cameraMotion.name,
    transitionType = transitionType.name,
    durationSec = durationSec.toLong(),
    status = SceneStatus.PENDING.name
)

package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.AiStudioService
import com.example.core.StudioStrings
import com.example.core.UserPreferencesRepository
import com.example.core.configureAppCheck
import com.example.data.StudioRepository
import com.example.media.VideoCompositorEngine
import com.example.media.VoiceSynthesisEngine
import com.example.ui.StudioViewModel
import com.example.ui.UiState
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOut
import com.example.ui.screens.CreateStudioScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ScriptAndVoiceScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioAdaptiveScaffold
import com.example.ui.screens.StudioRoutes
import com.example.ui.screens.StudioVideoPlayerDialog
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.theme.AiVideoStudioTheme
import com.example.ui.update.AdminReleasePublisherDialog
import com.example.ui.update.AppUpdatePromptDialog
import com.example.update.AppUpdateManager
import com.example.update.EXTRA_OPEN_UPDATE_DIALOG
import com.example.update.GitHubReleasePublisher
import com.example.update.UpdateAvailability
import com.example.update.UpdateNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    private var openUpdateSignal = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mandatory: Configure App Check with launch intent before setContent, ViewModels, or Firebase ops
        configureAppCheck(this, intent)
        if (intent?.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            openUpdateSignal.intValue += 1
        }

        enableEdgeToEdge()
        setContent {
            StudioRoot(openUpdateTrigger = openUpdateSignal.intValue)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false)) {
            openUpdateSignal.intValue += 1
        }
    }
}

@Composable
fun StudioRoot(openUpdateTrigger: Int = 0) {
    val context = LocalContext.current
    val prefsRepo = remember { UserPreferencesRepository(context.applicationContext) }
    val prefs by prefsRepo.preferences.collectAsStateWithLifecycle(
        initialValue = com.example.core.StudioPreferences()
    )

    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    AiVideoStudioTheme(darkTheme = prefs.darkThemeEnabled) {
        val user = currentUser
        if (user == null) {
            AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
        } else {
            val uid = user.uid
            key(uid) {
                AuthenticatedStudioApp(
                    currentUser = user,
                    prefsRepo = prefsRepo,
                    openUpdateTrigger = openUpdateTrigger
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedStudioApp(
    currentUser: FirebaseUser,
    prefsRepo: UserPreferencesRepository,
    openUpdateTrigger: Int = 0
) {
    val context = LocalContext.current
    val uid = currentUser.uid
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: StudioViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val updateMgr = AppUpdateManager(app)
                StudioViewModel(
                    appContext = app,
                    repository = StudioRepository(db),
                    aiService = AiStudioService(),
                    voiceEngine = VoiceSynthesisEngine(app),
                    compositor = VideoCompositorEngine(app),
                    prefsRepo = prefsRepo,
                    updateManager = updateMgr,
                    releasePublisher = GitHubReleasePublisher(app, updateMgr),
                    currentUserId = uid,
                    currentUser = currentUser
                )
            }
        }
    )

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val activeScenes by viewModel.activeScenesState.collectAsStateWithLifecycle()
    val jobState by viewModel.jobState.collectAsStateWithLifecycle()
    val suggestionsState by viewModel.suggestionsState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.voiceEngine.isSpeaking.collectAsStateWithLifecycle()
    val thumbnailState by viewModel.thumbnailState.collectAsStateWithLifecycle()
    val localStorageBytes by viewModel.localStorageBytes.collectAsStateWithLifecycle()
    val snackbarMsg by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val updateAvailability by viewModel.updateAvailability.collectAsStateWithLifecycle()
    val isCheckingUpdates by viewModel.isCheckingUpdates.collectAsStateWithLifecycle()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val updateDownloadState by viewModel.updateDownloadState.collectAsStateWithLifecycle()
    val adminPublishState by viewModel.adminPublishState.collectAsStateWithLifecycle()
    val releaseHistory by viewModel.releaseHistoryState.collectAsStateWithLifecycle()

    var hasNotificationPermission by remember {
        mutableStateOf(UpdateNotificationHelper.hasNotificationPermission(context))
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || UpdateNotificationHelper.hasNotificationPermission(context)
        if (granted) {
            viewModel.showMessage("Update notifications enabled!")
        }
    }

    LaunchedEffect(openUpdateTrigger) {
        if (openUpdateTrigger > 0) {
            viewModel.openUpdateDialog()
        }
    }

    val strings = remember(preferences.uiLanguage) {
        StudioStrings.forLanguage(preferences.uiLanguage)
    }
    val capabilities = remember(preferences.customRenderEndpoint, voiceState) {
        viewModel.getEngineCapabilities(preferences.customRenderEndpoint)
    }

    val projectsList = (projectsState as? UiState.Success)?.data.orEmpty()
    val activeProject = remember(projectsList, selectedProjectId) {
        projectsList.firstOrNull { it.id == selectedProjectId } ?: projectsList.firstOrNull()
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: StudioRoutes.DASHBOARD

    var createInitialTab by remember { mutableIntStateOf(0) }
    var scriptVoiceInitialTab by remember { mutableIntStateOf(0) }
    var playerTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showAdminPublisher by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMsg) {
        if (!snackbarMsg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(snackbarMsg!!)
            viewModel.consumeSnackbar()
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(StudioRoutes.DASHBOARD) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    StudioAdaptiveScaffold(
        currentRoute = currentRoute,
        strings = strings,
        jobState = jobState,
        snackbarHostState = snackbarHostState,
        onNavigate = { navigateTopLevel(it) },
        onCancelJob = { viewModel.cancelActiveJob() },
        onDismissJobBanner = { viewModel.clearJobBanner() },
        onPlayVideo = { path, title -> playerTarget = path to title },
        onExportVideo = { path, title -> viewModel.exportVideoToMovies(path, title) }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = StudioRoutes.DASHBOARD,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(StudioRoutes.DASHBOARD) {
                DashboardScreen(
                    strings = strings,
                    profileState = profileState,
                    projectsState = projectsState,
                    localStorageBytes = localStorageBytes,
                    capabilities = capabilities,
                    updateAvailability = updateAvailability,
                    onOpenUpdateDialog = { viewModel.openUpdateDialog() },
                    onOpenCreateTab = { tab ->
                        createInitialTab = tab
                        navigateTopLevel(StudioRoutes.CREATE)
                    },
                    onOpenScriptVoiceTab = { tab ->
                        scriptVoiceInitialTab = tab
                        navigateTopLevel(StudioRoutes.SCRIPT_VOICE)
                    },
                    onOpenEditor = { proj ->
                        if (proj != null) viewModel.selectProject(proj.id)
                        navigateTopLevel(StudioRoutes.EDITOR)
                    },
                    onOpenLibrary = { navigateTopLevel(StudioRoutes.LIBRARY) },
                    onPlayProject = { proj ->
                        if (proj.localVideoPath.isNotBlank()) {
                            playerTarget = proj.localVideoPath to proj.title
                        }
                    }
                )
            }

            composable(StudioRoutes.CREATE) {
                CreateStudioScreen(
                    initialTab = createInitialTab,
                    jobState = jobState,
                    activeProject = activeProject,
                    activeScenes = activeScenes,
                    suggestionsState = suggestionsState,
                    customEndpoint = preferences.customRenderEndpoint,
                    onLoadSuggestions = { style -> viewModel.loadPromptSuggestions(style) },
                    onStartTextToVideo = { prompt, style, aspect, preset, res, dur, scenesCount, bible, lang, gender, voice, subs, filter ->
                        viewModel.startTextToVideoGeneration(
                            prompt, style, aspect, preset, res, dur, scenesCount, bible, lang, gender, voice, subs, filter
                        )
                    },
                    onRegenerateScene = { proj, scene -> viewModel.regenerateSingleScene(proj, scene) },
                    onStartImageToVideo = { title, uris, descs, motions, style, aspect, res, secPerImg, aiVar, filter ->
                        viewModel.startImageToVideo(
                            title, uris, descs, motions, style, aspect, res, secPerImg, aiVar, filter
                        )
                    },
                    onDispatchCloudWorker = { proj -> viewModel.dispatchProjectToCustomServer(proj) },
                    onOpenInEditor = { proj ->
                        viewModel.selectProject(proj.id)
                        navigateTopLevel(StudioRoutes.EDITOR)
                    },
                    onPlayVideo = { path, title -> playerTarget = path to title }
                )
            }

            composable(StudioRoutes.SCRIPT_VOICE) {
                ScriptAndVoiceScreen(
                    initialTab = scriptVoiceInitialTab,
                    jobState = jobState,
                    activeProject = activeProject,
                    activeScenes = activeScenes,
                    voiceState = voiceState,
                    supportedVoiceLanguages = viewModel.voiceEngine.supportedLanguages,
                    isSpeaking = isSpeaking,
                    thumbnailState = thumbnailState,
                    onGenerateScript = { topic, cat, mins, lang, count ->
                        viewModel.generateScriptProject(topic, cat, mins, lang, count)
                    },
                    onOpenInEditor = { proj ->
                        viewModel.selectProject(proj.id)
                        navigateTopLevel(StudioRoutes.EDITOR)
                    },
                    onUpdateVoiceConfig = { lang, gender, speed, pitch ->
                        viewModel.updateVoiceConfig(lang, gender, speed, pitch)
                    },
                    onPreviewVoice = { txt -> viewModel.previewVoice(txt) },
                    onStopVoice = { viewModel.voiceEngine.stopSpeaking() },
                    onSynthesizeVoice = { txt -> viewModel.synthesizeVoiceToFile(txt) },
                    onExportVoice = { viewModel.exportSynthesizedVoiceToDownloads() },
                    onGenerateThumbnail = { title, concept, preset ->
                        viewModel.generateThumbnail(title, concept, preset)
                    },
                    onDecodeUri = { uri -> viewModel.compositor.decodeScaledBitmapFromUri(uri, 1024) },
                    onRemoveBackground = { bmp, aspect -> viewModel.removeBackgroundFromImage(bmp, aspect) }
                )
            }

            composable(StudioRoutes.EDITOR) {
                VideoEditorScreen(
                    projects = projectsList,
                    selectedProject = activeProject,
                    scenes = activeScenes,
                    voiceState = voiceState,
                    jobState = jobState,
                    is4kSupported = viewModel.compositor.is4kEncodingSupported(),
                    onSelectProject = { id -> viewModel.selectProject(id) },
                    onPlayVideo = { path, title -> playerTarget = path to title },
                    onRenderEditor = { proj, scenes, uris, aspect, res, filter, trans, subs, cap, overlay, spd, start, end, audPath, audUri ->
                        viewModel.renderEditedProject(
                            proj, scenes, uris, aspect, res, filter, trans, subs, cap, overlay, spd, start, end, audPath, audUri
                        )
                    }
                )
            }

            composable(StudioRoutes.LIBRARY) {
                LibraryScreen(
                    projectsState = projectsState,
                    historyState = historyState,
                    onPlayProject = { proj ->
                        if (proj.localVideoPath.isNotBlank()) {
                            playerTarget = proj.localVideoPath to proj.title
                        } else {
                            viewModel.showMessage("No MP4 rendered yet for ${proj.title}. Open in Editor to render.")
                        }
                    },
                    onOpenInEditor = { proj ->
                        viewModel.selectProject(proj.id)
                        navigateTopLevel(StudioRoutes.EDITOR)
                    },
                    onExportToMovies = { proj ->
                        viewModel.exportVideoToMovies(proj.localVideoPath, proj.title)
                    },
                    onShareVideo = { proj -> viewModel.shareVideo(proj.localVideoPath) },
                    onRenameProject = { id, newTitle -> viewModel.renameProject(id, newTitle) },
                    onDeleteProject = { proj -> viewModel.deleteProject(proj) }
                )
            }

            composable(StudioRoutes.SETTINGS) {
                SettingsScreen(
                    strings = strings,
                    profileState = profileState,
                    preferences = preferences,
                    localStorageBytes = localStorageBytes,
                    capabilities = capabilities,
                    installedInfo = viewModel.installedAppInfo,
                    updateAvailability = updateAvailability,
                    isCheckingUpdates = isCheckingUpdates,
                    isCurrentUserAdmin = viewModel.isCurrentUserAdmin,
                    hasNotificationPermission = hasNotificationPermission,
                    onCheckForUpdates = { viewModel.checkForUpdatesNow(manual = true) },
                    onOpenUpdateDialog = { viewModel.openUpdateDialog() },
                    onSaveGithubFeedUrl = { url -> viewModel.saveGithubVersionJsonUrl(url) },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onOpenAdminPublisher = { showAdminPublisher = true },
                    onToggleDarkTheme = { dark -> viewModel.setDarkTheme(dark) },
                    onSelectLanguage = { lang -> viewModel.setUiLanguage(lang) },
                    onSaveCustomEndpoint = { url -> viewModel.saveCustomRenderEndpoint(url) },
                    onSignOut = {
                        signOut(
                            credentialManager = credentialManager,
                            scope = scope
                        )
                    }
                )
            }
        }
    }

    val player = playerTarget
    if (player != null) {
        StudioVideoPlayerDialog(
            videoPath = player.first,
            title = player.second,
            onDismiss = { playerTarget = null },
            onExportToMovies = { viewModel.exportVideoToMovies(player.first, player.second) },
            onShare = { viewModel.shareVideo(player.first) }
        )
    }

    val availableUpdate = updateAvailability as? UpdateAvailability.UpdateAvailable
    if (showUpdateDialog && availableUpdate != null) {
        AppUpdatePromptDialog(
            update = availableUpdate,
            downloadState = updateDownloadState,
            onUpdateNow = { viewModel.startUpdateDownloadAndVerify() },
            onLater = { viewModel.dismissUpdatePrompt() },
            onCancelDownload = { viewModel.cancelUpdateDownload() },
            onInstallApk = { file -> viewModel.installDownloadedApk(file) },
            onOpenInstallPermissionSettings = { viewModel.openUnknownSourcesSettings() }
        )
    }

    if (showAdminPublisher && viewModel.isCurrentUserAdmin) {
        AdminReleasePublisherDialog(
            installedInfo = viewModel.installedAppInfo,
            adminState = adminPublishState,
            releaseHistory = releaseHistory,
            defaultGithubUrlOrRepo = preferences.githubVersionJsonUrl,
            onDismiss = { showAdminPublisher = false },
            onInspectApkUri = { uri -> viewModel.inspectAdminApk(uri) },
            onPublishToGitHubAndFirestore = { repo, token, code, name, minCode, mandatory, notes ->
                viewModel.publishAdminToGitHubAndFirestore(
                    ownerRepo = repo,
                    githubToken = token,
                    versionCode = code,
                    versionName = name,
                    minSupportedCode = minCode,
                    mandatory = mandatory,
                    releaseNotes = notes
                )
            },
            onPublishManualUrlToFirestore = { code, name, minCode, mandatory, notes, apkUrl, sha256, sizeBytes, repo ->
                viewModel.publishAdminManualUrlToFirestore(
                    versionCode = code,
                    versionName = name,
                    minSupportedCode = minCode,
                    mandatory = mandatory,
                    releaseNotes = notes,
                    apkUrl = apkUrl,
                    sha256 = sha256,
                    fileSizeBytes = sizeBytes,
                    ownerRepo = repo
                )
            },
            onExportVersionJson = { manifest -> viewModel.exportAdminVersionJson(manifest) }
        )
    }
}

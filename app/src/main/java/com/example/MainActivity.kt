package com.example

import kotlinx.coroutines.flow.map
import com.example.data.repository.StudioPreferencesRepository
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.RecordingPhase
import com.example.ui.RecordingEditViewModel
import com.example.ui.StudioViewModel
import com.example.ui.UpdateViewModel
import com.example.ui.VideoPhase
import com.example.ui.VideoViewModel
import com.example.ui.components.EqualizerSheet
import com.example.ui.screens.DubPreviewDialog
import com.example.ui.screens.DubScreen
import com.example.ui.screens.HistoryTabs
import com.example.ui.screens.RecordingsScreen
import com.example.ui.screens.RetakeScreen
import com.example.ui.screens.ScriptsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.VideoHistoryScreen
import com.example.ui.screens.VideoListScreen
import com.example.ui.screens.VideoProjectScreen
import com.example.ui.screens.VideoRecorderScreen
import com.example.ui.theme.NaraStudioTheme
import java.io.File

private enum class StudioDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    STUDIO(R.string.nav_studio, Icons.Rounded.Mic, Icons.Outlined.Mic, "nav_tab_studio"),
    RECORDINGS(R.string.nav_recordings, Icons.Rounded.History, Icons.Outlined.History, "nav_tab_recordings"),
    VIDEO(R.string.nav_video, Icons.Rounded.Videocam, Icons.Outlined.Videocam, "nav_tab_video"),
    SCRIPTS(R.string.nav_scripts, Icons.Rounded.Description, Icons.Outlined.Description, "nav_tab_scripts")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isLightTheme = StudioPreferencesRepository(applicationContext).settings.map { it.isLightTheme }
        setContent {
            // Menunggu pilihan tersimpan dibaca, supaya layar tidak berkedip gelap lalu terang
            val isLight = isLightTheme.collectAsStateWithLifecycle(null).value ?: return@setContent
            LaunchedEffect(isLight) {
                val bars = if (isLight) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            NaraStudioTheme(isLight) {
                NaraStudioApp()
            }
        }
    }
}

@SuppressLint("MissingPermission") // Layar rekam video meminta izinnya sebelum tombol rekam muncul
@Composable
fun NaraStudioApp(
    viewModel: StudioViewModel = viewModel(),
    editViewModel: RecordingEditViewModel = viewModel(),
    updateViewModel: UpdateViewModel = viewModel(),
    videoViewModel: VideoViewModel = viewModel()
) {
    val studioState by viewModel.studioState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val scripts by viewModel.scripts.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val noiseCleaning by viewModel.noiseCleaning.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val videoProjects by videoViewModel.projects.collectAsStateWithLifecycle()
    val videoProject by videoViewModel.project.collectAsStateWithLifecycle()
    val videoRecorder by videoViewModel.recorder.collectAsStateWithLifecycle()
    val videoImport by videoViewModel.import.collectAsStateWithLifecycle()
    val dubPlayer by videoViewModel.dubPlayer.collectAsStateWithLifecycle()
    val dubPreview by videoViewModel.preview.collectAsStateWithLifecycle()
    val videoExport by videoViewModel.export.collectAsStateWithLifecycle()
    val retake by editViewModel.retake.collectAsStateWithLifecycle()
    val equalizer by editViewModel.equalizer.collectAsStateWithLifecycle()
    val eqPresets by editViewModel.presets.collectAsStateWithLifecycle()
    val undoable by editViewModel.undoable.collectAsStateWithLifecycle()
    // Berubah puluhan kali per detik, jadi hanya dibaca di layar yang memakainya
    val previewPosition = editViewModel.previewPositionMs.collectAsStateWithLifecycle()
    val isPreviewing by remember { derivedStateOf { previewPosition.value != null } }

    var currentDestination by rememberSaveable { mutableStateOf(StudioDestination.STUDIO) }
    var selectedRecordingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var isVideoHistory by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(studioState.snackbarMessage, studioState.lastSavedRecordingId) {
        val message = studioState.snackbarMessage ?: return@LaunchedEffect
        val savedId = studioState.lastSavedRecordingId
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (savedId != null) "Putar" else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && savedId != null) {
            val rec = recordings.firstOrNull { it.id == savedId }
            currentDestination = StudioDestination.RECORDINGS
            isVideoHistory = false
            selectedRecordingId = savedId
            if (rec != null) {
                viewModel.openRecordingPlayback(rec, autoPlay = true)
            }
        }
        viewModel.clearSnackbar()
        if (savedId != null) {
            viewModel.clearLastSavedRecordingId()
        }
    }

    LaunchedEffect(Unit) {
        editViewModel.edits.collect { edit ->
            viewModel.stopPlayback()
            if (selectedRecordingId == edit.recording.id) viewModel.reopenPlayback(edit.recording, edit.seekMs)
            viewModel.postSnackbar(edit.message)
        }
    }

    // Return to Studio tab when pressing Back on other top-level tabs
    BackHandler(enabled = currentDestination != StudioDestination.STUDIO && selectedRecordingId == null) {
        viewModel.stopPlayback()
        currentDestination = StudioDestination.STUDIO
    }

    val isRecordingActive = studioState.recordingPhase != RecordingPhase.IDLE || retake != null || videoRecorder != null

    // Layar mengikuti arah video selama merekam, lalu kembali bebas
    val activity = LocalActivity.current
    val orientation = when {
        videoRecorder == null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // Layar yang terbalik di tengah rekaman akan memutus kamera
        videoRecorder?.phase != VideoPhase.READY -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
        videoProject?.isLandscape == true && videoProject?.sourcePath == null -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    LaunchedEffect(orientation) { activity?.requestedOrientation = orientation }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 680.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail && !isRecordingActive) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (dest != StudioDestination.RECORDINGS) {
                                        viewModel.stopPlayback()
                                        selectedRecordingId = null
                                    }
                                    currentDestination = dest
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isRecordingActive) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (dest != StudioDestination.RECORDINGS) {
                                        viewModel.stopPlayback()
                                        selectedRecordingId = null
                                    }
                                    currentDestination = dest
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                AnimatedContent(
                    targetState = currentDestination,
                    transitionSpec = { fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 40 } togetherWith fadeOut(tween(90)) },
                    label = "tab",
                    modifier = Modifier.weight(1f)
                ) { destination ->
                    when (destination) {
                        StudioDestination.STUDIO -> {
                            StudioScreen(
                                studioState = studioState,
                                settings = settings,
                                onUpdateScript = viewModel::updateActiveScript,
                                onSaveScriptToLibrary = { title, body ->
                                    viewModel.updateActiveScript(title ?: "", body)
                                    viewModel.saveCurrentScriptToLibrary(title)
                                },
                                onLoadSampleScript = viewModel::loadSampleScript,
                                onUpdateWpm = viewModel::updateWpm,
                                onUpdateTargetDuration = viewModel::setTargetDurationSec,
                                onUpdateFontSize = viewModel::updateFontSize,
                                onUpdateSyncMode = viewModel::updateSyncMode,
                                onUpdateCountdown = viewModel::updateCountdownEnabled,
                                onUpdateFocusDimming = viewModel::updateFocusDimming,
                                onUpdateToneMarks = viewModel::updateToneMarks,
                                onUpdateLightTheme = viewModel::updateLightTheme,
                                onStartRecording = viewModel::onStartRecordingClicked,
                                onPauseRecording = viewModel::pauseRecording,
                                onResumeRecording = viewModel::resumeRecording,
                                onStopAndSaveRecording = { viewModel.stopAndSaveRecording() },
                                onCancelRecording = viewModel::cancelCountdownOrRecording,
                                onAdvanceNextSegment = viewModel::advanceToNextSegment,
                                onJumpToSegment = viewModel::jumpToSegmentDuringRecording,
                                onShowMessage = viewModel::postSnackbar,
                                updateState = updateState,
                                onCheckUpdate = updateViewModel::checkNow,
                                onUpdateApp = updateViewModel::update,
                                onDismissUpdate = updateViewModel::dismiss
                            )
                        }

                        StudioDestination.RECORDINGS -> retake?.let { state ->
                            RetakeScreen(
                                state = state,
                                fontSizeSp = settings.fontSizeSp,
                                previewPositionMs = { previewPosition.value },
                                isPreviewing = isPreviewing,
                                onClose = { editViewModel.closeRetake() },
                                onSelectNeighbor = editViewModel::selectNeighbor,
                                onRangeChange = editViewModel::setRange,
                                onRangeSettled = editViewModel::settleRange,
                                onToggleSelectionPreview = editViewModel::toggleSelectionPreview,
                                onStartTake = editViewModel::startTake,
                                onCancelTake = editViewModel::cancelTake,
                                onFinishTake = editViewModel::finishTake,
                                onToggleResultPreview = editViewModel::toggleResultPreview,
                                onChooseAgain = editViewModel::chooseAgain,
                                onSave = editViewModel::saveRetake
                            )
                        } ?: run {
                            val tabs = @Composable { HistoryTabs(isVideoHistory) { isVideoHistory = it } }
                            if (isVideoHistory) VideoHistoryScreen(tabs) else RecordingsScreen(
                                tabs = tabs,
                                recordings = recordings,
                                selectedRecordingId = selectedRecordingId,
                                playbackState = playbackState,
                                onSelectRecording = { selectedRecordingId = it?.id },
                                onOpenPlayback = viewModel::openRecordingPlayback,
                                onTogglePlayback = viewModel::togglePlayback,
                                onSeekPlayback = viewModel::seekPlayback,
                                onSkipPlayback = viewModel::skipPlayback,
                                onSetPlaybackSpeed = viewModel::setPlaybackSpeed,
                                onStopPlayback = viewModel::stopPlayback,
                                onRenameRecording = viewModel::renameRecording,
                                onDeleteRecording = viewModel::deleteRecording,
                                noiseCleaning = noiseCleaning,
                                onRemoveNoise = viewModel::removeNoise,
                                onRetake = { recording, position ->
                                    viewModel.stopPlayback()
                                    editViewModel.openRetake(recording, position)
                                },
                                onOpenEqualizer = { recording, position ->
                                    viewModel.stopPlayback()
                                    editViewModel.openEqualizer(recording, position)
                                },
                                undoableRecordingId = undoable?.after?.id,
                                onUndoRetake = {
                                    viewModel.stopPlayback()
                                    editViewModel.undoRetake()
                                },
                                onGoToStudio = { currentDestination = StudioDestination.STUDIO },
                                onShowMessage = viewModel::postSnackbar
                            )
                        }

                        StudioDestination.VIDEO -> {
                            val project = videoProject
                            val recorder = videoRecorder
                            val player = dubPlayer
                            when {
                                project == null -> VideoListScreen(
                                    projects = videoProjects,
                                    studioTitle = settings.activeScriptTitle,
                                    studioScript = settings.activeScriptText,
                                    onOpen = videoViewModel::openProject,
                                    onCreate = videoViewModel::createProject,
                                    importState = videoImport,
                                    onImport = videoViewModel::importVideo,
                                    onDismissImportError = videoViewModel::dismissImportError,
                                    onDelete = videoViewModel::deleteProject
                                )
                                recorder != null && player != null -> DubScreen(
                                    project = project,
                                    state = recorder,
                                    player = player,
                                    fontSizeSp = settings.fontSizeSp,
                                    showTones = settings.toneMarksEnabled,
                                    onClose = videoViewModel::closeRecorder,
                                    onSelectPart = videoViewModel::selectPart,
                                    onStart = videoViewModel::startDub,
                                    onFinish = videoViewModel::finishDub,
                                    onDiscard = videoViewModel::discardDub,
                                    onPreview = videoViewModel::openPreview
                                )
                                recorder != null -> VideoRecorderScreen(
                                    project = project,
                                    state = recorder,
                                    fontSizeSp = settings.fontSizeSp,
                                    isEyeFocus = settings.eyeFocusEnabled,
                                    onEyeFocusChange = videoViewModel::setEyeFocus,
                                    isBackCamera = settings.isBackCamera,
                                    showTones = settings.toneMarksEnabled,
                                    onBackCameraChange = videoViewModel::setBackCamera,
                                    onCameraReady = videoViewModel::onCameraReady,
                                    onClose = videoViewModel::closeRecorder,
                                    onSelectPart = videoViewModel::selectPart,
                                    onStart = videoViewModel::startTake,
                                    onTogglePause = videoViewModel::togglePause,
                                    onFinish = videoViewModel::finishTake,
                                    onDiscard = videoViewModel::discardTake
                                )
                                else -> VideoProjectScreen(
                                    project = project,
                                    export = videoExport?.takeIf { it.projectId == project.id },
                                    onBack = { videoViewModel.openProject(null) },
                                    onDelete = { videoViewModel.deleteProject(project) },
                                    onRecord = videoViewModel::openRecorder,
                                    onEditPart = videoViewModel::editPart,
                                    onAddPart = videoViewModel::addPart,
                                    onDeletePart = videoViewModel::deletePart,
                                    onPreviewDub = videoViewModel::openPreview,
                                    onSourceVolumeChange = videoViewModel::setSourceVolume,
                                    noise = settings.videoNoise,
                                    onNoiseChange = videoViewModel::setVideoNoise,
                                    onExport = videoViewModel::exportProject,
                                    onCancelExport = videoViewModel::cancelExport
                                )
                            }
                            val preview = dubPreview
                            val source = project?.sourcePath
                            if (preview != null && project != null && source != null) {
                                DubPreviewDialog(Uri.fromFile(File(source)), project.sourceVolume, preview, videoViewModel::closePreview)
                            }
                        }

                        StudioDestination.SCRIPTS -> {
                            ScriptsScreen(
                                scripts = scripts,
                                defaultWpm = settings.wpm,
                                onSaveScript = viewModel::upsertScriptInLibrary,
                                onDeleteScript = viewModel::deleteScript,
                                onUseInStudio = { script ->
                                    viewModel.loadScriptIntoStudio(script)
                                    currentDestination = StudioDestination.STUDIO
                                },
                                onShowMessage = viewModel::postSnackbar
                            )
                        }
                    }
                }
            }
        }
    }

    equalizer?.takeUnless { it.isHidden }?.let { state ->
        EqualizerSheet(
            state = state,
            presets = eqPresets,
            isPlaying = isPreviewing,
            onChange = editViewModel::changeEqualizer,
            onTogglePreview = editViewModel::toggleEqualizerPreview,
            onSavePreset = editViewModel::savePreset,
            onDeletePreset = editViewModel::deletePreset,
            onUseForNewChange = editViewModel::setUseForNew,
            onApply = editViewModel::applyEqualizer,
            onDismiss = editViewModel::closeEqualizer
        )
    }
}

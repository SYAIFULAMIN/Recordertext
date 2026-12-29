package com.example.ui.screens

import com.example.ui.components.toneStyles
import com.example.ui.components.addTones
import com.example.data.model.TonedText
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.SyncMode
import com.example.data.model.TimedSegment
import com.example.data.repository.TeleprompterSettings
import com.example.ui.RecordingPhase
import com.example.ui.StudioUiState
import com.example.ui.components.LiveStudioWaveform
import com.example.ui.components.ScriptEditorSheet
import com.example.ui.components.TeleprompterSettingsSheet
import com.example.ui.components.UpdateNotice
import com.example.ui.UpdateState
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun StudioScreen(
    studioState: StudioUiState,
    settings: TeleprompterSettings,
    onUpdateScript: (title: String, body: String) -> Unit,
    onSaveScriptToLibrary: (title: String?, body: String) -> Unit,
    onLoadSampleScript: () -> Unit,
    onUpdateWpm: (Int) -> Unit,
    onUpdateTargetDuration: (Int?) -> Unit,
    onUpdateFontSize: (Int) -> Unit,
    onUpdateSyncMode: (SyncMode) -> Unit,
    onUpdateCountdown: (Boolean) -> Unit,
    onUpdateFocusDimming: (Boolean) -> Unit,
    onUpdateToneMarks: (Boolean) -> Unit,
    onUpdateLightTheme: (Boolean) -> Unit,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopAndSaveRecording: () -> Unit,
    onCancelRecording: () -> Unit,
    onAdvanceNextSegment: () -> Unit,
    onJumpToSegment: (Int) -> Unit,
    onShowMessage: (String) -> Unit,
    updateState: UpdateState,
    onCheckUpdate: () -> Unit,
    onUpdateApp: () -> Unit,
    onDismissUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedBanner by remember { mutableStateOf(false) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            permissionDeniedBanner = false
            onStartRecording()
        } else {
            permissionDeniedBanner = true
        }
    }

    val isRecordingOrPaused = studioState.recordingPhase == RecordingPhase.RECORDING ||
        studioState.recordingPhase == RecordingPhase.PAUSED
    val isIdle = studioState.recordingPhase == RecordingPhase.IDLE

    val pasteFromClipboard: () -> Unit = {
        val pasted = clipboardManager.getText()?.text?.trim().orEmpty()
        if (pasted.isBlank()) {
            onShowMessage(context.getString(R.string.clipboard_empty))
        } else {
            val inferredTitle = pasted.lineSequence().firstOrNull()?.take(36)?.trim().orEmpty()
            onUpdateScript(
                settings.activeScriptTitle.ifBlank { inferredTitle },
                pasted
            )
            onShowMessage(context.getString(R.string.pasted_from_clipboard))
        }
    }

    val triggerStartRecord: () -> Unit = {
        if (hasAudioPermission) {
            onStartRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top Broadcast Header
            StudioTopBar(
                phase = studioState.recordingPhase,
                scriptTitle = settings.activeScriptTitle,
                wordCount = studioState.wordCount,
                estimatedTotalMs = studioState.estimatedTotalMs,
                isIdle = isIdle,
                hasScript = studioState.segments.isNotEmpty(),
                onPasteClick = pasteFromClipboard,
                onEditClick = { showEditorSheet = true },
                onSettingsClick = { showSettingsSheet = true }
            )

            if (isIdle && updateState.release != null && !updateState.isDismissed) {
                UpdateNotice(
                    state = updateState,
                    onUpdate = onUpdateApp,
                    onDismiss = onDismissUpdate,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                )
            }

            // Sync mode & pacing strip when script exists
            AnimatedVisibility(visible = studioState.segments.isNotEmpty()) {
                PacingControlStrip(
                    syncMode = settings.syncMode,
                    wpm = settings.wpm,
                    targetDurationSec = studioState.targetDurationSec,
                    isEditable = isIdle,
                    onToggleMode = {
                        val next = if (settings.syncMode == SyncMode.AUTO) SyncMode.TAP else SyncMode.AUTO
                        onUpdateSyncMode(next)
                    },
                    onOpenSettings = { showSettingsSheet = true }
                )
            }

            // Permission rationale banner if denied
            AnimatedVisibility(visible = permissionDeniedBanner && !hasAudioPermission) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.permission_mic_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(R.string.permission_mic_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        TextButton(
                            onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            modifier = Modifier.testTag("grant_mic_permission_button")
                        ) {
                            Text(stringResource(R.string.permission_mic_grant))
                        }
                    }
                }
            }

            // Central Teleprompter Stage
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (studioState.segments.isEmpty()) {
                    EmptyTeleprompterStage(
                        onPasteClick = pasteFromClipboard,
                        onWriteClick = { showEditorSheet = true },
                        onLoadSampleClick = onLoadSampleScript
                    )
                } else {
                    SynchronizedTeleprompterStage(
                        segments = studioState.segments,
                        activeIndex = studioState.activeSegmentIndex,
                        activeProgress = studioState.activeSegmentProgress,
                        phase = studioState.recordingPhase,
                        syncMode = settings.syncMode,
                        fontSizeSp = settings.fontSizeSp,
                        focusDimmingEnabled = settings.focusDimmingEnabled,
                        showTones = settings.toneMarksEnabled,
                        onSegmentTap = { idx ->
                            if (isRecordingOrPaused) {
                                onJumpToSegment(idx)
                            } else {
                                showEditorSheet = true
                            }
                        }
                    )
                }
            }

            // Bottom Studio Recording Deck
            StudioTransportConsole(
                studioState = studioState,
                syncMode = settings.syncMode,
                hasScript = studioState.segments.isNotEmpty(),
                onStartRecord = triggerStartRecord,
                onPauseRecord = onPauseRecording,
                onResumeRecord = onResumeRecording,
                onStopAndSave = onStopAndSaveRecording,
                onCancel = onCancelRecording,
                onAdvanceNextSegment = onAdvanceNextSegment,
                onSaveScriptClick = {
                    if (settings.activeScriptText.isNotBlank()) {
                        onSaveScriptToLibrary(settings.activeScriptTitle.ifBlank { null }, settings.activeScriptText)
                    } else {
                        showEditorSheet = true
                    }
                },
                onOpenSettings = { showSettingsSheet = true }
            )
        }

        // Countdown 3-2-1 overlay
        AnimatedVisibility(
            visible = studioState.recordingPhase == RecordingPhase.COUNTDOWN,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            CountdownOverlay(
                seconds = studioState.countdownSeconds,
                onCancel = onCancelRecording
            )
        }
    }

    if (showEditorSheet) {
        ScriptEditorSheet(
            initialTitle = settings.activeScriptTitle,
            initialText = settings.activeScriptText,
            wpm = settings.wpm,
            confirmLabel = "Terapkan ke Studio",
            showSaveToLibraryAction = true,
            onDismiss = { showEditorSheet = false },
            onConfirm = { title, body, alsoSave ->
                onUpdateScript(title, body)
                if (alsoSave && body.isNotBlank()) {
                    onSaveScriptToLibrary(title.ifBlank { null }, body)
                }
                showEditorSheet = false
            },
            onNotifyClipboardEmpty = {
                onShowMessage(context.getString(R.string.clipboard_empty))
            }
        )
    }

    if (showSettingsSheet) {
        TeleprompterSettingsSheet(
            settings = settings,
            targetDurationSec = studioState.targetDurationSec,
            estimatedTotalMs = studioState.estimatedTotalMs,
            onWpmChange = onUpdateWpm,
            onTargetDurationChange = onUpdateTargetDuration,
            onFontSizeChange = onUpdateFontSize,
            onSyncModeChange = onUpdateSyncMode,
            onCountdownChange = onUpdateCountdown,
            onFocusDimmingChange = onUpdateFocusDimming,
            onToneMarksChange = onUpdateToneMarks,
            onLightThemeChange = onUpdateLightTheme,
            updateState = updateState,
            onCheckUpdate = onCheckUpdate,
            onUpdateApp = onUpdateApp,
            onDismiss = { showSettingsSheet = false }
        )
    }
}

@Composable
private fun StudioTopBar(
    phase: RecordingPhase,
    scriptTitle: String,
    wordCount: Int,
    estimatedTotalMs: Long,
    isIdle: Boolean,
    hasScript: Boolean,
    onPasteClick: () -> Unit,
    onEditClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "rec_dot_alpha"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val (badgeColor, badgeText) = when (phase) {
                    RecordingPhase.RECORDING -> MaterialTheme.colorScheme.primary to "Merekam"
                    RecordingPhase.PAUSED -> MaterialTheme.colorScheme.secondary to "Jeda"
                    RecordingPhase.COUNTDOWN -> MaterialTheme.colorScheme.secondary to "Bersiap"
                    RecordingPhase.IDLE -> MaterialTheme.colorScheme.secondary to ""
                }

                if (phase != RecordingPhase.IDLE) Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    badgeColor.copy(
                                        alpha = if (phase == RecordingPhase.RECORDING) pulseAlpha else 1f
                                    )
                                )
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor
                        )
                    }
                }

                Text(
                    text = scriptTitle.ifBlank { stringResource(R.string.studio_title) },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (hasScript) {
                Text(
                    text = "$wordCount kata • Est. ${ScriptTimingEngine.formatTimecode(estimatedTotalMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
        }

        if (isIdle) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPasteClick,
                    modifier = Modifier.testTag("studio_top_paste_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = stringResource(R.string.action_paste_text),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.testTag("studio_top_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EditNote,
                        contentDescription = stringResource(R.string.action_edit_script),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(
                    onClick = onSettingsClick,
                    modifier = Modifier.testTag("studio_top_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.cd_settings),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PacingControlStrip(
    syncMode: SyncMode,
    wpm: Int,
    targetDurationSec: Int?,
    isEditable: Boolean,
    onToggleMode: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = { if (isEditable) onToggleMode() },
            enabled = isEditable,
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f)
                .testTag("sync_mode_toggle_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (syncMode == SyncMode.AUTO) Icons.Rounded.AutoMode else Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (syncMode == SyncMode.AUTO) {
                        stringResource(R.string.sync_mode_auto)
                    } else {
                        stringResource(R.string.sync_mode_tap)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Surface(
            onClick = { if (isEditable) onOpenSettings() },
            enabled = isEditable,
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            modifier = Modifier.testTag("pace_chip_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = if (targetDurationSec != null) {
                        "Target ${ScriptTimingEngine.formatTimecode(targetDurationSec * 1000L)}"
                    } else {
                        "$wpm KPM"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
private fun EmptyTeleprompterStage(
    onPasteClick: () -> Unit,
    onWriteClick: () -> Unit,
    onLoadSampleClick: () -> Unit
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_studio_banner_1798343130567)
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                ) {
                    AsyncImage(
                        model = R.drawable.img_studio_banner_1798343130567,
                        contentDescription = stringResource(R.string.cd_studio_banner),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                    )
                                )
                            )
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.empty_studio_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.empty_studio_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(6.dp))

                    Button(
                        onClick = onPasteClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("empty_paste_script_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_paste_text),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onWriteClick,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("empty_write_script_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Tulis Manual")
                        }

                        OutlinedButton(
                            onClick = onLoadSampleClick,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("empty_sample_script_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(stringResource(R.string.action_try_sample))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SynchronizedTeleprompterStage(
    segments: List<TimedSegment>,
    activeIndex: Int,
    activeProgress: Float,
    phase: RecordingPhase,
    syncMode: SyncMode,
    fontSizeSp: Int,
    focusDimmingEnabled: Boolean,
    showTones: Boolean,
    onSegmentTap: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    val isLive = phase == RecordingPhase.RECORDING || phase == RecordingPhase.PAUSED

    // Smooth auto-scroll so the active line remains right in the narrator's top-third focus zone
    LaunchedEffect(activeIndex, isLive) {
        if (isLive && activeIndex in segments.indices) {
            listState.animateScrollToItem(
                index = activeIndex,
                scrollOffset = -100
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("teleprompter_list")
        ) {
            itemsIndexed(segments, key = { idx, seg -> "${idx}_${seg.startMs}" }) { index, segment ->
                val isActive = isLive && index == activeIndex
                val isCompleted = isLive && index < activeIndex
                val isNext = isLive && index == activeIndex + 1

                TeleprompterSegmentCard(
                    segment = segment,
                    index = index,
                    totalCount = segments.size,
                    isActive = isActive,
                    isCompleted = isCompleted,
                    isNext = isNext,
                    isLive = isLive,
                    syncMode = syncMode,
                    progress = if (isActive) activeProgress else if (isCompleted) 1f else 0f,
                    fontSizeSp = fontSizeSp,
                    dimInactive = focusDimmingEnabled && isLive,
                    showTones = showTones,
                    onClick = { onSegmentTap(index) }
                )
            }
        }

        // Subtle atmospheric top & bottom vignette gradients for studio readability
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.background, Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, MaterialTheme.colorScheme.background)
                    )
                )
        )
    }
}

@Composable
private fun TeleprompterSegmentCard(
    segment: TimedSegment,
    index: Int,
    totalCount: Int,
    isActive: Boolean,
    isCompleted: Boolean,
    isNext: Boolean,
    isLive: Boolean,
    syncMode: SyncMode,
    progress: Float,
    fontSizeSp: Int,
    dimInactive: Boolean,
    showTones: Boolean,
    onClick: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = when {
            isActive -> MaterialTheme.colorScheme.surfaceContainerHigh
            isNext -> MaterialTheme.colorScheme.surface
            else -> MaterialTheme.colorScheme.surface.copy(alpha = if (dimInactive) 0.5f else 0.9f)
        },
        label = "segment_bg"
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            isActive -> MaterialTheme.colorScheme.primary
            isNext -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "segment_border"
    )

    val textAlpha = when {
        !dimInactive -> 1f
        isActive -> 1f
        isNext -> 0.78f
        isCompleted -> 0.34f
        else -> 0.45f
    }

    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val cueHighlightColor = MaterialTheme.colorScheme.secondary

    // Karaoke-style word sweep during AUTO recording mode so narrator stays perfectly on tempo
    val toned = remember(segment.text, showTones) { TonedText.of(segment.text, showTones) }
    val toneStyles = toneStyles()
    val styledText = remember(toned, toneStyles, isActive, progress, syncMode, primaryTextColor, cueHighlightColor, textAlpha) {
        if (isActive && syncMode == SyncMode.AUTO) {
            val words = toned.text.split(" ")
            val spokenCount = (words.size * progress).toInt().coerceIn(0, words.size)
            buildAnnotatedString {
                words.forEachIndexed { wIdx, word ->
                    val style = when {
                        wIdx < spokenCount -> SpanStyle(
                            color = primaryTextColor.copy(alpha = 0.62f),
                            fontWeight = FontWeight.Medium
                        )
                        wIdx == spokenCount -> SpanStyle(
                            color = cueHighlightColor,
                            fontWeight = FontWeight.Bold
                        )
                        else -> SpanStyle(
                            color = primaryTextColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    withStyle(style) {
                        append(word)
                        if (wIdx < words.lastIndex) append(" ")
                    }
                }
                addTones(toned, toneStyles, from = words.take(spokenCount).sumOf { it.length + 1 })
            }
        } else {
            buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = primaryTextColor.copy(alpha = textAlpha),
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                    )
                ) {
                    append(toned.text)
                }
                addTones(toned, toneStyles, alpha = textAlpha)
            }
        }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .testTag("teleprompter_segment_$index")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${ScriptTimingEngine.formatTimecode(segment.startMs)} → ${ScriptTimingEngine.formatTimecode(segment.endMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha)
                )

                Text(
                    text = if (isActive) "Baca sekarang, ${index + 1} dari $totalCount" else "#${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha * 0.8f)
                )
            }

            Text(
                text = styledText,
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.4f).sp,
                modifier = Modifier.fillMaxWidth()
            )

            if (isActive && isLive) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

@Composable
private fun StudioTransportConsole(
    studioState: StudioUiState,
    syncMode: SyncMode,
    hasScript: Boolean,
    onStartRecord: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onStopAndSave: () -> Unit,
    onCancel: () -> Unit,
    onAdvanceNextSegment: () -> Unit,
    onSaveScriptClick: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val phase = studioState.recordingPhase
    val isLive = phase == RecordingPhase.RECORDING || phase == RecordingPhase.PAUSED
    val hasMoreSegments = studioState.activeSegmentIndex < studioState.segments.lastIndex
    var confirmDiscard by remember { mutableStateOf(false) }

    if (confirmDiscard && isLive) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Buang rekaman ini?") },
            text = { Text("Suara yang sudah direkam akan hilang dan tidak bisa dikembalikan.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onCancel()
                }) { Text("Buang") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Lanjut merekam") }
            }
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // In TAP sync mode during live recording, offer a big effortless Next Cue button
            AnimatedVisibility(visible = isLive && syncMode == SyncMode.TAP && studioState.segments.isNotEmpty()) {
                Button(
                    onClick = onAdvanceNextSegment,
                    enabled = hasMoreSegments,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("tap_next_cue_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (hasMoreSegments) {
                            "${stringResource(R.string.tap_next_cue)} (${studioState.activeSegmentIndex + 2}/${studioState.segments.size})"
                        } else {
                            "Kalimat terakhir. Tekan Simpan."
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Timecode + Live Waveform Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column {
                    Text(
                        text = ScriptTimingEngine.formatTimecode(studioState.elapsedMs, showTenths = true),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (phase == RecordingPhase.RECORDING) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("studio_timer_text")
                    )
                    if (studioState.estimatedTotalMs > 0L) {
                        Text(
                            text = "Target ${ScriptTimingEngine.formatTimecode(studioState.estimatedTotalMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                LiveStudioWaveform(
                    amplitudes = studioState.liveWaveform,
                    isRecording = phase == RecordingPhase.RECORDING,
                    isPaused = phase == RecordingPhase.PAUSED,
                    modifier = Modifier.weight(1f),
                    height = 40.dp
                )
            }

            // Primary Transport Buttons
            if (!isLive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = onSaveScriptClick,
                        modifier = Modifier.testTag("save_script_shortcut_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = stringResource(R.string.action_save_script),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Big Studio REC Button
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .border(2.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), CircleShape)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onStartRecord)
                            .testTag("record_start_button")
                    ) {
                        Icon(
                            imageVector = if (hasScript) Icons.Rounded.Mic else Icons.Rounded.FiberManualRecord,
                            contentDescription = stringResource(R.string.cd_record),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("console_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = stringResource(R.string.cd_settings),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { confirmDiscard = true },
                        modifier = Modifier.testTag("record_discard_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_discard),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            if (phase == RecordingPhase.RECORDING) onPauseRecord() else onResumeRecord()
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("record_pause_resume_button")
                    ) {
                        Icon(
                            imageVector = if (phase == RecordingPhase.RECORDING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (phase == RecordingPhase.RECORDING) R.string.cd_pause else R.string.cd_resume
                            ),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (phase == RecordingPhase.RECORDING) "Jeda" else "Lanjut")
                    }

                    Button(
                        onClick = onStopAndSave,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("record_stop_save_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.cd_stop),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownOverlay(
    seconds: Int,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Bersiap membaca",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(136.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
            ) {
                Text(
                    text = seconds.toString(),
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 64.sp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = "Tarik napas. Mikrofon menyala setelah hitungan selesai.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_countdown_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}

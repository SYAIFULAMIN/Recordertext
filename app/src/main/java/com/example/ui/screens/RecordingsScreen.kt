package com.example.ui.screens

import com.example.ui.components.SwipeToDelete
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.R
import com.example.audio.EqSettings
import com.example.audio.NoiseReductionLevel
import com.example.audio.PlaybackState
import com.example.data.local.RecordingEntity
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.SyncMode
import com.example.data.model.TimedSegment
import com.example.ui.NoiseCleaningState
import com.example.ui.components.InteractivePlaybackWaveform
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun RecordingsScreen(
    recordings: List<RecordingEntity>,
    selectedRecordingId: Long?,
    playbackState: PlaybackState,
    onSelectRecording: (RecordingEntity?) -> Unit,
    onOpenPlayback: (RecordingEntity, Boolean) -> Unit,
    onTogglePlayback: () -> Unit,
    onSeekPlayback: (Long) -> Unit,
    onSkipPlayback: (Long) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onStopPlayback: () -> Unit,
    onRenameRecording: (Long, String) -> Unit,
    onDeleteRecording: (RecordingEntity) -> Unit,
    noiseCleaning: NoiseCleaningState?,
    onRemoveNoise: (RecordingEntity, NoiseReductionLevel) -> Unit,
    onRetake: (RecordingEntity, Long) -> Unit,
    onOpenEqualizer: (RecordingEntity, Long) -> Unit,
    undoableRecordingId: Long?,
    onUndoRetake: () -> Unit,
    onGoToStudio: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    tabs: @Composable () -> Unit = {}
) {
    val selectedRecording = remember(recordings, selectedRecordingId) {
        recordings.firstOrNull { it.id == selectedRecordingId }
    }

    var recordingPendingDelete by remember { mutableStateOf<RecordingEntity?>(null) }
    var recordingPendingRename by remember { mutableStateOf<RecordingEntity?>(null) }
    var recordingPendingNoise by remember { mutableStateOf<RecordingEntity?>(null) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isExpanded = maxWidth >= 800.dp

        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                RecordingsListPane(
                    recordings = recordings,
                    selectedId = selectedRecording?.id,
                    onCardClick = { rec ->
                        onSelectRecording(rec)
                        onOpenPlayback(rec, true)
                    },
                    onRenameClick = { recordingPendingRename = it },
                    onDeleteClick = { recordingPendingDelete = it },
                    onGoToStudio = onGoToStudio,
                    tabs = tabs,
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(
                    modifier = Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                ) {
                    if (selectedRecording != null) {
                        SyncedPlayerPane(
                            recording = selectedRecording,
                            playbackState = playbackState,
                            showBackButton = false,
                            onBack = {
                                onStopPlayback()
                                onSelectRecording(null)
                            },
                            onTogglePlayback = {
                                if (playbackState.loadedRecordingId == selectedRecording.id) onTogglePlayback()
                                else onOpenPlayback(selectedRecording, true)
                            },
                            onSeekPlayback = { ms ->
                                if (playbackState.loadedRecordingId != selectedRecording.id) onOpenPlayback(selectedRecording, false)
                                onSeekPlayback(ms)
                            },
                            onSkipPlayback = onSkipPlayback,
                            onSetPlaybackSpeed = onSetPlaybackSpeed,
                            onRenameClick = { recordingPendingRename = selectedRecording },
                            onDeleteClick = { recordingPendingDelete = selectedRecording },
                            noiseCleaning = noiseCleaning,
                            onRemoveNoiseClick = { recordingPendingNoise = selectedRecording },
                            onRetakeClick = { onRetake(selectedRecording, it) },
                            onEqualizerClick = { onOpenEqualizer(selectedRecording, it) },
                            canUndoRetake = undoableRecordingId == selectedRecording.id,
                            onUndoRetake = onUndoRetake,
                            onShowMessage = onShowMessage
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Pilih rekaman untuk memutar dengan teks tersinkronisasi",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(32.dp)
                            )
                        }
                    }
                }
            }
        } else {
            if (selectedRecording != null) {
                BackHandler {
                    onStopPlayback()
                    onSelectRecording(null)
                }
                SyncedPlayerPane(
                    recording = selectedRecording,
                    playbackState = playbackState,
                    showBackButton = true,
                    onBack = {
                        onStopPlayback()
                        onSelectRecording(null)
                    },
                    onTogglePlayback = {
                        if (playbackState.loadedRecordingId == selectedRecording.id) onTogglePlayback()
                        else onOpenPlayback(selectedRecording, true)
                    },
                    onSeekPlayback = { ms ->
                        if (playbackState.loadedRecordingId != selectedRecording.id) onOpenPlayback(selectedRecording, false)
                        onSeekPlayback(ms)
                    },
                    onSkipPlayback = onSkipPlayback,
                    onSetPlaybackSpeed = onSetPlaybackSpeed,
                    onRenameClick = { recordingPendingRename = selectedRecording },
                    onDeleteClick = { recordingPendingDelete = selectedRecording },
                    noiseCleaning = noiseCleaning,
                    onRemoveNoiseClick = { recordingPendingNoise = selectedRecording },
                    onRetakeClick = { onRetake(selectedRecording, it) },
                    onEqualizerClick = { onOpenEqualizer(selectedRecording, it) },
                    canUndoRetake = undoableRecordingId == selectedRecording.id,
                    onUndoRetake = onUndoRetake,
                    onShowMessage = onShowMessage
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    RecordingsListPane(
                        recordings = recordings,
                        selectedId = null,
                        onCardClick = { rec ->
                            onSelectRecording(rec)
                            onOpenPlayback(rec, true)
                        },
                        onRenameClick = { recordingPendingRename = it },
                        onDeleteClick = { recordingPendingDelete = it },
                        onGoToStudio = onGoToStudio,
                        tabs = tabs,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                    )
                }
            }
        }
    }

    recordingPendingRename?.let { target ->
        RenameRecordingDialog(
            initialTitle = target.title,
            onDismiss = { recordingPendingRename = null },
            onConfirm = { newTitle ->
                onRenameRecording(target.id, newTitle)
                recordingPendingRename = null
            }
        )
    }

    recordingPendingNoise?.let { target ->
        RemoveNoiseDialog(
            onDismiss = { recordingPendingNoise = null },
            onConfirm = { level ->
                onRemoveNoise(target, level)
                recordingPendingNoise = null
            }
        )
    }

    recordingPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { recordingPendingDelete = null },
            title = { Text("Hapus Rekaman?") },
            text = { Text("Audio \"${target.title}\" dan transkrip waktunya akan dihapus permanen dari perangkat.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selectedRecordingId == target.id) {
                            onSelectRecording(null)
                        }
                        onDeleteRecording(target)
                        recordingPendingDelete = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { recordingPendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun RecordingsListPane(
    recordings: List<RecordingEntity>,
    selectedId: Long?,
    onCardClick: (RecordingEntity) -> Unit,
    onRenameClick: (RecordingEntity) -> Unit,
    onDeleteClick: (RecordingEntity) -> Unit,
    onGoToStudio: () -> Unit,
    tabs: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.recordings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${recordings.size} rekaman suara",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        tabs()

        if (recordings.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.recordings_empty_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.recordings_empty_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = onGoToStudio,
                        modifier = Modifier.testTag("recordings_go_studio_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Mulai Merekam")
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("recordings_list")
            ) {
                items(recordings, key = { it.id }) { recording ->
                    SwipeToDelete(onDelete = { onDeleteClick(recording) }, modifier = Modifier.animateItem()) {
                        RecordingListCard(
                            recording = recording,
                            isSelected = recording.id == selectedId,
                            onClick = { onCardClick(recording) },
                            onShareClick = { shareAudioFile(context, recording) },
                            onRenameClick = { onRenameClick(recording) },
                            onDeleteClick = { onDeleteClick(recording) }
                        )
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun RecordingListCard(
    recording: RecordingEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onShareClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val dateLabel = remember(recording.createdAt) {
        historyDate(recording.createdAt)
    }
    val modeLabel = if (SyncMode.fromKey(recording.syncMode) == SyncMode.TAP) "Ketuk" else "${recording.wpmUsed} KPM"

    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .testTag("recording_card_${recording.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text(
                        text = ScriptTimingEngine.formatTimecode(recording.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (recording.scriptText.isNotBlank()) {
                Text(
                    text = recording.scriptText.replace("\n", " "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${recording.wordCount} kata • $modeLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShareClick,
                        modifier = Modifier.testTag("share_recording_${recording.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.action_share_audio),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onRenameClick,
                        modifier = Modifier.testTag("rename_recording_${recording.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Ubah judul",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.testTag("delete_recording_${recording.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedPlayerPane(
    recording: RecordingEntity,
    playbackState: PlaybackState,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSeekPlayback: (Long) -> Unit,
    onSkipPlayback: (Long) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit,
    noiseCleaning: NoiseCleaningState?,
    onRemoveNoiseClick: () -> Unit,
    onRetakeClick: (Long) -> Unit,
    onEqualizerClick: (Long) -> Unit,
    canUndoRetake: Boolean,
    onUndoRetake: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val segments = remember(recording.timedSegmentsJson) {
        ScriptTimingEngine.deserializeSegments(recording.timedSegmentsJson)
    }
    val waveformSamples = remember(recording.waveformCsv) {
        ScriptTimingEngine.decodeWaveform(recording.waveformCsv)
    }

    val isThisLoaded = playbackState.loadedRecordingId == recording.id
    val currentPosMs = if (isThisLoaded) playbackState.positionMs else 0L
    val totalDurMs = (if (isThisLoaded && playbackState.durationMs > 0L) playbackState.durationMs else recording.durationMs)
        .coerceAtLeast(1L)
    val isPlaying = isThisLoaded && playbackState.isPlaying

    val activeSegIdx = remember(segments, currentPosMs) {
        ScriptTimingEngine.activeSegmentIndexAt(segments, currentPosMs)
    }

    val markerFractions = remember(segments, totalDurMs) {
        segments.map { (it.startMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f) }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeSegIdx, isPlaying) {
        if (isPlaying && activeSegIdx in segments.indices) {
            listState.animateScrollToItem(activeSegIdx, scrollOffset = -90)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Player Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("player_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = recording.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (segments.isNotEmpty()) {
                IconButton(
                    onClick = {
                        val transcript = ScriptTimingEngine.exportTimestampedTranscript(recording.title, segments)
                        clipboard.setText(AnnotatedString(transcript))
                        onShowMessage(context.getString(R.string.copied_timed_script))
                    },
                    modifier = Modifier.testTag("copy_timed_script_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy_timed_script),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            IconButton(
                onClick = { shareAudioFile(context, recording) },
                modifier = Modifier.testTag("player_share_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = stringResource(R.string.action_share_audio),
                    modifier = Modifier.size(21.dp)
                )
            }

            IconButton(
                onClick = onRenameClick,
                modifier = Modifier.testTag("player_rename_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Ubah judul",
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.testTag("player_delete_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete),
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (playbackState.errorMessage != null && isThisLoaded) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = MaterialTheme.shapes.medium
            ) {
                Text(
                    text = playbackState.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        if (noiseCleaning != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (noiseCleaning.recordingId == recording.id) {
                        "Menghilangkan noise… ${(noiseCleaning.progress * 100).toInt()}%"
                    } else {
                        "Sedang membersihkan rekaman lain… ${(noiseCleaning.progress * 100).toInt()}%"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { noiseCleaning.progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                EditTool(
                    icon = Icons.Rounded.Mic,
                    label = "Rekam ulang",
                    onClick = { onRetakeClick(currentPosMs) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("player_retake_button")
                )
                EditTool(
                    icon = Icons.Rounded.CleaningServices,
                    label = "Hilangkan noise",
                    onClick = onRemoveNoiseClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("player_remove_noise_button")
                )
                EditTool(
                    icon = Icons.Rounded.Equalizer,
                    label = if (EqSettings.decode(recording.eqGains) != null) "Equalizer aktif" else "Equalizer",
                    onClick = { onEqualizerClick(currentPosMs) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("player_equalizer_button")
                )
            }
        }
        if (canUndoRetake) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Satu bagian sudah diganti.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onUndoRetake,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("player_undo_retake_button")
                ) { Text("Urungkan", color = MaterialTheme.colorScheme.secondary) }
            }
        }

        // Synced Transcript List
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (segments.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.player_no_script),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("synced_transcript_list")
                ) {
                    item {
                        Text(
                            text = stringResource(R.string.player_tap_line_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    itemsIndexed(segments, key = { i, s -> "${i}_${s.startMs}" }) { index, seg ->
                        val isActive = index == activeSegIdx
                        PlaybackSegmentRow(
                            segment = seg,
                            isActive = isActive,
                            onClick = { onSeekPlayback(seg.startMs) }
                        )
                    }
                }
            }
        }

        // Bottom Interactive Playback Deck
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InteractivePlaybackWaveform(
                    samples = waveformSamples,
                    progressFraction = (currentPosMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f),
                    markerFractions = markerFractions,
                    onSeekFraction = { frac -> onSeekPlayback((frac * totalDurMs).toLong()) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ScriptTimingEngine.formatTimecode(currentPosMs, showTenths = true),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = ScriptTimingEngine.formatTimecode(totalDurMs),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Playback Speed Cycle Chip
                    val nextSpeed = when {
                        playbackState.playbackSpeed < 0.9f -> 1.0f
                        playbackState.playbackSpeed < 1.15f -> 1.25f
                        playbackState.playbackSpeed < 1.4f -> 1.5f
                        else -> 0.75f
                    }
                    TextButton(
                        onClick = { onSetPlaybackSpeed(nextSpeed) },
                        modifier = Modifier.testTag("playback_speed_button")
                    ) {
                        Text(
                            text = "${playbackState.playbackSpeed}x",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { onSkipPlayback(-5_000L) },
                        modifier = Modifier.testTag("player_rewind_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay5,
                            contentDescription = stringResource(R.string.cd_rewind),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onTogglePlayback,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(62.dp)
                            .testTag("player_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.cd_pause_playback else R.string.cd_play
                            ),
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { onSkipPlayback(5_000L) },
                        modifier = Modifier.testTag("player_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forward5,
                            contentDescription = stringResource(R.string.cd_forward),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Spacer balancing speed button
                    Spacer(Modifier.width(48.dp))
                }
            }
        }
    }
}

@Composable
private fun EditTool(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, shape = MaterialTheme.shapes.medium, modifier = modifier.heightIn(min = 64.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PlaybackSegmentRow(
    segment: TimedSegment,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
        label = "playback_seg_bg"
    )
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = bg,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("playback_segment_${segment.index}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${ScriptTimingEngine.formatTimecode(segment.startMs)} – ${ScriptTimingEngine.formatTimecode(segment.endMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = segment.text,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (isActive) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RemoveNoiseDialog(
    onDismiss: () -> Unit,
    onConfirm: (NoiseReductionLevel) -> Unit
) {
    var level by remember { mutableStateOf(NoiseReductionLevel.MEDIUM) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hilangkan Noise") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Hasilnya disimpan sebagai rekaman baru. Rekaman asli tetap ada.",
                    style = MaterialTheme.typography.bodyMedium
                )
                NoiseReductionLevel.entries.forEach { option ->
                    val selected = option == level
                    Surface(
                        onClick = { level = option },
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("noise_level_${option.name}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(level) }) { Text("Mulai") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun RenameRecordingDialog(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ubah Judul Rekaman") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.hint_recording_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title) },
                enabled = title.isNotBlank()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun shareAudioFile(context: Context, recording: RecordingEntity) {
    val file = File(recording.filePath)
    if (!file.exists()) return
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, recording.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan Audio Narasi"))
    }
}

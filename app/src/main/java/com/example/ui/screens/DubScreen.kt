package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.VideoProjectEntity
import com.example.ui.DubPreview
import com.example.ui.VideoPhase
import com.example.ui.VideoRecorderState
import kotlinx.coroutines.delay

/** Mengisi suara video impor: video di atas, naskah di bawahnya. Suara mulai dari posisi video yang dipilih. */
@Composable
fun DubScreen(
    project: VideoProjectEntity,
    state: VideoRecorderState,
    player: Player,
    fontSizeSp: Int,
    showTones: Boolean,
    onClose: () -> Unit,
    onSelectPart: (Int) -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
    onPreview: (Long) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val parts = remember(project.partsJson) { project.parts }
    val part = parts.getOrNull(state.partIndex) ?: return
    val isReady = state.phase == VideoPhase.READY
    var isGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted = it }
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { if (!isGranted) askPermission.launch(Manifest.permission.RECORD_AUDIO) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            isPlaying = player.isPlaying
            delay(100)
        }
    }
    // Mikrofon dimatikan sistem saat aplikasi ditinggalkan, jadi yang sudah terekam langsung disimpan
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        when (state.phase) {
            VideoPhase.COUNTDOWN -> onDiscard()
            VideoPhase.RECORDING -> onFinish()
            else -> player.pause()
        }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    VolumeKeys(isEnabled = isGranted && !(isReady && part.clipPath != null)) { isUp ->
        if (isReady) onStart() else if (isUp && state.phase == VideoPhase.RECORDING) onFinish()
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(modifier = Modifier.widthIn(max = 720.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose, enabled = state.phase != VideoPhase.SAVING) {
                        Icon(Icons.Rounded.Close, contentDescription = if (isReady) "Tutup isi suara" else "Batalkan rekaman")
                    }
                    Column {
                        Text(
                            text = "Bagian ${state.partIndex + 1} dari ${parts.size}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = when (state.phase) {
                                VideoPhase.READY ->
                                    if (part.clipPath != null) "Sudah diisi, mulai ${clock(part.atMs)}" else "Suara mulai di ${clock(position)}"
                                VideoPhase.COUNTDOWN -> "Mulai dalam ${state.countdown}"
                                VideoPhase.SAVING -> "Menyimpan…"
                                else -> "Merekam, ${clock(state.elapsedMs)}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                AndroidView(
                    factory = { PlayerView(it).apply { useController = false } },
                    update = { it.player = player },
                    modifier = Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "Tampilan video" }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (isPlaying) player.pause() else player.playFromStartIfEnded() }, enabled = isReady) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Jeda video" else "Lihat video"
                        )
                    }
                    Slider(
                        value = position.toFloat().coerceAtMost(duration.toFloat()),
                        onValueChange = {
                            position = it.toLong()
                            player.seekTo(position)
                        },
                        enabled = isReady,
                        valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Posisi video" }
                    )
                    Text(
                        text = "${clock(position)} / ${clock(duration)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Teleprompter(part, state, fontSizeSp, showTones, Modifier.weight(1f))
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    !isGranted -> {
                        Text(
                            "Izinkan mikrofon untuk merekam. Bila tidak muncul, buka izin aplikasi di pengaturan HP.",
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        PrimaryButton("Izinkan") { askPermission.launch(Manifest.permission.RECORD_AUDIO) }
                    }
                    isReady -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (part.clipPath != null) Box(Modifier.weight(1f)) { SecondaryButton("Dengarkan") { onPreview(part.atMs) } }
                        Box(Modifier.weight(1f)) { PrimaryButton(if (part.clipPath != null) "Rekam ulang" else "Rekam suara", onStart) }
                    }
                    state.phase == VideoPhase.COUNTDOWN -> SecondaryButton("Batal", onDiscard)
                    state.phase == VideoPhase.RECORDING -> Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) { SecondaryButton("Ulangi", onDiscard) }
                        Box(Modifier.weight(1f)) { PrimaryButton("Selesai", onFinish) }
                    }
                }
                PartStrip(parts, state, onSelectPart)
            }
        }
    }
}

/** Video asli dan suara baru diputar bersama, sebelum disimpan jadi satu. */
@Composable
fun DubPreviewDialog(source: Uri, sourceVolume: Float, preview: DubPreview, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val voiceUri = preview.voice
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (voiceUri == null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("Menyiapkan suara…") }
                } else {
                    val voice = remember { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(voiceUri)); prepare() } }
                    val video = remember {
                        ExoPlayer.Builder(context).build().apply {
                            setMediaItem(MediaItem.fromUri(source), preview.fromMs)
                            volume = sourceVolume
                            addListener(object : Player.Listener {
                                // Suara selalu mengikuti video, juga saat dijeda atau digeser
                                override fun onEvents(player: Player, events: Player.Events) {
                                    if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) {
                                        voice.seekTo(player.currentPosition)
                                        voice.playWhenReady = player.isPlaying
                                    }
                                }
                            })
                            prepare()
                            play()
                        }
                    }
                    DisposableEffect(Unit) {
                        onDispose {
                            video.release()
                            voice.release()
                        }
                    }
                    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { video.pause() }
                    AndroidView(
                        factory = { PlayerView(it).apply { player = video } },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
                TextButton(onClick = onDismiss, modifier = Modifier.padding(8.dp)) { Text("Tutup", color = Color.White) }
            }
        }
    }
}

private fun Player.playFromStartIfEnded() {
    if (playbackState == Player.STATE_ENDED) seekTo(0)
    play()
}

internal fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

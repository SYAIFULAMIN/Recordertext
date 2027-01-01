package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.AnimatedVisibility
import com.example.ui.components.ConfirmDelete
import com.example.ui.components.SwipeToDelete
import com.example.ui.components.ToneEditor
import com.example.data.model.Tone
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.audio.NoiseReductionLevel
import com.example.R
import com.example.data.local.VideoProjectEntity
import com.example.data.model.VideoPart
import com.example.data.repository.toMediaItem
import com.example.ui.VideoExportState
import com.example.ui.VideoImportState
import kotlin.math.roundToInt

@Composable
fun VideoListScreen(
    projects: List<VideoProjectEntity>?,
    studioTitle: String,
    studioScript: String,
    onOpen: (Long) -> Unit,
    onCreate: (title: String, script: String, isLandscape: Boolean) -> Unit,
    importState: VideoImportState?,
    onImport: (video: Uri, title: String, script: String) -> Unit,
    onDismissImportError: () -> Unit,
    onDelete: (VideoProjectEntity) -> Unit
) {
    var deleting by remember { mutableStateOf<VideoProjectEntity?>(null) }
    var isCreating by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked = it }
    val pickVideo = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.nav_video),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!projects.isNullOrEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { isCreating = true }, modifier = Modifier.weight(1f)) { Text("Buat video") }
                    OutlinedButton(onClick = pickVideo, modifier = Modifier.weight(1f)) {
                        Text("Impor video", color = MaterialTheme.colorScheme.onBackground)
                    }
                }
            }
            if (projects?.isEmpty() == true) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Rekam video per bagian",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Naskah dibagi menjadi beberapa bagian. Rekam satu per satu sambil membaca, lalu gabungkan.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = { isCreating = true }) { Text("Buat video") }
                    Text(
                        text = "Videonya sudah ada? Impor, lalu isi suaranya sambil membaca naskah.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 20.dp)
                    )
                    OutlinedButton(onClick = pickVideo) { Text("Impor video", color = MaterialTheme.colorScheme.onBackground) }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(projects.orEmpty(), key = { it.id }) { project ->
                        SwipeToDelete(onDelete = { deleting = project }, modifier = Modifier.animateItem()) {
                            ProjectCard(project) { onOpen(project.id) }
                        }
                    }
                    item {
                        Text(
                            text = "Geser kartu ke kiri untuk menghapus.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }
    deleting?.let { DeleteProjectDialog(it.title, onDismiss = { deleting = null }) { onDelete(it) } }
    picked?.let { video ->
        NewVideoDialog(
            initialTitle = studioTitle,
            initialScript = studioScript,
            isImport = true,
            onDismiss = { picked = null },
            onCreate = { title, script, _ ->
                picked = null
                onImport(video, title, script)
            }
        )
    }
    importState?.let { state ->
        AlertDialog(
            onDismissRequest = { if (state.error != null) onDismissImportError() },
            title = { Text(if (state.error == null) "Menyalin video…" else "Video belum bisa diimpor") },
            text = { if (state.error == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else Text(state.error) },
            confirmButton = { if (state.error != null) TextButton(onClick = onDismissImportError) { Text("Mengerti") } }
        )
    }
    if (isCreating) {
        NewVideoDialog(
            initialTitle = studioTitle,
            initialScript = studioScript,
            onDismiss = { isCreating = false },
            onCreate = { title, script, isLandscape ->
                isCreating = false
                onCreate(title, script, isLandscape)
            }
        )
    }
}

@Composable
private fun ProjectCard(project: VideoProjectEntity, onClick: () -> Unit) {
    val parts = remember(project.partsJson) { project.parts }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = project.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${projectLabel(project)}, ${parts.count { it.clipPath != null }} dari ${parts.size} bagian ${if (project.sourcePath != null) "diisi suara" else "direkam"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NewVideoDialog(
    initialTitle: String,
    initialScript: String,
    onDismiss: () -> Unit,
    isImport: Boolean = false,
    onCreate: (String, String, Boolean) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var script by rememberSaveable { mutableStateOf(initialScript) }
    var isLandscape by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isImport) "Isi suara video" else "Buat video") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!isImport) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false, true).forEach { landscape ->
                        FilterChip(
                            selected = isLandscape == landscape,
                            onClick = { isLandscape = landscape },
                            label = { Text(orientationLabel(landscape)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Judul") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = script,
                    onValueChange = { script = it },
                    label = { Text("Naskah") },
                    supportingText = { Text("Baris kosong memisahkan bagian. Tanpa baris kosong, dibagi sekitar 10 detik.") },
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth().testTag("video_script")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(title, script, isLandscape) }, enabled = script.isNotBlank()) { Text("Bagi naskah") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
fun VideoProjectScreen(
    project: VideoProjectEntity,
    export: VideoExportState?,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onRecord: (Int) -> Unit,
    onEditPart: (index: Int, text: String, targetMs: Long) -> Unit,
    onAddPart: (String) -> Unit,
    onDeletePart: (Int) -> Unit,
    onPreviewDub: (fromMs: Long) -> Unit,
    onSourceVolumeChange: (Float) -> Unit,
    noise: NoiseReductionLevel?,
    onNoiseChange: (NoiseReductionLevel?) -> Unit,
    onExport: () -> Unit,
    onCancelExport: () -> Unit
) {
    val parts = remember(project.partsJson) { project.parts }
    val nextPart = parts.indexOfFirst { it.clipPath == null }
    val isExporting = export != null && export.uri == null && export.error == null
    val isDub = project.sourcePath != null
    var isPlaying by remember { mutableStateOf(false) }
    var playFrom by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${projectLabel(project)}, ${wholeSeconds(parts.sumOf { if (it.clipPath != null) it.clipMs else it.targetMs })}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { confirmDelete = true }, enabled = !isExporting) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus proyek video")
                }
            }
            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) {
                itemsIndexed(parts) { index, part ->
                    PartRow(
                        number = index + 1,
                        part = part,
                        enabled = !isExporting,
                        onClick = { onRecord(index) },
                        dubNote = if (isDub && part.clipPath != null) {
                            val other = VideoPart.overlapping(parts, index)
                            "mulai ${clock(part.atMs)}" + if (other != null) ", bertumpuk dengan bagian ${other + 1}" else ""
                        } else null,
                        onPlay = {
                            if (isDub) onPreviewDub(part.atMs) else {
                                playFrom = index
                                isPlaying = true
                            }
                        },
                        onEdit = { editing = index }
                    )
                }
                item {
                    TextButton(onClick = { editing = parts.size }, enabled = !isExporting, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Tambah bagian")
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isExporting) {
                    Text(
                        "${if (isDub) "Menyimpan" else "Menggabungkan"}… ${(export.progress * 100).toInt()}%. Biarkan aplikasi terbuka.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val progress by animateFloatAsState(export.progress, label = "gabung")
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = onCancelExport) { Text(stringResource(R.string.action_cancel)) }
                } else {
                    export?.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    AnimatedVisibility(
                        visibleState = remember(export?.uri) { MutableTransitionState(false) }.apply { targetState = export?.uri != null }
                    ) { export?.uri?.let { SavedVideo(it) } }
                    if (parts.any { it.clipPath != null }) {
                        OutlinedButton(onClick = {
                            if (isDub) onPreviewDub(0) else {
                                playFrom = null
                                isPlaying = true
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (isDub) "Putar dengan suara baru" else "Putar berurutan", color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                    if (isDub) SourceVolumeChoice(project.sourceVolume, onSourceVolumeChange)
                    if (parts.isNotEmpty() && nextPart < 0) NoiseChoice(noise, onNoiseChange)
                    // Video bisa lebih pendek dari naskahnya, jadi tidak semua bagian harus terisi
                    if (isDub && nextPart >= 0 && parts.any { it.clipPath != null }) {
                        OutlinedButton(onClick = onExport, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Simpan tanpa bagian yang kosong", color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                    if (parts.isNotEmpty()) {
                        Button(
                            onClick = { if (nextPart >= 0) onRecord(nextPart) else onExport() },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        ) {
                            Text(
                                when {
                                    nextPart >= 0 -> if (isDub) "Isi suara bagian ${nextPart + 1}" else "Rekam bagian ${nextPart + 1}"
                                    isDub -> "Simpan video"
                                    else -> "Gabungkan jadi satu video"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }

    if (isPlaying) ClipPlayer(parts, playFrom, project.isLandscape) { isPlaying = false }
    editing?.let { index ->
        PartDialog(
            part = parts.getOrNull(index),
            onDismiss = { editing = null },
            onSave = { text, targetMs ->
                editing = null
                if (index in parts.indices) onEditPart(index, text, targetMs) else onAddPart(text)
            },
            onDelete = {
                editing = null
                onDeletePart(index)
            }
        )
    }
    if (confirmDelete) DeleteProjectDialog(project.title, onDismiss = { confirmDelete = false }, onConfirm = onDelete)
}

@Composable
private fun PartRow(number: Int, part: VideoPart, enabled: Boolean, dubNote: String?, onClick: () -> Unit, onPlay: () -> Unit, onEdit: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClickLabel = "Rekam bagian $number", onClick = onClick)
            .padding(start = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$number",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.widthIn(min = 28.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = Tone.strip(part.text),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (part.clipPath != null) "${dubNote?.let { "Sudah diisi, $it" } ?: "Sudah direkam"}, ${wholeSeconds(part.clipMs)}" else "Target ${wholeSeconds(part.targetMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (part.clipPath != null) {
            IconButton(onClick = onPlay, enabled = enabled) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Putar bagian $number")
            }
        }
        IconButton(onClick = onEdit, enabled = enabled) {
            Icon(Icons.Rounded.Edit, contentDescription = "Ubah bagian $number", modifier = Modifier.size(20.dp))
        }
    }
}

/** [part] null berarti bagian baru. */
@Composable
private fun PartDialog(part: VideoPart?, onDismiss: () -> Unit, onSave: (String, Long) -> Unit, onDelete: () -> Unit) {
    var text by remember { mutableStateOf(part?.text.orEmpty()) }
    var target by remember { mutableStateOf((part?.targetMs ?: 10_000L) / 1000f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (part == null) "Tambah bagian" else "Ubah bagian") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Naskah bagian ini") },
                    supportingText = { Text("Sisipkan baris kosong untuk memecahnya jadi beberapa bagian.") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                if (text.isNotBlank()) ToneEditor(text) { text = it }
                if (part != null) {
                    Text("Target ${target.roundToInt()} detik")
                    Slider(
                        value = target,
                        onValueChange = { target = it },
                        valueRange = 2f..maxOf(60f, target),
                        modifier = Modifier.semantics { contentDescription = "Target durasi" }
                    )
                    TextButton(onClick = onDelete) { Text(if (part.clipPath != null) "Hapus bagian dan klipnya" else "Hapus bagian") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text, target.roundToInt() * 1000L) }, enabled = text.isNotBlank()) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun SavedVideo(uri: Uri) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (uri.authority == "media") "Tersimpan di Galeri, album SekaliTake." else "Video selesai. Bagikan untuk menyimpannya.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { shareVideo(context, uri) }) { Text("Bagikan") }
    }
}

/**
 * Memutar klip yang sudah direkam, tanpa harus digabung dulu. Geser ke kiri atau kanan untuk pindah bagian.
 * [start] diisi bila hanya ingin melihat satu bagian: pemutaran berhenti di akhir bagian itu.
 */
@Composable
fun ClipPlayer(parts: List<VideoPart>, start: Int?, isLandscape: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clips = remember { parts.withIndex().filter { it.value.clipPath != null } }
    var isPlaying by remember { mutableStateOf(true) }
    var current by remember { mutableIntStateOf(clips.indexOfFirst { it.index == start }.coerceAtLeast(0)) }
    var drag by remember { mutableFloatStateOf(0f) }
    val player = remember {
        ExoPlayer.Builder(context).setPauseAtEndOfMediaItems(start != null).build().apply {
            setMediaItems(clips.map { it.value.toMediaItem() }, current, C.TIME_UNSET)
            addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    isPlaying = player.isPlaying
                    current = player.currentMediaItemIndex
                }
            })
            prepare()
            play()
        }
    }
    val goTo = { index: Int ->
        if (index in clips.indices) {
            player.seekToDefaultPosition(index)
            player.play()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 12.dp)) {
                Row(modifier = Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    clips.indices.forEach { i ->
                        Box(
                            Modifier.weight(1f).height(4.dp)
                                .background(if (i <= current) Color.White else Color.White.copy(alpha = 0.35f), CircleShape)
                        )
                    }
                }
                Text(
                    text = "Bagian ${clips[current].index + 1} dari ${parts.size}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(12.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            val threshold = 48.dp.toPx()
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (drag < -threshold) goTo(player.currentMediaItemIndex + 1)
                                    if (drag > threshold) goTo(player.currentMediaItemIndex - 1)
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f }
                            ) { _, amount -> drag += amount }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { android.view.TextureView(it).also(player::setVideoTextureView) },
                        modifier = Modifier
                            .graphicsLayer { translationX = drag }
                            .aspectRatio(if (isLandscape) 16f / 9 else 9f / 16)
                    )
                }
                Text(
                    text = Tone.strip(clips[current].value.text),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    minLines = 3,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { goTo(current - 1) }, enabled = current > 0) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Bagian sebelumnya")
                    }
                    TextButton(onClick = {
                        if (player.playbackState == Player.STATE_ENDED) goTo(0)
                        else if (isPlaying) player.pause() else player.play()
                    }) { Text(if (isPlaying) "Jeda" else "Putar", color = Color.White) }
                    TextButton(onClick = onDismiss) { Text("Tutup", color = Color.White) }
                    IconButton(onClick = { goTo(current + 1) }, enabled = current < clips.lastIndex) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Bagian berikutnya")
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteProjectDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = ConfirmDelete(
    title = "Hapus proyek ini?",
    message = "Semua klip di “$title” ikut terhapus. Video yang sudah tersimpan di Galeri tetap ada.",
    onDismiss = onDismiss,
    onConfirm = onConfirm
)

@Composable
private fun SourceVolumeChoice(selected: Float, onChange: (Float) -> Unit) {
    Column {
        Text(
            text = "Suara asli video",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0f to "Matikan", 0.2f to "Pelankan", 1f to "Biarkan").forEach { (volume, label) ->
                FilterChip(selected = volume == selected, onClick = { onChange(volume) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun NoiseChoice(selected: NoiseReductionLevel?, onChange: (NoiseReductionLevel?) -> Unit) {
    Column {
        Text(
            text = "Redam noise: ${selected?.description?.replaceFirstChar { it.lowercase() } ?: "mati, suara apa adanya"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(null) + NoiseReductionLevel.entries).forEach { level ->
                FilterChip(selected = level == selected, onClick = { onChange(level) }, label = { Text(level?.label ?: "Mati") })
            }
        }
    }
}

private fun projectLabel(project: VideoProjectEntity) =
    if (project.sourcePath != null) "Video impor" else orientationLabel(project.isLandscape)

private fun orientationLabel(isLandscape: Boolean) = if (isLandscape) "Lanskap 16:9" else "Potret 9:16"

internal fun wholeSeconds(ms: Long): String = "${(ms + 500) / 1000} detik"

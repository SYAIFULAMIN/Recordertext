package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.R
import com.example.data.local.VideoProjectEntity
import com.example.data.model.VideoPart
import com.example.data.repository.toMediaItem
import com.example.ui.VideoExportState
import kotlin.math.roundToInt

@Composable
fun VideoListScreen(
    projects: List<VideoProjectEntity>?,
    studioTitle: String,
    studioScript: String,
    onOpen: (Long) -> Unit,
    onCreate: (title: String, script: String, isLandscape: Boolean) -> Unit
) {
    var isCreating by rememberSaveable { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.nav_video),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                if (!projects.isNullOrEmpty()) Button(onClick = { isCreating = true }) { Text("Buat video") }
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
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(projects.orEmpty(), key = { it.id }) { project -> ProjectCard(project) { onOpen(project.id) } }
                }
            }
        }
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
                text = "${orientationLabel(project.isLandscape)}, ${parts.count { it.clipPath != null }} dari ${parts.size} bagian direkam",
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
    onCreate: (String, String, Boolean) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var script by rememberSaveable { mutableStateOf(initialScript) }
    var isLandscape by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buat video") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    onExport: () -> Unit,
    onCancelExport: () -> Unit
) {
    val parts = remember(project.partsJson) { project.parts }
    val nextPart = parts.indexOfFirst { it.clipPath == null }
    val isExporting = export != null && export.uri == null && export.error == null
    var playing by remember { mutableStateOf<List<VideoPart>?>(null) }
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
                        text = "${orientationLabel(project.isLandscape)}, ${seconds(parts.sumOf { if (it.clipPath != null) it.clipMs else it.targetMs })}",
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
                        onPlay = { playing = listOf(part) },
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
                        "Menggabungkan… ${(export.progress * 100).toInt()}%. Biarkan aplikasi terbuka.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(progress = { export.progress }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = onCancelExport) { Text(stringResource(R.string.action_cancel)) }
                } else {
                    export?.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    export?.uri?.let { SavedVideo(it) }
                    val recorded = parts.filter { it.clipPath != null }
                    if (recorded.isNotEmpty()) {
                        OutlinedButton(onClick = { playing = recorded }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Putar berurutan", color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                    if (parts.isNotEmpty()) {
                        Button(
                            onClick = { if (nextPart >= 0) onRecord(nextPart) else onExport() },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        ) {
                            Text(
                                if (nextPart >= 0) "Rekam bagian ${nextPart + 1}" else "Gabungkan jadi satu video",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }

    playing?.let { ClipPlayer(it, project.isLandscape) { playing = null } }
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
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Hapus proyek ini?") },
            text = { Text("Semua klip di dalamnya ikut terhapus. Video yang sudah tersimpan di Galeri tetap ada.") },
            confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@Composable
private fun PartRow(number: Int, part: VideoPart, enabled: Boolean, onClick: () -> Unit, onPlay: () -> Unit, onEdit: () -> Unit) {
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
                text = part.text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (part.clipPath != null) "Sudah direkam, ${seconds(part.clipMs)}" else "Target ${seconds(part.targetMs)}",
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
            text = if (uri.authority == "media") "Tersimpan di Galeri, album NaraStudio." else "Video selesai. Bagikan untuk menyimpannya.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, null))
        }) { Text("Bagikan") }
    }
}

/** Memutar satu atau beberapa klip berurutan, tanpa harus digabung dulu. */
@Composable
fun ClipPlayer(parts: List<VideoPart>, isLandscape: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(true) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItems(parts.map { it.toMediaItem() })
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }
            })
            prepare()
            play()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AndroidView(
                        factory = { android.view.TextureView(it).also(player::setVideoTextureView) },
                        modifier = Modifier.aspectRatio(if (isLandscape) 16f / 9 else 9f / 16)
                    )
                }
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = onDismiss) { Text("Tutup", color = Color.White) }
                    TextButton(onClick = {
                        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
                        if (isPlaying) player.pause() else player.play()
                    }) { Text(if (isPlaying) "Jeda" else "Putar", color = Color.White) }
                }
            }
        }
    }
}

private fun orientationLabel(isLandscape: Boolean) = if (isLandscape) "Lanskap 16:9" else "Potret 9:16"

private fun seconds(ms: Long): String = "${(ms + 500) / 1000} detik"

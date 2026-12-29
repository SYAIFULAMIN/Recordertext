package com.example.ui.screens

import com.example.ui.components.ConfirmDelete
import com.example.ui.components.SwipeToDelete
import androidx.compose.runtime.mutableStateOf
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.R
import com.example.data.repository.MergedVideo
import com.example.data.repository.mergedVideos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pilihan di atas daftar riwayat: rekaman suara atau video jadi. */
@Composable
fun HistoryTabs(isVideo: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !isVideo, onClick = { onChange(false) }, label = { Text("Rekaman suara") })
        FilterChip(selected = isVideo, onClick = { onChange(true) }, label = { Text("Video jadi") })
    }
}

@Composable
fun VideoHistoryScreen(tabs: @Composable () -> Unit) {
    val context = LocalContext.current
    var visit by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<MergedVideo?>(null) }
    var deleting by remember { mutableStateOf<MergedVideo?>(null) }
    // Video bisa saja dihapus dari Galeri selama aplikasi ditinggalkan
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visit++ }
    val videos by produceState<List<MergedVideo>?>(null, visit) {
        value = withContext(Dispatchers.IO) { mergedVideos(context) }
    }
    playing?.let { video ->
        VideoPlayer(video.uri, video.title, onDismiss = { playing = null }, onDelete = {
            playing = null
            deleting = video
        })
    }
    deleting?.let { video ->
        ConfirmDelete(
            title = "Hapus video ini?",
            message = "“${video.title}” akan dihapus dari Galeri HP. Klip di proyeknya tetap ada.",
            onDismiss = { deleting = null }
        ) {
            // Gagal berarti berkasnya sudah tidak ada atau bukan lagi milik aplikasi. Daftar dibaca ulang apa pun hasilnya
            runCatching { context.contentResolver.delete(video.uri, null, null) }
            visit++
        }
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text(
                    text = stringResource(R.string.recordings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${videos.orEmpty().size} video jadi",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            tabs()
            if (videos?.isEmpty() == true) {
                Text(
                    text = "Belum ada video. Rekam di tab Video, lalu gabungkan. Hasilnya muncul di sini.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 48.dp)
                )
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(videos.orEmpty(), key = { it.uri }) { video ->
                    SwipeToDelete(onDelete = { deleting = video }, modifier = Modifier.animateItem()) {
                        VideoCard(video) { playing = video }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCard(video: MergedVideo, onPlay: () -> Unit) {
    val context = LocalContext.current
    val thumbnail by produceState<Bitmap?>(null, video.uri) {
        value = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < 29) null
            else runCatching { context.contentResolver.loadThumbnail(video.uri, Size(240, 240), null) }.getOrNull()
        }
    }
    Surface(
        onClick = onPlay,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                thumbnail?.let {
                    Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${remember(video) { historyDate(video.createdAt) }}, ${wholeSeconds(video.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { shareVideo(context, video.uri) }) {
                Icon(Icons.Rounded.Share, contentDescription = "Bagikan ${video.title}", modifier = Modifier.size(20.dp))
            }
        }
    }
}

internal fun historyDate(time: Long): String = SimpleDateFormat("d MMM yyyy, HH.mm", Locale("id", "ID")).format(Date(time))

internal fun shareVideo(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.open(Intent.createChooser(send, null))
}

/** Tanpa aplikasi pemutar, tidak ada yang bisa dibuka. */
private fun Context.open(intent: Intent) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
}

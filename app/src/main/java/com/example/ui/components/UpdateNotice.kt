package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.UpdateState

/** Pemberitahuan versi baru di Studio. Tidak menghalangi, dan tidak tampil saat merekam. */
@Composable
fun UpdateNotice(state: UpdateState, onUpdate: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val release = state.release ?: return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                text = "Versi ${release.version} tersedia",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            val detail = state.error ?: release.notes
            if (detail.isNotEmpty()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.error != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, end = 8.dp)
                )
            }
            if (state.downloadProgress != null) {
                Column(
                    modifier = Modifier.padding(top = 12.dp, bottom = 12.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(progress = { state.downloadProgress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Mengunduh… ${(state.downloadProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Row(modifier = Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Nanti", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onUpdate, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(updateLabel(state), color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
    }
}

/** Baris versi di pengaturan, untuk memeriksa update kapan saja. */
@Composable
fun VersionRow(state: UpdateState, onCheck: () -> Unit, onUpdate: () -> Unit) {
    val release = state.release
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "SekaliTake ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            val detail = when {
                state.error != null -> state.error
                state.downloadProgress != null -> "Mengunduh… ${(state.downloadProgress * 100).toInt()}%"
                release != null -> "Versi ${release.version} tersedia"
                else -> state.message
            }
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (BuildConfig.DEBUG) TextButton(
            onClick = if (release != null) onUpdate else onCheck,
            enabled = !state.isChecking && state.downloadProgress == null,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                when {
                    state.isChecking -> "Memeriksa…"
                    release != null -> updateLabel(state)
                    else -> "Periksa update"
                }
            )
        }
    }
}

private fun updateLabel(state: UpdateState): String = when {
    state.file != null -> "Instal"
    state.error != null -> "Coba lagi"
    else -> "Update"
}

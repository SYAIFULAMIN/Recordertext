package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.example.BuildConfig

private const val INSTAGRAM = "syaiful.amin.id"

@Composable
fun AboutRow() {
    var isOpen by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { isOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tentang aplikasi") }
    if (!isOpen) return
    AlertDialog(
        onDismissRequest = { isOpen = false },
        title = { Text("NaraStudio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Rekam suara dan video sambil membaca naskah.")
                Column {
                    Text("Dibuat oleh", style = MaterialTheme.typography.bodySmall)
                    Text("Syaiful Amin", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                Text("Versi ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            // Tanpa browser atau aplikasi Instagram, tautannya memang tidak bisa dibuka
            TextButton(onClick = { runCatching { uriHandler.openUri("https://www.instagram.com/$INSTAGRAM") } }) {
                Text("Instagram @$INSTAGRAM")
            }
        },
        dismissButton = { TextButton(onClick = { isOpen = false }) { Text("Tutup") } }
    )
}

package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
private const val PRIVACY = "https://syaifulamin.com/sekalitake/privasi/"

@Composable
fun AboutRow() {
    var isOpen by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { isOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tentang aplikasi") }
    if (!isOpen) return
    AlertDialog(
        onDismissRequest = { isOpen = false },
        title = { Text("SekaliTake") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Salah satu kalimat? Ulang bagian itu saja.", style = MaterialTheme.typography.titleMedium)
                Text(
                    "SekaliTake lahir dari keresahan saya saat membuat konten hanya dengan HP. Salah satu kalimat berarti " +
                        "mengulang dari awal, suara sekitar ikut masuk, dan mata terlihat membaca naskah. Jadi saya membuat " +
                        "studio kecil yang muat di saku."
                )
                Column {
                    Text("Dibuat oleh", style = MaterialTheme.typography.bodySmall)
                    Text("Syaiful Amin", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                TextButton(onClick = { runCatching { uriHandler.openUri(PRIVACY) } }, contentPadding = PaddingValues(0.dp)) {
                    Text("Kebijakan privasi")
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

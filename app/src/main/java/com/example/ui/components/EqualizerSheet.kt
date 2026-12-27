package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.EqBand
import com.example.audio.EqPreset
import com.example.audio.EqSettings
import com.example.ui.EqualizerState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    state: EqualizerState,
    presets: List<EqPreset>,
    isPlaying: Boolean,
    onChange: (EqSettings) -> Unit,
    onTogglePreview: () -> Unit,
    onSavePreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onUseForNewChange: (Boolean) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSaving = state.saveProgress != null
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        EqualizerContent(
            state, presets, isPlaying, isSaving, onChange, onTogglePreview,
            onSavePreset, onDeletePreset, onUseForNewChange, onApply
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EqualizerContent(
    state: EqualizerState,
    presets: List<EqPreset>,
    isPlaying: Boolean,
    isSaving: Boolean,
    onChange: (EqSettings) -> Unit,
    onTogglePreview: () -> Unit,
    onSavePreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onUseForNewChange: (Boolean) -> Unit,
    onApply: () -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetToDelete by remember { mutableStateOf<EqPreset?>(null) }
    val selectedPreset = (presets + EqPreset.BUILT_IN).firstOrNull { it.settings == state.settings }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Equalizer",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onTogglePreview,
                    enabled = state.isReady && !isSaving,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("eq_preview_button")
                ) {
                    Text(
                        when {
                            !state.isReady && state.error == null -> "Membuka…"
                            isPlaying -> "Berhenti"
                            else -> "Dengarkan"
                        }
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (EqPreset.BUILT_IN + presets).forEach { preset ->
                    FilterChip(
                        selected = preset.name == selectedPreset?.name,
                        onClick = { onChange(preset.settings) },
                        enabled = !isSaving,
                        label = { Text(preset.name) },
                        modifier = Modifier.testTag("eq_preset_${preset.name}")
                    )
                }
            }

            Column {
                EqBand.entries.forEach { band ->
                    BandSlider(band, state.settings.gains[band.ordinal], !isSaving) { onChange(state.settings.with(band, it)) }
                }
            }

            if (selectedPreset == null) {
                OutlinedButton(
                    onClick = { showSaveDialog = true },
                    enabled = !isSaving,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("eq_save_preset_button")
                ) { Text("Simpan sebagai preset", color = MaterialTheme.colorScheme.onSurface) }
            } else if (!selectedPreset.isBuiltIn) {
                TextButton(
                    onClick = { presetToDelete = selectedPreset },
                    enabled = !isSaving,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("eq_delete_preset_button")
                ) { Text("Hapus preset ${selectedPreset.name}") }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = state.useForNew,
                        enabled = !isSaving,
                        role = Role.Switch,
                        onValueChange = onUseForNewChange
                    )
                    .heightIn(min = 56.dp)
                    .testTag("eq_use_for_new"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pasang otomatis di setiap rekaman baru",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Switch(
                    checked = state.useForNew,
                    onCheckedChange = null,
                    enabled = !isSaving,
                    colors = visibleSwitchColors()
                )
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.error != null) {
                Text(state.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            if (state.saveProgress != null) {
                // Setinggi tombolnya, supaya panel tidak berubah ukuran di tengah proses
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                ) {
                    Text(
                        "Memasang equalizer…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(progress = { state.saveProgress }, modifier = Modifier.fillMaxWidth())
                }
            } else {
                Button(
                    onClick = onApply,
                    enabled = state.isReady,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("eq_apply_button")
                ) { Text("Pasang ke rekaman ini", style = MaterialTheme.typography.titleMedium) }
            }
        }
    }

    if (showSaveDialog) {
        SavePresetDialog(
            existing = presets.map { it.name },
            onDismiss = { showSaveDialog = false },
            onSave = {
                onSavePreset(it)
                showSaveDialog = false
            }
        )
    }
    presetToDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { presetToDelete = null },
            title = { Text("Hapus preset ${preset.name}?") },
            text = { Text("Rekaman yang sudah memakai setelan ini tidak berubah.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePreset(preset.name)
                    presetToDelete = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { presetToDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun BandSlider(band: EqBand, gain: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val value = if (gain > 0) "+$gain dB" else "$gain dB"
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.width(76.dp)) {
            Text(band.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                band.frequencyLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = gain.toFloat(),
            onValueChange = { if (it.roundToInt() != gain) onChange(it.roundToInt()) },
            valueRange = -EqSettings.MAX_GAIN.toFloat()..EqSettings.MAX_GAIN.toFloat(),
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.secondary,
                // Nilai 0 ada di tengah, jadi batang tidak diisi dari kiri
                activeTrackColor = MaterialTheme.colorScheme.outline,
                inactiveTrackColor = MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .weight(1f)
                .testTag("eq_band_${band.name}")
                .clearAndSetSemantics {
                    contentDescription = "${band.label}, ${band.frequencyLabel}"
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        gain.toFloat(), -EqSettings.MAX_GAIN.toFloat()..EqSettings.MAX_GAIN.toFloat(), EqSettings.MAX_GAIN * 2 - 1
                    )
                    if (enabled) setProgress { target ->
                        onChange(target.roundToInt())
                        true
                    }
                }
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (gain == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
            textAlign = TextAlign.End,
            modifier = Modifier.width(64.dp)
        )
    }
}

@Composable
private fun SavePresetDialog(existing: List<String>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val clean = name.trim()
    val isBuiltIn = EqPreset.BUILT_IN.any { it.name.equals(clean, ignoreCase = true) }
    val replaces = existing.any { it.equals(clean, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Simpan preset") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                label = { Text("Nama preset") },
                placeholder = { Text("Suara narasi saya") },
                singleLine = true,
                isError = isBuiltIn,
                supportingText = {
                    if (isBuiltIn) Text("Nama ini dipakai preset bawaan")
                    else if (replaces) Text("Preset lama dengan nama ini akan diganti")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("eq_preset_name")
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(clean) }, enabled = clean.isNotEmpty() && !isBuiltIn) {
                Text(if (replaces) "Ganti preset" else "Simpan preset")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Warna bawaan tema membuat bulatan saklar menyatu dengan latarnya saat mati. */
@Composable
internal fun visibleSwitchColors() = SwitchDefaults.colors(
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
)

package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.PcmClip
import com.example.data.model.ScriptTimingEngine
import com.example.ui.RetakePhase
import com.example.ui.RetakeState
import com.example.ui.theme.JetBrainsMonoFontFamily

/** Mengganti satu bagian rekaman: pilih bagiannya, baca ulang, dengarkan, lalu pakai. */
@Composable
fun RetakeScreen(
    state: RetakeState,
    fontSizeSp: Int,
    previewPositionMs: () -> Long?,
    isPreviewing: Boolean,
    onClose: () -> Unit,
    onSelectNeighbor: (Int) -> Unit,
    onRangeChange: (Long, Long) -> Unit,
    onRangeSettled: () -> Unit,
    onToggleSelectionPreview: () -> Unit,
    onStartTake: () -> Unit,
    onCancelTake: () -> Unit,
    onFinishTake: () -> Unit,
    onToggleResultPreview: () -> Unit,
    onChooseAgain: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)
    val isTaking = state.phase == RetakePhase.COUNTDOWN || state.phase == RetakePhase.RECORDING

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    enabled = state.phase != RetakePhase.SAVING,
                    modifier = Modifier.testTag("retake_close_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Text(
                    text = when (state.phase) {
                        RetakePhase.COUNTDOWN -> "Bersiap membaca"
                        RetakePhase.RECORDING -> "Baca sekarang"
                        RetakePhase.PREPARING -> "Menyambung…"
                        RetakePhase.REVIEW -> "Dengarkan sambungannya"
                        RetakePhase.SAVING -> "Menyimpan…"
                        else -> "Rekam ulang satu bagian"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ScriptLine(state, fontSizeSp, onSelectNeighbor)

                if (!isTaking && state.envelope.isNotEmpty() && state.phase != RetakePhase.LOADING) {
                    if (state.phase == RetakePhase.SELECT) {
                        RangePicker(state, previewPositionMs, onRangeChange, onRangeSettled)
                    } else {
                        val before = state.endMs - state.startMs
                        Text(
                            text = "Bagian lama ${seconds(before)}, bagian baru ${seconds(state.newLengthMs)}. " +
                                "Bagian lain tidak berubah, dan hasilnya tetap satu file.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (state.error != null) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("retake_error")
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (state.phase) {
                    RetakePhase.LOADING -> if (state.error == null) Progress("Membuka rekaman…", state.progress)
                    RetakePhase.SELECT -> {
                        SecondaryAction(
                            text = if (isPreviewing) "Berhenti" else "Dengarkan bagian ini",
                            tag = "retake_preview_button",
                            onClick = onToggleSelectionPreview
                        )
                        PrimaryAction("Rekam ulang bagian ini", "retake_record_button", onStartTake)
                    }
                    RetakePhase.COUNTDOWN -> {
                        Text(
                            text = state.countdown.toString(),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 56.sp,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                        SecondaryAction(stringResource(R.string.action_cancel), "retake_cancel_button", onCancelTake)
                    }
                    RetakePhase.RECORDING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ScriptTimingEngine.formatTimecode(state.elapsedMs, showTenths = true),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 20.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            LinearProgressIndicator(
                                progress = { state.level },
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { contentDescription = "Volume mikrofon" }
                            )
                        }
                        SecondaryAction(stringResource(R.string.action_cancel), "retake_cancel_button", onCancelTake)
                        PrimaryAction("Selesai membaca", "retake_finish_button", onFinishTake)
                    }
                    RetakePhase.PREPARING -> Progress("Menyamakan volume dan jeda…", null)
                    RetakePhase.REVIEW -> {
                        SecondaryAction(
                            text = if (isPreviewing) "Berhenti" else "Dengarkan lagi",
                            tag = "retake_result_button",
                            onClick = onToggleResultPreview
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = onChooseAgain,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("retake_choose_again_button")
                            ) { Text("Ubah bagian") }
                            TextButton(
                                onClick = onStartTake,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("retake_again_button")
                            ) { Text("Baca lagi") }
                        }
                        PrimaryAction("Pakai hasil ini", "retake_save_button", onSave)
                    }
                    RetakePhase.SAVING -> Progress("Menyimpan rekaman…", state.progress)
                }
            }
        }
    }
}

@Composable
private fun ScriptLine(state: RetakeState, fontSizeSp: Int, onSelectNeighbor: (Int) -> Unit) {
    val segment = state.segment
    if (state.segments.isEmpty()) {
        Text(
            text = "Rekaman ini tidak punya naskah. Geser batas di bawah sampai tepat di bagian yang salah.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        return
    }
    if (segment == null) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.phase == RetakePhase.SELECT) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Kalimat ${state.segmentIndex + 1} dari ${state.segments.size}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onSelectNeighbor(-1) },
                    enabled = state.segmentIndex > 0,
                    modifier = Modifier.testTag("retake_previous_sentence")
                ) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "Kalimat sebelumnya") }
                IconButton(
                    onClick = { onSelectNeighbor(1) },
                    enabled = state.segmentIndex < state.segments.lastIndex,
                    modifier = Modifier.testTag("retake_next_sentence")
                ) { Icon(Icons.Rounded.ChevronRight, contentDescription = "Kalimat berikutnya") }
            }
        }
        Text(
            text = segment.text,
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.4f).sp,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun RangePicker(
    state: RetakeState,
    previewPositionMs: () -> Long?,
    onRangeChange: (Long, Long) -> Unit,
    onRangeSettled: () -> Unit
) {
    val windowStart = state.windowStartMs
    val windowEnd = state.windowEndMs.coerceAtLeast(windowStart + 1)
    val selected = MaterialTheme.colorScheme.primary
    val unselected = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val playhead = MaterialTheme.colorScheme.onBackground
    val envelope = state.envelope

    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
                .height(88.dp)
        ) {
            val span = (windowEnd - windowStart).toFloat()
            val bars = (size.width / 4.dp.toPx()).toInt().coerceAtLeast(1)
            for (i in 0 until bars) {
                val from = windowStart + (span * i / bars).toLong()
                val to = windowStart + (span * (i + 1) / bars).toLong()
                val first = (from / PcmClip.ENVELOPE_MS).toInt().coerceIn(0, envelope.lastIndex)
                val last = (to / PcmClip.ENVELOPE_MS).toInt().coerceIn(first, envelope.lastIndex)
                var peak = 0f
                for (j in first..last) peak = maxOf(peak, envelope[j])
                val half = (size.height / 2 * kotlin.math.sqrt(peak)).coerceAtLeast(1.dp.toPx())
                val x = size.width * (i + 0.5f) / bars
                drawLine(
                    color = if (from >= state.startMs && to <= state.endMs) selected else unselected,
                    start = Offset(x, size.height / 2 - half),
                    end = Offset(x, size.height / 2 + half),
                    strokeWidth = 2.5.dp.toPx()
                )
            }
            val positionMs = previewPositionMs()
            if (positionMs != null && positionMs in windowStart..windowEnd) {
                val x = size.width * (positionMs - windowStart) / span
                drawLine(playhead, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
        }
        RangeSlider(
            value = state.startMs.toFloat()..state.endMs.toFloat(),
            onValueChange = { onRangeChange(it.start.toLong(), it.endInclusive.toLong()) },
            onValueChangeFinished = onRangeSettled,
            valueRange = minOf(windowStart, state.startMs).toFloat()..maxOf(windowEnd, state.endMs).toFloat(),
            colors = SliderDefaults.colors(
                inactiveTrackColor = MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .testTag("retake_range")
                .semantics { contentDescription = "Batas awal dan akhir bagian yang diganti" }
        )
        Text(
            text = "Yang diganti: ${ScriptTimingEngine.formatTimecode(state.startMs, true)} sampai " +
                "${ScriptTimingEngine.formatTimecode(state.endMs, true)} (${seconds(state.endMs - state.startMs)}). " +
                "Geser bila kata yang salah belum masuk.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PrimaryAction(text: String, tag: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(tag)
    ) { Text(text, style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun SecondaryAction(text: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(tag)
    ) { Text(text, color = MaterialTheme.colorScheme.onBackground) }
}

@Composable
private fun Progress(text: String, progress: Float?) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
}

private fun seconds(ms: Long): String = "${ms / 1000},${ms % 1000 / 100} detik"

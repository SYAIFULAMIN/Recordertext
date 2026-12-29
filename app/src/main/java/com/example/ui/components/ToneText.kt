package com.example.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.data.model.Tone
import com.example.data.model.TonedText

/** Warna hanya pendamping: tiap tanda juga punya simbol atau garis bawah sendiri. */
@Composable
fun toneStyles(): Map<Tone, SpanStyle> {
    val colors = MaterialTheme.colorScheme
    val green = if (colors.background.luminance() < 0.5f) Color(0xFF34D399) else Color(0xFF047857)
    return remember(colors) {
        mapOf(
            Tone.UP to SpanStyle(color = colors.tertiary),
            Tone.DOWN to SpanStyle(color = green),
            Tone.STRESS to SpanStyle(color = colors.secondary, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
            Tone.PAUSE to SpanStyle(color = colors.onSurfaceVariant)
        )
    }
}

/** Mewarnai kata bertanda mulai dari huruf ke-[from]. Yang sudah lewat dibaca tidak perlu menarik perhatian. */
fun AnnotatedString.Builder.addTones(toned: TonedText, styles: Map<Tone, SpanStyle>, from: Int = 0, alpha: Float = 1f) {
    for ((range, tone) in toned.marks) {
        val style = styles[tone] ?: continue
        if (range.first < from) continue
        // Jeda cukup di simbolnya, katanya sendiri dibaca biasa
        val start = if (tone == Tone.PAUSE) range.last else range.first
        addStyle(style.copy(color = style.color.copy(alpha = alpha)), start, range.last + 1)
        if (tone == Tone.UP || tone == Tone.DOWN) {
            addStyle(SpanStyle(fontSize = 1.5.em, fontWeight = FontWeight.Bold), range.last + 1 - tone.shown.length, range.last + 1)
        }
    }
}

/** Ketuk satu kata, lalu pilih tandanya. Tanda otomatis dari tanda baca ikut tampil sebagai awalan. */
@Composable
fun ToneEditor(text: String, onChange: (String) -> Unit) {
    var selected by remember { mutableStateOf<Int?>(null) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val marked = remember(text) { Tone.mark(text) }
    val toned = remember(marked) { TonedText(marked) }
    val ranges = remember(toned) { Regex("\\S+").findAll(toned.text).map { it.range }.toList() }
    val index = selected?.takeIf { it in ranges.indices }
    val styles = toneStyles()
    val highlight = MaterialTheme.colorScheme.secondaryContainer

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = if (index == null) "Penanda nada: ketuk satu kata" else "Tanda untuk “${Tone.strip(Tone.words(text)[index])}”",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = buildAnnotatedString {
                append(toned.text)
                addTones(toned, styles)
                index?.let { addStyle(SpanStyle(background = highlight), ranges[it].first, ranges[it].last + 1) }
            },
            fontSize = 18.sp,
            lineHeight = 34.sp,
            color = MaterialTheme.colorScheme.onSurface,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().pointerInput(ranges) {
                detectTapGestures { position ->
                    val offset = layout?.getOffsetForPosition(position) ?: return@detectTapGestures
                    selected = ranges.indexOfLast { it.first <= offset }.takeIf { it >= 0 }
                }
            }
        )
        if (index != null) {
            val manual = Tone.of(Tone.words(text)[index])
            val current = Tone.of(Tone.words(marked)[index]) ?: Tone.PLAIN
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tone.entries.forEach { tone ->
                    FilterChip(
                        selected = tone == current,
                        // Mengetuk tanda yang dipasang sendiri mengembalikannya ke otomatis
                        onClick = { onChange(Tone.set(text, index, tone.takeIf { it != manual })) },
                        label = { Text("${tone.label} ${tone.shown}".trim()) }
                    )
                }
            }
        }
    }
}

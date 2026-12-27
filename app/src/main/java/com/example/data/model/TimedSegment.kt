package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToLong

enum class SyncMode(val storageKey: String) {
    AUTO("AUTO"),
    TAP("TAP");

    companion object {
        fun fromKey(key: String?): SyncMode =
            entries.firstOrNull { it.storageKey == key } ?: AUTO
    }
}

data class TimedSegment(
    val index: Int,
    val text: String,
    val wordCount: Int,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = max(1L, endMs - startMs)
}

object ScriptTimingEngine {

    const val DEFAULT_WPM = 135
    const val MIN_WPM = 75
    const val MAX_WPM = 230

    val SAMPLE_TITLE = "Pembukaan Podcast Harian"
    val SAMPLE_NARRATOR_SCRIPT = """
Selamat datang kembali di ruang cerita sore ini.
Pernahkah kamu merasa ide terbaik justru muncul saat suasana sedang hening?

Hari ini kita akan membahas tiga langkah sederhana agar suara narasi terdengar lebih tenang, jelas, dan pas dengan ritme video.

Pertama, atur kecepatan baca sesuai karakter kontenmu. Jangan terburu-buru di awal kalimat.
Kedua, beri jeda napas singkat di setiap tanda koma dan pergantian paragraf.

Terakhir, ikuti penanda waktu di layar agar durasi rekamanmu sinkron dari pembukaan hingga penutup.
Terima kasih sudah mendengarkan, dan selamat berkarya!
""".trimIndent()

    fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }

    /**
     * Splits raw pasted narrator text into readable teleprompter lines/segments
     * and computes realistic timestamps based on either WPM or an explicit target duration.
     */
    fun parseAndTimeScript(
        rawText: String,
        wordsPerMinute: Int = DEFAULT_WPM,
        targetDurationMs: Long? = null
    ): List<TimedSegment> {
        val cleaned = rawText.replace("\r\n", "\n").trim()
        if (cleaned.isEmpty()) return emptyList()

        val rawLines = splitIntoReadableSegments(cleaned)
        if (rawLines.isEmpty()) return emptyList()

        val clampedWpm = wordsPerMinute.coerceIn(MIN_WPM, MAX_WPM)
        val msPerWord = 60_000.0 / clampedWpm.toDouble()

        // Compute weighted durations (natural micro-pauses for punctuation and line breaks)
        val weights = rawLines.map { line ->
            val words = max(1, countWords(line))
            val commaCount = line.count { it == ',' || it == ';' }
            val sentenceEndPause = if (line.endsWith(".") || line.endsWith("!") || line.endsWith("?")) 0.9 else 0.45
            val baseUnits = words.toDouble() + (commaCount * 0.35) + sentenceEndPause
            max(1.5, baseUnits)
        }

        val totalWeight = weights.sum().coerceAtLeast(1.0)
        val computedTotalMs = (totalWeight * msPerWord).roundToLong().coerceAtLeast(1_000L)
        val finalTotalMs = if (targetDurationMs != null && targetDurationMs >= 3_000L) {
            targetDurationMs
        } else {
            computedTotalMs
        }

        val segments = ArrayList<TimedSegment>(rawLines.size)
        var cursorMs = 0L
        rawLines.forEachIndexed { idx, line ->
            val segDuration = if (idx == rawLines.lastIndex) {
                max(500L, finalTotalMs - cursorMs)
            } else {
                ((weights[idx] / totalWeight) * finalTotalMs).roundToLong().coerceAtLeast(500L)
            }
            val start = cursorMs
            val end = start + segDuration
            segments.add(
                TimedSegment(
                    index = idx,
                    text = line,
                    wordCount = max(1, countWords(line)),
                    startMs = start,
                    endMs = end
                )
            )
            cursorMs = end
        }
        return segments
    }

    private fun splitIntoReadableSegments(cleaned: String): List<String> {
        val result = mutableListOf<String>()
        val paragraphs = cleaned.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }

        for (paragraph in paragraphs) {
            // Split long paragraphs by sentence punctuation (. ! ?) while keeping punctuation attached
            val sentences = paragraph
                .split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            for (sentence in sentences) {
                val words = sentence.split(Regex("\\s+"))
                if (words.size <= 18) {
                    result.add(sentence)
                } else {
                    // Break very long sentences gently into ~14-word readable chunks
                    var i = 0
                    while (i < words.size) {
                        val end = (i + 14).coerceAtMost(words.size)
                        result.add(words.subList(i, end).joinToString(" "))
                        i = end
                    }
                }
            }
        }
        return result
    }

    fun estimateTotalDurationMs(segments: List<TimedSegment>): Long {
        return segments.lastOrNull()?.endMs ?: 0L
    }

    fun activeSegmentIndexAt(segments: List<TimedSegment>, positionMs: Long): Int {
        if (segments.isEmpty()) return -1
        val idx = segments.indexOfLast { positionMs >= it.startMs }
        return idx.coerceIn(0, segments.lastIndex)
    }

    fun segmentProgressAt(segment: TimedSegment, positionMs: Long): Float {
        if (positionMs <= segment.startMs) return 0f
        if (positionMs >= segment.endMs) return 1f
        return ((positionMs - segment.startMs).toFloat() / segment.durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun serializeSegments(segments: List<TimedSegment>): String {
        val array = JSONArray()
        for (seg in segments) {
            val obj = JSONObject()
            obj.put("i", seg.index)
            obj.put("t", seg.text)
            obj.put("w", seg.wordCount)
            obj.put("s", seg.startMs)
            obj.put("e", seg.endMs)
            array.put(obj)
        }
        return array.toString()
    }

    fun deserializeSegments(json: String): List<TimedSegment> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            List(array.length()) { idx ->
                val obj = array.getJSONObject(idx)
                TimedSegment(
                    index = obj.optInt("i", idx),
                    text = obj.optString("t", ""),
                    wordCount = obj.optInt("w", 1),
                    startMs = obj.optLong("s", 0L),
                    endMs = obj.optLong("e", 1000L)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun formatTimecode(ms: Long, showTenths: Boolean = false): String {
        val safeMs = ms.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return if (showTenths) {
            val tenths = (safeMs % 1000L) / 100L
            String.format("%02d:%02d.%d", minutes, seconds, tenths)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }

    fun exportTimestampedTranscript(title: String, segments: List<TimedSegment>): String {
        val sb = StringBuilder()
        if (title.isNotBlank()) {
            sb.appendLine(title)
            sb.appendLine("─".repeat(24))
        }
        for (seg in segments) {
            sb.append("[")
            sb.append(formatTimecode(seg.startMs))
            sb.append(" - ")
            sb.append(formatTimecode(seg.endMs))
            sb.append("] ")
            sb.appendLine(seg.text)
        }
        return sb.toString().trim()
    }

    /** Gelombang untuk pemutar, dari puncak suara mentah (0..1). */
    fun waveformFromEnvelope(envelope: FloatArray): String = encodeWaveform(
        envelope.map { ((ln(it * 32768.0 + 1.0) / ln(32768.0)).toFloat() - 0.35f) / 0.65f }
    )

    /** Menggeser waktu kalimat setelah bagian [startMs]..[endMs] diganti rekaman sepanjang [newMs]. */
    fun retimeAfterSplice(
        segments: List<TimedSegment>,
        replaced: Int,
        startMs: Long,
        endMs: Long,
        newMs: Long
    ): List<TimedSegment> {
        val shift = newMs - (endMs - startMs)
        return segments.mapIndexed { i, seg ->
            when {
                i == replaced -> seg.copy(startMs = startMs, endMs = startMs + newMs)
                i < replaced -> seg.copy(startMs = minOf(seg.startMs, startMs), endMs = minOf(seg.endMs, startMs))
                else -> seg.copy(
                    startMs = maxOf(seg.startMs, endMs) + shift,
                    endMs = maxOf(seg.endMs, endMs) + shift
                )
            }
        }
    }

    fun encodeWaveform(samples: List<Float>): String {
        if (samples.isEmpty()) return ""
        // Downsample to at most 80 bars for compact storage
        val maxBars = 80
        val reduced = if (samples.size <= maxBars) {
            samples
        } else {
            val step = samples.size.toFloat() / maxBars
            List(maxBars) { idx ->
                val start = (idx * step).toInt().coerceIn(0, samples.lastIndex)
                val end = ((idx + 1) * step).toInt().coerceIn(start + 1, samples.size)
                var peak = 0f
                for (j in start until end) {
                    if (samples[j] > peak) peak = samples[j]
                }
                peak
            }
        }
        return reduced.joinToString(",") { String.format(Locale.US, "%.2f", it.coerceIn(0f, 1f)) }
    }

    fun decodeWaveform(csv: String): List<Float> {
        if (csv.isBlank()) return emptyList()
        val parts = csv.split(",")
        // Versi 1.1 ke bawah menulis angka gaya Indonesia ("0,85"), sehingga tiap nilai terbelah dua
        if ('.' !in csv && parts.size % 2 == 0) {
            return parts.chunked(2).mapNotNull { "${it[0].trim()}.${it[1].trim()}".toFloatOrNull()?.coerceIn(0f, 1f) }
        }
        return parts.mapNotNull { it.trim().toFloatOrNull()?.coerceIn(0f, 1f) }
    }
}

package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** Satu bagian naskah dan klipnya. [startMs]..[endMs] adalah isi klip yang dipakai, tanpa jeda di ujungnya.
 * [atMs] hanya untuk isi suara: waktu di video impor tempat suara ini mulai. */
data class VideoPart(
    val text: String,
    val targetMs: Long,
    val clipPath: String? = null,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val atMs: Long = 0L
) {
    val clipMs: Long get() = endMs - startMs

    companion object {
        private const val GROUP_MS = 10_000L
        private val BLANK_LINE = Regex("\\n\\s*\\n")

        /** Baris kosong memisahkan bagian. Tanpa baris kosong, kalimat dikelompokkan sekitar 10 detik. */
        fun split(script: String, wpm: Int): List<VideoPart> {
            val blocks = script.replace("\r\n", "\n").split(BLANK_LINE).map { it.trim() }.filter { it.isNotEmpty() }
            if (blocks.size != 1) return blocks.map { VideoPart(it, estimate(it, wpm)) }
            val parts = mutableListOf<String>()
            for (sentence in ScriptTimingEngine.parseAndTimeScript(blocks[0], wpm)) {
                val joined = listOfNotNull(parts.lastOrNull(), sentence.text).joinToString(" ")
                if (parts.isNotEmpty() && estimate(joined, wpm) <= GROUP_MS) parts[parts.lastIndex] = joined
                else parts.add(sentence.text)
            }
            return parts.map { VideoPart(it, estimate(it, wpm)) }
        }

        /** Dibulatkan ke atas ke detik penuh. */
        private fun estimate(text: String, wpm: Int): Long {
            val ms = ScriptTimingEngine.estimateTotalDurationMs(ScriptTimingEngine.parseAndTimeScript(text, wpm))
            return max(2_000L, (ms + 999) / 1000 * 1000)
        }

        /** Isi suara: bagian baru mulai setelah suara terakhir sebelum bagian itu. */
        fun dubStart(parts: List<VideoPart>, index: Int): Long =
            if (parts[index].clipPath != null) parts[index].atMs
            else parts.take(index).filter { it.clipPath != null }.maxOfOrNull { it.atMs + it.clipMs } ?: 0L

        /** Isi suara: bagian lain yang suaranya bertumpuk dengan bagian ini, atau null. Ujung klip memang berisi jeda. */
        fun overlapping(parts: List<VideoPart>, index: Int): Int? {
            val part = parts[index]
            if (part.clipPath == null) return null
            return parts.indices.firstOrNull { i ->
                val other = parts[i]
                i != index && other.clipPath != null &&
                    minOf(part.atMs + part.clipMs, other.atMs + other.clipMs) - maxOf(part.atMs, other.atMs) > 400
            }
        }

        fun encode(parts: List<VideoPart>): String = JSONArray(parts.map {
            JSONObject().put("t", it.text).put("d", it.targetMs).putOpt("c", it.clipPath).put("s", it.startMs).put("e", it.endMs).put("a", it.atMs)
        }).toString()

        fun decode(json: String): List<VideoPart> {
            val array = JSONArray(json)
            return List(array.length()) { i ->
                val o = array.getJSONObject(i)
                VideoPart(
                    o.getString("t"), o.getLong("d"), if (o.has("c")) o.getString("c") else null, o.getLong("s"), o.getLong("e"),
                    o.optLong("a")
                )
            }
        }
    }
}

/**
 * Menentukan kapan pembaca sudah selesai: diam 1 detik setelah target tercapai,
 * atau 2,5 detik bila selesai lebih cepat (supaya jeda napas tidak memotong rekaman).
 */
class SpeechEndDetector(private val targetMs: Long) {
    private var floor = 1f
    private var lastVoiceMs = -1L

    fun isFinished(elapsedMs: Long, level: Float): Boolean {
        if (level > 0.001f && level < floor) floor = level
        if (level > max(0.02f, floor * 3)) lastVoiceMs = elapsedMs
        if (lastVoiceMs < 0 || elapsedMs < targetMs * 0.6) return false
        return elapsedMs - lastVoiceMs >= if (elapsedMs >= targetMs) 1_000 else 2_500
    }
}

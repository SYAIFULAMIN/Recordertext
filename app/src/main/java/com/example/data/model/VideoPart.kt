package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** Satu bagian naskah dan klipnya. [startMs]..[endMs] adalah isi klip yang dipakai, tanpa jeda di ujungnya. */
data class VideoPart(
    val text: String,
    val targetMs: Long,
    val clipPath: String? = null,
    val startMs: Long = 0L,
    val endMs: Long = 0L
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

        fun encode(parts: List<VideoPart>): String = JSONArray(parts.map {
            JSONObject().put("t", it.text).put("d", it.targetMs).putOpt("c", it.clipPath).put("s", it.startMs).put("e", it.endMs)
        }).toString()

        fun decode(json: String): List<VideoPart> {
            val array = JSONArray(json)
            return List(array.length()) { i ->
                val o = array.getJSONObject(i)
                VideoPart(
                    o.getString("t"), o.getLong("d"), if (o.has("c")) o.getString("c") else null, o.getLong("s"), o.getLong("e")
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

    /** Sedang bicara, dengan toleransi jeda antar kata. Mikrofon tanpa sinyal dianggap bicara setelah 3 detik. */
    fun isSpeaking(elapsedMs: Long) = if (lastVoiceMs < 0) elapsedMs > 3_000 else elapsedMs - lastVoiceMs < 350

    fun isFinished(elapsedMs: Long, level: Float): Boolean {
        if (level > 0.001f && level < floor) floor = level
        if (level > max(0.02f, floor * 3)) lastVoiceMs = elapsedMs
        if (lastVoiceMs < 0 || elapsedMs < targetMs * 0.6) return false
        return elapsedMs - lastVoiceMs >= if (elapsedMs >= targetMs) 1_000 else 2_500
    }
}

/**
 * Mengatur beberapa kata yang tampil di titik fokus. Frasa baru menunggu sampai pembaca bersuara, jadi teks tidak
 * lari saat ia mengambil napas. [pace] di atas 1 berarti pembaca lebih lambat dari perkiraan.
 */
class PhrasePacer(text: String, targetMs: Long, pace: Float = 1f) {
    val phrases: List<String> = split(text)
    private val msPerLetter = targetMs * pace / phrases.sumOf { weight(it) }
    private var spentMs = 0f
    private var waitedMs = 0L
    private var lastMs = 0L
    private var isStarted = false

    var index = 0
        private set

    /** Frasa terakhir sudah dibaca. Bila ternyata dibaca lebih dulu, cukup ditunggu 3 detik. */
    val isDone: Boolean get() = index == phrases.lastIndex && (isStarted || waitedMs >= 3_000)

    fun advance(elapsedMs: Long, isSpeaking: Boolean) {
        if (isSpeaking) isStarted = true
        if (isStarted) spentMs += elapsedMs - lastMs else waitedMs += elapsedMs - lastMs
        lastMs = elapsedMs
        if (spentMs >= weight(phrases[index]) * msPerLetter && index < phrases.lastIndex) {
            index++
            spentMs = 0f
            waitedMs = 0L
            isStarted = isSpeaking
        }
    }

    companion object {
        private const val MAX_LETTERS = 20

        /** Tanda baca memberi jeda, jadi dihitung seperti beberapa huruf tambahan. */
        private fun weight(phrase: String) = phrase.length + 1 + if (phrase.last() in ".,!?;:") 5 else 0

        fun split(text: String): List<String> {
            val phrases = mutableListOf<String>()
            for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                val last = phrases.lastOrNull()
                if (last != null && last.last() !in ".,!?;:" && Tone.strip("$last $word").length <= MAX_LETTERS) {
                    phrases[phrases.lastIndex] = "$last $word"
                } else {
                    phrases.add(word)
                }
            }
            return phrases
        }

        /** Kecepatan baca pengguna dari klip yang sudah direkam. */
        fun paceOf(parts: List<VideoPart>): Float {
            val recorded = parts.filter { it.clipPath != null }
            if (recorded.isEmpty()) return 1f
            return (recorded.sumOf { it.clipMs }.toFloat() / recorded.sumOf { it.targetMs }).coerceIn(0.6f, 1.6f)
        }
    }
}

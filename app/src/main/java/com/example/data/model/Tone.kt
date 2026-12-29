package com.example.data.model

/**
 * Penanda nada baca. Yang dipasang sendiri disimpan sebagai [sign] di depan kata, jadi ikut tersimpan bersama
 * naskahnya. Di layar, [shown] tampil di belakang kata. PLAIN meniadakan tanda otomatis.
 */
enum class Tone(val sign: Char, val shown: String, val label: String) {
    // \uFE0E mencegah panah tampil sebagai emoji
    UP('↗', "↗\uFE0E", "Naik"),
    DOWN('↘', "↘\uFE0E", "Turun"),
    STRESS('◆', "", "Tekan"),
    PAUSE('‖', "‖", "Jeda"),
    PLAIN('○', "", "Polos");

    companion object {
        private val WORD = Regex("\\S+")
        private val OPENERS = setOf("jadi", "nah", "lalu", "terus", "dan", "tapi", "tetapi", "di", "ke", "dari")
        private val QUESTION_WORDS =
            setOf("kenapa", "mengapa", "bagaimana", "gimana", "siapa", "kapan", "berapa", "mana")

        fun of(word: String): Tone? = entries.find { it.sign == word.firstOrNull() }

        fun words(text: String): List<String> = WORD.findAll(text).map { it.value }.toList()

        fun strip(text: String): String = text.filter { c -> entries.none { it.sign == c } }

        /** Memasang [tone] di kata ke-[index], atau mencabutnya bila null. */
        fun set(text: String, index: Int, tone: Tone?): String {
            var i = 0
            return WORD.replace(text) { if (i++ == index) listOfNotNull(tone?.sign).joinToString("") + strip(it.value) else it.value }
        }

        /**
         * Melengkapi kata tanpa tanda berdasarkan tanda baca: koma jeda, titik turun, tanda tanya naik.
         * Pertanyaan yang diawali kata tanya ("Kenapa begitu?") biasanya justru turun.
         */
        fun mark(text: String): String {
            var isStart = true
            var isOpenQuestion = false
            return WORD.replace(text) { match ->
                val word = match.value
                val end = word.trimEnd('"', '”', '\'', '’', ')')
                if (isStart) {
                    val plain = strip(word).lowercase().trim { !it.isLetter() }
                    isOpenQuestion = plain.removeSuffix("kah") in QUESTION_WORDS
                    isStart = plain in OPENERS
                }
                val auto = when (end.lastOrNull()) {
                    '?' -> if (isOpenQuestion) DOWN else UP
                    '.', '!' -> DOWN
                    ',', ';', ':', '…' -> PAUSE
                    else -> null
                }
                if (auto == UP || auto == DOWN) isStart = true
                if (auto == null || of(word) != null) word else "${auto.sign}$word"
            }
        }
    }
}

/** Naskah siap tampil: [text] tanpa kode tanda, dan letak tiap tanda di dalamnya. */
class TonedText(marked: String) {
    val marks: List<Pair<IntRange, Tone>>
    val text: String

    init {
        val found = mutableListOf<Pair<IntRange, Tone>>()
        val result = StringBuilder()
        var last = 0
        for (word in Regex("\\S+").findAll(marked)) {
            result.append(marked, last, word.range.first)
            val tone = Tone.of(word.value)
            val start = result.length
            result.append(Tone.strip(word.value)).append(tone?.shown.orEmpty())
            if (tone != null) found += (start until result.length) to tone
            last = word.range.last + 1
        }
        result.append(marked, last, marked.length)
        marks = found
        text = result.toString()
    }

    companion object {
        fun of(script: String, isShown: Boolean) = TonedText(if (isShown) Tone.mark(script) else Tone.strip(script))
    }
}

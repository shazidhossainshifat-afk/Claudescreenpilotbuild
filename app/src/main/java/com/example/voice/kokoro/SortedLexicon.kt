package com.example.voice.kokoro

/** Binary search over a byte-sorted "word<TAB>phonemes" file; avoids a 180k-entry HashMap. */
class SortedLexicon(private val data: ByteArray) {

    fun get(word: String): String? {
        val key = word.toByteArray(Charsets.UTF_8)
        var low = 0
        var high = data.size
        while (low < high) {
            var start = (low + high) / 2
            while (start > low && data[start - 1] != NEWLINE) start--
            var tab = start
            while (data[tab] != TAB) tab++
            var end = tab
            while (end < data.size && data[end] != NEWLINE) end++
            val order = compare(key, start, tab)
            when {
                order == 0 -> return String(data, tab + 1, end - tab - 1, Charsets.UTF_8)
                order < 0 -> high = start
                else -> low = end + 1
            }
        }
        return null
    }

    private fun compare(key: ByteArray, start: Int, end: Int): Int {
        val length = end - start
        for (i in 0 until minOf(key.size, length)) {
            val diff = (key[i].toInt() and 0xFF) - (data[start + i].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return key.size - length
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()
    }
}

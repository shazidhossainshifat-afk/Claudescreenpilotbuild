package com.example.voice.chotu

/**
 * Small English text-to-phoneme converter (misaki / Kokoro phoneme set).
 * Pure Kotlin, so it can be unit-tested on the JVM.
 *
 * The official Chotu packages use the "uccharan" G2P, which has no Android port,
 * so this uses the misaki US / British lexicons plus simple rules for unknown words.
 */
class ChotuG2p(private val british: Boolean = false, private val lookup: (String) -> String?) {

    fun phonemize(text: String): String {
        val tokens = TOKEN.findAll(normalize(text)).map { it.value }.toList()
        val out = StringBuilder()
        tokens.forEachIndexed { i, token ->
            if (token.first().isLetter()) {
                val next = tokens.getOrNull(i + 1)?.takeIf { it.first().isLetter() }
                val phonemes = word(token, next)
                if (phonemes.isNotEmpty()) {
                    if (out.isNotEmpty()) out.append(' ')
                    out.append(phonemes)
                }
            } else if (out.isNotEmpty()) {
                out.append(token)
            }
        }
        return out.toString()
    }

    private fun normalize(raw: String): String {
        var s = raw.replace('’', '\'')
        s = s.replace(Regex("https?://\\S+"), " link ")
        s = s.replace(Regex("(?<=\\d),(?=\\d{3})"), "")
        s = s.replace(Regex("\\b(\\d{1,2}):(\\d{2})\\b")) { m ->
            val minute = m.groupValues[2].toInt()
            val minuteWords = when {
                minute == 0 -> "o'clock"
                minute < 10 -> "oh " + number(minute.toLong())
                else -> number(minute.toLong())
            }
            " ${number(m.groupValues[1].toLong())} $minuteWords "
        }
        s = s.replace(Regex("\\$(\\d+)(?:\\.(\\d{2}))?")) { m ->
            val cents = m.groupValues[2].toIntOrNull() ?: 0
            "${m.groupValues[1]} dollars" + if (cents > 0) " and $cents cents" else ""
        }
        s = s.replace("%", " percent ").replace("&", " and ").replace("@", " at ")
            .replace("+", " plus ").replace("=", " equals ")
        s = s.replace(Regex("\\d+(\\.\\d+)?")) { " ${spokenNumber(it.value)} " }
        // "openSettings" -> "open Settings"; known names such as "YouTube" stay whole.
        s = s.replace(Regex("[A-Za-z]+")) { m ->
            if (find(m.value) != null) m.value
            else m.value.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
        }
        return s.replace('-', ' ').replace('/', ' ')
    }

    private fun spokenNumber(value: String): String {
        val whole = value.substringBefore('.')
        val fraction = value.substringAfter('.', "")
        val head = if (whole.length > 12 || (whole.length > 1 && whole.startsWith("0"))) {
            whole.map { ONES[it - '0'] }.joinToString(" ")
        } else {
            number(whole.toLong())
        }
        if (fraction.isEmpty()) return head
        return head + " point " + fraction.map { ONES[it - '0'] }.joinToString(" ")
    }

    private fun number(n: Long): String = when {
        n < 20 -> ONES[n.toInt()]
        n < 100 -> TENS[(n / 10).toInt()] + if (n % 10 != 0L) " " + ONES[(n % 10).toInt()] else ""
        n < 1_000 -> group(n, 100, "hundred")
        n < 1_000_000 -> group(n, 1_000, "thousand")
        n < 1_000_000_000 -> group(n, 1_000_000, "million")
        else -> group(n, 1_000_000_000, "billion")
    }

    private fun group(n: Long, unit: Long, name: String): String =
        number(n / unit) + " " + name + if (n % unit != 0L) " " + number(n % unit) else ""

    private fun find(word: String): String? {
        lookup(word)?.let { return it }
        val lower = word.lowercase()
        return lookup(lower) ?: lookup(lower.replaceFirstChar { it.uppercase() })
    }

    private fun word(token: String, next: String?): String {
        val word = token.trim('\'')
        if (word.isEmpty()) return ""
        val beforeVowel = next != null && next.first().lowercaseChar() in "aeiou"
        when (word.lowercase()) {
            "a" -> if (next != null) return "ɐ"
            "the" -> return if (beforeVowel) "ði" else "ðə"
            "to" -> if (next != null) return if (beforeVowel) "tʊ" else "tə"
        }
        find(word)?.let { return it }
        if (word.length in 2..5 && word.all { it.isUpperCase() }) return spell(word)
        inflected(word)?.let { return it }
        compound(word)?.let { return it }
        return guess(word.lowercase())
    }

    private fun spell(word: String): String =
        word.mapNotNull { lookup(it.uppercaseChar().toString()) }.joinToString(" ")

    private fun inflected(word: String): String? {
        val lower = word.lowercase()
        if (lower.endsWith("'s") || lower.endsWith("s")) {
            val stems = listOf(lower.removeSuffix("'s"), lower.removeSuffix("s"), lower.removeSuffix("es"))
            for (stem in stems.filter { it != lower && it.length > 1 }) {
                val p = find(stem) ?: continue
                return p + when (p.last()) {
                    's', 'z', 'ʃ', 'ʒ', 'ʧ', 'ʤ' -> "ᵻz"
                    'p', 't', 'k', 'f', 'θ' -> "s"
                    else -> "z"
                }
            }
        }
        if (lower.endsWith("ed")) {
            for (stem in listOf(lower.dropLast(2), lower.dropLast(1)).filter { it.length > 1 }) {
                val p = find(stem) ?: continue
                return p + when (p.last()) {
                    't', 'd' -> "ᵻd"
                    'p', 'k', 'f', 's', 'ʃ', 'ʧ', 'θ' -> "t"
                    else -> "d"
                }
            }
        }
        if (lower.endsWith("ing")) {
            for (stem in listOf(lower.dropLast(3), lower.dropLast(3) + "e").filter { it.length > 1 }) {
                val p = find(stem) ?: continue
                return p + "ɪŋ"
            }
        }
        return null
    }

    private fun compound(word: String): String? {
        for (cut in word.length - 3 downTo 3) {
            val left = find(word.substring(0, cut)) ?: continue
            val right = find(word.substring(cut)) ?: continue
            return left + right.replace('ˈ', 'ˌ')
        }
        return null
    }

    /** Rough letter-to-sound fallback, mostly for names. */
    private fun guess(word: String): String {
        val out = StringBuilder("ˈ")
        var i = 0
        while (i < word.length) {
            val rule = RULES.firstOrNull { word.startsWith(it.first, i) }
            if (rule == null) {
                i++
                continue
            }
            // Skip doubled consonants.
            if (out.isEmpty() || !(i > 0 && word[i] == word[i - 1] && word[i] !in "aeiou")) {
                out.append(rule.second)
            }
            i += rule.first.length
        }
        val result = if (british) out.toString().replace('O', 'Q') else out.toString()
        return if (result.length > 1) result else ""
    }

    private companion object {
        val TOKEN = Regex("[A-Za-z]+(?:'[A-Za-z]+)*|[.,!?;:…—]")
        val ONES = listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
        )
        val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        val RULES = listOf(
            "sh" to "ʃ", "ch" to "ʧ", "th" to "θ", "ph" to "f", "kh" to "k", "gh" to "ɡ", "bh" to "b",
            "dh" to "d", "ng" to "ŋ", "ck" to "k", "qu" to "kw", "ee" to "i", "oo" to "u", "ea" to "i",
            "ai" to "A", "ay" to "A", "oa" to "O", "ou" to "W", "ow" to "W", "oi" to "Y", "oy" to "Y",
            "a" to "ɑ", "b" to "b", "c" to "k", "d" to "d", "e" to "ɛ", "f" to "f", "g" to "ɡ", "h" to "h",
            "i" to "ɪ", "j" to "ʤ", "k" to "k", "l" to "l", "m" to "m", "n" to "n", "o" to "O", "p" to "p",
            "q" to "k", "r" to "ɹ", "s" to "s", "t" to "t", "u" to "ʌ", "v" to "v", "w" to "w", "x" to "ks",
            "y" to "i", "z" to "z"
        )
    }
}

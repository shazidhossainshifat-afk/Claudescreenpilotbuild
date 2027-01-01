package com.example.voice.kokoro

/**
 * Splits a reply into pieces that are spoken one after another. Very short
 * sentences are joined, and very long ones are cut at a comma or a space.
 */
fun splitSentences(text: String, minLength: Int = 30, maxLength: Int = 220): List<String> {
    val out = mutableListOf<String>()
    var pending = ""
    for (sentence in text.split(Regex("(?<=[.!?;…])\\s+|\\n+"))) {
        var rest = sentence.trim()
        if (rest.isEmpty()) continue
        if (pending.isNotEmpty()) {
            rest = "$pending $rest"
            pending = ""
        }
        while (rest.length > maxLength) {
            val head = rest.substring(0, maxLength)
            val cut = head.lastIndexOf(", ").takeIf { it >= minLength }?.plus(1)
                ?: head.lastIndexOf(' ').takeIf { it > 0 }
                ?: maxLength
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.length < minLength) pending = rest else out += rest
    }
    if (pending.isNotEmpty()) out += pending
    return out
}

/**
 * Like [splitSentences], but makes the first piece small so the voice starts sooner:
 * a short opening sentence is spoken alone, and a long one is cut at its first comma.
 */
fun splitForSpeech(text: String): List<String> {
    val trimmed = text.trim()
    val cut = Regex("[.!?;,…:](?=\\s)|\\n").findAll(trimmed)
        .map { it.range.last + 1 }
        .firstOrNull { it >= FIRST_MIN }
    if (cut == null || cut > FIRST_MAX || cut >= trimmed.length) return splitSentences(trimmed)
    return listOf(trimmed.substring(0, cut).trim()) + splitSentences(trimmed.substring(cut))
}

private const val FIRST_MIN = 8
private const val FIRST_MAX = 90

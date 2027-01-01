package com.example.voice.kokoro

/**
 * Decides whether playback can start now and still never have to wait for a
 * piece that is not generated yet.
 *
 * [bufferedSeconds] of audio are ready, [remainingChars] are the lengths of the
 * pieces still to generate, [secondsPerChar] is how much audio one character
 * gives and [costPerSecond] how long one second of audio takes to generate.
 */
fun canStartPlaying(
    bufferedSeconds: Double,
    remainingChars: List<Int>,
    secondsPerChar: Double,
    costPerSecond: Double,
    playbackRate: Double,
    margin: Double = 1.15
): Boolean {
    var workNeeded = 0.0
    var playable = bufferedSeconds / playbackRate
    for (chars in remainingChars) {
        val audio = chars * secondsPerChar
        workNeeded += audio * costPerSecond * margin
        if (workNeeded > playable) return false
        playable += audio / playbackRate
    }
    return true
}

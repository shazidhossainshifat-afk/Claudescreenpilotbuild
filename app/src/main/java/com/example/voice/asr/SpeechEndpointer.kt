package com.example.voice.asr

/** Samples in one frame: 32 ms of 16 kHz audio, the size Silero VAD expects. */
const val ASR_FRAME = 512

private const val PRE_ROLL_FRAMES = 12      // ~0.4 s kept from before speech is noticed
private const val START_FRAMES = 3          // ~0.1 s of speech to start
private const val END_SILENCE_FRAMES = 35   // ~1.1 s of silence ends the utterance
private const val MIN_SPEECH_FRAMES = 7     // shorter sounds are noise
private const val MAX_FRAMES = 940          // ~30 s

/**
 * Cuts one utterance out of the microphone stream using a speech probability per frame.
 */
class SpeechEndpointer {

    private val preRoll = ArrayDeque<FloatArray>()
    private val frames = ArrayList<FloatArray>()
    private var run = 0
    private var silence = 0
    private var speech = 0

    var started = false
        private set

    /** Adds a frame; returns the whole utterance once the speaker has finished. */
    fun add(frame: FloatArray, probability: Float): FloatArray? {
        if (!started) {
            preRoll.addLast(frame)
            if (preRoll.size > PRE_ROLL_FRAMES) preRoll.removeFirst()
            run = if (probability >= 0.5f) run + 1 else 0
            if (run >= START_FRAMES) {
                started = true
                speech = run
                frames.addAll(preRoll)
                preRoll.clear()
            }
            return null
        }
        frames.add(frame)
        if (probability >= 0.35f) {
            silence = 0
            speech++
        } else {
            silence++
        }
        if (silence < END_SILENCE_FRAMES && frames.size < MAX_FRAMES) return null
        return finish()
    }

    /** The speech collected so far (null if there is none worth recognizing), and starts over. */
    fun finish(): FloatArray? {
        val audio = if (speech >= MIN_SPEECH_FRAMES) {
            FloatArray(frames.size * ASR_FRAME).also { out ->
                frames.forEachIndexed { i, f -> f.copyInto(out, i * ASR_FRAME) }
            }
        } else {
            null
        }
        preRoll.clear()
        frames.clear()
        run = 0
        silence = 0
        speech = 0
        started = false
        return audio
    }
}

package com.example.voice.kokoro

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** On-device Kokoro-82M v1.0 (8-bit ONNX) inference, 24 kHz mono. */
class KokoroTtsEngine(context: Context, private val store: KokoroModelStore) {

    private val appContext = context.applicationContext
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val session: OrtSession by lazy {
        val options = OrtSession.SessionOptions()
        // Most phones have only two or four fast cores. Spreading the work onto the
        // slow ones makes every step wait for them.
        options.setIntraOpNumThreads(2)
        env.createSession(store.modelFile.absolutePath, options)
    }
    private val vocab: Map<Char, Long> by lazy {
        val json = JSONObject(appContext.assets.open("kokoro/vocab.json").bufferedReader().use { it.readText() })
        json.keys().asSequence().filter { it.length == 1 }.associate { it[0] to json.getLong(it) }
    }
    private val usG2p: KokoroG2p by lazy { loadG2p("kokoro/en_us.tsv", british = false) }
    private val gbG2p: KokoroG2p by lazy { loadG2p("kokoro/en_gb.tsv", british = true) }

    private fun loadG2p(asset: String, british: Boolean): KokoroG2p {
        val lexicon = SortedLexicon(appContext.assets.open(asset).use { it.readBytes() })
        return KokoroG2p(british, lexicon::get)
    }

    private val voiceCache = HashMap<String, ByteArray>()

    /** Loads the model and dictionary ahead of time, so the first reply does not wait for them. */
    fun warmUp(voice: String) {
        synthesize("Hello.", voice)
    }

    /** A voice file holds one 256-value style row for every possible input length. */
    private fun styleFor(voice: String, length: Int): FloatArray {
        val bytes = voiceCache.getOrPut(voice) { store.voiceFile(voice).readBytes() }
        val rows = bytes.size / (STYLE_SIZE * 4)
        val style = FloatArray(STYLE_SIZE)
        ByteBuffer.wrap(bytes, length.coerceIn(0, rows - 1) * STYLE_SIZE * 4, STYLE_SIZE * 4)
            .order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(style)
        return style
    }

    /** Returns null when [text] has nothing to pronounce. Call from a background thread. */
    @Synchronized
    fun synthesize(text: String, voice: String): FloatArray? {
        val g2p = if (isBritishVoice(voice)) gbG2p else usG2p
        val body = g2p.phonemize(text).mapNotNull { vocab[it] }.take(MAX_TOKENS)
        if (body.isEmpty()) return null
        val ids = (listOf(0L) + body + 0L).toLongArray() // 0 = padding at both ends

        val tokens = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong()))
        val style = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(styleFor(voice, body.size)), longArrayOf(1, STYLE_SIZE.toLong())
        )
        val speed = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1f)), longArrayOf(1))
        try {
            session.run(mapOf("input_ids" to tokens, "style" to style, "speed" to speed)).use { result ->
                val buffer = (result.get(0) as OnnxTensor).floatBuffer
                return FloatArray(buffer.remaining()).also { buffer.get(it) }
            }
        } finally {
            tokens.close()
            style.close()
            speed.close()
        }
    }

    private companion object {
        const val STYLE_SIZE = 256
        const val MAX_TOKENS = 509
    }
}

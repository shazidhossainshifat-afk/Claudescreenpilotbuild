package com.example.voice.chotu

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * On-device Chotu-TTS v0.3 inference. The chunked streaming loop follows
 * src/chotu_tts/inference/onnx.py of KingNish24/chotu-tts.
 */
class ChotuTtsEngine(context: Context, private val store: ChotuModelStore) {

    private val appContext = context.applicationContext
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val session: OrtSession by lazy {
        env.createSession(store.modelFile.absolutePath, OrtSession.SessionOptions())
    }
    private val vocab: Map<Char, Long> by lazy {
        val json = JSONObject(appContext.assets.open("chotu/vocab.json").bufferedReader().use { it.readText() })
        json.keys().asSequence().filter { it.length == 1 }.associate { it[0] to json.getLong(it) }
    }
    private val usG2p: ChotuG2p by lazy { loadG2p("chotu/en_us.tsv", british = false) }
    private val gbG2p: ChotuG2p by lazy { loadG2p("chotu/en_gb.tsv", british = true) }

    private fun loadG2p(asset: String, british: Boolean): ChotuG2p {
        val lexicon = SortedLexicon(appContext.assets.open(asset).use { it.readBytes() })
        return ChotuG2p(british, lexicon::get)
    }

    private fun loadVoice(voice: String): FloatArray {
        val bytes = store.voiceFile(voice).readBytes()
        val vector = FloatArray(bytes.size / 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(vector)
        return vector
    }

    /**
     * Generates 24 kHz mono audio and hands each chunk to [onChunk].
     * Stops early when [onChunk] returns false. Call from a background thread.
     */
    fun synthesize(text: String, voice: String, onChunk: (FloatArray) -> Boolean) {
        val g2p = if (isBritishVoice(voice)) gbG2p else usG2p
        val body = g2p.phonemize(text).mapNotNull { vocab[it] }
        require(body.isNotEmpty()) { "Chotu could not read this text." }
        val ids = (listOf(0L) + body + 0L).toLongArray() // 0 = BOS / EOS

        val voiceVec = loadVoice(voice)

        val initial = HashMap<String, OnnxTensor>()
        var previous: OrtSession.Result? = null
        try {
            for ((name, node) in session.inputInfo) {
                if (name in FIXED_INPUTS) continue
                val info = node.info as TensorInfo
                val shape = info.shape.map { if (it < 0) 1L else it }.toLongArray()
                val count = shape.fold(1L, Long::times).toInt()
                initial[name] = if (info.type == OnnxJavaType.INT64) {
                    OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(count)), shape)
                } else {
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(count)), shape)
                }
            }

            var states: Map<String, OnnxTensor> = initial
            var pos = 0
            var chunk = 2
            while (pos < ids.size) {
                val commit = minOf(chunk, ids.size - pos)
                val window = ids.copyOfRange(pos, minOf(ids.size, pos + commit + LOOKAHEAD))
                val phonemes = OnnxTensor.createTensor(
                    env, LongBuffer.wrap(window), longArrayOf(1, window.size.toLong())
                )
                val speaker = OnnxTensor.createTensor(
                    env, FloatBuffer.wrap(voiceVec), longArrayOf(1, voiceVec.size.toLong())
                )
                val commitLen = OnnxTensor.createTensor(
                    env, LongBuffer.wrap(longArrayOf(commit.toLong())), longArrayOf(1)
                )
                val result = try {
                    session.run(
                        HashMap(states).apply {
                            put("phoneme_chunk", phonemes)
                            put("voice_vec", speaker)
                            put("commit_len", commitLen)
                        }
                    )
                } finally {
                    phonemes.close()
                    speaker.close()
                    commitLen.close()
                }
                previous?.close()
                previous = result
                states = states.keys.associateWith { result.get("new_$it").get() as OnnxTensor }

                val buffer = (result.get(0) as OnnxTensor).floatBuffer
                val audio = FloatArray(buffer.remaining()).also { buffer.get(it) }
                pos += commit
                chunk += CHUNK_GROWTH
                if (audio.isNotEmpty() && !onChunk(audio)) return
            }
        } finally {
            previous?.close()
            initial.values.forEach { it.close() }
        }
    }

    private companion object {
        val FIXED_INPUTS = setOf("phoneme_chunk", "voice_vec", "commit_len")
        const val LOOKAHEAD = 2
        const val CHUNK_GROWTH = 8
    }
}

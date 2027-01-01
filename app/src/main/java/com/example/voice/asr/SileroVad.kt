package com.example.voice.asr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer

private const val CONTEXT = 64

/** Silero voice activity detector: how likely a frame is speech. */
class SileroVad(modelPath: String) : AutoCloseable {

    private val env = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        env.createSession(modelPath, options)
    }
    private var state = FloatArray(2 * 128)
    private val input = FloatArray(CONTEXT + ASR_FRAME)

    fun probability(frame: FloatArray): Float {
        // The model wants the last samples of the previous frame in front of this one.
        input.copyInto(input, 0, ASR_FRAME, ASR_FRAME + CONTEXT)
        frame.copyInto(input, CONTEXT)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, input.size.toLong())).use { audio ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(state), longArrayOf(2, 1, 128)).use { memory ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(16_000)), longArrayOf()).use { rate ->
                    session.run(mapOf("input" to audio, "state" to memory, "sr" to rate)).use { result ->
                        val probability = (result.get(0) as OnnxTensor).floatBuffer.get(0)
                        val next = FloatArray(state.size)
                        (result.get(1) as OnnxTensor).floatBuffer.get(next)
                        state = next
                        return probability
                    }
                }
            }
        }
    }

    override fun close() = session.close()
}

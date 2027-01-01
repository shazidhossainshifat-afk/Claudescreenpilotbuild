package com.example.voice.asr

/** Calls into libtinyasr_jni.so. Use from one thread only. */
object TinyAsrNative {

    /** False on a phone or build without the library (it is built for arm64 only). */
    val available: Boolean by lazy {
        runCatching { System.loadLibrary("tinyasr_jni") }.isSuccess
    }

    external fun loadModel(asrPath: String, vadPath: String): Long

    external fun transcribe(handle: Long, language: String, audio: FloatArray): ByteArray

    external fun loadDetector(lidPath: String, vadPath: String): Long

    external fun detect(handle: Long, audio: FloatArray, candidates: String): String
}

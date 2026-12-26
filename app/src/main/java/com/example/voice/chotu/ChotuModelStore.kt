package com.example.voice.chotu

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val BASE_URL = "https://huggingface.co/KingNish/Chotu-TTS-v0.3/resolve/main/"

private data class RemoteFile(val path: String, val size: Int, val sha256: String)

/** Downloads the Chotu model and voices once, and verifies every file by SHA-256. */
class ChotuModelStore(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "chotu_v03")
    private val mutex = Mutex()

    val modelFile: File get() = File(dir, MODEL.path)

    fun voiceFile(voice: String): File = File(dir, "voices/$voice.bin")

    fun isInstalled(): Boolean =
        FILES.all { File(dir, it.path).length() == it.size.toLong() }

    suspend fun download(onProgress: (Int) -> Unit) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val total = FILES.sumOf { it.size }
            var done = 0
            for (file in FILES) {
                ensureActive()
                val target = File(dir, file.path)
                if (target.length() != file.size.toLong()) fetch(file, target)
                done += file.size
                onProgress((done * 100L / total).toInt())
            }
        }
    }

    private fun fetch(file: RemoteFile, target: File) {
        target.parentFile?.mkdirs()
        val conn = (URL(BASE_URL + file.path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "screenpilot")
        }
        try {
            check(conn.responseCode == 200) { "Chotu download failed: HTTP ${conn.responseCode}" }
            val bytes = conn.inputStream.use { it.readBytes() }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            check(bytes.size == file.size && hash == file.sha256) {
                "Chotu file check failed: ${file.path}"
            }
            val part = File(target.path + ".part")
            part.writeBytes(bytes)
            check(part.renameTo(target)) { "Could not save ${file.path}" }
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        private val FILES = listOf(
        RemoteFile("chotu_tts_v0_3_int8_mm.onnx", 1246743, "77ce2894585d9bf7b53cf64314e48957fcd03536ef4614fd1fe9fb14c3f58874"),
        RemoteFile("voices/af_heart.bin", 896, "6452ae6529f835d0331f427150f55c84f8e3f643959ae864bafb1134aeac33fb"),
        RemoteFile("voices/af_bella.bin", 896, "d9345e7ccf291d86bfcebed7d1dd451123e6acb72c7a6129fe6462517624009a"),
        RemoteFile("voices/af_nicole.bin", 896, "f9ffe877a441a8d59dc2f4064085c426384f659281c2a2db7bfc6d9170b8e4f9"),
        RemoteFile("voices/am_adam.bin", 896, "f0c61ed8b50da5e1c90000ddf8b7919c3beca3c572cdfa0245617a7fa28d4183"),
        RemoteFile("voices/am_fenrir.bin", 896, "f6716398b1b00b1e66c16b42eee0f04ba1eb721db8cd8c4f8e338266b654708d"),
        RemoteFile("voices/am_michael.bin", 896, "c1a4ede452168785d34c320407cdc4ab71b7f958b8626a01e094dc90b07965b6"),
        RemoteFile("voices/bf_emma.bin", 896, "c3b192c8b6682f9e0919d0f239f2d56e35eb3f5ad9070df96dd3e5e7da5b7780"),
        RemoteFile("voices/bm_lewis.bin", 896, "4c0286be891b2c6841965e2fe2911f2d66820ae391225236085147cab1e4ea14")
        )
        private val MODEL = FILES.first()
    }
}

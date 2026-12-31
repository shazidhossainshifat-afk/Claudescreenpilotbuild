package com.example.voice.kokoro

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

// Pinned to one revision so the files can never change under the app.
private const val BASE_URL =
    "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/1939ad2a8e416c0acfeecc08a694d14ef25f2231/"

private data class RemoteFile(val path: String, val size: Int, val sha256: String? = null)

/** Downloads the Kokoro model and voices once. The model is checked by SHA-256, voices by size. */
class KokoroModelStore(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "kokoro_v1")
    private val mutex = Mutex()
    private val oldChotuDir = File(context.applicationContext.filesDir, "chotu_v03")

    val modelFile: File get() = File(dir, MODEL.path)

    fun voiceFile(voice: String): File = File(dir, "voices/$voice.bin")

    fun isInstalled(): Boolean =
        FILES.all { File(dir, it.path).length() == it.size.toLong() }

    suspend fun download(onProgress: (Int) -> Unit) = mutex.withLock {
        withContext(Dispatchers.IO) {
            oldChotuDir.deleteRecursively()
            val total = FILES.sumOf { it.size }
            var done = 0
            for (file in FILES) {
                ensureActive()
                val target = File(dir, file.path)
                if (target.length() != file.size.toLong()) {
                    var last = -1
                    fetch(file, target) { bytes ->
                        ensureActive()
                        val percent = ((done + bytes) * 100L / total).toInt()
                        if (percent != last) {
                            last = percent
                            onProgress(percent)
                        }
                    }
                }
                done += file.size
                onProgress((done * 100L / total).toInt())
            }
        }
    }

    private fun fetch(file: RemoteFile, target: File, onBytes: (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val conn = (URL(BASE_URL + file.path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "screenpilot")
        }
        try {
            check(conn.responseCode == 200) { "Kokoro download failed: HTTP ${conn.responseCode}" }
            // Streamed to disk: the model is too large to hold in memory.
            val part = File(target.path + ".part")
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        written += read
                        onBytes(written)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(written == file.size.toLong() && (file.sha256 == null || hash == file.sha256)) {
                "Kokoro file check failed: ${file.path}"
            }
            check(part.renameTo(target)) { "Could not save ${file.path}" }
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        private val FILES = listOf(
            RemoteFile(
                "onnx/model_quantized.onnx", 92361116,
                "fbae9257e1e05ffc727e951ef9b9c98418e6d79f1c9b6b13bd59f5c9028a1478"
            ),
            RemoteFile("voices/af_heart.bin", 522240),
            RemoteFile("voices/af_bella.bin", 522240),
            RemoteFile("voices/af_nicole.bin", 522240),
            RemoteFile("voices/am_adam.bin", 522240),
            RemoteFile("voices/am_fenrir.bin", 522240),
            RemoteFile("voices/am_michael.bin", 522240),
            RemoteFile("voices/bf_emma.bin", 522240),
            RemoteFile("voices/bm_lewis.bin", 522240)
        )
        private val MODEL = FILES.first()
    }
}

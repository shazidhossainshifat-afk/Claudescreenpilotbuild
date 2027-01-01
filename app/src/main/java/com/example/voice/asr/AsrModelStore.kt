package com.example.voice.asr

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

// Pinned to one commit so the files can never change under the app.
private const val BASE_URL =
    "https://raw.githubusercontent.com/dkaraush/tinyasr/82df8aaa266baacd80f54f80459028dd24e55b31/models/"

/** [downloadSize] and [sha256] describe the .gz file, [size] the unpacked file. */
private data class ModelFile(val name: String, val downloadSize: Long, val sha256: String, val size: Long)

private val FILES = listOf(
    ModelFile("silero_vad.onnx", 1936861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", 2204103),
    ModelFile("tinylid.bin", 3878012, "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79", 4443098),
    ModelFile("bn.tzf", 35834382, "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", 40115488),
    ModelFile("en-ru-uk.tzf", 33400935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", 38257705)
)

data class AsrDownloadState(
    val installed: Boolean = false,
    val percent: Int? = null,
    val error: String? = null
)

/** Downloads the TinyASR speech models once, into the app's private storage. */
object AsrModelStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AsrDownloadState())
    val state: StateFlow<AsrDownloadState> = _state.asStateFlow()

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "tinyasr_v10")

    fun file(context: Context, name: String) = File(dir(context), name)

    fun isInstalled(context: Context): Boolean =
        FILES.all { file(context, it.name).length() == it.size }

    fun refresh(context: Context) {
        if (_state.value.percent == null) {
            _state.value = _state.value.copy(installed = isInstalled(context))
        }
    }

    @Synchronized
    fun download(context: Context) {
        if (_state.value.percent != null) return
        val app = context.applicationContext
        _state.value = AsrDownloadState(percent = 0)
        scope.launch {
            try {
                val total = FILES.sumOf { it.downloadSize }
                var done = 0L
                for (model in FILES) {
                    val target = file(app, model.name)
                    if (target.length() != model.size) {
                        fetch(model, target) { bytes ->
                            val percent = ((done + bytes) * 100 / total).toInt().coerceAtMost(99)
                            if (percent != _state.value.percent) _state.value = AsrDownloadState(percent = percent)
                        }
                    }
                    done += model.downloadSize
                }
                _state.value = AsrDownloadState(installed = isInstalled(app))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = AsrDownloadState(error = e.localizedMessage ?: "Download failed")
            }
        }
    }

    private fun fetch(model: ModelFile, target: File, onBytes: (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val packed = File(target.path + ".gz")
        val unpacked = File(target.path + ".part")
        val conn = (URL(BASE_URL + model.name + ".gz").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "screenpilot")
        }
        try {
            check(conn.responseCode == 200) { "Speech model download failed: HTTP ${conn.responseCode}" }
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            conn.inputStream.use { input ->
                packed.outputStream().use { output ->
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
            check(written == model.downloadSize && hash == model.sha256) {
                "Speech model check failed: ${model.name}"
            }
            GZIPInputStream(packed.inputStream()).use { input ->
                unpacked.outputStream().use { output -> input.copyTo(output) }
            }
            check(unpacked.length() == model.size && unpacked.renameTo(target)) {
                "Could not save ${model.name}"
            }
        } finally {
            packed.delete()
            conn.disconnect()
        }
    }
}

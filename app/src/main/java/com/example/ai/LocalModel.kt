package com.example.ai

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "LocalModel"

// Pinned to one revision so the files can never change under the app.
private const val BASE_URL = "https://huggingface.co/mradermacher/GUI-Owl-1.5-2B-Instruct-GGUF/resolve/" +
    "a0592aa615540e507a918bc6281fdbfc1b441361/"
private const val MODEL_FILE = "GUI-Owl-1.5-2B-Instruct.Q4_K_M.gguf"
private const val VISION_FILE = "GUI-Owl-1.5-2B-Instruct.mmproj-Q8_0.gguf"
private const val NEEDED_BYTES = 2_200_000_000L
private const val START_TIMEOUT_MS = 240_000L
const val LOCAL_PORT = 8080

data class LocalModelState(
    val installed: Boolean = false,
    /** Download percent of the current file, or null when not downloading. */
    val percent: Int? = null,
    val filePosition: String = "",
    val note: String? = null
)

/**
 * The offline GUI model: downloads it inside the app and runs the llama.cpp server
 * that the build puts into the APK.
 */
object LocalModel {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LocalModelState())
    val state: StateFlow<LocalModelState> = _state.asStateFlow()

    private lateinit var app: Context
    private var download: Job? = null
    private var server: Process? = null

    private val dir: File get() = File(app.filesDir, "gui_owl")
    private val binary: File get() = File(app.applicationInfo.nativeLibraryDir, "libllama_server.so")

    fun init(context: Context) {
        app = context.applicationContext
        _state.value = _state.value.copy(installed = isInstalled())
    }

    private fun isInstalled() = File(dir, MODEL_FILE).exists() && File(dir, VISION_FILE).exists()

    fun download() {
        if (download?.isActive == true) return
        _state.value = LocalModelState(percent = 0)
        download = scope.launch {
            try {
                dir.mkdirs()
                val have = dir.listFiles()?.sumOf { it.length() } ?: 0L
                check(dir.usableSpace > NEEDED_BYTES - have) { "Not enough free storage. About 2 GB is needed." }
                listOf(MODEL_FILE, VISION_FILE).forEachIndexed { i, name ->
                    fetch(name, "file ${i + 1} of 2")
                }
                _state.value = LocalModelState(installed = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.value = LocalModelState(installed = isInstalled())
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Download failed", e)
                _state.value = LocalModelState(
                    note = (e.message ?: "Download failed.") + " Tap Download to continue from where it stopped."
                )
            }
        }
    }

    /** Resumes a partly downloaded file; a file only gets its final name once complete. */
    private suspend fun fetch(name: String, position: String) {
        val target = File(dir, name)
        if (target.exists()) return
        val part = File(dir, "$name.part")
        val start = part.length()
        val conn = URL(BASE_URL + name).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "screenpilot")
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (start > 0) conn.setRequestProperty("Range", "bytes=$start-")
            val code = conn.responseCode
            check(code == 200 || code == 206) { "Download failed: HTTP $code." }
            val resumed = code == 206
            val length = conn.contentLengthLong
            check(length > 0) { "The server did not say how big the file is." }
            var done = if (resumed) start else 0L
            val total = done + length
            RandomAccessFile(part, "rw").use { out ->
                out.setLength(done)
                out.seek(done)
                conn.inputStream.use { input ->
                    val buffer = ByteArray(256 * 1024)
                    var shown = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        val percent = (done * 100 / total).toInt()
                        if (percent != shown) {
                            shown = percent
                            _state.value = LocalModelState(percent = percent, filePosition = position)
                        }
                    }
                }
            }
            check(done == total) { "The connection dropped." }
            val magic = part.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
            if (String(magic) != "GGUF") {
                part.delete()
                error("The downloaded file is not a model.")
            }
            check(part.renameTo(target)) { "Could not save $name." }
        } finally {
            conn.disconnect()
        }
    }

    fun delete() {
        download?.cancel()
        stopServer()
        dir.deleteRecursively()
        _state.value = LocalModelState()
    }

    /** Starts the server if needed and waits until the model is loaded. Blocks. */
    @Synchronized
    fun ensureRunning() {
        if (healthy()) return
        if (!isInstalled()) {
            throw LocalModelException("Download the offline model first: Controls > AI Provider > Offline.")
        }
        if (!binary.exists() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            throw LocalModelException("This build or phone cannot run the offline model (64-bit Android 9 or newer).")
        }
        val log = File(app.filesDir, "llama.log")
        if (server?.isAlive != true) {
            server = ProcessBuilder(
                binary.absolutePath,
                "-m", File(dir, MODEL_FILE).absolutePath,
                "--mmproj", File(dir, VISION_FILE).absolutePath,
                "--host", "127.0.0.1",
                "--port", LOCAL_PORT.toString(),
                "-c", "4096",
                "-t", "4",
                "-np", "1",
                "--jinja",
                "--no-ui",
                "--cache-ram", "0"
            ).redirectErrorStream(true).redirectOutput(log).start()
        }
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (healthy()) return
            if (server?.isAlive != true) {
                val reason = runCatching { log.readLines().takeLast(3).joinToString(" ") }.getOrDefault("")
                throw LocalModelException("The offline model could not start. ${reason.takeLast(200)}")
            }
            Thread.sleep(700)
        }
        stopServer()
        throw LocalModelException("The offline model took too long to load.")
    }

    private fun healthy(): Boolean = try {
        val conn = URL("http://127.0.0.1:$LOCAL_PORT/health").openConnection() as HttpURLConnection
        conn.connectTimeout = 1_000
        conn.readTimeout = 3_000
        try {
            conn.responseCode == 200
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        false
    }

    fun stopServer() {
        server?.destroy()
        server = null
    }
}

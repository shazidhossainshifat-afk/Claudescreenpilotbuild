package com.example.agent

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val MAX_LIST = 80
private const val MAX_READ_CHARS = 4000

/** Formats that are not plain text; writing model text into them would only make a broken file. */
private val BINARY_EXTENSIONS = setOf(
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "apk", "zip", "rar", "7z",
    "jpg", "jpeg", "png", "gif", "webp", "mp3", "wav", "m4a", "ogg", "mp4", "mkv", "avi"
)

enum class FileOp { LIST, READ, WRITE, APPEND, MKDIR, COPY, MOVE, DELETE }

/**
 * File work inside the phone's shared storage only. Deleting or replacing
 * needs the user's approval first (see [approvalQuestion]).
 */
class AgentFiles(root: File, private val pdfWriter: (File, String) -> Unit) {

    private val root = root.canonicalFile

    /** The question to ask before this action may run, or null if nothing is lost. */
    fun approvalQuestion(action: AgentAction.FileTask): String? = runCatching {
        when (action.op) {
            FileOp.DELETE -> {
                val file = resolve(action.path)
                when {
                    file == root || !file.exists() -> null
                    file.isDirectory -> {
                        val count = file.walk().count { it.isFile }
                        "Permanently delete the folder ${shown(file)} and its $count files?"
                    }
                    else -> "Permanently delete ${shown(file)}?"
                }
            }
            FileOp.WRITE -> resolve(action.path).takeIf { it.isFile }
                ?.let { "Replace the existing file ${shown(it)}?" }
            FileOp.COPY, FileOp.MOVE ->
                target(resolve(action.path), resolve(action.destPath)).takeIf { it.isFile }
                    ?.let { "Replace the existing file ${shown(it)}?" }
            else -> null
        }
    }.getOrNull()

    /** [approved] must only be true after the user has said yes. */
    fun run(action: AgentAction.FileTask, approved: Boolean): ActionExecutionResult = try {
        val file = resolve(action.path)
        val message = when (action.op) {
            FileOp.LIST -> list(file)
            FileOp.READ -> read(file)
            FileOp.WRITE -> write(file, action.content, approved)
            FileOp.APPEND -> append(file, action.content)
            FileOp.MKDIR -> {
                check(file.isDirectory || file.mkdirs()) { "Could not create the folder" }
                "Folder ready: ${shown(file)}"
            }
            FileOp.COPY -> transfer(file, resolve(action.destPath), false, approved)
            FileOp.MOVE -> transfer(file, resolve(action.destPath), true, approved)
            FileOp.DELETE -> delete(file, approved)
        }
        ActionExecutionResult(true, message)
    } catch (e: Exception) {
        ActionExecutionResult(false, e.message ?: "File action failed")
    }

    private fun resolve(path: String): File {
        require(path.isNotBlank()) { "No file path was given" }
        var relative = path.trim()
        for (prefix in listOf("/storage/emulated/0", "/sdcard")) {
            if (relative == prefix || relative.startsWith("$prefix/")) {
                relative = relative.removePrefix(prefix)
            }
        }
        val file = File(root, relative.trimStart('/')).canonicalFile
        require(file == root || file.path.startsWith(root.path + File.separator)) {
            "Only files in phone storage can be used"
        }
        return file
    }

    private fun shown(file: File): String = file.path.removePrefix(root.path).ifEmpty { "/" }

    private fun list(dir: File): String {
        require(dir.isDirectory) { "Folder not found: ${shown(dir)}" }
        val items = dir.listFiles() ?: error("Cannot open ${shown(dir)}")
        val lines = items.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .take(MAX_LIST)
            .joinToString("\n") { if (it.isDirectory) "${it.name}/" else "${it.name} (${it.length()} B)" }
        val more = if (items.size > MAX_LIST) "\n...and ${items.size - MAX_LIST} more" else ""
        return "${shown(dir)} has ${items.size} items:\n$lines$more"
    }

    private fun read(file: File): String {
        require(file.isFile) { "File not found: ${shown(file)}" }
        require(file.extension.lowercase() !in BINARY_EXTENSIONS) { "That is not a text file" }
        val buffer = CharArray(MAX_READ_CHARS)
        var length = 0
        file.reader().use { reader ->
            while (length < buffer.size) {
                val n = reader.read(buffer, length, buffer.size - length)
                if (n < 0) break
                length += n
            }
        }
        val cut = if (file.length() > MAX_READ_CHARS) "\n...(only the start is shown)" else ""
        return "Content of ${shown(file)}:\n${String(buffer, 0, length)}$cut"
    }

    private fun delete(file: File, approved: Boolean): String {
        require(file.exists()) { "Not found: ${shown(file)}" }
        require(file != root) { "The whole storage cannot be deleted" }
        require(approved) { "Delete was not approved" }
        check(file.deleteRecursively()) { "Could not delete ${shown(file)} completely" }
        return "Deleted ${shown(file)}"
    }

    private fun prepareTarget(file: File) {
        require(!file.isDirectory) { "${shown(file)} is a folder" }
        val parent = file.parentFile ?: error("Invalid path")
        check(parent.isDirectory || parent.mkdirs()) { "Could not create the folder" }
    }

    private fun write(file: File, content: String, allowOverwrite: Boolean): String {
        val type = file.extension.lowercase()
        require(type == "pdf" || type == "docx" || type !in BINARY_EXTENSIONS) {
            "Cannot create a real .$type file from text"
        }
        prepareTarget(file)
        require(allowOverwrite || !file.exists()) { "File already exists; not replaced" }
        when (type) {
            "pdf" -> pdfWriter(file, content)
            "docx" -> writeDocx(file, content)
            else -> file.writeText(content)
        }
        return "Saved ${shown(file)} (${file.length()} B)"
    }

    private fun append(file: File, content: String): String {
        require(file.extension.lowercase() !in BINARY_EXTENSIONS) {
            "Cannot append to a .${file.extension} file; write the whole content instead"
        }
        prepareTarget(file)
        file.appendText(content)
        return "Added to ${shown(file)} (now ${file.length()} B)"
    }

    /** A minimal valid Word document: one paragraph per line. */
    private fun writeDocx(file: File, content: String) {
        val paragraphs = content.lines().joinToString("") { line ->
            val safe = line.filter { it == '\t' || it >= ' ' }
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            "<w:p><w:r><w:t xml:space=\"preserve\">$safe</w:t></w:r></w:p>"
        }
        val header = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val office = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
        val parts = mapOf(
            "[Content_Types].xml" to "$header<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"$office\"/></Types>",
            "_rels/.rels" to "$header<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" " +
                "Target=\"word/document.xml\"/></Relationships>",
            "word/document.xml" to "$header<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                "<w:body>$paragraphs</w:body></w:document>"
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            parts.forEach { (name, xml) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    /** "Into a folder" keeps the source name; otherwise [destination] is the new path. */
    private fun target(source: File, destination: File): File =
        if (destination.isDirectory) File(destination, source.name) else destination

    private fun transfer(
        source: File,
        destination: File,
        move: Boolean,
        allowOverwrite: Boolean
    ): String {
        require(source.exists()) { "Not found: ${shown(source)}" }
        require(source != root) { "The whole storage cannot be moved or copied" }
        val target = target(source, destination)
        require(target != source) { "Source and destination are the same" }
        require(!target.path.startsWith(source.path + File.separator)) {
            "A folder cannot be put inside itself"
        }
        require(!target.isDirectory) { "A folder with that name already exists" }
        require(!(source.isDirectory && target.exists())) { "A file with that name already exists" }
        require(allowOverwrite || !target.exists()) { "Destination exists; not replaced" }
        val parent = target.parentFile ?: error("Invalid path")
        check(parent.isDirectory || parent.mkdirs()) { "Could not create the folder" }

        if (move && source.renameTo(target)) return "Moved to ${shown(target)}"
        check(source.copyRecursively(target, overwrite = allowOverwrite)) { "Copy failed" }
        if (!move) return "Copied to ${shown(target)}"
        check(source.deleteRecursively()) { "Copied, but the original could not be removed" }
        return "Moved to ${shown(target)}"
    }
}

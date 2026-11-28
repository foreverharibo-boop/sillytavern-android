package dev.silly.flight

import java.io.File
import java.io.FileOutputStream
import java.util.Base64

/** Bounded, ordered binary transfer; no image decoding/re-encoding (PNG metadata survives). */
class DownloadTransfer(private val directory: File) {
    companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
        const val CHUNK_BYTES = 48 * 1024
        fun renamed(raw: String, original: String, type: String): String {
            if (raw.isBlank()) return original
            val leaf = raw.substringAfterLast('/').substringAfterLast('\\').trim().trim('.')
            val extension = original.substringAfterLast('.', "")
            return filename(if ('.' !in leaf && extension.isNotEmpty()) "$leaf.$extension" else leaf, type)
        }
        fun mime(raw: String) = raw.substringBefore(';').trim().lowercase()
            .takeIf { it.matches(Regex("[a-z0-9.+-]+/[a-z0-9.+-]+")) } ?: "application/octet-stream"
        fun filename(raw: String, type: String): String {
            val safe = raw.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069:*?\"<>|]"), "_").trim().trim('.').take(160)
            val ext = when (mime(type)) { "image/png" -> ".png"; "image/jpeg" -> ".jpg"; "image/webp" -> ".webp"; "image/gif" -> ".gif"; "image/avif" -> ".avif"; "image/svg+xml" -> ".svg"; "application/json" -> ".json"; else -> ".bin" }
            val name = if (safe.isEmpty()) "SillyTavern-${System.currentTimeMillis()}$ext" else if (!safe.contains('.')) safe + ext else safe
            val dot = name.lastIndexOf('.').takeIf { it > 0 && name.length - it < 20 } ?: name.length
            var stem = name.substring(0, dot)
            val suffix = name.substring(dot)
            // Filesystems limit bytes, not characters; leave room for duplicate suffixes.
            while ((stem + suffix).toByteArray(Charsets.UTF_8).size > 220 && stem.isNotEmpty()) {
                stem = stem.dropLast(Character.charCount(stem.codePointBefore(stem.length)))
            }
            return stem + suffix
        }
    }
    data class Ready(val file: File, val name: String, val mime: String)
    var id: String? = null
        private set
    private var output: FileOutputStream? = null
    private var file: File? = null
    private var total = 0L
    private var written = 0L
    private var sequence = 0
    private var name = ""
    private var type = ""
    fun begin(key: String, size: Long, requestedName: String, requestedMime: String) {
        require(id == null) { "busy" }
        require(key.matches(Regex("[a-zA-Z0-9-]{1,80}")) && size in 1..MAX_BYTES) { "size" }
        directory.mkdirs()
        val temp = File.createTempFile("download-", ".part", directory)
        try { output = FileOutputStream(temp) } catch (e: Exception) { temp.delete(); throw e }
        file = temp; id = key; total = size; written = 0; sequence = 0
        type = mime(requestedMime); name = filename(requestedName, type)
    }
    fun append(key: String, seq: Int, data: String) {
        require(key == id && seq == sequence) { "order" }
        require(data.isNotEmpty() && data.length <= CHUNK_BYTES * 4 / 3) { "chunk" }
        val bytes = Base64.getDecoder().decode(data)
        require(bytes.size <= CHUNK_BYTES && written + bytes.size <= total) { "size" }
        output!!.write(bytes); written += bytes.size; sequence++
    }
    fun finish(key: String): Ready {
        require(key == id && written == total) { "incomplete" }
        output!!.close(); output = null
        val ready = Ready(file!!, name, type)
        file = null; id = null
        return ready
    }
    fun cancel() {
        try { output?.close() } finally { output = null; file?.delete(); file = null; id = null }
    }
}

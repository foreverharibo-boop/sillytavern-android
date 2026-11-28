package dev.silly.flight

import java.io.File
import java.io.IOException

/** Reserve a new filename before writing; never replace an earlier export. */
object DownloadFiles {
    fun copyUnique(source: File, directory: File, name: String): File {
        require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name)
        check(directory.isDirectory || directory.mkdirs())
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val stem = name.substring(0, dot)
        val extension = name.substring(dot)
        for (number in 0..9999) {
            val target = File(directory, if (number == 0) name else "$stem ($number)$extension")
            if (!target.createNewFile()) continue
            try {
                source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                return target
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        }
        throw IOException("No available filename")
    }
}

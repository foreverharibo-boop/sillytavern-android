package dev.silly.flight

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap

object DownloadDestination {
    @Suppress("DEPRECATION")
    fun save(context: Context, item: DownloadTransfer.Ready) {
        val extension = item.name.substringAfterLast('.', "").lowercase()
        val type = if (extension == "jsonl") "application/x-ndjson"
            else MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: item.mime
        if (Build.VERSION.SDK_INT < 29) {
            val target = DownloadFiles.copyUnique(item.file,
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), item.name)
            try { MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(type), null) }
            catch (_: RuntimeException) { }
            return
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            requireNotNull(resolver.openOutputStream(uri, "w")).use { output ->
                item.file.inputStream().use { it.copyTo(output) }
            }
            check(resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null) > 0)
        } catch (e: Exception) {
            try { resolver.delete(uri, null, null) } catch (_: Exception) { }
            throw e
        }
    }
}

package dev.silly.flight

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.DocumentsContract
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.util.UUID

class DownloadBridge(private val app: Application, private val session: WebSession) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Handler(HandlerThread("file-save").apply { start() }.looper)
    private val directory = File(app.cacheDir, "downloads")
    private val transfer = DownloadTransfer(directory)
    private var port: WebMessagePort? = null
    private var token: String? = null
    private var load = -1
    var ready: DownloadTransfer.Ready? = null
        private set
    var pickerOpen = false
    private var writing = false
    val busy: Boolean get() = writing || pickerOpen || ready != null || timeout != null
    var imageMenu: ((String) -> Unit)? = null
    private var timeout: Runnable? = null
    init { worker.post { directory.listFiles()?.forEach { it.delete() } } }

    fun close() {
        timeout?.let(main::removeCallbacks); timeout = null
        try { port?.close() } catch (_: RuntimeException) { }
        port = null; token = null; load = -1
        worker.post { transfer.cancel() }
    }
    fun install(web: WebView, page: Int) {
        if (load == page && port != null) return
        close()
        val key = UUID.randomUUID().toString(); token = key; load = page
        val script = app.assets.open("downloads.js").bufferedReader().use { it.readText() }
        val palette = app.assets.open("popup-palette.js").bufferedReader().use { it.readText() }
        web.evaluateJavascript("$palette\n(function(nativeToken){\n$script\n})(${JSONObject.quote(key)});") {
            if (!valid(web, key, page)) return@evaluateJavascript
            try {
                val channels = web.createWebMessageChannel(); port = channels[0]
                channels[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                    override fun onMessage(source: WebMessagePort, message: WebMessage?) {
                        if (source !== port || !valid(web,key,page)) return
                        val raw = message?.data ?: return
                        if (raw.length > 70000) return
                        val event = try { JSONObject(raw) } catch (_: Exception) { return }
                        if (event.optInt("v") != 1 || event.optString("token") != key) return
                        val req = event.optString("req").take(40)
                        fun reply(error: String? = null) {
                            if (source !== port || !valid(web,key,page)) return
                            val result = JSONObject().put("req",req).put("ok",error == null)
                            if (error != null) result.put("error",error)
                            try { source.postMessage(WebMessage(result.toString())) } catch (_: RuntimeException) { }
                        }
                        val kind = event.optString("kind")
                        if (kind == "image") {
                            if (session.foreground && imageMenu != null) { imageMenu?.invoke(""); reply() }
                            else reply("앱을 연 상태에서 다시 눌러 주세요.")
                            return
                        }
                        if (kind !in setOf("begin","chunk","end","cancel")) return
                        if (kind == "begin" && (!session.foreground || ready != null || writing || pickerOpen)) {
                            reply("앞의 저장 창을 닫고 앱에서 다시 눌러 주세요."); return
                        }
                        timeout?.let(main::removeCallbacks)
                        val deadline = Runnable { timeout = null; worker.post { transfer.cancel() } }
                        timeout = deadline
                        main.postDelayed(deadline, 65000)
                        fun releaseDeadline() {
                            if (timeout === deadline) {
                                main.removeCallbacks(deadline)
                                timeout = null
                            }
                        }
                        worker.post {
                            val id = event.optString("id")
                            try {
                                when (kind) {
                                    "begin" -> transfer.begin(id,event.optLong("size",-1),event.optString("name"),event.optString("mime"))
                                    "chunk" -> transfer.append(id,event.optInt("seq",-1),event.optString("data"))
                                    "cancel" -> if (id == transfer.id) transfer.cancel()
                                    "end" -> {
                                        val completed = transfer.finish(id)
                                        main.post {
                                            if (!valid(web,key,page)) { completed.file.delete(); return@post }
                                            timeout?.let(main::removeCallbacks); timeout = null
                                            ready = completed; reply(); session.changed()
                                        }
                                        return@post
                                    }
                                }
                                main.post { if (kind == "cancel") releaseDeadline(); reply() }
                            } catch (_: Exception) {
                                if (transfer.id == id) transfer.cancel()
                                main.post { releaseDeadline(); reply("파일 저장 준비에 실패했습니다. 용량과 저장 공간을 확인해 주세요.") }
                            }
                        }
                    }
                })
                web.postWebMessage(WebMessage(key,arrayOf(channels[1])),Uri.parse(UrlRules.origin(session.target)))
            } catch (_: RuntimeException) { close(); toast("다운로드 연결에 실패했습니다. 메뉴에서 다시 연결해 주세요.") }
        }
    }
    private fun valid(web: WebView, key: String, page: Int) = token == key && load == page &&
        web === session.webView && page == session.pageLoads && UrlRules.sameOrigin(web.url,session.target)
    private fun safeUrl(url: String): Boolean {
        if (url.length > 68000) return false
        val uri = Uri.parse(url)
        return uri.scheme in setOf("http","https","blob","data") && uri.userInfo == null
    }
    fun showImageMenu(fallback: String) {
        val web = session.webView ?: return
        if (!session.foreground || !UrlRules.sameOrigin(web.url,session.target)) return
        web.evaluateJavascript("Boolean(window.__sillyFlightDownloadsV1?.imageMenu())") {
            if (it != "true" && safeUrl(fallback)) imageMenu?.invoke(fallback)
        }
    }
    fun saveSelectedImage() {
        val web = session.webView ?: return
        if (session.foreground && UrlRules.sameOrigin(web.url,session.target))
            web.evaluateJavascript("window.__sillyFlightDownloadsV1?.saveSelected()",null)
    }
    fun request(url: String, name: String = "", imageOnly: Boolean = false) {
        val web = session.webView ?: return
        if (!session.foreground || !UrlRules.sameOrigin(web.url,session.target) || !safeUrl(url)) return
        web.evaluateJavascript("Boolean(window.__sillyFlightDownloadsV1 && (window.__sillyFlightDownloadsV1.save(${JSONObject.quote(url)},${JSONObject.quote(name)},$imageOnly),true))") {
            if (it != "true") toast("저장 기능 연결을 기다린 뒤 다시 눌러 주세요.")
        }
    }
    fun complete(uri: Uri?) {
        pickerOpen = false
        val item = ready ?: return
        if (uri == null) { session.changed(); return }
        write(item, "선택한 폴더") {
            try {
                require(uri.scheme == "content")
                requireNotNull(app.contentResolver.openOutputStream(uri,"w")).use { output ->
                    item.file.inputStream().use { it.copyTo(output) }
                }
            } catch (e: Exception) {
                try { DocumentsContract.deleteDocument(app.contentResolver,uri) } catch (_: Exception) { }
                throw e
            }
        }
    }
    fun rename(name: String) {
        ready = ready?.let { it.copy(name = DownloadTransfer.renamed(name, it.name, it.mime)) }
    }
    fun discard() {
        pickerOpen = false
        val item = ready ?: return
        ready = null
        worker.post { item.file.delete() }
    }
    fun saveToDownloads() {
        val item = ready ?: return
        pickerOpen = false
        write(item, "다운로드 폴더") { DownloadDestination.save(app, item) }
    }
    private fun write(item: DownloadTransfer.Ready, location: String, action: () -> Unit) {
        if (writing) return
        ready = null
        writing = true
        worker.post {
            val success = try {
                action()
                true
            } catch (_: Exception) { false }
            if (success) item.file.delete()
            main.post {
                writing = false
                if (!success) ready = item
                toast(if (success) "저장했습니다. $location 에서 확인해 주세요." else "저장하지 못했습니다. 다시 시도하거나 다른 위치를 선택해 주세요.")
                session.changed()
            }
        }
    }
    fun preview(item: DownloadTransfer.Ready, callback: (Bitmap?) -> Unit) {
        worker.post {
            val bitmap = try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(item.file.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 640) sample *= 2
                    BitmapFactory.decodeFile(item.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            main.post { callback(bitmap) }
        }
    }
    private fun toast(message: String) { Toast.makeText(app,message,Toast.LENGTH_LONG).show() }
}

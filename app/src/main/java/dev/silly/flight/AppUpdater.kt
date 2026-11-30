package dev.silly.flight

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Native-only updater: no WebView bridge, credentials, shared storage or silent installation. */
class AppUpdater(private val app: Context) {
    enum class Phase { IDLE, CHECKING, AVAILABLE, CURRENT, DOWNLOADING, READY, STAGING, CONFIRM, INSTALLING, ERROR }
    data class State(val phase: Phase = Phase.IDLE, val message: String = "", val percent: Int = 0)
    var state = State(); private set
    var candidate: UpdatePolicy.Candidate? = null; private set
    var listener: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs = app.getSharedPreferences("app_update", Context.MODE_PRIVATE)
    private val installer = app.packageManager.packageInstaller
    private val dir = File(app.cacheDir, "app-update").apply { mkdirs() }
    private var ready: File? = null
    private var confirmation: Intent? = null
    private var installId = prefs.getInt("session", -1)
    @Volatile private var generation = 0L
    @Volatile private var connection: HttpURLConnection? = null
    private val ownInfo get() = app.packageManager.getPackageInfo(app.packageName, signerFlags())
    val currentVersion: String get() = ownInfo.versionName ?: "unknown"
    private fun code(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    init {
        // A committed installer session has its own private copy. Leftover download files are dispensable.
        dir.listFiles()?.forEach { it.delete() }
        if (installId >= 0) {
            if (code(ownInfo) >= prefs.getLong("target", Long.MAX_VALUE) || installer.getSessionInfo(installId) == null) clearInstall()
            else state = State(Phase.INSTALLING, "이전 설치가 아직 완료되지 않았습니다. 필요하면 다시 시도해 주세요.")
        }
    }
    private fun publish(next: State) { state = next; listener?.invoke() }
    fun canInstall() = app.packageManager.canRequestPackageInstalls()
    fun check() {
        if (state.phase in setOf(Phase.CHECKING, Phase.DOWNLOADING, Phase.STAGING, Phase.CONFIRM, Phase.INSTALLING)) return
        ready?.delete(); ready = null; candidate = null
        val run = ++generation
        publish(State(Phase.CHECKING, "새 버전을 확인하고 있습니다…"))
        worker.execute {
            try {
                val conn = open(UpdatePolicy.API, null)
                val text = try {
                    conn.inputStream.use { stream ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            if (generation != run) throw IOException("업데이트를 취소했습니다.")
                            val count = stream.read(buffer)
                            if (count < 0) break
                            if (out.size() + count > 2 * 1024 * 1024) throw IOException("업데이트 목록이 너무 커서 읽지 못했습니다.")
                            out.write(buffer, 0, count)
                        }
                        out.toString("UTF-8")
                    }
                } finally { conn.disconnect(); if (connection === conn) connection = null }
                val json = JSONArray(text)
                val releases = (0 until json.length()).map { index ->
                    val release = json.getJSONObject(index); val assets = release.optJSONArray("assets") ?: JSONArray()
                    UpdatePolicy.Release(release.optString("tag_name"), release.optBoolean("draft", true),
                        (0 until assets.length()).map { i ->
                            val a = assets.getJSONObject(i)
                            UpdatePolicy.Asset(a.optString("name"), a.optString("browser_download_url"), a.optLong("size"),
                                a.optString("digest"), a.optString("state") == "uploaded")
                        })
                }
                val found = UpdatePolicy.select(releases, currentVersion, app.packageName == "dev.silly.flight.next")
                main.post {
                    if (generation != run) return@post
                    candidate = found
                    publish(if (found == null) State(Phase.CURRENT, "현재 설치 가능한 최신 버전입니다.") else State(Phase.AVAILABLE))
                }
            } catch (e: Exception) { fail(run, e) }
        }
    }
    fun download() {
        if (state.phase != Phase.AVAILABLE) return
        val item = candidate ?: return
        val run = ++generation
        publish(State(Phase.DOWNLOADING, "업데이트를 받고 있습니다…"))
        worker.execute {
            val file = File(dir, "$run.apk.part")
            try {
                val conn = open(item.asset.url, item.asset.url)
                try {
                    conn.inputStream.use { input -> file.outputStream().use { output ->
                        UpdatePolicy.copyVerified(input, output, item.asset.size, item.asset.digest, { generation != run }) { percent ->
                            main.post { if (generation == run) publish(State(Phase.DOWNLOADING, "업데이트를 받고 있습니다…", percent)) }
                        }
                    } }
                } finally { conn.disconnect(); if (connection === conn) connection = null }
                validateApk(file, item)
                main.post {
                    if (generation != run) { file.delete(); return@post }
                    ready = file; publish(State(Phase.READY))
                }
            } catch (e: Exception) { file.delete(); fail(run, e) }
        }
    }
    private fun validateApk(file: File, item: UpdatePolicy.Candidate): PackageInfo {
        val info = app.packageManager.getPackageArchiveInfo(file.absolutePath, signerFlags())
            ?: throw IOException("설치 파일을 읽지 못했습니다.")
        val own = ownInfo
        if (info.packageName != app.packageName || code(info) <= code(own) || UpdatePolicy.version(info.versionName ?: "") != item.version)
            throw IOException("이 앱에 맞는 새 버전이 아닙니다.")
        if (!UpdatePolicy.sameSigners(signers(own), signers(info))) throw IOException("기존 앱과 서명이 달라서 업데이트를 중단했습니다.")
        return info
    }
    private fun signerFlags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") info.signatures
        return signatures?.map { UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }?.toSet() ?: emptySet()
    }
    fun install() {
        if (state.phase != Phase.READY || !canInstall()) return
        val file = ready ?: return; val item = candidate ?: return
        val run = ++generation
        publish(State(Phase.STAGING, "설치 화면을 준비하고 있습니다…"))
        worker.execute {
            var created = -1
            try {
                val info = validateApk(file, item)
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName); setSize(file.length())
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                    if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                }
                created = installer.createSession(params)
                installer.openSession(created).use { session ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        file.inputStream().use { it.copyTo(output) }; session.fsync(output)
                    }
                }
                file.delete()
                val id = created
                main.post {
                    if (generation != run) { abandon(id); return@post }
                    ready = null; installId = id
                    // Persist before commit: callbacks may start a fresh process after an update or a kill.
                    if (!prefs.edit().putInt("session", id).putLong("target", code(info)).commit()) {
                        abandon(id); clearInstall(); publish(State(Phase.ERROR, "설치 준비를 저장하지 못했습니다. 다시 시도해 주세요.")); return@post
                    }
                    try {
                        val callback = Intent(app, UpdateInstallReceiver::class.java).setAction("${app.packageName}.UPDATE_RESULT")
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        val pending = PendingIntent.getBroadcast(app, id, callback, flags)
                        publish(State(Phase.INSTALLING, "설치 확인창을 기다리고 있습니다…"))
                        installer.openSession(id).use { it.commit(pending.intentSender) }
                    } catch (e: Exception) { abandon(id); clearInstall(); fail(run, e) }
                }
            } catch (e: Exception) {
                if (created >= 0) abandon(created)
                file.delete(); fail(run, e)
            }
        }
    }
    fun result(intent: Intent) {
        if (intent.action != "${app.packageName}.UPDATE_RESULT" || installId < 0 || intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != installId) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val next = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (next == null) { retryInstall(); return }
                confirmation = next; publish(State(Phase.CONFIRM, "설치창에서 ‘업데이트’를 눌러 주세요."))
            }
            PackageInstaller.STATUS_SUCCESS -> { clearInstall(); publish(State(Phase.CURRENT, "업데이트가 완료되었습니다.")) }
            else -> {
                val cancelled = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) == PackageInstaller.STATUS_FAILURE_ABORTED
                abandon(installId); clearInstall()
                publish(State(Phase.ERROR, if (cancelled) "설치를 취소했습니다. 필요할 때 다시 업데이트해 주세요." else "설치하지 못했습니다. 저장 공간과 휴대폰의 설치 허용 설정을 확인해 주세요."))
            }
        }
    }
    fun takeConfirmation(): Intent? {
        val intent = confirmation ?: return null
        confirmation = null
        publish(State(Phase.INSTALLING, "시스템 설치창에서 업데이트를 확인해 주세요."))
        return intent
    }
    fun retryInstall() {
        if (state.phase == Phase.STAGING) return
        if (installId >= 0) abandon(installId)
        clearInstall(); publish(State()); check()
    }
    private fun clearInstall() { installId = -1; confirmation = null; prefs.edit().remove("session").remove("target").apply() }
    private fun abandon(id: Int) { try { installer.abandonSession(id) } catch (_: Exception) {} }
    fun cancel() {
        if (state.phase in setOf(Phase.STAGING, Phase.CONFIRM, Phase.INSTALLING)) return
        generation++; connection?.disconnect(); connection = null
        ready?.delete(); ready = null; candidate = null; publish(State())
    }
    private fun fail(run: Long, e: Exception) {
        main.post {
            if (generation == run) {
                ready?.delete(); ready = null
                val message = if (e is IOException && e.message?.any { it in '\uAC00'..'\uD7A3' } == true) e.message!! else "업데이트를 확인하거나 받지 못했습니다. 인터넷 연결을 확인하고 다시 시도해 주세요."
                publish(State(Phase.ERROR, message))
            }
        }
    }
    private fun open(start: String, downloadOrigin: String?): HttpURLConnection {
        var url = start
        repeat(6) {
            if (downloadOrigin == null) {
                if (url != UpdatePolicy.API) throw IOException("업데이트 주소를 확인하지 못했습니다.")
            } else if (!UpdatePolicy.allowedDownload(url, downloadOrigin)) throw IOException("허용되지 않은 업데이트 주소입니다.")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 20_000; readTimeout = 30_000; useCaches = false
                setRequestProperty("User-Agent", "SillyTavern-Android-Updater")
                setRequestProperty("Accept", if (downloadOrigin == null) "application/vnd.github+json" else "application/octet-stream")
            }
            connection = conn
            val code = try { conn.responseCode } catch (e: Exception) { conn.disconnect(); throw e }
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location"); conn.disconnect()
                if (location == null) throw IOException("업데이트 주소를 찾지 못했습니다.")
                url = URI(url).resolve(location).toString()
            } else if (code == 200) return conn
            else {
                conn.disconnect()
                throw IOException(if (code == 403 || code == 429) "업데이트 확인 요청이 잠시 제한되었습니다. 조금 뒤에 다시 확인해 주세요." else "업데이트 서버에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.")
            }
        }
        throw IOException("업데이트 주소 이동이 너무 많습니다.")
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as FlightApp).updater.result(intent)
    }
}

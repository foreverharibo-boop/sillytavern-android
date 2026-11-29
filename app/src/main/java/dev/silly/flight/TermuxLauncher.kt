package dev.silly.flight

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/** One foreground-initiated attempt. Never launches commands from a web page or service. */
class TermuxLauncher(private val app: FlightApp, private val session: WebSession) {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var checking = false
    private var startedAt = 0L
    private var attemptUrl: String? = null
    val enabled get() = session.prefs.getBoolean("termux_auto_start", false)
    val directory get() = session.prefs.getString("termux_directory", TermuxLaunchPolicy.DEFAULT_DIRECTORY)!!

    fun save(enabled: Boolean, folder: String) {
        val path = TermuxLaunchPolicy.directory(folder)
        session.prefs.edit().putBoolean("termux_auto_start", enabled).putString("termux_directory", path).apply()
        if (!enabled) attemptUrl = null
    }
    fun installed(): Boolean = try { app.packageManager.getPackageInfo("com.termux", 0); true }
        catch (_: PackageManager.NameNotFoundException) { false }
    fun permitted() = app.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun onOpen(activity: Activity) {
        if (!enabled || checking || attemptUrl != null || !session.foreground || activity.isFinishing || activity.isDestroyed) return
        if (!session.prefs.getBoolean("configured", false)) return
        val url = session.target
        val endpoint = TermuxLaunchPolicy.endpoint(url) ?: return
        checking = true
        worker.execute {
            val running = listening(endpoint)
            handler.post {
                checking = false
                if (!enabled || session.target != url || !session.foreground || activity.isFinishing || activity.isDestroyed) return@post
                if (running) { session.reconnectAfterServerReady(activity, url); return@post }
                if (!installed()) { status("Termux가 없어. 설치한 뒤 자동 실행을 설정해 줘."); return@post }
                if (!permitted()) { status("Termux 실행 권한이 필요해. 설정 → Termux 자동 실행에서 허용해 줘."); return@post }
                val now = SystemClock.elapsedRealtime()
                val last = session.prefs.getLong("termux_last_attempt", -60_000L)
                if (now >= last && now - last < 60_000L) {
                    status("실리 실행을 이미 요청했어. 잠시 기다리거나 Termux를 확인해 줘."); return@post
                }
                try {
                    val command = Intent("com.termux.RUN_COMMAND")
                        .setComponent(ComponentName("com.termux", "com.termux.app.RunCommandService"))
                        .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                        .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", TermuxLaunchPolicy.arguments(directory))
                        .putExtra("com.termux.RUN_COMMAND_WORKDIR", TermuxLaunchPolicy.directory(directory))
                        .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                        .putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "SillyTavern 시작")
                    if (activity.startService(command) == null) { status("Termux 실행 서비스를 찾지 못했어."); return@post }
                    session.prefs.edit().putLong("termux_last_attempt", now).apply()
                    attemptUrl = url; startedAt = now
                    status("Termux에 실리 실행을 요청했어. 서버 준비를 기다리는 중…")
                    poll(endpoint, url)
                } catch (_: RuntimeException) {
                    status("Termux 실행 실패. 실행 권한·외부 앱 허용을 확인하고 Termux를 직접 열어 줘.")
                }
            }
        }
    }
    private fun poll(endpoint: TermuxLaunchPolicy.Endpoint, url: String) {
        handler.postDelayed({
            if (attemptUrl != url || !enabled || session.target != url) { attemptUrl = null; return@postDelayed }
            worker.execute {
                val ready = listening(endpoint)
                handler.post {
                    if (attemptUrl != url || !enabled || session.target != url) { attemptUrl = null; return@post }
                    if (ready) {
                        attemptUrl = null
                        // Reconnect only a failed page when the user is in the app.
                        // A live chat/generation is never reloaded here.
                        status("실리 서버가 준비됐어.")
                        session.serverBecameReady(url)
                    } else if (SystemClock.elapsedRealtime() - startedAt >= 45_000L) {
                        attemptUrl = null
                        status("실리 시작을 확인하지 못했어. Termux의 실행 결과와 설치 폴더·포트를 확인해 줘.")
                    } else poll(endpoint, url)
                }
            }
        }, 1000)
    }
    private fun listening(endpoint: TermuxLaunchPolicy.Endpoint): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(endpoint.host, endpoint.port), 700) }; true
    } catch (_: Exception) { false }
    private fun status(text: String) { session.status = text; session.log(text); session.changed() }
    companion object { const val PERMISSION = "com.termux.permission.RUN_COMMAND" }
}

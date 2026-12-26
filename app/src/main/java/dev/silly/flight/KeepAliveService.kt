package dev.silly.flight

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*

class KeepAliveService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val session get() = (application as FlightApp).session
    private val testAlert = Runnable { showTestNotification() }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_KEEP, "백그라운드 유지", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(CHANNEL_TEST, "테스트 알림", NotificationManager.IMPORTANCE_DEFAULT))
    }
    // The user explicitly requested an untimed session. The visible notification
    // provides a stop action; onDestroy releases the lock on every stop path.
    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { session.keepAliveChoice.choose(false); stopSelf(); return START_NOT_STICKY }
            ACTION_TEST -> {
                if (session.active) { handler.removeCallbacks(testAlert); handler.postDelayed(testAlert, 10_000) }
                else stopSelf()
                return START_NOT_STICKY
            }
        }
        // The request is made while the Activity is visible, but it may be delivered
        // just after the user switches apps. The saved choice remains authoritative.
        if (!session.keepAliveChoice.enabled || session.webView == null || session.rendererGone) {
            session.keepAliveChoice.startFinished()
            stopSelf(); return START_NOT_STICKY
        }
        if (session.active) { session.keepAliveChoice.startFinished(); return START_NOT_STICKY }
        try {
            val notification = Notification.Builder(this, CHANNEL_KEEP)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("SillyTavern · 유지 모드")
                .setContentText("백그라운드 실행 중 · 누르면 실리로 이동합니다.")
                .setContentIntent(openApp())
                .setOngoing(true).setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(Notification.Action.Builder(null, "유지 중지", PendingIntent.getService(
                    this, 2, Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
                .build()
            if (Build.VERSION.SDK_INT >= 34) startForeground(KEEP_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(KEEP_ID, notification)
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SillyFlight:ActiveSession").apply {
                setReferenceCounted(false)
                acquire()
            }
            session.active = true
            session.keepAliveChoice.startFinished()
            (session.webView as? SessionWebView)?.keepSessionRunning(true)
            session.startProbeWindow()
            session.log("유지 모드 시작 · 켜짐 설정 저장 · 시간 제한 없음")
            session.changed()
        } catch (_: RuntimeException) {
            session.keepAliveChoice.startFinished()
            session.status = "유지 모드를 시작하지 못했습니다. 앱을 연 상태에서 다시 시도해 주세요."
            session.log("유지 서비스 시작 실패")
            session.changed()
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun openApp(): PendingIntent = PendingIntent.getActivity(this, 1,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun showTestNotification() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            session.log("테스트 알림 권한 없음"); return
        }
        getSystemService(NotificationManager::class.java).notify(TEST_ID,
            Notification.Builder(this, CHANNEL_TEST)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("SillyTavern · 알림 테스트")
                .setContentText("알림을 누르면 열려 있는 실리 화면으로 돌아갑니다.")
                .setContentIntent(openApp()).setAutoCancel(true).build())
        session.log("앱 테스트 알림 표시 · 번역 완료 알림 아님")
    }
    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping away the Activity is not the user's explicit background-off action.
        session.log("최근 앱에서 화면 닫힘 · 유지 설정 보존")
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        session.active = false
        session.keepAliveChoice.startFinished()
        (session.webView as? SessionWebView)?.keepSessionRunning(false)
        if (!session.foreground) (session.webView as? SessionWebView)?.pauseSession()
        session.log("유지 서비스 중지 · 켜짐 설정=${session.keepAliveChoice.enabled}")
        session.changed()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    companion object {
        const val ACTION_STOP = "dev.silly.flight.STOP"
        const val ACTION_TEST = "dev.silly.flight.TEST"
        private const val CHANNEL_KEEP = "keep_v1"
        private const val CHANNEL_TEST = "test_v1"
        private const val KEEP_ID = 10
        private const val TEST_ID = 11
    }
}

package dev.silly.flight

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class ReplyNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val messages = NotificationMessages(context.getSharedPreferences("flight", Context.MODE_PRIVATE))
    init {
        manager.createNotificationChannel(NotificationChannel(REPLY_CHANNEL, "답장 도착", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(TRANSLATION_CHANNEL, "베르바 번역 완료", NotificationManager.IMPORTANCE_HIGH))
    }
    fun permissionGranted(): Boolean = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun show(kind: String, senderName: String): Boolean {
        if (!permissionGranted() || !manager.areNotificationsEnabled()) return false
        val translated = kind == "translation"
        val channel = if (translated) TRANSLATION_CHANNEL else REPLY_CHANNEL
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 100, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = senderName.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").trim().take(80).ifBlank { "SillyTavern" }
        val body = messages.body(kind)
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        return try { manager.notify(if (translated) 102 else 101, notification); true }
        catch (_: SecurityException) { false }
    }
    companion object {
        private const val REPLY_CHANNEL = "reply_v1"
        private const val TRANSLATION_CHANNEL = "translation_v1"
    }
}

package dev.silly.flight

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

class ReplyNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val messages = NotificationMessages(context.getSharedPreferences("flight", Context.MODE_PRIVATE))
    init {
        manager.createNotificationChannel(NotificationChannel(REPLY_CHANNEL, "답장 도착", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(TRANSLATION_CHANNEL, "베르바 번역 완료", NotificationManager.IMPORTANCE_HIGH))
    }
    fun permissionGranted(): Boolean = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun refreshOptions() {
        // Remove previously posted content immediately when privacy/filter choices change.
        manager.cancel(101)
        manager.cancel(102)
    }
    fun show(kind: String, senderName: String, avatar: String = ""): Boolean {
        if (!messages.permits(kind)) return false
        if (!permissionGranted() || !manager.areNotificationsEnabled()) return false
        val translated = kind == "translation"
        val channel = if (translated) TRANSLATION_CHANNEL else REPLY_CHANNEL
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 100, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = senderName.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").trim().take(80).ifBlank { "SillyTavern" }
        val body = messages.body(kind)
        val hidden = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("SillyTavern")
            .setContentText("새 알림이 있어")
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(if (messages.hideOnLockScreen) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
            .apply {
                if (messages.hideOnLockScreen) setPublicVersion(hidden)
                decodeAvatar(avatar)?.let { setLargeIcon(it) }
            }
            .build()
        return try { manager.notify(if (translated) 102 else 101, notification); true }
        catch (_: SecurityException) { false }
    }
    private fun decodeAvatar(data: String): Bitmap? {
        // Only accept a small raster thumbnail produced in the authenticated page.
        // No native network requests, cross-origin credentials, or full-size card images.
        if (!data.startsWith("data:image/png;base64,") || data.length > 100_000) return null
        return try {
            val bytes = Base64.decode(data.substringAfter(','), Base64.NO_WRAP)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..128 || bounds.outHeight !in 1..128) null
            else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: IllegalArgumentException) { null }
    }
    companion object {
        private const val REPLY_CHANNEL = "reply_v1"
        private const val TRANSLATION_CHANNEL = "translation_v1"
    }
}

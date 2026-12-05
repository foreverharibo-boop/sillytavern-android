package dev.silly.flight

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Build
import android.os.PersistableBundle
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.util.Base64
import java.security.MessageDigest

class ReplyNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val messages = NotificationMessages(context.getSharedPreferences("flight", Context.MODE_PRIVATE))
    init {
        manager.createNotificationChannel(NotificationChannel(REPLY_CHANNEL, "답장 도착", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(TRANSLATION_CHANNEL, "베르바·긴르바 번역 완료", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(SWIPE_CHANNEL, "스와이프 답장 도착", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(SIMULATION_CHANNEL, "시뮬레이션 답장 도착", NotificationManager.IMPORTANCE_HIGH))
    }
    fun permissionGranted(): Boolean = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun refreshOptions() {
        // Remove previously posted content immediately when privacy/filter choices change.
        manager.cancel(101)
        manager.cancel(102)
        manager.cancel(103)
        manager.cancel(104)
    }
    fun show(kind: String, senderName: String, avatar: String = ""): Boolean {
        if (!messages.permits(kind)) return false
        if (!permissionGranted() || !manager.areNotificationsEnabled()) return false
        val (channel, notificationId) = when (kind) {
            "translation" -> TRANSLATION_CHANNEL to 102
            "swipe" -> SWIPE_CHANNEL to 103
            "simulation" -> SIMULATION_CHANNEL to 104
            else -> REPLY_CHANNEL to 101
        }
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 100, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = senderName.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").trim().take(80).ifBlank { "SillyTavern" }
        val body = messages.body(kind)
        val hidden = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("SillyTavern")
            .setContentText("새 알림이 있습니다.")
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        val portrait = decodeAvatar(avatar)
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(if (messages.hideOnLockScreen) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
            .apply {
                if (messages.hideOnLockScreen) setPublicVersion(hidden)
            }
        if (Build.VERSION.SDK_INT >= 28) {
            val server = context.getSharedPreferences("flight", Context.MODE_PRIVATE).getString("server", "").orEmpty()
            val senderKey = "flight_sender_" + digest(server + "\u0000" + title)
            val icon = portrait?.let { Icon.createWithBitmap(it) }
                ?: Icon.createWithResource(context, R.mipmap.ic_launcher)
            val sender = Person.Builder().setName(title).setKey(senderKey).setIcon(icon).setBot(true).build()
            val self = Person.Builder().setName("나").setKey("flight_self").build()
            builder.setStyle(Notification.MessagingStyle(self)
                .setGroupConversation(false)
                .addMessage(Notification.MessagingStyle.Message(body, System.currentTimeMillis(), sender)))
            // The sender owns the avatar; setLargeIcon would put a second image on the right.
            if (Build.VERSION.SDK_INT >= 30) {
                // Refresh cached square shortcut artwork after upgrading to circular portraits.
                publishConversation(senderKey, sender, self, icon, digest("circle-v1\u0000" + avatar), intent)?.let { builder.setShortcutId(it) }
            }
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(body))
            portrait?.let { builder.setLargeIcon(it) }
        }
        val notification = builder.build()
        return try { manager.notify(notificationId, notification); true }
        catch (_: SecurityException) { false }
    }

    @android.annotation.TargetApi(30)
    private fun publishConversation(id: String, sender: Person, self: Person, icon: Icon, fingerprint: String, intent: Intent): String? {
        // A published long-lived shortcut enables the system's conversation avatar layout.
        // Reuse unchanged shortcuts to avoid spending Android's update quota on every reply.
        return try {
            val shortcuts = context.getSystemService(ShortcutManager::class.java) ?: return null
            val existing = shortcuts.getShortcuts(ShortcutManager.FLAG_MATCH_DYNAMIC or ShortcutManager.FLAG_MATCH_CACHED)
                .firstOrNull { it.id == id }
            if (existing?.extras?.getString("avatar_fingerprint") == fingerprint) return id
            if (shortcuts.isRateLimitingActive) return null
            val shortcut = ShortcutInfo.Builder(context, id)
                .setShortLabel(sender.name!!)
                .setIcon(icon)
                // This conversation has a human user and an AI character. Keep both identities
                // rather than marking the AI as human or publishing a bot-only conversation.
                .setPersons(arrayOf(sender, self))
                .setLongLived(true)
                .setIntent(Intent(intent).setAction(Intent.ACTION_VIEW))
                .setExtras(PersistableBundle().apply { putString("avatar_fingerprint", fingerprint) })
                .build()
            shortcuts.pushDynamicShortcut(shortcut)
            id
        } catch (_: RuntimeException) {
            // A locked device, quota or launcher failure must never drop the actual alert.
            null
        }
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun decodeAvatar(data: String): Bitmap? {
        // Only accept a small raster thumbnail produced in the authenticated page.
        // No native network requests, cross-origin credentials, or full-size card images.
        if (!data.startsWith("data:image/png;base64,") || data.length > 100_000) return null
        return try {
            val bytes = Base64.decode(data.substringAfter(','), Base64.NO_WRAP)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..128 || bounds.outHeight !in 1..128) null
            else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { source ->
                circularAvatar(source).also { source.recycle() }
            }
        } catch (_: IllegalArgumentException) { null }
    }

    private fun circularAvatar(source: Bitmap): Bitmap {
        // Bake a transparent, antialiased circle into the bitmap: OEM notification
        // layouts do not necessarily mask ordinary Person or shortcut icons for us.
        val size = minOf(source.width, source.height)
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setTranslate((size - source.width) / 2f, (size - source.height) / 2f)
        })
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
        val radius = size / 2f
        Canvas(result).drawCircle(radius, radius, radius, paint)
        return result
    }
    companion object {
        private const val REPLY_CHANNEL = "reply_v1"
        private const val SWIPE_CHANNEL = "swipe_v1"
        private const val SIMULATION_CHANNEL = "simulation_v1"
        private const val TRANSLATION_CHANNEL = "translation_v1"
    }
}

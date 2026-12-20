package app.screenlink.android.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.screenlink.android.MainActivity
import app.screenlink.android.R

internal class SocialAlerts(private val context: Context) {
    private val manager: NotificationManager? = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("screenlink_social_alerts", Context.MODE_PRIVATE)
    val optedIn get() = prefs.getBoolean("enabled", false)
    fun setOptIn(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        if (value) ensureChannels() else clearAll()
    }
    private fun permitted() =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) && manager?.areNotificationsEnabled() == true

    fun ensureChannels() {
        val manager = manager ?: return
        for ((id, label, sound) in listOf(
            Triple(MESSAGES, "Mensagens diretas", "sl_message"), Triple(INVITES, "Convites de chamada", "sl_invite")
        )) {
            if (manager.getNotificationChannel(id) != null) continue
            val channel = NotificationChannel(id, label,
                if (id == INVITES) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)
            channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            channel.setSound(Uri.parse("android.resource://" + context.packageName + "/raw/" + sound),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            manager.createNotificationChannel(channel)
        }
    }

    fun mayPlayInsideApp(call: Boolean): Boolean {
        val manager = manager ?: return false
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL ||
            manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return false
        if (!optedIn) return true // Existing foreground interface sounds, not OS notifications.
        if (!permitted()) return false
        val channel = manager.getNotificationChannel(if (call) INVITES else MESSAGES) ?: return true
        return channel.importance >= NotificationManager.IMPORTANCE_DEFAULT && channel.sound != null
    }
    fun postMessage(conversation: String, sound: Boolean) = post(MESSAGES, "sl:dm:" + conversation, sound, 0)
    fun postInvite(inviteId: String, lifetimeMs: Long, sound: Boolean) {
        if (lifetimeMs > 0) post(INVITES, "sl:invite:" + inviteId, sound, lifetimeMs)
    }
    fun clearMessage(conversation: String) = manager?.cancel("sl:dm:" + conversation, ALERT_ID)
    fun clearInvite(inviteId: String) = manager?.cancel("sl:invite:" + inviteId, ALERT_ID)
    private var lastPending: Set<String>? = null
    fun retainInvites(ids: Set<String>) {
        if (!optedIn || lastPending == ids) return
        lastPending = ids
        clearMatching { tag -> tag.startsWith("sl:invite:") && tag.removePrefix("sl:invite:") !in ids }
    }
    fun clearAll() = clearMatching { it.startsWith("sl:") }
    private fun clearMatching(matches: (String) -> Boolean) {
        val manager = manager ?: return
        for (row in manager.activeNotifications) {
            val tag = row.tag ?: continue
            if (row.id == ALERT_ID && matches(tag)) manager.cancel(tag, ALERT_ID)
        }
    }
    private fun post(channelId: String, tag: String, sound: Boolean, lifetimeMs: Long) {
        val manager = manager ?: return
        if (!optedIn || !permitted()) return
        ensureChannels()
        if (manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) return
        // An alert can outlive the session: resume ScreenLink, never pass room tokens,
        // select another account, accept a call, or mark a conversation as read.
        val pending = PendingIntent.getActivity(context, 770,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val invite = channelId == INVITES
        val b = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_social_alert)
            .setContentTitle(if (invite) "Convite de chamada" else "Nova mensagem")
            .setContentText(if (invite) "Abra o ScreenLink para ver o convite." else "Abra o ScreenLink para ler.")
            .setCategory(if (invite) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true)
            .setContentIntent(pending).setOnlyAlertOnce(true)
        if (!sound) b.setSilent(true)
        if (lifetimeMs > 0) b.setTimeoutAfter(lifetimeMs)
        // Permission can be revoked between the check and notify. Never crash the receiver.
        try { manager.notify(tag, ALERT_ID, b.build()) } catch (_: SecurityException) { }
    }
    companion object {
        const val MESSAGES = "sl_social_dm_v1"
        const val INVITES = "sl_social_invite_v1"
        private const val ALERT_ID = 770
    }
}

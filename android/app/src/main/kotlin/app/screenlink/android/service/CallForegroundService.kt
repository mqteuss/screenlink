package app.screenlink.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.screenlink.android.MainActivity
import app.screenlink.android.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class CallForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var foregroundActive = false
    private var sharingActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_PROJECTION -> {
                val attemptId = intent.getLongExtra(EXTRA_PROJECTION_REQUEST, 0L)
                if (!projectionStartup.accepts(attemptId)) {
                    // A stopped or superseded request must not start a fresh projection.
                    if (!foregroundActive) stopSelf(startId)
                    return START_NOT_STICKY
                }
                val roomCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty()
                val types = resolveServiceTypes(includeProjection = true)
                val projectionOnly = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else 0
                val started = tryPromote(roomCode, sharing = true, types = types) ||
                    (types != projectionOnly && tryPromote(roomCode, sharing = true, types = projectionOnly))
                projectionStartup.complete(attemptId, started)
                // Keep an already-active mic service when an upgrade is denied.
                if (!started && !foregroundActive) stopForegroundAndRelease(startId)
            }
            ACTION_UPDATE_CALL -> {
                val roomCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty()
                val types = resolveServiceTypes(includeProjection = false)
                val canPromote = types != 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                val started = canPromote && tryPromote(roomCode, sharing = false, types = types)
                // Never leave an old screen-sharing notification/foreground type in place.
                if (!started && (sharingActive || !foregroundActive || !canPromote)) {
                    stopForegroundAndRelease(startId)
                }
            }
            ACTION_NOTIFICATION_STOP_SHARE -> {
                _stopShareRequests.tryEmit(Unit)
            }
            ACTION_STOP_ALL -> {
                stopForegroundAndRelease(startId)
            }
            else -> {
                if (!foregroundActive) stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun tryPromote(roomCode: String, sharing: Boolean, types: Int): Boolean {
        return try {
            ensureChannel()
            val notification = buildNotification(roomCode, sharing)
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
            foregroundActive = true
            sharingActive = sharing
            runCatching { acquireWakeLock() }.onFailure { Log.w(TAG, "Call wake lock unavailable", it) }
            true
        } catch (err: RuntimeException) {
            Log.w(TAG, "Foreground promotion denied (types=$types)", err)
            false
        }
    }

    private fun stopForegroundAndRelease(startId: Int) {
        sharingActive = false
        foregroundActive = false
        releaseWakeLock()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    private fun resolveServiceTypes(includeProjection: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var mask = 0
        if (includeProjection) {
            mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return mask
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Chamada e compartilhamento",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mantém a chamada e o compartilhamento de tela ativos em segundo plano."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(roomCode: String, sharing: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (sharing) "Captura de tela do ScreenLink" else "Chamada ativa no ScreenLink"
        val subtitle = buildString {
            if (roomCode.isNotBlank()) append("Sala $roomCode · ")
            append(if (sharing) "Toque para voltar ao app" else "Áudio ativo em segundo plano")
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)

        if (sharing) {
            val stopIntent = Intent(this, CallForegroundService::class.java).apply {
                action = ACTION_NOTIFICATION_STOP_SHARE
            }
            val stopPending = PendingIntent.getService(
                this,
                101,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Parar compartilhamento", stopPending)
        }

        return builder.build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenLink::CallWakeLock").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "CallForegroundService"
        private const val CHANNEL_ID = "screenlink_call_channel"
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_ROOM_CODE = "room_code"
        private const val EXTRA_PROJECTION_REQUEST = "projection_request"

        private const val ACTION_START_PROJECTION = "app.screenlink.android.START_PROJECTION"
        private const val ACTION_UPDATE_CALL = "app.screenlink.android.UPDATE_CALL"
        private const val ACTION_NOTIFICATION_STOP_SHARE = "app.screenlink.android.NOTIFICATION_STOP_SHARE"
        private const val ACTION_STOP_ALL = "app.screenlink.android.STOP_ALL"

        private val projectionStartup = ProjectionStartupGate()

        private val _stopShareRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val stopShareRequests: SharedFlow<Unit> = _stopShareRequests.asSharedFlow()

        internal fun startForMediaProjection(context: Context, roomCode: String): ProjectionStartupGate.Attempt {
            val attempt = projectionStartup.begin()
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START_PROJECTION
                putExtra(EXTRA_ROOM_CODE, roomCode)
                putExtra(EXTRA_PROJECTION_REQUEST, attempt.id)
            }
            if (!requestForeground(context, intent)) projectionStartup.complete(attempt.id, false)
            return attempt
        }

        internal fun isCurrentProjectionAttempt(attempt: ProjectionStartupGate.Attempt): Boolean =
            projectionStartup.isCurrent(attempt)

        fun updateForCallOnly(context: Context, roomCode: String) {
            projectionStartup.invalidate()
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !hasMic) {
                stop(context)
                return
            }
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_UPDATE_CALL
                putExtra(EXTRA_ROOM_CODE, roomCode)
            }
            if (!requestForeground(context, intent)) stop(context)
        }

        private fun requestForeground(context: Context, intent: Intent): Boolean {
            return try {
                context.startForegroundService(intent) != null
            } catch (err: RuntimeException) {
                Log.w(TAG, "Foreground service start refused", err)
                false
            }
        }

        fun stop(context: Context) {
            projectionStartup.invalidate()
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_STOP_ALL
            }
            runCatching { context.stopService(intent) }
        }
    }
}

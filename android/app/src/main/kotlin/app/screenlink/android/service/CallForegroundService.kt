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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.screenlink.android.MainActivity
import app.screenlink.android.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

class CallForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var sharingActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_PROJECTION -> {
                sharingActive = true
                val roomCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty()
                acquireWakeLock()
                val notification = buildNotification(roomCode = roomCode, sharing = true)
                val types = resolveServiceTypes(includeProjection = true)
                val started = runCatching {
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
                }.isSuccess || runCatching {
                    val projectionOnly = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    } else 0
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, projectionOnly)
                }.isSuccess
                _mediaProjectionReady.value = started
                if (!started) stopForegroundAndRelease()
            }
            ACTION_UPDATE_CALL -> {
                sharingActive = false
                _mediaProjectionReady.value = false
                val roomCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty()
                val types = resolveServiceTypes(includeProjection = false)
                if (types != 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    acquireWakeLock()
                    val notification = buildNotification(roomCode = roomCode, sharing = false)
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
                } else {
                    stopForegroundAndRelease()
                }
            }
            ACTION_NOTIFICATION_STOP_SHARE -> {
                _stopShareRequests.tryEmit(Unit)
            }
            ACTION_STOP_ALL -> {
                stopForegroundAndRelease()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        _mediaProjectionReady.value = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun stopForegroundAndRelease() {
        sharingActive = false
        _mediaProjectionReady.value = false
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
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

        val title = if (sharing) "Compartilhando tela no ScreenLink" else "Chamada ativa no ScreenLink"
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
        private const val CHANNEL_ID = "screenlink_call_channel"
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_ROOM_CODE = "room_code"

        private const val ACTION_START_PROJECTION = "app.screenlink.android.START_PROJECTION"
        private const val ACTION_UPDATE_CALL = "app.screenlink.android.UPDATE_CALL"
        private const val ACTION_NOTIFICATION_STOP_SHARE = "app.screenlink.android.NOTIFICATION_STOP_SHARE"
        private const val ACTION_STOP_ALL = "app.screenlink.android.STOP_ALL"

        private val _mediaProjectionReady = MutableStateFlow(false)
        val mediaProjectionReady: StateFlow<Boolean> = _mediaProjectionReady.asStateFlow()

        private val _stopShareRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val stopShareRequests: SharedFlow<Unit> = _stopShareRequests.asSharedFlow()

        fun startForMediaProjection(context: Context, roomCode: String) {
            _mediaProjectionReady.value = false
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START_PROJECTION
                putExtra(EXTRA_ROOM_CODE, roomCode)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun updateForCallOnly(context: Context, roomCode: String) {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !hasMic) {
                stop(context)
                return
            }
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_UPDATE_CALL
                putExtra(EXTRA_ROOM_CODE, roomCode)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            _mediaProjectionReady.value = false
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_STOP_ALL
            }
            runCatching { context.stopService(intent) }
        }
    }
}

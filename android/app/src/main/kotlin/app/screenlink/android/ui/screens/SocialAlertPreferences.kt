package app.screenlink.android.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.screenlink.android.alerts.SocialAlerts
import app.screenlink.android.ui.theme.ScreenLinkColors

@Composable
internal fun SocialAlertPreferences() {
    val context = LocalContext.current
    val alerts = remember(context) { SocialAlerts(context.applicationContext) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var optedIn by remember { mutableStateOf(alerts.optedIn) }
    var canNotify by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        canNotify = NotificationManagerCompat.from(context).areNotificationsEnabled()
        denied = !allowed
        if (allowed) { alerts.setOptIn(true); optedIn = true }
    }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) canNotify = NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Column {
        Text("Mensagens e convites de chamada", style = MaterialTheme.typography.labelLarge,
            color = ScreenLinkColors.TextPrimary)
        Text(when {
            optedIn && !canNotify || denied -> "As notificações estão bloqueadas no Android."
            optedIn -> "Ativadas neste aparelho."
            else -> "Desativadas neste aparelho."
        }, style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextSecondary)
        Text("Receba avisos enquanto o ScreenLink estiver conectado em segundo plano. Com o app encerrado, eles não chegam.",
            style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
        Row {
            TextButton(onClick = {
                when {
                    optedIn -> { alerts.setOptIn(false); optedIn = false; denied = false }
                    Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> { alerts.setOptIn(true); optedIn = true; denied = false }
                }
            }) { Text(if (optedIn) "Desativar" else "Ativar") }
            if (optedIn || denied) TextButton(onClick = {
                alerts.ensureChannels()
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                try { context.startActivity(intent) } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(context, "Abra as notificações do ScreenLink nos ajustes do Android.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }) { Text("Ajustes do Android") }
        }
    }
}

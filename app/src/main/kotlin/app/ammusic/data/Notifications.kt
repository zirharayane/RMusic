package app.ammusic.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.ammusic.youtube.tr

object AppNotifications {
    const val CHANNEL_DOWNLOADS = "downloads"
    const val CHANNEL_UPDATES = "app_updates"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (manager.getNotificationChannel(CHANNEL_DOWNLOADS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DOWNLOADS,
                    tr("Téléchargements", "Downloads"),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = tr("Progression et statut des téléchargements hors ligne", "Offline download progress and completion status")
                    setShowBadge(false)
                },
            )
        }

        if (manager.getNotificationChannel(CHANNEL_UPDATES) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_UPDATES,
                    tr("Mises à jour", "App Updates"),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = tr("Notifications des nouvelles versions de RMusic", "Notifications for new RMusic releases")
                    enableLights(true)
                    enableVibration(true)
                },
            )
        }
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

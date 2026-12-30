package app.ammusic.data.downloads

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.ammusic.MainActivity
import app.ammusic.R
import app.ammusic.data.AppNotifications
import app.ammusic.youtube.tr
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "AmDownloads"
private const val NotificationId = 7
private const val DoneNotificationId = 8
private const val ActionCancel = "app.ammusic.action.CANCEL_DOWNLOADS"

@AndroidEntryPoint
class DownloadService : Service() {
    @Inject lateinit var downloads: DownloadRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var lastPercent = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppNotifications.ensureChannels(this)
        val manager = getSystemService(NotificationManager::class.java)

        if (intent?.action == ActionCancel) {
            job?.cancel()
            job = null
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        ServiceCompat.startForeground(
            this,
            NotificationId,
            progressNotification(tr("Préparation…", "Preparing…"), null, 0f),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )

        if (job?.isActive != true) {
            lastPercent = -1
            job = scope.launch {
                var finishedCount = 0
                var failed = false
                try {
                    downloads.runQueue { progress ->
                        finishedCount = progress.done + 1
                        val percent = (progress.fraction * 100).toInt()
                        if (percent != lastPercent || progress.fraction == 0f) {
                            lastPercent = percent
                            if (AppNotifications.canPost(this@DownloadService)) {
                                val count = tr("${progress.done + 1} sur ${progress.total}", "${progress.done + 1} of ${progress.total}")
                                manager?.notify(NotificationId, progressNotification(progress.title, count, progress.fraction))
                            }
                        }
                    }
                } catch (_: CancellationException) {
                    return@launch
                } catch (e: Exception) {
                    failed = true
                    Log.e(TAG, "Download queue failed: ${e.message}", e)
                } finally {
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    if (AppNotifications.canPost(this@DownloadService) && (failed || finishedCount > 0)) {
                        manager?.notify(DoneNotificationId, completionNotification(finishedCount, failed))
                    }
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, DownloadService::class.java).setAction(ActionCancel),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(title: String, detail: String?, fraction: Float): Notification {
        return NotificationCompat.Builder(this, AppNotifications.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(detail ?: tr("Téléchargement", "Downloading"))
            .setProgress(100, (fraction * 100).toInt(), detail == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .addAction(0, tr("Annuler", "Cancel"), cancelIntent())
            .build()
    }

    private fun completionNotification(count: Int, failed: Boolean): Notification {
        val title = if (failed) {
            tr("Téléchargement interrompu", "Download interrupted")
        } else {
            tr("Téléchargements terminés", "Downloads complete")
        }
        val text = if (failed) {
            tr("Réessayez depuis votre bibliothèque.", "Retry from your library.")
        } else {
            tr("$count titre(s) prêt(s) hors ligne", "$count track(s) ready offline")
        }
        return NotificationCompat.Builder(this, AppNotifications.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
    }
}

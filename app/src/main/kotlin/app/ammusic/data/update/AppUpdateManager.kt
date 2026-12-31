package app.ammusic.data.update

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import app.ammusic.BuildConfig
import app.ammusic.MainActivity
import app.ammusic.R
import app.ammusic.data.AppNotifications
import app.ammusic.youtube.tr
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Serializable
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelog: String = "",
    val sha256: String? = null,
)

private const val UPDATE_NOTIFICATION_ID = 1001
private const val UPDATE_PROGRESS_NOTIFICATION_ID = 1002

@Singleton
class AppUpdateManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    @param:Named("download") private val downloadClient: OkHttpClient,
) {
    val updateManifestUrl: String = "https://music.rayane.top/rmusic-update.json"

    private val prefs = context.getSharedPreferences("app_update_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _updateAvailable = MutableStateFlow<UpdateInfo?>(null)
    val updateAvailable: StateFlow<UpdateInfo?> = _updateAvailable.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()

    @Volatile
    private var lastCheckMs: Long = 0L

    val currentVersionName: String
        get() = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: BuildConfig.VERSION_NAME

    val currentVersionCode: Int
        get() = runCatching {
            PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()
        }.getOrNull() ?: BuildConfig.VERSION_CODE

    init {
        scope.launch { checkUpdate(silent = true) }
    }

    fun checkUpdateIfDue(cooldownMs: Long = 15 * 60 * 1000L) {
        val now = System.currentTimeMillis()
        if (now - lastCheckMs < cooldownMs) return
        scope.launch { checkUpdate(silent = true) }
    }

    fun retryPendingNotification() {
        val pending = _updateAvailable.value ?: return
        val lastNotified = prefs.getInt("last_notified_version", 0)
        if (lastNotified != pending.versionCode && AppNotifications.canPost(context)) {
            showSystemNotification(pending)
            prefs.edit().putInt("last_notified_version", pending.versionCode).apply()
        }
    }

    suspend fun checkUpdate(silent: Boolean = false) = withContext(Dispatchers.IO) {
        lastCheckMs = System.currentTimeMillis()
        try {
            val request = Request.Builder()
                .url(updateManifestUrl)
                .header("User-Agent", "RMusic-Android/$currentVersionName")
                .header("Cache-Control", "no-cache")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (!silent) showToast(tr("Impossible de vérifier les mises à jour", "Could not check for updates"))
                    return@use
                }
                val body = response.body?.string() ?: return@use
                val info = json.decodeFromString<UpdateInfo>(body)

                if (info.versionCode > currentVersionCode) {
                    _updateAvailable.value = info
                    val lastNotified = prefs.getInt("last_notified_version", 0)
                    val shouldNotify = lastNotified != info.versionCode || !silent
                    if (shouldNotify && AppNotifications.canPost(context)) {
                        showSystemNotification(info)
                        prefs.edit().putInt("last_notified_version", info.versionCode).apply()
                    }
                    if (!silent) {
                        showToast(tr("Mise à jour disponible: v${info.versionName}", "Update available: v${info.versionName}"))
                    }
                } else {
                    _updateAvailable.value = null
                    if (!silent) {
                        showToast(tr("RMusic est à jour (v$currentVersionName)", "RMusic is up to date (v$currentVersionName)"))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("AppUpdateManager", "Check failed: ${e.message}")
            if (!silent) {
                showToast(tr("Impossible de joindre le serveur de mise à jour", "Could not reach update server"))
            }
        }
    }

    fun showSystemNotification(info: UpdateInfo) {
        if (!AppNotifications.canPost(context)) return
        runCatching {
            AppNotifications.ensureChannels(context)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val text = if (info.changelog.isNotBlank()) {
                "${tr("Nouvelle version v${info.versionName} :", "New version v${info.versionName}:")}\n${info.changelog}"
            } else {
                tr("Une nouvelle version de RMusic est prête à être installée.", "A new version of RMusic is ready to install.")
            }

            val builder = NotificationCompat.Builder(context, AppNotifications.CHANNEL_UPDATES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(tr("Mise à jour RMusic disponible (v${info.versionName})", "RMusic update available (v${info.versionName})"))
                .setContentText(tr("Appuyez pour ouvrir et installer.", "Tap to open and install."))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            manager.notify(UPDATE_NOTIFICATION_ID, builder.build())
        }.onFailure {
            Log.e("AppUpdateManager", "Failed to show system notification: ${it.message}")
        }
    }

    private fun updateDownloadNotification(versionName: String, percent: Int?) {
        if (!AppNotifications.canPost(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (percent == null) {
            manager.cancel(UPDATE_PROGRESS_NOTIFICATION_ID)
            return
        }
        AppNotifications.ensureChannels(context)
        val notification = NotificationCompat.Builder(context, AppNotifications.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr("Téléchargement de RMusic v$versionName", "Downloading RMusic v$versionName"))
            .setContentText("$percent%")
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        manager.notify(UPDATE_PROGRESS_NOTIFICATION_ID, notification)
    }

    fun startDownloadAndInstall(info: UpdateInfo) {
        if (_downloadProgress.value != null) return
        scope.launch {
            _downloadProgress.value = 0f
            var lastPercent = -1
            try {
                val apkFile = downloadApk(info.apkUrl) { fraction ->
                    _downloadProgress.value = fraction
                    val percent = (fraction * 100).toInt()
                    if (percent != lastPercent && (percent % 2 == 0 || percent == 100)) {
                        lastPercent = percent
                        updateDownloadNotification(info.versionName, percent)
                    }
                }
                _downloadProgress.value = null
                updateDownloadNotification(info.versionName, null)

                if (apkFile == null || !apkFile.exists()) {
                    showToast(tr("Échec du téléchargement de la mise à jour", "Update download failed"))
                    return@launch
                }
                if (!info.sha256.isNullOrBlank()) {
                    val actual = sha256(apkFile)
                    if (!actual.equals(info.sha256, ignoreCase = true)) {
                        apkFile.delete()
                        Log.e("AppUpdateManager", "SHA-256 mismatch: expected=${info.sha256} actual=$actual")
                        showToast(tr("Vérification de la mise à jour échouée", "Update verification failed"))
                        return@launch
                    }
                }
                installApk(apkFile)
            } catch (e: Exception) {
                Log.e("AppUpdateManager", "Download failed: ${e.message}")
                _downloadProgress.value = null
                updateDownloadNotification(info.versionName, null)
                showToast(tr("Erreur lors de la mise à jour: ${e.message}", "Update error: ${e.message}"))
            }
        }
    }

    private suspend fun downloadApk(url: String, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).build()
        downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body ?: return@use null
            val totalBytes = body.contentLength()

            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val file = File(dir, "RMusic-update.apk")
            if (file.exists()) file.delete()

            body.byteStream().use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesRead: Int
                    var totalRead = 0L

                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        if (totalBytes > 0) {
                            onProgress(totalRead.toFloat() / totalBytes)
                        }
                    }
                    output.flush()
                }
            }
            file
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun installApk(file: File) {
        // On Android 12+, prefer PackageInstaller.Session with USER_ACTION_NOT_REQUIRED
        // so once the user allows RMusic once, updates skip extra permission prompts.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val sessionInstalled = runCatching {
                val installer = context.packageManager.packageInstaller
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL,
                ).apply {
                    setAppPackageName(context.packageName)
                    setRequireUserAction(
                        android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED,
                    )
                }
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("RMusic-update", 0, file.length()).use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                        session.fsync(out)
                    }
                    val callbackIntent = Intent(context, MainActivity::class.java).apply {
                        action = "app.ammusic.UPDATE_STATUS"
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            PendingIntent.FLAG_MUTABLE
                        } else {
                            0
                        }
                    val statusIntent = PendingIntent.getActivity(context, sessionId, callbackIntent, pendingFlags)
                    session.commit(statusIntent.intentSender)
                }
                true
            }.onFailure {
                Log.w("AppUpdateManager", "PackageInstaller session fallback: ${it.message}")
            }.getOrDefault(false)
            if (sessionInstalled) return
        }

        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Log.e("AppUpdateManager", "Install failed: ${it.message}")
            showToast(tr("Impossible d'installer: ${it.message}", "Cannot install: ${it.message}"))
        }
    }

    fun dismissUpdate() {
        _updateAvailable.value = null
    }

    private fun showToast(msg: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
}

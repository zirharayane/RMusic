package app.ammusic.data.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import app.ammusic.data.UserSettings
import app.ammusic.data.library.DownloadState
import app.ammusic.data.library.LibraryRepository
import app.ammusic.data.library.toTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SmartCache"

/**
 * Offline Smart Cache ("Always Ready"):
 * Queries the top played tracks from [LibraryDao.trackPlays] and queues any
 * missing ones for offline download only when connected to unmetered Wi-Fi.
 */
@Singleton
class SmartCacheManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val downloads: DownloadRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private var wifiCallbackRegistered = false

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastQueuedCount = MutableStateFlow(0)
    val lastQueuedCount: StateFlow<Int> = _lastQueuedCount.asStateFlow()

    /**
     * Checks unmetered Wi-Fi and queues up to [limit] most-played tracks that
     * are not yet downloaded or queued. Returns the number of tracks queued.
     */
    suspend fun syncTopTracks(limit: Int = DEFAULT_LIMIT): Int = syncMutex.withLock {
        if (!isOnUnmeteredWifi()) {
            Log.d(TAG, "Skipping smart cache sync: not on unmetered Wi-Fi")
            return@withLock 0
        }
        _isRunning.value = true
        return@withLock try {
            val topPlays = library.dao.trackPlays(0L).first()
            val knownStates = downloads.states.value
            val missing = topPlays
                .asSequence()
                .map { it.track.toTrack() }
                .filterNot { it.id.startsWith("local://") || it.id.startsWith("content://") }
                .take(limit)
                .filter { track ->
                    val state = knownStates[track.id]
                    val alreadyCached = downloads.fileFor(track.id) != null
                    val alreadyActive = state == DownloadState.Queued ||
                        state == DownloadState.Running ||
                        state == DownloadState.Done
                    !alreadyCached && !alreadyActive
                }
                .toList()

            if (missing.isNotEmpty()) {
                downloads.download(missing)
                Log.i(TAG, "Queued ${missing.size} top track(s) for offline smart cache on unmetered Wi-Fi")
            } else {
                Log.d(TAG, "Smart cache up to date (top $limit tracks ready)")
            }
            _lastQueuedCount.value = missing.size
            missing.size
        } catch (e: Exception) {
            Log.w(TAG, "Smart cache sync failed: ${e.javaClass.simpleName}: ${e.message}")
            0
        } finally {
            _isRunning.value = false
        }
    }

    /** Triggers [syncTopTracks] asynchronously on the IO dispatcher. */
    fun triggerAsync(limit: Int = DEFAULT_LIMIT) {
        scope.launch { syncTopTracks(limit) }
    }

    /**
     * Registers a one-time ConnectivityManager callback that automatically
     * runs smart caching whenever an unmetered Wi-Fi network becomes available.
     */
    @Synchronized
    fun registerWifiAutoSync(limit: Int = DEFAULT_LIMIT) {
        if (wifiCallbackRegistered) return
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        triggerAsync(limit)
                    }
                },
            )
            wifiCallbackRegistered = true
            Log.d(TAG, "Registered unmetered Wi-Fi callback for smart cache")
        }.onFailure {
            Log.w(TAG, "Could not register Wi-Fi callback: ${it.javaClass.simpleName}")
        }
    }

    fun isOnUnmeteredWifi(): Boolean {
        if (UserSettings.onMeteredNetwork(context)) return false
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        const val DEFAULT_LIMIT = 50
    }
}

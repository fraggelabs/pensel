package app.pensel.core.sync

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.pensel.core.model.SettingsStore
import app.pensel.core.storage.ProjectStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What the gallery shows about sync (decision 0010 D6). */
sealed interface SyncStatus {
    data object Off : SyncStatus
    data object Syncing : SyncStatus
    data class UpToDate(val atMillis: Long) : SyncStatus
    /** No connection; WorkManager runs the sync again once there is one. */
    data object Offline : SyncStatus
    /** Access to Drive was withdrawn or has expired: the user has to allow it again. */
    data object NeedsConsent : SyncStatus
    data class Failed(val message: String) : SyncStatus
}

/** Implemented by the Application, so the background worker finds the app's [SyncManager]. */
interface SyncHost {
    val syncManager: SyncManager
}

/**
 * Drive sync for the app: on/off, the account, status, and when sync runs (decision 0010 D5).
 * Sync runs in [SyncWorker] (WorkManager) so it survives the app going to the background.
 */
class SyncManager(
    private val context: Context,
    private val storage: ProjectStorage,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    /** Sync is a Pensel Pro feature (decision 0011): it only runs while this is true. */
    private val allowed: StateFlow<Boolean> = MutableStateFlow(true),
) {
    private val auth = DriveAuth(context)
    private val mutex = Mutex()
    private val work get() = WorkManager.getInstance(context)

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Off)
    val status: StateFlow<SyncStatus> = _status

    private val _account = MutableStateFlow<String?>(null)
    /** The Google account the drawings sync with (shown in settings). */
    val account: StateFlow<String?> = _account

    val enabled: Boolean get() = _status.value != SyncStatus.Off

    /** The user turned sync on. It runs only while [allowed]; losing Pro pauses it and buying Pro again resumes it. */
    private var wanted = false

    /** Reads the saved state and starts listening for local changes. Call once at start. */
    fun start() {
        scope.launch {
            _account.value = settings.get(KeyAccount)
            wanted = settings.get(KeyEnabled) == "true"
            allowed.collect { ok ->
                if (ok && wanted && !enabled) resume()
                if (!ok && enabled) pause()
            }
        }
        scope.launch {
            storage.localChanges.collect { if (enabled) syncSoon(delaySeconds = ChangeDelaySeconds) }
        }
    }

    /**
     * Turns sync on. Returns the consent screen to show if the user has not allowed access yet; then pass its
     * result to [finishEnable]. Null: access was already granted and sync has started.
     */
    suspend fun beginEnable(): android.app.PendingIntent? =
        when (val o = auth.authorize(_account.value)) {
            is DriveAuth.Outcome.NeedsConsent -> o.intent
            is DriveAuth.Outcome.Granted -> { turnOn(o.token); null }
        }

    /** The consent screen's result. Returns false if the user declined. */
    suspend fun finishEnable(data: Intent?): Boolean = try {
        when (val o = auth.consentResult(data)) {
            is DriveAuth.Outcome.Granted -> { turnOn(o.token); true }
            is DriveAuth.Outcome.NeedsConsent -> false
        }
    } catch (e: Exception) {
        Log.w(Tag, "consent failed", e)
        false
    }

    private suspend fun resume() {
        _status.value = settings.get(KeyLastSync)?.toLongOrNull()?.let { SyncStatus.UpToDate(it) } ?: SyncStatus.Syncing
        schedulePeriodic()
        syncSoon(delaySeconds = 5)
    }

    /** Stops running without forgetting that the user wants sync (Pro was refunded, say). */
    private fun pause() {
        _status.value = SyncStatus.Off
        work.cancelUniqueWork(OneOffWork)
        work.cancelUniqueWork(PeriodicWork)
    }

    private suspend fun turnOn(token: String) {
        if (!allowed.value) return
        val email = runCatching { DriveRemoteStore { token }.accountEmail() }.getOrNull()
        _account.value = email
        settings.put(KeyAccount, email)
        settings.put(KeyEnabled, "true")
        wanted = true
        _status.value = SyncStatus.Syncing
        schedulePeriodic()
        syncNow()
    }

    /** Turns sync off. The drawings stay on this device and in Drive. */
    fun disable() {
        wanted = false
        pause()
        scope.launch { settings.put(KeyEnabled, null) }
    }

    fun syncNow() = syncSoon(0)

    private fun syncSoon(delaySeconds: Long) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraint)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(OneOffWork, ExistingWorkPolicy.REPLACE, request)
    }

    private fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PeriodicHours, TimeUnit.HOURS).setConstraints(networkConstraint).build()
        work.enqueueUniquePeriodicWork(PeriodicWork, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private val networkConstraint get() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** One sync pass (from [SyncWorker]). Never throws: the outcome is in [status]. */
    suspend fun runSync() = mutex.withLock {
        if (!enabled || !allowed.value) return@withLock
        _status.value = SyncStatus.Syncing
        val account = _account.value
        val remote = DriveRemoteStore { refresh -> auth.token(account, refresh) }
        val engine = SyncEngine(storage, remote, File(context.cacheDir, "sync"))
        _status.value = try {
            // Sync may have been turned on while the address could not be fetched (offline, say).
            if (account == null) remote.accountEmail()?.let { _account.value = it; settings.put(KeyAccount, it) }
            val report = engine.run()
            Log.i(Tag, "sync done: $report")
            val now = System.currentTimeMillis()
            settings.put(KeyLastSync, now.toString())
            if (report.failed > 0) SyncStatus.Failed("${report.failed}") else SyncStatus.UpToDate(now)
        } catch (e: ConsentRequiredException) {
            SyncStatus.NeedsConsent
        } catch (e: RemoteException) {
            Log.w(Tag, "sync failed", e)
            if (e.accessDenied) SyncStatus.NeedsConsent else SyncStatus.Failed(e.message.orEmpty())
        } catch (e: IOException) {
            Log.w(Tag, "sync offline", e)
            SyncStatus.Offline
        } catch (e: Exception) {
            Log.e(Tag, "sync failed", e)
            SyncStatus.Failed(e.message.orEmpty())
        }
        if (!enabled) _status.value = SyncStatus.Off
    }

    companion object {
        private const val Tag = "PenselSync"
        private const val KeyEnabled = "sync_enabled"
        private const val KeyAccount = "sync_account"
        private const val KeyLastSync = "sync_last"
        private const val OneOffWork = "pensel-sync"
        private const val PeriodicWork = "pensel-sync-periodic"
        private const val PeriodicHours = 4L
        /** After a local change: long enough that a burst of saves (or reopening the drawing) gives one sync. */
        private const val ChangeDelaySeconds = 20L
    }
}

/** Runs one sync pass in the background. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as? SyncHost)?.syncManager?.runSync()
        return Result.success()
    }
}

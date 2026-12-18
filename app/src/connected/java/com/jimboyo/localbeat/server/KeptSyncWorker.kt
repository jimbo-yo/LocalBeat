package com.jimboyo.localbeat.server

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jimboyo.localbeat.LocalBeatApp
import java.util.concurrent.TimeUnit

/**
 * Periodic background sync on Wi-Fi (Connected edition only, ADR-0002):
 * refreshes the catalogue and Kept list from the music server, downloads any
 * newly Kept albums or playlists (e.g. chosen from Studio), and reports device
 * storage/sync status.
 */
class KeptSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LocalBeatApp ?: return Result.success()
        val server = app.server ?: return Result.success()
        if (!server.settings.value.enabled) return Result.success()
        return try {
            val ok = server.syncKeptOnce()
            app.ambient.runWifiAutoSyncIfEnabled()
            Log.i(TAG, "Background Kept sync finished: ok=$ok")
            if (ok) Result.success() else Result.retry()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Background Kept sync failed: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "LocalBeat"
        private const val WORK_NAME = "localbeat-kept-sync"

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<KeptSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}

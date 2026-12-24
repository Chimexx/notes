package app.notes

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Sends what is still waiting once the app is closed, as soon as there is a connection. Shared links and quick notes too. */
class SyncWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        Store.init(applicationContext); Sync.init(applicationContext); Reminders.init(applicationContext)
        if (!Sync.signedIn) return Result.success()
        return if (Sync.syncNow(applicationContext) || runAttemptCount >= 4) Result.success() else Result.retry()
    }

    companion object {
        fun later(ctx: Context) {
            try {
                val req = OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(3, TimeUnit.SECONDS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
                WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork("sync", ExistingWorkPolicy.REPLACE, req)
            } catch (_: Exception) {}
        }
    }
}

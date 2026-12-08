package com.findback.app.data.local
import android.content.Context
import androidx.work.*
import com.findback.app.domain.repository.FindBackRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
@EntryPoint @InstallIn(SingletonComponent::class) interface WorkerDependencies { fun repository(): FindBackRepository }
class MatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val repo = EntryPointAccessors.fromApplication(applicationContext, WorkerDependencies::class.java).repository()
        repo.initialize()
        if (repo.state.value.currentUserId != null)repo.refreshMatches()
        Result.success()
    } catch (e: Exception) { if (runAttemptCount<3)Result.retry() else Result.failure() }
    companion object {
        fun schedule(context: Context) { WorkManager.getInstance(context).enqueueUniquePeriodicWork("refresh-matches", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<MatchWorker>(12, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()) }
    }
}

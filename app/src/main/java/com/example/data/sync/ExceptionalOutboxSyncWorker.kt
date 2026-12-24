package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.RiderDatabase
import com.example.data.repository.RiderServiceProvider
import com.example.domain.verification.DeliveryVerificationGateway
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Abstraction for scheduling durable background retries of DEC-12 exceptional delivery outbox
 * entries without coupling repositories directly to WorkManager internals.
 */
fun interface ExceptionalOutboxSyncScheduler {
    fun schedulePendingSync()
}

/**
 * Schedules a network-constrained, uniquely named WorkManager retry job with exponential backoff.
 * Safe no-op when WorkManager has not been initialized (e.g., isolated unit/DAO tests).
 */
class WorkManagerExceptionalOutboxSyncScheduler(
    context: Context
) : ExceptionalOutboxSyncScheduler {

    private val appContext = context.applicationContext

    override fun schedulePendingSync() {
        if (!WorkManager.isInitialized()) return
        val workManager = runCatching { WorkManager.getInstance(appContext) }.getOrNull() ?: return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<ExceptionalOutboxSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                INITIAL_BACKOFF_SECONDS,
                TimeUnit.SECONDS
            )
            .addTag(WORK_TAG)
            .build()
        // KEEP suppresses duplicate pending jobs; doWork re-checks remaining rows before succeeding.
        workManager.enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "awideg_exceptional_outbox_sync"
        const val WORK_TAG = "exceptional_outbox_sync"
        const val INITIAL_BACKOFF_SECONDS = 30L
    }
}

/**
 * Durable background worker that retries PENDING_SYNC DEC-12 exceptional delivery reports.
 *
 * Security & DEC-12 invariants:
 * - Never marks an order DELIVERED locally or releases the active-delivery lock.
 * - Never fabricates SYNCED status or supportCaseId when the Backend gateway is unavailable.
 * - Returns [Result.retry] while offline or while any outbox entry remains PENDING_SYNC.
 * - Authoritative Backend resolution pull (States 4/5) remains BLOCKED pending Backend contract.
 */
class ExceptionalOutboxSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val outboxDao = RiderDatabase.getInstance(applicationContext).exceptionalDeliveryOutboxDao()
        if (outboxDao.getPendingOutbox().isEmpty()) {
            return Result.success()
        }

        val connectivityObserver = RiderServiceProvider.getConnectivityObserver(applicationContext)
        val isOnline = connectivityObserver.refresh()
        if (!isOnline) {
            return Result.retry()
        }

        val testGateway = testGatewayFactory?.invoke { connectivityObserver.refresh() }
        val repository = if (testGateway != null) {
            RiderServiceProvider.createVerificationRepository(
                context = applicationContext,
                isOnlineProvider = { connectivityObserver.refresh() },
                gateway = testGateway,
                onOutboxPendingSync = {}
            )
        } else {
            RiderServiceProvider.createVerificationRepository(
                context = applicationContext,
                isOnlineProvider = { connectivityObserver.refresh() },
                onOutboxPendingSync = {}
            )
        }

        return try {
            repository.retryPendingExceptionalReports()
            if (outboxDao.getPendingOutbox().isEmpty()) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            Log.w(TAG, "Outbox sync deferred due to ${io::class.java.simpleName}")
            Result.retry()
        } catch (ex: Exception) {
            Log.w(TAG, "Outbox sync failed unexpectedly (${ex::class.java.simpleName}); preserving pending records for retry")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ExceptionalOutboxSync"

        @Volatile
        private var testGatewayFactory: (((() -> Boolean) -> DeliveryVerificationGateway))? = null

        @VisibleForTesting
        fun setTestGatewayFactory(
            factory: (((() -> Boolean) -> DeliveryVerificationGateway))?
        ) {
            testGatewayFactory = factory
        }
    }
}

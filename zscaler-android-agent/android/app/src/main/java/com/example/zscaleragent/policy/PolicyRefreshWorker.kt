package com.example.zscaleragent.policy

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.zscaleragent.R
import com.example.zscaleragent.api.EnrollmentApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Periodic worker that refreshes policy (PAC URL, bypass list) from the
 * enrollment server. Driven by `policy.refresh_seconds` returned at enroll
 * time.
 */
class PolicyRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = SecureStore(applicationContext)
        val current = store.enrollment ?: return@withContext Result.success()

        val api = EnrollmentApi(
            applicationContext.getString(R.string.enrollment_base_url),
            applicationContext.getString(R.string.enrollment_bearer),
        )
        try {
            val updated = api.fetchPolicy()
            store.enrollment = current.copy(policy = updated)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}

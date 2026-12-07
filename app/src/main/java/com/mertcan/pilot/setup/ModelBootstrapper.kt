package com.mertcan.pilot.setup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Queues the model bundle once the user opens Pilot for the first time.
 * UNMETERED keeps the large first-run download off mobile data.
 */
object ModelBootstrapper {
    const val WORK_NAME = "pilot-local-ai-models-v2"
    private const val PREFS_NAME = "pilot_local_ai_setup_v2"
    private const val KEY_STATE = "state"

    fun enqueueIfNeeded(context: Context) {
        val appContext = context.applicationContext
        val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val state = preferences.getString(KEY_STATE, "NOT_STARTED")

        if (state == "READY" || state == "QUEUED" || state == "RUNNING") {
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresStorageNotLow(true)
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                30,
                TimeUnit.SECONDS
            )
            .addTag("pilot-model-bootstrap")
            .build()

        val policy = if (state == "FAILED") {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }

        preferences.edit().putString(KEY_STATE, "QUEUED").apply()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork(WORK_NAME, policy, request)
    }
}

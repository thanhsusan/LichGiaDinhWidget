package com.lichgiadinh.widget.widget

import android.app.job.JobParameters
import android.app.job.JobService
import com.lichgiadinh.widget.core.AppPrefs
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.RemoteConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * OS-managed periodic background job (requires network) so daily football fixtures
 * stay fresh even after overnight Doze or network drops.
 */
class FootballSyncJobService : JobService() {

    private var job: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        if (!WidgetScheduler.hasAnyWidgets(this)) {
            WidgetScheduler.cancelAll(this)
            return false
        }
        job = CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = AppPrefs(applicationContext)
                if (FootballRepository.isNetworkAvailable(applicationContext)) {
                    if (System.currentTimeMillis() - prefs.lastRemoteConfigSyncMillis > 12 * 3_600_000L) {
                        RemoteConfigRepository.syncRemoteConfig(applicationContext, prefs)
                    }
                    FootballRepository.syncMatches(applicationContext, prefs)
                }
                WidgetUpdater.updateAllWidgets(applicationContext)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        job?.cancel()
        return true
    }
}

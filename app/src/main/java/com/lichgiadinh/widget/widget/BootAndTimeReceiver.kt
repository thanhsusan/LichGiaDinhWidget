package com.lichgiadinh.widget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lichgiadinh.widget.core.AppPrefs
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.RemoteConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootAndTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetUpdater.updateAllWidgets(context)
        WidgetScheduler.scheduleAll(context)

        val prefs = AppPrefs(context)
        val isDateChanged = intent.action == Intent.ACTION_DATE_CHANGED
        if ((isDateChanged || FootballRepository.needsAutoSync(prefs.lastFootballSyncMillis)) &&
            FootballRepository.isNetworkAvailable(context)
        ) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (System.currentTimeMillis() - prefs.lastRemoteConfigSyncMillis > 12 * 3_600_000L) {
                        RemoteConfigRepository.syncRemoteConfig(context, prefs)
                    }
                    FootballRepository.syncMatches(context, prefs)
                    WidgetUpdater.updateAllWidgets(context)
                    WidgetScheduler.scheduleAll(context)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}

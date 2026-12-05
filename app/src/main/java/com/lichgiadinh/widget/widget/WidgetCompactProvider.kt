package com.lichgiadinh.widget.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.lichgiadinh.widget.core.AppPrefs
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.ImageFrameHelper
import com.lichgiadinh.widget.core.RemoteConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

open class BaseFamilyWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetScheduler.scheduleAll(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!WidgetScheduler.hasAnyWidgets(context)) {
            WidgetScheduler.cancelAll(context)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        val prefs = AppPrefs(context)

        when (action) {
            WidgetScheduler.ACTION_SLIDE_NEXT -> {
                val slides = ImageFrameHelper.listSlideshowPhotos(context)
                if (slides.isNotEmpty() && !prefs.isShowingQrInWidget) {
                    prefs.currentSlideIndex = (prefs.currentSlideIndex + 1) % slides.size
                }
                WidgetUpdater.updateAllWidgets(context)
                WidgetScheduler.scheduleSlideshow(context, prefs.slideIntervalMinutes)
            }

            WidgetScheduler.ACTION_TOGGLE_QR -> {
                val newState = !prefs.isShowingQrInWidget
                prefs.isShowingQrInWidget = newState
                if (newState) {
                    prefs.qrWidgetExpireMillis = System.currentTimeMillis() + 120_000L
                    WidgetScheduler.scheduleQrAutoRevert(context, 120_000L)
                } else {
                    prefs.qrWidgetExpireMillis = 0L
                }
                WidgetUpdater.updateAllWidgets(context)
            }

            WidgetScheduler.ACTION_REVERT_QR -> {
                prefs.isShowingQrInWidget = false
                prefs.qrWidgetExpireMillis = 0L
                WidgetUpdater.updateAllWidgets(context)
            }

            WidgetScheduler.ACTION_MIDNIGHT_REFRESH -> {
                WidgetUpdater.updateAllWidgets(context)
                WidgetScheduler.scheduleMidnightRefresh(context)
                syncFootballInBackgroundIfNeeded(context, prefs, force = true)
            }

            WidgetScheduler.ACTION_REFRESH_ALL -> {
                WidgetUpdater.updateAllWidgets(context)
                WidgetScheduler.scheduleAll(context)
            }

            WidgetScheduler.ACTION_SYNC_FOOTBALL -> {
                syncFootballInBackgroundIfNeeded(context, prefs, force = true)
            }
        }
    }

    protected fun syncFootballInBackgroundIfNeeded(
        context: Context,
        prefs: AppPrefs = AppPrefs(context),
        force: Boolean = false
    ) {
        if (!force && !FootballRepository.needsAutoSync(prefs.lastFootballSyncMillis)) return
        if (!FootballRepository.isNetworkAvailable(context)) {
            WidgetScheduler.scheduleFootballSync(context, prefs.lastFootballSyncMillis)
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (System.currentTimeMillis() - prefs.lastRemoteConfigSyncMillis > 12 * 3_600_000L) {
                    RemoteConfigRepository.syncRemoteConfig(context, prefs)
                }
                FootballRepository.syncMatches(context, prefs)
                WidgetUpdater.updateAllWidgets(context)
                WidgetScheduler.scheduleFootballSync(context, prefs.lastFootballSyncMillis)
                WidgetScheduler.scheduleMorningFootballSync(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class WidgetCompactProvider : BaseFamilyWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateCompactWidgets(context, appWidgetManager, appWidgetIds)
        WidgetScheduler.scheduleAll(context)
        syncFootballInBackgroundIfNeeded(context)
    }
}

class WidgetLargeProvider : BaseFamilyWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateLargeWidgets(context, appWidgetManager, appWidgetIds)
        WidgetScheduler.scheduleAll(context)
        syncFootballInBackgroundIfNeeded(context)
    }
}

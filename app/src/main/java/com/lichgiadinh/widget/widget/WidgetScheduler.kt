package com.lichgiadinh.widget.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.lichgiadinh.widget.core.AppPrefs
import java.util.Calendar
import java.util.TimeZone

object WidgetScheduler {

    const val ACTION_SLIDE_NEXT = "com.lichgiadinh.widget.ACTION_SLIDE_NEXT"
    const val ACTION_TOGGLE_QR = "com.lichgiadinh.widget.ACTION_TOGGLE_QR"
    const val ACTION_SYNC_FOOTBALL = "com.lichgiadinh.widget.ACTION_SYNC_FOOTBALL"
    const val ACTION_MIDNIGHT_REFRESH = "com.lichgiadinh.widget.ACTION_MIDNIGHT_REFRESH"
    const val ACTION_REFRESH_ALL = "com.lichgiadinh.widget.ACTION_REFRESH_ALL"
    const val ACTION_REVERT_QR = "com.lichgiadinh.widget.ACTION_REVERT_QR"

    private const val REQ_MIDNIGHT = 1001
    private const val REQ_SLIDE = 1002
    private const val REQ_FOOTBALL = 1003
    private const val REQ_REVERT_QR = 1004
    private const val REQ_MORNING_SYNC = 1005
    private const val JOB_ID_FOOTBALL_SYNC = 2001

    private const val SYNC_INTERVAL_MS = 3 * 3_600_000L

    fun hasAnyWidgets(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        val compactIds = mgr.getAppWidgetIds(ComponentName(context, WidgetCompactProvider::class.java))
        val largeIds = mgr.getAppWidgetIds(ComponentName(context, WidgetLargeProvider::class.java))
        return compactIds.isNotEmpty() || largeIds.isNotEmpty()
    }

    fun scheduleAll(context: Context) {
        if (!hasAnyWidgets(context)) {
            cancelAll(context)
            return
        }
        val prefs = AppPrefs(context)
        scheduleMidnightRefresh(context)
        scheduleMorningFootballSync(context)
        scheduleSlideshow(context, prefs.slideIntervalMinutes)
        scheduleFootballSync(context, prefs.lastFootballSyncMillis)
        schedulePeriodicFootballJob(context)
    }

    fun scheduleMidnightRefresh(context: Context) {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 1)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        setIdleSafeAlarm(context, REQ_MIDNIGHT, ACTION_MIDNIGHT_REFRESH, cal.timeInMillis)
    }

    fun scheduleMorningFootballSync(context: Context) {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
            set(Calendar.HOUR_OF_DAY, 6)
            set(Calendar.MINUTE, 15)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        setIdleSafeAlarm(context, REQ_MORNING_SYNC, ACTION_SYNC_FOOTBALL, cal.timeInMillis)
    }

    fun scheduleSlideshow(context: Context, intervalMinutes: Int) {
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = broadcastPendingIntent(context, REQ_SLIDE, ACTION_SLIDE_NEXT)
        if (intervalMinutes <= 0) {
            alarmMgr.cancel(pi)
            return
        }
        val triggerAt = System.currentTimeMillis() + intervalMinutes * 60_000L
        alarmMgr.setAndAllowWhileIdle(AlarmManager.RTC, triggerAt, pi)
    }

    fun scheduleFootballSync(context: Context, lastSyncMillis: Long = AppPrefs(context).lastFootballSyncMillis) {
        val now = System.currentTimeMillis()
        // Never starve an already-due sync when scheduleAll() runs repeatedly
        val nextFromLast = if (lastSyncMillis > 0L) lastSyncMillis + SYNC_INTERVAL_MS else now + 15 * 60_000L
        val triggerAt = maxOf(nextFromLast, now + 15 * 60_000L)
        setIdleSafeAlarm(context, REQ_FOOTBALL, ACTION_SYNC_FOOTBALL, triggerAt)
    }

    fun schedulePeriodicFootballJob(context: Context) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (js.getPendingJob(JOB_ID_FOOTBALL_SYNC) != null) return
        val info = JobInfo.Builder(
            JOB_ID_FOOTBALL_SYNC,
            ComponentName(context, FootballSyncJobService::class.java)
        )
            .setPeriodic(SYNC_INTERVAL_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()
        js.schedule(info)
    }

    fun scheduleQrAutoRevert(context: Context, delayMillis: Long = 120_000L) {
        val triggerAt = System.currentTimeMillis() + delayMillis
        setIdleSafeAlarm(context, REQ_REVERT_QR, ACTION_REVERT_QR, triggerAt)
    }

    fun cancelAll(context: Context) {
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (alarmMgr != null) {
            listOf(
                REQ_MIDNIGHT to ACTION_MIDNIGHT_REFRESH,
                REQ_SLIDE to ACTION_SLIDE_NEXT,
                REQ_FOOTBALL to ACTION_SYNC_FOOTBALL,
                REQ_REVERT_QR to ACTION_REVERT_QR,
                REQ_MORNING_SYNC to ACTION_SYNC_FOOTBALL
            ).forEach { (req, action) ->
                alarmMgr.cancel(broadcastPendingIntent(context, req, action))
            }
        }
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        js?.cancel(JOB_ID_FOOTBALL_SYNC)
    }

    private fun setIdleSafeAlarm(context: Context, requestCode: Int, action: String, triggerAtMillis: Long) {
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmMgr.setAndAllowWhileIdle(AlarmManager.RTC, triggerAtMillis, broadcastPendingIntent(context, requestCode, action))
    }

    fun broadcastPendingIntent(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, WidgetCompactProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

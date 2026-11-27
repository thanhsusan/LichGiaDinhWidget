package com.lichgiadinh.widget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootAndTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetUpdater.updateAllWidgets(context)
        WidgetScheduler.scheduleAll(context)
    }
}

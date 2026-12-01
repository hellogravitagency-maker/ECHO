package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/** 4x1 slim horizontal playback strip widget. */
class EchoStripWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        EchoWidgetManager.updateProvider(context, appWidgetManager, appWidgetIds, EchoWidgetManager.WidgetKind.STRIP, pendingResult = goAsync())
    }
}

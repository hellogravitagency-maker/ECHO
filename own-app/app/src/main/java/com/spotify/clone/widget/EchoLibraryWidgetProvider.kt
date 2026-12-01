package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/** 4x2 library quick-access & playback widget. */
class EchoLibraryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        EchoWidgetManager.updateProvider(context, appWidgetManager, appWidgetIds, EchoWidgetManager.WidgetKind.LIBRARY, pendingResult = goAsync())
    }
}

package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/** 2x2 translucent Liquid Glass monochrome widget. */
class EchoGlassWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        EchoWidgetManager.updateProvider(context, appWidgetManager, appWidgetIds, EchoWidgetManager.WidgetKind.GLASS, pendingResult = goAsync())
    }
}

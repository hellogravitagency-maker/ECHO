package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.spotify.clone.R

/** 2x2 circular vinyl/artwork widget. */
class EchoCircularWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val state = EchoNewWidgetHelper.readState(context)
        val views = RemoteViews(context.packageName, R.layout.widget_circular).apply {
            setTextViewText(R.id.widget_circular_title, state.title)
            setImageViewResource(
                R.id.widget_circular_play_pause,
                if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            setOnClickPendingIntent(R.id.widget_circular_root, EchoNewWidgetHelper.openAppIntent(context, 600))
            setOnClickPendingIntent(
                R.id.widget_circular_play_pause,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PLAY_PAUSE, 601)
            )
        }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
    }
}

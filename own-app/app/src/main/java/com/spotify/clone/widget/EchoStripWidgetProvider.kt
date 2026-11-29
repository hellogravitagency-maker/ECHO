package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.spotify.clone.R

/** 4x1 slim horizontal playback strip widget. */
class EchoStripWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val state = EchoNewWidgetHelper.readState(context)
        val views = RemoteViews(context.packageName, R.layout.widget_strip).apply {
            setTextViewText(R.id.widget_strip_title, state.title)
            setTextViewText(R.id.widget_strip_artist, state.artist)
            setImageViewResource(
                R.id.widget_strip_play_pause,
                if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            setOnClickPendingIntent(R.id.widget_strip_root, EchoNewWidgetHelper.openAppIntent(context, 400))
            setOnClickPendingIntent(
                R.id.widget_strip_play_pause,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PLAY_PAUSE, 401)
            )
            setOnClickPendingIntent(
                R.id.widget_strip_next,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_NEXT, 402)
            )
            setOnClickPendingIntent(
                R.id.widget_strip_prev,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PREV, 403)
            )
        }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
    }
}

package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.spotify.clone.R

/** 2x2 translucent Liquid Glass widget. */
class EchoGlassWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val state = EchoNewWidgetHelper.readState(context)
        val views = RemoteViews(context.packageName, R.layout.widget_glass).apply {
            setTextViewText(R.id.widget_glass_title, state.title)
            setTextViewText(R.id.widget_glass_artist, state.artist)
            setImageViewResource(
                R.id.widget_glass_play_pause,
                if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            setOnClickPendingIntent(R.id.widget_glass_root, EchoNewWidgetHelper.openAppIntent(context, 500))
            setOnClickPendingIntent(
                R.id.widget_glass_play_pause,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PLAY_PAUSE, 501)
            )
            setOnClickPendingIntent(
                R.id.widget_glass_next,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_NEXT, 502)
            )
            setOnClickPendingIntent(
                R.id.widget_glass_prev,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PREV, 503)
            )
        }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
    }
}

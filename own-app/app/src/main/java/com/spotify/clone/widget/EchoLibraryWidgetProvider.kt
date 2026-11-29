package com.spotify.clone.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.spotify.clone.R

/** 4x2 library quick-access & playback widget. */
class EchoLibraryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val state = EchoNewWidgetHelper.readState(context)
        val views = RemoteViews(context.packageName, R.layout.widget_library).apply {
            setTextViewText(R.id.widget_library_title, state.title)
            setTextViewText(R.id.widget_library_artist, state.artist)
            setImageViewResource(
                R.id.widget_library_play_pause,
                if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            setOnClickPendingIntent(R.id.widget_library_root, EchoNewWidgetHelper.openAppIntent(context, 700))
            setOnClickPendingIntent(
                R.id.widget_library_play_pause,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PLAY_PAUSE, 701)
            )
            setOnClickPendingIntent(
                R.id.widget_library_next,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_NEXT, 702)
            )
            setOnClickPendingIntent(
                R.id.widget_library_prev,
                EchoNewWidgetHelper.actionIntent(context, EchoWidgetManager.ACTION_PREV, 703)
            )
            setOnClickPendingIntent(
                R.id.widget_shortcut_home,
                EchoNewWidgetHelper.openAppIntent(context, 704, "tab_home")
            )
            setOnClickPendingIntent(
                R.id.widget_shortcut_search,
                EchoNewWidgetHelper.openAppIntent(context, 705, "tab_search")
            )
            setOnClickPendingIntent(
                R.id.widget_shortcut_library,
                EchoNewWidgetHelper.openAppIntent(context, 706, "tab_library")
            )
        }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
    }
}

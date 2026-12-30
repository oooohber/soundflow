package com.soundflow.remote.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.soundflow.remote.MainActivity
import com.soundflow.remote.R

class SoundFlowDeckWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { appWidgetId ->
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        const val ACTION_WIDGET_TRIGGER = "com.soundflow.remote.ACTION_WIDGET_TRIGGER"
        const val EXTRA_BUTTON_ID = "extra_button_id"

        private val SLOT_IDS = intArrayOf(
            R.id.widget_slot_0,
            R.id.widget_slot_1,
            R.id.widget_slot_2,
            R.id.widget_slot_3,
        )
        private val DOT_IDS = intArrayOf(
            R.id.widget_dot_0,
            R.id.widget_dot_1,
            R.id.widget_dot_2,
            R.id.widget_dot_3,
        )
        private val LABEL_IDS = intArrayOf(
            R.id.widget_label_0,
            R.id.widget_label_1,
            R.id.widget_label_2,
            R.id.widget_label_3,
        )

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, SoundFlowDeckWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            ids.forEach { appWidgetId ->
                updateWidget(appContext, manager, appWidgetId)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_soundflow_deck)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_header, openAppPendingIntent)

            val headerAccent = WidgetCommandDispatcher.loadAccentColor(context, "mint")
            views.setInt(R.id.widget_header_dot, "setBackgroundColor", headerAccent)

            val pinned = WidgetCommandDispatcher.loadPinnedButtons(context)
            if (pinned.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty_state, View.VISIBLE)
                views.setViewVisibility(R.id.widget_pads_row, View.GONE)
                views.setOnClickPendingIntent(R.id.widget_empty_state, openAppPendingIntent)
            } else {
                views.setViewVisibility(R.id.widget_empty_state, View.GONE)
                views.setViewVisibility(R.id.widget_pads_row, View.VISIBLE)

                for (idx in 0 until SLOT_IDS.size) {
                    val btn = pinned.getOrNull(idx)
                    if (btn == null) {
                        views.setViewVisibility(SLOT_IDS[idx], View.GONE)
                    } else {
                        views.setViewVisibility(SLOT_IDS[idx], View.VISIBLE)
                        views.setTextViewText(LABEL_IDS[idx], btn.label.ifBlank { "Atalho" })

                        val accentColor = WidgetCommandDispatcher.loadAccentColor(context, btn.colorKey)
                        views.setInt(DOT_IDS[idx], "setBackgroundColor", accentColor)

                        val triggerIntent = Intent(context, WidgetTriggerReceiver::class.java).apply {
                            action = ACTION_WIDGET_TRIGGER
                            putExtra(EXTRA_BUTTON_ID, btn.id)
                            data = Uri.parse("soundflow://widget/$appWidgetId/$idx/${Uri.encode(btn.id)}")
                        }
                        val triggerPendingIntent = PendingIntent.getBroadcast(
                            context,
                            100 + idx,
                            triggerIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(SLOT_IDS[idx], triggerPendingIntent)
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

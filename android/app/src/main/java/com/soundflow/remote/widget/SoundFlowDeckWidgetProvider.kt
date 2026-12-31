package com.soundflow.remote.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.soundflow.remote.MainActivity
import com.soundflow.remote.R
import com.soundflow.remote.model.DeckButton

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

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    internal data class WidgetGridSpec(
        val useTwoRows: Boolean,
        val colsPerRow: Int,
        val maxSlots: Int,
        val showSubtitles: Boolean,
    )

    private data class FeedbackState(
        val text: String,
        val isError: Boolean,
        val expiresAtMs: Long,
    )

    companion object {
        const val ACTION_WIDGET_TRIGGER = "com.soundflow.remote.ACTION_WIDGET_TRIGGER"
        const val EXTRA_BUTTON_ID = "extra_button_id"

        private const val DEFAULT_MIN_WIDTH_DP = 250
        private const val DEFAULT_MIN_HEIGHT_DP = 120
        private const val ICON_BG_ALPHA = 40
        private const val FEEDBACK_TTL_MS = 4_500L

        @Volatile
        private var latestFeedback: FeedbackState? = null

        private val SLOT_IDS = intArrayOf(
            R.id.widget_slot_0,
            R.id.widget_slot_1,
            R.id.widget_slot_2,
            R.id.widget_slot_3,
            R.id.widget_slot_4,
            R.id.widget_slot_5,
            R.id.widget_slot_6,
            R.id.widget_slot_7,
        )
        private val ICON_BG_IDS = intArrayOf(
            R.id.widget_icon_bg_0,
            R.id.widget_icon_bg_1,
            R.id.widget_icon_bg_2,
            R.id.widget_icon_bg_3,
            R.id.widget_icon_bg_4,
            R.id.widget_icon_bg_5,
            R.id.widget_icon_bg_6,
            R.id.widget_icon_bg_7,
        )
        private val ICON_IDS = intArrayOf(
            R.id.widget_icon_0,
            R.id.widget_icon_1,
            R.id.widget_icon_2,
            R.id.widget_icon_3,
            R.id.widget_icon_4,
            R.id.widget_icon_5,
            R.id.widget_icon_6,
            R.id.widget_icon_7,
        )
        private val LABEL_IDS = intArrayOf(
            R.id.widget_label_0,
            R.id.widget_label_1,
            R.id.widget_label_2,
            R.id.widget_label_3,
            R.id.widget_label_4,
            R.id.widget_label_5,
            R.id.widget_label_6,
            R.id.widget_label_7,
        )
        private val SUB_IDS = intArrayOf(
            R.id.widget_sub_0,
            R.id.widget_sub_1,
            R.id.widget_sub_2,
            R.id.widget_sub_3,
            R.id.widget_sub_4,
            R.id.widget_sub_5,
            R.id.widget_sub_6,
            R.id.widget_sub_7,
        )

        internal fun resolveGridSpec(minWidthDp: Int, minHeightDp: Int): WidgetGridSpec {
            if (minHeightDp < 110) {
                val cols = if (minWidthDp < 210) 2 else 4
                return WidgetGridSpec(
                    useTwoRows = false,
                    colsPerRow = cols,
                    maxSlots = cols,
                    showSubtitles = false,
                )
            }
            val cols = when {
                minWidthDp < 210 -> 2
                minWidthDp < 295 -> 3
                else -> 4
            }
            return WidgetGridSpec(
                useTwoRows = true,
                colsPerRow = cols,
                maxSlots = cols * 2,
                showSubtitles = minHeightDp >= 130,
            )
        }

        internal fun iconResForKey(iconKey: String): Int = when (iconKey) {
            "mic" -> R.drawable.ic_widget_mic
            "volume" -> R.drawable.ic_widget_volume
            "headphones" -> R.drawable.ic_widget_headphones
            "soundboard" -> R.drawable.ic_widget_soundboard
            "fx" -> R.drawable.ic_widget_fx
            "play" -> R.drawable.ic_widget_play
            "next" -> R.drawable.ic_widget_next
            "prev" -> R.drawable.ic_widget_prev
            "route" -> R.drawable.ic_widget_route
            "sparkle" -> R.drawable.ic_widget_sparkle
            "bolt" -> R.drawable.ic_widget_bolt
            else -> R.drawable.ic_widget_bolt
        }

        fun showFeedback(context: Context, statusText: String?, isError: Boolean = false) {
            latestFeedback = statusText
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let {
                    FeedbackState(
                        text = it,
                        isError = isError,
                        expiresAtMs = System.currentTimeMillis() + FEEDBACK_TTL_MS,
                    )
                }
            requestUpdate(context)
        }

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, SoundFlowDeckWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            ids.forEach { appWidgetId ->
                updateWidget(appContext, manager, appWidgetId)
            }
        }

        private fun activeFeedback(): FeedbackState? {
            val state = latestFeedback ?: return null
            if (System.currentTimeMillis() > state.expiresAtMs) {
                latestFeedback = null
                return null
            }
            return state
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            overrideOptions: Bundle? = null,
        ) {
            val options = overrideOptions ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                .takeIf { it > 0 } ?: DEFAULT_MIN_WIDTH_DP
            val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                .takeIf { it > 0 } ?: DEFAULT_MIN_HEIGHT_DP
            val spec = resolveGridSpec(minWidthDp, minHeightDp)

            val layoutRes = if (spec.useTwoRows) {
                R.layout.widget_soundflow_deck_grid
            } else {
                R.layout.widget_soundflow_deck
            }
            val views = RemoteViews(context.packageName, layoutRes)
            val themeColors = WidgetCommandDispatcher.loadWidgetThemeColors(context)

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

            views.setInt(R.id.widget_header_logo, "setColorFilter", themeColors.accent)
            views.setTextColor(R.id.widget_header_title, themeColors.textPrimary)

            val feedback = activeFeedback()
            if (feedback == null) {
                views.setViewVisibility(R.id.widget_status_text, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
                views.setTextViewText(R.id.widget_status_text, feedback.text)
                val statusColor = when {
                    feedback.isError -> themeColors.danger
                    feedback.text.startsWith("✓") -> themeColors.accent
                    else -> themeColors.textMuted
                }
                views.setTextColor(R.id.widget_status_text, statusColor)
            }

            val pinned = WidgetCommandDispatcher.loadPinnedButtons(context, spec.maxSlots)
            if (pinned.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty_state, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty_state, "Fixe até 8 pads no Deck")
                views.setTextColor(R.id.widget_empty_state, themeColors.textMuted)
                views.setViewVisibility(R.id.widget_pads_row, View.GONE)
                if (spec.useTwoRows) {
                    views.setViewVisibility(R.id.widget_pads_row_2, View.GONE)
                }
                views.setOnClickPendingIntent(R.id.widget_empty_state, openAppPendingIntent)
            } else {
                views.setViewVisibility(R.id.widget_empty_state, View.GONE)
                views.setViewVisibility(R.id.widget_pads_row, View.VISIBLE)

                val row1Buttons = pinned.take(spec.colsPerRow)
                for (col in 0 until 4) {
                    bindSlot(
                        context = context,
                        views = views,
                        appWidgetId = appWidgetId,
                        slotIdx = col,
                        btn = row1Buttons.getOrNull(col),
                        showSubtitle = spec.useTwoRows && spec.showSubtitles,
                        themeColors = themeColors,
                    )
                }

                if (spec.useTwoRows) {
                    val row2Buttons = pinned.drop(spec.colsPerRow).take(spec.colsPerRow)
                    if (row2Buttons.isEmpty()) {
                        views.setViewVisibility(R.id.widget_pads_row_2, View.GONE)
                    } else {
                        views.setViewVisibility(R.id.widget_pads_row_2, View.VISIBLE)
                        for (col in 0 until 4) {
                            bindSlot(
                                context = context,
                                views = views,
                                appWidgetId = appWidgetId,
                                slotIdx = 4 + col,
                                btn = row2Buttons.getOrNull(col),
                                showSubtitle = spec.showSubtitles,
                                themeColors = themeColors,
                            )
                        }
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun bindSlot(
            context: Context,
            views: RemoteViews,
            appWidgetId: Int,
            slotIdx: Int,
            btn: DeckButton?,
            showSubtitle: Boolean,
            themeColors: WidgetThemeColors,
        ) {
            if (btn == null) {
                views.setViewVisibility(SLOT_IDS[slotIdx], View.GONE)
                return
            }

            views.setViewVisibility(SLOT_IDS[slotIdx], View.VISIBLE)
            views.setTextViewText(LABEL_IDS[slotIdx], btn.label.ifBlank { "Atalho" })
            views.setTextColor(LABEL_IDS[slotIdx], themeColors.textPrimary)

            val accentColor = WidgetCommandDispatcher.loadAccentColor(context, btn.colorKey)
            views.setInt(ICON_BG_IDS[slotIdx], "setColorFilter", accentColor)
            views.setInt(ICON_BG_IDS[slotIdx], "setImageAlpha", ICON_BG_ALPHA)
            views.setImageViewResource(ICON_IDS[slotIdx], iconResForKey(btn.iconKey))
            views.setInt(ICON_IDS[slotIdx], "setColorFilter", accentColor)

            if (slotIdx < SUB_IDS.size && (showSubtitle || slotIdx >= 4)) {
                if (showSubtitle) {
                    views.setViewVisibility(SUB_IDS[slotIdx], View.VISIBLE)
                    views.setTextViewText(SUB_IDS[slotIdx], WidgetCommandDispatcher.actionSubtitle(btn))
                    views.setTextColor(SUB_IDS[slotIdx], themeColors.textMuted)
                } else {
                    views.setViewVisibility(SUB_IDS[slotIdx], View.GONE)
                }
            } else if (slotIdx < SUB_IDS.size && views.layoutId == R.layout.widget_soundflow_deck_grid) {
                views.setViewVisibility(SUB_IDS[slotIdx], View.GONE)
            }

            val triggerIntent = Intent(context, WidgetTriggerReceiver::class.java).apply {
                action = ACTION_WIDGET_TRIGGER
                putExtra(EXTRA_BUTTON_ID, btn.id)
                data = Uri.parse("soundflow://widget/$appWidgetId/$slotIdx/${Uri.encode(btn.id)}")
            }
            val triggerPendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId * 16 + slotIdx,
                triggerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(SLOT_IDS[slotIdx], triggerPendingIntent)
        }
    }
}

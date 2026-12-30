package com.soundflow.remote.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class WidgetTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SoundFlowDeckWidgetProvider.ACTION_WIDGET_TRIGGER) return
        val buttonId = intent.getStringExtra(SoundFlowDeckWidgetProvider.EXTRA_BUTTON_ID)
        if (buttonId.isNullOrBlank()) return
        val pendingResult = goAsync()
        WidgetCommandDispatcher.dispatchButtonAction(context.applicationContext, buttonId) {
            pendingResult.finish()
        }
    }
}

package com.soundflow.remote.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class WidgetTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SoundFlowDeckWidgetProvider.ACTION_WIDGET_TRIGGER) return
        val buttonId = intent.getStringExtra(SoundFlowDeckWidgetProvider.EXTRA_BUTTON_ID)
        if (buttonId.isNullOrBlank()) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        SoundFlowDeckWidgetProvider.showFeedback(appContext, "Enviando...", isError = false)
        WidgetCommandDispatcher.dispatchButtonAction(appContext, buttonId) { result ->
            val (text, isError) = when (result.status) {
                WidgetDispatchStatus.SENT -> {
                    val shortLabel = result.label.trim().take(12).ifBlank { "OK" }
                    "✓ $shortLabel" to false
                }
                WidgetDispatchStatus.OFFLINE -> "PC offline" to true
                WidgetDispatchStatus.AUTH_ERROR -> "Token inválido" to true
                WidgetDispatchStatus.NOT_CONFIGURED -> "Configure o app" to true
                WidgetDispatchStatus.BUTTON_MISSING -> "Pad removido" to true
            }
            SoundFlowDeckWidgetProvider.showFeedback(appContext, text, isError = isError)
            pendingResult.finish()
        }
    }
}

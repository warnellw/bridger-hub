package com.local.bridgerhub

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

class BridgeStatusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        BridgeState.init(context)
        updateWidgets(context, appWidgetManager, appWidgetIds)
        SystemStatusMonitor.refreshConnectedHfpDeviceNameAsync(context) {
            refreshAll(context)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            BridgeState.init(context)
            refreshAll(context)
            SystemStatusMonitor.refreshConnectedHfpDeviceNameAsync(context) {
                refreshAll(context)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.local.bridgerhub.ACTION_REFRESH_WIDGET"

        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            val component = ComponentName(appContext, BridgeStatusWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            updateWidgets(appContext, manager, ids)
        }

        private fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            val snapshot = SystemStatusMonitor.capture(context)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val launchPending = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val refreshIntent = Intent(context, BridgeStatusWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                1,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val gvLaunchIntent = context.packageManager
                .getLaunchIntentForPackage(BridgeState.GOOGLE_VOICE_PACKAGE)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                ?: launchIntent
            val gvPending = PendingIntent.getActivity(
                context,
                2,
                gvLaunchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val okColor = context.getColor(R.color.status_ok_text)
            val warnColor = context.getColor(R.color.status_warn_text)
            val neutralColor = context.getColor(R.color.status_neutral_text)

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_bridge_status)

                views.setOnClickPendingIntent(R.id.widgetRoot, launchPending)
                views.setOnClickPendingIntent(R.id.widgetRefreshBtn, refreshPending)
                views.setOnClickPendingIntent(R.id.widgetVoicemailBanner, gvPending)

                if (snapshot.voicemailCount > 0) {
                    views.setViewVisibility(R.id.widgetVoicemailBanner, View.VISIBLE)
                    views.setTextViewText(R.id.widgetVoicemailText, snapshot.voicemailBannerText)
                } else {
                    views.setViewVisibility(R.id.widgetVoicemailBanner, View.GONE)
                }

                if (snapshot.bridgeReady) {
                    views.setTextViewText(R.id.widgetBridgeBadge, "READY")
                    views.setInt(R.id.widgetBridgeBadge, "setBackgroundResource", R.drawable.bg_pill_ok)
                    views.setTextColor(R.id.widgetBridgeBadge, okColor)
                } else {
                    views.setTextViewText(R.id.widgetBridgeBadge, "SETUP")
                    views.setInt(R.id.widgetBridgeBadge, "setBackgroundResource", R.drawable.bg_pill_warn)
                    views.setTextColor(R.id.widgetBridgeBadge, warnColor)
                }

                views.setTextViewText(R.id.widgetBtStatus, snapshot.btDisplayText)
                views.setTextColor(
                    R.id.widgetBtStatus,
                    when {
                        snapshot.hfpConnected -> okColor
                        !snapshot.bluetoothPermissionGranted -> warnColor
                        else -> neutralColor
                    },
                )

                views.setTextViewText(R.id.widgetWifiStatus, snapshot.wifiDisplayText)
                views.setTextColor(
                    R.id.widgetWifiStatus,
                    if (snapshot.wifiConnected && snapshot.wifiValidated) okColor else warnColor,
                )

                views.setTextViewText(R.id.widgetLastCall, "Last call: ${snapshot.lastCallSummary}")

                manager.updateAppWidget(appWidgetId, views)
            }
        }
    }
}

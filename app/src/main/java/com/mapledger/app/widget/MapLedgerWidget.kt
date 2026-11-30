package com.mapledger.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.mapledger.app.MainActivity
import com.mapledger.app.R
import com.mapledger.app.data.CurrencyCatalog
import com.mapledger.app.data.LedgerDb
import com.mapledger.app.data.SettingsRepository
import com.mapledger.app.data.bounds
import com.mapledger.app.data.currentBillingMonth
import com.mapledger.app.data.label
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

open class BaseLedgerWidgetProvider(private val isMedium: Boolean) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                WidgetUpdater.updateWidgets(context, appWidgetManager, appWidgetIds, isMedium)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class SmallLedgerWidgetProvider : BaseLedgerWidgetProvider(isMedium = false)

class MediumLedgerWidgetProvider : BaseLedgerWidgetProvider(isMedium = true)

object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refresh(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx)
        val smallIds = mgr.getAppWidgetIds(ComponentName(appCtx, SmallLedgerWidgetProvider::class.java))
        val mediumIds = mgr.getAppWidgetIds(ComponentName(appCtx, MediumLedgerWidgetProvider::class.java))
        if (smallIds.isEmpty() && mediumIds.isEmpty()) return
        scope.launch {
            if (smallIds.isNotEmpty()) {
                updateWidgets(appCtx, mgr, smallIds, isMedium = false)
            }
            if (mediumIds.isNotEmpty()) {
                updateWidgets(appCtx, mgr, mediumIds, isMedium = true)
            }
        }
    }

    internal suspend fun updateWidgets(
        context: Context,
        manager: AppWidgetManager,
        widgetIds: IntArray,
        isMedium: Boolean,
    ) {
        if (widgetIds.isEmpty()) return
        val settings = SettingsRepository.get(context).settings.value
        val filter = currentBillingMonth(settings.billingStartDay)
        val (from, to) = filter.bounds(settings.billingStartDay)
        val totalCents = runCatching {
            LedgerDb.get(context).dao().totalBetween(from, to).first()
        }.getOrDefault(0L)

        val periodLabel = filter.label(settings.billingStartDay)
        val totalStr = CurrencyCatalog.formatOriginal(totalCents, settings.primaryCurrency)

        val layoutId = if (isMedium) R.layout.widget_medium else R.layout.widget_small
        val rootIntent = pendingLaunch(context, action = null, requestCode = 100)
        val pinIntent = pendingLaunch(context, action = MainActivity.ACTION_QUICK_PIN, requestCode = 101)
        val onlineIntent = pendingLaunch(context, action = MainActivity.ACTION_QUICK_ONLINE, requestCode = 102)

        for (id in widgetIds) {
            val views = RemoteViews(context.packageName, layoutId).apply {
                setTextViewText(
                    R.id.widget_period_label,
                    if (isMedium) "${periodLabel}支出 · 地图记账" else "${periodLabel}支出",
                )
                setTextViewText(R.id.widget_total_amount, totalStr)
                if (isMedium) {
                    setTextViewText(R.id.widget_currency_badge, settings.primaryCurrency)
                }
                setOnClickPendingIntent(R.id.widget_root, rootIntent)
                setOnClickPendingIntent(R.id.widget_btn_pin, pinIntent)
                setOnClickPendingIntent(R.id.widget_btn_online, onlineIntent)
            }
            manager.updateAppWidget(id, views)
        }
    }

    private fun pendingLaunch(context: Context, action: String?, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            if (action != null) this.action = action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

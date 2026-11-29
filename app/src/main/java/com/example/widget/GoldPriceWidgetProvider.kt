package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.example.GoldScalpApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.GoldPriceEntity
import com.example.data.local.SignalEntity
import com.example.engine.LiveMarketSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GoldPriceWidgetUiState(
    val symbolLabel: String,
    val priceText: String,
    val changeText: String,
    val changeDirection: Int, // 1 = up, -1 = down, 0 = neutral
    val tickDeltaText: String,
    val tickDeltaUp: Boolean,
    val bidAskRangeText: String,
    val activityText: String,
    val updatedAtText: String
)

object GoldPriceWidgetFormatter {

    fun formatState(
        latest: GoldPriceEntity?,
        previous: GoldPriceEntity?,
        snapshot: LiveMarketSnapshot?,
        latestSignal: SignalEntity?,
        activeAlertCount: Int
    ): GoldPriceWidgetUiState {
        val currentPrice = latest?.price ?: snapshot?.price
        val priceText = currentPrice?.let { String.format(Locale.US, "%.2f", it) } ?: "—"

        val chg = latest?.changePercent
        val (changeText, changeDirection) = when {
            chg == null -> "LIVE" to 0
            chg > 0.0 -> "+${String.format(Locale.US, "%.2f", chg)}%" to 1
            chg < 0.0 -> "${String.format(Locale.US, "%.2f", chg)}%" to -1
            else -> "0.00%" to 0
        }

        val tickDiff = if (latest != null && previous != null) latest.price - previous.price else null
        val (tickDeltaText, tickDeltaUp) = when {
            tickDiff == null || tickDiff == 0.0 -> "" to true
            tickDiff > 0.0 -> "▲ +${String.format(Locale.US, "%.2f", tickDiff)}" to true
            else -> "▼ ${String.format(Locale.US, "%.2f", tickDiff)}" to false
        }

        val bidAskRangeText = buildString {
            if (latest?.bid != null && latest.ask != null) {
                append("Bid ${String.format(Locale.US, "%.2f", latest.bid)} · Ask ${String.format(Locale.US, "%.2f", latest.ask)}")
            } else {
                append("MEXC XAU/USDT")
            }
            if (latest?.high24h != null && latest.low24h != null) {
                append(" | H ${String.format(Locale.US, "%.1f", latest.high24h)} L ${String.format(Locale.US, "%.1f", latest.low24h)}")
            }
        }

        val activityParts = mutableListOf<String>()
        val regimeType = snapshot?.regime?.type
        val bias = snapshot?.bias15
        if (!regimeType.isNullOrBlank()) {
            val regimeLabel = when (regimeType) {
                "trend" -> "اتجاه"
                "range" -> "تذبذب"
                "volatile" -> "تقلب"
                "dead" -> "هادئ"
                else -> regimeType
            }
            val biasArrow = when (bias) {
                "LONG" -> "↑"
                "SHORT" -> "↓"
                else -> "•"
            }
            activityParts.add("$regimeLabel $biasArrow")
        }
        if (latestSignal != null && latestSignal.expiresAt > System.currentTimeMillis()) {
            val dir = if (latestSignal.direction == "LONG") "شراء" else "بيع"
            activityParts.add("$dir @ ${String.format(Locale.US, "%.2f", latestSignal.entry)}")
        }
        if (activeAlertCount > 0) {
            activityParts.add("$activeAlertCount أهداف")
        }
        val activityText = if (activityParts.isNotEmpty()) {
            activityParts.joinToString(" · ")
        } else {
            "سوق الذهب مباشر · MEXC"
        }

        val ts = latest?.timestamp ?: snapshot?.lastPollAt?.takeIf { it > 0L }
        val updatedAtText = ts?.let {
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(it))
        } ?: "—"

        return GoldPriceWidgetUiState(
            symbolLabel = "XAU/USDT",
            priceText = priceText,
            changeText = changeText,
            changeDirection = changeDirection,
            tickDeltaText = tickDeltaText,
            tickDeltaUp = tickDeltaUp,
            bidAskRangeText = bidAskRangeText,
            activityText = activityText,
            updatedAtText = updatedAtText
        )
    }
}

class GoldPriceWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // First render cached Room state immediately
                pushRoomStateToWidgets(appContext, appWidgetManager, appWidgetIds)
                // Then fetch fresh ticker from MEXC and persist in Room
                val app = appContext as? GoldScalpApp
                app?.repository?.fetchAndUpdateGoldPrice("XAU_USDT")
                pushRoomStateToWidgets(appContext, appWidgetManager, appWidgetIds)
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, GoldPriceWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val app = appContext as? GoldScalpApp
                    app?.repository?.fetchAndUpdateGoldPrice("XAU_USDT")
                    pushRoomStateToWidgets(appContext, manager, ids)
                } catch (_: Exception) {
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.example.widget.ACTION_REFRESH_GOLD_WIDGET"

        suspend fun updateAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, GoldPriceWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                pushRoomStateToWidgets(appContext, manager, ids)
            }
        }

        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val appWidgetManager = AppWidgetManager.getInstance(context)
            if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context, GoldPriceWidgetProvider::class.java)
            return try {
                appWidgetManager.requestPinAppWidget(provider, null, null)
            } catch (_: Exception) {
                false
            }
        }

        private suspend fun pushRoomStateToWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val db = AppDatabase.getInstance(context)
            val repo = (context.applicationContext as? GoldScalpApp)?.repository
            val history = repo?.getPriceHistoryOnce("XAU_USDT").orEmpty()
            val latest = history.firstOrNull()
            val previous = history.getOrNull(1)
            val latestSignal = repo?.getRecentSignalsOnce()?.firstOrNull { it.analystVerdict == "APPROVE" }
            val activeAlertCount = db.priceAlertDao().getEnabledAlertsOnce("XAU_USDT").size
            val snapshot = repo?.snapshot?.value

            val state = GoldPriceWidgetFormatter.formatState(
                latest = latest,
                previous = previous,
                snapshot = snapshot,
                latestSignal = latestSignal,
                activeAlertCount = activeAlertCount
            )

            for (widgetId in appWidgetIds) {
                val views = buildRemoteViews(context, state)
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }

        fun buildRemoteViews(context: Context, state: GoldPriceWidgetUiState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_gold_price)
            views.setTextViewText(R.id.widget_symbol, state.symbolLabel)
            views.setTextViewText(R.id.widget_price_text, state.priceText)
            views.setTextViewText(R.id.widget_change_badge, state.changeText)
            views.setTextViewText(R.id.widget_tick_delta, state.tickDeltaText)
            views.setTextViewText(R.id.widget_bid_ask_text, state.bidAskRangeText)
            views.setTextViewText(R.id.widget_activity_text, state.activityText)
            views.setTextViewText(R.id.widget_updated_at, state.updatedAtText)

            val badgeBg = when {
                state.changeDirection > 0 -> R.drawable.widget_pill_up
                state.changeDirection < 0 -> R.drawable.widget_pill_down
                else -> R.drawable.widget_pill_neutral
            }
            val badgeTextColor = when {
                state.changeDirection > 0 -> 0xFF3FB950.toInt()
                state.changeDirection < 0 -> 0xFFF85149.toInt()
                else -> 0xFFE6EDF3.toInt()
            }
            views.setInt(R.id.widget_change_badge, "setBackgroundResource", badgeBg)
            views.setTextColor(R.id.widget_change_badge, badgeTextColor)
            views.setTextColor(
                R.id.widget_tick_delta,
                if (state.tickDeltaUp) 0xFF3FB950.toInt() else 0xFFF85149.toInt()
            )

            // Tapping the widget opens MainActivity straight to the Radar dashboard
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, "RADAR")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                4205,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

            // Tapping the refresh button triggers direct background fetch + Room save + widget refresh
            val refreshIntent = Intent(context, GoldPriceWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                4206,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPendingIntent)

            return views
        }
    }
}

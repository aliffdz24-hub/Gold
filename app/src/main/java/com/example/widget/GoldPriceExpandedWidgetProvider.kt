package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.RemoteViews
import com.example.GoldScalpApp
import com.example.MainActivity
import com.example.R
import com.example.ai.TrendDirection
import com.example.ai.TrendPredictionResult
import com.example.data.local.AppDatabase
import com.example.data.local.GoldPriceEntity
import com.example.engine.LiveMarketSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CachedAiTrend(
    val direction: String,
    val directionLabel: String,
    val confidencePercent: Int,
    val support: Double,
    val resistance: Double,
    val generatedAtMs: Long
)

object AiTrendCache {
    private const val PREF_NAME = "goldscalp_widget_ai_cache"
    private const val KEY_DIR = "dir"
    private const val KEY_LABEL = "label"
    private const val KEY_CONF = "conf"
    private const val KEY_SUP = "support"
    private const val KEY_RES = "resistance"
    private const val KEY_TS = "ts"

    fun save(context: Context, result: TrendPredictionResult) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_DIR, result.direction.tagEn)
            .putString(KEY_LABEL, result.directionLabel)
            .putInt(KEY_CONF, result.confidencePercent)
            .putFloat(KEY_SUP, result.projectedSupport.toFloat())
            .putFloat(KEY_RES, result.projectedResistance.toFloat())
            .putLong(KEY_TS, result.generatedAtMs)
            .apply()
    }

    fun read(context: Context): CachedAiTrend? {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val dir = prefs.getString(KEY_DIR, null) ?: return null
        val label = prefs.getString(KEY_LABEL, null).orEmpty()
        val conf = prefs.getInt(KEY_CONF, 0)
        val sup = prefs.getFloat(KEY_SUP, 0f).toDouble()
        val res = prefs.getFloat(KEY_RES, 0f).toDouble()
        val ts = prefs.getLong(KEY_TS, 0L)
        return CachedAiTrend(
            direction = dir,
            directionLabel = label,
            confidencePercent = conf,
            support = sup,
            resistance = res,
            generatedAtMs = ts
        )
    }
}

data class GoldPriceExpandedWidgetUiState(
    val symbolLabel: String,
    val priceText: String,
    val changeText: String,
    val changeDirection: Int,
    val tickDeltaText: String,
    val tickDeltaUp: Boolean,
    val aiBadgeText: String,
    val aiDirectionTag: String,
    val aiForecastDetail: String,
    val updatedAtText: String
)

object GoldPriceExpandedWidgetFormatter {

    fun formatState(
        latest: GoldPriceEntity?,
        previous: GoldPriceEntity?,
        snapshot: LiveMarketSnapshot?,
        cachedAi: CachedAiTrend?
    ): GoldPriceExpandedWidgetUiState {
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

        val (aiBadge, aiDir, aiDetail) = if (cachedAi != null) {
            val shortDir = when (cachedAi.direction) {
                TrendDirection.BULLISH.tagEn -> "صاعد ↑ ${cachedAi.confidencePercent}%"
                TrendDirection.BEARISH.tagEn -> "هابط ↓ ${cachedAi.confidencePercent}%"
                else -> "محايد ${cachedAi.confidencePercent}%"
            }
            val srPart = if (cachedAi.support > 0 && cachedAi.resistance > 0) {
                " · S ${String.format(Locale.US, "%.0f", cachedAi.support)} / R ${String.format(Locale.US, "%.0f", cachedAi.resistance)}"
            } else {
                ""
            }
            Triple(
                shortDir,
                cachedAi.direction,
                "ذكاء داخلي: ${cachedAi.directionLabel.ifBlank { cachedAi.direction }}$srPart"
            )
        } else {
            Triple("AI —", "NEUTRAL", "افتح التطبيق لتوليد التوقع الداخلي المجاني")
        }

        val ts = latest?.timestamp ?: snapshot?.lastPollAt?.takeIf { it > 0L }
        val updatedAtText = ts?.let {
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(it))
        } ?: "—"

        return GoldPriceExpandedWidgetUiState(
            symbolLabel = "XAU/USDT · PRO",
            priceText = priceText,
            changeText = changeText,
            changeDirection = changeDirection,
            tickDeltaText = tickDeltaText,
            tickDeltaUp = tickDeltaUp,
            aiBadgeText = aiBadge,
            aiDirectionTag = aiDir,
            aiForecastDetail = aiDetail,
            updatedAtText = updatedAtText
        )
    }
}

class GoldPriceExpandedWidgetProvider : AppWidgetProvider() {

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
                pushRoomStateToWidgets(appContext, appWidgetManager, appWidgetIds)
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
        if (intent.action == ACTION_REFRESH_EXPANDED_WIDGET) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, GoldPriceExpandedWidgetProvider::class.java))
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
        const val ACTION_REFRESH_EXPANDED_WIDGET = "com.example.widget.ACTION_REFRESH_EXPANDED_GOLD_WIDGET"

        suspend fun updateAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, GoldPriceExpandedWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                pushRoomStateToWidgets(appContext, manager, ids)
            }
        }

        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val appWidgetManager = AppWidgetManager.getInstance(context)
            if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context, GoldPriceExpandedWidgetProvider::class.java)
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
            val repo = (context.applicationContext as? GoldScalpApp)?.repository
            val historyDesc = repo?.getPriceHistoryOnce("XAU_USDT").orEmpty()
            val latest = historyDesc.firstOrNull()
            val previous = historyDesc.getOrNull(1)
            val snapshot = repo?.snapshot?.value
            val cachedAi = AiTrendCache.read(context)
            val chartBitmap = WidgetMiniChartRenderer.renderBitmap(
                chronologicalPrices = historyDesc.take(40).sortedBy { it.timestamp }
            )

            val state = GoldPriceExpandedWidgetFormatter.formatState(
                latest = latest,
                previous = previous,
                snapshot = snapshot,
                cachedAi = cachedAi
            )

            for (widgetId in appWidgetIds) {
                val views = buildRemoteViews(context, state, chartBitmap)
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }

        fun buildRemoteViews(
            context: Context,
            state: GoldPriceExpandedWidgetUiState,
            chartBitmap: Bitmap
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_gold_price_expanded)
            views.setTextViewText(R.id.widget_exp_symbol, state.symbolLabel)
            views.setTextViewText(R.id.widget_exp_price_text, state.priceText)
            views.setTextViewText(R.id.widget_exp_change_badge, state.changeText)
            views.setTextViewText(R.id.widget_exp_tick_delta, state.tickDeltaText)
            views.setTextViewText(R.id.widget_exp_ai_badge, state.aiBadgeText)
            views.setTextViewText(R.id.widget_exp_ai_forecast_detail, state.aiForecastDetail)
            views.setTextViewText(R.id.widget_exp_updated_at, state.updatedAtText)
            views.setImageViewBitmap(R.id.widget_exp_chart_image, chartBitmap)

            val changeBg = when {
                state.changeDirection > 0 -> R.drawable.widget_pill_up
                state.changeDirection < 0 -> R.drawable.widget_pill_down
                else -> R.drawable.widget_pill_neutral
            }
            val changeTextColor = when {
                state.changeDirection > 0 -> 0xFF3FB950.toInt()
                state.changeDirection < 0 -> 0xFFF85149.toInt()
                else -> 0xFFE6EDF3.toInt()
            }
            views.setInt(R.id.widget_exp_change_badge, "setBackgroundResource", changeBg)
            views.setTextColor(R.id.widget_exp_change_badge, changeTextColor)

            val aiBg = when (state.aiDirectionTag) {
                TrendDirection.BULLISH.tagEn -> R.drawable.widget_pill_up
                TrendDirection.BEARISH.tagEn -> R.drawable.widget_pill_down
                else -> R.drawable.widget_pill_neutral
            }
            val aiColor = when (state.aiDirectionTag) {
                TrendDirection.BULLISH.tagEn -> 0xFF3FB950.toInt()
                TrendDirection.BEARISH.tagEn -> 0xFFF85149.toInt()
                else -> 0xFF58A6FF.toInt()
            }
            views.setInt(R.id.widget_exp_ai_badge, "setBackgroundResource", aiBg)
            views.setTextColor(R.id.widget_exp_ai_badge, aiColor)

            views.setTextColor(
                R.id.widget_exp_tick_delta,
                if (state.tickDeltaUp) 0xFF3FB950.toInt() else 0xFFF85149.toInt()
            )

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, "RADAR")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                4215,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_exp_root, openPending)

            val refreshIntent = Intent(context, GoldPriceExpandedWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_EXPANDED_WIDGET
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                4216,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_exp_refresh_button, refreshPending)

            return views
        }
    }
}

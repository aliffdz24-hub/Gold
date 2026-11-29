package com.example.service

import com.example.ai.RoomVolatilityStats
import com.example.data.local.GoldPriceEntity
import com.example.data.remote.TelegramClient
import com.example.data.remote.TelegramSendResult
import com.example.engine.EngineSettings
import com.example.engine.LiveMarketSnapshot
import com.example.engine.VolatilitySpikeResult
import com.example.engine.VolatilityWindowDetector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class VolatilityAlertPayload(
    val symbol: String,
    val triggered: Boolean,
    val severityLabel: String,
    val swingPercent: Double,
    val thresholdPercent: Double,
    val currentPrice: Double,
    val htmlMessage: String,
    val notificationTitle: String,
    val notificationBody: String
)

/**
 * Dedicated Telegram Bot integration and formatting service for XAU/USDT
 * price volatility alerts backed by live app state and Room price history.
 */
class TelegramVolatilityAlertService(
    private val telegramClient: TelegramClient = TelegramClient()
) {

    fun buildAutomatedVolatilityPayload(
        spike: VolatilitySpikeResult,
        snapshot: LiveMarketSnapshot?,
        dailyStats: RoomVolatilityStats? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): VolatilityAlertPayload {
        val cleanSymbol = spike.symbol.trim().ifBlank { "XAU_USDT" }
        val displayPair = cleanSymbol.replace('_', '/')
        val dirBadge = when (spike.direction) {
            "UP" -> "📈 تسارع صاعد حاد"
            "DOWN" -> "📉 هبوط حاد"
            else -> "⚡ تذبذب سريع"
        }
        val severityLabel = when {
            spike.swingPercent >= spike.thresholdPercent * 2.0 -> "تقلب عنيف جداً (EXTREME)"
            spike.swingPercent >= spike.thresholdPercent * 1.35 -> "تقلب حاد (HIGH)"
            spike.triggered -> "تجاوز العتبة (ALERT)"
            else -> "ضمن النطاق (NORMAL)"
        }

        val currStr = fmtPrice(spike.currentPrice)
        val lowStr = fmtPrice(spike.minPrice)
        val highStr = fmtPrice(spike.maxPrice)
        val swingStr = fmtPct(spike.swingPercent)
        val netStr = String.format(Locale.US, "%+.2f", spike.netChangePercent)
        val threshStr = fmtPct(spike.thresholdPercent)
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))

        val lines = mutableListOf(
            "⚠️ <b>تنبيه تقلب ${esc(displayPair)} (${spike.windowMinutes} دقائق)</b>",
            "$dirBadge · <b>${esc(severityLabel)}</b>",
            "━━━━━━━━━━━━━━━",
            "🌊 مدى الحركة (${spike.windowMinutes}د): <b>$swingStr%</b> (العتبة: $threshStr%)",
            "📊 الصافي خلال النافذة: <b>$netStr%</b> (${spike.sampleCount} قراءة)",
            "💰 السعر الحالي: <b>$currStr</b>",
            "📐 النطاق السعري: $lowStr ← $highStr"
        )

        snapshot?.let { snap ->
            val contextParts = mutableListOf<String>()
            snap.regime?.type?.let { contextParts.add("النظام: ${esc(it)}") }
            snap.bias15?.let { contextParts.add("15m: ${esc(it)}") }
            snap.rsi1m?.let { contextParts.add("RSI: ${String.format(Locale.US, "%.1f", it)}") }
            if (contextParts.isNotEmpty()) {
                lines.add("🧭 سياق السوق: ${contextParts.joinToString(" · ")}")
            }
            snap.session?.name?.takeIf { it.isNotBlank() }?.let { sessionName ->
                lines.add("🕒 الجلسة: ${esc(sessionName)} · CVD: ${String.format(Locale.US, "%.1f", snap.flow.cvd)}")
            }
        }

        dailyStats?.let { stats ->
            lines.add(
                "📊 ملخص الجلسة (24س): مدى ${fmtPrice(stats.rangeUsd)}$ (${fmtPct(stats.rangePercent)}%) · انحراف ${fmtPrice(stats.stdDevUsd)}$"
            )
        }

        lines.add("⏱️ التوقيت: $timeStr · التهدئة التلقائية: ${spike.windowMinutes} دقائق")

        val html = lines.joinToString("\n")
        val notifTitle = "⚠️ تقلب مرتفع $displayPair ($swingStr% في ${spike.windowMinutes}د)"
        val notifBody = "السعر الحالي $currStr · النطاق $lowStr–$highStr · تجاوز عتبة $threshStr%"

        return VolatilityAlertPayload(
            symbol = cleanSymbol,
            triggered = spike.triggered,
            severityLabel = severityLabel,
            swingPercent = spike.swingPercent,
            thresholdPercent = spike.thresholdPercent,
            currentPrice = spike.currentPrice,
            htmlMessage = html,
            notificationTitle = notifTitle,
            notificationBody = notifBody
        )
    }

    fun buildLiveMarketVolatilityPayload(
        symbol: String,
        recentPrices: List<GoldPriceEntity>,
        snapshot: LiveMarketSnapshot?,
        settings: EngineSettings,
        dailyStats: RoomVolatilityStats? = null,
        nowMs: Long = System.currentTimeMillis()
    ): VolatilityAlertPayload? {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val latestPrice = snapshot?.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: recentPrices.maxByOrNull { it.timestamp }?.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: return null

        val threshold = settings.volatilityThresholdPercent.coerceAtLeast(0.05)
        val evaluated = VolatilityWindowDetector.evaluate(
            recentPrices = recentPrices,
            symbol = cleanSymbol,
            currentPrice = latestPrice,
            thresholdPercent = threshold,
            nowMs = nowMs
        )

        if (evaluated.triggered) {
            return buildAutomatedVolatilityPayload(
                spike = evaluated,
                snapshot = snapshot,
                dailyStats = dailyStats,
                timestampMs = nowMs
            )
        }

        val displayPair = cleanSymbol.replace('_', '/')
        val currStr = fmtPrice(evaluated.currentPrice)
        val lowStr = fmtPrice(evaluated.minPrice)
        val highStr = fmtPrice(evaluated.maxPrice)
        val swingStr = fmtPct(evaluated.swingPercent)
        val threshStr = fmtPct(evaluated.thresholdPercent)
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(nowMs))
        val monitoringBadge = if (settings.volatilityAlertEnabled) "🟢 المراقبة التلقائية مفعّلة" else "⏸️ المراقبة التلقائية متوقفة"

        val lines = mutableListOf(
            "📡 <b>تقرير تقلب ${esc(displayPair)} الفوري من التطبيق</b>",
            monitoringBadge,
            "━━━━━━━━━━━━━━━",
            "💰 السعر الحالي: <b>$currStr</b>",
            "🌊 التقلب (آخر ${evaluated.windowMinutes}د): <b>$swingStr%</b> / العتبة: <b>$threshStr%</b>",
            "📐 نطاق 5 دقائق: $lowStr ← $highStr (${evaluated.sampleCount} قراءة)"
        )

        snapshot?.let { snap ->
            val parts = mutableListOf<String>()
            snap.regime?.type?.let { parts.add("النظام: ${esc(it)}") }
            snap.bias15?.let { parts.add("15m: ${esc(it)}") }
            snap.rsi1m?.let { parts.add("RSI: ${String.format(Locale.US, "%.1f", it)}") }
            if (parts.isNotEmpty()) {
                lines.add("🧭 المؤشرات الحية: ${parts.joinToString(" · ")}")
            }
        }

        dailyStats?.let { stats ->
            lines.add(
                "📊 ملخص الجلسة (${stats.sampleCount} قراءة): أدنى ${fmtPrice(stats.lowPrice)} · أعلى ${fmtPrice(stats.highPrice)} · مدى ${fmtPct(stats.rangePercent)}%"
            )
        }

        lines.add("⏱️ تم الإرسال من بيانات التطبيق الحالية · $timeStr")

        return VolatilityAlertPayload(
            symbol = cleanSymbol,
            triggered = false,
            severityLabel = "تحديث تقلب فوري (${fmtPct(evaluated.swingPercent)}%)",
            swingPercent = evaluated.swingPercent,
            thresholdPercent = evaluated.thresholdPercent,
            currentPrice = evaluated.currentPrice,
            htmlMessage = lines.joinToString("\n"),
            notificationTitle = "📡 حالة تقلب $displayPair ($swingStr%)",
            notificationBody = "السعر $currStr · العتبة المضبوطة $threshStr%"
        )
    }

    suspend fun dispatchAutomatedVolatilityAlert(
        spike: VolatilitySpikeResult,
        snapshot: LiveMarketSnapshot?,
        settings: EngineSettings,
        dailyStats: RoomVolatilityStats? = null
    ): Pair<VolatilityAlertPayload, TelegramSendResult> {
        val payload = buildAutomatedVolatilityPayload(
            spike = spike,
            snapshot = snapshot,
            dailyStats = dailyStats
        )
        if (!settings.telegramEnabled) {
            return payload to TelegramSendResult(ok = false, skipped = true, error = "TELEGRAM_DISABLED")
        }
        val result = telegramClient.sendMessage(
            botToken = settings.telegramBotToken,
            chatId = settings.telegramChatId,
            htmlText = payload.htmlMessage
        )
        return payload to result
    }

    suspend fun sendCurrentAppVolatilitySnapshot(
        symbol: String,
        recentPrices: List<GoldPriceEntity>,
        snapshot: LiveMarketSnapshot?,
        settings: EngineSettings,
        dailyStats: RoomVolatilityStats? = null
    ): TelegramSendResult {
        val payload = buildLiveMarketVolatilityPayload(
            symbol = symbol,
            recentPrices = recentPrices,
            snapshot = snapshot,
            settings = settings,
            dailyStats = dailyStats
        ) ?: return TelegramSendResult(ok = false, error = "NO_LIVE_PRICE_DATA")

        if (settings.telegramBotToken.isBlank() || settings.telegramChatId.isBlank()) {
            return TelegramSendResult(ok = false, error = "TELEGRAM_NOT_CONFIGURED")
        }
        return telegramClient.sendMessage(
            botToken = settings.telegramBotToken,
            chatId = settings.telegramChatId,
            htmlText = payload.htmlMessage
        )
    }

    private fun esc(text: Any?): String {
        return (text?.toString() ?: "")
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun fmtPrice(v: Double): String =
        if (abs(v).isFinite()) String.format(Locale.US, "%.2f", v) else "—"

    private fun fmtPct(v: Double): String =
        if (v.isFinite()) String.format(Locale.US, "%.2f", v) else "0.00"
}

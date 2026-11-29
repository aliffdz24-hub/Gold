package com.example.engine

import java.util.Locale

data class TimeframeStatus(
    val timeframeLabel: String,
    val direction: String, // "BULLISH", "BEARISH", "NEUTRAL"
    val rsi: Double?,
    val emaFast: Double?,
    val closePrice: Double?,
    val changePercent: Double?,
    val candleCount: Int
)

data class MultiTimeframeSnapshot(
    val rows: List<TimeframeStatus>,
    val confluenceScore: Int, // 0..100
    val bullishCount: Int,
    val bearishCount: Int,
    val overallBias: String // "BULLISH", "BEARISH", "NEUTRAL"
)

object MultiTimeframeEngine {

    fun compute(
        analysis: AnalysisEngine,
        candles1m: List<Candle>,
        candles5m: List<Candle>,
        candles15m: List<Candle>,
        candles1h: List<Candle>
    ): MultiTimeframeSnapshot {
        val rows = listOf(
            evaluateTimeframe("1m", candles1m, analysis),
            evaluateTimeframe("5m", candles5m, analysis),
            evaluateTimeframe("15m", candles15m, analysis),
            evaluateTimeframe("1H", candles1h, analysis)
        )

        val valid = rows.filter { it.candleCount >= 5 }
        val bullish = valid.count { it.direction == "BULLISH" }
        val bearish = valid.count { it.direction == "BEARISH" }
        val totalValid = valid.size.coerceAtLeast(1)

        val (bias, aligned) = when {
            bullish > bearish -> "BULLISH" to bullish
            bearish > bullish -> "BEARISH" to bearish
            else -> "NEUTRAL" to maxOf(bullish, bearish)
        }
        val confluence = if (valid.isEmpty()) 0 else ((aligned.toDouble() / totalValid.toDouble()) * 100.0).toInt().coerceIn(0, 100)

        return MultiTimeframeSnapshot(
            rows = rows,
            confluenceScore = confluence,
            bullishCount = bullish,
            bearishCount = bearish,
            overallBias = bias
        )
    }

    private fun evaluateTimeframe(
        label: String,
        candles: List<Candle>,
        analysis: AnalysisEngine
    ): TimeframeStatus {
        if (candles.size < 5) {
            return TimeframeStatus(
                timeframeLabel = label,
                direction = "NEUTRAL",
                rsi = null,
                emaFast = null,
                closePrice = candles.lastOrNull()?.c,
                changePercent = null,
                candleCount = candles.size
            )
        }

        val closes = candles.map { it.c }
        val lastClose = closes.last()
        val lookbackIdx = (closes.size - 12).coerceAtLeast(0)
        val refClose = closes[lookbackIdx]
        val changePct = if (refClose > 0.0) ((lastClose - refClose) / refClose) * 100.0 else 0.0

        val emaPeriod = minOf(21, closes.size)
        val ema21 = analysis.emaLast(closes, emaPeriod)
        val rsi14 = if (closes.size >= 16) analysis.rsiSeries(closes, 14).lastOrNull() else null

        var score = 0
        if (ema21 != null) {
            if (lastClose > ema21 * 1.0002) score += 1
            else if (lastClose < ema21 * 0.9998) score -= 1
        }
        if (rsi14 != null) {
            if (rsi14 >= 53.0) score += 1
            else if (rsi14 <= 47.0) score -= 1
        }
        if (changePct >= 0.03) score += 1
        else if (changePct <= -0.03) score -= 1

        val dir = when {
            score >= 1 -> "BULLISH"
            score <= -1 -> "BEARISH"
            else -> "NEUTRAL"
        }

        return TimeframeStatus(
            timeframeLabel = label,
            direction = dir,
            rsi = rsi14,
            emaFast = ema21,
            closePrice = lastClose,
            changePercent = changePct,
            candleCount = candles.size
        )
    }

    fun formatStrategyName(raw: String): String = raw.replace('_', ' ').uppercase(Locale.US)
}

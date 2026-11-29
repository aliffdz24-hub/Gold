package com.example.engine

import com.example.data.local.GoldPriceEntity

data class VolatilitySpikeResult(
    val symbol: String,
    val triggered: Boolean,
    val currentPrice: Double,
    val minPrice: Double,
    val maxPrice: Double,
    val baselinePrice: Double,
    val swingPercent: Double,
    val netChangePercent: Double,
    val thresholdPercent: Double,
    val direction: String,
    val sampleCount: Int,
    val windowMinutes: Int
)

object VolatilityWindowDetector {
    const val DEFAULT_WINDOW_MS = 5L * 60_000L

    fun evaluate(
        recentPrices: List<GoldPriceEntity>,
        symbol: String,
        currentPrice: Double,
        thresholdPercent: Double,
        nowMs: Long = System.currentTimeMillis(),
        windowMs: Long = DEFAULT_WINDOW_MS
    ): VolatilitySpikeResult {
        val windowMinutes = (windowMs / 60_000L).toInt().coerceAtLeast(1)
        if (!currentPrice.isFinite() || currentPrice <= 0.0 || !thresholdPercent.isFinite() || thresholdPercent <= 0.0) {
            return VolatilitySpikeResult(
                symbol = symbol,
                triggered = false,
                currentPrice = currentPrice,
                minPrice = currentPrice,
                maxPrice = currentPrice,
                baselinePrice = currentPrice,
                swingPercent = 0.0,
                netChangePercent = 0.0,
                thresholdPercent = thresholdPercent,
                direction = "FLAT",
                sampleCount = 0,
                windowMinutes = windowMinutes
            )
        }

        val cutoff = nowMs - windowMs
        val chronological = recentPrices
            .filter { it.timestamp in cutoff..nowMs && it.price.isFinite() && it.price > 0.0 }
            .sortedBy { it.timestamp }
            .toMutableList()

        val lastRecorded = chronological.lastOrNull()
        if (lastRecorded == null || lastRecorded.timestamp < nowMs || lastRecorded.price != currentPrice) {
            chronological.add(GoldPriceEntity(symbol = symbol, price = currentPrice, timestamp = nowMs))
        }

        if (chronological.size < 2) {
            return VolatilitySpikeResult(
                symbol = symbol,
                triggered = false,
                currentPrice = currentPrice,
                minPrice = currentPrice,
                maxPrice = currentPrice,
                baselinePrice = currentPrice,
                swingPercent = 0.0,
                netChangePercent = 0.0,
                thresholdPercent = thresholdPercent,
                direction = "FLAT",
                sampleCount = chronological.size,
                windowMinutes = windowMinutes
            )
        }

        val minP = chronological.minOf { it.price }
        val maxP = chronological.maxOf { it.price }
        val baselineP = chronological.first().price
        val swingPct = if (minP > 0.0) ((maxP - minP) / minP) * 100.0 else 0.0
        val netPct = if (baselineP > 0.0) ((currentPrice - baselineP) / baselineP) * 100.0 else 0.0
        val direction = when {
            currentPrice > baselineP -> "UP"
            currentPrice < baselineP -> "DOWN"
            else -> "FLAT"
        }

        return VolatilitySpikeResult(
            symbol = symbol,
            triggered = swingPct >= thresholdPercent,
            currentPrice = currentPrice,
            minPrice = minP,
            maxPrice = maxP,
            baselinePrice = baselineP,
            swingPercent = swingPct,
            netChangePercent = netPct,
            thresholdPercent = thresholdPercent,
            direction = direction,
            sampleCount = chronological.size,
            windowMinutes = windowMinutes
        )
    }
}

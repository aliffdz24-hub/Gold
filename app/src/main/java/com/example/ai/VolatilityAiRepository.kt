package com.example.ai

import com.example.data.local.GoldPriceEntity
import com.example.engine.Candle
import com.example.engine.LiveMarketSnapshot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

data class RoomVolatilityStats(
    val symbol: String,
    val sampleCount: Int,
    val periodStartMs: Long,
    val periodEndMs: Long,
    val openPrice: Double,
    val closePrice: Double,
    val highPrice: Double,
    val lowPrice: Double,
    val rangeUsd: Double,
    val rangePercent: Double,
    val stdDevUsd: Double,
    val avgTickMoveUsd: Double,
    val netChangePercent: Double
)

data class DailyVolatilityReport(
    val title: String,
    val volatilityRating: String,
    val summaryBody: String,
    val keyLevelsNote: String,
    val riskGuidance: String,
    val isSampleResponse: Boolean = false,
    val generatedAtMs: Long = System.currentTimeMillis(),
    val sentimentScore: Int = 50,
    val sentimentLabel: String = "محايد (Neutral)",
    val sentimentDrivers: String = ""
)

interface VolatilityAiRepository {
    val isPlaceholderMode: Boolean
    suspend fun generateDailyVolatilityReport(
        stats: RoomVolatilityStats?,
        snapshot: LiveMarketSnapshot? = null,
        candles1m: List<Candle> = emptyList()
    ): DailyVolatilityReport
}

object RoomVolatilityCalculator {
    fun compute(
        historyChronological: List<GoldPriceEntity>,
        symbol: String = "XAU_USDT",
        windowMs: Long = 24L * 3600_000L,
        nowMs: Long = System.currentTimeMillis()
    ): RoomVolatilityStats? {
        if (historyChronological.isEmpty()) return null
        val cutoff = nowMs - windowMs
        val dayPoints = historyChronological.filter { it.timestamp >= cutoff }
        val activePoints = (if (dayPoints.size >= 2) dayPoints else historyChronological)
            .sortedBy { it.timestamp }

        val openP = activePoints.first().price
        val closeP = activePoints.last().price
        val highP = activePoints.maxOf { p -> maxOf(p.price, p.high24h ?: p.price) }
        val lowP = activePoints.minOf { p -> minOf(p.price, p.low24h ?: p.price) }
        val rangeUsd = (highP - lowP).coerceAtLeast(0.0)
        val rangePct = if (openP > 0.0) (rangeUsd / openP) * 100.0 else 0.0
        val netChangePct = if (openP > 0.0) ((closeP - openP) / openP) * 100.0 else 0.0

        val mean = activePoints.sumOf { it.price } / activePoints.size.toDouble()
        val variance = activePoints.sumOf { p ->
            val diff = p.price - mean
            diff * diff
        } / activePoints.size.toDouble()
        val stdDev = sqrt(variance)

        val avgTickMove = if (activePoints.size >= 2) {
            var sumMoves = 0.0
            for (i in 1 until activePoints.size) {
                sumMoves += abs(activePoints[i].price - activePoints[i - 1].price)
            }
            sumMoves / (activePoints.size - 1).toDouble()
        } else {
            0.0
        }

        return RoomVolatilityStats(
            symbol = symbol,
            sampleCount = activePoints.size,
            periodStartMs = activePoints.first().timestamp,
            periodEndMs = activePoints.last().timestamp,
            openPrice = openP,
            closePrice = closeP,
            highPrice = highP,
            lowPrice = lowP,
            rangeUsd = rangeUsd,
            rangePercent = rangePct,
            stdDevUsd = stdDev,
            avgTickMoveUsd = avgTickMove,
            netChangePercent = netChangePct
        )
    }
}

class InternalVolatilityAiRepository : VolatilityAiRepository {
    override val isPlaceholderMode: Boolean = false

    override suspend fun generateDailyVolatilityReport(
        stats: RoomVolatilityStats?,
        snapshot: LiveMarketSnapshot?,
        candles1m: List<Candle>
    ): DailyVolatilityReport {
        if (stats == null && snapshot?.price == null && candles1m.isEmpty()) {
            throw IllegalStateException("لا توجد قراءات حية كافية لزوج XAU_USDT بعد — انتظر جلب الشموع من MEXC.")
        }
        return InternalGoldAiEngine.analyzeDailyVolatility(stats, snapshot, candles1m)
    }
}

package com.example.ai

import com.example.data.local.GoldPriceEntity
import com.example.engine.Candle
import com.example.engine.LiveMarketSnapshot
import com.example.engine.MultiTimeframeSnapshot
import kotlin.math.roundToInt

enum class TrendDirection(val labelAr: String, val tagEn: String) {
    BULLISH("صاعد", "BULLISH"),
    BEARISH("هابط", "BEARISH"),
    NEUTRAL("محايد", "NEUTRAL")
}

data class TrendSeriesSample(
    val timestampMs: Long,
    val price: Double
)

data class RoomTrendSeriesInput(
    val symbol: String,
    val sampleCount: Int,
    val earliestPrice: Double,
    val latestPrice: Double,
    val minPrice: Double,
    val maxPrice: Double,
    val changePercent: Double,
    val recentHalfChangePercent: Double,
    val smaShort: Double,
    val smaLong: Double,
    val smaSpreadUsd: Double,
    val higherHighsCount: Int,
    val lowerLowsCount: Int,
    val sampledTimeline: List<TrendSeriesSample>
)

data class TrendPredictionResult(
    val direction: TrendDirection,
    val directionLabel: String,
    val confidencePercent: Int,
    val horizonLabel: String,
    val projectedSupport: Double,
    val projectedResistance: Double,
    val keyCatalyst: String,
    val rationale: String,
    val sampleCountUsed: Int,
    val generatedAtMs: Long = System.currentTimeMillis()
)

interface TrendPredictionRepository {
    suspend fun predictTrend(
        input: RoomTrendSeriesInput?,
        snapshot: LiveMarketSnapshot? = null,
        candles1m: List<Candle> = emptyList(),
        multiTimeframe: MultiTimeframeSnapshot? = null
    ): TrendPredictionResult
}

object RoomTrendInputBuilder {
    fun build(
        historyChronological: List<GoldPriceEntity>,
        symbol: String = "XAU_USDT",
        maxTimelineSamples: Int = 20
    ): RoomTrendSeriesInput? {
        if (historyChronological.size < 2) return null
        val sorted = historyChronological.sortedBy { it.timestamp }
        val earliest = sorted.first().price
        val latest = sorted.last().price
        val minP = sorted.minOf { it.price }
        val maxP = sorted.maxOf { it.price }
        val changePct = if (earliest > 0.0) ((latest - earliest) / earliest) * 100.0 else 0.0

        val midIndex = sorted.size / 2
        val midPrice = sorted[midIndex].price
        val recentHalfChangePct = if (midPrice > 0.0) ((latest - midPrice) / midPrice) * 100.0 else 0.0

        val shortSlice = sorted.takeLast(minOf(10, sorted.size))
        val longSlice = sorted.takeLast(minOf(40, sorted.size))
        val smaShort = shortSlice.sumOf { it.price } / shortSlice.size.toDouble()
        val smaLong = longSlice.sumOf { it.price } / longSlice.size.toDouble()

        var higherHighs = 0
        var lowerLows = 0
        for (i in 1 until sorted.size) {
            if (sorted[i].price > sorted[i - 1].price) higherHighs++
            else if (sorted[i].price < sorted[i - 1].price) lowerLows++
        }

        val sampled = if (sorted.size <= maxTimelineSamples) {
            sorted.map { TrendSeriesSample(it.timestamp, it.price) }
        } else {
            val step = (sorted.size - 1).toDouble() / (maxTimelineSamples - 1).toDouble()
            (0 until maxTimelineSamples).map { idx ->
                val targetIdx = (idx * step).roundToInt().coerceIn(0, sorted.lastIndex)
                TrendSeriesSample(sorted[targetIdx].timestamp, sorted[targetIdx].price)
            }
        }

        return RoomTrendSeriesInput(
            symbol = symbol,
            sampleCount = sorted.size,
            earliestPrice = earliest,
            latestPrice = latest,
            minPrice = minP,
            maxPrice = maxP,
            changePercent = changePct,
            recentHalfChangePercent = recentHalfChangePct,
            smaShort = smaShort,
            smaLong = smaLong,
            smaSpreadUsd = smaShort - smaLong,
            higherHighsCount = higherHighs,
            lowerLowsCount = lowerLows,
            sampledTimeline = sampled
        )
    }
}

class InternalTrendPredictionRepository : TrendPredictionRepository {
    override suspend fun predictTrend(
        input: RoomTrendSeriesInput?,
        snapshot: LiveMarketSnapshot?,
        candles1m: List<Candle>,
        multiTimeframe: MultiTimeframeSnapshot?
    ): TrendPredictionResult {
        return InternalGoldAiEngine.predictTrend(
            input = input,
            snapshot = snapshot,
            candles1m = candles1m,
            multiTimeframe = multiTimeframe
        )
    }
}

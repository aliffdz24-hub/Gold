package com.example.engine

data class Candle(
    val t: Long,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double
)

data class TradeDeal(
    val t: Long,
    val price: Double,
    val qty: Double,
    val side: String, // "buy" or "sell"
    val id: String? = null
)

data class FlowPoint(
    val t: Long,
    val cvd: Double
)

data class FlowSnapshot(
    val cvd: Double = 0.0,
    val cvdSeries: List<FlowPoint> = emptyList(),
    val deltaSeries: List<Double> = emptyList(),
    val lastDelta: Double = 0.0,
    val closedLastDelta: Double = 0.0,
    val buyVolume: Double = 0.0,
    val sellVolume: Double = 0.0,
    val buyPressure: Double? = null,
    val sellPressure: Double? = null,
    val buyVolumeWindow: Double = 0.0,
    val sellVolumeWindow: Double = 0.0,
    val buyPressureWindow: Double? = null,
    val sellPressureWindow: Double? = null,
    val currentMinuteBuy: Double = 0.0,
    val currentMinuteSell: Double = 0.0,
    val tradeCount: Int = 0,
    val lastTradeAt: Long = 0L
)

data class VolumeProfileResult(
    val poc: Double,
    val vah: Double,
    val valPrice: Double,
    val min: Double,
    val max: Double,
    val step: Double,
    val totalVolume: Double,
    val hvn: List<Double>,
    val lvn: List<Double>,
    val candleCount: Int
)

data class SwingPoint(
    val index: Int,
    val t: Long,
    val price: Double
)

data class SwingPoints(
    val highs: List<SwingPoint>,
    val lows: List<SwingPoint>
)

data class MarketRegime(
    val type: String, // "trend", "range", "volatile", "dead", "unknown"
    val direction: String?, // "LONG", "SHORT", null
    val adx: Double?,
    val atrPercentile: Int?,
    val atr: Double?,
    val atrRatio: Double? = null,
    val ema200: Double? = null
)

data class CvdCheckResult(
    val confirmed: Boolean,
    val strength: Int,
    val hardReject: Boolean,
    val reason: String,
    val slope: Double? = null,
    val deltaSum: Double? = null,
    val pressure: Double? = null,
    val divergence: Boolean = false,
    val cvdValue: Double? = null
)

data class ZonedParts(
    val dateKey: String,
    val minutes: Int
)

data class SessionInfo(
    val name: String,
    val adjustment: Int,
    val isLondon: Boolean,
    val isNY: Boolean,
    val london: ZonedParts,
    val ny: ZonedParts
)

data class ScoreContext(
    val baseScore: Int,
    val strategy: String,
    val direction: String,
    val reasons: List<String>,
    val trendAligned: Boolean? = null,
    val flowStrength: Int? = null,
    val momentum: Int? = null,
    val sessionAdjustment: Int = 0,
    val volatilityOk: Boolean? = null,
    val vpConfluence: Boolean = false,
    val riskQuality: Int? = null,
    val minScore: Int = 90
)

data class ScoreResult(
    val score: Int,
    val passed: Boolean,
    val minScore: Int,
    val components: Map<String, Int>,
    val reasons: List<String>
)

data class AnalystReview(
    val verdict: String, // "APPROVE" or "VETO"
    val confidence: Int,
    val hardVeto: String?,
    val notes: List<String>
)

data class ScalpSignal(
    val id: String,
    val symbol: String,
    val strategy: String,
    val direction: String,
    val side: String,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val takeProfit: Double,
    val tp1Source: String,
    val risk: Double,
    val riskReward: Double,
    val score: Int,
    val scoreComponents: Map<String, Int>,
    val reasons: List<String>,
    val session: String,
    val ttlMs: Long,
    val ttlSeconds: Int,
    val createdAt: Long,
    val expiresAt: Long,
    val version: String,
    val takeProfit3: Double = 0.0,
    val atr: Double? = null,
    val volumeProfile: VolumeProfileResult? = null,
    val cvdStrength: Int? = null,
    val cvdDivergence: Boolean = false,
    val regime: String? = null,
    val bias15: String? = null,
    val analyst: AnalystReview? = null
) {
    fun effectiveTp3(): Double {
        if (takeProfit3 > 0.0) return takeProfit3
        val step = kotlin.math.max(risk, kotlin.math.abs(takeProfit - entry) * 0.5)
        return if (direction == "LONG") takeProfit + step else takeProfit - step
    }
}

data class WatchlistRejection(
    val at: Long,
    val strategy: String,
    val direction: String,
    val price: Double,
    val reason: String,
    val strength: Int
)

data class StrategyToggles(
    val goldPrime: Boolean = true,
    val sessionORB: Boolean = true,
    val trendPullback: Boolean = true,
    val meanReversion: Boolean = true,
    val asianSweep: Boolean = true,
    val smc: Boolean = true
)

data class EngineSettings(
    val enabled: Boolean = true,
    val symbol: String = "XAU_USDT",
    val telegramEnabled: Boolean = false,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val minScore: Int = 90,
    val ttlSeconds: Int = 150,
    val riskReward: Double = 2.0,
    val maxSignalsPerHour: Int = 6,
    val soundEnabled: Boolean = true,
    val strategies: StrategyToggles = StrategyToggles(),
    val serverAutoStart: Boolean = true,
    val httpServerEnabled: Boolean = true,
    val httpPort: Int = 8765,
    val pollIntervalSec: Int = 1,
    val volatilityAlertEnabled: Boolean = true,
    val volatilityThresholdPercent: Double = 0.50,
    val darkThemeEnabled: Boolean = true,
    val genkitFlowUrl: String = ""
)

data class LiveMarketSnapshot(
    val symbol: String = "XAU_USDT",
    val price: Double? = null,
    val rsi1m: Double? = null,
    val atr1m: Double? = null,
    val ema200_5m: Double? = null,
    val regime: MarketRegime? = null,
    val bias15: String? = null,
    val session: SessionInfo? = null,
    val volumeProfile: VolumeProfileResult? = null,
    val flow: FlowSnapshot = FlowSnapshot(),
    val activeSignal: ScalpSignal? = null,
    val lastVeto: Pair<ScalpSignal, AnalystReview>? = null,
    val lastVetoAt: Long = 0L,
    val lastPollAt: Long = 0L,
    val lastError: String? = null,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val httpServerRunning: Boolean = false,
    val httpServerUrl: String? = null,
    val candleCount1m: Int = 0
)

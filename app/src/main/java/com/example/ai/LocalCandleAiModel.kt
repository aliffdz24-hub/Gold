package com.example.ai

import com.example.engine.AnalysisEngine
import com.example.engine.Candle
import com.example.engine.FlowSnapshot
import com.example.engine.VolumeProfileResult
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class CandleTradeAction(val labelAr: String, val tagEn: String) {
    BUY("شراء قوي (BUY)", "BUY"),
    SELL("بيع قوي (SELL)", "SELL"),
    WAIT("ترقب — بدون دخول (WAIT)", "WAIT")
}

data class CandleAiFactorBreakdown(
    val trendScore: Int,
    val patternScore: Int,
    val momentumScore: Int,
    val flowVolumeScore: Int,
    val mtfScore: Int
)

data class CandleAiRecommendation(
    val symbol: String,
    val action: CandleTradeAction,
    val actionLabelAr: String,
    val credibilityScore: Int,
    val isHighCredibility: Boolean,
    val detectedPatternAr: String,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val takeProfit2: Double,
    val takeProfit3: Double,
    val riskRewardRatio: Double,
    val timeframeAlignmentSummary: String,
    val factors: CandleAiFactorBreakdown,
    val rationaleAr: String,
    val candleCountAnalyzed: Int,
    val modelName: String = "XAU-Candle-AI v1 (محلي · بدون API Key)",
    val usesExternalApi: Boolean = false,
    val generatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Lightweight, 100% on-device quantitative AI ensemble model for MEXC XAU/USDT candles.
 * Combines candlestick price-action pattern recognition, multi-EMA trend alignment,
 * RSI momentum/stretch balance, Bollinger Z-score, relative volume & CVD order flow,
 * and multi-timeframe confluence through a calibrated logistic ensemble — requiring
 * ZERO external API keys, tokens, or cloud calls.
 */
object LocalCandleAiModel {

    private const val MIN_ACTIONABLE_CREDIBILITY = 90

    fun analyzeMexcCandles(
        symbol: String = "XAU_USDT",
        candles1m: List<Candle>,
        candles5m: List<Candle> = emptyList(),
        candles15m: List<Candle> = emptyList(),
        candles1h: List<Candle> = emptyList(),
        volumeProfile: VolumeProfileResult? = null,
        flow: FlowSnapshot? = null,
        analysis: AnalysisEngine = AnalysisEngine(),
        nowMs: Long = System.currentTimeMillis()
    ): CandleAiRecommendation {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val totalCandles = candles1m.size + candles5m.size + candles15m.size + candles1h.size

        if (candles1m.size < 20) {
            val lastPrice = candles1m.lastOrNull()?.c ?: 0.0
            return CandleAiRecommendation(
                symbol = cleanSymbol,
                action = CandleTradeAction.WAIT,
                actionLabelAr = CandleTradeAction.WAIT.labelAr,
                credibilityScore = 0,
                isHighCredibility = false,
                detectedPatternAr = "قيد تجميع شموع MEXC",
                entryPrice = lastPrice,
                stopLoss = lastPrice,
                takeProfit1 = lastPrice,
                takeProfit2 = lastPrice,
                takeProfit3 = lastPrice,
                riskRewardRatio = 0.0,
                timeframeAlignmentSummary = "بانتظار 20 شمعة على الأقل (${candles1m.size}/20)",
                factors = CandleAiFactorBreakdown(0, 0, 0, 0, 0),
                rationaleAr = "النموذج المحلي جاهز ويعمل بدون API Key — في انتظار استلام 20 شمعة MEXC على الأقل لتوليد توصية.",
                candleCountAnalyzed = totalCandles,
                usesExternalApi = false,
                generatedAtMs = nowMs
            )
        }

        // Exclude still-forming live tail if we have enough closed candles; keep last price for entry
        val latestPrice = candles1m.last().c
        val closed1m = if (candles1m.size > 22) candles1m.dropLast(1) else candles1m
        val closes1m = closed1m.map { it.c }

        val ema9 = analysis.emaLast(closes1m, 9) ?: latestPrice
        val ema21 = analysis.emaLast(closes1m, 21) ?: latestPrice
        val ema50 = analysis.emaLast(closes1m, min(50, closes1m.size)) ?: ema21
        val rsi1m = analysis.rsiSeries(closes1m, 14).lastOrNull() ?: 50.0
        val atr1m = (analysis.atrLast(closed1m, 14) ?: computeMeanRange(closed1m.takeLast(14))).coerceAtLeast(0.45)

        val (sma20, std20) = computeMeanAndStd(closes1m.takeLast(20))
        val zScore = if (std20 > 1e-6) (latestPrice - sma20) / std20 else 0.0

        val relVolume = computeRelativeVolume(closed1m)
        val pattern = detectCandlestickPattern(closed1m)

        val dir1m = inferTimeframeDirection(closed1m, analysis)
        val dir5m = inferTimeframeDirection(candles5m, analysis)
        val dir15m = inferTimeframeDirection(candles15m, analysis)
        val dir1h = inferTimeframeDirection(candles1h, analysis)

        // Score Bullish & Bearish feature vectors (0..1 per feature)
        val bullTrend = scoreTrendFeature(latestPrice, ema9, ema21, ema50, closed1m, isBull = true)
        val bearTrend = scoreTrendFeature(latestPrice, ema9, ema21, ema50, closed1m, isBull = false)

        val bullPattern = scorePatternFeature(pattern, closed1m.last(), isBull = true)
        val bearPattern = scorePatternFeature(pattern, closed1m.last(), isBull = false)

        val bullMomentum = scoreMomentumFeature(rsi1m, zScore, isBull = true)
        val bearMomentum = scoreMomentumFeature(rsi1m, zScore, isBull = false)

        val bullFlow = scoreFlowAndVolumeFeature(relVolume, flow, volumeProfile, latestPrice, isBull = true)
        val bearFlow = scoreFlowAndVolumeFeature(relVolume, flow, volumeProfile, latestPrice, isBull = false)

        val bullMtf = scoreMtfFeature(dir1m, dir5m, dir15m, dir1h, isBull = true)
        val bearMtf = scoreMtfFeature(dir1m, dir5m, dir15m, dir1h, isBull = false)

        // Calibrated logistic ensemble weights -> 0..100 probability
        val bullProb = logisticEnsemble(bullTrend, bullPattern, bullMomentum, bullFlow, bullMtf, bearTrend)
        val bearProb = logisticEnsemble(bearTrend, bearPattern, bearMomentum, bearFlow, bearMtf, bullTrend)

        val preferBull = bullProb >= bearProb
        val dominantRawScore = if (preferBull) bullProb else bearProb
        val opposingScore = if (preferBull) bearProb else bullProb

        // Penalize indecisive/conflicting setups so random 65-75% noise is suppressed
        val separationPenalty = if (dominantRawScore - opposingScore < 20) 14 else 0
        val credibility = (dominantRawScore - separationPenalty).coerceIn(15, 98)

        val actionableDirection = when {
            credibility >= MIN_ACTIONABLE_CREDIBILITY && preferBull -> CandleTradeAction.BUY
            credibility >= MIN_ACTIONABLE_CREDIBILITY && !preferBull -> CandleTradeAction.SELL
            else -> CandleTradeAction.WAIT
        }

        val dominantFactors = if (preferBull) {
            CandleAiFactorBreakdown(
                trendScore = (bullTrend * 100.0).roundToInt(),
                patternScore = (bullPattern * 100.0).roundToInt(),
                momentumScore = (bullMomentum * 100.0).roundToInt(),
                flowVolumeScore = (bullFlow * 100.0).roundToInt(),
                mtfScore = (bullMtf * 100.0).roundToInt()
            )
        } else {
            CandleAiFactorBreakdown(
                trendScore = (bearTrend * 100.0).roundToInt(),
                patternScore = (bearPattern * 100.0).roundToInt(),
                momentumScore = (bearMomentum * 100.0).roundToInt(),
                flowVolumeScore = (bearFlow * 100.0).roundToInt(),
                mtfScore = (bearMtf * 100.0).roundToInt()
            )
        }

        // ATR-calibrated trade levels (strictly ordered for LONG / SHORT)
        val risk = round2(max(atr1m * 1.45, latestPrice * 0.00075))
        val entry = round2(latestPrice)
        val sl: Double
        val tp1: Double
        val tp2: Double
        val tp3: Double
        if (preferBull) {
            sl = round2(entry - risk)
            tp1 = round2(entry + risk * 1.5)
            tp2 = round2(entry + risk * 2.2)
            tp3 = round2(entry + risk * 3.0)
        } else {
            sl = round2(entry + risk)
            tp1 = round2(entry - risk * 1.5)
            tp2 = round2(entry - risk * 2.2)
            tp3 = round2(entry - risk * 3.0)
        }

        val mtfSummary = listOf(
            "1m" to dir1m,
            "5m" to dir5m,
            "15m" to dir15m,
            "1H" to dir1h
        ).joinToString(" · ") { (tf, d) ->
            val arrow = when (d) {
                1 -> "↑"
                -1 -> "↓"
                else -> "↔"
            }
            "$tf $arrow"
        }

        val patternLabel = pattern.labelAr
        val biasWord = if (preferBull) "صاعد" else "هابط"
        val rationale = buildString {
            append("حلّل النموذج المحلي $totalCandles شمعة MEXC (بدون API Key). ")
            append("النمط المرصود: $patternLabel، ")
            append("مؤشر RSI(1m)=${String.format(Locale.US, "%.1f", rsi1m)}، ")
            append("مدى ATR=${String.format(Locale.US, "%.2f", atr1m)}، ")
            append("وحجم التداول النسبي ${String.format(Locale.US, "%.2f", relVolume)}x. ")
            if (actionableDirection != CandleTradeAction.WAIT) {
                append("تحققت مصداقية عالية ($credibility%) باتجاه $biasWord مع توافق الأطر ($mtfSummary)؛ ")
                append("مقترح دخول ${fmt(entry)} ووقف خسارة ${fmt(sl)} وأهداف متدرجة حتى ${fmt(tp3)}.")
            } else {
                append("المصداقية الحالية ($credibility%) أقل من حد الفلترة الصارم (90%+) مع ميل $biasWord — يُنصح بالترقب حتى اكتمال توافق الشموع والسيولة.")
            }
        }

        return CandleAiRecommendation(
            symbol = cleanSymbol,
            action = actionableDirection,
            actionLabelAr = actionableDirection.labelAr,
            credibilityScore = credibility,
            isHighCredibility = actionableDirection != CandleTradeAction.WAIT,
            detectedPatternAr = patternLabel,
            entryPrice = entry,
            stopLoss = sl,
            takeProfit1 = tp1,
            takeProfit2 = tp2,
            takeProfit3 = tp3,
            riskRewardRatio = 2.2,
            timeframeAlignmentSummary = mtfSummary,
            factors = dominantFactors,
            rationaleAr = rationale,
            candleCountAnalyzed = totalCandles,
            usesExternalApi = false,
            generatedAtMs = nowMs
        )
    }

    private data class PatternCue(
        val bullStrength: Double,
        val bearStrength: Double,
        val labelAr: String
    )

    private fun detectCandlestickPattern(candles: List<Candle>): PatternCue {
        val last = candles.last()
        val prev = candles.getOrNull(candles.size - 2) ?: last
        val prev2 = candles.getOrNull(candles.size - 3) ?: prev

        val body = abs(last.c - last.o)
        val range = max(last.h - last.l, 1e-6)
        val upperWick = last.h - max(last.o, last.c)
        val lowerWick = min(last.o, last.c) - last.l
        val prevBody = abs(prev.c - prev.o)

        // 1. Bullish / Bearish Engulfing
        if (last.c > last.o && prev.c < prev.o && last.c >= prev.o && last.o <= prev.c && body >= prevBody * 1.05) {
            return PatternCue(0.95, 0.05, "ابتلاع شرائي مؤكد (Bullish Engulfing)")
        }
        if (last.c < last.o && prev.c > prev.o && last.c <= prev.o && last.o >= prev.c && body >= prevBody * 1.05) {
            return PatternCue(0.05, 0.95, "ابتلاع بيعي مؤكد (Bearish Engulfing)")
        }

        // 2. Pin Bar / Hammer / Shooting Star
        if (lowerWick >= body * 2.0 && upperWick <= range * 0.25 && last.c >= last.o) {
            return PatternCue(0.88, 0.10, "بن بار شرائي / مطرقة (رفض هبوط)")
        }
        if (upperWick >= body * 2.0 && lowerWick <= range * 0.25 && last.c <= last.o) {
            return PatternCue(0.10, 0.88, "بن بار بيعي / شهاب (رفض صعود)")
        }

        // 3. Three-candle directional impulse
        val threeUp = prev2.c > prev2.o && prev.c > prev.o && last.c > last.o && last.c > prev.c && prev.c > prev2.c
        if (threeUp) {
            return PatternCue(0.90, 0.05, "ثلاث شموع صاعدة متتالية (زخم مؤسسي)")
        }
        val threeDown = prev2.c < prev2.o && prev.c < prev.o && last.c < last.o && last.c < prev.c && prev.c < prev2.c
        if (threeDown) {
            return PatternCue(0.05, 0.90, "ثلاث شموع هابطة متتالية (ضغط بيعي)")
        }

        // 4. Inside Bar Breakout
        val insidePrev = prev.h <= prev2.h && prev.l >= prev2.l
        if (insidePrev && last.c > prev2.h) {
            return PatternCue(0.84, 0.10, "اختراق شمعة داخلية صاعد")
        }
        if (insidePrev && last.c < prev2.l) {
            return PatternCue(0.10, 0.84, "كسر شمعة داخلية هابط")
        }

        // 5. Fallback directional candle strength
        val closeRatio = ((last.c - last.l) / range).coerceIn(0.0, 1.0)
        return when {
            last.c > last.o && body / range >= 0.55 ->
                PatternCue(0.74, 0.18, "شمعة اندفاع صاعدة (${(closeRatio * 100).roundToInt()}%)")
            last.c < last.o && body / range >= 0.55 ->
                PatternCue(0.18, 0.74, "شمعة اندفاع هابطة (${((1.0 - closeRatio) * 100).roundToInt()}%)")
            else ->
                PatternCue(0.40, 0.40, "حركة عرضية / توازن شموع")
        }
    }

    private fun scoreTrendFeature(
        price: Double,
        ema9: Double,
        ema21: Double,
        ema50: Double,
        candles: List<Candle>,
        isBull: Boolean
    ): Double {
        var s = 0.0
        if (isBull) {
            if (price > ema9) s += 0.25
            if (ema9 > ema21) s += 0.30
            if (ema21 > ema50) s += 0.25
            val recentGain = candles.last().c - candles.getOrElse(max(0, candles.size - 6)) { candles.first() }.c
            if (recentGain > 0) s += 0.20
        } else {
            if (price < ema9) s += 0.25
            if (ema9 < ema21) s += 0.30
            if (ema21 < ema50) s += 0.25
            val recentDrop = candles.getOrElse(max(0, candles.size - 6)) { candles.first() }.c - candles.last().c
            if (recentDrop > 0) s += 0.20
        }
        return s.coerceIn(0.0, 1.0)
    }

    private fun scorePatternFeature(pattern: PatternCue, last: Candle, isBull: Boolean): Double {
        val range = max(last.h - last.l, 1e-6)
        val closePos = ((last.c - last.l) / range).coerceIn(0.0, 1.0)
        val base = if (isBull) pattern.bullStrength else pattern.bearStrength
        val closeBonus = if (isBull) closePos * 0.15 else (1.0 - closePos) * 0.15
        return (base * 0.85 + closeBonus).coerceIn(0.0, 1.0)
    }

    private fun scoreMomentumFeature(rsi: Double, zScore: Double, isBull: Boolean): Double {
        return if (isBull) {
            val rsiScore = when {
                rsi in 52.0..72.0 -> 0.90
                rsi in 45.0..52.0 -> 0.60
                rsi in 72.0..80.0 -> 0.55
                rsi > 80.0 -> 0.25 // overbought guard
                else -> 0.15
            }
            val zBonus = if (zScore in 0.1..2.1) 0.10 else 0.0
            (rsiScore + zBonus).coerceIn(0.0, 1.0)
        } else {
            val rsiScore = when {
                rsi in 28.0..48.0 -> 0.90
                rsi in 48.0..55.0 -> 0.60
                rsi in 20.0..28.0 -> 0.55
                rsi < 20.0 -> 0.25 // oversold guard
                else -> 0.15
            }
            val zBonus = if (zScore in -2.1..-0.1) 0.10 else 0.0
            (rsiScore + zBonus).coerceIn(0.0, 1.0)
        }
    }

    private fun scoreFlowAndVolumeFeature(
        relVol: Double,
        flow: FlowSnapshot?,
        vp: VolumeProfileResult?,
        price: Double,
        isBull: Boolean
    ): Double {
        var score = when {
            relVol >= 1.35 -> 0.55
            relVol >= 1.0 -> 0.42
            else -> 0.22
        }
        val buyPressure = flow?.buyPressureWindow ?: flow?.buyPressure
        if (buyPressure != null) {
            val aligned = if (isBull) buyPressure >= 0.56 else buyPressure <= 0.44
            val strong = if (isBull) buyPressure >= 0.65 else buyPressure <= 0.35
            score += when {
                strong -> 0.35
                aligned -> 0.22
                else -> -0.15
            }
        } else {
            // Neutral baseline if order flow trades stream is absent (candles-only mode)
            score += 0.22
        }
        if (vp != null) {
            if (isBull && price >= vp.poc) score += 0.10
            if (!isBull && price <= vp.poc) score += 0.10
        } else {
            score += 0.08
        }
        return score.coerceIn(0.0, 1.0)
    }

    private fun inferTimeframeDirection(candles: List<Candle>, analysis: AnalysisEngine): Int {
        if (candles.size < 12) return 0
        val closes = candles.map { it.c }
        val fast = analysis.emaLast(closes, min(9, closes.size)) ?: return 0
        val slow = analysis.emaLast(closes, min(21, closes.size)) ?: return 0
        val last = closes.last()
        return when {
            last > fast && fast > slow -> 1
            last < fast && fast < slow -> -1
            else -> 0
        }
    }

    private fun scoreMtfFeature(d1: Int, d5: Int, d15: Int, d1h: Int, isBull: Boolean): Double {
        val target = if (isBull) 1 else -1
        val weights = listOf(d1 to 0.25, d5 to 0.30, d15 to 0.25, d1h to 0.20)
        var aligned = 0.0
        var available = 0.0
        for ((dir, w) in weights) {
            if (dir != 0 || available == 0.0) {
                available += w
                if (dir == target) aligned += w
            }
        }
        return if (available > 0.0) (aligned / available).coerceIn(0.0, 1.0) else 0.5
    }

    private fun logisticEnsemble(
        trend: Double,
        pattern: Double,
        momentum: Double,
        flow: Double,
        mtf: Double,
        opposingTrend: Double
    ): Int {
        val z = -2.45 +
            trend * 1.95 +
            pattern * 1.45 +
            momentum * 1.25 +
            flow * 1.15 +
            mtf * 1.35 -
            opposingTrend * 1.20
        val prob = 1.0 / (1.0 + exp(-z))
        return (prob * 100.0).roundToInt().coerceIn(5, 98)
    }

    private fun computeRelativeVolume(candles: List<Candle>): Double {
        if (candles.size < 5) return 1.0
        val recent = candles.takeLast(20)
        val avg = recent.dropLast(1).map { it.v }.average().coerceAtLeast(1e-6)
        return (recent.last().v / avg).coerceIn(0.1, 5.0)
    }

    private fun computeMeanRange(candles: List<Candle>): Double {
        if (candles.isEmpty()) return 1.0
        return candles.map { (it.h - it.l).coerceAtLeast(0.0) }.average().coerceAtLeast(0.45)
    }

    private fun computeMeanAndStd(values: List<Double>): Pair<Double, Double> {
        if (values.isEmpty()) return 0.0 to 0.0
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size.toDouble()
        return mean to sqrt(variance)
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    private fun fmt(v: Double): String = String.format(Locale.US, "%.2f", v)
}

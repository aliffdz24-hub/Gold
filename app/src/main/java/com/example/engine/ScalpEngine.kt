package com.example.engine

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

class ScalpEngine(
    private val analysis: AnalysisEngine,
    private val flowEngine: FlowEngine
) {
    companion object {
        const val VERSION = "42.0.0"
        private const val RSI_PERIOD = 14
        private const val ATR_PERIOD = 14
        private const val EMA_TREND_PERIOD = 200
        private const val CVD_MIN_STRENGTH = 60
        private const val CVD_HARD_REJECT_STRENGTH = 40
        private const val SWEEP_LOOKBACK = 20
        private const val VP_LOOKBACK_CANDLES = 240
        private const val COOLDOWN_MS = 180_000L
        private const val SESSION_PENALTY_ASIA = -18
        private const val SESSION_PENALTY_OFF = -10
        private const val SESSION_BONUS_LONDON = 8
        private const val SESSION_BONUS_NY = 10
        private const val SESSION_BONUS_OVERLAP = 14
    }

    private data class OrbState(
        var dateKey: String? = null,
        var high: Double? = null,
        var low: Double? = null,
        var ready: Boolean = false,
        var broken: Boolean = false
    )

    private var settings = EngineSettings()
    private val lastSignalAt = HashMap<String, Long>()
    private val londonOrb = OrbState()
    private val nyOrb = OrbState()
    private val watchlist = ArrayDeque<WatchlistRejection>()
    @Volatile var lastRegime: MarketRegime? = null
        private set
    @Volatile var lastBias15: String? = null
        private set

    fun setSettings(newSettings: EngineSettings) {
        settings = newSettings.copy(minScore = newSettings.minScore.coerceIn(90, 100))
    }

    fun getWatchlist(): List<WatchlistRejection> = synchronized(watchlist) { watchlist.toList() }

    private fun rp(v: Double): Double = round(v * 100.0) / 100.0

    private fun zonedParts(ts: Long, tzId: String): ZonedParts {
        val tz = TimeZone.getTimeZone(tzId)
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val hmFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }
        val d = Date(ts)
        val dateKey = dateFmt.format(d)
        val hm = hmFmt.format(d).split(":")
        val mins = (hm[0].toIntOrNull() ?: 0) % 24 * 60 + (hm.getOrNull(1)?.toIntOrNull() ?: 0)
        return ZonedParts(dateKey, mins)
    }

    fun getSessionInfo(ts: Long = System.currentTimeMillis()): SessionInfo {
        val london = zonedParts(ts, "Europe/London")
        val ny = zonedParts(ts, "America/New_York")
        val isLondon = london.minutes in 480 until 1020
        val isNY = ny.minutes in 570 until 960
        var name = "off-hours"
        var adj = SESSION_PENALTY_OFF
        if (isLondon && isNY) {
            name = "london-ny-overlap"
            adj = SESSION_BONUS_OVERLAP
        } else if (isNY) {
            name = "new-york"
            adj = SESSION_BONUS_NY
        } else if (isLondon) {
            name = "london"
            adj = SESSION_BONUS_LONDON
        } else if (ny.minutes >= 1140 || ny.minutes < 180) {
            name = "asia"
            adj = SESSION_PENALTY_ASIA
        }
        return SessionInfo(name, adj, isLondon, isNY, london, ny)
    }

    fun checkCVD(direction: String, candles1m: List<Candle>): CvdCheckResult {
        val flow = flowEngine.getSnapshot()
        if (flow.cvdSeries.size < 2) {
            return CvdCheckResult(false, 0, true, "FLOW_DATA_MISSING")
        }
        if (flow.lastTradeAt > 0L && System.currentTimeMillis() - flow.lastTradeAt > 180_000L) {
            return CvdCheckResult(false, 0, true, "FLOW_STALE")
        }
        val series = flow.cvdSeries
        val n = min(3, series.size - 1)
        val slope = series.last().cvd - series[series.size - 1 - n].cvd
        val deltas = flow.deltaSeries
        var deltaSum = 0.0
        var counted = 0
        for (i in deltas.indices.reversed()) {
            if (counted >= 3) break
            deltaSum += deltas[i]
            counted++
        }
        if (counted == 0) deltaSum = flow.lastDelta

        val isLong = direction == "LONG"
        val slopeOk = if (isLong) slope > 0.0 else slope < 0.0
        val deltaOk = if (isLong) deltaSum > 0.0 else deltaSum < 0.0
        val pressure = if (flow.buyPressureWindow != null || flow.sellPressureWindow != null) {
            if (isLong) flow.buyPressureWindow else flow.sellPressureWindow
        } else {
            if (isLong) flow.buyPressure else flow.sellPressure
        }
        val pressureOk = pressure != null && pressure >= 0.55

        var divergence = false
        if (candles1m.size >= 10 && series.size >= 10) {
            val pSlice = candles1m.takeLast(20)
            val cSlice = series.takeLast(20)
            val half = floor(min(pSlice.size, cSlice.size) / 2.0).toInt()
            if (half >= 3) {
                val p1 = pSlice.subList(0, half)
                val p2 = pSlice.subList(half, pSlice.size)
                val c1 = cSlice.subList(0, half)
                val c2 = cSlice.subList(half, cSlice.size)
                divergence = if (isLong) {
                    p2.minOf { it.l } < p1.minOf { it.l } && c2.minOf { it.cvd } > c1.minOf { it.cvd }
                } else {
                    p2.maxOf { it.h } > p1.maxOf { it.h } && c2.maxOf { it.cvd } < c1.maxOf { it.cvd }
                }
            }
        }

        var strength = 0
        if (slopeOk) strength += 35
        if (deltaOk) strength += 30
        if (pressureOk) strength += 20
        if (pressure != null && pressure >= 0.65) strength += 5
        if (divergence) strength += 15
        strength = strength.coerceIn(0, 100)

        val reason = when {
            slopeOk && deltaOk -> if (strength >= CVD_MIN_STRENGTH) "CVD_CONFIRMED" else "CVD_TOO_WEAK"
            !slopeOk -> "CVD_SLOPE_AGAINST"
            else -> "CVD_DELTA_AGAINST"
        }
        return CvdCheckResult(
            confirmed = slopeOk && deltaOk && strength >= CVD_MIN_STRENGTH,
            strength = strength,
            hardReject = strength < CVD_HARD_REJECT_STRENGTH,
            reason = reason,
            slope = slope,
            deltaSum = deltaSum,
            pressure = pressure,
            divergence = divergence,
            cvdValue = flow.cvd
        )
    }

    private fun highest(candles: List<Candle>, from: Int, to: Int): Double? {
        var m = Double.NEGATIVE_INFINITY
        for (i in max(0, from)..min(to, candles.lastIndex)) m = max(m, candles[i].h)
        return if (m == Double.NEGATIVE_INFINITY) null else m
    }

    private fun lowest(candles: List<Candle>, from: Int, to: Int): Double? {
        var m = Double.POSITIVE_INFINITY
        for (i in max(0, from)..min(to, candles.lastIndex)) m = min(m, candles[i].l)
        return if (m == Double.POSITIVE_INFINITY) null else m
    }

    private data class SweepResult(val type: String?, val level: Double? = null, val wickRatio: Double = 0.0)

    private fun detectSweep(candles: List<Candle>, atr: Double): SweepResult {
        val n = candles.size
        if (n < SWEEP_LOOKBACK + 2 || atr <= 0.0) return SweepResult(null)
        val last = candles.last()
        val prevHigh = highest(candles, n - 2 - SWEEP_LOOKBACK, n - 2)
        val prevLow = lowest(candles, n - 2 - SWEEP_LOOKBACK, n - 2)
        val minWick = atr * 0.25
        val range = max(last.h - last.l, 0.0001)
        if (prevHigh != null && last.h > prevHigh + minWick && last.c < prevHigh) {
            return SweepResult("SHORT", prevHigh, (last.h - max(last.o, last.c)) / range)
        }
        if (prevLow != null && last.l < prevLow - minWick && last.c > prevLow) {
            return SweepResult("LONG", prevLow, (min(last.o, last.c) - last.l) / range)
        }
        return SweepResult(null)
    }

    private data class DivResult(val bullish: Boolean, val bearish: Boolean, val detail: String)

    private fun detectRSIDivergence(candles: List<Candle>, rsi: List<Double?>): DivResult {
        val swings = analysis.swingPoints(candles, 3)
        val lows = swings.lows.filter { rsi[it.index] != null }
        val highs = swings.highs.filter { rsi[it.index] != null }
        val lastIdx = candles.lastIndex
        var bullish = false
        var bearish = false
        var detail = "none"
        if (lows.size >= 2) {
            val a = lows[lows.size - 2]
            val b = lows.last()
            if (b.price < a.price && (rsi[b.index] ?: 0.0) > (rsi[a.index] ?: 0.0) && lastIdx - b.index <= 5) {
                bullish = true
                detail = "bullish-regular"
            }
        }
        if (highs.size >= 2) {
            val c = highs[highs.size - 2]
            val d = highs.last()
            if (d.price > c.price && (rsi[d.index] ?: 100.0) < (rsi[c.index] ?: 100.0) && lastIdx - d.index <= 5) {
                bearish = true
                detail = "bearish-regular"
            }
        }
        return DivResult(bullish, bearish, detail)
    }

    fun getVolumeProfile(candles1m: List<Candle>): VolumeProfileResult? {
        return analysis.volumeProfile(candles1m.takeLast(VP_LOOKBACK_CANDLES), 40, 0.70)
    }

    private data class TargetResult(val tp1: Double, val tp2: Double, val tp3: Double, val tp1Source: String, val risk: Double)

    private fun smartTargets(direction: String, entry: Double, sl: Double, vp: VolumeProfileResult?): TargetResult? {
        val risk = abs(entry - sl)
        if (!risk.isFinite() || risk <= 0.0) return null
        val sign = if (direction == "LONG") 1.0 else -1.0
        val tp2Distance = risk * settings.riskReward
        val tp3Distance = risk * max(settings.riskReward + 1.0, 3.0)
        val levels = if (vp != null) listOf(vp.poc, vp.vah, vp.valPrice) + vp.hvn else emptyList()
        val inDirection = levels.filter { lv ->
            val d = (lv - entry) * sign
            d >= risk * 0.9 && d <= risk * 4.5
        }.sortedBy { abs(it - entry) }

        val tp1: Double
        val tp1Source: String
        val tp1Candidates = inDirection.filter { abs(it - entry) <= risk * 2.5 }
        if (tp1Candidates.isNotEmpty()) {
            tp1 = tp1Candidates.first()
            tp1Source = "volume-profile"
        } else {
            tp1 = entry + sign * risk * 1.5
            tp1Source = "fixed-1.5R"
        }

        var tp2 = entry + sign * tp2Distance
        val beyond = inDirection.filter { abs(it - entry) >= tp2Distance * 0.95 && abs(it - entry) <= risk * 3.2 }
        if (beyond.isNotEmpty()) tp2 = beyond.first()
        if ((tp2 - entry) * sign <= (tp1 - entry) * sign) tp2 = entry + sign * risk * settings.riskReward
        val tp1Dist = abs(tp1 - entry)
        if ((tp2 - entry) * sign <= tp1Dist + risk * 0.25) tp2 = entry + sign * (tp1Dist + risk * 0.5)

        val tp2Dist = abs(tp2 - entry)
        var tp3 = entry + sign * max(tp3Distance, tp2Dist + risk * 0.75)
        val beyondTp2 = inDirection.filter { abs(it - entry) >= tp2Dist + risk * 0.65 }
        if (beyondTp2.isNotEmpty()) {
            tp3 = beyondTp2.first()
        }
        if ((tp3 - entry) * sign <= tp2Dist + risk * 0.5) {
            tp3 = entry + sign * (tp2Dist + risk * 0.75)
        }
        return TargetResult(rp(tp1), rp(tp2), rp(tp3), tp1Source, rp(risk))
    }

    private fun volatilityOk(atr: Double?, price: Double): Boolean {
        if (atr == null || atr <= 0.0 || price <= 0.0) return false
        val ratio = atr / price
        return ratio in 0.00015..0.004
    }

    private fun finalizeSignal(
        strategy: String,
        direction: String,
        entry: Double,
        sl: Double,
        session: SessionInfo,
        scoreCtx: ScoreContext,
        atrRef: Double?,
        vp: VolumeProfileResult?,
        cvdStrength: Int?,
        cvdDivergence: Boolean
    ): ScalpSignal? {
        val riskNow = abs(entry - sl)
        val minRisk = max(1.50, if (atrRef != null) atrRef * 0.75 else 0.0)
        if (riskNow < minRisk) return null

        val targets = smartTargets(direction, entry, sl, vp) ?: return null
        val enforcedMinScore = settings.minScore.coerceIn(90, 100)
        val scored = ScoreEngine.evaluate(scoreCtx.copy(minScore = enforcedMinScore))
        if (!scored.passed || scored.score < 90) return null

        val key = "${strategy}_${direction}"
        val now = System.currentTimeMillis()
        if (now - (lastSignalAt[key] ?: 0L) < COOLDOWN_MS) return null
        lastSignalAt[key] = now

        val ttlMs = settings.ttlSeconds * 1000L
        return ScalpSignal(
            id = "sig_${now.toString(36)}_${UUID.randomUUID().toString().take(6)}",
            symbol = settings.symbol,
            strategy = strategy,
            direction = direction,
            side = if (direction == "LONG") "BUY" else "SELL",
            entry = rp(entry),
            stopLoss = rp(sl),
            takeProfit1 = targets.tp1,
            takeProfit = targets.tp2,
            takeProfit3 = targets.tp3,
            tp1Source = targets.tp1Source,
            risk = targets.risk,
            riskReward = settings.riskReward,
            score = scored.score,
            scoreComponents = scored.components,
            reasons = scored.reasons,
            session = session.name,
            ttlMs = ttlMs,
            ttlSeconds = settings.ttlSeconds,
            createdAt = now,
            expiresAt = now + ttlMs,
            version = VERSION,
            atr = atrRef?.let { rp(it) },
            volumeProfile = vp,
            cvdStrength = cvdStrength,
            cvdDivergence = cvdDivergence
        )
    }

    private fun evaluateGoldPrime(c1: List<Candle>, c5: List<Candle>, session: SessionInfo, vp: VolumeProfileResult?): ScalpSignal? {
        if (c1.size < 60 || c5.size < 60) return null
        val closes1 = c1.map { it.c }
        val closes5 = c5.map { it.c }
        val rsi = analysis.rsiSeries(closes1, RSI_PERIOD)
        val atr = analysis.atrLast(c1, ATR_PERIOD) ?: return null
        val ema200Real = analysis.emaLast(closes5, EMA_TREND_PERIOD)
        val ema200 = ema200Real ?: analysis.emaLast(closes5, 50) ?: return null
        val emaLabel = if (ema200Real != null) "ema200-5m" else "ema50-5m-fallback"
        val last = c1.last()

        val sweep = detectSweep(c1, atr)
        val direction = sweep.type ?: return null
        val div = detectRSIDivergence(c1, rsi)
        if (if (direction == "LONG") !div.bullish else !div.bearish) return null
        val trendOk = if (direction == "LONG") last.c > ema200 else last.c < ema200
        if (!trendOk) return null

        val cvd = checkCVD(direction, c1)
        if (!cvd.confirmed) {
            synchronized(watchlist) {
                watchlist.addLast(WatchlistRejection(System.currentTimeMillis(), "GOLD_PRIME", direction, last.c, cvd.reason, cvd.strength))
                if (watchlist.size > 50) watchlist.removeFirst()
            }
            return null
        }

        var structureShift = false
        val recentSwings = analysis.swingPoints(c1.takeLast(32), 2)
        if (direction == "LONG" && recentSwings.highs.isNotEmpty()) {
            structureShift = last.c > recentSwings.highs.last().price
        } else if (direction == "SHORT" && recentSwings.lows.isNotEmpty()) {
            structureShift = last.c < recentSwings.lows.last().price
        }

        val sl = if (direction == "LONG") last.l - atr * 0.15 else last.h + atr * 0.15
        val vpConfluence = vp != null && min(
            abs(last.c - vp.valPrice),
            min(abs(last.c - vp.vah), abs(last.c - vp.poc))
        ) <= atr * 1.2

        val reasons = mutableListOf(
            "liquidity-sweep@${rp(sweep.level ?: last.c)}",
            "rsi-divergence:${div.detail}",
            "$emaLabel-trend-ok",
            "cvd:${cvd.reason} strength=${cvd.strength}"
        )
        if (structureShift) reasons.add("structure-shift-confirmed")

        return finalizeSignal(
            strategy = "GOLD_PRIME",
            direction = direction,
            entry = last.c,
            sl = sl,
            session = session,
            scoreCtx = ScoreContext(
                baseScore = 58,
                strategy = "GOLD_PRIME",
                direction = direction,
                reasons = reasons,
                trendAligned = true,
                flowStrength = cvd.strength,
                momentum = if (structureShift) 86 else 74,
                sessionAdjustment = session.adjustment,
                volatilityOk = volatilityOk(atr, last.c),
                vpConfluence = vpConfluence,
                riskQuality = 75
            ),
            atrRef = atr,
            vp = vp,
            cvdStrength = cvd.strength,
            cvdDivergence = cvd.divergence
        )
    }

    private fun updateOrb(orb: OrbState, tzId: String, candles: List<Candle>, zoned: ZonedParts, startMin: Int, endMin: Int) {
        if (orb.dateKey != zoned.dateKey) {
            orb.dateKey = zoned.dateKey
            orb.high = null
            orb.low = null
            orb.ready = false
            orb.broken = false
        }
        for (c in candles) {
            val p = zonedParts(c.t, tzId)
            if (p.dateKey == zoned.dateKey && p.minutes in startMin until endMin) {
                orb.high = orb.high?.let { max(it, c.h) } ?: c.h
                orb.low = orb.low?.let { min(it, c.l) } ?: c.l
            }
        }
        if (zoned.minutes >= endMin && orb.high != null && orb.low != null) {
            orb.ready = true
        }
    }

    private fun evaluateSessionORB(c1: List<Candle>, session: SessionInfo, vp: VolumeProfileResult?): ScalpSignal? {
        if (c1.size < 40) return null
        val atr = analysis.atrLast(c1, ATR_PERIOD) ?: return null
        val last = c1.last()
        val prev = c1[c1.size - 2]

        data class OrbCfg(val orb: OrbState, val tz: String, val label: String, val zoned: ZonedParts, val start: Int, val end: Int)
        val ranges = listOf(
            OrbCfg(nyOrb, "America/New_York", "NY_ORB", session.ny, 570, 585),
            OrbCfg(londonOrb, "Europe/London", "LONDON_ORB", session.london, 480, 495)
        )
        for (cfg in ranges) {
            updateOrb(cfg.orb, cfg.tz, c1, cfg.zoned, cfg.start, cfg.end)
            val hi = cfg.orb.high ?: continue
            val lo = cfg.orb.low ?: continue
            if (!cfg.orb.ready || cfg.orb.broken) continue
            val range = hi - lo
            if (range < atr * 0.35 || range > atr * 2.2) continue

            var direction: String? = null
            var sl: Double? = null
            if (prev.c <= hi && last.c > hi && last.c - hi >= atr * 0.15) {
                direction = "LONG"
                sl = lo
            } else if (prev.c >= lo && last.c < lo && lo - last.c >= atr * 0.15) {
                direction = "SHORT"
                sl = hi
            }
            if (direction == null || sl == null) continue
            if (abs(last.c - sl) > atr * 1.2) {
                sl = if (direction == "LONG") hi - range * 0.25 else lo + range * 0.25
            }
            cfg.orb.broken = true
            val cvd = checkCVD(direction, c1)
            val sig = finalizeSignal(
                strategy = "SESSION_ORB",
                direction = direction,
                entry = last.c,
                sl = sl,
                session = session,
                scoreCtx = ScoreContext(
                    baseScore = 60,
                    strategy = "SESSION_ORB",
                    direction = direction,
                    reasons = listOf("${cfg.label}-breakout", "range=${rp(range)}", if (cvd.confirmed) "cvd-confirmed" else "cvd-not-required"),
                    trendAligned = null,
                    flowStrength = if (cvd.confirmed) cvd.strength else null,
                    momentum = 62,
                    sessionAdjustment = session.adjustment,
                    volatilityOk = volatilityOk(atr, last.c),
                    vpConfluence = false,
                    riskQuality = 70
                ),
                atrRef = atr,
                vp = vp,
                cvdStrength = if (cvd.confirmed) cvd.strength else null,
                cvdDivergence = cvd.divergence
            )
            if (sig != null) return sig
        }
        return null
    }

    private fun pullbackExtreme(c1: List<Candle>, direction: String): Double {
        val idx = c1.lastIndex
        var ext = if (direction == "LONG") c1[idx].l else c1[idx].h
        for (i in max(0, idx - 5)..idx) {
            ext = if (direction == "LONG") min(ext, c1[i].l) else max(ext, c1[i].h)
        }
        return ext
    }

    private fun evaluateTrendPullback(c1: List<Candle>, c5: List<Candle>, session: SessionInfo, vp: VolumeProfileResult?): ScalpSignal? {
        if (c1.size < 60 || c5.size < 55) return null
        val closes1 = c1.map { it.c }
        val closes5 = c5.map { it.c }
        val atr = analysis.atrLast(c1, ATR_PERIOD) ?: return null
        val ema200_5 = analysis.emaLast(closes5, EMA_TREND_PERIOD) ?: analysis.emaLast(closes5, 50) ?: return null
        val ema50_5 = analysis.emaLast(closes5, 50) ?: return null
        if (ema50_5 == ema200_5) return null

        val ema21 = analysis.emaSeries(closes1, 21)
        val vwap = analysis.vwapSeries(c1)
        val rsi = analysis.rsiSeries(closes1, RSI_PERIOD)
        val idx = c1.lastIndex
        val last = c1[idx]
        val prev = c1[idx - 1]
        val ema21Now = ema21[idx] ?: return null
        val vwapNow = vwap[idx] ?: return null
        val rsiNow = rsi[idx] ?: return null

        val trend = when {
            last.c > ema200_5 && ema50_5 > ema200_5 -> "LONG"
            last.c < ema200_5 && ema50_5 < ema200_5 -> "SHORT"
            else -> return null
        }

        var touched = false
        for (i in max(0, idx - 2)..idx) {
            val e = ema21[i] ?: continue
            val v = vwap[i] ?: continue
            val zone = max(e, v)
            val zoneLow = min(e, v)
            if (trend == "LONG" && c1[i].l <= zone + atr * 0.10 && c1[i].l >= zoneLow - atr * 0.60) touched = true
            if (trend == "SHORT" && c1[i].h >= zoneLow - atr * 0.10 && c1[i].h <= zone + atr * 0.60) touched = true
        }
        if (!touched) return null

        val rsiRecentMin = min(rsiNow, min(rsi[idx - 1] ?: 100.0, rsi[idx - 2] ?: 100.0))
        val rsiRecentMax = max(rsiNow, max(rsi[idx - 1] ?: 0.0, rsi[idx - 2] ?: 0.0))
        if (abs(last.c - last.o) < atr * 0.20) return null

        var direction: String? = null
        var sl: Double? = null
        if (trend == "LONG" && rsiRecentMin in 38.0..56.0 && rsiNow >= (rsi[idx - 1] ?: 0.0) && last.c > prev.c && last.c > last.o) {
            direction = "LONG"
            sl = pullbackExtreme(c1, "LONG") - atr * 0.15
        } else if (trend == "SHORT" && rsiRecentMax in 44.0..62.0 && rsiNow <= (rsi[idx - 1] ?: 100.0) && last.c < prev.c && last.c < last.o) {
            direction = "SHORT"
            sl = pullbackExtreme(c1, "SHORT") + atr * 0.15
        }
        if (direction == null || sl == null) return null

        val cvd = checkCVD(direction, c1)
        return finalizeSignal(
            strategy = "TREND_PULLBACK",
            direction = direction,
            entry = last.c,
            sl = sl,
            session = session,
            scoreCtx = ScoreContext(
                baseScore = 57,
                strategy = "TREND_PULLBACK",
                direction = direction,
                reasons = listOf("trend-5m-${trend.lowercase()}", "pullback-ema21-vwap", "rsi-reset=${String.format("%.1f", rsiNow)}", if (cvd.confirmed) "cvd-confirmed" else "cvd-neutral"),
                trendAligned = true,
                flowStrength = if (cvd.confirmed) cvd.strength else null,
                momentum = 65,
                sessionAdjustment = session.adjustment,
                volatilityOk = volatilityOk(atr, last.c),
                vpConfluence = false,
                riskQuality = 72
            ),
            atrRef = atr,
            vp = vp,
            cvdStrength = if (cvd.confirmed) cvd.strength else null,
            cvdDivergence = cvd.divergence
        )
    }

    private fun evaluateMeanReversion(c1: List<Candle>, session: SessionInfo, vp: VolumeProfileResult?, extreme: Int): ScalpSignal? {
        if (c1.size < 40 || vp == null) return null
        val closes = c1.map { it.c }
        val rsi = analysis.rsiSeries(closes, RSI_PERIOD)
        val atr = analysis.atrLast(c1, ATR_PERIOD) ?: return null
        val idx = c1.lastIndex
        val last = c1[idx]
        val prev = c1[idx - 1]
        val rsiNow = rsi[idx] ?: return null
        val rsiPrev = rsi[idx - 1] ?: return null

        val atVAL = abs(last.l - vp.valPrice) <= atr * 0.6 || last.l <= vp.valPrice + atr * 0.2
        val atVAH = abs(last.h - vp.vah) <= atr * 0.6 || last.h >= vp.vah - atr * 0.2

        var direction: String? = null
        var sl: Double? = null
        var reasons = emptyList<String>()
        if (rsiPrev < extreme && rsiNow >= rsiPrev && last.c > prev.c && last.c > last.o && atVAL) {
            direction = "LONG"
            sl = last.l - atr * 0.20
            reasons = listOf("rsi-oversold@VAL", "rsi=${String.format("%.1f", rsiNow)}", "extreme<$extreme", "val=${rp(vp.valPrice)}")
        } else if (rsiPrev > (100 - extreme) && rsiNow <= rsiPrev && last.c < prev.c && last.c < last.o && atVAH) {
            direction = "SHORT"
            sl = last.h + atr * 0.20
            reasons = listOf("rsi-overbought@VAH", "rsi=${String.format("%.1f", rsiNow)}", "extreme>${100 - extreme}", "vah=${rp(vp.vah)}")
        }
        if (direction == null || sl == null) return null

        return finalizeSignal(
            strategy = "MEAN_REVERSION",
            direction = direction,
            entry = last.c,
            sl = sl,
            session = session,
            scoreCtx = ScoreContext(
                baseScore = 56,
                strategy = "MEAN_REVERSION",
                direction = direction,
                reasons = reasons,
                trendAligned = null,
                flowStrength = null,
                momentum = 72,
                sessionAdjustment = session.adjustment,
                volatilityOk = volatilityOk(atr, last.c),
                vpConfluence = true,
                riskQuality = 68
            ),
            atrRef = atr,
            vp = vp,
            cvdStrength = null,
            cvdDivergence = false
        )
    }

    private fun evaluateAsianSweep(c1: List<Candle>, session: SessionInfo, vp: VolumeProfileResult?): ScalpSignal? {
        if (session.ny.minutes !in 300..960 || c1.size < 120) return null
        val atr = analysis.atrLast(c1, ATR_PERIOD) ?: return null

        data class RangeRes(val hi: Double?, val lo: Double?, val count: Int, val earliest: Int?)

        fun collectRange(candles: List<Candle>): RangeRes {
            var rHi: Double? = null
            var rLo: Double? = null
            var rCount = 0
            var rEarliest: Int? = null
            for (c in candles) {
                val pz = zonedParts(c.t, "America/New_York")
                if (pz.dateKey == session.ny.dateKey && pz.minutes < 300) {
                    rHi = rHi?.let { max(it, c.h) } ?: c.h
                    rLo = rLo?.let { min(it, c.l) } ?: c.l
                    if (rEarliest == null || pz.minutes < rEarliest) rEarliest = pz.minutes
                    rCount++
                }
            }
            return RangeRes(rHi, rLo, rCount, rEarliest)
        }

        val r1 = collectRange(c1)
        val range = if (r1.count >= 285 && r1.earliest != null && r1.earliest <= 10) {
            r1
        } else {
            val r15 = collectRange(analysis.getCandles("15m"))
            if (r15.count >= 18 && r15.earliest != null && r15.earliest <= 15) r15 else null
        } ?: return null

        val hi = range.hi ?: return null
        val lo = range.lo ?: return null
        val last = c1.last()
        var direction: String? = null
        var sl: Double? = null
        if (last.h > hi + atr * 0.15 && last.c < hi && last.c < last.o) {
            direction = "SHORT"
            sl = last.h + atr * 0.15
        } else if (last.l < lo - atr * 0.15 && last.c > lo && last.c > last.o) {
            direction = "LONG"
            sl = last.l - atr * 0.15
        }
        if (direction == null || sl == null) return null

        val cvd = checkCVD(direction, c1)
        if (!cvd.confirmed && cvd.strength < 50 && !cvd.divergence) return null

        val vpNear = vp != null && min(abs(last.c - vp.poc), min(abs(last.c - vp.vah), abs(last.c - vp.valPrice))) <= atr * 1.2
        val reasons = mutableListOf(
            "asian-range-sweep",
            "range=${rp(lo)}-${rp(hi)}",
            "killzone-active",
            "cvd:${cvd.reason} strength=${cvd.strength}"
        )
        if (cvd.divergence) reasons.add("cvd-divergence")

        return finalizeSignal(
            strategy = "ASIAN_SWEEP",
            direction = direction,
            entry = last.c,
            sl = sl,
            session = session,
            scoreCtx = ScoreContext(
                baseScore = 60,
                strategy = "ASIAN_SWEEP",
                direction = direction,
                reasons = reasons,
                trendAligned = null,
                flowStrength = cvd.strength,
                momentum = if (cvd.divergence) 82 else 70,
                sessionAdjustment = session.adjustment,
                volatilityOk = volatilityOk(atr, last.c),
                vpConfluence = vpNear,
                riskQuality = 72
            ),
            atrRef = atr,
            vp = vp,
            cvdStrength = cvd.strength,
            cvdDivergence = cvd.divergence
        )
    }

    private data class SmcZone(
        val kind: String,
        val top: Double,
        val bottom: Double,
        val originIndex: Int,
        val impulseEnd: Int,
        val impulseAtr: Double,
        val bosLevel: Double,
        val liquidityGrab: Boolean
    )

    private fun findSmcZone(c5: List<Candle>, atr5: Double, kind: String): SmcZone? {
        val n = c5.size
        val swings = analysis.swingPoints(c5, 2)
        val isDemand = kind == "demand"
        val opposing = if (isDemand) swings.highs else swings.lows
        val startLimit = max(12, n - 140)

        for (end in (n - 1) downTo startLimit) {
            var start = end - 2
            while (start >= end - 8 && start >= 2) {
                val legMove = if (isDemand) c5[end].c - c5[start].l else c5[start].h - c5[end].c
                if (legMove >= atr5 * 1.6) {
                    var bosLevel: Double? = null
                    for (s in opposing.indices.reversed()) {
                        if (opposing[s].index < start) {
                            bosLevel = opposing[s].price
                            break
                        }
                    }
                    if (bosLevel != null && (if (isDemand) c5[end].c > bosLevel else c5[end].c < bosLevel)) {
                        var bulls = 0
                        var bears = 0
                        for (k in start..end) {
                            if (c5[k].c >= c5[k].o) bulls++ else bears++
                        }
                        val len = end - start + 1
                        val domOk = if (isDemand) bulls >= len * 0.6 else bears >= len * 0.6
                        if (domOk) {
                            var origin = -1
                            for (o in start downTo max(0, start - 3)) {
                                if (if (isDemand) c5[o].c < c5[o].o else c5[o].c > c5[o].o) {
                                    origin = o
                                    break
                                }
                            }
                            if (origin >= 0) {
                                val oc = c5[origin]
                                val zoneTop = if (isDemand) max(oc.o, oc.c) else oc.h
                                val zoneBottom = if (isDemand) oc.l else min(oc.o, oc.c)
                                if (zoneTop > zoneBottom && (zoneTop - zoneBottom) <= atr5 * 2.2) {
                                    var dead = false
                                    for (m in (end + 1) until n) {
                                        if (if (isDemand) c5[m].c < zoneBottom else c5[m].c > zoneTop) {
                                            dead = true
                                            break
                                        }
                                    }
                                    if (!dead) {
                                        var grab = false
                                        val ownSwings = if (isDemand) swings.lows else swings.highs
                                        for (gs in ownSwings) {
                                            if (gs.index in (start - 3) until start) {
                                                for (q in max(0, start - 3) until start) {
                                                    if (if (isDemand) (c5[q].l < gs.price && c5[q].c > gs.price) else (c5[q].h > gs.price && c5[q].c < gs.price)) {
                                                        grab = true
                                                    }
                                                }
                                            }
                                        }
                                        return SmcZone(kind, zoneTop, zoneBottom, origin, end, legMove / atr5, bosLevel, grab)
                                    }
                                }
                            }
                        }
                    }
                }
                start--
            }
        }
        return null
    }

    private fun evaluateSmcSupplyDemand(c1: List<Candle>, c5: List<Candle>, session: SessionInfo, vp: VolumeProfileResult?): ScalpSignal? {
        if (c1.size < 60 || c5.size < 60) return null
        val atr1 = analysis.atrLast(c1, ATR_PERIOD) ?: return null
        val atr5 = analysis.atrLast(c5, ATR_PERIOD) ?: return null
        val idx = c1.lastIndex
        val last = c1[idx]
        val prev = c1[idx - 1]
        val range = max(last.h - last.l, 0.0001)

        val attempts = listOf(
            findSmcZone(c5, atr5, "demand") to "LONG",
            findSmcZone(c5, atr5, "supply") to "SHORT"
        )
        for ((zone, direction) in attempts) {
            if (zone == null) continue
            val isLong = direction == "LONG"
            val prevOutside = if (isLong) prev.l > zone.top else prev.h < zone.bottom
            if (!prevOutside) continue
            val tapped = if (isLong) {
                last.l <= zone.top + atr1 * 0.10 && last.l >= zone.bottom - atr1 * 0.35
            } else {
                last.h >= zone.bottom - atr1 * 0.10 && last.h <= zone.top + atr1 * 0.35
            }
            if (!tapped) continue

            val engulfing = if (isLong) {
                last.c > last.o && last.c >= prev.h && prev.c < prev.o
            } else {
                last.c < last.o && last.c <= prev.l && prev.c > prev.o
            }
            val wickRatio = if (isLong) (min(last.o, last.c) - last.l) / range else (last.h - max(last.o, last.c)) / range
            val closedOut = if (isLong) last.c >= zone.top - atr1 * 0.10 else last.c <= zone.bottom + atr1 * 0.10
            val rejection = wickRatio >= 0.35 && closedOut
            if (!engulfing && !rejection) continue

            val cvd = checkCVD(direction, c1)
            if (!cvd.confirmed && cvd.strength < 50 && !cvd.divergence) continue

            val sl = if (isLong) zone.bottom - atr1 * 0.15 else zone.top + atr1 * 0.15
            val risk = abs(last.c - sl)
            if (risk > atr1 * 4.5) continue

            val vpNear = vp != null && min(abs(last.c - vp.poc), min(abs(last.c - vp.vah), abs(last.c - vp.valPrice))) <= atr1 * 0.8
            val riskQuality = when {
                risk <= atr1 * 2.0 -> 85
                risk <= atr1 * 3.2 -> 72
                else -> 60
            }
            val biasAligned = lastBias15?.let { direction == it }
            val reasons = mutableListOf(
                "smc-${zone.kind}-zone@${rp(zone.bottom)}-${rp(zone.top)}",
                "bos-impulse=${String.format("%.1f", zone.impulseAtr)}xATR5",
                if (engulfing) "engulfing-confirmation" else "wick-rejection=${String.format("%.2f", wickRatio)}",
                "cvd:${cvd.reason} strength=${cvd.strength}"
            )
            if (zone.liquidityGrab) reasons.add("liquidity-grab-origin")

            return finalizeSignal(
                strategy = "SMC_SUPPLY_DEMAND",
                direction = direction,
                entry = last.c,
                sl = sl,
                session = session,
                scoreCtx = ScoreContext(
                    baseScore = 60,
                    strategy = "SMC_SUPPLY_DEMAND",
                    direction = direction,
                    reasons = reasons,
                    trendAligned = biasAligned,
                    flowStrength = cvd.strength,
                    momentum = (if (engulfing) 82 else 74) + (if (zone.liquidityGrab) 6 else 0) + (if (cvd.divergence) 4 else 0),
                    sessionAdjustment = session.adjustment,
                    volatilityOk = volatilityOk(atr1, last.c),
                    vpConfluence = vpNear,
                    riskQuality = riskQuality
                ),
                atrRef = atr1,
                vp = vp,
                cvdStrength = cvd.strength,
                cvdDivergence = cvd.divergence
            )
        }
        return null
    }

    fun getBias15(c1: List<Candle>): String? {
        var c15 = analysis.getCandles("15m")
        if (c15.size < 30) c15 = analysis.resample(c1, 15)
        if (c15.size < 30) return null
        val closes = c15.map { it.c }
        val ema = analysis.emaLast(closes, 50) ?: analysis.emaLast(closes, 20) ?: return null
        return if (closes.last() > ema) "LONG" else "SHORT"
    }

    fun scan(raw1m: List<Candle>, raw5m: List<Candle>): List<ScalpSignal> {
        var c1 = analysis.sanitizeCandles(raw1m)
        val c5 = analysis.sanitizeCandles(raw5m)
        val now = System.currentTimeMillis()
        if (c1.isNotEmpty() && c1.last().t + 60_000L > now) {
            c1 = c1.dropLast(1)
        }
        if (c1.size < 60) return emptyList()

        val session = getSessionInfo(now)
        val vp = getVolumeProfile(c1)
        val regime = analysis.marketRegime(c1)
        val bias15 = getBias15(c1)
        lastRegime = regime
        lastBias15 = bias15

        if (regime.type == "dead") return emptyList()

        val originalMinScore = settings.minScore.coerceIn(90, 100)
        if (regime.type == "volatile") {
            settings = settings.copy(minScore = (originalMinScore + 4).coerceAtMost(100))
        } else {
            settings = settings.copy(minScore = originalMinScore)
        }

        val out = ArrayList<ScalpSignal>()
        try {
            val st = settings.strategies
            if (st.goldPrime) evaluateGoldPrime(c1, c5, session, vp)?.let(out::add)
            if (st.sessionORB) evaluateSessionORB(c1, session, vp)?.let(out::add)
            if (st.trendPullback && regime.type == "trend") evaluateTrendPullback(c1, c5, session, vp)?.let(out::add)
            if (st.meanReversion && (regime.type == "range" || regime.type == "trend" || regime.type == "unknown")) {
                evaluateMeanReversion(c1, session, vp, if (regime.type == "trend") 26 else 30)?.let(out::add)
            }
            if (st.asianSweep && regime.type != "volatile") evaluateAsianSweep(c1, session, vp)?.let(out::add)
            if (st.smc && regime.type != "volatile") evaluateSmcSupplyDemand(c1, c5, session, vp)?.let(out::add)
        } finally {
            settings = settings.copy(minScore = originalMinScore)
        }

        return out.filter { sig ->
            val trendFollowing = sig.strategy == "TREND_PULLBACK" || sig.strategy == "SESSION_ORB"
            !(bias15 != null && trendFollowing && sig.direction != bias15)
        }.map { sig ->
            sig.copy(regime = regime.type, bias15 = bias15)
        }
    }
}

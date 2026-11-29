package com.example.engine

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

class AnalysisEngine {
    companion object {
        const val VERSION = "42.0.0"
    }

    private val lock = Any()
    private var store1m: List<Candle> = emptyList()
    private var store5m: List<Candle> = emptyList()
    private var store15m: List<Candle> = emptyList()

    private fun validCandle(c: Candle?): Boolean {
        return c != null && c.t > 0 && c.o.isFinite() && c.h.isFinite() && c.l.isFinite() && c.c.isFinite()
    }

    fun sanitizeCandles(arr: List<Candle>): List<Candle> = arr.filter { validCandle(it) }

    fun normalizeKlinesJson(responseText: String): List<Candle> {
        val raw = ArrayList<Candle>()
        try {
            val trimmed = responseText.trim()
            val dataAny: Any? = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                if (root.has("data") && !root.isNull("data")) root.get("data") else root
            }

            if (dataAny is JSONObject && dataAny.has("time") && dataAny.has("open")) {
                val timeArr = dataAny.optJSONArray("time")
                val openArr = dataAny.optJSONArray("open")
                val highArr = dataAny.optJSONArray("high")
                val lowArr = dataAny.optJSONArray("low")
                val closeArr = dataAny.optJSONArray("close")
                val volArr = dataAny.optJSONArray("vol") ?: dataAny.optJSONArray("volume")
                if (timeArr != null && openArr != null && highArr != null && lowArr != null && closeArr != null) {
                    val n = timeArr.length()
                    for (i in 0 until n) {
                        var t = timeArr.optLong(i, 0L)
                        if (t in 1L until 100_000_000_000L) t *= 1000L
                        val c = Candle(
                            t = t,
                            o = openArr.optDouble(i, Double.NaN),
                            h = highArr.optDouble(i, Double.NaN),
                            l = lowArr.optDouble(i, Double.NaN),
                            c = closeArr.optDouble(i, Double.NaN),
                            v = volArr?.optDouble(i, 0.0) ?: 0.0
                        )
                        if (validCandle(c)) raw.add(c)
                    }
                }
            } else if (dataAny is JSONArray) {
                for (i in 0 until dataAny.length()) {
                    val item = dataAny.opt(i)
                    if (item is JSONArray && item.length() >= 5) {
                        var tt = item.optLong(0, 0L)
                        if (tt in 1L until 100_000_000_000L) tt *= 1000L
                        val c = Candle(
                            t = tt,
                            o = item.optDouble(1, Double.NaN),
                            h = item.optDouble(2, Double.NaN),
                            l = item.optDouble(3, Double.NaN),
                            c = item.optDouble(4, Double.NaN),
                            v = if (item.length() > 5) item.optDouble(5, 0.0) else 0.0
                        )
                        if (validCandle(c)) raw.add(c)
                    } else if (item is JSONObject) {
                        var tk = when {
                            item.has("t") -> item.optLong("t", 0L)
                            item.has("time") -> item.optLong("time", 0L)
                            item.has("timestamp") -> item.optLong("timestamp", 0L)
                            else -> 0L
                        }
                        if (tk in 1L until 100_000_000_000L) tk *= 1000L
                        val o = if (item.has("o")) item.optDouble("o", Double.NaN) else item.optDouble("open", Double.NaN)
                        val h = if (item.has("h")) item.optDouble("h", Double.NaN) else item.optDouble("high", Double.NaN)
                        val l = if (item.has("l")) item.optDouble("l", Double.NaN) else item.optDouble("low", Double.NaN)
                        val cl = if (item.has("c")) item.optDouble("c", Double.NaN) else item.optDouble("close", Double.NaN)
                        val v = when {
                            item.has("v") -> item.optDouble("v", 0.0)
                            item.has("volume") -> item.optDouble("volume", 0.0)
                            else -> item.optDouble("vol", 0.0)
                        }
                        val c = Candle(tk, o, h, l, cl, v)
                        if (validCandle(c)) raw.add(c)
                    }
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }

        raw.sortBy { it.t }
        val dedup = ArrayList<Candle>(raw.size)
        for (c in raw) {
            if (dedup.isNotEmpty() && dedup.last().t == c.t) {
                dedup[dedup.lastIndex] = c
            } else {
                dedup.add(c)
            }
        }
        return dedup
    }

    fun resample(candles: List<Candle>, minutes: Int): List<Candle> {
        val bucketMs = minutes * 60_000L
        val out = ArrayList<Candle>()
        var current: Candle? = null
        for (c in candles) {
            val bucket = (c.t / bucketMs) * bucketMs
            if (current == null || current.t != bucket) {
                current = Candle(bucket, c.o, c.h, c.l, c.c, c.v)
                out.add(current)
            } else {
                val updated = current.copy(
                    h = max(current.h, c.h),
                    l = min(current.l, c.l),
                    c = c.c,
                    v = current.v + c.v
                )
                out[out.lastIndex] = updated
                current = updated
            }
        }
        return out
    }

    fun emaSeries(values: List<Double>, period: Int): List<Double?> {
        val out = MutableList<Double?>(values.size) { null }
        if (values.size < period || period <= 0) return out
        val k = 2.0 / (period + 1)
        var sum = 0.0
        for (i in 0 until period) sum += values[i]
        var prev = sum / period
        out[period - 1] = prev
        for (i in period until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
            out[i] = prev
        }
        return out
    }

    fun emaLast(values: List<Double>, period: Int): Double? {
        val s = emaSeries(values, period)
        for (i in s.indices.reversed()) {
            val v = s[i]
            if (v != null) return v
        }
        return null
    }

    fun rsiSeries(closes: List<Double>, period: Int = 14): List<Double?> {
        val out = MutableList<Double?>(closes.size) { null }
        if (closes.size <= period) return out
        var gains = 0.0
        var losses = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gains += diff else losses -= diff
        }
        var avgGain = gains / period
        var avgLoss = losses / period
        out[period] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            avgGain = (avgGain * (period - 1) + if (diff > 0) diff else 0.0) / period
            avgLoss = (avgLoss * (period - 1) + if (diff < 0) -diff else 0.0) / period
            out[i] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
        }
        return out
    }

    fun atrSeries(candles: List<Candle>, period: Int = 14): List<Double?> {
        val out = MutableList<Double?>(candles.size) { null }
        if (candles.size <= period) return out
        val trs = DoubleArray(candles.size)
        for (i in 1 until candles.size) {
            val c = candles[i]
            val p = candles[i - 1]
            trs[i] = max(c.h - c.l, max(abs(c.h - p.c), abs(c.l - p.c)))
        }
        var sum = 0.0
        for (j in 1..period) sum += trs[j]
        var prev = sum / period
        out[period] = prev
        for (m in (period + 1) until candles.size) {
            prev = (prev * (period - 1) + trs[m]) / period
            out[m] = prev
        }
        return out
    }

    fun atrLast(candles: List<Candle>, period: Int = 14): Double? {
        val s = atrSeries(candles, period)
        for (i in s.indices.reversed()) {
            val v = s[i]
            if (v != null) return v
        }
        return candles.lastOrNull()?.let { it.h - it.l }
    }

    fun vwapSeries(candles: List<Candle>): List<Double?> {
        val out = MutableList<Double?>(candles.size) { null }
        var cumPV = 0.0
        var cumV = 0.0
        var currentDay: Long? = null
        for (i in candles.indices) {
            val c = candles[i]
            val day = c.t / 86_400_000L
            if (day != currentDay) {
                currentDay = day
                cumPV = 0.0
                cumV = 0.0
            }
            val typical = (c.h + c.l + c.c) / 3.0
            val vol = if (c.v > 0.0) c.v else 1.0
            cumPV += typical * vol
            cumV += vol
            out[i] = if (cumV > 0.0) cumPV / cumV else null
        }
        return out
    }

    fun volumeProfile(candles: List<Candle>, rows: Int = 40, valueAreaPct: Double = 0.70): VolumeProfileResult? {
        if (candles.size < 10) return null
        var minPrice = Double.POSITIVE_INFINITY
        var maxPrice = Double.NEGATIVE_INFINITY
        for (c in candles) {
            if (c.l < minPrice) minPrice = c.l
            if (c.h > maxPrice) maxPrice = c.h
        }
        if (!minPrice.isFinite() || !maxPrice.isFinite() || maxPrice <= minPrice) return null
        val step = (maxPrice - minPrice) / rows
        val buckets = DoubleArray(rows)
        var total = 0.0
        for (c in candles) {
            val from = max(0, floor((c.l - minPrice) / step).toInt())
            val to = min(rows - 1, floor((c.h - minPrice) / step).toInt())
            val span = max(1, to - from + 1)
            val vol = if (c.v > 0.0) c.v else 1.0
            val per = vol / span
            for (b in from..to) buckets[b] += per
            total += vol
        }
        var pocIdx = 0
        for (i in 1 until rows) if (buckets[i] > buckets[pocIdx]) pocIdx = i
        val target = total * valueAreaPct
        var acc = buckets[pocIdx]
        var lo = pocIdx
        var hi = pocIdx
        while (acc < target && (lo > 0 || hi < rows - 1)) {
            val nextLo = if (lo > 0) buckets[lo - 1] else -1.0
            val nextHi = if (hi < rows - 1) buckets[hi + 1] else -1.0
            if (nextHi >= nextLo) {
                hi++
                acc += max(0.0, nextHi)
            } else {
                lo--
                acc += max(0.0, nextLo)
            }
        }
        fun bucketPrice(idx: Int) = minPrice + (idx + 0.5) * step
        val avgBucket = total / rows
        val hvn = ArrayList<Double>()
        val lvn = ArrayList<Double>()
        for (i in 0 until rows) {
            if (buckets[i] >= avgBucket * 1.5) hvn.add(bucketPrice(i))
            if (buckets[i] <= avgBucket * 0.4 && buckets[i] > 0.0) lvn.add(bucketPrice(i))
        }
        return VolumeProfileResult(
            poc = bucketPrice(pocIdx),
            vah = minPrice + (hi + 1) * step,
            valPrice = minPrice + lo * step,
            min = minPrice,
            max = maxPrice,
            step = step,
            totalVolume = total,
            hvn = hvn,
            lvn = lvn,
            candleCount = candles.size
        )
    }

    fun swingPoints(candles: List<Candle>, pivot: Int = 3): SwingPoints {
        val highs = ArrayList<SwingPoint>()
        val lows = ArrayList<SwingPoint>()
        if (candles.size <= pivot * 2) return SwingPoints(highs, lows)
        for (i in pivot until (candles.size - pivot)) {
            var isHigh = true
            var isLow = true
            for (j in 1..pivot) {
                if (candles[i].h < candles[i - j].h || candles[i].h < candles[i + j].h) isHigh = false
                if (candles[i].l > candles[i - j].l || candles[i].l > candles[i + j].l) isLow = false
            }
            if (isHigh) highs.add(SwingPoint(i, candles[i].t, candles[i].h))
            if (isLow) lows.add(SwingPoint(i, candles[i].t, candles[i].l))
        }
        return SwingPoints(highs, lows)
    }

    fun adxSeries(candles: List<Candle>, period: Int = 14): List<Double?> {
        val n = candles.size
        val out = MutableList<Double?>(n) { null }
        if (n <= period * 2) return out
        val tr = DoubleArray(n)
        val plusDM = DoubleArray(n)
        val minusDM = DoubleArray(n)
        for (i in 1 until n) {
            val c = candles[i]
            val prev = candles[i - 1]
            tr[i] = max(c.h - c.l, max(abs(c.h - prev.c), abs(c.l - prev.c)))
            val up = c.h - prev.h
            val down = prev.l - c.l
            plusDM[i] = if (up > down && up > 0.0) up else 0.0
            minusDM[i] = if (down > up && down > 0.0) down else 0.0
        }
        fun wilderSmooth(arr: DoubleArray): DoubleArray {
            val res = DoubleArray(n) { Double.NaN }
            var sum = 0.0
            for (i in 1..period) sum += arr[i]
            res[period] = sum
            for (j in (period + 1) until n) {
                res[j] = res[j - 1] - res[j - 1] / period + arr[j]
            }
            return res
        }
        val sTR = wilderSmooth(tr)
        val sPlus = wilderSmooth(plusDM)
        val sMinus = wilderSmooth(minusDM)
        val dx = DoubleArray(n) { Double.NaN }
        for (k in period until n) {
            if (sTR[k].isNaN() || sTR[k] == 0.0) continue
            val pDI = 100.0 * sPlus[k] / sTR[k]
            val mDI = 100.0 * sMinus[k] / sTR[k]
            val denom = pDI + mDI
            dx[k] = if (denom > 0.0) 100.0 * abs(pDI - mDI) / denom else 0.0
        }
        var firstIdx = -1
        var acc = 0.0
        var cnt = 0
        for (m in period until n) {
            if (dx[m].isNaN()) continue
            acc += dx[m]
            cnt++
            if (cnt == period) {
                firstIdx = m
                out[m] = acc / period
                break
            }
        }
        if (firstIdx < 0) return out
        for (q in (firstIdx + 1) until n) {
            val prev = out[q - 1] ?: continue
            out[q] = if (dx[q].isNaN()) prev else (prev * (period - 1) + dx[q]) / period
        }
        return out
    }

    fun adxLast(candles: List<Candle>, period: Int = 14): Double? {
        val s = adxSeries(candles, period)
        for (i in s.indices.reversed()) {
            val v = s[i]
            if (v != null) return v
        }
        return null
    }

    fun atrPercentile(candles: List<Candle>, period: Int = 14, lookback: Int = 120): Int? {
        val series = atrSeries(candles, period).filterNotNull()
        if (series.size < 30) return null
        val windowVals = series.takeLast(lookback)
        val current = windowVals.last()
        var below = 0
        var equal = 0
        for (v in windowVals) {
            if (v < current) below++ else if (v == current) equal++
        }
        return round(((below + equal / 2.0) / windowVals.size) * 100.0).toInt()
    }

    fun marketRegime(rawCandles: List<Candle>): MarketRegime {
        val candles = sanitizeCandles(rawCandles)
        if (candles.size < 60) {
            return MarketRegime("unknown", null, null, null, null)
        }
        val closes = candles.map { it.c }
        val atr = atrLast(candles, 14)
        val pct = atrPercentile(candles, 14, 120)
        val adx = adxLast(candles, 14)
        val ema200 = emaLast(closes, 200) ?: emaLast(closes, 50)
        val last = candles.last().c
        val direction = if (ema200 != null) (if (last > ema200) "LONG" else "SHORT") else null
        val ratio = if (atr != null && last > 0.0) atr / last else null

        val type = when {
            ratio != null && ratio < 0.00012 -> "dead"
            ratio != null && ratio > 0.0016 -> "volatile"
            pct != null && pct <= 8 && ratio != null && ratio < 0.0003 -> "dead"
            pct != null && pct >= 90 && ratio != null && ratio > 0.0009 -> "volatile"
            adx != null && adx >= 25.0 && direction != null -> "trend"
            else -> "range"
        }
        return MarketRegime(
            type = type,
            direction = direction,
            adx = adx?.let { round(it * 10.0) / 10.0 },
            atrPercentile = pct,
            atr = atr,
            atrRatio = ratio,
            ema200 = ema200
        )
    }

    fun setCandles(candles1m: List<Candle>, candles5mNative: List<Candle>?, candles15mNative: List<Candle>?) {
        val c1 = sanitizeCandles(candles1m)
        val n5 = candles5mNative?.let { sanitizeCandles(it) }.orEmpty()
        val n15 = candles15mNative?.let { sanitizeCandles(it) }.orEmpty()
        synchronized(lock) {
            store1m = c1
            store5m = if (n5.size >= 50) n5 else resample(c1, 5)
            store15m = if (n15.size >= 30) n15 else resample(c1, 15)
        }
    }

    fun getCandles(tf: String): List<Candle> {
        synchronized(lock) {
            return when (tf) {
                "5m" -> store5m
                "15m" -> store15m
                else -> store1m
            }
        }
    }
}

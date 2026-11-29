package com.example.engine

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

class FlowEngine {
    companion object {
        const val VERSION = "42.0.0"
        private const val MAX_TRADES = 5000
        private const val MAX_CVD_POINTS = 240
        private const val MAX_DELTA_POINTS = 240
        private const val PRESSURE_WINDOW_MS = 30L * 60_000L
    }

    private val lock = Any()
    private val trades = ArrayDeque<TradeDeal>()
    private val seenTradeKeys = HashSet<String>()
    private var cvd = 0.0
    private var buyVolume = 0.0
    private var sellVolume = 0.0
    private var lastDelta = 0.0
    private var currentMinute: Long? = null
    private var currentMinuteDelta = 0.0
    private var currentMinuteBuy = 0.0
    private var currentMinuteSell = 0.0
    private val deltaSeries = ArrayDeque<Double>()
    private val cvdSeries = ArrayDeque<FlowPoint>()
    private var lastTradeAt = 0L

    private fun tradeKey(trade: TradeDeal): String {
        if (!trade.id.isNullOrBlank()) return "id:${trade.id}"
        return "${trade.t}|${trade.price}|${trade.qty}|${trade.side}"
    }

    fun hydrateFromLocalMinutes(points: List<Triple<Long, Double, Double>>) {
        synchronized(lock) {
            if (cvdSeries.isNotEmpty() || points.isEmpty()) return
            val sorted = points.sortedBy { it.first }.takeLast(MAX_CVD_POINTS)
            for ((ts, delta, storedCvd) in sorted) {
                deltaSeries.addLast(delta)
                if (deltaSeries.size > MAX_DELTA_POINTS) deltaSeries.removeFirst()
                cvdSeries.addLast(FlowPoint(ts, storedCvd))
                if (cvdSeries.size > MAX_CVD_POINTS) cvdSeries.removeFirst()
                lastDelta = delta
                cvd = storedCvd
                currentMinute = ts
            }
        }
    }

    fun normalizeDeal(d: JSONObject): TradeDeal? {
        val price = when {
            d.has("p") -> d.optDouble("p", Double.NaN)
            d.has("price") -> d.optDouble("price", Double.NaN)
            else -> Double.NaN
        }
        val qty = when {
            d.has("v") -> d.optDouble("v", Double.NaN)
            d.has("vol") -> d.optDouble("vol", Double.NaN)
            d.has("quantity") -> d.optDouble("quantity", Double.NaN)
            d.has("amount") -> d.optDouble("amount", Double.NaN)
            else -> Double.NaN
        }
        var t = when {
            d.has("t") -> d.optLong("t", 0L)
            d.has("time") -> d.optLong("time", 0L)
            d.has("timestamp") -> d.optLong("timestamp", 0L)
            else -> 0L
        }
        if (t <= 0L) t = System.currentTimeMillis()
        if (t < 100_000_000_000L) t *= 1000L

        val side: String? = when {
            d.has("T") -> if (d.optInt("T", 0) == 1) "buy" else "sell"
            d.has("side") -> if (d.optString("side").lowercase().contains("sell")) "sell" else "buy"
            d.has("type") -> if (d.optString("type").lowercase().contains("sell")) "sell" else "buy"
            d.has("isBuyerMaker") -> if (d.optBoolean("isBuyerMaker")) "sell" else "buy"
            d.has("maker") -> if (d.optBoolean("maker")) "sell" else "buy"
            else -> null
        }

        if (!price.isFinite() || !qty.isFinite() || price <= 0.0 || qty <= 0.0 || side == null) return null
        val id = when {
            d.has("i") && !d.isNull("i") -> d.optString("i")
            d.has("id") && !d.isNull("id") -> d.optString("id")
            else -> null
        }
        return TradeDeal(t = t, price = price, qty = qty, side = side, id = id)
    }

    private fun closeMinuteIfNeeded(tradeTime: Long): Triple<Long, Double, Double>? {
        val minute = (floor(tradeTime / 60_000.0).toLong()) * 60_000L
        val cur = currentMinute
        if (cur == null) {
            currentMinute = minute
            return null
        }
        if (minute > cur) {
            val closedDelta = currentMinuteDelta
            val closedCvd = cvd
            val closedTs = cur
            lastDelta = closedDelta
            deltaSeries.addLast(closedDelta)
            if (deltaSeries.size > MAX_DELTA_POINTS) deltaSeries.removeFirst()
            cvdSeries.addLast(FlowPoint(closedTs, closedCvd))
            if (cvdSeries.size > MAX_CVD_POINTS) cvdSeries.removeFirst()
            currentMinute = minute
            currentMinuteDelta = 0.0
            currentMinuteBuy = 0.0
            currentMinuteSell = 0.0
            return Triple(closedTs, closedDelta, closedCvd)
        }
        return null
    }

    fun ingestDealsJson(responseText: String): Pair<Int, List<Triple<Long, Double, Double>>> {
        val list: JSONArray? = try {
            val trimmed = responseText.trim()
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val obj = JSONObject(trimmed)
                val data = obj.opt("data")
                when (data) {
                    is JSONArray -> data
                    is JSONObject -> data.optJSONArray("list")
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
        if (list == null) return 0 to emptyList()

        val normalized = ArrayList<TradeDeal>(list.length())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val deal = normalizeDeal(item)
            if (deal != null) normalized.add(deal)
        }
        normalized.sortBy { it.t }

        var added = 0
        val closedMinutes = ArrayList<Triple<Long, Double, Double>>()
        synchronized(lock) {
            for (trade in normalized) {
                val key = tradeKey(trade)
                if (!seenTradeKeys.add(key)) continue
                val closed = closeMinuteIfNeeded(trade.t)
                if (closed != null) closedMinutes.add(closed)

                val signed = if (trade.side == "buy") trade.qty else -trade.qty
                cvd += signed
                currentMinuteDelta += signed
                if (trade.side == "buy") {
                    buyVolume += trade.qty
                    currentMinuteBuy += trade.qty
                } else {
                    sellVolume += trade.qty
                    currentMinuteSell += trade.qty
                }
                trades.addLast(trade)
                while (trades.size > MAX_TRADES) {
                    val removed = trades.removeFirst()
                    seenTradeKeys.remove(tradeKey(removed))
                }
                lastTradeAt = trade.t
                added++
            }
        }
        return added to closedMinutes
    }

    fun getSnapshot(): FlowSnapshot {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val cutoff = now - PRESSURE_WINDOW_MS
            var winBuy = 0.0
            var winSell = 0.0
            for (i in trades.indices.reversed()) {
                val tr = trades[i]
                if (tr.t < cutoff) break
                if (tr.side == "buy") winBuy += tr.qty else winSell += tr.qty
            }

            val total = buyVolume + sellVolume
            val winTotal = winBuy + winSell
            val liveDelta = deltaSeries.toMutableList().apply { add(currentMinuteDelta) }
            val liveCvd = cvdSeries.toMutableList().apply {
                add(FlowPoint(currentMinute ?: now, cvd))
            }

            return FlowSnapshot(
                cvd = cvd,
                cvdSeries = liveCvd,
                deltaSeries = liveDelta,
                lastDelta = if (currentMinuteDelta != 0.0) currentMinuteDelta else lastDelta,
                closedLastDelta = lastDelta,
                buyVolume = buyVolume,
                sellVolume = sellVolume,
                buyPressure = if (total > 0.0) buyVolume / total else null,
                sellPressure = if (total > 0.0) sellVolume / total else null,
                buyVolumeWindow = winBuy,
                sellVolumeWindow = winSell,
                buyPressureWindow = if (winTotal > 0.0) winBuy / winTotal else null,
                sellPressureWindow = if (winTotal > 0.0) winSell / winTotal else null,
                currentMinuteBuy = currentMinuteBuy,
                currentMinuteSell = currentMinuteSell,
                tradeCount = trades.size,
                lastTradeAt = lastTradeAt
            )
        }
    }

    fun resetSession() {
        synchronized(lock) {
            cvd = 0.0
            buyVolume = 0.0
            sellVolume = 0.0
            deltaSeries.clear()
            cvdSeries.clear()
            currentMinuteDelta = 0.0
            currentMinuteBuy = 0.0
            currentMinuteSell = 0.0
        }
    }
}

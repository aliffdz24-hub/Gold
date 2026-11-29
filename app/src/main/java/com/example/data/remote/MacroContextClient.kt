package com.example.data.remote

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

private const val TAG = "MacroContextClient"

data class MacroInstrumentQuote(
    val ticker: String,
    val displayName: String,
    val price: Double,
    val previousClose: Double,
    val changePercent: Double,
    val seriesPoints: List<Double>
)

data class MacroCorrelationSnapshot(
    val dxy: MacroInstrumentQuote,
    val treasury10y: MacroInstrumentQuote?,
    val dxyGoldPearson: Double?,
    val goldMacroAlignment: String, // "BULLISH", "BEARISH", "NEUTRAL"
    val alignmentLabelAr: String,
    val contextSummaryAr: String,
    val fetchedAtMs: Long = System.currentTimeMillis()
)

class MacroContextClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun fetchMacroCorrelation(
        recentXauPricesChronological: List<Double> = emptyList()
    ): MacroCorrelationSnapshot = withContext(Dispatchers.IO) {
        try {
            val dxy = fetchYahooQuote("DX-Y.NYB", "مؤشر الدولار (DXY)")
            val tnx = runCatching { fetchYahooQuote("^TNX", "عائد السندات 10Y") }.getOrNull()

            val pearson = computePearson(dxy.seriesPoints, recentXauPricesChronological)

            // Inverse relationship: DXY & US10Y dropping supports Gold; rising pressures Gold
            val dxyChg = dxy.changePercent
            val tnxChg = tnx?.changePercent ?: 0.0
            val combinedMacroDelta = dxyChg + (tnxChg * 0.35)

            val (alignment, labelAr, summaryAr) = when {
                combinedMacroDelta <= -0.10 -> Triple(
                    "BULLISH",
                    "داعم لصعود الذهب",
                    buildSummary(dxy, tnx, "تراجع الدولار/العوائد يخفف الضغط على XAU/USDT ويدعم الاتجاه الصاعد.")
                )
                combinedMacroDelta >= 0.10 -> Triple(
                    "BEARISH",
                    "ضاغط على الذهب",
                    buildSummary(dxy, tnx, "صعود الدولار/العوائد يشكل مقاومة إضافية أمام ارتفاع XAU/USDT.")
                )
                else -> Triple(
                    "NEUTRAL",
                    "تأثير كلي متوازن",
                    buildSummary(dxy, tnx, "استقرار نسبي في الدولار والعوائد مع ترقب المحفزات القادمة.")
                )
            }

            MacroCorrelationSnapshot(
                dxy = dxy,
                treasury10y = tnx,
                dxyGoldPearson = pearson,
                goldMacroAlignment = alignment,
                alignmentLabelAr = labelAr,
                contextSummaryAr = summaryAr
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch live DXY/Yields macro quotes", e)
            throw e
        }
    }

    private fun buildSummary(
        dxy: MacroInstrumentQuote,
        tnx: MacroInstrumentQuote?,
        conclusion: String
    ): String {
        val dxyStr = String.format(Locale.US, "%.2f (%+.2f%%)", dxy.price, dxy.changePercent)
        val tnxStr = tnx?.let {
            " · عائد 10Y عند ${String.format(Locale.US, "%.3f%% (%+.2f%%)", it.price, it.changePercent)}"
        } ?: ""
        return "DXY عند $dxyStr$tnxStr. $conclusion"
    }

    private fun fetchYahooQuote(symbol: String, displayName: String): MacroInstrumentQuote {
        val encoded = URLEncoder.encode(symbol, "UTF-8")
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?range=1d&interval=15m"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) GoldScalpPro/42.0")
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("تعذر جلب بيانات $displayName (HTTP ${res.code})")
            }
            val raw = res.body?.string().orEmpty()
            return parseYahooChartJson(raw, symbol, displayName)
        }
    }

    internal fun parseYahooChartJson(
        rawJson: String,
        symbol: String,
        displayName: String
    ): MacroInstrumentQuote {
        val root = JSONObject(rawJson)
        val chart = root.getJSONObject("chart")
        val resultArr = chart.optJSONArray("result")
            ?: throw IllegalStateException("بيانات $displayName غير متاحة حالياً.")
        if (resultArr.length() == 0) {
            throw IllegalStateException("لم تُرجع Yahoo Finance بيانات لـ $displayName.")
        }
        val first = resultArr.getJSONObject(0)
        val meta = first.getJSONObject("meta")
        val price = meta.optDouble("regularMarketPrice", Double.NaN)
        val prevClose = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", price))
        if (!price.isFinite() || price <= 0.0) {
            throw IllegalStateException("سعر $displayName غير صالح في الاستجابة.")
        }
        val changePct = if (prevClose.isFinite() && prevClose > 0.0) {
            ((price - prevClose) / prevClose) * 100.0
        } else {
            0.0
        }

        val series = ArrayList<Double>()
        val quoteArr = first.optJSONObject("indicators")?.optJSONArray("quote")
        val closeArr = quoteArr?.optJSONObject(0)?.optJSONArray("close")
        if (closeArr != null) {
            for (i in 0 until closeArr.length()) {
                if (!closeArr.isNull(i)) {
                    val v = closeArr.optDouble(i, Double.NaN)
                    if (v.isFinite() && v > 0.0) series.add(v)
                }
            }
        }

        return MacroInstrumentQuote(
            ticker = symbol,
            displayName = displayName,
            price = price,
            previousClose = prevClose,
            changePercent = changePct,
            seriesPoints = series
        )
    }

    internal fun computePearson(seriesA: List<Double>, seriesB: List<Double>): Double? {
        val n = minOf(seriesA.size, seriesB.size)
        if (n < 5) return null
        val a = seriesA.takeLast(n)
        val b = seriesB.takeLast(n)
        val meanA = a.sum() / n
        val meanB = b.sum() / n
        var num = 0.0
        var denA = 0.0
        var denB = 0.0
        for (i in 0 until n) {
            val da = a[i] - meanA
            val db = b[i] - meanB
            num += da * db
            denA += da * da
            denB += db * db
        }
        val denom = sqrt(denA * denB)
        if (denom <= 1e-12) return null
        return (num / denom).coerceIn(-1.0, 1.0)
    }
}

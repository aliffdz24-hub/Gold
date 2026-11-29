package com.example.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "MarketNewsRepo"

enum class NewsGoldImpact(val labelAr: String) {
    BULLISH("داعم لصعود الذهب"),
    BEARISH("ضاغط لهبوط الذهب"),
    NEUTRAL("تأثير محايد")
}

data class RawFinancialHeadline(
    val id: Int,
    val title: String,
    val source: String,
    val publishedAt: String,
    val url: String
)

data class MarketNewsItem(
    val id: String,
    val title: String,
    val originalTitle: String,
    val source: String,
    val publishedAt: String,
    val url: String,
    val xauImpact: NewsGoldImpact,
    val impactStrength: String,
    val priceContextNote: String
)

data class MarketNewsDigest(
    val symbol: String,
    val sourcePipeline: String,
    val macroContextSummary: String,
    val overallBias: NewsGoldImpact,
    val items: List<MarketNewsItem>,
    val fetchedAtMs: Long = System.currentTimeMillis()
)

interface MarketNewsRepository {
    suspend fun fetchMarketNews(
        symbol: String = "XAU_USDT",
        currentPrice: Double? = null
    ): MarketNewsDigest
}

class InternalMarketNewsRepository : MarketNewsRepository {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    override suspend fun fetchMarketNews(
        symbol: String,
        currentPrice: Double?
    ): MarketNewsDigest {
        val liveHeadlines = withContext(Dispatchers.IO) {
            fetchLiveFinancialRss()
        }
        if (liveHeadlines.isEmpty()) {
            throw IllegalStateException("تعذر جلب أخبار مالية حية للذهب حالياً من مصادر الأخبار. تحقق من اتصال الإنترنت وأعد المحاولة.")
        }
        return InternalGoldAiEngine.analyzeMarketNewsLocally(
            symbol = symbol,
            currentPrice = currentPrice,
            headlines = liveHeadlines
        )
    }

    private fun fetchLiveFinancialRss(): List<RawFinancialHeadline> {
        val urls = listOf(
            "https://news.google.com/rss/search?q=gold+price+OR+XAUUSD+OR+Federal+Reserve+interest+rates&hl=en-US&gl=US&ceid=US:en",
            "https://feeds.finance.yahoo.com/rss/2.0/headline?s=GC=F&region=US&lang=en-US"
        )
        for (feedUrl in urls) {
            try {
                val req = Request.Builder()
                    .url(feedUrl)
                    .header("User-Agent", "GoldScalpPro-Android/42.0")
                    .header("Accept", "application/rss+xml, application/xml, text/xml")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use
                    val xml = res.body?.string().orEmpty()
                    val parsed = parseRssXml(xml)
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "RSS feed fetch failed for $feedUrl: ${e.message}")
            }
        }
        return emptyList()
    }

    internal fun parseRssXml(xml: String, maxItems: Int = 6): List<RawFinancialHeadline> {
        if (xml.isBlank()) return emptyList()
        val items = ArrayList<RawFinancialHeadline>()
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var insideItem = false
        var currentTag = ""
        var title = ""
        var link = ""
        var pubDate = ""
        var source = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && items.size < maxItems) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.orEmpty().lowercase(Locale.US)
                    if (currentTag == "item") {
                        insideItem = true
                        title = ""
                        link = ""
                        pubDate = ""
                        source = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideItem) {
                        val text = parser.text.orEmpty().trim()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> title += text
                                "link" -> link += text
                                "pubdate" -> pubDate += text
                                "source" -> source += text
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val endTag = parser.name.orEmpty().lowercase(Locale.US)
                    if (endTag == "item" && insideItem) {
                        insideItem = false
                        val cleanTitle = cleanHeadline(title)
                        val cleanLink = link.trim()
                        if (cleanTitle.isNotBlank() && cleanLink.isNotBlank()) {
                            val inferredSource = source.trim().ifBlank {
                                val dashIdx = cleanTitle.lastIndexOf(" - ")
                                if (dashIdx > 8) cleanTitle.substring(dashIdx + 3).trim() else "Market Feed"
                            }
                            items.add(
                                RawFinancialHeadline(
                                    id = items.size + 1,
                                    title = cleanTitle,
                                    source = inferredSource,
                                    publishedAt = formatRssDate(pubDate.trim()),
                                    url = cleanLink
                                )
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }
        return items
    }

    private fun cleanHeadline(raw: String): String {
        return raw.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .trim()
    }

    private fun formatRssDate(rawDate: String): String {
        if (rawDate.isBlank()) return "اليوم"
        val parts = rawDate.split(" ")
        return if (parts.size >= 5) {
            val timePart = parts[4].take(5)
            "${parts[1]} ${parts[2]} · $timePart"
        } else {
            rawDate.take(20)
        }
    }
}

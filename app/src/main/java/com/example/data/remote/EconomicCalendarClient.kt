package com.example.data.remote

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

private const val TAG = "EconomicCalendarClient"
private const val CALENDAR_FEED_URL = "https://nfs.faireconomy.media/ff_calendar_thisweek.json"

data class EconomicCalendarEvent(
    val id: String,
    val title: String,
    val country: String,
    val timestampMs: Long,
    val formattedDateTime: String,
    val impact: String, // "High", "Medium", "Low", "Holiday"
    val forecast: String,
    val previous: String,
    val goldSensitivityNote: String
)

class EconomicCalendarClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun fetchWeeklyCalendar(): List<EconomicCalendarEvent> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(CALENDAR_FEED_URL)
                .header("User-Agent", "GoldScalpPro-Android/42.0")
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    throw IllegalStateException("تعذر جلب المفكرة الاقتصادية (HTTP ${res.code})")
                }
                val body = res.body?.string().orEmpty()
                if (body.isBlank()) {
                    throw IllegalStateException("استجابة المفكرة الاقتصادية فارغة.")
                }
                parseCalendarJson(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch live economic calendar", e)
            throw e
        }
    }

    internal fun parseCalendarJson(rawJson: String): List<EconomicCalendarEvent> {
        val arr = JSONArray(rawJson)
        val out = ArrayList<EconomicCalendarEvent>(arr.length())
        val displayFmt = SimpleDateFormat("EEE dd MMM · HH:mm", Locale.getDefault())

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val country = obj.optString("country").trim().uppercase(Locale.US)
            val dateStr = obj.optString("date").trim()
            val impact = obj.optString("impact", "Low").trim()
            val forecast = obj.optString("forecast").trim()
            val previous = obj.optString("previous").trim()

            if (title.isBlank() || dateStr.isBlank()) continue
            val ts = parseIsoDate(dateStr) ?: continue

            out.add(
                EconomicCalendarEvent(
                    id = "${country}_${ts}_${title.hashCode()}",
                    title = title,
                    country = country,
                    timestampMs = ts,
                    formattedDateTime = displayFmt.format(ts),
                    impact = impact,
                    forecast = forecast.ifBlank { "—" },
                    previous = previous.ifBlank { "—" },
                    goldSensitivityNote = classifyGoldImpact(title, country, impact)
                )
            )
        }
        return out.sortedBy { it.timestampMs }
    }

    private fun parseIsoDate(raw: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US).apply {
                    if (p.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = fmt.parse(raw)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun classifyGoldImpact(title: String, country: String, impact: String): String {
        val lower = title.lowercase(Locale.US)
        return when {
            country == "USD" && (lower.contains("cpi") || lower.contains("pce") || lower.contains("inflation")) ->
                "تأثير مباشر وقوي على XAU/USDT: ارتفاع التضخم يضغط على الذهب، وتباطؤه يدعم الصعود."
            country == "USD" && (lower.contains("fomc") || lower.contains("fed") || lower.contains("rate")) ->
                "حدث حاسم للفائدة والدولار: يرفع تقلب الذهب XAU/USDT خلال الدقائق الأولى للصدور."
            country == "USD" && (lower.contains("non-farm") || lower.contains("payroll") || lower.contains("unemployment") || lower.contains("jolts")) ->
                "بيانات التوظيف الأمريكية: أرقام أضعف من المتوقع تدعم صعود الذهب والعكس صحيح."
            country == "USD" && impact.equals("High", ignoreCase = true) ->
                "خبر أمريكي عالي التأثير: توقع اتساع السبريد وتقلبات حادة في XAU/USDT."
            impact.equals("High", ignoreCase = true) ->
                "حدث اقتصادي عالي التأثير ($country) قد يحرك شهية المخاطرة والملاذات الآمنة."
            else ->
                "متابعة سياقية لعملة $country وتأثيرها الثانوي على الدولار والذهب."
        }
    }
}

package com.example.data.remote

import com.example.data.local.PriceAlertEntity
import com.example.engine.ScalpSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.round

data class DiscoveredTelegramSubscriber(
    val chatId: String,
    val chatTitle: String = "",
    val startedBot: Boolean = false
)

data class TelegramSyncResult(
    val ok: Boolean,
    val chatId: String? = null,
    val chatIds: List<String> = emptyList(),
    val newlyAddedIds: List<String> = emptyList(),
    val startRequestIds: List<String> = emptyList(),
    val maxUpdateId: Long? = null,
    val chatTitle: String? = null,
    val botUsername: String? = null,
    val error: String? = null,
    val subscribers: List<DiscoveredTelegramSubscriber> = emptyList()
)

data class TelegramSendResult(
    val ok: Boolean,
    val skipped: Boolean = false,
    val sentCount: Int = 0,
    val failedCount: Int = 0,
    val error: String? = null
)

class TelegramClient(
    private val apiBaseUrl: String = "https://api.telegram.org"
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val claimsLock = Any()
    private val claims = HashMap<String, Long>()

    private fun esc(text: Any?): String {
        return (text?.toString() ?: "")
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun fmt(v: Double): String {
        return String.format("%.2f", round(v * 100.0) / 100.0)
    }

    fun fingerprint(signal: ScalpSignal): String {
        val roundedEntry = round(signal.entry * 2.0) / 2.0
        return "${signal.strategy}|${signal.direction}|$roundedEntry"
    }

    private fun strategyLabelAr(strategy: String): String = when (strategy) {
        "GOLD_PRIME" -> "النخبة الذهبية (Gold Prime)"
        "SESSION_ORB" -> "اختراق افتتاح الجلسة (Session ORB)"
        "TREND_PULLBACK" -> "ارتداد الاتجاه (Trend Pullback)"
        "MEAN_REVERSION" -> "ارتداد التشبع (Mean Reversion)"
        "ASIAN_SWEEP" -> "كنس سيولة آسيا (Asian Sweep)"
        "SMC_SUPPLY_DEMAND" -> "العرض والطلب الذكي (SMC)"
        else -> strategy.replace('_', ' ')
    }

    private fun sessionLabelAr(session: String): String = when (session) {
        "london-ny-overlap" -> "تداخل لندن ونيويورك"
        "new-york" -> "جلسة نيويورك"
        "london" -> "جلسة لندن"
        "asia" -> "جلسة آسيا"
        else -> "خارج الذروة"
    }

    private fun effectiveTp3(signal: ScalpSignal): Double {
        if (signal.takeProfit3 > 0.0) return signal.takeProfit3
        val step = max(signal.risk, kotlin.math.abs(signal.takeProfit - signal.entry) * 0.5)
        return if (signal.direction == "LONG") signal.takeProfit + step else signal.takeProfit - step
    }

    fun formatSignal(signal: ScalpSignal): String {
        val isLong = signal.direction == "LONG"
        val arrow = if (isLong) "🟢 شراء (LONG)" else "🔴 بيع (SHORT)"
        val tp3 = effectiveTp3(signal)
        val lines = ArrayList<String>()
        lines.add("⚡ <b>صفقة ذهب عالية الدقة — ${esc(strategyLabelAr(signal.strategy))}</b>")
        lines.add("$arrow · <b>${esc(signal.symbol)}</b> (عقود MEXC)")
        lines.add("━━━━━━━━━━━━━━━")
        lines.add("🎯 <b>دخول:</b> <b>${fmt(signal.entry)}</b>")
        lines.add("🛑 <b>وقف خسارة:</b> <b>${fmt(signal.stopLoss)}</b>")
        lines.add("✅ <b>أخذ ربح 1:</b> <b>${fmt(signal.takeProfit1)}</b>")
        lines.add("✅ <b>أخذ ربح 2:</b> <b>${fmt(signal.takeProfit)}</b>")
        lines.add("🏆 <b>أخذ ربح 3:</b> <b>${fmt(tp3)}</b>")
        lines.add("━━━━━━━━━━━━━━━")
        lines.add("📊 <b>نسبة التقييم:</b> <b>${signal.score}%</b> · العائد للمخاطرة 1:${esc(signal.riskReward)}")
        lines.add("🕒 <b>الجلسة:</b> ${esc(sessionLabelAr(signal.session))}")
        if (signal.cvdStrength != null) {
            val divTag = if (signal.cvdDivergence) " · تباعد إيجابي ✓" else ""
            lines.add("🌊 <b>قوة السيولة (CVD):</b> ${signal.cvdStrength}%$divTag")
        }
        signal.analyst?.let { a ->
            lines.add("🧠 <b>تأكيد المحلّل الداخلي:</b> ثقة ${a.confidence}%")
            a.notes.take(2).forEach { n -> lines.add("• ${esc(n)}") }
        }
        val secondsLeft = max(0L, round((signal.expiresAt - System.currentTimeMillis()) / 1000.0).toLong())
        lines.add("⏳ <b>صلاحية الدخول:</b> <b>${secondsLeft} ثانية</b>")
        lines.add("⚠️ تنبيه تحليل فني آلي — التزم بوقف الخسارة وإدارة المخاطر.")
        return lines.joinToString("\n")
    }

    private fun claimFingerprint(fp: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(claimsLock) {
            val it = claims.entries.iterator()
            while (it.hasNext()) {
                if (now - it.next().value > 600_000L) it.remove()
            }
            val existing = claims[fp]
            if (existing != null && now - existing < 600_000L) return false
            claims[fp] = now
            return true
        }
    }

    private fun releaseFingerprint(fp: String) {
        synchronized(claimsLock) {
            claims.remove(fp)
        }
    }

    suspend fun sendSignal(signal: ScalpSignal, botToken: String, chatId: String, enabled: Boolean): TelegramSendResult {
        if (!enabled) return TelegramSendResult(ok = false, skipped = true, error = "TELEGRAM_DISABLED")
        if (signal.score < 90) {
            return TelegramSendResult(ok = false, skipped = true, error = "BELOW_90_THRESHOLD")
        }
        if (System.currentTimeMillis() > signal.expiresAt) {
            return TelegramSendResult(ok = false, skipped = true, error = "SIGNAL_EXPIRED")
        }
        val fp = fingerprint(signal)
        if (!claimFingerprint(fp)) {
            return TelegramSendResult(ok = true, skipped = true, error = "DUPLICATE_GLOBAL")
        }
        val result = sendMessage(botToken, chatId, formatSignal(signal))
        if (!result.ok) releaseFingerprint(fp)
        return result
    }

    suspend fun sendTest(botToken: String, chatId: String): TelegramSendResult {
        return sendMessage(
            botToken,
            chatId,
            "✅ <b>تم ربط GoldScalp Pro بنجاح</b>\nستصلك الصفقات بالعربي (دخول / وقف خسارة / أخذ ربح 1 و 2 و 3) عند توفر نسبة قوة 90% فأكثر."
        )
    }

    suspend fun sendBotActivatedWelcome(botToken: String, targetChatId: String): TelegramSendResult {
        val html = buildString {
            appendLine("✅ <b>البوت مفعل لإرسال الإشارات!</b>")
            appendLine("أهلاً بك في <b>GoldScalp Pro</b> — تم اشتراك حسابك تلقائياً.")
            appendLine("━━━━━━━━━━━━━━━")
            appendLine("• تصلك صفقات الذهب <b>XAU/USDT</b> عالية الدقة (<b>90% فأكثر</b>) بالعربي:")
            appendLine("  دخول · وقف خسارة · أخذ ربح 1 / 2 / 3")
            append("• تصلك تنبيهات الأسعار والتقلبات السريعة تلقائياً عند اتصال الجهاز بالإنترنت.")
        }
        return sendMessageSingle(botToken, targetChatId, html)
    }

    suspend fun sendPriceAlert(
        alert: PriceAlertEntity,
        currentPrice: Double,
        botToken: String,
        chatId: String,
        enabled: Boolean
    ): TelegramSendResult {
        if (!enabled) return TelegramSendResult(ok = false, skipped = true, error = "TELEGRAM_DISABLED")
        val isAbove = alert.condition == "ABOVE"
        val icon = if (isAbove) "📈" else "📉"
        val condLabel = if (isAbove) "وصل السعر أو تجاوز الهدف (≥)" else "هبط السعر أو وصل للهدف (≤)"
        val targetStr = String.format(Locale.US, "%.2f", alert.targetPrice)
        val currStr = String.format(Locale.US, "%.2f", currentPrice)
        val lines = buildList {
            add("🔔 <b>تنبيه سعر الذهب — ${esc(alert.symbol)}</b>")
            add("$icon $condLabel")
            add("━━━━━━━━━━━━━━━")
            add("🎯 السعر المستهدف: <b>$targetStr</b>")
            add("💰 السعر الحالي: <b>$currStr</b>")
            if (alert.note.isNotBlank()) {
                add("📝 ملاحظة: ${esc(alert.note)}")
            }
            add(if (alert.oneShot) "🔒 تم إيقاف التنبيه تلقائياً بعد التحقق (مرة واحدة)." else "🔄 التنبيه مستمر (التهدئة: 15 دقيقة).")
        }
        return sendMessage(botToken, chatId, lines.joinToString("\n"))
    }

    suspend fun sendHighVolatilityAlert(
        symbol: String,
        currentPrice: Double,
        minPrice5m: Double,
        maxPrice5m: Double,
        swingPercent5m: Double,
        netChangePercent5m: Double,
        thresholdPercent: Double,
        direction: String,
        botToken: String,
        chatId: String,
        enabled: Boolean
    ): TelegramSendResult {
        if (!enabled) return TelegramSendResult(ok = false, skipped = true, error = "TELEGRAM_DISABLED")
        val dirBadge = when (direction) {
            "UP" -> "📈 تسارع صاعد حاد"
            "DOWN" -> "📉 هبوط حاد"
            else -> "⚡ تذبذب سريع"
        }
        val currStr = String.format(Locale.US, "%.2f", currentPrice)
        val lowStr = String.format(Locale.US, "%.2f", minPrice5m)
        val highStr = String.format(Locale.US, "%.2f", maxPrice5m)
        val swingStr = String.format(Locale.US, "%.2f", swingPercent5m)
        val netStr = String.format(Locale.US, "%+.2f", netChangePercent5m)
        val threshStr = String.format(Locale.US, "%.2f", thresholdPercent)
        val html = buildList {
            add("⚠️ <b>تنبيه تقلب مرتفع (5 دقائق) — ${esc(symbol)}</b>")
            add("$dirBadge · تجاوزت الحركة العتبة المحددة")
            add("━━━━━━━━━━━━━━━")
            add("🌊 مدى الحركة (5د): <b>$swingStr%</b> (العتبة: $threshStr%)")
            add("📊 الصافي خلال 5د: <b>$netStr%</b>")
            add("💰 السعر الحالي: <b>$currStr</b>")
            add("📐 نطاق 5 دقائق: $lowStr ← $highStr")
            add("⏳ التهدئة التلقائية: 5 دقائق لمنع التكرار")
        }.joinToString("\n")
        return sendMessage(botToken, chatId, html)
    }

    /**
     * Broadcasts HTML message concurrently to ALL saved Telegram Chat IDs (comma/whitespace separated).
     */
    suspend fun sendMessage(botToken: String, chatId: String, htmlText: String): TelegramSendResult {
        return sendMessageToTargets(botToken, parseChatIds(chatId), htmlText)
    }

    /**
     * Iterates and dispatches HTML message concurrently to all registered target accounts.
     */
    suspend fun sendMessageToTargets(
        botToken: String,
        targetIds: List<String>,
        htmlText: String
    ): TelegramSendResult = withContext(Dispatchers.IO) {
        val token = botToken.trim()
        val targets = targetIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (token.isEmpty() || targets.isEmpty()) {
            return@withContext TelegramSendResult(ok = false, error = "TELEGRAM_NOT_CONFIGURED")
        }
        val results = coroutineScope {
            targets.map { target ->
                async { sendMessageSingle(token, target, htmlText) }
            }.awaitAll()
        }
        var sentCount = 0
        var failedCount = 0
        var lastError: String? = null
        for (res in results) {
            if (res.ok) {
                sentCount++
            } else {
                failedCount++
                if (lastError == null) lastError = res.error
            }
        }
        if (sentCount > 0) {
            TelegramSendResult(
                ok = true,
                sentCount = sentCount,
                failedCount = failedCount,
                error = if (failedCount > 0) lastError else null
            )
        } else {
            TelegramSendResult(
                ok = false,
                sentCount = 0,
                failedCount = failedCount,
                error = lastError ?: "SEND_FAILED"
            )
        }
    }

    private suspend fun sendMessageSingle(botToken: String, singleChatId: String, htmlText: String): TelegramSendResult =
        withContext(Dispatchers.IO) {
            val token = botToken.trim()
            val chat = singleChatId.trim()
            if (token.isEmpty() || chat.isEmpty()) {
                return@withContext TelegramSendResult(ok = false, error = "TELEGRAM_NOT_CONFIGURED")
            }
            try {
                val payload = JSONObject().apply {
                    put("chat_id", chat)
                    put("text", htmlText)
                    put("parse_mode", "HTML")
                    put("disable_web_page_preview", true)
                }
                val base = apiBaseUrl.trimEnd('/')
                val req = Request.Builder()
                    .url("$base/bot$token/sendMessage")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(req).execute().use { res ->
                    val bodyStr = res.body?.string().orEmpty()
                    val json = try { JSONObject(bodyStr) } catch (_: Exception) { null }
                    if (res.isSuccessful && json?.optBoolean("ok", false) == true) {
                        TelegramSendResult(ok = true, sentCount = 1)
                    } else {
                        val desc = json?.optString("description").takeIf { !it.isNullOrBlank() } ?: "HTTP ${res.code}"
                        TelegramSendResult(ok = false, failedCount = 1, error = desc)
                    }
                }
            } catch (e: Exception) {
                TelegramSendResult(ok = false, failedCount = 1, error = e.message ?: "NETWORK_ERROR")
            }
        }

    /**
     * Collects ALL distinct subscriber chats from Telegram getUpdates (supporting 2, 3, or more accounts),
     * merges them with existing saved Chat IDs, and identifies new /start requests.
     */
    suspend fun autoSyncChat(
        botToken: String,
        existingChatIdRaw: String = "",
        offsetUpdateId: Long = 0L
    ): TelegramSyncResult = withContext(Dispatchers.IO) {
        val token = botToken.trim()
        if (token.isEmpty()) return@withContext TelegramSyncResult(ok = false, error = "NO_TOKEN")
        try {
            val meJson = getTelegramApi(token, "getMe")
            val updatesMethod = if (offsetUpdateId > 0L) "getUpdates?offset=$offsetUpdateId&timeout=0" else "getUpdates"
            val updatesJson = getTelegramApi(token, updatesMethod)
            if (updatesJson == null || !updatesJson.optBoolean("ok", false)) {
                return@withContext TelegramSyncResult(
                    ok = false,
                    error = updatesJson?.optString("description")?.takeIf { it.isNotBlank() } ?: "INVALID_TOKEN"
                )
            }
            val arr = updatesJson.optJSONArray("result")
            val existingList = parseChatIds(existingChatIdRaw)
            if (arr == null || arr.length() == 0) {
                return@withContext if (existingList.isNotEmpty()) {
                    TelegramSyncResult(
                        ok = true,
                        chatId = existingList.joinToString(","),
                        chatIds = existingList,
                        botUsername = meJson?.optJSONObject("result")?.optString("username") ?: ""
                    )
                } else {
                    TelegramSyncResult(ok = false, error = "NO_CHAT_FOUND")
                }
            }

            var maxUpdateId: Long? = null
            val discoveredMap = LinkedHashMap<String, DiscoveredTelegramSubscriber>()
            val startRequests = LinkedHashSet<String>()

            for (i in 0 until arr.length()) {
                val u = arr.optJSONObject(i) ?: continue
                val uid = u.optLong("update_id", 0L)
                if (maxUpdateId == null || uid > maxUpdateId) maxUpdateId = uid

                val candidates = listOfNotNull(
                    u.optJSONObject("message"),
                    u.optJSONObject("edited_message"),
                    u.optJSONObject("channel_post"),
                    u.optJSONObject("edited_channel_post"),
                    u.optJSONObject("my_chat_member"),
                    u.optJSONObject("chat_member"),
                    u.optJSONObject("callback_query")?.optJSONObject("message")
                )
                for (c in candidates) {
                    val chat = c.optJSONObject("chat") ?: continue
                    if (!chat.has("id")) continue
                    val cid = chat.get("id").toString().trim()
                    if (cid.isEmpty()) continue
                    val title = chat.optString("title")
                        .ifBlank { chat.optString("username") }
                        .ifBlank { chat.optString("first_name") }
                    val msgText = c.optString("text", "").trim()
                    val isStart = msgText.startsWith("/start", ignoreCase = true)
                    if (isStart) startRequests.add(cid)
                    val prev = discoveredMap[cid]
                    discoveredMap[cid] = DiscoveredTelegramSubscriber(
                        chatId = cid,
                        chatTitle = title.ifBlank { prev?.chatTitle.orEmpty() },
                        startedBot = isStart || (prev?.startedBot == true)
                    )
                }
            }

            val existingSet = existingList.toSet()
            val merged = LinkedHashSet<String>(existingList)
            val newlyAdded = ArrayList<String>()
            for (cid in discoveredMap.keys) {
                if (merged.add(cid) && !existingSet.contains(cid)) {
                    newlyAdded.add(cid)
                }
            }

            if (merged.isEmpty()) {
                return@withContext TelegramSyncResult(ok = false, error = "NO_CHAT_FOUND")
            }

            val mergedList = merged.toList()
            val titlesSummary = discoveredMap.values
                .mapNotNull { it.chatTitle.takeIf { t -> t.isNotBlank() } }
                .distinct()
                .joinToString(" · ")
            val botUser = meJson?.optJSONObject("result")?.optString("username") ?: ""

            TelegramSyncResult(
                ok = true,
                chatId = mergedList.joinToString(","),
                chatIds = mergedList,
                newlyAddedIds = newlyAdded,
                startRequestIds = startRequests.toList(),
                maxUpdateId = maxUpdateId,
                chatTitle = titlesSummary.ifBlank { null },
                botUsername = botUser,
                subscribers = discoveredMap.values.toList()
            )
        } catch (e: Exception) {
            TelegramSyncResult(ok = false, error = e.message ?: "SYNC_FAILED")
        }
    }

    private fun getTelegramApi(token: String, method: String): JSONObject? {
        return try {
            val base = apiBaseUrl.trimEnd('/')
            val req = Request.Builder()
                .url("$base/bot$token/$method")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string() ?: return null
                JSONObject(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun parseChatIds(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            return raw.split(',', ';', ' ', '\n', '\t')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }

        fun mergeChatIds(existingRaw: String, newIds: Collection<String>): String {
            val set = LinkedHashSet<String>(parseChatIds(existingRaw))
            for (id in newIds) {
                val clean = id.trim()
                if (clean.isNotEmpty()) set.add(clean)
            }
            return set.joinToString(",")
        }

        fun removeChatId(existingRaw: String, targetId: String): String {
            val cleanTarget = targetId.trim()
            return parseChatIds(existingRaw)
                .filter { it != cleanTarget }
                .joinToString(",")
        }
    }
}

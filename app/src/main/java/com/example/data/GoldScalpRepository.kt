package com.example.data

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.core.app.NotificationCompat
import com.example.GoldScalpApp
import com.example.MainActivity
import com.example.R
import com.example.ai.AiCoachRepository
import com.example.ai.CandleAiRecommendation
import com.example.ai.DailyVolatilityReport
import com.example.ai.InternalMarketNewsRepository
import com.example.ai.InternalTrendPredictionRepository
import com.example.ai.InternalVolatilityAiRepository
import com.example.ai.LocalCandleAiModel
import com.example.ai.MarketNewsDigest
import com.example.ai.MarketNewsRepository
import com.example.ai.RoomTrendInputBuilder
import com.example.ai.RoomVolatilityCalculator
import com.example.ai.RoomVolatilityStats
import com.example.ai.TrendPredictionRepository
import com.example.ai.TrendPredictionResult
import com.example.ai.VolatilityAiRepository
import com.example.data.local.AppDatabase
import com.example.data.local.CandleEntity
import com.example.data.local.FlowMinuteEntity
import com.example.data.local.GoldPriceEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.ServerLogEntity
import com.example.data.local.SettingsEntity
import com.example.data.local.SignalEntity
import com.example.data.local.TelegramSubscriberEntity
import com.example.data.remote.EconomicCalendarClient
import com.example.data.remote.EconomicCalendarEvent
import com.example.data.remote.MacroContextClient
import com.example.data.remote.MacroCorrelationSnapshot
import com.example.data.remote.MexcClient
import com.example.data.remote.TelegramClient
import com.example.data.remote.TelegramSendResult
import com.example.data.remote.TelegramSyncResult
import com.example.engine.AnalysisEngine
import com.example.engine.AnalystEngine
import com.example.engine.AnalystReview
import com.example.engine.Candle
import com.example.engine.EngineSettings
import com.example.engine.FlowEngine
import com.example.engine.LiveMarketSnapshot
import com.example.engine.MultiTimeframeEngine
import com.example.engine.MultiTimeframeSnapshot
import com.example.engine.ScalpEngine
import com.example.engine.ScalpSignal
import com.example.engine.StrategyToggles
import com.example.engine.VolatilitySpikeResult
import com.example.engine.VolatilityWindowDetector
import com.example.service.TelegramVolatilityAlertService
import com.example.widget.AiTrendCache
import com.example.widget.GoldPriceExpandedWidgetProvider
import com.example.widget.GoldPriceWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

class GoldScalpRepository(private val context: Context) {
    private val db = AppDatabase.getInstance(context)
    private val settingsDao = db.settingsDao()
    private val signalDao = db.signalDao()
    private val candleDao = db.candleDao()
    private val flowDao = db.flowDao()
    private val logDao = db.serverLogDao()
    private val goldPriceDao = db.goldPriceDao()
    private val priceAlertDao = db.priceAlertDao()
    private val telegramSubscriberDao = db.telegramSubscriberDao()

    private val mexc = MexcClient()
    private val telegram = TelegramClient()
    val telegramVolatilityService = TelegramVolatilityAlertService(telegram)
    private val macroClient = MacroContextClient()
    private val calendarClient = EconomicCalendarClient()
    private val aiCoachRepo = AiCoachRepository()
    val analysis = AnalysisEngine()
    val flowEngine = FlowEngine()
    val scalpEngine = ScalpEngine(analysis, flowEngine)
    private val volatilityAiRepo: VolatilityAiRepository = InternalVolatilityAiRepository()
    private val trendPredictionRepo: TrendPredictionRepository = InternalTrendPredictionRepository()
    private val marketNewsRepo: MarketNewsRepository = InternalMarketNewsRepository()
    val isAiPlaceholderMode: Boolean get() = volatilityAiRepo.isPlaceholderMode

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pollMutex = Mutex()
    private val hydrationMutex = Mutex()
    private val telegramSyncMutex = Mutex()
    private val tgPrefs by lazy { context.getSharedPreferences("goldscalp_tg_prefs", Context.MODE_PRIVATE) }
    private var periodicPriceJob: kotlinx.coroutines.Job? = null
    private val sessionPriceSeq = AtomicLong(1L)

    // In-memory only session telemetry (no prices or trades are saved to database)
    private val _sessionPrices = MutableStateFlow<List<GoldPriceEntity>>(emptyList())
    private val _sessionSignals = MutableStateFlow<List<SignalEntity>>(emptyList())

    private val _snapshot = MutableStateFlow(LiveMarketSnapshot())
    val snapshot: StateFlow<LiveMarketSnapshot> = _snapshot.asStateFlow()

    private val _multiTimeframe = MutableStateFlow<MultiTimeframeSnapshot?>(null)
    val multiTimeframe: StateFlow<MultiTimeframeSnapshot?> = _multiTimeframe.asStateFlow()

    private val _candleAiRecommendation = MutableStateFlow<CandleAiRecommendation?>(null)
    val candleAiRecommendation: StateFlow<CandleAiRecommendation?> = _candleAiRecommendation.asStateFlow()

    private val _livePriceUpdatesEnabled = MutableStateFlow(true)
    val livePriceUpdatesEnabled: StateFlow<Boolean> = _livePriceUpdatesEnabled.asStateFlow()

    private val _newApprovedSignals = MutableSharedFlow<ScalpSignal>(extraBufferCapacity = 16)
    val newApprovedSignals: SharedFlow<ScalpSignal> = _newApprovedSignals.asSharedFlow()

    private val _newPriceAlerts = MutableSharedFlow<Pair<PriceAlertEntity, Double>>(extraBufferCapacity = 16)
    val newPriceAlerts: SharedFlow<Pair<PriceAlertEntity, Double>> = _newPriceAlerts.asSharedFlow()

    private val _newVolatilityAlerts = MutableSharedFlow<VolatilitySpikeResult>(extraBufferCapacity = 16)
    val newVolatilityAlerts: SharedFlow<VolatilitySpikeResult> = _newVolatilityAlerts.asSharedFlow()

    private var lastClosedCandleTime = 0L
    private var lastAnySignalAt = 0L
    private var lastVolatilityAlertAt = 0L
    private val sentTimestamps = ArrayDeque<Long>()
    private var hydrated = false

    val settingsFlow: Flow<EngineSettings> = settingsDao.observeSettings().map { entity ->
        val domain = entity?.toDomain() ?: EngineSettings()
        domain.copy(minScore = domain.minScore.coerceIn(90, 100))
    }
    val allSignalsFlow: Flow<List<SignalEntity>> = _sessionSignals.asStateFlow()
    val approvedCountFlow: Flow<Int> = _sessionSignals.map { list ->
        list.count { it.analystVerdict == "APPROVE" }
    }
    val vetoCountFlow: Flow<Int> = _sessionSignals.map { list ->
        list.count { it.analystVerdict == "VETO" }
    }
    val candleCountFlow: Flow<Int> = candleDao.observeCandleCount()
    val flowCountFlow: Flow<Int> = flowDao.observeFlowCount()
    val logsFlow: Flow<List<ServerLogEntity>> = logDao.observeLogs()
    val priceHistoryFlow: Flow<List<GoldPriceEntity>> = _sessionPrices.asStateFlow()
    val priceCountFlow: Flow<Int> = _sessionPrices.map { it.size }
    val priceAlertsFlow: Flow<List<PriceAlertEntity>> = priceAlertDao.observeAlerts()
    val telegramSubscribersFlow: Flow<List<TelegramSubscriberEntity>> = telegramSubscriberDao.observeSubscribers()

    init {
        repoScope.launch {
            ensureHydrated()
        }
    }

    private suspend fun ensureHydrated() = hydrationMutex.withLock {
        if (hydrated) return@withLock
        val settings = getSettingsOnce()
        scalpEngine.setSettings(settings)

        // Backfill Room telegram_subscribers table from legacy comma-separated setting if empty
        try {
            val existingSubs = telegramSubscriberDao.getAllSubscribersOnce()
            val settingIds = TelegramClient.parseChatIds(settings.telegramChatId)
            if (existingSubs.isEmpty() && settingIds.isNotEmpty()) {
                telegramSubscriberDao.upsertAll(settingIds.map { TelegramSubscriberEntity(chatId = it) })
            }
        } catch (_: Exception) {
        }

        // Purge any legacy persisted prices/trades so nothing remains saved on disk
        try {
            goldPriceDao.clearAll()
            signalDao.clearAll()
        } catch (_: Exception) {
        }

        // Hydrate FlowEngine and AnalysisEngine candles fetched from MEXC
        val savedMinutes = flowDao.getMinutes(settings.symbol)
        if (savedMinutes.isNotEmpty()) {
            flowEngine.hydrateFromLocalMinutes(savedMinutes.map { Triple(it.minuteTs, it.delta, it.cvd) })
        }
        val c1 = candleDao.getCandles(settings.symbol, "1m").map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
        val c5 = candleDao.getCandles(settings.symbol, "5m").map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
        val c15 = candleDao.getCandles(settings.symbol, "15m").map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
        val c1h = candleDao.getCandles(settings.symbol, "1h").map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
        if (c1.isNotEmpty()) {
            analysis.setCandles(c1, c5, c15)
            updateSnapshotFromCandles(c1, settings.symbol, c1h)
            _multiTimeframe.value = MultiTimeframeEngine.compute(analysis, c1, c5, c15, c1h)
        }
        hydrated = true
    }

    suspend fun getSettingsOnce(): EngineSettings {
        val existing = settingsDao.getSettingsOnce()
        if (existing != null) {
            val domain = existing.toDomain()
            if (domain.minScore < 90) {
                val upgraded = domain.copy(minScore = 90)
                settingsDao.upsert(upgraded.toEntity())
                return upgraded
            }
            return domain
        }
        val def = SettingsEntity(minScore = 90)
        settingsDao.upsert(def)
        return def.toDomain()
    }

    suspend fun saveSettings(settings: EngineSettings) {
        val parsedIds = TelegramClient.parseChatIds(settings.telegramChatId)
        val normalized = settings.copy(
            minScore = settings.minScore.coerceIn(90, 100),
            pollIntervalSec = settings.pollIntervalSec.coerceIn(1, 60),
            telegramChatId = parsedIds.joinToString(",")
        )
        settingsDao.upsert(normalized.toEntity())
        syncRoomSubscribersWithChatIdList(parsedIds)
        scalpEngine.setSettings(normalized)
        addLog("INFO", "SETTINGS", "تم حفظ الإعدادات (${normalized.symbol}, MinScore=${normalized.minScore}%, Sync=${normalized.pollIntervalSec}s)")
    }

    private suspend fun syncRoomSubscribersWithChatIdList(retainedIds: List<String>) {
        if (retainedIds.isEmpty()) {
            telegramSubscriberDao.clearAll()
            return
        }
        val existingById = telegramSubscriberDao.getAllSubscribersOnce().associateBy { it.chatId }
        telegramSubscriberDao.deleteNotIn(retainedIds)
        val toUpsert = retainedIds.map { cid ->
            existingById[cid]?.copy(enabled = true) ?: TelegramSubscriberEntity(chatId = cid, enabled = true)
        }
        telegramSubscriberDao.upsertAll(toUpsert)
    }

    suspend fun removeTelegramSubscriber(chatId: String) {
        val cleanId = chatId.trim()
        if (cleanId.isEmpty()) return
        telegramSubscriberDao.deleteByChatId(cleanId)
        val current = getSettingsOnce()
        val updatedChatIds = TelegramClient.removeChatId(current.telegramChatId, cleanId)
        val normalized = current.copy(telegramChatId = updatedChatIds)
        settingsDao.upsert(normalized.toEntity())
        scalpEngine.setSettings(normalized)
        addLog("INFO", "TELEGRAM", "تمت إزالة حساب تيليجرام ($cleanId)")
    }

    suspend fun resolveActiveTelegramTargets(fallbackRaw: String): List<String> {
        val roomIds = telegramSubscriberDao.getEnabledSubscribersOnce().map { it.chatId }
        val legacyIds = TelegramClient.parseChatIds(fallbackRaw)
        return (roomIds + legacyIds).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun getRecentSignalsOnce(): List<SignalEntity> = _sessionSignals.value

    suspend fun getLocalCandlesOnce(tf: String): List<Candle> {
        val s = getSettingsOnce()
        val inMem = analysis.getCandles(tf)
        if (inMem.isNotEmpty()) return inMem
        return candleDao.getCandles(s.symbol, tf).map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
    }

    suspend fun clearLogs() {
        logDao.clearAll()
    }

    fun getPriceHistoryOnce(symbol: String = "XAU_USDT"): List<GoldPriceEntity> {
        val clean = symbol.trim().ifBlank { "XAU_USDT" }
        return _sessionPrices.value.filter { it.symbol == clean }
    }

    suspend fun getActivePriceAlertCount(symbol: String = "XAU_USDT"): Int {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        return priceAlertDao.getEnabledAlertsOnce(cleanSymbol).size
    }

    private fun buildSessionOrCandlePointsChronological(symbol: String): List<GoldPriceEntity> {
        val sessionChrono = getPriceHistoryOnce(symbol).sortedBy { it.timestamp }
        if (sessionChrono.size >= 2) return sessionChrono

        val candlePoints = analysis.getCandles("1m")
            .takeLast(120)
            .mapIndexed { idx, c ->
                GoldPriceEntity(
                    id = idx + 1L,
                    symbol = symbol,
                    price = c.c,
                    high24h = c.h,
                    low24h = c.l,
                    volume24h = c.v,
                    timestamp = c.t
                )
            }
        return if (candlePoints.size > sessionChrono.size) candlePoints else sessionChrono
    }

    fun computeDailyVolatilityStats(symbol: String = "XAU_USDT"): RoomVolatilityStats? {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val chronological = buildSessionOrCandlePointsChronological(cleanSymbol)
        return RoomVolatilityCalculator.compute(chronological, cleanSymbol)
    }

    suspend fun generateDailyVolatilityReport(
        symbol: String = "XAU_USDT",
        logActivity: Boolean = true
    ): DailyVolatilityReport {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val stats = computeDailyVolatilityStats(cleanSymbol)
        val report = volatilityAiRepo.generateDailyVolatilityReport(
            stats = stats,
            snapshot = _snapshot.value,
            candles1m = analysis.getCandles("1m")
        )
        if (logActivity) {
            addLog(
                "INFO",
                "AI_REPORT",
                "تقرير التقلبات بالذكاء الداخلي (${report.volatilityRating} · معنويات ${report.sentimentScore}/100)"
            )
        }
        return report
    }

    suspend fun predictMarketTrend(
        symbol: String = "XAU_USDT",
        logActivity: Boolean = true
    ): TrendPredictionResult {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val chronological = buildSessionOrCandlePointsChronological(cleanSymbol)
        val input = RoomTrendInputBuilder.build(chronological, cleanSymbol)
        val result = trendPredictionRepo.predictTrend(
            input = input,
            snapshot = _snapshot.value,
            candles1m = analysis.getCandles("1m"),
            multiTimeframe = _multiTimeframe.value
        )
        AiTrendCache.save(context, result)
        try {
            GoldPriceExpandedWidgetProvider.updateAllWidgets(context)
        } catch (_: Exception) {
        }
        if (logActivity) {
            addLog(
                "INFO",
                "AI_TREND",
                "توقع الاتجاه الداخلي لـ $cleanSymbol: ${result.direction.tagEn} (${result.confidencePercent}%)"
            )
        }
        return result
    }

    suspend fun fetchMarketNews(
        symbol: String = "XAU_USDT",
        logActivity: Boolean = true
    ): MarketNewsDigest {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val latestPrice = _snapshot.value.price ?: getPriceHistoryOnce(cleanSymbol).firstOrNull()?.price
        val digest = marketNewsRepo.fetchMarketNews(
            symbol = cleanSymbol,
            currentPrice = latestPrice
        )
        if (logActivity) {
            addLog(
                "INFO",
                "NEWS",
                "تم جلب ${digest.items.size} أخبار سوق ($cleanSymbol) · ${digest.sourcePipeline}"
            )
        }
        return digest
    }

    suspend fun refreshCandleAiRecommendation(
        symbol: String = "XAU_USDT",
        logActivity: Boolean = true
    ): CandleAiRecommendation {
        ensureHydrated()
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        var c1 = getLocalCandlesOnce("1m")
        var c5 = getLocalCandlesOnce("5m")
        var c15 = getLocalCandlesOnce("15m")
        var c1h = getLocalCandlesOnce("1h")
        if (c1.size < 20) {
            val res = mexc.fetchKlines(cleanSymbol, "Min1", 200)
            if (res.isSuccess) {
                val fetched = analysis.normalizeKlinesJson(res.getOrThrow())
                if (fetched.isNotEmpty()) {
                    c1 = fetched
                    val fetched5 = mexc.fetchKlines(cleanSymbol, "Min5", 120).getOrNull()?.let { analysis.normalizeKlinesJson(it) } ?: c5
                    val fetched15 = mexc.fetchKlines(cleanSymbol, "Min15", 80).getOrNull()?.let { analysis.normalizeKlinesJson(it) } ?: c15
                    val fetched1h = mexc.fetchKlines(cleanSymbol, "Min60", 60).getOrNull()?.let { analysis.normalizeKlinesJson(it) } ?: c1h
                    c5 = fetched5
                    c15 = fetched15
                    c1h = fetched1h
                    analysis.setCandles(c1, c5, c15)
                    persistCandles(cleanSymbol, "1m", c1.takeLast(600))
                }
            }
        }
        val rec = LocalCandleAiModel.analyzeMexcCandles(
            symbol = cleanSymbol,
            candles1m = c1,
            candles5m = c5,
            candles15m = c15,
            candles1h = c1h,
            volumeProfile = _snapshot.value.volumeProfile ?: scalpEngine.getVolumeProfile(c1),
            flow = flowEngine.getSnapshot(),
            analysis = analysis
        )
        _candleAiRecommendation.value = rec
        if (logActivity) {
            addLog(
                "INFO",
                "CANDLE_AI",
                "توصية النموذج المحلي (${rec.candleCountAnalyzed} شمعة): ${rec.action.tagEn} (${rec.credibilityScore}%)"
            )
        }
        return rec
    }

    suspend fun fetchMacroCorrelation(
        symbol: String = "XAU_USDT",
        logActivity: Boolean = true
    ): MacroCorrelationSnapshot {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val chronological = buildSessionOrCandlePointsChronological(cleanSymbol).takeLast(40).map { it.price }
        val result = macroClient.fetchMacroCorrelation(chronological)
        if (logActivity) {
            addLog("INFO", "MACRO", "تحديث DXY (${String.format(Locale.US, "%.2f", result.dxy.price)}): ${result.alignmentLabelAr}")
        }
        return result
    }

    suspend fun fetchEconomicCalendar(): List<EconomicCalendarEvent> {
        val events = calendarClient.fetchWeeklyCalendar()
        addLog("INFO", "CALENDAR", "تم جلب ${events.size} حدث اقتصادي للأسبوع الحالي")
        return events
    }

    fun buildCoachMarketContext(symbol: String = "XAU_USDT"): String {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val snap = _snapshot.value
        val recent = buildSessionOrCandlePointsChronological(cleanSymbol).takeLast(30)
        val latestPrice = snap.price ?: recent.lastOrNull()?.price
        val minP = recent.minOfOrNull { it.price }
        val maxP = recent.maxOfOrNull { it.price }
        val mtf = _multiTimeframe.value
        val mtfSummary = mtf?.rows?.joinToString(" | ") { "${it.timeframeLabel}:${it.direction}" } ?: "غير متاح"
        val approved = _sessionSignals.value.count { it.analystVerdict == "APPROVE" }
        return buildString {
            appendLine("الزوج: $cleanSymbol")
            appendLine("السعر الحالي: ${latestPrice?.let { String.format(Locale.US, "%.2f", it) } ?: "غير متاح"}")
            if (minP != null && maxP != null) {
                appendLine("نطاق الجلسة الحالي (${recent.size} نقطة/شمعة): ${String.format(Locale.US, "%.2f", minP)} - ${String.format(Locale.US, "%.2f", maxP)}")
            }
            appendLine("RSI(1m): ${snap.rsi1m?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} | نظام السوق: ${snap.regime?.type ?: "—"} | انحياز 15m: ${snap.bias15 ?: "—"}")
            appendLine("توافق الأطر (MTF): $mtfSummary (${mtf?.confluenceScore ?: 0}%)")
            appendLine("Session: ${snap.session?.name ?: "—"} | CVD: ${String.format(Locale.US, "%.1f", snap.flow.cvd)} | إشارات الجلسة (+90%): $approved")
        }
    }

    fun sendCoachMessageStream(userQuestion: String, marketContextBlock: String): Flow<String> {
        return aiCoachRepo.sendCoachMessageStream(
            userQuestion = userQuestion,
            marketContextBlock = marketContextBlock,
            snapshot = _snapshot.value,
            multiTimeframe = _multiTimeframe.value
        )
    }

    fun resetCoachChat() {
        aiCoachRepo.resetSession()
    }

    suspend fun triggerCalendarEventReminder(event: EconomicCalendarEvent): String {
        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                event.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, GoldScalpApp.CHANNEL_SIGNALS)
                .setSmallIcon(R.drawable.ic_stat_gold)
                .setContentTitle("📅 تذكير اقتصادي للذهب: ${event.title}")
                .setContentText("${event.country} (${event.impact}) · ${event.formattedDateTime}")
                .setStyle(NotificationCompat.BigTextStyle().bigText(event.goldSensitivityNote))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(event.id.hashCode(), notif)
        } catch (_: Exception) {
        }
        addLog("INFO", "CALENDAR", "تفعيل تنبيه لحدث: ${event.title} (${event.formattedDateTime})")
        return "تم تثبيت التذكير وإرسال إشعار للحدث: ${event.title} ✓"
    }

    private fun appendSessionPrice(entity: GoldPriceEntity) {
        val current = _sessionPrices.value
        val updated = (listOf(entity) + current).take(240)
        _sessionPrices.value = updated
    }

    private fun appendSessionSignal(entity: SignalEntity) {
        val current = _sessionSignals.value
        val updated = (listOf(entity) + current).take(50)
        _sessionSignals.value = updated
    }

    private fun updateSessionSignalTelegramStatus(id: String, status: String) {
        _sessionSignals.value = _sessionSignals.value.map { sig ->
            if (sig.id == id) sig.copy(telegramStatus = status) else sig
        }
    }

    /**
     * Fetches the latest XAU_USDT ticker from MEXC Futures into memory (no price saving to DB).
     */
    suspend fun fetchAndUpdateGoldPrice(
        symbol: String = "XAU_USDT",
        fallbackPrice: Double? = null
    ): Result<GoldPriceEntity> {
        val res = mexc.fetchTicker(symbol)
        val now = System.currentTimeMillis()
        if (res.isSuccess) {
            try {
                val root = org.json.JSONObject(res.getOrThrow())
                val data = root.optJSONObject("data") ?: root
                val lastPrice = data.optDouble("lastPrice", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: fallbackPrice
                if (lastPrice != null && lastPrice.isFinite() && lastPrice > 0.0) {
                    val entity = GoldPriceEntity(
                        id = sessionPriceSeq.getAndIncrement(),
                        symbol = symbol,
                        price = lastPrice,
                        bid = data.optDouble("bid1", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                        ask = data.optDouble("ask1", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                        high24h = data.optDouble("high24Price", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                        low24h = data.optDouble("lower24Price", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
                        volume24h = data.optDouble("volume24", Double.NaN).takeIf { it.isFinite() && it >= 0.0 },
                        changePercent = data.optDouble("riseFallRate", Double.NaN).takeIf { it.isFinite() }?.let { it * 100.0 },
                        timestamp = now
                    )
                    appendSessionPrice(entity)
                    _snapshot.value = _snapshot.value.copy(price = entity.price, lastPollAt = now)
                    evaluatePriceAlerts(symbol, entity.price)
                    evaluateFiveMinuteVolatility(symbol, entity.price, now)
                    try {
                        GoldPriceWidgetProvider.updateAllWidgets(context)
                        GoldPriceExpandedWidgetProvider.updateAllWidgets(context)
                    } catch (_: Exception) {
                    }
                    return Result.success(entity)
                }
            } catch (e: Exception) {
                if (fallbackPrice == null) return Result.failure(e)
            }
        }
        if (fallbackPrice != null && fallbackPrice.isFinite() && fallbackPrice > 0.0) {
            val entity = GoldPriceEntity(
                id = sessionPriceSeq.getAndIncrement(),
                symbol = symbol,
                price = fallbackPrice,
                timestamp = now
            )
            appendSessionPrice(entity)
            _snapshot.value = _snapshot.value.copy(price = entity.price, lastPollAt = now)
            evaluatePriceAlerts(symbol, entity.price)
            evaluateFiveMinuteVolatility(symbol, entity.price, now)
            try {
                GoldPriceWidgetProvider.updateAllWidgets(context)
                GoldPriceExpandedWidgetProvider.updateAllWidgets(context)
            } catch (_: Exception) {
            }
            return Result.success(entity)
        }
        return Result.failure(res.exceptionOrNull() ?: IllegalStateException("تعذر جلب سعر $symbol"))
    }

    suspend fun addPriceAlert(
        symbol: String,
        targetPrice: Double,
        condition: String,
        note: String,
        oneShot: Boolean
    ) {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val alert = PriceAlertEntity(
            symbol = cleanSymbol,
            targetPrice = targetPrice,
            condition = if (condition == "BELOW") "BELOW" else "ABOVE",
            note = note.trim(),
            enabled = true,
            oneShot = oneShot
        )
        priceAlertDao.insert(alert)
        val sym = if (alert.condition == "ABOVE") "≥" else "≤"
        addLog("INFO", "ALERT", "تمت إضافة هدف سعر $cleanSymbol $sym $targetPrice")
    }

    suspend fun togglePriceAlert(id: Long, enabled: Boolean) {
        priceAlertDao.updateEnabled(id, enabled)
    }

    suspend fun deletePriceAlert(id: Long) {
        priceAlertDao.deleteById(id)
    }

    suspend fun clearPriceAlerts() {
        priceAlertDao.clearAll()
    }

    data class WorkerAlertCheckOutcome(
        val symbol: String,
        val currentPrice: Double,
        val triggeredAlerts: List<Pair<PriceAlertEntity, Double>>,
        val volatilitySpike: VolatilitySpikeResult?
    )

    suspend fun evaluatePriceFromLocalServer(symbol: String, currentPrice: Double): WorkerAlertCheckOutcome {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val now = System.currentTimeMillis()
        val entity = GoldPriceEntity(
            id = sessionPriceSeq.getAndIncrement(),
            symbol = cleanSymbol,
            price = currentPrice,
            timestamp = now
        )
        appendSessionPrice(entity)
        _snapshot.value = _snapshot.value.copy(price = currentPrice, lastPollAt = now)
        val triggered = evaluatePriceAlerts(cleanSymbol, currentPrice)
        val spike = evaluateFiveMinuteVolatility(cleanSymbol, currentPrice, now)
        try {
            GoldPriceWidgetProvider.updateAllWidgets(context)
            GoldPriceExpandedWidgetProvider.updateAllWidgets(context)
        } catch (_: Exception) {
        }
        return WorkerAlertCheckOutcome(
            symbol = cleanSymbol,
            currentPrice = currentPrice,
            triggeredAlerts = triggered,
            volatilitySpike = spike
        )
    }

    suspend fun pollPriceAndAlertsFallback(symbol: String = "XAU_USDT"): Result<WorkerAlertCheckOutcome> {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val res = mexc.fetchTicker(cleanSymbol)
        if (res.isFailure) {
            return Result.failure(res.exceptionOrNull() ?: IllegalStateException("تعذر جلب سعر $cleanSymbol"))
        }
        return try {
            val root = org.json.JSONObject(res.getOrThrow())
            val data = root.optJSONObject("data") ?: root
            val lastPrice = data.optDouble("lastPrice", Double.NaN)
            if (!lastPrice.isFinite() || lastPrice <= 0.0) {
                return Result.failure(IllegalStateException("سعر غير صالح من MEXC"))
            }
            Result.success(evaluatePriceFromLocalServer(cleanSymbol, lastPrice))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun evaluatePriceAlerts(symbol: String, currentPrice: Double): List<Pair<PriceAlertEntity, Double>> {
        val activeAlerts = priceAlertDao.getEnabledAlertsOnce(symbol)
        if (activeAlerts.isEmpty()) return emptyList()
        val settings = getSettingsOnce()
        val now = System.currentTimeMillis()
        val repeatCooldownMs = 15L * 60_000L
        val triggeredList = ArrayList<Pair<PriceAlertEntity, Double>>()

        for (alert in activeAlerts) {
            val hit = when (alert.condition) {
                "ABOVE" -> currentPrice >= alert.targetPrice
                "BELOW" -> currentPrice <= alert.targetPrice
                else -> false
            }
            if (!hit) continue
            if (!alert.oneShot && alert.lastTriggeredAt != null && now - alert.lastTriggeredAt < repeatCooldownMs) {
                continue
            }

            val keepEnabled = !alert.oneShot
            priceAlertDao.markTriggered(alert.id, now, keepEnabled)
            triggeredList.add(alert to currentPrice)
            _newPriceAlerts.tryEmit(alert to currentPrice)
            if (settings.soundEnabled) playAlertTone()

            val activeTargets = resolveActiveTelegramTargets(settings.telegramChatId)
            val tgResult = telegram.sendPriceAlert(
                alert = alert,
                currentPrice = currentPrice,
                botToken = settings.telegramBotToken,
                chatId = activeTargets.joinToString(","),
                enabled = settings.telegramEnabled
            )
            if (tgResult.ok && activeTargets.isNotEmpty()) {
                telegramSubscriberDao.markDispatched(activeTargets, now)
            }
            val condLabel = if (alert.condition == "ABOVE") "≥" else "≤"
            val tgTag = when {
                tgResult.ok -> "تيليجرام ✓"
                tgResult.skipped -> "تيليجرام متوقف"
                else -> "فشل تيليجرام: ${tgResult.error}"
            }
            addLog(
                level = if (tgResult.ok) "SIGNAL" else "WARN",
                source = "ALERT",
                message = "تحقق هدف $symbol $condLabel ${alert.targetPrice} عند ${String.format(Locale.US, "%.2f", currentPrice)} ($tgTag)"
            )
        }
        return triggeredList
    }

    private suspend fun evaluateFiveMinuteVolatility(symbol: String, currentPrice: Double, now: Long): VolatilitySpikeResult? {
        val settings = getSettingsOnce()
        if (!settings.volatilityAlertEnabled || settings.volatilityThresholdPercent <= 0.0) return null
        val cooldownMs = 5L * 60_000L
        if (now - lastVolatilityAlertAt < cooldownMs) return null

        val recent = getPriceHistoryOnce(symbol)
        val spike = VolatilityWindowDetector.evaluate(
            recentPrices = recent,
            symbol = symbol,
            currentPrice = currentPrice,
            thresholdPercent = settings.volatilityThresholdPercent,
            nowMs = now
        )
        if (!spike.triggered) return null

        lastVolatilityAlertAt = now
        _newVolatilityAlerts.tryEmit(spike)
        if (settings.soundEnabled) playAlertTone()

        val dailyStats = try {
            computeDailyVolatilityStats(symbol)
        } catch (_: Exception) {
            null
        }
        val activeTargets = resolveActiveTelegramTargets(settings.telegramChatId)
        val effectiveSettings = settings.copy(telegramChatId = activeTargets.joinToString(","))
        val (_, tgResult) = telegramVolatilityService.dispatchAutomatedVolatilityAlert(
            spike = spike,
            snapshot = _snapshot.value,
            settings = effectiveSettings,
            dailyStats = dailyStats
        )
        if (tgResult.ok && activeTargets.isNotEmpty()) {
            telegramSubscriberDao.markDispatched(activeTargets, now)
        }
        val tgTag = when {
            tgResult.ok -> "تيليجرام ✓ (${tgResult.sentCount} حساب)"
            tgResult.skipped -> "تيليجرام متوقف"
            else -> "فشل تيليجرام: ${tgResult.error}"
        }
        addLog(
            level = if (tgResult.ok) "SIGNAL" else "WARN",
            source = "VOLATILITY_5M",
            message = "تقلب مرتفع $symbol: ${String.format(Locale.US, "%.2f", spike.swingPercent)}% خلال 5د (العتبة ${String.format(Locale.US, "%.2f", spike.thresholdPercent)}%) ($tgTag)"
        )
        return spike
    }

    suspend fun sendManualVolatilityAlertNow(symbol: String = "XAU_USDT"): TelegramSendResult {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }
        val settings = getSettingsOnce()
        val activeTargets = resolveActiveTelegramTargets(settings.telegramChatId)
        val effectiveSettings = settings.copy(telegramChatId = activeTargets.joinToString(","))
        val recent = getPriceHistoryOnce(cleanSymbol)
        val dailyStats = try {
            computeDailyVolatilityStats(cleanSymbol)
        } catch (_: Exception) {
            null
        }
        val result = telegramVolatilityService.sendCurrentAppVolatilitySnapshot(
            symbol = cleanSymbol,
            recentPrices = recent,
            snapshot = _snapshot.value,
            settings = effectiveSettings,
            dailyStats = dailyStats
        )
        if (result.ok && activeTargets.isNotEmpty()) {
            telegramSubscriberDao.markDispatched(activeTargets, System.currentTimeMillis())
        }
        addLog(
            level = if (result.ok) "INFO" else "WARN",
            source = "VOLATILITY_TG",
            message = if (result.ok) {
                "تم إرسال حالة تقلب $cleanSymbol الفورية إلى ${result.sentCount} حسابات تيليجرام بنجاح ✓"
            } else {
                "تعذر إرسال تقرير التقلب لتيليجرام: ${result.error ?: "خطأ"}"
            }
        )
        return result
    }

    /**
     * Starts a periodic coroutine loop that updates live session gold prices & checks alerts/volatility.
     */
    fun startPeriodicPriceUpdates(intervalMs: Long = 1_000L) {
        if (periodicPriceJob?.isActive == true) return
        periodicPriceJob = repoScope.launch {
            while (true) {
                val settings = getSettingsOnce()
                val sym = settings.symbol.ifBlank { "XAU_USDT" }
                val hasActiveAlerts = priceAlertDao.getEnabledAlertsOnce(sym).isNotEmpty() ||
                    (settings.volatilityAlertEnabled && settings.telegramEnabled)
                if (!_snapshot.value.isRunning && ((_livePriceUpdatesEnabled.value && !_snapshot.value.isPaused && settings.enabled) || hasActiveAlerts)) {
                    fetchAndUpdateGoldPrice(sym)
                }
                kotlinx.coroutines.delay(intervalMs.coerceAtLeast(1_000L))
            }
        }
    }

    fun setLivePriceUpdatesEnabled(enabled: Boolean, intervalMs: Long = 1_000L) {
        _livePriceUpdatesEnabled.value = enabled
        if (enabled) {
            startPeriodicPriceUpdates(intervalMs)
        }
    }

    fun stopPeriodicPriceUpdates() {
        periodicPriceJob?.cancel()
        periodicPriceJob = null
    }

    suspend fun addLog(level: String, source: String, message: String) {
        try {
            logDao.insert(ServerLogEntity(level = level, source = source, message = message))
            logDao.trimOldLogs()
        } catch (_: Exception) {
        }
    }

    fun setServiceStatus(running: Boolean, httpRunning: Boolean, httpUrl: String?) {
        _snapshot.value = _snapshot.value.copy(
            isRunning = running,
            httpServerRunning = httpRunning,
            httpServerUrl = httpUrl
        )
    }

    fun togglePaused(): Boolean {
        val next = !_snapshot.value.isPaused
        _snapshot.value = _snapshot.value.copy(isPaused = next)
        repoScope.launch {
            addLog("INFO", "ENGINE", if (next) "تم إيقاف الفحص مؤقتاً" else "تم استئناف الفحص المباشر")
        }
        return next
    }

    suspend fun testTelegram(): TelegramSendResult {
        val s = getSettingsOnce()
        val targets = resolveActiveTelegramTargets(s.telegramChatId)
        val res = telegram.sendMessageToTargets(
            botToken = s.telegramBotToken,
            targetIds = targets,
            htmlText = "✅ <b>تم ربط GoldScalp Pro بنجاح</b>\nستصلك الصفقات بالعربي (دخول / وقف خسارة / أخذ ربح 1 و 2 و 3) عند توفر نسبة قوة 90% فأكثر."
        )
        if (res.ok && targets.isNotEmpty()) {
            telegramSubscriberDao.markDispatched(targets, System.currentTimeMillis())
        }
        addLog(
            if (res.ok) "INFO" else "WARN",
            "TELEGRAM",
            if (res.ok) "تم إرسال رسالة اختبار إلى ${res.sentCount} حسابات تيليجرام بنجاح" else "فشل اختبار تيليجرام: ${res.error}"
        )
        return res
    }

    suspend fun syncTelegramSubscribersIfConfigured(
        tokenOverride: String? = null,
        sendWelcome: Boolean = true
    ): TelegramSyncResult? = telegramSyncMutex.withLock {
        val current = getSettingsOnce()
        val cleanToken = (tokenOverride ?: current.telegramBotToken).trim()
        if (cleanToken.isEmpty()) return@withLock null
        if (cleanToken != current.telegramBotToken) {
            saveSettings(current.copy(telegramBotToken = cleanToken))
        }
        val activeIdsBeforeSync = resolveActiveTelegramTargets(current.telegramChatId)
        val storedOffset = tgPrefs.getLong("last_update_offset", 0L)
        val res = telegram.autoSyncChat(
            botToken = cleanToken,
            existingChatIdRaw = activeIdsBeforeSync.joinToString(","),
            offsetUpdateId = storedOffset
        )
        res.maxUpdateId?.let { maxId ->
            tgPrefs.edit().putLong("last_update_offset", maxId + 1L).apply()
        }

        if (res.ok && res.chatIds.isNotEmpty()) {
            val latest = getSettingsOnce()
            val latestTargets = resolveActiveTelegramTargets(latest.telegramChatId)
            val discoveredIds = res.subscribers.map { it.chatId }
            val mergedIds = (latestTargets + discoveredIds).distinct()
            val mergedChatStr = mergedIds.joinToString(",")
            val existingSubsMap = telegramSubscriberDao.getAllSubscribersOnce().associateBy { it.chatId }
            val now = System.currentTimeMillis()
            val discoveredMap = res.subscribers.associateBy { it.chatId }
            val toUpsert = mergedIds.map { cid ->
                val prev = existingSubsMap[cid]
                val disc = discoveredMap[cid]
                TelegramSubscriberEntity(
                    chatId = cid,
                    chatTitle = disc?.chatTitle?.takeIf { it.isNotBlank() } ?: prev?.chatTitle.orEmpty(),
                    enabled = prev?.enabled ?: true,
                    welcomedAt = prev?.welcomedAt,
                    lastDispatchedAt = prev?.lastDispatchedAt,
                    createdAt = prev?.createdAt ?: now
                )
            }
            telegramSubscriberDao.upsertAll(toUpsert)

            val shouldEnableTg = latest.telegramEnabled || res.newlyAddedIds.isNotEmpty() || res.startRequestIds.isNotEmpty()
            if (mergedChatStr != latest.telegramChatId || shouldEnableTg != latest.telegramEnabled) {
                val updatedSettings = latest.copy(
                    telegramBotToken = cleanToken,
                    telegramChatId = mergedChatStr,
                    telegramEnabled = shouldEnableTg
                )
                settingsDao.upsert(updatedSettings.toEntity())
                scalpEngine.setSettings(updatedSettings)
            }

            if (sendWelcome) {
                val welcomeTargets = (res.newlyAddedIds + res.startRequestIds).distinct()
                if (welcomeTargets.isNotEmpty()) {
                    coroutineScope {
                        welcomeTargets.map { cid ->
                            async {
                                val welcomeRes = telegram.sendBotActivatedWelcome(cleanToken, cid)
                                if (welcomeRes.ok) {
                                    telegramSubscriberDao.markWelcomed(cid, System.currentTimeMillis())
                                    addLog("INFO", "TELEGRAM", "تم اشتراك الحساب $cid عبر /start وإرسال رسالة تفعيل الإشارات ✓")
                                }
                            }
                        }.awaitAll()
                    }
                }
            }
            if (res.newlyAddedIds.isNotEmpty()) {
                addLog(
                    "INFO",
                    "TELEGRAM",
                    "تم حفظ ${mergedIds.size} حسابات تيليجرام في Room ($mergedChatStr)"
                )
            }
        }
        res
    }

    suspend fun autoSyncTelegram(token: String): TelegramSyncResult {
        val cleanToken = token.trim()
        val res = syncTelegramSubscribersIfConfigured(tokenOverride = cleanToken, sendWelcome = true)
            ?: TelegramSyncResult(ok = false, error = "NO_TOKEN")
        if (!res.ok) {
            addLog("WARN", "TELEGRAM", "تعذرت المزامنة التلقائية: ${res.error}")
        }
        return res
    }

    suspend fun pollOnce(forceScan: Boolean = false): Result<Unit> = pollMutex.withLock {
        ensureHydrated()
        val settings = getSettingsOnce()
        val symbol = settings.symbol.ifBlank { "XAU_USDT" }
        val alertSymbol = when {
            priceAlertDao.getEnabledAlertsOnce(symbol).isNotEmpty() -> symbol
            symbol != "XAU_USDT" && priceAlertDao.getEnabledAlertsOnce("XAU_USDT").isNotEmpty() -> "XAU_USDT"
            else -> null
        }
        val hasActiveAlerts = alertSymbol != null || (settings.volatilityAlertEnabled && settings.telegramEnabled)
        val effectiveAlertSymbol = alertSymbol ?: symbol

        if ((_snapshot.value.isPaused || !settings.enabled) && !forceScan) {
            if (hasActiveAlerts) {
                fetchAndUpdateGoldPrice(effectiveAlertSymbol)
            }
            return@withLock Result.success(Unit)
        }

        scalpEngine.setSettings(settings)

        return@withLock try {
            val (k1Res, k5Res, k15Res, k1hRes, dealsRes) = coroutineScope {
                val d1 = async { mexc.fetchKlines(symbol, "Min1", 600) }
                val d5 = async { mexc.fetchKlines(symbol, "Min5", 300) }
                val d15 = async { mexc.fetchKlines(symbol, "Min15", 120) }
                val d1h = async { mexc.fetchKlines(symbol, "Min60", 100) }
                val dd = async { mexc.fetchDeals(symbol, 100) }
                Quint(d1.await(), d5.await(), d15.await(), d1h.await(), dd.await())
            }

            if (k1Res.isFailure) {
                val errMsg = "خطأ بيانات MEXC: ${k1Res.exceptionOrNull()?.message ?: "لا يوجد اتصال"}"
                _snapshot.value = _snapshot.value.copy(
                    lastPollAt = System.currentTimeMillis(),
                    lastError = errMsg
                )
                addLog("WARN", "MEXC", errMsg)
                if (hasActiveAlerts) {
                    fetchAndUpdateGoldPrice(effectiveAlertSymbol)
                }
                return@withLock Result.failure(k1Res.exceptionOrNull() ?: Exception(errMsg))
            }

            val candles1m = analysis.normalizeKlinesJson(k1Res.getOrThrow())
            if (candles1m.size < 60) {
                val errMsg = "بيانات الشموع غير كافية (${candles1m.size}/60)"
                _snapshot.value = _snapshot.value.copy(
                    lastPollAt = System.currentTimeMillis(),
                    lastError = errMsg
                )
                if (hasActiveAlerts) {
                    fetchAndUpdateGoldPrice(effectiveAlertSymbol, candles1m.lastOrNull()?.c)
                }
                return@withLock Result.success(Unit)
            }

            val candles5m = k5Res.getOrNull()?.let { analysis.normalizeKlinesJson(it) }
            val candles15m = k15Res.getOrNull()?.let { analysis.normalizeKlinesJson(it) }
            val candles1h = k1hRes.getOrNull()?.let { analysis.normalizeKlinesJson(it) }
            analysis.setCandles(candles1m, candles5m, candles15m)

            // Keep recent candles from the same MEXC source cached for technical analysis
            persistCandles(symbol, "1m", candles1m.takeLast(600))
            if (!candles5m.isNullOrEmpty()) persistCandles(symbol, "5m", candles5m.takeLast(300))
            if (!candles15m.isNullOrEmpty()) persistCandles(symbol, "15m", candles15m.takeLast(120))
            if (!candles1h.isNullOrEmpty()) persistCandles(symbol, "1h", candles1h.takeLast(100))

            val effectiveCandles1h = candles1h?.takeIf { it.isNotEmpty() }
                ?: candleDao.getCandles(symbol, "1h").map { Candle(it.t, it.o, it.h, it.l, it.c, it.v) }
            _multiTimeframe.value = MultiTimeframeEngine.compute(
                analysis = analysis,
                candles1m = candles1m,
                candles5m = candles5m.orEmpty(),
                candles15m = candles15m.orEmpty(),
                candles1h = effectiveCandles1h
            )

            if (dealsRes.isSuccess) {
                val (_, closedMinutes) = flowEngine.ingestDealsJson(dealsRes.getOrThrow())
                for ((ts, delta, cvd) in closedMinutes) {
                    flowDao.insert(FlowMinuteEntity(minuteTs = ts, symbol = symbol, delta = delta, cvd = cvd))
                }
                if (closedMinutes.isNotEmpty()) {
                    flowDao.pruneOlderThan(System.currentTimeMillis() - 12L * 3600_000L)
                }
            }

            updateSnapshotFromCandles(candles1m, symbol, effectiveCandles1h)
            if (_livePriceUpdatesEnabled.value || forceScan || hasActiveAlerts) {
                fetchAndUpdateGoldPrice(symbol, candles1m.lastOrNull()?.c)
                if (alertSymbol != null && alertSymbol != symbol) {
                    fetchAndUpdateGoldPrice(alertSymbol)
                }
            }

            val lastClosedTime = if (candles1m.size >= 2) candles1m[candles1m.size - 2].t else 0L
            val isNewCandle = lastClosedTime != lastClosedCandleTime
            if (isNewCandle) lastClosedCandleTime = lastClosedTime

            if (isNewCandle || forceScan) {
                val closedCandles = candles1m.dropLast(1)
                val rawSignals = scalpEngine.scan(closedCandles, analysis.getCandles("5m"))
                if (rawSignals.isNotEmpty()) {
                    processSignals(rawSignals, settings)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            val errMsg = "خطأ دورة التحليل: ${e.message ?: "غير معروف"}"
            _snapshot.value = _snapshot.value.copy(
                lastPollAt = System.currentTimeMillis(),
                lastError = errMsg
            )
            addLog("WARN", "POLL", errMsg)
            Result.failure(e)
        }
    }

    private suspend fun persistCandles(symbol: String, tf: String, list: List<Candle>) {
        if (list.isEmpty()) return
        val entities = list.map { c ->
            CandleEntity(
                id = "${symbol}_${tf}_${c.t}",
                symbol = symbol,
                timeframe = tf,
                t = c.t,
                o = c.o,
                h = c.h,
                l = c.l,
                c = c.c,
                v = c.v
            )
        }
        candleDao.insertAll(entities)
        val oldestKept = list.first().t
        candleDao.pruneOlderThan(symbol, tf, oldestKept)
    }

    private fun updateSnapshotFromCandles(
        candles1m: List<Candle>,
        symbol: String,
        candles1h: List<Candle> = emptyList()
    ) {
        val last = candles1m.lastOrNull() ?: return
        val closes1 = candles1m.map { it.c }
        val rsiSeries = analysis.rsiSeries(closes1, 14)
        val rsiVal = rsiSeries.lastOrNull()
        val atrVal = analysis.atrLast(candles1m, 14)
        val candles5 = analysis.getCandles("5m")
        val closes5 = candles5.map { it.c }
        val ema200 = analysis.emaLast(closes5, 200) ?: analysis.emaLast(closes5, 50)
        val regime = analysis.marketRegime(candles1m)
        val bias15 = scalpEngine.getBias15(candles1m)
        val session = scalpEngine.getSessionInfo(System.currentTimeMillis())
        val vp = scalpEngine.getVolumeProfile(candles1m)
        val flow = flowEngine.getSnapshot()

        val currentActive = _snapshot.value.activeSignal?.takeIf { System.currentTimeMillis() < it.expiresAt }
        val currentVeto = _snapshot.value.lastVeto?.takeIf { System.currentTimeMillis() - _snapshot.value.lastVetoAt <= 180_000L }

        _snapshot.value = _snapshot.value.copy(
            symbol = symbol,
            price = last.c,
            rsi1m = rsiVal,
            atr1m = atrVal,
            ema200_5m = ema200,
            regime = regime,
            bias15 = bias15,
            session = session,
            volumeProfile = vp,
            flow = flow,
            activeSignal = currentActive,
            lastVeto = currentVeto,
            lastVetoAt = if (currentVeto != null) _snapshot.value.lastVetoAt else 0L,
            lastPollAt = System.currentTimeMillis(),
            lastError = null,
            candleCount1m = candles1m.size
        )
    }

    private suspend fun processSignals(rawSignals: List<ScalpSignal>, settings: EngineSettings) {
        val now = System.currentTimeMillis()
        val effectiveMinScore = settings.minScore.coerceIn(90, 100)
        val recentHistory = _sessionSignals.value.filter { it.analystVerdict == "APPROVE" }

        for (raw in rawSignals) {
            if (now > raw.expiresAt) continue
            // Strictly filter out < 90% signals (no 65%-70% random signals)
            if (raw.score < effectiveMinScore) continue
            if (now - lastAnySignalAt < 45_000L) continue

            // Hourly cap
            val hourAgo = now - 3_600_000L
            while (sentTimestamps.isNotEmpty() && sentTimestamps.first() <= hourAgo) {
                sentTimestamps.removeFirst()
            }
            if (sentTimestamps.size >= settings.maxSignalsPerHour) {
                addLog("WARN", "SIGNALS", "تم بلوغ الحد الأقصى للإشارات بالساعة (${settings.maxSignalsPerHour})")
                continue
            }

            // Cross-strategy duplicate check (10 min + entry within 0.6)
            val isDuplicate = recentHistory.any { h ->
                h.direction == raw.direction &&
                    abs(h.entry - raw.entry) < 0.6 &&
                    now - h.createdAt < 600_000L
            }
            if (isDuplicate) continue

            val review: AnalystReview = AnalystEngine.review(
                signal = raw,
                regime = scalpEngine.lastRegime,
                bias15 = scalpEngine.lastBias15,
                flow = flowEngine.getSnapshot()
            )
            val reviewed = raw.copy(analyst = review)

            if (review.verdict == "VETO") {
                _snapshot.value = _snapshot.value.copy(
                    lastVeto = reviewed to review,
                    lastVetoAt = now
                )
                addLog("VETO", reviewed.strategy, "رفض المحلّل ${reviewed.direction}: ${review.hardVeto}")
                continue
            }

            lastAnySignalAt = now
            sentTimestamps.addLast(now)
            appendSessionSignal(reviewed.toEntity("PENDING"))
            _snapshot.value = _snapshot.value.copy(activeSignal = reviewed)
            _newApprovedSignals.tryEmit(reviewed)
            addLog("SIGNAL", reviewed.strategy, "صفقة ${reviewed.direction} @ ${reviewed.entry} (قوة ${reviewed.score}% · ثقة ${review.confidence}%)")

            if (settings.soundEnabled) playAlertTone()

            val activeTargets = resolveActiveTelegramTargets(settings.telegramChatId)
            val delivery = telegram.sendSignal(
                signal = reviewed,
                botToken = settings.telegramBotToken,
                chatId = activeTargets.joinToString(","),
                enabled = settings.telegramEnabled
            )
            if (delivery.ok && !delivery.skipped && activeTargets.isNotEmpty()) {
                telegramSubscriberDao.markDispatched(activeTargets, System.currentTimeMillis())
            }
            val tgStatus = when {
                delivery.ok && !delivery.skipped -> "SENT"
                delivery.skipped -> "SKIPPED"
                else -> "FAILED"
            }
            updateSessionSignalTelegramStatus(reviewed.id, tgStatus)
            if (!delivery.ok && !delivery.skipped) {
                addLog("WARN", "TELEGRAM", "فشل إرسال الصفقة لتيليجرام: ${delivery.error}")
            }
        }
    }

    private fun playAlertTone() {
        repoScope.launch {
            var tg: ToneGenerator? = null
            try {
                tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
                kotlinx.coroutines.delay(450L)
            } catch (_: Exception) {
            } finally {
                try {
                    tg?.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private data class Quint<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

    private fun SettingsEntity.toDomain() = EngineSettings(
        enabled = enabled,
        symbol = symbol,
        telegramEnabled = telegramEnabled,
        telegramBotToken = telegramBotToken,
        telegramChatId = telegramChatId,
        minScore = minScore.coerceIn(90, 100),
        ttlSeconds = ttlSeconds,
        riskReward = riskReward,
        maxSignalsPerHour = maxSignalsPerHour,
        soundEnabled = soundEnabled,
        strategies = StrategyToggles(goldPrime, sessionORB, trendPullback, meanReversion, asianSweep, smc),
        serverAutoStart = serverAutoStart,
        httpServerEnabled = httpServerEnabled,
        httpPort = httpPort,
        pollIntervalSec = pollIntervalSec,
        volatilityAlertEnabled = volatilityAlertEnabled,
        volatilityThresholdPercent = volatilityThresholdPercent,
        darkThemeEnabled = darkThemeEnabled,
        genkitFlowUrl = genkitFlowUrl
    )

    private fun EngineSettings.toEntity() = SettingsEntity(
        id = 1,
        enabled = enabled,
        symbol = symbol,
        telegramEnabled = telegramEnabled,
        telegramBotToken = telegramBotToken,
        telegramChatId = telegramChatId,
        minScore = minScore.coerceIn(90, 100),
        ttlSeconds = ttlSeconds,
        riskReward = riskReward,
        maxSignalsPerHour = maxSignalsPerHour,
        soundEnabled = soundEnabled,
        goldPrime = strategies.goldPrime,
        sessionORB = strategies.sessionORB,
        trendPullback = strategies.trendPullback,
        meanReversion = strategies.meanReversion,
        asianSweep = strategies.asianSweep,
        smc = strategies.smc,
        serverAutoStart = serverAutoStart,
        httpServerEnabled = httpServerEnabled,
        httpPort = httpPort,
        pollIntervalSec = pollIntervalSec,
        volatilityAlertEnabled = volatilityAlertEnabled,
        volatilityThresholdPercent = volatilityThresholdPercent,
        darkThemeEnabled = darkThemeEnabled,
        genkitFlowUrl = genkitFlowUrl
    )

    private fun ScalpSignal.toEntity(tgStatus: String) = SignalEntity(
        id = id,
        symbol = symbol,
        strategy = strategy,
        direction = direction,
        side = side,
        entry = entry,
        stopLoss = stopLoss,
        takeProfit1 = takeProfit1,
        takeProfit2 = takeProfit,
        takeProfit3 = effectiveTp3(),
        tp1Source = tp1Source,
        risk = risk,
        riskReward = riskReward,
        score = score,
        reasons = reasons.joinToString(" · "),
        session = session,
        ttlSeconds = ttlSeconds,
        createdAt = createdAt,
        expiresAt = expiresAt,
        analystVerdict = analyst?.verdict ?: "APPROVE",
        analystConfidence = analyst?.confidence ?: score,
        analystNotes = analyst?.notes?.joinToString("\n") ?: "",
        hardVeto = analyst?.hardVeto,
        telegramStatus = tgStatus,
        cvdStrength = cvdStrength,
        regime = regime,
        bias15 = bias15
    )
}

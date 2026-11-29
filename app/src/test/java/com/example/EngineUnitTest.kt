package com.example

import com.example.engine.AnalysisEngine
import com.example.engine.AnalystEngine
import com.example.engine.FlowEngine
import com.example.engine.FlowSnapshot
import com.example.engine.MarketRegime
import com.example.engine.ScalpSignal
import com.example.engine.ScoreContext
import com.example.engine.ScoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EngineUnitTest {

    @Test
    fun `analysis engine normalizes mexc klines and computes indicators`() {
        val analysis = AnalysisEngine()
        val now = System.currentTimeMillis()
        val times = (0 until 120).map { (now - (120 - it) * 60_000L) / 1000L }
        val opens = (0 until 120).map { 2650.0 + it * 0.15 }
        val highs = opens.map { it + 1.8 }
        val lows = opens.map { it - 1.2 }
        val closes = opens.map { it + 0.6 }
        val vols = (0 until 120).map { 100.0 + it }

        val json = """
            {
              "success": true,
              "data": {
                "time": $times,
                "open": $opens,
                "high": $highs,
                "low": $lows,
                "close": $closes,
                "vol": $vols
              }
            }
        """.trimIndent()

        val candles = analysis.normalizeKlinesJson(json)
        assertEquals(120, candles.size)
        val rsi = analysis.rsiSeries(candles.map { it.c }, 14)
        assertNotNull(rsi.last())
        val vp = analysis.volumeProfile(candles)
        assertNotNull(vp)
        assertTrue(vp!!.vah >= vp.poc && vp.poc >= vp.valPrice)
        val regime = analysis.marketRegime(candles)
        assertTrue(regime.type in setOf("trend", "range", "volatile", "dead"))
    }

    @Test
    fun `flow engine ingests mexc deals and calculates cvd and 30m pressure`() {
        val flow = FlowEngine()
        val now = System.currentTimeMillis()
        val json = """
            {
              "success": true,
              "data": [
                {"i": "1", "p": 2660.5, "v": 120, "T": 1, "t": ${now - 120_000}},
                {"i": "2", "p": 2661.0, "v": 30,  "T": 2, "t": ${now - 60_000}},
                {"i": "3", "p": 2661.5, "v": 80,  "T": 1, "t": $now}
              ]
            }
        """.trimIndent()

        val (added, _) = flow.ingestDealsJson(json)
        assertEquals(3, added)
        val snap = flow.getSnapshot()
        assertEquals(170.0, snap.cvd, 0.001)
        assertTrue((snap.buyPressureWindow ?: 0.0) > 0.8)
    }

    @Test
    fun `score and analyst engines veto dead market and approve strong setups`() {
        val lowScoreRes = ScoreEngine.evaluate(
            ScoreContext(
                baseScore = 52,
                strategy = "GOLD_PRIME",
                direction = "LONG",
                reasons = listOf("setup"),
                trendAligned = false,
                flowStrength = 50,
                momentum = 50,
                sessionAdjustment = 0,
                volatilityOk = true,
                vpConfluence = false,
                riskQuality = 60,
                minScore = 65 // Even if caller passes 65, ScoreEngine enforces 90%+
            )
        )
        assertTrue(!lowScoreRes.passed)
        assertTrue(lowScoreRes.score < 90)

        val scoreRes = ScoreEngine.evaluate(
            ScoreContext(
                baseScore = 65,
                strategy = "GOLD_PRIME",
                direction = "LONG",
                reasons = listOf("liquidity-sweep"),
                trendAligned = true,
                flowStrength = 90,
                momentum = 88,
                sessionAdjustment = 14,
                volatilityOk = true,
                vpConfluence = true,
                riskQuality = 85,
                minScore = 65
            )
        )
        assertTrue(scoreRes.passed)
        assertTrue(scoreRes.score >= 90)

        val signal = ScalpSignal(
            id = "sig_test",
            symbol = "XAU_USDT",
            strategy = "GOLD_PRIME",
            direction = "LONG",
            side = "BUY",
            entry = 2660.0,
            stopLoss = 2657.0,
            takeProfit1 = 2664.5,
            takeProfit = 2666.0,
            tp1Source = "fixed-1.5R",
            risk = 3.0,
            riskReward = 2.0,
            score = scoreRes.score,
            scoreComponents = scoreRes.components,
            reasons = scoreRes.reasons,
            session = "london-ny-overlap",
            ttlMs = 150_000,
            ttlSeconds = 150,
            createdAt = System.currentTimeMillis(),
            expiresAt = System.currentTimeMillis() + 150_000,
            version = "42.0.0",
            cvdStrength = 85
        )

        val deadReview = AnalystEngine.review(
            signal = signal,
            regime = MarketRegime("dead", "LONG", 15.0, 2, 0.3),
            bias15 = "LONG",
            flow = FlowSnapshot(buyPressureWindow = 0.7)
        )
        assertEquals("VETO", deadReview.verdict)

        val goodReview = AnalystEngine.review(
            signal = signal,
            regime = MarketRegime("range", "LONG", 18.0, 50, 2.0),
            bias15 = "LONG",
            flow = FlowSnapshot(buyPressureWindow = 0.75, sellPressureWindow = 0.25)
        )
        assertEquals("APPROVE", goodReview.verdict)
        assertTrue(goodReview.confidence >= 60)
    }

    @Test
    fun `room priceAlertDao manages active target price alerts without storing trade or price history`() = kotlinx.coroutines.test.runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.AppDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val alertDao = db.priceAlertDao()
            val alertId = alertDao.insert(
                com.example.data.local.PriceAlertEntity(
                    symbol = "XAU_USDT",
                    targetPrice = 2700.0,
                    condition = "ABOVE",
                    note = "Breakout level",
                    enabled = true,
                    oneShot = true
                )
            )
            assertEquals(1, alertDao.getEnabledAlertsOnce("XAU_USDT").size)
            alertDao.markTriggered(alertId, 1_700_000_005_000L, keepEnabled = false)
            assertEquals(0, alertDao.getEnabledAlertsOnce("XAU_USDT").size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `telegramClient formats Arabic signal with entry SL and 3 TPs and blocks signals below 90`() = kotlinx.coroutines.test.runTest {
        val client = com.example.data.remote.TelegramClient()
        val strongSignal = ScalpSignal(
            id = "sig_92",
            symbol = "XAU_USDT",
            strategy = "GOLD_PRIME",
            direction = "LONG",
            side = "BUY",
            entry = 2660.0,
            stopLoss = 2657.0,
            takeProfit1 = 2664.5,
            takeProfit = 2666.0,
            takeProfit3 = 2669.0,
            tp1Source = "fixed-1.5R",
            risk = 3.0,
            riskReward = 2.0,
            score = 92,
            scoreComponents = emptyMap(),
            reasons = listOf("liquidity-sweep"),
            session = "london-ny-overlap",
            ttlMs = 150_000,
            ttlSeconds = 150,
            createdAt = System.currentTimeMillis(),
            expiresAt = System.currentTimeMillis() + 150_000,
            version = "42.0.0",
            cvdStrength = 90
        )

        val formatted = client.formatSignal(strongSignal)
        assertTrue(formatted.contains("دخول:"))
        assertTrue(formatted.contains("2660.00"))
        assertTrue(formatted.contains("وقف خسارة:"))
        assertTrue(formatted.contains("2657.00"))
        assertTrue(formatted.contains("أخذ ربح 1:"))
        assertTrue(formatted.contains("2664.50"))
        assertTrue(formatted.contains("أخذ ربح 2:"))
        assertTrue(formatted.contains("2666.00"))
        assertTrue(formatted.contains("أخذ ربح 3:"))
        assertTrue(formatted.contains("2669.00"))
        assertTrue(formatted.contains("92%"))

        val weakSignal65 = strongSignal.copy(id = "sig_65", score = 65)
        val res65 = client.sendSignal(weakSignal65, botToken = "bot", chatId = "123", enabled = true)
        assertTrue(res65.skipped)
        assertEquals("BELOW_90_THRESHOLD", res65.error)

        val weakSignal70 = strongSignal.copy(id = "sig_70", score = 70)
        val res70 = client.sendSignal(weakSignal70, botToken = "bot", chatId = "123", enabled = true)
        assertTrue(res70.skipped)
        assertEquals("BELOW_90_THRESHOLD", res70.error)
    }

    @Test
    fun `gold price widget formatter and remoteViews render market activity cleanly`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val latest = com.example.data.local.GoldPriceEntity(
            id = 5L,
            symbol = "XAU_USDT",
            price = 2694.50,
            bid = 2694.20,
            ask = 2694.70,
            high24h = 2701.0,
            low24h = 2665.0,
            changePercent = 1.24,
            timestamp = 1_700_000_120_000L
        )
        val previous = com.example.data.local.GoldPriceEntity(
            id = 4L,
            symbol = "XAU_USDT",
            price = 2692.00,
            timestamp = 1_700_000_060_000L
        )
        val snapshot = com.example.engine.LiveMarketSnapshot(
            symbol = "XAU_USDT",
            price = 2694.50,
            regime = MarketRegime("trend", "LONG", 28.0, 60, 2.5),
            bias15 = "LONG"
        )

        val state = com.example.widget.GoldPriceWidgetFormatter.formatState(
            latest = latest,
            previous = previous,
            snapshot = snapshot,
            latestSignal = null,
            activeAlertCount = 2
        )

        assertEquals("XAU/USDT", state.symbolLabel)
        assertEquals("2694.50", state.priceText)
        assertEquals("+1.24%", state.changeText)
        assertEquals(1, state.changeDirection)
        assertEquals("▲ +2.50", state.tickDeltaText)
        assertTrue(state.bidAskRangeText.contains("Bid 2694.20 · Ask 2694.70"))
        assertTrue(state.activityText.contains("2 أهداف"))

        val remoteViews = com.example.widget.GoldPriceWidgetProvider.buildRemoteViews(context, state)
        assertNotNull(remoteViews)
    }

    @Test
    fun `price trend calculator orders Room points chronologically and computes trend metrics`() {
        val descHistory = listOf(
            com.example.data.local.GoldPriceEntity(id = 3L, price = 2690.0, timestamp = 1_700_000_180_000L),
            com.example.data.local.GoldPriceEntity(id = 2L, price = 2684.0, timestamp = 1_700_000_120_000L),
            com.example.data.local.GoldPriceEntity(id = 1L, price = 2680.0, timestamp = 1_700_000_060_000L)
        )
        val summary = com.example.ui.screens.PriceTrendCalculator.compute(descHistory, 30)
        assertNotNull(summary)
        assertEquals(3, summary!!.chronologicalPoints.size)
        assertEquals(2680.0, summary.chronologicalPoints.first().price, 0.001)
        assertEquals(2690.0, summary.chronologicalPoints.last().price, 0.001)
        assertEquals(2680.0, summary.minPrice, 0.001)
        assertEquals(2690.0, summary.maxPrice, 0.001)
        assertEquals(10.0, summary.deltaPrice, 0.001)
    }

    @Test
    fun `position pnl calculator computes long short usdt notional fees and risk reward`() {
        val longResult = com.example.engine.PositionPnlCalculator.calculate(
            com.example.engine.PnlCalculationInput(
                side = com.example.engine.TradeSide.LONG,
                entryPrice = 2650.0,
                targetExitPrice = 2700.0,
                stopLossPrice = 2630.0,
                positionSize = 2.0,
                sizeUnit = com.example.engine.PositionSizeUnit.XAU_OUNCE,
                leverage = 10,
                takerFeePercent = 0.06
            )
        )
        assertNotNull(longResult)
        assertEquals(2.0, longResult!!.quantityXau, 0.0001)
        assertEquals(530.0, longResult.marginRequiredUsdt, 0.01)
        assertEquals(100.0, longResult.grossPnlUsdt, 0.01)
        val expectedFees = (5300.0 + 5400.0) * 0.0006
        assertEquals(expectedFees, longResult.estimatedFeesUsdt, 0.01)
        assertEquals(100.0 - expectedFees, longResult.netPnlUsdt, 0.01)
        assertTrue((longResult.stopLossPnlUsdt ?: 0.0) < 0.0)
        assertTrue((longResult.riskRewardRatio ?: 0.0) > 2.0)

        val shortResult = com.example.engine.PositionPnlCalculator.calculate(
            com.example.engine.PnlCalculationInput(
                side = com.example.engine.TradeSide.SHORT,
                entryPrice = 2700.0,
                targetExitPrice = 2646.0,
                positionSize = 5400.0,
                sizeUnit = com.example.engine.PositionSizeUnit.USDT_NOTIONAL,
                leverage = 20,
                takerFeePercent = 0.0
            )
        )
        assertNotNull(shortResult)
        assertEquals(2.0, shortResult!!.quantityXau, 0.0001)
        assertEquals(108.0, shortResult.netPnlUsdt, 0.01)
        assertEquals(270.0, shortResult.marginRequiredUsdt, 0.01)
        assertEquals(40.0, shortResult.roiOnMarginPercent, 0.01)
    }

    @Test
    fun `internal gold ai engine generates free live volatility report trend forecast and coach reply`() = kotlinx.coroutines.test.runTest {
        val now = 1_700_000_000_000L
        val points = listOf(
            com.example.data.local.GoldPriceEntity(id = 1L, symbol = "XAU_USDT", price = 2650.0, high24h = 2655.0, low24h = 2645.0, timestamp = now - 3_600_000L),
            com.example.data.local.GoldPriceEntity(id = 2L, symbol = "XAU_USDT", price = 2670.0, high24h = 2675.0, low24h = 2645.0, timestamp = now - 1_800_000L),
            com.example.data.local.GoldPriceEntity(id = 3L, symbol = "XAU_USDT", price = 2682.0, high24h = 2685.0, low24h = 2645.0, timestamp = now)
        )
        val stats = com.example.ai.RoomVolatilityCalculator.compute(points, "XAU_USDT", nowMs = now)
        assertNotNull(stats)
        assertEquals(3, stats!!.sampleCount)
        assertEquals(40.0, stats.rangeUsd, 0.01)
        assertTrue(stats.stdDevUsd > 0.0)

        val aiRepo = com.example.ai.InternalVolatilityAiRepository()
        assertEquals(false, aiRepo.isPlaceholderMode)
        val report = aiRepo.generateDailyVolatilityReport(
            stats = stats,
            snapshot = com.example.engine.LiveMarketSnapshot(symbol = "XAU_USDT", price = 2682.0, rsi1m = 63.5, bias15 = "LONG")
        )
        assertEquals(false, report.isSampleResponse)
        assertTrue(report.summaryBody.contains("XAU_USDT"))
        assertTrue(report.sentimentScore in 0..100)
        assertTrue(report.sentimentLabel.isNotBlank())

        val trendRepo = com.example.ai.InternalTrendPredictionRepository()
        val trendInput = com.example.ai.RoomTrendInputBuilder.build(points, "XAU_USDT")
        val prediction = trendRepo.predictTrend(
            input = trendInput,
            snapshot = com.example.engine.LiveMarketSnapshot(symbol = "XAU_USDT", price = 2682.0, rsi1m = 63.5, bias15 = "LONG")
        )
        assertEquals(com.example.ai.TrendDirection.BULLISH, prediction.direction)
        assertTrue(prediction.confidencePercent in 40..96)

        val coachReply = com.example.ai.InternalGoldAiEngine.generateCoachReply(
            userQuestion = "ما تقييمك للوضع الحالي ووقف الخسارة؟",
            marketContextBlock = "السعر 2682",
            snapshot = com.example.engine.LiveMarketSnapshot(symbol = "XAU_USDT", price = 2682.0, atr1m = 2.4, rsi1m = 63.5),
            multiTimeframe = null
        )
        assertTrue(coachReply.contains("2682"))
        assertTrue(coachReply.contains("مجاني"))
    }

    @Test
    fun `volatility window detector evaluates 5 minute price movement against threshold`() {
        val now = 1_700_005_000_000L
        val windowPrices = listOf(
            // Old reading outside 5m window (6 minutes ago) should be ignored even if extreme
            com.example.data.local.GoldPriceEntity(id = 1L, symbol = "XAU_USDT", price = 2500.0, timestamp = now - 360_000L),
            // Inside 5m window (4m ago -> 1m ago)
            com.example.data.local.GoldPriceEntity(id = 2L, symbol = "XAU_USDT", price = 2680.0, timestamp = now - 240_000L),
            com.example.data.local.GoldPriceEntity(id = 3L, symbol = "XAU_USDT", price = 2682.0, timestamp = now - 60_000L)
        )

        // Small tick inside threshold (2680 -> 2685 is ~0.186% < 0.50%)
        val calm = com.example.engine.VolatilityWindowDetector.evaluate(
            recentPrices = windowPrices,
            symbol = "XAU_USDT",
            currentPrice = 2685.0,
            thresholdPercent = 0.50,
            nowMs = now
        )
        assertEquals(false, calm.triggered)
        assertEquals(2680.0, calm.minPrice, 0.001)
        assertTrue(calm.swingPercent < 0.50)

        // Sharp upward spike inside 5m window (2680 -> 2700 is ~0.746% >= 0.50%)
        val spikeUp = com.example.engine.VolatilityWindowDetector.evaluate(
            recentPrices = windowPrices,
            symbol = "XAU_USDT",
            currentPrice = 2700.0,
            thresholdPercent = 0.50,
            nowMs = now
        )
        assertTrue(spikeUp.triggered)
        assertEquals("UP", spikeUp.direction)
        assertEquals(2680.0, spikeUp.minPrice, 0.001)
        assertEquals(2700.0, spikeUp.maxPrice, 0.001)
        assertEquals((20.0 / 2680.0) * 100.0, spikeUp.swingPercent, 0.001)

        // Sharp downward drop inside 5m window (2682 -> 2660 is ~0.827% >= 0.50%)
        val spikeDown = com.example.engine.VolatilityWindowDetector.evaluate(
            recentPrices = windowPrices,
            symbol = "XAU_USDT",
            currentPrice = 2660.0,
            thresholdPercent = 0.50,
            nowMs = now
        )
        assertTrue(spikeDown.triggered)
        assertEquals("DOWN", spikeDown.direction)
        assertEquals(2660.0, spikeDown.minPrice, 0.001)
        assertEquals(2682.0, spikeDown.maxPrice, 0.001)
    }

    @Test
    fun `room trend input builder computes chronological series and handles insufficient samples`() {
        val single = listOf(
            com.example.data.local.GoldPriceEntity(id = 1L, symbol = "XAU_USDT", price = 2650.0, timestamp = 1_700_000_000_000L)
        )
        assertEquals(null, com.example.ai.RoomTrendInputBuilder.build(single))

        val points = (0 until 25).map { idx ->
            com.example.data.local.GoldPriceEntity(
                id = idx + 1L,
                symbol = "XAU_USDT",
                price = 2650.0 + idx * 1.5,
                timestamp = 1_700_000_000_000L + idx * 60_000L
            )
        }
        val input = com.example.ai.RoomTrendInputBuilder.build(points.reversed(), "XAU_USDT", maxTimelineSamples = 12)
        assertNotNull(input)
        assertEquals(25, input!!.sampleCount)
        assertEquals(2650.0, input.earliestPrice, 0.001)
        assertEquals(2686.0, input.latestPrice, 0.001)
        assertTrue(input.smaSpreadUsd > 0.0)
        assertEquals(24, input.higherHighsCount)
        assertEquals(0, input.lowerLowsCount)
        assertEquals(12, input.sampledTimeline.size)
    }

    @Test
    fun `market news rss parser extracts clean financial headlines and urls`() {
        val sampleRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <item>
                  <title>Gold &amp; XAU/USD climb as Treasury yields ease - Reuters</title>
                  <link>https://example.com/gold-news-1</link>
                  <pubDate>Fri, 28 Nov 2026 07:30:00 GMT</pubDate>
                  <source>Reuters</source>
                </item>
                <item>
                  <title>Fed minutes signal cautious rate path - Bloomberg</title>
                  <link>https://example.com/gold-news-2</link>
                  <pubDate>Fri, 28 Nov 2026 06:15:00 GMT</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val repo = com.example.ai.InternalMarketNewsRepository()
        val parsed = repo.parseRssXml(sampleRss)
        assertEquals(2, parsed.size)
        assertEquals("Gold & XAU/USD climb as Treasury yields ease - Reuters", parsed[0].title)
        assertEquals("Reuters", parsed[0].source)
        assertEquals("https://example.com/gold-news-1", parsed[0].url)
        assertEquals("Bloomberg", parsed[1].source)
    }

    @Test
    fun `multiTimeframeEngine computes confluence across 1m 5m 15m and 1H`() {
        val analysis = AnalysisEngine()
        fun buildRisingCandles(count: Int, step: Double): List<com.example.engine.Candle> {
            return (0 until count).map { idx ->
                val base = 2650.0 + idx * step
                com.example.engine.Candle(
                    t = 1_700_000_000_000L + idx * 60_000L,
                    o = base,
                    h = base + 0.8,
                    l = base - 0.5,
                    c = base + 0.4,
                    v = 500.0 + idx
                )
            }
        }
        val mtf = com.example.engine.MultiTimeframeEngine.compute(
            analysis = analysis,
            candles1m = buildRisingCandles(40, 0.6),
            candles5m = buildRisingCandles(40, 0.9),
            candles15m = buildRisingCandles(40, 1.2),
            candles1h = buildRisingCandles(30, 1.5)
        )
        assertEquals(4, mtf.rows.size)
        assertEquals("BULLISH", mtf.overallBias)
        assertEquals(4, mtf.bullishCount)
        assertEquals(100, mtf.confluenceScore)
    }

    @Test
    fun `performanceAnalyticsCalculator summarizes strategy and session breakdowns`() {
        val sampleSignals = listOf(
            com.example.data.local.SignalEntity(
                id = "s1",
                symbol = "XAU_USDT",
                strategy = "GOLD_PRIME",
                direction = "LONG",
                side = "BUY",
                entry = 2680.0,
                stopLoss = 2675.0,
                takeProfit1 = 2687.5,
                takeProfit2 = 2690.0,
                tp1Source = "fixed",
                risk = 5.0,
                riskReward = 2.0,
                score = 84,
                reasons = "trend",
                session = "London",
                ttlSeconds = 150,
                createdAt = 1_700_000_000_000L,
                expiresAt = 1_700_000_150_000L,
                analystVerdict = "APPROVE",
                analystConfidence = 80,
                analystNotes = "",
                hardVeto = null,
                telegramStatus = "SENT",
                cvdStrength = 75,
                regime = "trend",
                bias15 = "LONG"
            ),
            com.example.data.local.SignalEntity(
                id = "s2",
                symbol = "XAU_USDT",
                strategy = "MEAN_REVERSION",
                direction = "SHORT",
                side = "SELL",
                entry = 2690.0,
                stopLoss = 2695.0,
                takeProfit1 = 2682.5,
                takeProfit2 = 2680.0,
                tp1Source = "fixed",
                risk = 5.0,
                riskReward = 2.0,
                score = 70,
                reasons = "ob",
                session = "London",
                ttlSeconds = 150,
                createdAt = 1_700_000_200_000L,
                expiresAt = 1_700_000_350_000L,
                analystVerdict = "VETO",
                analystConfidence = 45,
                analystNotes = "",
                hardVeto = "counter-trend",
                telegramStatus = "VETOED",
                cvdStrength = 35,
                regime = "trend",
                bias15 = "LONG"
            )
        )
        val summary = com.example.engine.PerformanceAnalyticsCalculator.compute(sampleSignals)
        assertEquals(2, summary.totalSignals)
        assertEquals(1, summary.approvedCount)
        assertEquals(1, summary.vetoedCount)
        assertEquals(50, summary.approvalRatePercent)
        assertEquals(77, summary.avgScore)
        assertEquals(2, summary.strategyBreakdown.size)
        assertEquals(1, summary.sessionBreakdown.size)
        assertEquals("London", summary.sessionBreakdown.first().sessionName)
    }

    @Test
    fun `macroContextClient parses yahoo finance chart json and computes negative pearson`() {
        val client = com.example.data.remote.MacroContextClient()
        val rawJson = """
            {
              "chart": {
                "result": [
                  {
                    "meta": {
                      "regularMarketPrice": 104.25,
                      "chartPreviousClose": 104.80
                    },
                    "indicators": {
                      "quote": [
                        {
                          "close": [104.80, 104.65, 104.50, 104.35, 104.25]
                        }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val quote = client.parseYahooChartJson(rawJson, "DX-Y.NYB", "مؤشر الدولار")
        assertEquals(104.25, quote.price, 0.001)
        assertTrue(quote.changePercent < 0.0)
        assertEquals(5, quote.seriesPoints.size)

        val inverseGold = listOf(2680.0, 2684.0, 2688.0, 2692.0, 2696.0)
        val pearson = client.computePearson(quote.seriesPoints, inverseGold)
        assertNotNull(pearson)
        assertTrue(pearson!! < -0.95)
    }

    @Test
    fun `economicCalendarClient parses weekly json events and classifies usd cpi impact`() {
        val client = com.example.data.remote.EconomicCalendarClient()
        val raw = """
            [
              {
                "title": "CPI m/m",
                "country": "USD",
                "date": "2026-11-28T13:30:00-05:00",
                "impact": "High",
                "forecast": "0.3%",
                "previous": "0.2%"
              },
              {
                "title": "Retail Sales m/m",
                "country": "EUR",
                "date": "2026-11-27T09:00:00Z",
                "impact": "Medium",
                "forecast": "0.1%",
                "previous": "0.0%"
              }
            ]
        """.trimIndent()
        val events = client.parseCalendarJson(raw)
        assertEquals(2, events.size)
        // Sorted ascending by timestamp: EUR event (Nov 27) comes before USD CPI (Nov 28)
        assertEquals("EUR", events[0].country)
        assertEquals("USD", events[1].country)
        assertEquals("High", events[1].impact)
        assertTrue(events[1].goldSensitivityNote.contains("XAU/USDT"))
    }

    @Test
    fun `supportResistanceCalculator extracts swing support resistance and preserves POC`() {
        val baseTs = 1_700_000_000_000L
        val prices = listOf(
            2680.0, 2684.0, 2690.0, 2685.0, 2678.0,
            2682.0, 2689.0, 2694.0, 2687.0, 2681.0,
            2685.0, 2691.0
        )
        val entities = prices.mapIndexed { idx, p ->
            com.example.data.local.GoldPriceEntity(
                id = idx + 1L,
                symbol = "XAU_USDT",
                price = p,
                timestamp = baseTs + idx * 60_000L
            )
        }
        val levels = com.example.ui.screens.SupportResistanceCalculator.compute(entities, poc = 2686.5)
        assertNotNull(levels)
        assertTrue(levels!!.resistanceLevel >= levels.supportLevel)
        assertEquals(2686.5, levels.poc ?: 0.0, 0.001)
    }

    @Test
    fun `expanded widget mini chart renderer and ai cache formatter render cleanly`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val baseTs = 1_700_000_000_000L
        val history = (0 until 15).map { idx ->
            com.example.data.local.GoldPriceEntity(
                id = idx + 1L,
                symbol = "XAU_USDT",
                price = 2680.0 + idx * 1.2,
                changePercent = 0.75,
                timestamp = baseTs + idx * 60_000L
            )
        }
        val bitmap = com.example.widget.WidgetMiniChartRenderer.renderBitmap(history, 400, 120)
        assertEquals(400, bitmap.width)
        assertEquals(120, bitmap.height)

        val trend = com.example.ai.TrendPredictionResult(
            direction = com.example.ai.TrendDirection.BULLISH,
            directionLabel = "صاعد (BULLISH)",
            confidencePercent = 84,
            horizonLabel = "15m",
            projectedSupport = 2680.0,
            projectedResistance = 2705.0,
            keyCatalyst = "زخم شرائي",
            rationale = "ارتفاع متواصل",
            sampleCountUsed = 15
        )
        com.example.widget.AiTrendCache.save(context, trend)
        val cached = com.example.widget.AiTrendCache.read(context)
        assertNotNull(cached)
        assertEquals("BULLISH", cached!!.direction)

        val state = com.example.widget.GoldPriceExpandedWidgetFormatter.formatState(
            latest = history.last(),
            previous = history[history.lastIndex - 1],
            snapshot = null,
            cachedAi = cached
        )
        assertTrue(state.aiBadgeText.contains("84%"))
        val remote = com.example.widget.GoldPriceExpandedWidgetProvider.buildRemoteViews(context, state, bitmap)
        assertNotNull(remote)
    }

    @Test
    fun `telegramVolatilityAlertService formats automated and live room volatility alerts cleanly`() = kotlinx.coroutines.test.runTest {
        val service = com.example.service.TelegramVolatilityAlertService()
        val now = 1_700_005_000_000L
        val spike = com.example.engine.VolatilitySpikeResult(
            symbol = "XAU_USDT",
            triggered = true,
            currentPrice = 2704.50,
            minPrice = 2682.00,
            maxPrice = 2705.20,
            baselinePrice = 2684.00,
            swingPercent = 0.86,
            netChangePercent = 0.76,
            thresholdPercent = 0.50,
            direction = "UP",
            sampleCount = 14,
            windowMinutes = 5
        )
        val snap = com.example.engine.LiveMarketSnapshot(
            symbol = "XAU_USDT",
            price = 2704.50,
            rsi1m = 68.4,
            regime = MarketRegime("volatile", "LONG", 31.0, 92, 3.2),
            bias15 = "LONG"
        )
        val stats = com.example.ai.RoomVolatilityStats(
            symbol = "XAU_USDT",
            sampleCount = 42,
            periodStartMs = now - 3_600_000L,
            periodEndMs = now,
            openPrice = 2678.0,
            closePrice = 2704.5,
            highPrice = 2705.2,
            lowPrice = 2675.0,
            rangeUsd = 30.2,
            rangePercent = 1.13,
            stdDevUsd = 8.4,
            avgTickMoveUsd = 1.6,
            netChangePercent = 0.99
        )

        val autoPayload = service.buildAutomatedVolatilityPayload(spike, snap, stats, timestampMs = now)
        assertTrue(autoPayload.triggered)
        assertTrue(autoPayload.htmlMessage.contains("XAU/USDT"))
        assertTrue(autoPayload.htmlMessage.contains("0.86%"))
        assertTrue(autoPayload.htmlMessage.contains("0.50%"))
        assertTrue(autoPayload.htmlMessage.contains("2704.50"))
        assertTrue(autoPayload.htmlMessage.contains("ملخص الجلسة (24س)"))
        assertTrue(autoPayload.notificationTitle.contains("XAU/USDT"))

        val (_, skippedSend) = service.dispatchAutomatedVolatilityAlert(
            spike = spike,
            snapshot = snap,
            settings = com.example.engine.EngineSettings(telegramEnabled = false),
            dailyStats = stats
        )
        assertTrue(skippedSend.skipped)
        assertEquals("TELEGRAM_DISABLED", skippedSend.error)

        val recent = listOf(
            com.example.data.local.GoldPriceEntity(id = 1L, symbol = "XAU_USDT", price = 2700.0, timestamp = now - 120_000L),
            com.example.data.local.GoldPriceEntity(id = 2L, symbol = "XAU_USDT", price = 2702.5, timestamp = now - 30_000L)
        )
        val livePayload = service.buildLiveMarketVolatilityPayload(
            symbol = "XAU_USDT",
            recentPrices = recent,
            snapshot = snap,
            settings = com.example.engine.EngineSettings(volatilityAlertEnabled = true, volatilityThresholdPercent = 0.50),
            dailyStats = stats,
            nowMs = now
        )
        assertNotNull(livePayload)
        assertTrue(livePayload!!.htmlMessage.contains("XAU/USDT"))
        assertTrue(livePayload.htmlMessage.contains("2704.50"))
    }

    @Test
    fun `localCandleAiModel produces high credibility BUY and SELL recommendations without external api key and filters weak setups`() {
        val now = 1_700_010_000_000L

        fun buildTrendingCandles(count: Int, start: Double, step: Double, up: Boolean, tfMs: Long): List<com.example.engine.Candle> {
            val list = ArrayList<com.example.engine.Candle>(count)
            for (i in 0 until count) {
                val base = start + (if (up) step * i else -step * i)
                val open: Double
                val close: Double
                val vol: Double
                if (i == count - 2) {
                    // Setup opposite small pullback candle just before engulfing trigger
                    open = base
                    close = if (up) base - 0.35 else base + 0.35
                    vol = 450.0
                } else if (i == count - 1) {
                    // Strong high-volume engulfing trigger candle
                    open = if (up) base - 0.45 else base + 0.45
                    close = if (up) base + 1.35 else base - 1.35
                    vol = 1200.0
                } else {
                    open = base
                    close = if (up) base + step * 0.85 else base - step * 0.85
                    vol = 500.0 + i * 2.0
                }
                val high = maxOf(open, close) + 0.25
                val low = minOf(open, close) - 0.25
                list.add(
                    com.example.engine.Candle(
                        t = now - (count - i) * tfMs,
                        o = open,
                        h = high,
                        l = low,
                        c = close,
                        v = vol
                    )
                )
            }
            return list
        }

        val bullRec = com.example.ai.LocalCandleAiModel.analyzeMexcCandles(
            symbol = "XAU_USDT",
            candles1m = buildTrendingCandles(60, 2650.0, 0.35, up = true, tfMs = 60_000L),
            candles5m = buildTrendingCandles(40, 2635.0, 0.85, up = true, tfMs = 300_000L),
            candles15m = buildTrendingCandles(35, 2620.0, 1.30, up = true, tfMs = 900_000L),
            candles1h = buildTrendingCandles(30, 2600.0, 2.00, up = true, tfMs = 3_600_000L),
            flow = FlowSnapshot(cvd = 450.0, buyPressureWindow = 0.78, sellPressureWindow = 0.22),
            nowMs = now
        )
        assertEquals(false, bullRec.usesExternalApi)
        assertEquals(com.example.ai.CandleTradeAction.BUY, bullRec.action)
        assertTrue(bullRec.isHighCredibility)
        assertTrue(bullRec.credibilityScore >= 90)
        assertTrue(bullRec.stopLoss < bullRec.entryPrice)
        assertTrue(bullRec.entryPrice < bullRec.takeProfit1 && bullRec.takeProfit1 < bullRec.takeProfit2 && bullRec.takeProfit2 < bullRec.takeProfit3)

        val bearRec = com.example.ai.LocalCandleAiModel.analyzeMexcCandles(
            symbol = "XAU_USDT",
            candles1m = buildTrendingCandles(60, 2720.0, 0.35, up = false, tfMs = 60_000L),
            candles5m = buildTrendingCandles(40, 2735.0, 0.85, up = false, tfMs = 300_000L),
            candles15m = buildTrendingCandles(35, 2750.0, 1.30, up = false, tfMs = 900_000L),
            candles1h = buildTrendingCandles(30, 2770.0, 2.00, up = false, tfMs = 3_600_000L),
            flow = FlowSnapshot(cvd = -420.0, buyPressureWindow = 0.24, sellPressureWindow = 0.76),
            nowMs = now
        )
        assertEquals(false, bearRec.usesExternalApi)
        assertEquals(com.example.ai.CandleTradeAction.SELL, bearRec.action)
        assertTrue(bearRec.isHighCredibility)
        assertTrue(bearRec.credibilityScore >= 90)
        assertTrue(bearRec.stopLoss > bearRec.entryPrice)
        assertTrue(bearRec.entryPrice > bearRec.takeProfit1 && bearRec.takeProfit1 > bearRec.takeProfit2 && bearRec.takeProfit2 > bearRec.takeProfit3)

        // Sideways choppy candles must be filtered to WAIT (<90%)
        val choppy = (0 until 40).map { i ->
            val p = 2680.0 + if (i % 2 == 0) 0.3 else -0.3
            com.example.engine.Candle(now - (40 - i) * 60_000L, p, p + 0.4, p - 0.4, p + (if (i % 2 == 0) -0.2 else 0.2), 300.0)
        }
        val waitRec = com.example.ai.LocalCandleAiModel.analyzeMexcCandles(
            symbol = "XAU_USDT",
            candles1m = choppy,
            flow = FlowSnapshot(buyPressureWindow = 0.50),
            nowMs = now
        )
        assertEquals(com.example.ai.CandleTradeAction.WAIT, waitRec.action)
        assertEquals(false, waitRec.isHighCredibility)
        assertTrue(waitRec.credibilityScore < 90)
    }

    @Test
    fun `priceAlertPollWorker polls local server evaluates price alert and posts push notification`() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val db = com.example.data.local.AppDatabase.getInstance(context)
        db.priceAlertDao().clearAll()
        db.priceAlertDao().insert(
            com.example.data.local.PriceAlertEntity(
                symbol = "XAU_USDT",
                targetPrice = 2720.0,
                condition = "ABOVE",
                note = "اختراق المقاومة",
                enabled = true,
                oneShot = true
            )
        )

        val serverSocket = java.net.ServerSocket(0)
        val port = serverSocket.localPort
        val serverThread = Thread {
            try {
                serverSocket.accept().use { client ->
                    val reader = java.io.BufferedReader(java.io.InputStreamReader(client.getInputStream()))
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                    }
                    val body = """{"symbol":"XAU_USDT","price":2725.50,"regime":"trend","bias15":"LONG"}"""
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    client.getOutputStream().write(headers.toByteArray(Charsets.US_ASCII))
                    client.getOutputStream().write(bytes)
                    client.getOutputStream().flush()
                }
            } catch (_: Exception) {
            }
        }
        serverThread.start()

        try {
            val worker = androidx.work.testing.TestListenableWorkerBuilder<com.example.worker.PriceAlertPollWorker>(context)
                .setInputData(
                    androidx.work.workDataOf(
                        com.example.worker.PriceAlertPollWorker.KEY_LOCAL_SERVER_URL to "http://127.0.0.1:$port/api/status",
                        com.example.worker.PriceAlertPollWorker.KEY_MANUAL_TRIGGER to true
                    )
                )
                .build()

            val result = worker.doWork()
            assertTrue(result is androidx.work.ListenableWorker.Result.Success)
            val success = result as androidx.work.ListenableWorker.Result.Success
            assertEquals("LOCAL_SERVER", success.outputData.getString(com.example.worker.PriceAlertPollWorker.KEY_SOURCE))
            assertEquals(2725.50, success.outputData.getDouble(com.example.worker.PriceAlertPollWorker.KEY_PRICE, 0.0), 0.001)
            assertEquals(1, success.outputData.getInt(com.example.worker.PriceAlertPollWorker.KEY_ALERTS_TRIGGERED, 0))
            // One-shot alert must now be disabled in Room after triggering
            assertEquals(0, db.priceAlertDao().getEnabledAlertsOnce("XAU_USDT").size)

            val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val shadowNm = org.robolectric.Shadows.shadowOf(nm)
            assertTrue(shadowNm.allNotifications.isNotEmpty())
        } finally {
            try { serverSocket.close() } catch (_: Exception) {}
            serverThread.join(1000)
            db.priceAlertDao().clearAll()
        }
    }

    @Test
    fun `telegramClient parses merges and removes multiple subscriber chat ids`() {
        val parsed = com.example.data.remote.TelegramClient.parseChatIds("5248720635, 7939146701; 5248720635 111222333")
        assertEquals(listOf("5248720635", "7939146701", "111222333"), parsed)

        val merged = com.example.data.remote.TelegramClient.mergeChatIds(
            existingRaw = "5248720635,7939146701",
            newIds = listOf("7939146701", "99887766")
        )
        assertEquals("5248720635,7939146701,99887766", merged)

        val remaining = com.example.data.remote.TelegramClient.removeChatId(merged, "7939146701")
        assertEquals("5248720635,99887766", remaining)
    }

    @Test
    fun `telegramClient autoSyncChat discovers multiple start subscribers welcomes them and broadcasts 90 plus signals to all`() = kotlinx.coroutines.runBlocking {
        val postedMessages = java.util.Collections.synchronizedList(mutableListOf<String>())
        val serverSocket = java.net.ServerSocket(0)
        val port = serverSocket.localPort
        val keepRunning = java.util.concurrent.atomic.AtomicBoolean(true)

        val serverThread = Thread {
            while (keepRunning.get()) {
                try {
                    val client = serverSocket.accept()
                    client.use { sock ->
                        val input = java.io.BufferedInputStream(sock.getInputStream())
                        val headerBuf = StringBuilder()
                        var blankLineFound = false
                        while (!blankLineFound) {
                            val b = input.read()
                            if (b == -1) break
                            headerBuf.append(b.toChar())
                            val len = headerBuf.length
                            if (len >= 4 && headerBuf.substring(len - 4) == "\r\n\r\n") {
                                blankLineFound = true
                            }
                        }
                        val headerText = headerBuf.toString()
                        val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                        val contentLength = headerText.lineSequence()
                            .firstOrNull { it.lowercase().startsWith("content-length:") }
                            ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
                        val reqBody = if (contentLength > 0) {
                            val bytes = ByteArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val r = input.read(bytes, read, contentLength - read)
                                if (r == -1) break
                                read += r
                            }
                            String(bytes, 0, read, Charsets.UTF_8)
                        } else ""

                        val respBody = when {
                            firstLine.contains("getMe") ->
                                """{"ok":true,"result":{"id":999,"is_bot":true,"username":"qikyansignalbot"}}"""
                            firstLine.contains("getUpdates") ->
                                """{"ok":true,"result":[
                                    {"update_id":101,"message":{"chat":{"id":5248720635,"first_name":"UserOne"},"text":"/start"}},
                                    {"update_id":102,"message":{"chat":{"id":7939146701,"first_name":"UserTwo"},"text":"/start"}}
                                ]}""".trimIndent()
                            firstLine.contains("sendMessage") -> {
                                postedMessages.add(reqBody)
                                """{"ok":true,"result":{"message_id":${postedMessages.size}}}"""
                            }
                            else -> """{"ok":false,"description":"UNKNOWN_METHOD"}"""
                        }
                        val respBytes = respBody.toByteArray(Charsets.UTF_8)
                        val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${respBytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(headers.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().write(respBytes)
                        sock.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                    if (!keepRunning.get()) break
                }
            }
        }
        serverThread.start()

        try {
            val client = com.example.data.remote.TelegramClient(apiBaseUrl = "http://127.0.0.1:$port")
            val sync = client.autoSyncChat(
                botToken = "test_bot_token",
                existingChatIdRaw = "111222333",
                offsetUpdateId = 0L
            )
            assertTrue(sync.ok)
            assertEquals(listOf("111222333", "5248720635", "7939146701"), sync.chatIds)
            assertEquals(listOf("5248720635", "7939146701"), sync.newlyAddedIds)
            assertEquals(listOf("5248720635", "7939146701"), sync.startRequestIds)
            assertEquals(102L, sync.maxUpdateId)

            for (subId in sync.startRequestIds) {
                val welcomeRes = client.sendBotActivatedWelcome("test_bot_token", subId)
                assertTrue(welcomeRes.ok)
            }
            assertTrue(postedMessages.any { it.contains("5248720635") && it.contains("البوت مفعل لإرسال الإشارات!") })
            assertTrue(postedMessages.any { it.contains("7939146701") && it.contains("البوت مفعل لإرسال الإشارات!") })

            postedMessages.clear()
            val signal = ScalpSignal(
                id = "sig_94_multi",
                symbol = "XAU_USDT",
                strategy = "GOLD_PRIME",
                direction = "LONG",
                side = "BUY",
                entry = 2690.0,
                stopLoss = 2686.0,
                takeProfit1 = 2696.0,
                takeProfit = 2698.0,
                takeProfit3 = 2702.0,
                tp1Source = "fixed-1.5R",
                risk = 4.0,
                riskReward = 2.0,
                score = 94,
                scoreComponents = emptyMap(),
                reasons = listOf("liquidity-sweep"),
                session = "london-ny-overlap",
                ttlMs = 150_000,
                ttlSeconds = 150,
                createdAt = System.currentTimeMillis(),
                expiresAt = System.currentTimeMillis() + 150_000,
                version = "42.0.0",
                cvdStrength = 91
            )
            val sendRes = client.sendSignal(
                signal = signal,
                botToken = "test_bot_token",
                chatId = sync.chatId.orEmpty(),
                enabled = true
            )
            assertTrue(sendRes.ok)
            assertEquals(3, sendRes.sentCount)
            assertEquals(0, sendRes.failedCount)
            assertEquals(3, postedMessages.size)
            assertTrue(postedMessages.any { it.contains("111222333") && it.contains("دخول:") })
            assertTrue(postedMessages.any { it.contains("5248720635") && it.contains("أخذ ربح 3:") })
            assertTrue(postedMessages.any { it.contains("7939146701") && it.contains("وقف خسارة:") })
        } finally {
            keepRunning.set(false)
            try { serverSocket.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun `engine settings workmanager and main viewmodel default to 1 second automatic sync`() {
        assertEquals(1, com.example.engine.EngineSettings().pollIntervalSec)
        assertEquals(1, com.example.data.local.SettingsEntity().pollIntervalSec)
        assertEquals(1_000L, com.example.ui.MainViewModel.AUTO_SYNC_INTERVAL_MS)
        assertEquals(1L, com.example.worker.WorkManagerPriceAlertScheduler.ONE_SECOND_POLL_INTERVAL_SECONDS)
    }

    @Test
    fun `room telegramSubscriberDao manages multiple accounts with welcome and dispatch tracking`() = kotlinx.coroutines.test.runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.AppDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val dao = db.telegramSubscriberDao()
            dao.upsertAll(
                listOf(
                    com.example.data.local.TelegramSubscriberEntity(chatId = "5248720635", chatTitle = "Ali"),
                    com.example.data.local.TelegramSubscriberEntity(chatId = "7939146701", chatTitle = "GoldVIP"),
                    com.example.data.local.TelegramSubscriberEntity(chatId = "111222333", chatTitle = "Channel")
                )
            )
            val all = dao.getEnabledSubscribersOnce()
            assertEquals(3, all.size)
            assertEquals(listOf("5248720635", "7939146701", "111222333"), all.map { it.chatId })

            dao.markWelcomed("5248720635", 1_700_000_001_000L)
            dao.markDispatched(listOf("5248720635", "7939146701"), 1_700_000_005_000L)
            val updated = dao.getAllSubscribersOnce().associateBy { it.chatId }
            assertEquals(1_700_000_001_000L, updated["5248720635"]?.welcomedAt)
            assertEquals(1_700_000_005_000L, updated["7939146701"]?.lastDispatchedAt)

            dao.deleteByChatId("111222333")
            assertEquals(listOf("5248720635", "7939146701"), dao.getEnabledSubscribersOnce().map { it.chatId })
        } finally {
            db.close()
        }
    }

    @Test
    fun `workManager scheduler enqueues 1 second market sync chain`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context)
        com.example.worker.WorkManagerPriceAlertScheduler.scheduleOneSecondLoop(context)
        val infos = androidx.work.WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(com.example.worker.WorkManagerPriceAlertScheduler.UNIQUE_ONE_SECOND_WORK_NAME)
            .get()
        assertEquals(1, infos.size)
        assertTrue(infos.first().state == androidx.work.WorkInfo.State.ENQUEUED || infos.first().state == androidx.work.WorkInfo.State.RUNNING)
    }
}




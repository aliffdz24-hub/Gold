package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.GoldPriceEntity
import com.example.data.local.PriceAlertEntity
import com.example.engine.EngineSettings
import com.example.engine.LiveMarketSnapshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.performTextReplacement
import com.example.ai.DailyVolatilityReport
import com.example.ai.InternalVolatilityAiRepository
import com.example.ai.RoomVolatilityStats
import com.example.data.local.SignalEntity
import com.example.engine.ScalpSignal
import com.example.ui.AppTab
import com.example.ui.screens.PnlCalculatorScreen
import com.example.ui.screens.RadarScreen
import com.example.ui.screens.ServerHistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TargetAlertsScreen
import com.example.ui.screens.VolatilityReportScreen
import com.example.ui.screens.VolatilityReportUiState
import com.example.ui.theme.DayBg
import com.example.ui.theme.GoldScalpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("GoldScalp Pro", appName)
  }

  @Test
  fun `navigation tabs exclude prices and browser while keeping radar server settings`() {
    val tabNames = AppTab.entries.map { it.name }
    assertEquals(listOf("RADAR", "SERVER", "SETTINGS"), tabNames)
    assertFalse(tabNames.contains("PRICES"))
    assertFalse(tabNames.contains("BROWSER"))
  }

  @Test
  fun `radar active signal card displays entry stop loss and three take profits for 90 plus signal`() {
    val now = System.currentTimeMillis()
    val sig = ScalpSignal(
      id = "sig_94",
      symbol = "XAU_USDT",
      strategy = "GOLD_PRIME",
      direction = "LONG",
      side = "BUY",
      entry = 2680.0,
      stopLoss = 2676.0,
      takeProfit1 = 2686.0,
      takeProfit = 2688.0,
      takeProfit3 = 2692.0,
      tp1Source = "fixed-1.5R",
      risk = 4.0,
      riskReward = 2.0,
      score = 94,
      scoreComponents = emptyMap(),
      reasons = listOf("liquidity-sweep"),
      session = "london-ny-overlap",
      ttlMs = 150_000,
      ttlSeconds = 150,
      createdAt = now,
      expiresAt = now + 150_000,
      version = "42.0.0"
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        RadarScreen(
          snapshot = LiveMarketSnapshot(
            symbol = "XAU_USDT",
            price = 2680.0,
            isRunning = true,
            activeSignal = sig
          ),
          recentSignals = emptyList(),
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("دخول").assertIsDisplayed()
    composeTestRule.onNodeWithText("وقف خسارة").assertIsDisplayed()
    composeTestRule.onNodeWithText("أخذ ربح 1").assertIsDisplayed()
    composeTestRule.onNodeWithText("أخذ ربح 2").assertIsDisplayed()
    composeTestRule.onNodeWithText("أخذ ربح 3").assertIsDisplayed()
    composeTestRule.onNodeWithText("2692.00").assertIsDisplayed()
  }

  @Test
  fun `target alerts screen validates and adds price threshold`() {
    var addedPrice: Double? = null
    var addedCond: String? = null
    val existing = listOf(
      PriceAlertEntity(
        id = 7L,
        symbol = "XAU_USDT",
        targetPrice = 2710.50,
        condition = "ABOVE",
        note = "Resistance",
        enabled = true
      )
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        TargetAlertsScreen(
          currentPrice = 2685.00,
          settings = EngineSettings(telegramEnabled = true, telegramBotToken = "t", telegramChatId = "1"),
          alerts = existing,
          onBack = {},
          onAddAlert = { price, cond, _, _ ->
            addedPrice = price
            addedCond = cond
          },
          onToggleAlert = { _, _ -> },
          onDeleteAlert = {},
          onClearAlerts = {},
          onEnableTelegram = {},
          onOpenTelegramSettings = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("condition_below_chip"))
    composeTestRule.onNodeWithTag("condition_below_chip").performClick()

    composeTestRule.onNodeWithTag("target_price_input").performTextInput("2675.25")

    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("add_price_alert_button"))
    composeTestRule.onNodeWithTag("add_price_alert_button").performClick()

    assertEquals(2675.25, addedPrice ?: 0.0, 0.001)
    assertEquals("BELOW", addedCond)

    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("alert_item_7"))
    composeTestRule.onNodeWithTag("alert_item_7").assertIsDisplayed()
  }

  @Test
  fun `server history screen omits price saving and csv export and displays tp1 tp2 tp3`() {
    val signal = SignalEntity(
      id = "s95",
      symbol = "XAU_USDT",
      strategy = "GOLD_PRIME",
      direction = "LONG",
      side = "BUY",
      entry = 2680.0,
      stopLoss = 2675.0,
      takeProfit1 = 2687.5,
      takeProfit2 = 2690.0,
      takeProfit3 = 2695.0,
      tp1Source = "fixed",
      risk = 5.0,
      riskReward = 2.0,
      score = 95,
      reasons = "trend",
      session = "London",
      ttlSeconds = 150,
      createdAt = 1_700_000_000_000L,
      expiresAt = 1_700_000_150_000L,
      analystVerdict = "APPROVE",
      analystConfidence = 92,
      analystNotes = "",
      hardVeto = null,
      telegramStatus = "SENT",
      cvdStrength = 90,
      regime = "trend",
      bias15 = "LONG"
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        ServerHistoryScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2682.0, isRunning = true),
          settings = EngineSettings(),
          signals = listOf(signal),
          logs = emptyList(),
          approvedCount = 1,
          vetoCount = 0,
          candleCount = 120,
          flowCount = 40,
          onStartServer = {},
          onStopServer = {},
          onUpdateSettings = {},
          onOpenLocalDashboard = {},
          onRefreshPriceNow = {},
          onClearLogs = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("server_export_csv_button").assertDoesNotExist()
    composeTestRule.onNodeWithText("سجل الأسعار").assertDoesNotExist()
    composeTestRule.onNodeWithTag("server_history_lazy_list")
      .performScrollToNode(hasTestTag("server_signal_s95"))
    composeTestRule.onNodeWithTag("server_signal_s95").assertIsDisplayed()
    composeTestRule.onNodeWithText("دخول 2680.00 | وقف خسارة 2675.00 | أخذ ربح 1 2687.50 | أخذ ربح 2 2690.00 | أخذ ربح 3 2695.00")
      .assertIsDisplayed()
  }

  @Test
  fun `radar dashboard renders live room price trend line chart`() {
    val samplePrices = listOf(
      GoldPriceEntity(id = 3L, symbol = "XAU_USDT", price = 2692.5, bid = 2692.2, ask = 2692.7, timestamp = 1763550180000L),
      GoldPriceEntity(id = 2L, symbol = "XAU_USDT", price = 2688.0, bid = 2687.8, ask = 2688.2, timestamp = 1763550120000L),
      GoldPriceEntity(id = 1L, symbol = "XAU_USDT", price = 2684.5, bid = 2684.2, ask = 2684.7, timestamp = 1763550060000L)
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        RadarScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2692.5, isRunning = true),
          recentSignals = emptyList(),
          priceHistory = samplePrices,
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("radar_lazy_list")
      .performScrollToNode(hasTestTag("dashboard_price_trend_card"))
    composeTestRule.onNodeWithTag("dashboard_price_trend_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dashboard_price_line_chart").assertIsDisplayed()
    composeTestRule.onNodeWithTag("trend_window_W30").performClick()
    composeTestRule.onNodeWithTag("dashboard_price_line_chart").assertIsDisplayed()
  }

  @Test
  fun `pnl calculator computes net profit and loss on target exit`() {
    composeTestRule.setContent {
      GoldScalpTheme {
        PnlCalculatorScreen(
          currentPrice = 2650.0,
          onBack = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("pnl_calculator_list")
      .performScrollToNode(hasTestTag("pnl_exit_input"))
    composeTestRule.onNodeWithTag("pnl_exit_input").performTextReplacement("2700")
    composeTestRule.onNodeWithTag("pnl_size_input").performTextReplacement("2")

    composeTestRule.onNodeWithTag("pnl_calculator_list")
      .performScrollToNode(hasTestTag("pnl_result_card"))
    composeTestRule.onNodeWithTag("pnl_result_card").assertIsDisplayed()

    composeTestRule.onNodeWithTag("pnl_calculator_list")
      .performScrollToNode(hasTestTag("pnl_short_chip"))
    composeTestRule.onNodeWithTag("pnl_short_chip").performClick()
    composeTestRule.onNodeWithTag("pnl_calculator_list")
      .performScrollToNode(hasTestTag("pnl_result_card"))
    composeTestRule.onNodeWithTag("pnl_result_card").assertIsDisplayed()
  }

  @Test
  fun `volatility report screen uses free internal ai with no firebase notice`() {
    val stats = RoomVolatilityStats(
      symbol = "XAU_USDT",
      sampleCount = 24,
      periodStartMs = 1_700_000_000_000L,
      periodEndMs = 1_700_080_000_000L,
      openPrice = 2650.0,
      closePrice = 2682.0,
      highPrice = 2690.0,
      lowPrice = 2642.0,
      rangeUsd = 48.0,
      rangePercent = 1.81,
      stdDevUsd = 14.2,
      avgTickMoveUsd = 2.1,
      netChangePercent = 1.21
    )
    val repo = InternalVolatilityAiRepository()

    composeTestRule.setContent {
      GoldScalpTheme {
        var state by remember { mutableStateOf<VolatilityReportUiState>(VolatilityReportUiState.Idle) }
        VolatilityReportScreen(
          stats = stats,
          reportState = state,
          isPlaceholderMode = repo.isPlaceholderMode,
          onGenerateReport = {
            state = VolatilityReportUiState.Success(
              com.example.ai.DailyVolatilityReport(
                title = "التقرير اليومي لتقلبات الذهب — الذكاء الداخلي",
                volatilityRating = "تقلب مرتفع",
                summaryBody = "تحليل داخلي مباشر بدون API أو توكن لبيانات XAU_USDT",
                keyLevelsNote = "دعم 2642.00 · مقاومة 2690.00",
                riskGuidance = "إدارة المخاطر",
                isSampleResponse = false
              )
            )
          },
          onBack = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("firebase_required_notice").assertDoesNotExist()
    composeTestRule.onNodeWithTag("volatility_report_list")
      .performScrollToNode(hasTestTag("generate_volatility_report_button"))
    composeTestRule.onNodeWithTag("generate_volatility_report_button").performClick()

    composeTestRule.onNodeWithTag("volatility_report_list")
      .performScrollToNode(hasTestTag("volatility_report_card"))
    composeTestRule.onNodeWithTag("volatility_report_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("volatility_live_badge").assertIsDisplayed()
  }

  @Test
  fun `radar dashboard toggles theme button and omits ai sentiment gauge`() {
    var themeToggled = false

    composeTestRule.setContent {
      GoldScalpTheme(darkTheme = true) {
        RadarScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2692.5, isRunning = true),
          recentSignals = emptyList(),
          priceHistory = emptyList(),
          darkThemeEnabled = true,
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {},
          onToggleTheme = { themeToggled = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("theme_toggle_button").performClick()
    assertTrue(themeToggled)
    composeTestRule.onNodeWithTag("dashboard_sentiment_gauge_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("dashboard_candle_ai_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("trend_prediction_direction_badge").assertDoesNotExist()
    composeTestRule.onNodeWithTag("dashboard_market_news_section").assertDoesNotExist()
    composeTestRule.onNodeWithTag("dashboard_macro_correlation_card").assertDoesNotExist()
  }

  @Test
  fun `target alerts screen saves 5 minute high volatility threshold`() {
    var savedEnabled: Boolean? = null
    var savedPercent: Double? = null

    composeTestRule.setContent {
      GoldScalpTheme {
        TargetAlertsScreen(
          currentPrice = 2685.00,
          settings = EngineSettings(
            telegramEnabled = true,
            telegramBotToken = "token",
            telegramChatId = "123",
            volatilityAlertEnabled = true,
            volatilityThresholdPercent = 0.50
          ),
          alerts = emptyList(),
          onBack = {},
          onAddAlert = { _, _, _, _ -> },
          onToggleAlert = { _, _ -> },
          onDeleteAlert = {},
          onClearAlerts = {},
          onEnableTelegram = {},
          onOpenTelegramSettings = {},
          onSaveVolatilityThreshold = { enabled, pct ->
            savedEnabled = enabled
            savedPercent = pct
          }
        )
      }
    }

    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("alerts_volatility_threshold_input"))
    composeTestRule.onNodeWithTag("alerts_volatility_threshold_input").performTextReplacement("0.85")
    composeTestRule.onNodeWithTag("save_volatility_threshold_button").performClick()

    assertEquals(true, savedEnabled)
    assertEquals(0.85, savedPercent ?: 0.0, 0.001)
  }

  @Test
  fun `settings screen theme switcher toggles dark and light modes`() {
    var observedBg = androidx.compose.ui.graphics.Color.Unspecified

    composeTestRule.setContent {
      var darkMode by remember { mutableStateOf(true) }
      GoldScalpTheme(darkTheme = darkMode) {
        observedBg = MaterialTheme.colorScheme.background
        SettingsScreen(
          settings = EngineSettings(darkThemeEnabled = darkMode),
          telegramFeedback = null,
          onSaveSettings = {},
          onAutoSyncTelegram = {},
          onTestTelegram = {},
          onToggleDarkTheme = { darkMode = it }
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_theme_switch").performClick()
    composeTestRule.waitForIdle()

    assertEquals(DayBg, observedBg)
  }

  @Test
  fun `radar screen exposes only target alerts button in tools card without ai coach or calendar`() {
    composeTestRule.setContent {
      GoldScalpTheme(darkTheme = true) {
        RadarScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2692.5, isRunning = true),
          recentSignals = emptyList(),
          priceHistory = emptyList(),
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("radar_lazy_list")
      .performScrollToNode(hasTestTag("open_target_alerts_button"))
    composeTestRule.onNodeWithTag("open_target_alerts_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("open_ai_coach_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("open_volatility_report_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("open_economic_calendar_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("open_pnl_calculator_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("open_analytics_button").assertDoesNotExist()
  }

  @Test
  fun `settings screen enforces minimum score 90 plus and omits genkit url field`() {
    var savedSettings: EngineSettings? = null

    composeTestRule.setContent {
      GoldScalpTheme {
        SettingsScreen(
          settings = EngineSettings(minScore = 70),
          telegramFeedback = null,
          onSaveSettings = { savedSettings = it },
          onAutoSyncTelegram = {},
          onTestTelegram = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("settings_genkit_url_input").assertDoesNotExist()
    composeTestRule.onNodeWithTag("settings_lazy_list")
      .performScrollToNode(hasTestTag("settings_min_score_label"))
    composeTestRule.onNodeWithTag("settings_min_score_label").assertIsDisplayed()

    composeTestRule.onNodeWithTag("settings_lazy_list")
      .performScrollToNode(hasTestTag("save_settings_button"))
    composeTestRule.onNodeWithTag("save_settings_button").performClick()

    assertTrue((savedSettings?.minScore ?: 0) >= 90)
  }

  @Test
  fun `volatility report screen shows live internal ai badge`() {
    val liveRepo = InternalVolatilityAiRepository()
    assertEquals(false, liveRepo.isPlaceholderMode)

    val liveReport = DailyVolatilityReport(
      title = "التقرير اليومي لتقلبات الذهب — الذكاء الداخلي",
      volatilityRating = "تقلب مرتفع (High)",
      summaryBody = "تحليل كمي داخلي مجاني لبيانات MEXC",
      keyLevelsNote = "دعم 2642 · مقاومة 2690",
      riskGuidance = "تقليل الرافعة المالية",
      isSampleResponse = false,
      sentimentScore = 74,
      sentimentLabel = "تفاؤل صاعد (Bullish)",
      sentimentDrivers = "اختراق مقاومة يومية"
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        VolatilityReportScreen(
          stats = null,
          reportState = VolatilityReportUiState.Success(liveReport),
          isPlaceholderMode = liveRepo.isPlaceholderMode,
          onGenerateReport = {},
          onBack = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("volatility_report_list")
      .performScrollToNode(hasTestTag("volatility_live_badge"))
    composeTestRule.onNodeWithTag("volatility_live_badge").assertIsDisplayed()
  }

  @Test
  fun `radar dashboard renders S R overlay toggle, MTF matrix, and target alerts button`() {
    var openedAlerts = false

    val samplePrices = listOf(
      GoldPriceEntity(id = 4L, symbol = "XAU_USDT", price = 2694.0, timestamp = 1763550240000L),
      GoldPriceEntity(id = 3L, symbol = "XAU_USDT", price = 2689.0, timestamp = 1763550180000L),
      GoldPriceEntity(id = 2L, symbol = "XAU_USDT", price = 2691.0, timestamp = 1763550120000L),
      GoldPriceEntity(id = 1L, symbol = "XAU_USDT", price = 2684.0, timestamp = 1763550060000L)
    )
    val mtf = com.example.engine.MultiTimeframeSnapshot(
      rows = listOf(
        com.example.engine.TimeframeStatus("1m", "BULLISH", 61.5, 2689.0, 2694.0, 0.18, 40),
        com.example.engine.TimeframeStatus("5m", "BULLISH", 58.2, 2686.0, 2694.0, 0.25, 40),
        com.example.engine.TimeframeStatus("15m", "NEUTRAL", 50.1, 2693.0, 2694.0, 0.02, 40),
        com.example.engine.TimeframeStatus("1H", "BULLISH", 63.0, 2680.0, 2694.0, 0.45, 30)
      ),
      confluenceScore = 75,
      bullishCount = 3,
      bearishCount = 0,
      overallBias = "BULLISH"
    )

    composeTestRule.setContent {
      GoldScalpTheme(darkTheme = true) {
        RadarScreen(
          snapshot = LiveMarketSnapshot(
            symbol = "XAU_USDT",
            price = 2694.0,
            volumeProfile = com.example.engine.VolumeProfileResult(
              poc = 2690.5,
              vah = 2693.0,
              valPrice = 2686.0,
              min = 2684.0,
              max = 2694.0,
              step = 0.5,
              totalVolume = 1000.0,
              hvn = emptyList(),
              lvn = emptyList(),
              candleCount = 20
            ),
            isRunning = true
          ),
          recentSignals = emptyList(),
          priceHistory = samplePrices,
          multiTimeframe = mtf,
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {},
          onOpenTargetAlerts = { openedAlerts = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("radar_lazy_list")
      .performScrollToNode(hasTestTag("dashboard_mtf_matrix_card"))
    composeTestRule.onNodeWithTag("dashboard_mtf_matrix_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("mtf_row_1H").performScrollTo().assertIsDisplayed()

    composeTestRule.onNodeWithTag("radar_lazy_list")
      .performScrollToNode(hasTestTag("trend_sr_legend_row"))
    composeTestRule.onNodeWithTag("trend_sr_legend_row").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("trend_sr_toggle_chip").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("trend_sr_legend_row").assertDoesNotExist()

    composeTestRule.onNodeWithTag("radar_lazy_list")
      .performScrollToNode(hasTestTag("radar_tools_card"))
    composeTestRule.onNodeWithTag("open_target_alerts_button").performScrollTo().performClick()
    assertTrue(openedAlerts)
  }

  @Test
  fun `analytics dashboard screen renders strategy and session breakdowns`() {
    val summary = com.example.engine.PerformanceAnalyticsSummary(
      totalSignals = 6,
      approvedCount = 4,
      vetoedCount = 2,
      approvalRatePercent = 67,
      avgScore = 79,
      avgConfidence = 74,
      avgRiskReward = 2.0,
      strategyBreakdown = listOf(
        com.example.engine.StrategyPerformanceItem("GOLD PRIME", 4, 3, 1, 82, 75, 3, 1)
      ),
      sessionBreakdown = listOf(
        com.example.engine.SessionPerformanceItem("NY Overlap", 4, 3, 81, "LONG")
      )
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        com.example.ui.screens.AnalyticsDashboardScreen(
          summary = summary,
          onBack = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("analytics_dashboard_list")
      .performScrollToNode(hasTestTag("analytics_strategy_GOLD PRIME"))
    composeTestRule.onNodeWithTag("analytics_strategy_GOLD PRIME").assertIsDisplayed()
    composeTestRule.onNodeWithTag("analytics_dashboard_list")
      .performScrollToNode(hasTestTag("analytics_session_NY Overlap"))
    composeTestRule.onNodeWithTag("analytics_session_NY Overlap").assertIsDisplayed()
  }

  @Test
  fun `ai coach screen displays messages and dispatches user prompt`() {
    var sentPrompt = ""
    val msgs = listOf(
      com.example.ai.CoachChatMessage(id = "1", isUser = true, text = "هل الوضع مناسب للشراء؟"),
      com.example.ai.CoachChatMessage(id = "2", isUser = false, text = "الزخم إيجابي مع دعم قريب عند 2685.")
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        com.example.ui.screens.AiCoachScreen(
          messages = msgs,
          streamingText = "",
          isStreaming = false,
          currentPrice = 2692.0,
          onSendMessage = { sentPrompt = it },
          onResetChat = {},
          onBack = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("ai_coach_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ai_coach_input").performTextInput("ما وقف الخسارة المقترح؟")
    composeTestRule.onNodeWithTag("ai_coach_send_button").performClick()
    assertEquals("ما وقف الخسارة المقترح؟", sentPrompt)
  }

  @Test
  fun `economic calendar screen filters events and triggers reminder`() {
    var remindedTitle = ""
    val events = listOf(
      com.example.data.remote.EconomicCalendarEvent(
        id = "e1",
        title = "US CPI m/m",
        country = "USD",
        timestampMs = System.currentTimeMillis() + 3_600_000L,
        formattedDateTime = "Fri · 15:30",
        impact = "High",
        forecast = "0.3%",
        previous = "0.2%",
        goldSensitivityNote = "تأثير مباشر على XAU/USDT"
      ),
      com.example.data.remote.EconomicCalendarEvent(
        id = "e2",
        title = "German ZEW",
        country = "EUR",
        timestampMs = System.currentTimeMillis() + 7_200_000L,
        formattedDateTime = "Fri · 17:00",
        impact = "Medium",
        forecast = "12.0",
        previous = "10.5",
        goldSensitivityNote = "متابعة ثانوية"
      )
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        com.example.ui.screens.EconomicCalendarScreen(
          events = events,
          isLoading = false,
          errorMessage = null,
          reminderFeedback = null,
          onRefresh = {},
          onSetReminder = { remindedTitle = it.title },
          onDismissFeedback = {},
          onBack = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("econ_event_card_0").assertIsDisplayed()
    composeTestRule.onNodeWithTag("econ_remind_btn_0").performClick()
    assertEquals("US CPI m/m", remindedTitle)

    composeTestRule.onNodeWithTag("econ_filter_HIGH_IMPACT").performClick()
    composeTestRule.onNodeWithTag("econ_event_card_0").assertIsDisplayed()
  }

  @Test
  fun `hidden background market webview mounts safely inside compose tree`() {
    composeTestRule.setContent {
      GoldScalpTheme {
        com.example.ui.screens.HiddenBackgroundMarketWebView(symbol = "XAU_USDT")
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hidden_background_browser").assertExists()
  }

  @Test
  fun `target alerts screen displays active triggers summary filters and manual telegram volatility dispatch`() {
    var telegramTriggered = false
    val alerts = listOf(
      PriceAlertEntity(id = 1L, symbol = "XAU_USDT", targetPrice = 2715.0, condition = "ABOVE", enabled = true),
      PriceAlertEntity(id = 2L, symbol = "XAU_USDT", targetPrice = 2660.0, condition = "BELOW", enabled = false)
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        TargetAlertsScreen(
          currentPrice = 2690.0,
          settings = EngineSettings(
            telegramEnabled = true,
            telegramBotToken = "bot",
            telegramChatId = "chat",
            volatilityAlertEnabled = true,
            volatilityThresholdPercent = 0.50
          ),
          alerts = alerts,
          onBack = {},
          onAddAlert = { _, _, _, _ -> },
          onToggleAlert = { _, _ -> },
          onDeleteAlert = {},
          onClearAlerts = {},
          onEnableTelegram = {},
          onOpenTelegramSettings = {},
          volatilityTelegramFeedback = "تم إرسال تقرير التقلب الفوري لـ XAU/USDT إلى تيليجرام بنجاح ✓",
          onSendVolatilityTelegramNow = { telegramTriggered = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("active_triggers_summary_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("active_triggers_count_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("volatility_telegram_feedback_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("send_volatility_telegram_now_button").performScrollTo().performClick()
    assertTrue(telegramTriggered)

    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("triggers_filter_ACTIVE"))
    composeTestRule.onNodeWithTag("triggers_filter_ACTIVE").performScrollTo().performClick()

    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("active_volatility_trigger_card"))
    composeTestRule.onNodeWithTag("active_volatility_trigger_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("target_alerts_list")
      .performScrollToNode(hasTestTag("alert_item_1"))
    composeTestRule.onNodeWithTag("alert_item_1").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("alert_item_2").assertDoesNotExist()
  }


  @Test
  fun `radar tools row opens target alerts manager`() {
    var openedAlerts = false

    composeTestRule.setContent {
      GoldScalpTheme {
        RadarScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2692.0, isRunning = true),
          recentSignals = emptyList(),
          activeAlertCount = 3,
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {},
          onOpenTargetAlerts = { openedAlerts = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("radar_lazy_list")
      .performScrollToNode(hasTestTag("open_target_alerts_button"))
    composeTestRule.onNodeWithTag("open_target_alerts_button").performScrollTo().performClick()
    assertTrue(openedAlerts)
  }


  @Test
  fun `server history screen displays workmanager background check trigger and feedback`() {
    var triggered = false

    composeTestRule.setContent {
      GoldScalpTheme {
        ServerHistoryScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2691.0, isRunning = true),
          settings = EngineSettings(),
          signals = emptyList(),
          logs = emptyList(),
          approvedCount = 0,
          vetoCount = 0,
          candleCount = 80,
          flowCount = 20,
          onStartServer = {},
          onStopServer = {},
          onUpdateSettings = {},
          onOpenLocalDashboard = {},
          onRefreshPriceNow = {},
          onClearLogs = {},
          workManagerFeedback = "تمت جدولة فحص الخادم المحلي وإشعارات تيليجرام عبر WorkManager ✓",
          onRunWorkManagerCheckNow = { triggered = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("workmanager_check_now_button").performClick()
    assertTrue(triggered)
    composeTestRule.onNodeWithTag("workmanager_feedback_text").assertIsDisplayed()
  }

  @Test
  fun `settings screen displays multiple telegram subscriber chips and removes individual id cleanly`() {
    var savedSettings: EngineSettings? = null
    val roomSubs = listOf(
      com.example.data.local.TelegramSubscriberEntity(chatId = "5248720635", chatTitle = "Ali"),
      com.example.data.local.TelegramSubscriberEntity(chatId = "7939146701", chatTitle = "VIP")
    )

    composeTestRule.setContent {
      GoldScalpTheme {
        SettingsScreen(
          settings = EngineSettings(
            telegramBotToken = "test_token",
            telegramChatId = "5248720635,7939146701",
            telegramEnabled = true
          ),
          telegramFeedback = null,
          subscribers = roomSubs,
          onSaveSettings = { savedSettings = it },
          onAutoSyncTelegram = {},
          onTestTelegram = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_lazy_list")
      .performScrollToNode(hasTestTag("telegram_subscribers_count_badge"))
    composeTestRule.onNodeWithTag("telegram_subscribers_count_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("telegram_subscriber_chip_5248720635").assertIsDisplayed()
    composeTestRule.onNodeWithTag("telegram_subscriber_chip_7939146701").assertIsDisplayed()

    composeTestRule.onNodeWithTag("telegram_subscriber_chip_5248720635").performClick()
    composeTestRule.waitForIdle()
    assertEquals("7939146701", savedSettings?.telegramChatId)
  }

  @Test
  fun `radar screen hero card displays 1 second auto sync badge`() {
    composeTestRule.setContent {
      GoldScalpTheme {
        RadarScreen(
          snapshot = LiveMarketSnapshot(symbol = "XAU_USDT", price = 2692.0, isRunning = true),
          recentSignals = emptyList(),
          isScanning = false,
          onScanNow = {},
          onTogglePause = {},
          onOpenChart = {}
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("auto_sync_1s_badge").assertIsDisplayed()
  }
}




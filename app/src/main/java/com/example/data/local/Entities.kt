package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean = true,
    val symbol: String = "XAU_USDT",
    val telegramEnabled: Boolean = false,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val minScore: Int = 90,
    val ttlSeconds: Int = 150,
    val riskReward: Double = 2.0,
    val maxSignalsPerHour: Int = 6,
    val soundEnabled: Boolean = true,
    val goldPrime: Boolean = true,
    val sessionORB: Boolean = true,
    val trendPullback: Boolean = true,
    val meanReversion: Boolean = true,
    val asianSweep: Boolean = true,
    val smc: Boolean = true,
    val serverAutoStart: Boolean = true,
    val httpServerEnabled: Boolean = true,
    val httpPort: Int = 8765,
    val pollIntervalSec: Int = 1,
    val volatilityAlertEnabled: Boolean = true,
    val volatilityThresholdPercent: Double = 0.50,
    val darkThemeEnabled: Boolean = true,
    val genkitFlowUrl: String = ""
)

@Entity(tableName = "signals")
data class SignalEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val strategy: String,
    val direction: String,
    val side: String,
    val entry: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val takeProfit2: Double,
    val takeProfit3: Double = 0.0,
    val tp1Source: String,
    val risk: Double,
    val riskReward: Double,
    val score: Int,
    val reasons: String,
    val session: String,
    val ttlSeconds: Int,
    val createdAt: Long,
    val expiresAt: Long,
    val analystVerdict: String, // "APPROVE" or "VETO"
    val analystConfidence: Int,
    val analystNotes: String,
    val hardVeto: String?,
    val telegramStatus: String, // "SENT", "SKIPPED", "FAILED", "VETOED"
    val cvdStrength: Int?,
    val regime: String?,
    val bias15: String?
)

@Entity(tableName = "candles")
data class CandleEntity(
    @PrimaryKey val id: String, // "${symbol}_${tf}_${t}"
    val symbol: String,
    val timeframe: String, // "1m", "5m", "15m"
    val t: Long,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double
)

@Entity(tableName = "flow_minutes")
data class FlowMinuteEntity(
    @PrimaryKey val minuteTs: Long,
    val symbol: String,
    val delta: Double,
    val cvd: Double
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val url: String,
    val category: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "server_logs")
data class ServerLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val level: String, // "INFO", "SIGNAL", "VETO", "WARN", "HTTP"
    val source: String,
    val message: String
)

@Entity(tableName = "gold_price_history")
data class GoldPriceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val symbol: String = "XAU_USDT",
    val price: Double,
    val bid: Double? = null,
    val ask: Double? = null,
    val high24h: Double? = null,
    val low24h: Double? = null,
    val volume24h: Double? = null,
    val changePercent: Double? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "price_alerts")
data class PriceAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val symbol: String = "XAU_USDT",
    val targetPrice: Double,
    val condition: String, // "ABOVE" or "BELOW"
    val note: String = "",
    val enabled: Boolean = true,
    val oneShot: Boolean = true,
    val lastTriggeredAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "telegram_subscribers")
data class TelegramSubscriberEntity(
    @PrimaryKey val chatId: String,
    val chatTitle: String = "",
    val enabled: Boolean = true,
    val welcomedAt: Long? = null,
    val lastDispatchedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

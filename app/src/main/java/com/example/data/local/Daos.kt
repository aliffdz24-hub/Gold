package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<SettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettingsOnce(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: SettingsEntity)
}

@Dao
interface SignalDao {
    @Query("SELECT * FROM signals ORDER BY createdAt DESC LIMIT 150")
    fun observeAllSignals(): Flow<List<SignalEntity>>

    @Query("SELECT * FROM signals WHERE analystVerdict = 'APPROVE' ORDER BY createdAt DESC LIMIT 100")
    suspend fun getRecentApprovedOnce(): List<SignalEntity>

    @Query("SELECT * FROM signals ORDER BY createdAt DESC LIMIT 100")
    suspend fun getRecentAllOnce(): List<SignalEntity>

    @Query("SELECT COUNT(*) FROM signals WHERE analystVerdict = 'APPROVE'")
    fun observeApprovedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM signals WHERE analystVerdict = 'VETO'")
    fun observeVetoCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(signal: SignalEntity)

    @Query("UPDATE signals SET telegramStatus = :status WHERE id = :id")
    suspend fun updateTelegramStatus(id: String, status: String)

    @Query("DELETE FROM signals")
    suspend fun clearAll()
}

@Dao
interface CandleDao {
    @Query("SELECT * FROM candles WHERE symbol = :symbol AND timeframe = :tf ORDER BY t ASC")
    suspend fun getCandles(symbol: String, tf: String): List<CandleEntity>

    @Query("SELECT COUNT(*) FROM candles")
    fun observeCandleCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM candles")
    suspend fun getCandleCountOnce(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(candles: List<CandleEntity>)

    @Query("DELETE FROM candles WHERE symbol = :symbol AND timeframe = :tf AND t < :minTs")
    suspend fun pruneOlderThan(symbol: String, tf: String, minTs: Long)
}

@Dao
interface FlowDao {
    @Query("SELECT * FROM flow_minutes WHERE symbol = :symbol ORDER BY minuteTs ASC")
    suspend fun getMinutes(symbol: String): List<FlowMinuteEntity>

    @Query("SELECT COUNT(*) FROM flow_minutes")
    fun observeFlowCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: FlowMinuteEntity)

    @Query("DELETE FROM flow_minutes WHERE minuteTs < :minTs")
    suspend fun pruneOlderThan(minTs: Long)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY id ASC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("SELECT COUNT(*) FROM bookmarks")
    suspend fun count(): Int
}

@Dao
interface ServerLogDao {
    @Query("SELECT * FROM server_logs ORDER BY timestamp DESC, id DESC LIMIT 120")
    fun observeLogs(): Flow<List<ServerLogEntity>>

    @Insert
    suspend fun insert(log: ServerLogEntity)

    @Query("DELETE FROM server_logs WHERE id NOT IN (SELECT id FROM server_logs ORDER BY timestamp DESC, id DESC LIMIT 250)")
    suspend fun trimOldLogs()

    @Query("DELETE FROM server_logs")
    suspend fun clearAll()
}

@Dao
interface GoldPriceDao {
    @Query("SELECT * FROM gold_price_history WHERE symbol = :symbol ORDER BY timestamp DESC LIMIT 200")
    fun observePriceHistory(symbol: String = "XAU_USDT"): Flow<List<GoldPriceEntity>>

    @Query("SELECT * FROM gold_price_history ORDER BY timestamp DESC LIMIT 200")
    fun observeAllPriceHistory(): Flow<List<GoldPriceEntity>>

    @Query("SELECT * FROM gold_price_history WHERE symbol = :symbol ORDER BY timestamp DESC LIMIT 200")
    suspend fun getPriceHistoryOnce(symbol: String = "XAU_USDT"): List<GoldPriceEntity>

    @Query("SELECT * FROM gold_price_history WHERE symbol = :symbol ORDER BY timestamp ASC")
    suspend fun getAllPriceHistoryForExport(symbol: String = "XAU_USDT"): List<GoldPriceEntity>

    @Query("SELECT COUNT(*) FROM gold_price_history")
    fun observePriceCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrice(entry: GoldPriceEntity)

    @Query("DELETE FROM gold_price_history WHERE id NOT IN (SELECT id FROM gold_price_history ORDER BY timestamp DESC LIMIT 1000)")
    suspend fun pruneOldPrices()

    @Query("DELETE FROM gold_price_history")
    suspend fun clearAll()
}

@Dao
interface PriceAlertDao {
    @Query("SELECT * FROM price_alerts ORDER BY enabled DESC, createdAt DESC")
    fun observeAlerts(): Flow<List<PriceAlertEntity>>

    @Query("SELECT * FROM price_alerts WHERE symbol = :symbol AND enabled = 1")
    suspend fun getEnabledAlertsOnce(symbol: String = "XAU_USDT"): List<PriceAlertEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alert: PriceAlertEntity): Long

    @Query("UPDATE price_alerts SET enabled = :enabled WHERE id = :id")
    suspend fun updateEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE price_alerts SET lastTriggeredAt = :triggeredAt, enabled = :keepEnabled WHERE id = :id")
    suspend fun markTriggered(id: Long, triggeredAt: Long, keepEnabled: Boolean)

    @Query("DELETE FROM price_alerts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM price_alerts")
    suspend fun clearAll()
}

@Dao
interface TelegramSubscriberDao {
    @Query("SELECT * FROM telegram_subscribers ORDER BY createdAt ASC")
    fun observeSubscribers(): Flow<List<TelegramSubscriberEntity>>

    @Query("SELECT * FROM telegram_subscribers WHERE enabled = 1 ORDER BY createdAt ASC")
    suspend fun getEnabledSubscribersOnce(): List<TelegramSubscriberEntity>

    @Query("SELECT * FROM telegram_subscribers ORDER BY createdAt ASC")
    suspend fun getAllSubscribersOnce(): List<TelegramSubscriberEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(subscriber: TelegramSubscriberEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(subscribers: List<TelegramSubscriberEntity>)

    @Query("DELETE FROM telegram_subscribers WHERE chatId = :chatId")
    suspend fun deleteByChatId(chatId: String)

    @Query("DELETE FROM telegram_subscribers WHERE chatId NOT IN (:retainedIds)")
    suspend fun deleteNotIn(retainedIds: List<String>)

    @Query("UPDATE telegram_subscribers SET welcomedAt = :welcomedAt WHERE chatId = :chatId")
    suspend fun markWelcomed(chatId: String, welcomedAt: Long)

    @Query("UPDATE telegram_subscribers SET lastDispatchedAt = :dispatchedAt WHERE chatId IN (:chatIds)")
    suspend fun markDispatched(chatIds: List<String>, dispatchedAt: Long)

    @Query("DELETE FROM telegram_subscribers")
    suspend fun clearAll()
}

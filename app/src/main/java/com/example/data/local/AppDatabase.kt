package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        SettingsEntity::class,
        SignalEntity::class,
        CandleEntity::class,
        FlowMinuteEntity::class,
        BookmarkEntity::class,
        ServerLogEntity::class,
        GoldPriceEntity::class,
        PriceAlertEntity::class,
        TelegramSubscriberEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao
    abstract fun signalDao(): SignalDao
    abstract fun candleDao(): CandleDao
    abstract fun flowDao(): FlowDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun serverLogDao(): ServerLogDao
    abstract fun goldPriceDao(): GoldPriceDao
    abstract fun priceAlertDao(): PriceAlertDao
    abstract fun telegramSubscriberDao(): TelegramSubscriberDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gold_price_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `price` REAL NOT NULL,
                        `bid` REAL,
                        `ask` REAL,
                        `high24h` REAL,
                        `low24h` REAL,
                        `volume24h` REAL,
                        `changePercent` REAL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `price_alerts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `targetPrice` REAL NOT NULL,
                        `condition` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `oneShot` INTEGER NOT NULL,
                        `lastTriggeredAt` INTEGER,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `volatilityAlertEnabled` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `volatilityThresholdPercent` REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `darkThemeEnabled` INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `genkitFlowUrl` TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `signals` ADD COLUMN `takeProfit3` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("UPDATE `app_settings` SET `minScore` = 90 WHERE `minScore` < 90")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `telegram_subscribers` (
                        `chatId` TEXT NOT NULL PRIMARY KEY,
                        `chatTitle` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `welcomedAt` INTEGER,
                        `lastDispatchedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("UPDATE `app_settings` SET `pollIntervalSec` = 1 WHERE `pollIntervalSec` > 1")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "goldscalp_local_server.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            CoroutineScope(Dispatchers.IO).launch {
                                val database = getInstance(context)
                                database.settingsDao().upsert(SettingsEntity())
                                val defaults = listOf(
                                    BookmarkEntity(
                                        title = "MEXC XAU_USDT",
                                        url = "https://www.mexc.com/futures/XAU_USDT",
                                        category = "بورصة"
                                    ),
                                    BookmarkEntity(
                                        title = "TradingView XAUUSD",
                                        url = "https://www.tradingview.com/chart/?symbol=OANDA%3AXAUUSD",
                                        category = "شارت"
                                    ),
                                    BookmarkEntity(
                                        title = "Investing Gold",
                                        url = "https://www.investing.com/commodities/gold",
                                        category = "تحليل"
                                    ),
                                    BookmarkEntity(
                                        title = "خادم الهاتف المحلي",
                                        url = "http://127.0.0.1:8765/",
                                        category = "محلي"
                                    )
                                )
                                defaults.forEach { database.bookmarkDao().insert(it) }
                                database.serverLogDao().insert(
                                    ServerLogEntity(
                                        level = "INFO",
                                        source = "DB",
                                        message = "تم تهيئة قاعدة البيانات المحلية للخادم بنجاح"
                                    )
                                )
                            }
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

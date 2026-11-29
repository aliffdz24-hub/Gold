package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.GoldScalpApp
import com.example.data.local.GoldPriceEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.ServerLogEntity
import com.example.data.local.SignalEntity
import com.example.data.local.TelegramSubscriberEntity
import com.example.engine.EngineSettings
import com.example.engine.LiveMarketSnapshot
import com.example.engine.MultiTimeframeSnapshot
import com.example.service.GoldScalpServerService
import com.example.worker.WorkManagerPriceAlertScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val labelAr: String) {
    RADAR("الرادار"),
    SERVER("الخادم"),
    SETTINGS("الإعدادات")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GoldScalpApp
    private val repo = app.repository

    val snapshot: StateFlow<LiveMarketSnapshot> = repo.snapshot
    val settings: StateFlow<EngineSettings> = repo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        EngineSettings()
    )
    val signals: StateFlow<List<SignalEntity>> = repo.allSignalsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )
    val approvedCount: StateFlow<Int> = repo.approvedCountFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0
    )
    val vetoCount: StateFlow<Int> = repo.vetoCountFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0
    )
    val candleCount: StateFlow<Int> = repo.candleCountFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0
    )
    val flowCount: StateFlow<Int> = repo.flowCountFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0
    )
    val logs: StateFlow<List<ServerLogEntity>> = repo.logsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )
    val priceHistory: StateFlow<List<GoldPriceEntity>> = repo.priceHistoryFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )
    val priceAlerts: StateFlow<List<PriceAlertEntity>> = repo.priceAlertsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )
    val telegramSubscribers: StateFlow<List<TelegramSubscriberEntity>> = repo.telegramSubscribersFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val multiTimeframe: StateFlow<MultiTimeframeSnapshot?> = repo.multiTimeframe

    private val _currentTab = MutableStateFlow(AppTab.RADAR)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _showTargetAlerts = MutableStateFlow(false)
    val showTargetAlerts: StateFlow<Boolean> = _showTargetAlerts.asStateFlow()

    private val _telegramFeedback = MutableStateFlow<String?>(null)
    val telegramFeedback: StateFlow<String?> = _telegramFeedback.asStateFlow()

    private val _isSendingVolatilityTelegram = MutableStateFlow(false)
    val isSendingVolatilityTelegram: StateFlow<Boolean> = _isSendingVolatilityTelegram.asStateFlow()

    private val _volatilityTelegramFeedback = MutableStateFlow<String?>(null)
    val volatilityTelegramFeedback: StateFlow<String?> = _volatilityTelegramFeedback.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _workManagerFeedback = MutableStateFlow<String?>(null)
    val workManagerFeedback: StateFlow<String?> = _workManagerFeedback.asStateFlow()

    init {
        viewModelScope.launch {
            val s = repo.getSettingsOnce()
            if (s.serverAutoStart && !snapshot.value.isRunning) {
                GoldScalpServerService.start(app)
            }
            val sym = s.symbol.ifBlank { "XAU_USDT" }
            repo.startPeriodicPriceUpdates(AUTO_SYNC_INTERVAL_MS)
            withContext(Dispatchers.IO) {
                runCatching { repo.pollOnce(forceScan = false) }
                runCatching { repo.fetchAndUpdateGoldPrice(sym) }
                runCatching { repo.syncTelegramSubscribersIfConfigured() }
            }
            startFullAppAutoSyncLoop()
        }
    }

    private fun startFullAppAutoSyncLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(AUTO_SYNC_INTERVAL_MS)
                try {
                    val s = settings.value
                    val sym = s.symbol.ifBlank { "XAU_USDT" }
                    coroutineScope {
                        launch(Dispatchers.IO) {
                            runCatching {
                                if (!snapshot.value.isRunning && !snapshot.value.isPaused && s.enabled) {
                                    repo.pollOnce(forceScan = false)
                                } else {
                                    repo.fetchAndUpdateGoldPrice(sym)
                                }
                            }
                        }
                        launch(Dispatchers.IO) {
                            runCatching { repo.syncTelegramSubscribersIfConfigured() }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _showTargetAlerts.value = false
        _currentTab.value = tab
    }

    fun openTargetAlerts() {
        _showTargetAlerts.value = true
    }

    fun closeTargetAlerts() {
        _showTargetAlerts.value = false
    }

    fun runBackgroundAlertCheckNow() {
        viewModelScope.launch {
            WorkManagerPriceAlertScheduler.triggerImmediateCheck(app)
            _workManagerFeedback.value = "تمت جدولة فحص الخادم المحلي وإشعارات تيليجرام عبر WorkManager ✓"
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            val current = repo.getSettingsOnce()
            if (current.darkThemeEnabled != enabled) {
                repo.saveSettings(current.copy(darkThemeEnabled = enabled))
            }
        }
    }

    fun toggleDarkTheme() {
        viewModelScope.launch {
            val current = repo.getSettingsOnce()
            repo.saveSettings(current.copy(darkThemeEnabled = !current.darkThemeEnabled))
        }
    }

    fun updateVolatilityAlertSettings(enabled: Boolean, thresholdPercent: Double) {
        viewModelScope.launch {
            val current = repo.getSettingsOnce()
            repo.saveSettings(
                current.copy(
                    volatilityAlertEnabled = enabled,
                    volatilityThresholdPercent = thresholdPercent.coerceIn(0.05, 10.0)
                )
            )
        }
    }

    fun scanNow() {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            try {
                repo.pollOnce(forceScan = true)
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun togglePause() {
        repo.togglePaused()
    }

    fun startServerService() {
        GoldScalpServerService.start(app)
    }

    fun stopServerService() {
        GoldScalpServerService.stop(app)
    }

    fun saveSettings(newSettings: EngineSettings) {
        viewModelScope.launch {
            repo.saveSettings(newSettings)
        }
    }

    fun testTelegram() {
        viewModelScope.launch {
            _telegramFeedback.value = "جاري إرسال رسالة اختبار..."
            val res = repo.testTelegram()
            _telegramFeedback.value = if (res.ok) {
                "تم إرسال الرسالة بنجاح ✓ تحقق من تيليجرام"
            } else {
                "فشل الإرسال: ${res.error ?: "خطأ غير معروف"}"
            }
        }
    }

    fun autoSyncTelegram(token: String) {
        viewModelScope.launch {
            _telegramFeedback.value = "جاري مزامنة جميع الحسابات المشتركة..."
            val res = repo.autoSyncTelegram(token)
            _telegramFeedback.value = when {
                res.ok -> {
                    val count = res.chatIds.size
                    val bot = res.botUsername?.takeIf { it.isNotBlank() }?.let { " · @$it" } ?: ""
                    "تمت مزامنة $count حساب/حسابات ✓ (${res.chatId})$bot"
                }
                res.error == "NO_CHAT_FOUND" -> "لم يتم العثور على محادثات: اضغط /start في البوت من أي حساب وسيُسجَّل تلقائياً."
                res.error == "INVALID_TOKEN" -> "توكن البوت غير صالح — تأكد منه وحاول مجدداً."
                else -> "فشلت المزامنة: ${res.error ?: "خطأ"}"
            }
        }
    }

    fun sendVolatilityTelegramNow() {
        if (_isSendingVolatilityTelegram.value) return
        viewModelScope.launch {
            _isSendingVolatilityTelegram.value = true
            _volatilityTelegramFeedback.value = "جاري تجهيز بيانات XAU/USDT وإرسالها إلى تيليجرام..."
            try {
                val symbol = settings.value.symbol.ifBlank { "XAU_USDT" }
                val res = withContext(Dispatchers.IO) {
                    repo.sendManualVolatilityAlertNow(symbol)
                }
                _volatilityTelegramFeedback.value = when {
                    res.ok -> "تم إرسال تقرير التقلب الفوري لـ XAU/USDT إلى تيليجرام بنجاح ✓"
                    res.error == "TELEGRAM_NOT_CONFIGURED" -> "يرجى إدخال Bot Token و Chat ID أولاً من الإعدادات."
                    res.error == "NO_LIVE_PRICE_DATA" -> "لا توجد قراءات سعر XAU/USDT حية حالياً — شغّل الفحص أولاً."
                    else -> "تعذر الإرسال إلى تيليجرام: ${res.error ?: "خطأ غير معروف"}"
                }
            } finally {
                _isSendingVolatilityTelegram.value = false
            }
        }
    }

    fun clearServerLogs() {
        viewModelScope.launch {
            repo.clearLogs()
        }
    }

    fun refreshGoldPriceNow() {
        viewModelScope.launch {
            val symbol = settings.value.symbol.ifBlank { "XAU_USDT" }
            repo.fetchAndUpdateGoldPrice(symbol)
        }
    }

    fun addPriceAlert(targetPrice: Double, condition: String, note: String, oneShot: Boolean) {
        viewModelScope.launch {
            val symbol = settings.value.symbol.ifBlank { "XAU_USDT" }
            repo.addPriceAlert(symbol, targetPrice, condition, note, oneShot)
        }
    }

    fun togglePriceAlert(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            repo.togglePriceAlert(id, enabled)
        }
    }

    fun deletePriceAlert(id: Long) {
        viewModelScope.launch {
            repo.deletePriceAlert(id)
        }
    }

    fun clearPriceAlerts() {
        viewModelScope.launch {
            repo.clearPriceAlerts()
        }
    }

    fun enableTelegramQuick() {
        viewModelScope.launch {
            val current = repo.getSettingsOnce()
            repo.saveSettings(current.copy(telegramEnabled = true))
        }
    }

    companion object {
        const val AUTO_SYNC_INTERVAL_MS = 1_000L
    }
}

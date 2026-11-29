package com.example.worker

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.GoldScalpApp
import com.example.MainActivity
import com.example.R
import com.example.data.GoldScalpRepository
import com.example.data.local.PriceAlertEntity
import com.example.engine.VolatilitySpikeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class LocalServerStatusSnapshot(
    val symbol: String,
    val price: Double?,
    val regime: String?,
    val bias15: String?
)

object LocalServerStatusFetcher {
    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(url: String): LocalServerStatusSnapshot? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val body = res.body?.string().orEmpty()
                if (body.isBlank()) return@withContext null
                val json = JSONObject(body)
                val sym = json.optString("symbol", "XAU_USDT").ifBlank { "XAU_USDT" }
                val rawPrice = if (json.isNull("price")) Double.NaN else json.optDouble("price", Double.NaN)
                val validPrice = rawPrice.takeIf { it.isFinite() && it > 0.0 }
                LocalServerStatusSnapshot(
                    symbol = sym,
                    price = validPrice,
                    regime = json.optString("regime").takeIf { it.isNotBlank() && it != "null" },
                    bias15 = json.optString("bias15").takeIf { it.isNotBlank() && it != "null" }
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}

class PriceAlertPollWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as? GoldScalpApp)?.repository
            ?: GoldScalpRepository(applicationContext)

        val isOneSecondChain = inputData.getBoolean(KEY_CHAIN_1S, false)
        val isManual = inputData.getBoolean(KEY_MANUAL_TRIGGER, false)
        val customServerUrl = inputData.getString(KEY_LOCAL_SERVER_URL)?.takeIf { it.isNotBlank() }

        try {
            repo.syncTelegramSubscribersIfConfigured()
            val settings = repo.getSettingsOnce()
            val symbol = settings.symbol.ifBlank { "XAU_USDT" }
            val statusUrl = customServerUrl ?: "http://127.0.0.1:${settings.httpPort}/api/status"

            // Keep MEXC candles, technical indicators, MTF & Local Candle AI in sync when foreground service is idle
            if (customServerUrl == null && !repo.snapshot.value.isRunning && !repo.snapshot.value.isPaused && settings.enabled) {
                repo.pollOnce(forceScan = false)
            }

            val localStatus = LocalServerStatusFetcher.fetch(statusUrl)
            val source: String
            val outcome: GoldScalpRepository.WorkerAlertCheckOutcome

            if (localStatus?.price != null && localStatus.price > 0.0) {
                source = "LOCAL_SERVER"
                outcome = repo.evaluatePriceFromLocalServer(
                    symbol = localStatus.symbol.ifBlank { symbol },
                    currentPrice = localStatus.price
                )
            } else {
                source = "MEXC_FALLBACK"
                val fallbackRes = repo.pollPriceAndAlertsFallback(symbol)
                if (fallbackRes.isFailure) {
                    val err = fallbackRes.exceptionOrNull()?.message ?: "تعذر فحص السعر في الخلفية"
                    if (isManual) {
                        repo.addLog("WARN", "WORKMANAGER", "فشل فحص الخلفية ($statusUrl): $err")
                    }
                    return if (runAttemptCount < 2 && !isOneSecondChain) Result.retry() else Result.failure(
                        workDataOf(KEY_ERROR to err, KEY_SOURCE to source)
                    )
                }
                outcome = fallbackRes.getOrThrow()
            }

            // Dispatch local Android push notifications on CHANNEL_SIGNALS for triggered alerts
            for ((alert, currentPrice) in outcome.triggeredAlerts) {
                postPriceAlertPushNotification(applicationContext, alert, currentPrice)
            }
            outcome.volatilitySpike?.let { spike ->
                postVolatilityPushNotification(applicationContext, spike, repo)
            }

            val triggeredCount = outcome.triggeredAlerts.size
            val volTriggered = outcome.volatilitySpike != null
            if (isManual || triggeredCount > 0 || volTriggered) {
                val srcAr = if (source == "LOCAL_SERVER") "الخادم المحلي" else "MEXC المباشر"
                repo.addLog(
                    level = if (triggeredCount > 0 || volTriggered) "SIGNAL" else "INFO",
                    source = "WORKMANAGER",
                    message = "فحص الخلفية ($srcAr): ${outcome.symbol} = ${String.format(Locale.US, "%.2f", outcome.currentPrice)} · تنبيهات محققة: $triggeredCount"
                )
            }

            return Result.success(
                workDataOf(
                    KEY_SOURCE to source,
                    KEY_PRICE to outcome.currentPrice,
                    KEY_ALERTS_TRIGGERED to triggeredCount,
                    KEY_VOLATILITY_TRIGGERED to volTriggered
                )
            )
        } finally {
            if (isOneSecondChain && !isStopped) {
                WorkManagerPriceAlertScheduler.scheduleNextOneSecondTick(applicationContext)
            }
        }
    }

    private fun postPriceAlertPushNotification(
        context: Context,
        alert: PriceAlertEntity,
        currentPrice: Double
    ) {
        if (!canPostNotifications(context)) return
        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                ("wm_alert_${alert.id}").hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val condLabel = if (alert.condition == "ABOVE") "≥" else "≤"
            val title = "🔔 هدف سعر ${alert.symbol} ($condLabel ${String.format(Locale.US, "%.2f", alert.targetPrice)})"
            val notePart = if (alert.note.isNotBlank()) " · ${alert.note}" else ""
            val body = "السعر الحالي: ${String.format(Locale.US, "%.2f", currentPrice)}$notePart · تم الإرسال لتيليجرام"

            val notif = NotificationCompat.Builder(context, GoldScalpApp.CHANNEL_SIGNALS)
                .setSmallIcon(R.drawable.ic_stat_gold)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(("alert_${alert.id}").hashCode(), notif)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun postVolatilityPushNotification(
        context: Context,
        spike: VolatilitySpikeResult,
        repo: GoldScalpRepository
    ) {
        if (!canPostNotifications(context)) return
        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                "wm_volatility_5m".hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val payload = repo.telegramVolatilityService.buildAutomatedVolatilityPayload(
                spike = spike,
                snapshot = repo.snapshot.value
            )
            val notif = NotificationCompat.Builder(context, GoldScalpApp.CHANNEL_SIGNALS)
                .setSmallIcon(R.drawable.ic_stat_gold)
                .setContentTitle(payload.notificationTitle)
                .setContentText(payload.notificationBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(payload.notificationBody))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(4302, notif)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val KEY_LOCAL_SERVER_URL = "local_server_url"
        const val KEY_MANUAL_TRIGGER = "manual_trigger"
        const val KEY_CHAIN_1S = "chain_1s"
        const val KEY_SOURCE = "source"
        const val KEY_PRICE = "price"
        const val KEY_ALERTS_TRIGGERED = "alerts_triggered"
        const val KEY_VOLATILITY_TRIGGERED = "volatility_triggered"
        const val KEY_ERROR = "error"
    }
}

object WorkManagerPriceAlertScheduler {
    const val UNIQUE_PERIODIC_WORK_NAME = "goldscalp_local_server_price_alert_poll"
    const val UNIQUE_ONE_SECOND_WORK_NAME = "goldscalp_1s_market_sync_chain"
    const val UNIQUE_IMMEDIATE_WORK_NAME = "goldscalp_immediate_alert_check"
    const val ONE_SECOND_POLL_INTERVAL_SECONDS = 1L

    fun schedulePeriodicPolling(context: Context) {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<PriceAlertPollWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
            scheduleOneSecondLoop(context)
        } catch (_: Exception) {
        }
    }

    fun scheduleOneSecondLoop(context: Context) {
        enqueueOneSecondWork(
            context = context,
            delaySeconds = ONE_SECOND_POLL_INTERVAL_SECONDS,
            policy = ExistingWorkPolicy.KEEP
        )
    }

    fun scheduleNextOneSecondTick(
        context: Context,
        delaySeconds: Long = ONE_SECOND_POLL_INTERVAL_SECONDS
    ) {
        enqueueOneSecondWork(
            context = context,
            delaySeconds = delaySeconds,
            policy = ExistingWorkPolicy.APPEND_OR_REPLACE
        )
    }

    private fun enqueueOneSecondWork(
        context: Context,
        delaySeconds: Long,
        policy: ExistingWorkPolicy
    ) {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<PriceAlertPollWorker>()
                .setInitialDelay(delaySeconds.coerceAtLeast(1L), TimeUnit.SECONDS)
                .setConstraints(constraints)
                .setInputData(workDataOf(PriceAlertPollWorker.KEY_CHAIN_1S to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_ONE_SECOND_WORK_NAME,
                policy,
                request
            )
        } catch (_: Exception) {
        }
    }

    fun triggerImmediateCheck(context: Context, localServerUrlOverride: String? = null) {
        try {
            val dataBuilder = Data.Builder()
                .putBoolean(PriceAlertPollWorker.KEY_MANUAL_TRIGGER, true)
            if (!localServerUrlOverride.isNullOrBlank()) {
                dataBuilder.putString(PriceAlertPollWorker.KEY_LOCAL_SERVER_URL, localServerUrlOverride)
            }
            val request = OneTimeWorkRequestBuilder<PriceAlertPollWorker>()
                .setInputData(dataBuilder.build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
            scheduleOneSecondLoop(context)
        } catch (_: Exception) {
        }
    }
}

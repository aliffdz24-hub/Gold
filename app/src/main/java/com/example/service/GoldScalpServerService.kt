package com.example.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.GoldScalpApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.PriceAlertEntity
import com.example.engine.ScalpSignal
import com.example.engine.VolatilitySpikeResult
import com.example.server.LocalHttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class GoldScalpServerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var signalCollectorJob: Job? = null
    private var priceAlertCollectorJob: Job? = null
    private var volatilityCollectorJob: Job? = null
    private lateinit var httpServer: LocalHttpServer

    override fun onCreate() {
        super.onCreate()
        val app = application as GoldScalpApp
        httpServer = LocalHttpServer(app.repository)

        val initialNotif = buildServerNotification("GoldScalp Pro — جاري تشغيل الخادم المحلي...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SERVER_NOTIFICATION_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SERVER_NOTIFICATION_ID, initialNotif)
        }

        startLoops(app)
    }

    private fun startLoops(app: GoldScalpApp) {
        val repo = app.repository
        signalCollectorJob?.cancel()
        signalCollectorJob = serviceScope.launch {
            repo.newApprovedSignals.collect { signal ->
                postSignalNotification(signal)
            }
        }

        priceAlertCollectorJob?.cancel()
        priceAlertCollectorJob = serviceScope.launch {
            repo.newPriceAlerts.collect { (alert, currentPrice) ->
                postPriceAlertNotification(alert, currentPrice)
            }
        }

        volatilityCollectorJob?.cancel()
        volatilityCollectorJob = serviceScope.launch {
            repo.newVolatilityAlerts.collect { spike ->
                postVolatilityAlertNotification(spike)
            }
        }

        pollJob?.cancel()
        pollJob = serviceScope.launch {
            while (isActive) {
                val settings = repo.getSettingsOnce()
                if (settings.httpServerEnabled) {
                    if (!httpServer.isRunning || httpServer.currentPort != settings.httpPort) {
                        httpServer.start(settings.httpPort)
                    }
                } else if (httpServer.isRunning) {
                    httpServer.stop()
                }
                repo.setServiceStatus(
                    running = true,
                    httpRunning = httpServer.isRunning,
                    httpUrl = if (httpServer.isRunning) httpServer.getDisplayUrl() else null
                )

                repo.pollOnce(forceScan = false)
                repo.syncTelegramSubscribersIfConfigured()
                val activeAlerts = repo.getActivePriceAlertCount(settings.symbol.ifBlank { "XAU_USDT" })
                updateServerNotification(app, activeAlerts)

                val delayMs = settings.pollIntervalSec.coerceIn(1, 60) * 1000L
                delay(delayMs)
            }
        }
    }

    private fun updateServerNotification(app: GoldScalpApp, activeAlerts: Int = 0) {
        val snap = app.repository.snapshot.value
        val priceStr = snap.price?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
        val regimeStr = snap.regime?.type ?: "—"
        val httpTag = if (httpServer.isRunning) " · HTTP:${httpServer.currentPort}" else ""
        val alertsTag = if (activeAlerts > 0) " · 🔔 $activeAlerts أهداف تيليجرام" else ""
        val text = "${snap.symbol}: $priceStr · $regimeStr$httpTag$alertsTag"
        try {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(SERVER_NOTIFICATION_ID, buildServerNotification(text))
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun buildServerNotification(contentText: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, GoldScalpApp.CHANNEL_SERVER)
            .setSmallIcon(R.drawable.ic_stat_gold)
            .setContentTitle("خادم GoldScalp Pro يعمل محلياً")
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    private fun postSignalNotification(signal: ScalpSignal) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            signal.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val arrow = if (signal.direction == "LONG") "🟢 شراء LONG" else "🔴 بيع SHORT"
        val title = "$arrow · ${signal.strategy.replace('_', ' ')} (${signal.score}%)"
        val body = "دخول ${String.format(Locale.US, "%.2f", signal.entry)} | وقف خسارة ${String.format(Locale.US, "%.2f", signal.stopLoss)} | أخذ ربح 1 ${String.format(Locale.US, "%.2f", signal.takeProfit1)} | أخذ ربح 2 ${String.format(Locale.US, "%.2f", signal.takeProfit)} | أخذ ربح 3 ${String.format(Locale.US, "%.2f", signal.effectiveTp3())}"

        val notif = NotificationCompat.Builder(this, GoldScalpApp.CHANNEL_SIGNALS)
            .setSmallIcon(R.drawable.ic_stat_gold)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(signal.id.hashCode(), notif)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun postPriceAlertNotification(alert: PriceAlertEntity, currentPrice: Double) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            ("alert_${alert.id}").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val condLabel = if (alert.condition == "ABOVE") "≥" else "≤"
        val title = "🔔 هدف سعر ${alert.symbol} ($condLabel ${String.format(Locale.US, "%.2f", alert.targetPrice)})"
        val notePart = if (alert.note.isNotBlank()) " · ${alert.note}" else ""
        val body = "السعر الحالي: ${String.format(Locale.US, "%.2f", currentPrice)}$notePart"

        val notif = NotificationCompat.Builder(this, GoldScalpApp.CHANNEL_SIGNALS)
            .setSmallIcon(R.drawable.ic_stat_gold)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(("alert_${alert.id}").hashCode(), notif)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun postVolatilityAlertNotification(spike: VolatilitySpikeResult) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            "volatility_5m".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val app = application as GoldScalpApp
        val payload = app.repository.telegramVolatilityService.buildAutomatedVolatilityPayload(
            spike = spike,
            snapshot = app.repository.snapshot.value
        )
        val title = payload.notificationTitle
        val body = payload.notificationBody

        val notif = NotificationCompat.Builder(this, GoldScalpApp.CHANNEL_SIGNALS)
            .setSmallIcon(R.drawable.ic_stat_gold)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(4302, notif)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ (Honor MagicOS 9) enforces time limits on dataSync foreground services
        pollJob?.cancel()
        httpServer.stop()
        val app = application as? GoldScalpApp
        app?.repository?.setServiceStatus(running = false, httpRunning = false, httpUrl = null)
        stopSelf(startId)
    }

    override fun onDestroy() {
        pollJob?.cancel()
        signalCollectorJob?.cancel()
        priceAlertCollectorJob?.cancel()
        volatilityCollectorJob?.cancel()
        httpServer.stop()
        val app = application as? GoldScalpApp
        app?.repository?.setServiceStatus(running = false, httpRunning = false, httpUrl = null)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val SERVER_NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.example.ACTION_STOP_SERVER"

        fun start(context: Context) {
            val intent = Intent(context, GoldScalpServerService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Guard against ForegroundServiceStartNotAllowedException on Android 12–15
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, GoldScalpServerService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}

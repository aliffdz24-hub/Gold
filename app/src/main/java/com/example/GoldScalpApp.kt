package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.example.data.GoldScalpRepository
import com.example.worker.WorkManagerPriceAlertScheduler

class GoldScalpApp : Application() {
    lateinit var repository: GoldScalpRepository
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        repository = GoldScalpRepository(this)
        WorkManagerPriceAlertScheduler.schedulePeriodicPolling(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val serverChannel = NotificationChannel(
                CHANNEL_SERVER,
                getString(R.string.channel_server_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_server_desc)
            }
            val signalChannel = NotificationChannel(
                CHANNEL_SIGNALS,
                getString(R.string.channel_signals_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_signals_desc)
            }
            mgr.createNotificationChannel(serverChannel)
            mgr.createNotificationChannel(signalChannel)
        }
    }

    companion object {
        const val CHANNEL_SERVER = "goldscalp_server"
        const val CHANNEL_SIGNALS = "goldscalp_signals"
    }
}

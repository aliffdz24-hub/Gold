package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.ServerLogEntity
import com.example.data.local.SignalEntity
import com.example.engine.EngineSettings
import com.example.engine.LiveMarketSnapshot
import com.example.ui.theme.BullionTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("صفقات الجلسة +90%"),
    APPROVED("المعتمدة"),
    VETOED("المرفوضة"),
    LOGS("سجل الخادم")
}

@Composable
fun ServerHistoryScreen(
    snapshot: LiveMarketSnapshot,
    settings: EngineSettings,
    signals: List<SignalEntity>,
    logs: List<ServerLogEntity>,
    approvedCount: Int,
    vetoCount: Int,
    candleCount: Int,
    flowCount: Int,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onUpdateSettings: (EngineSettings) -> Unit,
    onOpenLocalDashboard: (String) -> Unit,
    onRefreshPriceNow: () -> Unit,
    onClearLogs: () -> Unit,
    workManagerFeedback: String? = null,
    onRunWorkManagerCheckNow: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = BullionTheme.colors
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("server_history_lazy_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Phone Local Server Control Card
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    border = BorderStroke(1.dp, if (snapshot.isRunning) colors.emerald.copy(alpha = 0.6f) else colors.border)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Dns, contentDescription = "خادم الهاتف", tint = colors.gold)
                                Column {
                                    Text("خادم الهاتف المحلي (Local Server)", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = if (snapshot.isRunning) {
                                            "يجلب الشموع من MEXC ويحلل الصفقات (+90%) بدون حفظ أسعار أو صفقات"
                                        } else {
                                            "متوقف حالياً"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (snapshot.isRunning) colors.emerald else colors.textSecondary
                                    )
                                }
                            }

                            Button(
                                onClick = { if (snapshot.isRunning) onStopServer() else onStartServer() },
                                modifier = Modifier.testTag("toggle_server_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (snapshot.isRunning) colors.crimson else colors.gold,
                                    contentColor = if (snapshot.isRunning) MaterialTheme.colorScheme.onError else colors.onGold
                                )
                            ) {
                                Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (snapshot.isRunning) "إيقاف" else "تشغيل")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("خادم HTTP API المحلي", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = snapshot.httpServerUrl ?: "http://127.0.0.1:${settings.httpPort}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.cyan
                                )
                            }
                            Switch(
                                checked = settings.httpServerEnabled,
                                onCheckedChange = { onUpdateSettings(settings.copy(httpServerEnabled = it)) },
                                colors = SwitchDefaults.colors(checkedThumbColor = colors.onGold, checkedTrackColor = colors.gold)
                            )
                        }

                        if (snapshot.httpServerRunning) {
                            OutlinedButton(
                                onClick = { onOpenLocalDashboard("http://127.0.0.1:${settings.httpPort}/") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_local_server_dashboard"),
                                border = BorderStroke(1.dp, colors.cyan.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = colors.cyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("فتح لوحة الخادم المحلي في المتصفح", color = colors.cyan)
                            }
                        }

                        OutlinedButton(
                            onClick = onRunWorkManagerCheckNow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("workmanager_check_now_button"),
                            border = BorderStroke(1.dp, colors.gold.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = colors.gold, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("فحص الخلفية وإشعارات تيليجرام (WorkManager)", color = colors.gold)
                        }

                        if (!workManagerFeedback.isNullOrBlank()) {
                            Text(
                                text = workManagerFeedback,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.emerald,
                                modifier = Modifier.testTag("workmanager_feedback_text")
                            )
                        }
                    }
                }
            }

            // Honor Magic 7 Pro / MagicOS 9 Background & Battery Guide Card
            item {
                HonorMagicOsCard()
            }

            // Live MEXC Session Stats Card (no local price/trade DB storage)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Storage, contentDescription = "حالة الخادم", tint = colors.gold)
                                Text("حالة الخادم والبيانات الحية (MEXC)", style = MaterialTheme.typography.titleSmall, color = colors.gold)
                            }
                            OutlinedButton(
                                onClick = onRefreshPriceNow,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("refresh_gold_price_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, colors.gold.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "تحديث السعر الحي", tint = colors.gold, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تحديث السعر الحي", style = MaterialTheme.typography.bodySmall, color = colors.gold)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DbStatCell(
                                "السعر الحي",
                                snapshot.price?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                Modifier.weight(1f),
                                colors.gold
                            )
                            DbStatCell("صفقات +90%", approvedCount.toString(), Modifier.weight(1f), colors.emerald)
                            DbStatCell("شموع MEXC", candleCount.toString(), Modifier.weight(1f), colors.cyan)
                            DbStatCell("تدفق الأوامر", flowCount.toString(), Modifier.weight(1f), colors.amber)
                        }
                    }
                }
            }

            // Filter Chips + Clear Logs button (no trade/price saving or CSV export)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(HistoryFilter.entries) { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                modifier = Modifier.testTag("server_filter_${f.name}"),
                                label = { Text(f.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.gold,
                                    selectedLabelColor = colors.onGold
                                )
                            )
                        }
                    }
                    if (filter == HistoryFilter.LOGS) {
                        OutlinedButton(
                            onClick = onClearLogs,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clear_logs_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "مسح سجل الخادم", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            when (filter) {
                HistoryFilter.LOGS -> {
                    if (logs.isEmpty()) {
                        item {
                            EmptyBox("لا توجد سجلات خادم حالياً.")
                        }
                    } else {
                        items(logs, key = { it.id }) { log ->
                            LogRow(log)
                        }
                    }
                }

                else -> {
                    val filtered = when (filter) {
                        HistoryFilter.APPROVED -> signals.filter { it.analystVerdict == "APPROVE" }
                        HistoryFilter.VETOED -> signals.filter { it.analystVerdict == "VETO" }
                        else -> signals
                    }
                    if (filtered.isEmpty()) {
                        item {
                            EmptyBox("لا توجد صفقات 90%+ في هذه الجلسة بعد (يتم التصفية بدون حفظ في قاعدة بيانات).")
                        }
                    } else {
                        items(filtered, key = { it.id }) { sig ->
                            DetailedSignalCard(sig)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DbStatCell(label: String, value: String, modifier: Modifier, color: androidx.compose.ui.graphics.Color) {
    val colors = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = colors.surfaceHigh,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = color)
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DetailedSignalCard(sig: SignalEntity) {
    val colors = BullionTheme.colors
    val isVeto = sig.analystVerdict == "VETO"
    val isLong = sig.direction == "LONG"
    val accent = when {
        isVeto -> colors.amber
        isLong -> colors.emerald
        else -> colors.crimson
    }
    val timeStr = remember(sig.createdAt) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(sig.createdAt))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server_signal_${sig.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${if (isVeto) "⛔ VETO" else if (isLong) "🟢 LONG" else "🔴 SHORT"} · ${sig.strategy.replace('_', ' ')}",
                    style = MaterialTheme.typography.titleSmall,
                    color = accent
                )
                Text("Score ${sig.score} · ثقة ${sig.analystConfidence}%", style = MaterialTheme.typography.labelSmall, color = colors.gold)
            }
            val tp3Val = sig.takeProfit3.takeIf { it > 0.0 } ?: sig.takeProfit2
            Text(
                text = "دخول ${String.format(Locale.US, "%.2f", sig.entry)} | وقف خسارة ${String.format(Locale.US, "%.2f", sig.stopLoss)} | أخذ ربح 1 ${String.format(Locale.US, "%.2f", sig.takeProfit1)} | أخذ ربح 2 ${String.format(Locale.US, "%.2f", sig.takeProfit2)} | أخذ ربح 3 ${String.format(Locale.US, "%.2f", tp3Val)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (sig.analystNotes.isNotBlank()) {
                Text(
                    text = sig.analystNotes.replace("\n", " · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(timeStr, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                Text("تيليجرام: ${sig.telegramStatus} · ${sig.session}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun LogRow(log: ServerLogEntity) {
    val colors = BullionTheme.colors
    val timeStr = remember(log.timestamp) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(log.timestamp))
    }
    val color = when (log.level) {
        "SIGNAL" -> colors.emerald
        "VETO", "WARN" -> colors.amber
        "HTTP" -> colors.cyan
        else -> colors.textSecondary
    }
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(timeStr, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Text("[${log.source}]", style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
            Text(log.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun HonorMagicOsCard() {
    val colors = BullionTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun checkIgnoringBattery(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    var isProtected by remember { mutableStateOf(checkIgnoringBattery()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isProtected = checkIgnoringBattery()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, if (isProtected) colors.emerald.copy(alpha = 0.5f) else colors.amber.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        Icons.Default.BatteryChargingFull,
                        contentDescription = "حماية الخلفية لهواتف Honor",
                        tint = if (isProtected) colors.emerald else colors.amber
                    )
                    Text(
                        text = "توافق Honor MagicOS (التشغيل بالخلفية)",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isProtected) colors.emerald else colors.amber
                    )
                }
                Text(
                    text = if (isProtected) "محمي ✓" else "مقيّد",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isProtected) colors.emerald else colors.amber,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "على Honor Magic 7 Pro (Android 17 / MagicOS): افتح إعدادات التطبيق ← البطارية ← تشغيل التطبيق، ثم أوقف (الإدارة تلقائياً) وفعّل التشغيل التلقائي والتشغيل في الخلفية ليبقى الخادم نشطاً.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        try {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        } catch (_: Exception) {
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("honor_app_details_button"),
                    border = BorderStroke(1.dp, colors.gold.copy(alpha = 0.6f))
                ) {
                    Text("إعدادات التطبيق", style = MaterialTheme.typography.bodySmall, color = colors.gold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = {
                        try {
                            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            try {
                                val fallback = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(fallback)
                            } catch (_: Exception) {
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("honor_battery_settings_button"),
                    border = BorderStroke(1.dp, colors.cyan.copy(alpha = 0.6f))
                ) {
                    Text("تحسين البطارية", style = MaterialTheme.typography.bodySmall, color = colors.cyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun EmptyBox(text: String) {
    val colors = BullionTheme.colors
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, colors.border)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
    }
}

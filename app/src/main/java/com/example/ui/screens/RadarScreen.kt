package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.GoldPriceEntity
import com.example.data.local.SignalEntity
import com.example.engine.FlowPoint
import com.example.engine.LiveMarketSnapshot
import com.example.engine.MultiTimeframeSnapshot
import com.example.engine.ScalpSignal
import com.example.ui.components.MultiTimeframeMatrixCard
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun RadarScreen(
    snapshot: LiveMarketSnapshot,
    recentSignals: List<SignalEntity>,
    priceHistory: List<GoldPriceEntity> = emptyList(),
    multiTimeframe: MultiTimeframeSnapshot? = null,
    darkThemeEnabled: Boolean = true,
    activeAlertCount: Int = 0,
    isScanning: Boolean,
    onScanNow: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenChart: (String) -> Unit,
    onOpenTargetAlerts: () -> Unit = {},
    onToggleTheme: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("radar_lazy_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header & Hero Price Card
            item {
                HeroMarketCard(
                    snapshot = snapshot,
                    darkThemeEnabled = darkThemeEnabled,
                    isScanning = isScanning,
                    onScanNow = onScanNow,
                    onTogglePause = onTogglePause,
                    onOpenChart = onOpenChart,
                    onToggleTheme = onToggleTheme
                )
            }

            // Error Banner if any
            if (!snapshot.lastError.isNullOrBlank()) {
                item {
                    Surface(
                        color = palette.crimsonContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = "خطأ", tint = palette.crimson)
                            Text(
                                text = snapshot.lastError,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.crimson
                            )
                        }
                    }
                }
            }

            // Active Strategy Signal Card with TTL countdown
            val active = snapshot.activeSignal?.takeIf { nowMs < it.expiresAt }
            if (active != null) {
                item {
                    ActiveSignalCard(signal = active, nowMs = nowMs)
                }
            }

            // Analyst Veto Banner (last 3 mins)
            val veto = snapshot.lastVeto?.takeIf { nowMs - snapshot.lastVetoAt <= 180_000L }
            if (veto != null) {
                item {
                    Surface(
                        color = palette.amberContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.amber)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Psychology, contentDescription = "رأي المحلل", tint = palette.amber)
                                Text(
                                    text = "المحلّل أوقف إشارة ${veto.first.strategy.replace('_', ' ')} (${veto.first.direction})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.amber
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = veto.second.hardVeto ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }

            // Core Strategy Technical Indicators Grid
            item {
                IndicatorsGrid(snapshot = snapshot)
            }

            // Order Flow + CVD Sparkline
            item {
                OrderFlowCard(snapshot = snapshot)
            }

            // Volume Profile Card (VAH / POC / VAL)
            item {
                VolumeProfileCard(snapshot = snapshot)
            }

            // Multi-Timeframe Confluence Matrix (1m, 5m, 15m, 1H)
            item {
                MultiTimeframeMatrixCard(snapshot = multiTimeframe)
            }

            // Live XAU/USDT Price Trend Line Chart from Session MEXC Points + S/R & POC
            item {
                PriceTrendChartCard(
                    priceHistory = priceHistory,
                    volumeProfile = snapshot.volumeProfile
                )
            }

            // Telegram Target Price & Volatility Alerts Quick Trigger
            item {
                TargetAlertsQuickCard(
                    activeAlertCount = activeAlertCount,
                    onOpenTargetAlerts = onOpenTargetAlerts
                )
            }

            // Recent Approved & Vetoed Strategy Signals (90%+)
            item {
                Text(
                    text = "أحدث صفقات الجلسة (+90%)",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.gold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (recentSignals.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.surface),
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Default.Bolt,
                                contentDescription = null,
                                tint = palette.gold.copy(alpha = 0.7f),
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "لا توجد صفقات 90%+ في هذه الجلسة بعد — الاستراتيجيات تفلتر الصفقات العشوائية.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            } else {
                items(recentSignals.take(6), key = { it.id }) { sig ->
                    CompactSignalRow(sig = sig)
                }
            }
        }
    }
}

@Composable
private fun HeroMarketCard(
    snapshot: LiveMarketSnapshot,
    darkThemeEnabled: Boolean,
    isScanning: Boolean,
    onScanNow: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenChart: (String) -> Unit,
    onToggleTheme: () -> Unit
) {
    val palette = BullionTheme.colors
    val dotColor = when {
        snapshot.isPaused -> palette.amber
        snapshot.lastError != null -> palette.crimson
        snapshot.price != null -> palette.emerald
        else -> palette.textSecondary
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.goldDark.copy(alpha = 0.65f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            palette.surfaceHigh,
                            palette.surface
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(palette.gold, palette.goldDark))),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Au",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.ExtraBold,
                                color = palette.onGold,
                                fontSize = 15.sp
                            )
                        }
                        Column {
                            Text(
                                text = "GoldScalp Pro V42",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${snapshot.symbol} · مزامنة تلقائية كل 1 ثانية",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.emerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("auto_sync_1s_badge")
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("theme_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (darkThemeEnabled) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (darkThemeEnabled) "التبديل إلى الوضع النهاري" else "التبديل إلى الوضع الليلي",
                                tint = palette.gold,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = when {
                                snapshot.isPaused -> "متوقف"
                                snapshot.isRunning -> "متصل"
                                else -> "جاهز"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = dotColor
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = snapshot.price?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                        style = MaterialTheme.typography.displaySmall,
                        color = palette.gold
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        val session = snapshot.session
                        Text(
                            text = "الجلسة: ${session?.name ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        val adj = session?.adjustment
                        Text(
                            text = "تعديل النقاط: ${if (adj != null) (if (adj >= 0) "+$adj" else "$adj") else "—"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if ((adj ?: 0) >= 0) palette.emerald else palette.amber
                        )
                    }
                }

                // Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onScanNow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scan_now_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.gold, contentColor = palette.onGold),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = palette.onGold
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "فحص الآن", modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("فحص الآن", fontWeight = FontWeight.Bold)
                    }

                    FilledTonalButton(
                        onClick = onTogglePause,
                        modifier = Modifier.testTag("pause_resume_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (snapshot.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (snapshot.isPaused) "استئناف" else "إيقاف مؤقت",
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (snapshot.isPaused) "استئناف" else "إيقاف")
                    }

                    OutlinedButton(
                        onClick = { onOpenChart("https://www.mexc.com/futures/XAU_USDT") },
                        modifier = Modifier.testTag("open_mexc_chart_button"),
                        border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.ShowChart, contentDescription = "الشارت", tint = palette.gold, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("شارت", color = palette.gold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveSignalCard(signal: ScalpSignal, nowMs: Long) {
    val palette = BullionTheme.colors
    val isLong = signal.direction == "LONG"
    val accent = if (isLong) palette.emerald else palette.crimson
    val bg = if (isLong) palette.emeraldContainer else palette.crimsonContainer
    val leftMs = max(0L, signal.expiresAt - nowMs)
    val progress = (leftMs.toFloat() / signal.ttlMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.5.dp, accent)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${if (isLong) "🟢 LONG" else "🔴 SHORT"} · ${signal.strategy.replace('_', ' ')}",
                    style = MaterialTheme.typography.titleMedium,
                    color = accent
                )
                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Score ${signal.score}/100",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.gold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PricePill("دخول", signal.entry, Modifier.weight(1f), palette.gold)
                PricePill("وقف خسارة", signal.stopLoss, Modifier.weight(1f), palette.crimson)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PricePill("أخذ ربح 1", signal.takeProfit1, Modifier.weight(1f), palette.emerald)
                PricePill("أخذ ربح 2", signal.takeProfit, Modifier.weight(1f), palette.emerald)
                PricePill("أخذ ربح 3", signal.effectiveTp3(), Modifier.weight(1f), palette.emerald)
            }

            signal.analyst?.let { a ->
                Text(
                    text = "🧠 ثقة المحلّل: ${a.confidence}% — ${a.notes.firstOrNull().orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textPrimary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("صلاحية الدخول: ${(leftMs + 999) / 1000} ثانية", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                Text("R:R 1:${signal.riskReward}", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = palette.gold,
                trackColor = palette.surfaceHigh
            )
        }
    }
}

@Composable
private fun PricePill(label: String, value: Double, modifier: Modifier = Modifier, color: Color) {
    val palette = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = palette.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary, maxLines = 1)
            Text(
                text = String.format(Locale.US, "%.2f", value),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun IndicatorsGrid(snapshot: LiveMarketSnapshot) {
    val palette = BullionTheme.colors
    val regime = snapshot.regime
    val regimeColor = when (regime?.type) {
        "trend" -> palette.emerald
        "range" -> palette.amber
        "volatile", "dead" -> palette.crimson
        else -> palette.textSecondary
    }
    val biasColor = when (snapshot.bias15) {
        "LONG" -> palette.emerald
        "SHORT" -> palette.crimson
        else -> palette.textSecondary
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("RSI 1m", snapshot.rsi1m?.let { String.format(Locale.US, "%.1f", it) } ?: "—", Modifier.weight(1f))
            MetricTile("ATR 1m", snapshot.atr1m?.let { String.format(Locale.US, "%.2f", it) } ?: "—", Modifier.weight(1f))
            MetricTile("EMA200 5m", snapshot.ema200_5m?.let { String.format(Locale.US, "%.2f", it) } ?: "—", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val regText = regime?.let { "${it.type}${it.direction?.let { d -> " · $d" } ?: ""}" } ?: "—"
            MetricTile("النظام (Regime)", regText, Modifier.weight(1f), regimeColor)
            MetricTile("انحياز 15m", snapshot.bias15 ?: "—", Modifier.weight(1f), biasColor)
            val adxText = "${regime?.adx?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} · ${regime?.atrPercentile ?: "—"}%"
            MetricTile("ADX · ATR%", adxText, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = BullionTheme.colors.textPrimary
) {
    val palette = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = palette.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OrderFlowCard(snapshot: LiveMarketSnapshot) {
    val palette = BullionTheme.colors
    val flow = snapshot.flow
    val pressure = flow.buyPressureWindow ?: flow.buyPressure
    val buyPct = pressure?.let { (it * 100.0).toInt().coerceIn(0, 100) } ?: 50

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("تدفق الأوامر (Order Flow)", style = MaterialTheme.typography.titleSmall, color = palette.gold)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile(
                    label = "CVD التراكمي",
                    value = formatVol(flow.cvd),
                    modifier = Modifier.weight(1f),
                    valueColor = if (flow.cvd >= 0) palette.emerald else palette.crimson
                )
                MetricTile(
                    label = "دلتا الدقيقة",
                    value = formatVol(flow.lastDelta),
                    modifier = Modifier.weight(1f),
                    valueColor = if (flow.lastDelta >= 0) palette.emerald else palette.crimson
                )
            }

            // 30-min Buy/Sell Pressure Bar
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.crimson.copy(alpha = 0.6f))
                ) {
                    if (buyPct > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(buyPct / 100f)
                                .height(10.dp)
                                .background(palette.emerald)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = if (pressure != null) "شراء (30m): $buyPct%" else "شراء (30m): —",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.emerald
                    )
                    Text(
                        text = if (pressure != null) "بيع (30m): ${100 - buyPct}%" else "بيع (30m): —",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.crimson
                    )
                }
            }

            // CVD Sparkline Canvas
            CvdSparkline(series = flow.cvdSeries.takeLast(90))
        }
    }
}

@Composable
private fun CvdSparkline(series: List<FlowPoint>) {
    val palette = BullionTheme.colors
    Surface(
        color = palette.bg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            if (series.size < 2) return@Canvas
            var minV = Double.POSITIVE_INFINITY
            var maxV = Double.NEGATIVE_INFINITY
            for (p in series) {
                minV = min(minV, p.cvd)
                maxV = max(maxV, p.cvd)
            }
            if (maxV - minV < 0.0001) {
                maxV += 0.5
                minV -= 0.5
            }
            val zeroY = size.height - ((0.0 - minV) / (maxV - minV)).toFloat() * size.height
            drawLine(
                color = palette.gridLine,
                start = Offset(0f, zeroY.coerceIn(0f, size.height)),
                end = Offset(size.width, zeroY.coerceIn(0f, size.height)),
                strokeWidth = 1.5f
            )

            val path = Path()
            for (i in series.indices) {
                val x = (i.toFloat() / (series.size - 1).toFloat()) * size.width
                val y = size.height - ((series[i].cvd - minV) / (maxV - minV)).toFloat() * size.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val lineColor = if (series.last().cvd >= series.first().cvd) palette.emerald else palette.crimson
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 3.5f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun VolumeProfileCard(snapshot: LiveMarketSnapshot) {
    val palette = BullionTheme.colors
    val vp = snapshot.volumeProfile
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("بروفايل السيولة (Volume Profile)", style = MaterialTheme.typography.titleSmall, color = palette.gold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("VAH", vp?.vah?.let { String.format(Locale.US, "%.2f", it) } ?: "—", Modifier.weight(1f))
                MetricTile("POC", vp?.poc?.let { String.format(Locale.US, "%.2f", it) } ?: "—", Modifier.weight(1f), palette.gold)
                MetricTile("VAL", vp?.valPrice?.let { String.format(Locale.US, "%.2f", it) } ?: "—", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CompactSignalRow(sig: SignalEntity) {
    val palette = BullionTheme.colors
    val isVeto = sig.analystVerdict == "VETO"
    val isLong = sig.direction == "LONG"
    val color = when {
        isVeto -> palette.amber
        isLong -> palette.emerald
        else -> palette.crimson
    }
    val timeStr = remember(sig.createdAt) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(sig.createdAt))
    }

    Surface(
        color = palette.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isVeto) palette.amber.copy(alpha = 0.5f) else palette.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${if (isVeto) "⛔ مرفوضة" else if (isLong) "🟢 LONG" else "🔴 SHORT"} · ${sig.strategy.replace('_', ' ')}",
                    style = MaterialTheme.typography.titleSmall,
                    color = color
                )
                val tp3Val = sig.takeProfit3.takeIf { it > 0.0 } ?: sig.takeProfit2
                Text(
                    text = if (isVeto) (sig.hardVeto ?: "مرفوضة من المحلل") else "دخول ${String.format(Locale.US, "%.2f", sig.entry)} · وقف ${String.format(Locale.US, "%.2f", sig.stopLoss)} · ربح1 ${String.format(Locale.US, "%.2f", sig.takeProfit1)} · ربح2 ${String.format(Locale.US, "%.2f", sig.takeProfit2)} · ربح3 ${String.format(Locale.US, "%.2f", tp3Val)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = String.format(Locale.US, "%.2f", sig.entry),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.gold
                )
                Text(
                    text = "${sig.score}% · $timeStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun TargetAlertsQuickCard(
    activeAlertCount: Int,
    onOpenTargetAlerts: () -> Unit
) {
    val palette = BullionTheme.colors
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("radar_tools_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border)
    ) {
        OutlinedButton(
            onClick = onOpenTargetAlerts,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .minimumInteractiveComponentSize()
                .testTag("open_target_alerts_button"),
            border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.65f)),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = "تنبيهات وعتبات XAU/USDT لتيليجرام",
                tint = palette.gold,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (activeAlertCount > 0) "تنبيهات وعتبات XAU/USDT لتيليجرام ($activeAlertCount نشطة)" else "تنبيهات وعتبات XAU/USDT لتيليجرام",
                color = palette.gold,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatVol(v: Double): String {
    if (!v.isFinite()) return "—"
    val sign = if (v < 0) "-" else ""
    val a = abs(v)
    return sign + if (a >= 1000.0) String.format(Locale.US, "%.1fk", a / 1000.0) else String.format(Locale.US, "%.0f", a)
}

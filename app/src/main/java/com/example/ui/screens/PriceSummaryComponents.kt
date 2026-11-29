package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAlert
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
internal fun LivePriceSummaryCard(
    latest: GoldPriceEntity?,
    tickDiff: Double?,
    sessionHigh: Double?,
    sessionLow: Double?,
    spread: Double?,
    priceCount: Int,
    pollIntervalSec: Int,
    liveUpdatesEnabled: Boolean,
    isRefreshing: Boolean,
    activeAlertCount: Int = 0,
    isExportingCsv: Boolean = false,
    recentPricesChronological: List<Double>,
    onToggleLiveUpdates: (Boolean) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenTargetAlerts: () -> Unit = {},
    onExportCsvClick: () -> Unit = {}
) {
    val colors = BullionTheme.colors
    val infiniteTransition = rememberInfiniteTransition(label = "live_dot")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.gold.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.goldContainer.copy(alpha = 0.35f),
                            colors.surface
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .alpha(if (liveUpdatesEnabled) pulseAlpha else 1f)
                                .background(if (liveUpdatesEnabled) colors.emerald else colors.textSecondary)
                        )
                        Column {
                            Text(
                                text = "جدول أسعار الذهب (Room SQLite)",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.gold
                            )
                            Text(
                                text = if (liveUpdatesEnabled) {
                                    "تحديث مباشر نشط كل $pollIntervalSec ث · $priceCount سجل محفوظ"
                                } else {
                                    "التحديث التلقائي متوقف مؤقتاً · $priceCount سجل محفوظ"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (liveUpdatesEnabled) colors.emerald else colors.textSecondary
                            )
                        }
                    }

                    Switch(
                        checked = liveUpdatesEnabled,
                        onCheckedChange = onToggleLiveUpdates,
                        modifier = Modifier.testTag("price_table_live_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onGold,
                            checkedTrackColor = colors.emerald,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.surfaceHigh
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = latest?.price?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = colors.gold
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val chg = latest?.changePercent
                            if (chg != null) {
                                val up = chg >= 0.0
                                Surface(
                                    color = if (up) colors.emeraldContainer else colors.crimsonContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "${if (up) "+" else ""}${String.format(Locale.US, "%.2f", chg)}%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = if (up) colors.emerald else colors.crimson,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (tickDiff != null && tickDiff != 0.0) {
                                val tickUp = tickDiff > 0.0
                                Text(
                                    text = "${if (tickUp) "▲ +" else "▼ "}${String.format(Locale.US, "%.2f", tickDiff)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = if (tickUp) colors.emerald else colors.crimson
                                )
                            }
                        }
                    }

                    if (recentPricesChronological.size >= 2) {
                        PriceSparkline(
                            prices = recentPricesChronological,
                            modifier = Modifier
                                .width(126.dp)
                                .height(54.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricChipCell(
                        label = "أعلى (الجدول)",
                        value = sessionHigh?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                        color = colors.emerald,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChipCell(
                        label = "أدنى (الجدول)",
                        value = sessionLow?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                        color = colors.crimson,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChipCell(
                        label = "السبريد",
                        value = spread?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                        color = colors.cyan,
                        modifier = Modifier.weight(1f)
                    )
                }

                Button(
                    onClick = onRefreshNow,
                    enabled = !isRefreshing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("price_table_refresh_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.gold,
                        contentColor = colors.onGold
                    )
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = colors.onGold
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("جاري التحديث المباشر وحفظه في Room...")
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث الآن", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("تحديث السعر مباشرة الآن")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenTargetAlerts,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("open_target_alerts_from_table"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.gold.copy(alpha = 0.6f))
                    ) {
                        Icon(Icons.Default.AddAlert, contentDescription = null, tint = colors.gold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        val badge = if (activeAlertCount > 0) " ($activeAlertCount)" else ""
                        Text(
                            text = "أهداف السعر$badge",
                            color = colors.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onExportCsvClick,
                        enabled = !isExportingCsv && (priceCount > 0 || latest != null),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("price_table_export_csv_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (priceCount > 0 || latest != null) colors.cyan.copy(alpha = 0.65f) else colors.border
                        )
                    ) {
                        if (isExportingCsv) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.cyan
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("تجهيز CSV...", color = colors.cyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Icon(
                                Icons.Default.FileDownload,
                                contentDescription = "تصدير CSV",
                                tint = if (priceCount > 0 || latest != null) colors.cyan else colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "تصدير CSV",
                                color = if (priceCount > 0 || latest != null) colors.cyan else colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MetricChipCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val themeColors = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = themeColors.bg.copy(alpha = 0.7f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, themeColors.border)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = color,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                color = themeColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun PriceSparkline(
    prices: List<Double>,
    modifier: Modifier = Modifier
) {
    val isUp = prices.last() >= prices.first()
    val lineColor = if (isUp) BullionTheme.colors.gold else BullionTheme.colors.crimson
    val fillStart = lineColor.copy(alpha = 0.28f)

    Canvas(modifier = modifier) {
        val minP = prices.minOrNull() ?: return@Canvas
        val maxP = prices.maxOrNull() ?: return@Canvas
        val range = (maxP - minP).takeIf { it > 0.0001 } ?: 1.0
        val w = size.width
        val h = size.height
        val pad = 4.dp.toPx()

        val linePath = Path()
        val fillPath = Path()
        prices.forEachIndexed { idx, p ->
            val x = if (prices.size == 1) w / 2f else (idx.toFloat() / (prices.size - 1)) * w
            val y = h - pad - (((p - minP) / range).toFloat() * (h - pad * 2))
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == prices.lastIndex) {
                fillPath.lineTo(x, h)
                fillPath.close()
                drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = Offset(x, y))
            }
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(fillStart, Color.Transparent))
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

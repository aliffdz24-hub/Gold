package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.PerformanceAnalyticsSummary
import com.example.engine.SessionPerformanceItem
import com.example.engine.StrategyPerformanceItem
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun AnalyticsDashboardScreen(
    summary: PerformanceAnalyticsSummary,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("analytics_dashboard_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("analytics_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = palette.gold
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "إحصاءات أداء الاستراتيجيات والجلسات",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.gold
                        )
                        Text(
                            text = "تحليل كمي مباشر لصفقات الجلسة (+90%) (${summary.totalSignals} صفقة)",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            }

            if (summary.totalSignals == 0) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = palette.surface),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("analytics_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Analytics,
                                contentDescription = null,
                                tint = palette.gold.copy(alpha = 0.75f),
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "لا توجد صفقات 90%+ في هذه الجلسة بعد",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.gold
                            )
                            Text(
                                text = "بمجرد التقاط صفقات عالية الدقة (90% فأكثر) عبر محرك GoldScalp، ستظهر هنا نسب الموافقة، متوسط التقييم (Score)، وأداء كل استراتيجية وجلسة تلقائياً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                // Summary KPI Grid
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnalyticsKpiTile(
                                label = "إجمالي الإشارات",
                                value = "${summary.totalSignals}",
                                accent = palette.gold,
                                modifier = Modifier.weight(1f)
                            )
                            AnalyticsKpiTile(
                                label = "معتمدة / مرفوضة",
                                value = "${summary.approvedCount} / ${summary.vetoedCount}",
                                accent = palette.emerald,
                                modifier = Modifier.weight(1f)
                            )
                            AnalyticsKpiTile(
                                label = "نسبة القبول",
                                value = "${summary.approvalRatePercent}%",
                                accent = if (summary.approvalRatePercent >= 50) palette.emerald else palette.amber,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnalyticsKpiTile(
                                label = "متوسط Score",
                                value = "${summary.avgScore}/100",
                                accent = palette.cyan,
                                modifier = Modifier.weight(1f)
                            )
                            AnalyticsKpiTile(
                                label = "ثقة المحلل",
                                value = "${summary.avgConfidence}%",
                                accent = palette.gold,
                                modifier = Modifier.weight(1f)
                            )
                            AnalyticsKpiTile(
                                label = "متوسط R:R",
                                value = "1:${String.format(Locale.US, "%.2f", summary.avgRiskReward)}",
                                accent = palette.emerald,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Strategy Breakdown Section
                item {
                    Text(
                        text = "أداء الاستراتيجيات",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.gold,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(summary.strategyBreakdown, key = { it.strategyName }) { item ->
                    StrategyPerformanceRow(item = item)
                }

                // Session Breakdown Section
                item {
                    Text(
                        text = "أداء جلسات السوق",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.gold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                items(summary.sessionBreakdown, key = { it.sessionName }) { session ->
                    SessionPerformanceRow(item = session)
                }
            }
        }
    }
}

@Composable
private fun AnalyticsKpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = palette.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StrategyPerformanceRow(item: StrategyPerformanceItem) {
    val palette = BullionTheme.colors
    val rateColor = when {
        item.approvalRatePercent >= 65 -> palette.emerald
        item.approvalRatePercent >= 40 -> palette.amber
        else -> palette.crimson
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("analytics_strategy_${item.strategyName}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.strategyName,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, rateColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "قبول ${item.approvalRatePercent}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = rateColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { (item.approvalRatePercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = rateColor,
                trackColor = palette.surfaceHigh
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "الإجمالي: ${item.totalCount} (معتمد ${item.approvedCount} · مرفوض ${item.vetoedCount})",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = palette.textSecondary
                )
                Text(
                    text = "Score ${item.avgScore} · L:${item.longCount}/S:${item.shortCount}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                    color = palette.cyan
                )
            }
        }
    }
}

@Composable
private fun SessionPerformanceRow(item: SessionPerformanceItem) {
    val palette = BullionTheme.colors
    val dirColor = when (item.dominantDirection) {
        "LONG" -> palette.emerald
        "SHORT" -> palette.crimson
        else -> palette.amber
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("analytics_session_${item.sessionName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = palette.gold,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = item.sessionName,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${item.totalCount} إشارة (${item.approvedCount} معتمدة) · متوسط Score ${item.avgScore}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
            Surface(
                color = palette.bg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, dirColor.copy(alpha = 0.55f))
            ) {
                Text(
                    text = item.dominantDirection,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = dirColor,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.DailyVolatilityReport
import com.example.ai.RoomVolatilityStats
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

sealed interface VolatilityReportUiState {
    data object Idle : VolatilityReportUiState
    data object Loading : VolatilityReportUiState
    data class Success(val report: DailyVolatilityReport) : VolatilityReportUiState
    data class Error(val message: String) : VolatilityReportUiState
}

@Composable
fun VolatilityReportScreen(
    stats: RoomVolatilityStats?,
    reportState: VolatilityReportUiState,
    isPlaceholderMode: Boolean,
    onGenerateReport: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = BullionTheme.colors
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 700.dp)
                .testTag("volatility_report_list"),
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
                            .testTag("volatility_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = colors.gold
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "التقرير اليومي لتقلبات الذهب",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "تحليل التقلبات من بيانات XAU/USDT الحية (MEXC)",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Live 24h Volatility Stats Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Analytics, contentDescription = null, tint = colors.gold)
                            Text(
                                text = "إحصاءات التقلب المباشرة (MEXC · آخر 24 ساعة)",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.gold
                            )
                        }

                        if (stats == null) {
                            Text(
                                text = "لا توجد قراءات حية كافية في هذه الجلسة بعد. انتظر بضع ثوانٍ أو حدّث السعر من الجلسة.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VolatilityMetricBox(
                                    label = "المدى اليومي ($)",
                                    value = "$${String.format(Locale.US, "%.2f", stats.rangeUsd)}",
                                    valueColor = colors.gold,
                                    modifier = Modifier.weight(1f)
                                )
                                VolatilityMetricBox(
                                    label = "نسبة التذبذب",
                                    value = "${String.format(Locale.US, "%.2f", stats.rangePercent)}%",
                                    valueColor = colors.cyan,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VolatilityMetricBox(
                                    label = "الانحراف المعياري",
                                    value = "$${String.format(Locale.US, "%.2f", stats.stdDevUsd)}",
                                    modifier = Modifier.weight(1f)
                                )
                                VolatilityMetricBox(
                                    label = "متوسط حركة القراءة",
                                    value = "$${String.format(Locale.US, "%.2f", stats.avgTickMoveUsd)}",
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VolatilityMetricBox(
                                    label = "أعلى / أدنى",
                                    value = "${String.format(Locale.US, "%.1f", stats.highPrice)} / ${String.format(Locale.US, "%.1f", stats.lowPrice)}",
                                    modifier = Modifier.weight(1f)
                                )
                                val netColor = if (stats.netChangePercent >= 0.0) colors.emerald else colors.crimson
                                VolatilityMetricBox(
                                    label = "التغير الصافي (${stats.sampleCount} قراءة)",
                                    value = String.format(Locale.US, "%+.2f%%", stats.netChangePercent),
                                    valueColor = netColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Button(
                            onClick = onGenerateReport,
                            enabled = reportState !is VolatilityReportUiState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("generate_volatility_report_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.gold,
                                contentColor = colors.onGold
                            )
                        ) {
                            if (reportState is VolatilityReportUiState.Loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.onGold
                                )
                            } else {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("توليد تقرير التقلبات اليومي", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Generated AI / Placeholder Report Output Card
            when (reportState) {
                is VolatilityReportUiState.Idle -> Unit
                is VolatilityReportUiState.Loading -> {
                    item {
                        Surface(
                            color = colors.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = colors.gold)
                                Text("جاري تحليل البيانات الحية وإعداد الملخص بالذكاء الداخلي...", color = colors.textSecondary)
                            }
                        }
                    }
                }
                is VolatilityReportUiState.Error -> {
                    item {
                        Surface(
                            color = colors.crimsonContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, colors.crimson)
                        ) {
                            Text(
                                text = reportState.message,
                                color = colors.crimson,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            )
                        }
                    }
                }
                is VolatilityReportUiState.Success -> {
                    val report = reportState.report
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("volatility_report_card"),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                            border = BorderStroke(1.5.dp, colors.gold.copy(alpha = 0.65f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = report.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.gold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        modifier = Modifier.testTag("volatility_live_badge"),
                                        color = colors.emeraldContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, colors.emerald)
                                    ) {
                                        Text(
                                            text = "ذكاء اصطناعي داخلي · مجاني",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.emerald,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Surface(
                                    color = colors.bg,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Text(
                                        text = "تصنيف التقلب: ${report.volatilityRating} · المعنويات: ${report.sentimentScore}/100 (${report.sentimentLabel})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.cyan,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }

                                Text(
                                    text = report.summaryBody,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                HorizontalDivider(color = colors.border)

                                Text(
                                    text = report.keyLevelsNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.gold
                                )

                                Text(
                                    text = report.riskGuidance,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VolatilityMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val colors = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = colors.bg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

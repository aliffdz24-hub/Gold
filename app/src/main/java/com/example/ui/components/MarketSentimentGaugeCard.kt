package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.DailyVolatilityReport
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun MarketSentimentGaugeCard(
    report: DailyVolatilityReport?,
    isPlaceholderMode: Boolean,
    isRefreshing: Boolean,
    onRefreshSentiment: () -> Unit,
    onOpenFullReport: () -> Unit,
    modifier: Modifier = Modifier,
    sentimentError: String? = null
) {
    val palette = BullionTheme.colors
    val targetScore = (report?.sentimentScore ?: 50).coerceIn(0, 100)
    val animatedScore by animateFloatAsState(
        targetValue = targetScore.toFloat(),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "sentiment_gauge_score"
    )

    val scoreColor = when {
        targetScore >= 56 -> palette.emerald
        targetScore <= 44 -> palette.crimson
        else -> palette.amber
    }
    val scoreBg = when {
        targetScore >= 56 -> palette.emeraldContainer
        targetScore <= 44 -> palette.crimsonContainer
        else -> palette.amberContainer
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_sentiment_gauge_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "مقياس معنويات السوق اليومي",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "تحليل الذكاء الاصطناعي الداخلي (مجاني بدون توكن)",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        modifier = Modifier.testTag("sentiment_gauge_live_badge"),
                        color = palette.emeraldContainer,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, palette.emerald.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = "ذكاء داخلي · مجاني",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.emerald,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }

                    IconButton(
                        onClick = onRefreshSentiment,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("sentiment_gauge_refresh_button")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = palette.gold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "تحديث مقياس المعنويات",
                                tint = palette.gold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Semi-Circular Gauge Canvas
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(145.dp)
                        .testTag("sentiment_gauge_canvas")
                ) {
                    val strokeW = 18.dp.toPx()
                    val diameter = min(size.width - strokeW * 2f, (size.height - 20.dp.toPx()) * 2f)
                        .coerceAtLeast(80f)
                    val radius = diameter / 2f
                    val centerX = size.width / 2f
                    val centerY = size.height - 14.dp.toPx()
                    val arcTopLeft = Offset(centerX - radius, centerY - radius)
                    val arcSize = Size(diameter, diameter)

                    // Background track arc
                    drawArc(
                        color = palette.surfaceHigh,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )

                    // Bearish zone (0 - 35 -> 63 deg)
                    drawArc(
                        color = palette.crimson.copy(alpha = 0.85f),
                        startAngle = 180f,
                        sweepAngle = 60f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW * 0.72f, cap = StrokeCap.Butt)
                    )
                    // Neutral zone (35 - 65 -> 54 deg)
                    drawArc(
                        color = palette.amber.copy(alpha = 0.85f),
                        startAngle = 242f,
                        sweepAngle = 56f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW * 0.72f, cap = StrokeCap.Butt)
                    )
                    // Bullish zone (65 - 100 -> 60 deg)
                    drawArc(
                        color = palette.emerald.copy(alpha = 0.85f),
                        startAngle = 300f,
                        sweepAngle = 60f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW * 0.72f, cap = StrokeCap.Butt)
                    )

                    // Needle angle: 0 -> 180 deg (left), 100 -> 360 deg (right)
                    val angleDeg = 180.0 + (animatedScore.coerceIn(0f, 100f) / 100.0) * 180.0
                    val rad = angleDeg * (PI / 180.0)
                    val needleLen = radius - strokeW * 0.55f
                    val tipX = centerX + (needleLen * cos(rad)).toFloat()
                    val tipY = centerY + (needleLen * sin(rad)).toFloat()

                    drawLine(
                        color = palette.textPrimary,
                        start = Offset(centerX, centerY),
                        end = Offset(tipX, tipY),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = scoreColor,
                        radius = 7.dp.toPx(),
                        center = Offset(centerX, centerY)
                    )
                    drawCircle(
                        color = palette.surface,
                        radius = 3.dp.toPx(),
                        center = Offset(centerX, centerY)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 26.dp)
                ) {
                    Text(
                        text = "$targetScore / 100",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                        color = scoreColor,
                        modifier = Modifier.testTag("sentiment_gauge_score")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("هابط (0)", style = MaterialTheme.typography.labelSmall, color = palette.crimson)
                Text("محايد (50)", style = MaterialTheme.typography.labelSmall, color = palette.amber)
                Text("صاعد (100)", style = MaterialTheme.typography.labelSmall, color = palette.emerald)
            }

            Surface(
                color = scoreBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, scoreColor.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = report?.sentimentLabel ?: "محايد · في انتظار تقييم الجلسة الحية",
                        style = MaterialTheme.typography.labelLarge,
                        color = scoreColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("sentiment_gauge_label")
                    )
                    Text(
                        text = report?.sentimentDrivers?.takeIf { it.isNotBlank() }
                            ?: "اضغط تحديث لتوليد تقييم معنويات السوق عبر الذكاء الاصطناعي الداخلي مجاناً بدون توكن.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary
                    )
                }
            }

            if (!sentimentError.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sentiment_gauge_error"),
                    color = palette.crimsonContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = sentimentError,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.crimson,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenFullReport,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("sentiment_gauge_report_button"),
                border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.55f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = palette.gold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "عرض التقرير اليومي الكامل للتقلبات",
                    color = palette.gold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

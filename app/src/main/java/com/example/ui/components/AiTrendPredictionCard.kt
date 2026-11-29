package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.TrendDirection
import com.example.ai.TrendPredictionResult
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun AiTrendPredictionCard(
    prediction: TrendPredictionResult?,
    isLoading: Boolean,
    errorMessage: String?,
    onRefreshPrediction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    val direction = prediction?.direction ?: TrendDirection.NEUTRAL
    val accent = when (direction) {
        TrendDirection.BULLISH -> palette.emerald
        TrendDirection.BEARISH -> palette.crimson
        TrendDirection.NEUTRAL -> palette.amber
    }
    val containerBg = when (direction) {
        TrendDirection.BULLISH -> palette.emeraldContainer
        TrendDirection.BEARISH -> palette.crimsonContainer
        TrendDirection.NEUTRAL -> palette.amberContainer
    }
    val directionIcon = when (direction) {
        TrendDirection.BULLISH -> Icons.AutoMirrored.Filled.TrendingUp
        TrendDirection.BEARISH -> Icons.AutoMirrored.Filled.TrendingDown
        TrendDirection.NEUTRAL -> Icons.AutoMirrored.Filled.TrendingFlat
    }
    val confidence = (prediction?.confidencePercent ?: 0).coerceIn(0, 100)
    val animatedProgress by animateFloatAsState(
        targetValue = confidence / 100f,
        animationSpec = spring(),
        label = "trend_confidence_progress"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_trend_prediction_card"),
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
                        imageVector = Icons.Default.AutoGraph,
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "مؤشر توقع الاتجاه (ذكاء داخلي)",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "تحليل شموع MEXC الحية وإصدار إشارة صعود/هبوط بدون API",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRefreshPrediction,
                    enabled = !isLoading,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("trend_prediction_refresh_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.gold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "تحديث توقع الاتجاه",
                            tint = palette.gold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (prediction != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trend_prediction_indicator_card"),
                    color = containerBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.testTag("trend_prediction_direction_badge")
                            ) {
                                Icon(
                                    imageVector = directionIcon,
                                    contentDescription = prediction.directionLabel,
                                    tint = accent,
                                    modifier = Modifier.size(24.dp)
                                )
                                Column {
                                    Text(
                                        text = prediction.directionLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accent,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "${prediction.horizonLabel} · ${prediction.sampleCountUsed} عينة حية",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }

                            Surface(
                                color = palette.surface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "ثقة $confidence%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = accent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .testTag("trend_prediction_confidence_bar"),
                            color = accent,
                            trackColor = palette.surfaceHigh
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ForecastRangeTile(
                                label = "الدعم المتوقع",
                                value = String.format(Locale.US, "%.2f", prediction.projectedSupport),
                                valueColor = palette.emerald,
                                modifier = Modifier.weight(1f)
                            )
                            ForecastRangeTile(
                                label = "المقاومة المتوقعة",
                                value = String.format(Locale.US, "%.2f", prediction.projectedResistance),
                                valueColor = palette.crimson,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = "المحفز: ${prediction.keyCatalyst}",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.gold,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = prediction.rationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary
                        )
                    }
                }
            } else if (!isLoading && errorMessage.isNullOrBlank()) {
                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text(
                        text = "اضغط تحديث لتشغيل الذكاء الاصطناعي الداخلي المجاني وإصدار مؤشر صاعد/هابط.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trend_prediction_error"),
                    color = palette.crimsonContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.crimson,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ForecastRangeTile(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = palette.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = valueColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

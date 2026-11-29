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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.CandleAiRecommendation
import com.example.ai.CandleTradeAction
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun CandleAiRecommendationCard(
    recommendation: CandleAiRecommendation?,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    val action = recommendation?.action ?: CandleTradeAction.WAIT
    val accent = when (action) {
        CandleTradeAction.BUY -> palette.emerald
        CandleTradeAction.SELL -> palette.crimson
        CandleTradeAction.WAIT -> palette.amber
    }
    val containerBg = when (action) {
        CandleTradeAction.BUY -> palette.emeraldContainer
        CandleTradeAction.SELL -> palette.crimsonContainer
        CandleTradeAction.WAIT -> palette.amberContainer
    }
    val credibility = (recommendation?.credibilityScore ?: 0).coerceIn(0, 100)
    val animatedCredibility by animateFloatAsState(
        targetValue = credibility / 100f,
        animationSpec = spring(),
        label = "candle_ai_credibility"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_candle_ai_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (recommendation?.isHighCredibility == true) accent.copy(alpha = 0.75f) else palette.border
        )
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
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "نموذج الذكاء الاصطناعي المحلي للشموع",
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "نموذج الذكاء المحلي لشموع MEXC",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                modifier = Modifier.testTag("candle_ai_no_api_badge"),
                                color = palette.emeraldContainer,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, palette.emerald.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = palette.emerald,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "محلي · بدون API Key",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.emerald,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (recommendation != null) {
                                Text(
                                    text = "${recommendation.candleCountAnalyzed} شمعة",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_candle_ai_button")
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
                            contentDescription = "تحديث توصية الشموع",
                            tint = palette.gold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (recommendation != null) {
                Surface(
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = recommendation.actionLabelAr,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accent,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.testTag("candle_ai_action_badge")
                                )
                                Text(
                                    text = "${recommendation.detectedPatternAr} · ${recommendation.timeframeAlignmentSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Surface(
                                modifier = Modifier.testTag("candle_ai_credibility_badge"),
                                color = palette.surface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = "مصداقية $credibility%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = accent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { animatedCredibility },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = accent,
                            trackColor = palette.surfaceHigh
                        )

                        if (recommendation.isHighCredibility) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("candle_ai_targets_grid"),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    RecommendationLevelTile(
                                        label = "دخول",
                                        value = recommendation.entryPrice,
                                        color = palette.gold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    RecommendationLevelTile(
                                        label = "وقف خسارة",
                                        value = recommendation.stopLoss,
                                        color = palette.crimson,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    RecommendationLevelTile(
                                        label = "أخذ ربح 1",
                                        value = recommendation.takeProfit1,
                                        color = palette.emerald,
                                        modifier = Modifier.weight(1f)
                                    )
                                    RecommendationLevelTile(
                                        label = "أخذ ربح 2",
                                        value = recommendation.takeProfit2,
                                        color = palette.emerald,
                                        modifier = Modifier.weight(1f)
                                    )
                                    RecommendationLevelTile(
                                        label = "أخذ ربح 3",
                                        value = recommendation.takeProfit3,
                                        color = palette.emerald,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        // Compact factor scores strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FactorMiniPill("الاتجاه", recommendation.factors.trendScore, Modifier.weight(1f))
                            FactorMiniPill("الشموع", recommendation.factors.patternScore, Modifier.weight(1f))
                            FactorMiniPill("الزخم", recommendation.factors.momentumScore, Modifier.weight(1f))
                            FactorMiniPill("السيولة", recommendation.factors.flowVolumeScore, Modifier.weight(1f))
                        }

                        Text(
                            text = recommendation.rationaleAr,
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
                        text = "اضغط تحديث لتحليل شموع MEXC بالنموذج المحلي (بدون API Key) وإصدار توصية عالية المصداقية.",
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
                    color = palette.crimsonContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.crimson,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendationLevelTile(
    label: String,
    value: Double,
    color: Color,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    Surface(
        modifier = modifier,
        color = palette.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = String.format(Locale.US, "%.2f", value),
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = color,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FactorMiniPill(label: String, score: Int, modifier: Modifier = Modifier) {
    val palette = BullionTheme.colors
    val color = when {
        score >= 80 -> palette.emerald
        score >= 55 -> palette.gold
        else -> palette.textSecondary
    }
    Surface(
        modifier = modifier,
        color = palette.surface.copy(alpha = 0.7f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$score%",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = color,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

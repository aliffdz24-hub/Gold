package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.MarketNewsDigest
import com.example.ai.MarketNewsItem
import com.example.ai.NewsGoldImpact
import com.example.ui.theme.BullionTheme

@Composable
fun MarketNewsSection(
    digest: MarketNewsDigest?,
    isLoading: Boolean,
    errorMessage: String?,
    onRefreshNews: () -> Unit,
    onOpenNewsUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_market_news_section"),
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
                        imageVector = Icons.Default.Newspaper,
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "أخبار السوق وسياق الذهب (Market News)",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = digest?.sourcePipeline ?: "جلب وتحليل أخبار الذهب المؤثرة على XAU/USDT",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRefreshNews,
                    enabled = !isLoading,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("market_news_refresh_button")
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
                            contentDescription = "تحديث أخبار السوق",
                            tint = palette.gold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (digest != null) {
                val biasColor = when (digest.overallBias) {
                    NewsGoldImpact.BULLISH -> palette.emerald
                    NewsGoldImpact.BEARISH -> palette.crimson
                    NewsGoldImpact.NEUTRAL -> palette.amber
                }
                val biasBg = when (digest.overallBias) {
                    NewsGoldImpact.BULLISH -> palette.emeraldContainer
                    NewsGoldImpact.BEARISH -> palette.crimsonContainer
                    NewsGoldImpact.NEUTRAL -> palette.amberContainer
                }

                Surface(
                    color = biasBg,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, biasColor.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "السياق العام للأخبار: ${digest.overallBias.labelAr}",
                            style = MaterialTheme.typography.labelLarge,
                            color = biasColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = digest.macroContextSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    digest.items.forEachIndexed { idx, item ->
                        MarketNewsItemRow(
                            item = item,
                            index = idx,
                            onClick = {
                                if (item.url.isNotBlank()) onOpenNewsUrl(item.url)
                            }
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
                        text = "اضغط تحديث لجلب أحدث الأخبار المالية وتحليل أثرها على حركة XAU/USDT.",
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
                        .testTag("market_news_error"),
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
private fun MarketNewsItemRow(
    item: MarketNewsItem,
    index: Int,
    onClick: () -> Unit
) {
    val palette = BullionTheme.colors
    val impactColor = when (item.xauImpact) {
        NewsGoldImpact.BULLISH -> palette.emerald
        NewsGoldImpact.BEARISH -> palette.crimson
        NewsGoldImpact.NEUTRAL -> palette.amber
    }
    val impactBg = when (item.xauImpact) {
        NewsGoldImpact.BULLISH -> palette.emeraldContainer
        NewsGoldImpact.BEARISH -> palette.crimsonContainer
        NewsGoldImpact.NEUTRAL -> palette.amberContainer
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("market_news_item_$index")
            .clickable(enabled = item.url.isNotBlank(), onClick = onClick),
        color = palette.bg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = impactBg,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, impactColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "${item.xauImpact.labelAr} · ${item.impactStrength}",
                        style = MaterialTheme.typography.labelSmall,
                        color = impactColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${item.source} · ${item.publishedAt}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.url.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "فتح الخبر",
                            tint = palette.cyan,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary,
                fontWeight = FontWeight.SemiBold
            )

            if (item.priceContextNote.isNotBlank()) {
                Text(
                    text = item.priceContextNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

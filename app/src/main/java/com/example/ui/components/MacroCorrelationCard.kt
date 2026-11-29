package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.MacroCorrelationSnapshot
import com.example.data.remote.MacroInstrumentQuote
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun MacroCorrelationCard(
    macroSnapshot: MacroCorrelationSnapshot?,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_macro_correlation_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AttachMoney,
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "سياق الدولار وعوائد السندات (DXY & US 10Y)",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "ارتباط الذهب الكلي المباشر",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("macro_correlation_refresh_button")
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
                            contentDescription = "تحديث بيانات الدولار والعوائد",
                            tint = palette.gold
                        )
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    color = palette.crimsonContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("macro_correlation_error")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = palette.crimson, modifier = Modifier.size(16.dp))
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.crimson
                            )
                        }
                        OutlinedButton(
                            onClick = onRefresh,
                            border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.6f))
                        ) {
                            Text("إعادة المحاولة", color = palette.crimson)
                        }
                    }
                }
            }

            if (macroSnapshot == null && isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.gold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "جاري جلب مؤشر DXY وعوائد السندات الأمريكية 10Y...",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            } else if (macroSnapshot != null) {
                val (badgeColor, badgeBg) = when (macroSnapshot.goldMacroAlignment) {
                    "BULLISH" -> palette.emerald to palette.emeraldContainer
                    "BEARISH" -> palette.crimson to palette.crimsonContainer
                    else -> palette.amber to palette.amberContainer
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = macroSnapshot.alignmentLabelAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    macroSnapshot.dxyGoldPearson?.let { r ->
                        Surface(
                            color = palette.bg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, palette.border)
                        ) {
                            Text(
                                text = "Pearson r = ${String.format(Locale.US, "%+.2f", r)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = palette.cyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MacroQuoteTile(
                        title = "مؤشر الدولار DXY",
                        quote = macroSnapshot.dxy,
                        decimals = 2,
                        suffix = "",
                        modifier = Modifier.weight(1f)
                    )
                    MacroQuoteTile(
                        title = "عائد السندات 10Y",
                        quote = macroSnapshot.treasury10y,
                        decimals = 3,
                        suffix = "%",
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text(
                        text = macroSnapshot.contextSummaryAr,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MacroQuoteTile(
    title: String,
    quote: MacroInstrumentQuote?,
    decimals: Int,
    suffix: String,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    val up = (quote?.changePercent ?: 0.0) >= 0.0
    val deltaColor = if (up) palette.crimson else palette.emerald // rising DXY/yields pressures Gold

    Surface(
        modifier = modifier,
        color = palette.bg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = quote?.let { "${String.format(Locale.US, "%.${decimals}f", it.price)}$suffix" } ?: "—",
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = quote?.let {
                    val sign = if (it.changePercent >= 0) "+" else ""
                    "$sign${String.format(Locale.US, "%.2f", it.changePercent)}% يومياً"
                } ?: "غير متاح",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                color = if (quote != null) deltaColor else palette.textSecondary
            )
        }
    }
}

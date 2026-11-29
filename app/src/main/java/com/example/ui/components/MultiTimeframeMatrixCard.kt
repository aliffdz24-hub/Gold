package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.MultiTimeframeSnapshot
import com.example.engine.TimeframeStatus
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun MultiTimeframeMatrixCard(
    snapshot: MultiTimeframeSnapshot?,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    val biasColor = when (snapshot?.overallBias) {
        "BULLISH" -> palette.emerald
        "BEARISH" -> palette.crimson
        else -> palette.amber
    }
    val biasLabel = when (snapshot?.overallBias) {
        "BULLISH" -> "توافق صاعد"
        "BEARISH" -> "توافق هابط"
        else -> "توافق محايد"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_mtf_matrix_card"),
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
                        imageVector = Icons.Default.GridView,
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "مصفوفة الأطر الزمنية (MTF Confluence)",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "توافق 1m · 5m · 15m · 1H عبر EMA21 و RSI(14)",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (snapshot != null) {
                    Surface(
                        color = when (snapshot.overallBias) {
                            "BULLISH" -> palette.emeraldContainer
                            "BEARISH" -> palette.crimsonContainer
                            else -> palette.amberContainer
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "$biasLabel ${snapshot.confluenceScore}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = biasColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (snapshot == null || snapshot.rows.isEmpty()) {
                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text(
                        text = "اضغط «فحص الآن» أو شغّل المراقبة لتحميل شموع 1m / 5m / 15m / 1H وحساب نسبة التوافق.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            } else {
                LinearProgressIndicator(
                    progress = { (snapshot.confluenceScore / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .testTag("mtf_confluence_bar"),
                    color = biasColor,
                    trackColor = palette.surfaceHigh
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    snapshot.rows.forEach { row ->
                        TimeframeMatrixRow(row = row)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeframeMatrixRow(row: TimeframeStatus) {
    val palette = BullionTheme.colors
    val (dirLabel, dirColor, dirContainer, dirIcon) = when (row.direction) {
        "BULLISH" -> Quadruple("صاعد", palette.emerald, palette.emeraldContainer, Icons.AutoMirrored.Filled.TrendingUp)
        "BEARISH" -> Quadruple("هابط", palette.crimson, palette.crimsonContainer, Icons.AutoMirrored.Filled.TrendingDown)
        else -> Quadruple("محايد", palette.amber, palette.amberContainer, Icons.AutoMirrored.Filled.TrendingFlat)
    }

    val rsiText = row.rsi?.let { "RSI ${String.format(Locale.US, "%.1f", it)}" } ?: "RSI —"
    val emaRelation = if (row.closePrice != null && row.emaFast != null) {
        if (row.closePrice >= row.emaFast) "فوق EMA21" else "تحت EMA21"
    } else {
        "${row.candleCount} شمعة"
    }
    val chgText = row.changePercent?.let {
        "${if (it >= 0) "+" else ""}${String.format(Locale.US, "%.2f", it)}%"
    } ?: "—"

    Surface(
        color = palette.bg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mtf_row_${row.timeframeLabel}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                color = palette.surfaceHigh,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = row.timeframeLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = palette.gold,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = "$rsiText · $emaRelation",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "التغير: $chgText",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 10.sp),
                    color = palette.textSecondary
                )
            }

            Surface(
                color = dirContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = dirIcon,
                        contentDescription = dirLabel,
                        tint = dirColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = dirLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = dirColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

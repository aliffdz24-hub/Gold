package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.GoldPriceEntity
import com.example.engine.VolumeProfileResult
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class PriceTrendWindow(val label: String, val maxPoints: Int) {
    W30("30", 30),
    W60("60", 60),
    W120("120", 120),
    ALL("الكل", 200)
}

data class PriceTrendSummary(
    val chronologicalPoints: List<GoldPriceEntity>,
    val minPrice: Double,
    val maxPrice: Double,
    val avgPrice: Double,
    val deltaPrice: Double,
    val deltaPercent: Double
)

data class SupportResistanceLevels(
    val supportLevel: Double,
    val resistanceLevel: Double,
    val midPivot: Double,
    val poc: Double?
)

object SupportResistanceCalculator {
    fun compute(
        chronologicalPoints: List<GoldPriceEntity>,
        poc: Double? = null
    ): SupportResistanceLevels? {
        if (chronologicalPoints.size < 2) return null
        val prices = chronologicalPoints.map { it.price }
        val minP = prices.min()
        val maxP = prices.max()
        val k = if (prices.size >= 10) 2 else 1

        val swingHighs = mutableListOf<Double>()
        val swingLows = mutableListOf<Double>()
        for (i in k until (prices.size - k)) {
            val cur = prices[i]
            var isHigh = true
            var isLow = true
            for (d in 1..k) {
                if (cur < prices[i - d] || cur < prices[i + d]) isHigh = false
                if (cur > prices[i - d] || cur > prices[i + d]) isLow = false
            }
            if (isHigh) swingHighs.add(cur)
            if (isLow) swingLows.add(cur)
        }

        val sorted = prices.sorted()
        val resFallback = sorted[(sorted.size * 0.88).toInt().coerceIn(0, sorted.lastIndex)]
        val supFallback = sorted[(sorted.size * 0.12).toInt().coerceIn(0, sorted.lastIndex)]

        val rawResistance = if (swingHighs.isNotEmpty()) {
            val topSwings = swingHighs.sortedDescending().take(2)
            topSwings.sum() / topSwings.size.toDouble()
        } else {
            resFallback
        }.coerceIn(minP, maxP)

        val rawSupport = if (swingLows.isNotEmpty()) {
            val botSwings = swingLows.sorted().take(2)
            botSwings.sum() / botSwings.size.toDouble()
        } else {
            supFallback
        }.coerceIn(minP, maxP)

        val support = minOf(rawSupport, rawResistance)
        val resistance = maxOf(rawSupport, rawResistance)
        val validPoc = poc?.takeIf { it.isFinite() && it > 0.0 }

        return SupportResistanceLevels(
            supportLevel = support,
            resistanceLevel = resistance,
            midPivot = (support + resistance) / 2.0,
            poc = validPoc
        )
    }
}

object PriceTrendCalculator {
    fun compute(historyDesc: List<GoldPriceEntity>, maxPoints: Int): PriceTrendSummary? {
        if (historyDesc.isEmpty()) return null
        val chronological = historyDesc
            .take(maxPoints.coerceAtLeast(2))
            .sortedBy { it.timestamp }
        val minP = chronological.minOf { it.price }
        val maxP = chronological.maxOf { it.price }
        val avgP = chronological.sumOf { it.price } / chronological.size
        val firstP = chronological.first().price
        val lastP = chronological.last().price
        val delta = lastP - firstP
        val pct = if (firstP > 0.0) (delta / firstP) * 100.0 else 0.0
        return PriceTrendSummary(
            chronologicalPoints = chronological,
            minPrice = minP,
            maxPrice = maxP,
            avgPrice = avgP,
            deltaPrice = delta,
            deltaPercent = pct
        )
    }
}

@Composable
fun PriceTrendChartCard(
    priceHistory: List<GoldPriceEntity>,
    modifier: Modifier = Modifier,
    volumeProfile: VolumeProfileResult? = null
) {
    val palette = BullionTheme.colors
    var selectedWindow by remember { mutableStateOf(PriceTrendWindow.W60) }
    var showSupportResistance by remember { mutableStateOf(true) }
    val summary = remember(priceHistory, selectedWindow) {
        PriceTrendCalculator.compute(priceHistory, selectedWindow.maxPoints)
    }
    val srLevels = remember(summary, volumeProfile?.poc) {
        summary?.let { SupportResistanceCalculator.compute(it.chronologicalPoints, volumeProfile?.poc) }
    }
    var scrubbedIndex by remember(summary?.chronologicalPoints?.size, selectedWindow) {
        mutableStateOf<Int?>(null)
    }

    val points = summary?.chronologicalPoints.orEmpty()
    val isBullish = (summary?.deltaPrice ?: 0.0) >= 0.0
    val trendColor = if (isBullish) palette.emerald else palette.crimson

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_price_trend_card"),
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Timeline,
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "منحنى اتجاه XAU/USDT المباشر",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold
                        )
                        Text(
                            text = "من الجلسة الحية (MEXC · بدون حفظ) · ${points.size} نقطة",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }

                if (summary != null && points.size >= 2) {
                    val sign = if (summary.deltaPrice >= 0.0) "+" else ""
                    Surface(
                        color = if (isBullish) palette.emeraldContainer else palette.crimsonContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "$sign${String.format(Locale.US, "%.2f", summary.deltaPrice)} ($sign${String.format(Locale.US, "%.2f", summary.deltaPercent)}%)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = trendColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(PriceTrendWindow.entries) { window ->
                    FilterChip(
                        selected = selectedWindow == window,
                        onClick = { selectedWindow = window },
                        modifier = Modifier.testTag("trend_window_${window.name}"),
                        label = {
                            Text(
                                text = window.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.gold,
                            selectedLabelColor = palette.onGold
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = showSupportResistance,
                        onClick = { showSupportResistance = !showSupportResistance },
                        modifier = Modifier.testTag("trend_sr_toggle_chip"),
                        label = {
                            Text(
                                text = "دعم/مقاومة + POC",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.cyan.copy(alpha = 0.22f),
                            selectedLabelColor = palette.cyan
                        )
                    )
                }
            }

            if (points.size < 2) {
                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (points.size == 1) {
                                "تم التقاط نقطة أولى (${String.format(Locale.US, "%.2f", points.first().price)}) — سيكتمل الخط البياني عند التحديث التالي من MEXC."
                            } else {
                                "في انتظار قراءات XAU/USDT الحية من MEXC لعرض الخط البياني المباشر."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            } else {
                val activeIndex = (scrubbedIndex ?: points.lastIndex).coerceIn(0, points.lastIndex)
                val activePoint = points[activeIndex]
                val activeTime = remember(activePoint.timestamp) {
                    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(activePoint.timestamp))
                }

                // Tooltip / Selected Point Inspector Bar
                Surface(
                    color = palette.surfaceHigh,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${if (scrubbedIndex != null) "نقطة مختارة" else "أحدث سعر"}: ${String.format(Locale.US, "%.2f", activePoint.price)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = palette.gold,
                            fontWeight = FontWeight.Bold
                        )
                        val bidAskStr = if (activePoint.bid != null && activePoint.ask != null) {
                            "B ${String.format(Locale.US, "%.2f", activePoint.bid)} · A ${String.format(Locale.US, "%.2f", activePoint.ask)}"
                        } else {
                            activePoint.symbol
                        }
                        Text(
                            text = "$bidAskStr · $activeTime",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                            color = palette.cyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val textMeasurer = rememberTextMeasurer()
                val axisLabelStyle = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = palette.textSecondary
                )
                val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

                Surface(
                    color = palette.bg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(195.dp)
                            .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)
                            .testTag("dashboard_price_line_chart")
                            .pointerInput(points.size) {
                                detectTapGestures { offset ->
                                    val chartW = (size.width - 54.dp.toPx()).coerceAtLeast(1f)
                                    val ratio = (offset.x / chartW).coerceIn(0f, 1f)
                                    scrubbedIndex = (ratio * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
                                }
                            }
                            .pointerInput(points.size) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { scrubbedIndex = null },
                                    onDragCancel = { scrubbedIndex = null }
                                ) { change, _ ->
                                    change.consume()
                                    val chartW = (size.width - 54.dp.toPx()).coerceAtLeast(1f)
                                    val ratio = (change.position.x / chartW).coerceIn(0f, 1f)
                                    scrubbedIndex = (ratio * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
                                }
                            }
                    ) {
                        val labelMarginRight = 54.dp.toPx()
                        val bottomLabelHeight = 18.dp.toPx()
                        val plotWidth = (size.width - labelMarginRight).coerceAtLeast(1f)
                        val plotHeight = (size.height - bottomLabelHeight).coerceAtLeast(1f)

                        val pocCandidate = if (showSupportResistance) srLevels?.poc else null
                        val nonNullSummary = summary ?: return@Canvas
                        val rawMin = if (pocCandidate != null) minOf(nonNullSummary.minPrice, pocCandidate) else nonNullSummary.minPrice
                        val rawMax = if (pocCandidate != null) maxOf(nonNullSummary.maxPrice, pocCandidate) else nonNullSummary.maxPrice
                        val pad = ((rawMax - rawMin) * 0.14).takeIf { it > 0.01 } ?: 0.5
                        val minY = rawMin - pad
                        val maxY = rawMax + pad
                        val yRange = (maxY - minY).coerceAtLeast(0.001)

                        fun yFor(price: Double): Float {
                            return plotHeight - (((price - minY) / yRange).toFloat() * plotHeight)
                        }

                        // Horizontal gridlines & Y-axis labels (top, average, bottom)
                        val gridLevels = listOf(summary.maxPrice, summary.avgPrice, summary.minPrice)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        gridLevels.forEachIndexed { idx, levelPrice ->
                            val y = yFor(levelPrice).coerceIn(4f, plotHeight - 4f)
                            drawLine(
                                color = if (idx == 1) palette.gold.copy(alpha = 0.25f) else palette.gridLine,
                                start = Offset(0f, y),
                                end = Offset(plotWidth, y),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = dash
                            )
                            val measured = textMeasurer.measure(
                                text = String.format(Locale.US, "%.2f", levelPrice),
                                style = axisLabelStyle.copy(
                                    color = if (idx == 1) palette.gold.copy(alpha = 0.85f) else palette.textSecondary
                                )
                            )
                            drawText(
                                textLayoutResult = measured,
                                topLeft = Offset(
                                    x = plotWidth + 6.dp.toPx(),
                                    y = (y - measured.size.height / 2f).coerceIn(0f, plotHeight - measured.size.height)
                                )
                            )
                        }

                        // Support, Resistance & POC Horizontal Overlays
                        if (showSupportResistance && srLevels != null) {
                            val srDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                            val overlayLines = buildList {
                                add(Triple("R ${String.format(Locale.US, "%.2f", srLevels.resistanceLevel)}", srLevels.resistanceLevel, palette.crimson))
                                add(Triple("S ${String.format(Locale.US, "%.2f", srLevels.supportLevel)}", srLevels.supportLevel, palette.emerald))
                                srLevels.poc?.let { pocVal ->
                                    add(Triple("POC ${String.format(Locale.US, "%.2f", pocVal)}", pocVal, palette.cyan))
                                }
                            }
                            overlayLines.forEach { (tagText, lvlPrice, lvlColor) ->
                                val ly = yFor(lvlPrice).coerceIn(8f, plotHeight - 8f)
                                drawLine(
                                    color = lvlColor.copy(alpha = 0.78f),
                                    start = Offset(0f, ly),
                                    end = Offset(plotWidth, ly),
                                    strokeWidth = 1.4.dp.toPx(),
                                    pathEffect = srDash
                                )
                                val tagLayout = textMeasurer.measure(
                                    text = tagText,
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = lvlColor
                                    )
                                )
                                drawText(
                                    textLayoutResult = tagLayout,
                                    topLeft = Offset(
                                        x = 4.dp.toPx(),
                                        y = (ly - tagLayout.size.height - 2.dp.toPx()).coerceIn(0f, plotHeight - tagLayout.size.height)
                                    )
                                )
                            }
                        }

                        // Line & area gradient paths
                        val linePath = Path()
                        val areaPath = Path()
                        val coords = ArrayList<Offset>(points.size)
                        for (i in points.indices) {
                            val x = (i.toFloat() / (points.size - 1).toFloat()) * plotWidth
                            val y = yFor(points[i].price).coerceIn(2f, plotHeight - 2f)
                            coords.add(Offset(x, y))
                            if (i == 0) {
                                linePath.moveTo(x, y)
                                areaPath.moveTo(x, plotHeight)
                                areaPath.lineTo(x, y)
                            } else {
                                linePath.lineTo(x, y)
                                areaPath.lineTo(x, y)
                            }
                            if (i == points.lastIndex) {
                                areaPath.lineTo(x, plotHeight)
                                areaPath.close()
                            }
                        }

                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(trendColor.copy(alpha = 0.30f), Color.Transparent),
                                startY = 0f,
                                endY = plotHeight
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = trendColor,
                            style = Stroke(
                                width = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        // Crosshair vertical line & active dot
                        val focusOffset = coords[activeIndex]
                        drawLine(
                            color = palette.gold.copy(alpha = 0.45f),
                            start = Offset(focusOffset.x, 0f),
                            end = Offset(focusOffset.x, plotHeight),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dash
                        )
                        drawCircle(
                            color = trendColor.copy(alpha = 0.32f),
                            radius = 7.dp.toPx(),
                            center = focusOffset
                        )
                        drawCircle(
                            color = palette.gold,
                            radius = 3.8.dp.toPx(),
                            center = focusOffset
                        )

                        // X-axis timestamp labels
                        val startLbl = textMeasurer.measure(timeFmt.format(Date(points.first().timestamp)), axisLabelStyle)
                        val midLbl = textMeasurer.measure(timeFmt.format(Date(points[points.size / 2].timestamp)), axisLabelStyle)
                        val endLbl = textMeasurer.measure(timeFmt.format(Date(points.last().timestamp)), axisLabelStyle)
                        val labelY = plotHeight + 3.dp.toPx()
                        drawText(startLbl, topLeft = Offset(0f, labelY))
                        drawText(midLbl, topLeft = Offset((plotWidth - midLbl.size.width) / 2f, labelY))
                        drawText(endLbl, topLeft = Offset((plotWidth - endLbl.size.width).coerceAtLeast(0f), labelY))
                    }
                }

                summary?.let { s ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricChipCell(
                            label = "أعلى الفترة",
                            value = String.format(Locale.US, "%.2f", s.maxPrice),
                            color = palette.emerald,
                            modifier = Modifier.weight(1f)
                        )
                        MetricChipCell(
                            label = "المتوسط",
                            value = String.format(Locale.US, "%.2f", s.avgPrice),
                            color = palette.gold,
                            modifier = Modifier.weight(1f)
                        )
                        MetricChipCell(
                            label = "أدنى الفترة",
                            value = String.format(Locale.US, "%.2f", s.minPrice),
                            color = palette.crimson,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (showSupportResistance && srLevels != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("trend_sr_legend_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricChipCell(
                            label = "دعم تلقائي (S)",
                            value = String.format(Locale.US, "%.2f", srLevels.supportLevel),
                            color = palette.emerald,
                            modifier = Modifier.weight(1f)
                        )
                        MetricChipCell(
                            label = if (srLevels.poc != null) "نقطة السيولة POC" else "محور الارتكاز",
                            value = String.format(Locale.US, "%.2f", srLevels.poc ?: srLevels.midPivot),
                            color = palette.cyan,
                            modifier = Modifier.weight(1f)
                        )
                        MetricChipCell(
                            label = "مقاومة تلقائية (R)",
                            value = String.format(Locale.US, "%.2f", srLevels.resistanceLevel),
                            color = palette.crimson,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}


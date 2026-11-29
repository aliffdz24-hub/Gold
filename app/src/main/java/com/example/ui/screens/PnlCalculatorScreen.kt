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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.PnlCalculationInput
import com.example.engine.PositionPnlCalculator
import com.example.engine.PositionSizeUnit
import com.example.engine.TradeSide
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

private val LEVERAGE_OPTIONS = listOf(1, 5, 10, 20, 50)
private val QUICK_TARGET_DELTAS = listOf(-1.0, 0.5, 1.0, 2.0)

@Composable
fun PnlCalculatorScreen(
    currentPrice: Double?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = BullionTheme.colors
    var side by remember { mutableStateOf(TradeSide.LONG) }
    var sizeUnit by remember { mutableStateOf(PositionSizeUnit.XAU_OUNCE) }
    var leverage by remember { mutableIntStateOf(10) }
    var includeFee by remember { mutableStateOf(true) }

    var entryInput by remember {
        mutableStateOf(
            currentPrice?.let { String.format(Locale.US, "%.2f", it) } ?: ""
        )
    }
    var targetExitInput by remember { mutableStateOf("") }
    var sizeInput by remember { mutableStateOf("1.0") }
    var stopLossInput by remember { mutableStateOf("") }

    val parsedEntry = entryInput.trim().replace(',', '.').toDoubleOrNull()
    val parsedExit = targetExitInput.trim().replace(',', '.').toDoubleOrNull()
    val parsedSize = sizeInput.trim().replace(',', '.').toDoubleOrNull()
    val parsedSl = stopLossInput.trim().replace(',', '.').toDoubleOrNull()

    val result = remember(side, sizeUnit, leverage, includeFee, parsedEntry, parsedExit, parsedSize, parsedSl) {
        if (parsedEntry != null && parsedExit != null && parsedSize != null) {
            PositionPnlCalculator.calculate(
                PnlCalculationInput(
                    side = side,
                    entryPrice = parsedEntry,
                    targetExitPrice = parsedExit,
                    stopLossPrice = parsedSl,
                    positionSize = parsedSize,
                    sizeUnit = sizeUnit,
                    leverage = leverage,
                    takerFeePercent = if (includeFee) 0.06 else 0.0
                )
            )
        } else {
            null
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 700.dp)
                .testTag("pnl_calculator_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("pnl_back_button")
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
                                text = "حاسبة الربح والخسارة XAU/USDT",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "حساب فوري للعائد والهامش والرسوم ونسبة العائد/المخاطرة",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (currentPrice != null && currentPrice > 0.0) {
                        Surface(
                            color = colors.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, colors.gold.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.2f", currentPrice),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = colors.gold,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Direction + Unit + Leverage controls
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
                            Icon(Icons.Default.Calculate, contentDescription = null, tint = colors.gold)
                            Text(
                                text = "إعدادات الصفقة",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.gold
                            )
                        }

                        // Trade side chips
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = side == TradeSide.LONG,
                                onClick = { side = TradeSide.LONG },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("pnl_long_chip"),
                                label = { Text("شراء LONG", fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.TrendingUp,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.emeraldContainer,
                                    selectedLabelColor = colors.emerald,
                                    selectedLeadingIconColor = colors.emerald
                                )
                            )
                            FilterChip(
                                selected = side == TradeSide.SHORT,
                                onClick = { side = TradeSide.SHORT },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("pnl_short_chip"),
                                label = { Text("بيع SHORT", fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.TrendingDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.crimsonContainer,
                                    selectedLabelColor = colors.crimson,
                                    selectedLeadingIconColor = colors.crimson
                                )
                            )
                        }

                        // Unit toggle + Fee toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = sizeUnit == PositionSizeUnit.XAU_OUNCE,
                                onClick = { sizeUnit = PositionSizeUnit.XAU_OUNCE },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pnl_unit_xau_chip"),
                                label = { Text("الحجم بالأونصة (XAU)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.goldContainer,
                                    selectedLabelColor = colors.gold
                                )
                            )
                            FilterChip(
                                selected = sizeUnit == PositionSizeUnit.USDT_NOTIONAL,
                                onClick = { sizeUnit = PositionSizeUnit.USDT_NOTIONAL },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pnl_unit_usdt_chip"),
                                label = { Text("الحجم بـ USDT") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.goldContainer,
                                    selectedLabelColor = colors.gold
                                )
                            )
                        }

                        // Entry price + Use live price button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PnlNumberField(
                                value = entryInput,
                                onValueChange = { entryInput = it },
                                label = "سعر الدخول (USDT)",
                                placeholder = "2685.00",
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pnl_entry_input")
                            )
                            if (currentPrice != null && currentPrice > 0.0) {
                                TextButton(
                                    onClick = {
                                        entryInput = String.format(Locale.US, "%.2f", currentPrice)
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("pnl_use_live_price_button")
                                ) {
                                    Text("السعر الحالي", color = colors.gold, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        // Target Exit price + Quick percentage chips
                        PnlNumberField(
                            value = targetExitInput,
                            onValueChange = { targetExitInput = it },
                            label = "سعر الخروج المستهدف (TP)",
                            placeholder = "2710.00",
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pnl_exit_input")
                        )

                        if (parsedEntry != null && parsedEntry > 0.0) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(QUICK_TARGET_DELTAS) { pct ->
                                    val sign = if (pct >= 0) "+" else ""
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            val factor = when (side) {
                                                TradeSide.LONG -> 1.0 + (pct / 100.0)
                                                TradeSide.SHORT -> 1.0 - (pct / 100.0)
                                            }
                                            targetExitInput = String.format(
                                                Locale.US,
                                                "%.2f",
                                                (parsedEntry * factor).coerceAtLeast(0.01)
                                            )
                                        },
                                        label = { Text("$sign${pct}%") }
                                    )
                                }
                            }
                        }

                        // Size + optional Stop Loss
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PnlNumberField(
                                value = sizeInput,
                                onValueChange = { sizeInput = it },
                                label = if (sizeUnit == PositionSizeUnit.XAU_OUNCE) "الكمية (XAU)" else "القيمة (USDT)",
                                placeholder = if (sizeUnit == PositionSizeUnit.XAU_OUNCE) "1.0" else "2500",
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pnl_size_input")
                            )
                            PnlNumberField(
                                value = stopLossInput,
                                onValueChange = { stopLossInput = it },
                                label = "وقف الخسارة (اختياري)",
                                placeholder = "2670.00",
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pnl_sl_input")
                            )
                        }

                        // Leverage & Fees row
                        Text(
                            text = "الرافعة المالية والرسوم",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(LEVERAGE_OPTIONS) { lev ->
                                FilterChip(
                                    selected = leverage == lev,
                                    onClick = { leverage = lev },
                                    label = { Text("${lev}x", fontFamily = JetBrainsMonoFamily) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.goldContainer,
                                        selectedLabelColor = colors.gold
                                    )
                                )
                            }
                            item {
                                FilterChip(
                                    selected = includeFee,
                                    onClick = { includeFee = !includeFee },
                                    label = { Text(if (includeFee) "رسوم 0.06%" else "بدون رسوم") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.surfaceHigh,
                                        selectedLabelColor = colors.amber
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Live Calculation Result Card
            item {
                if (result != null) {
                    val isProfit = result.netPnlUsdt >= 0.0
                    val accent = if (isProfit) colors.emerald else colors.crimson
                    val container = if (isProfit) colors.emeraldContainer else colors.crimsonContainer
                    val sign = if (result.netPnlUsdt >= 0) "+" else ""
                    val roiSign = if (result.roiOnMarginPercent >= 0) "+" else ""

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pnl_result_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = colors.surface),
                        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                color = container,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = if (isProfit) "صافي الربح المتوقع" else "صافي الخسارة المتوقعة",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = accent
                                        )
                                        Text(
                                            text = "${sign}${String.format(Locale.US, "%.2f", result.netPnlUsdt)} USDT",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 24.sp,
                                            color = accent
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "العائد على الهامش (ROI)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary
                                        )
                                        Text(
                                            text = "$roiSign${String.format(Locale.US, "%.2f", result.roiOnMarginPercent)}%",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,
                                            color = accent
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = colors.border)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PnlStatBox(
                                    label = "الهامش المطلوب (${leverage}x)",
                                    value = "${String.format(Locale.US, "%.2f", result.marginRequiredUsdt)} USDT",
                                    modifier = Modifier.weight(1f)
                                )
                                PnlStatBox(
                                    label = "قيمة العقد الإجمالية",
                                    value = "${String.format(Locale.US, "%.2f", result.notionalEntryUsdt)} USDT",
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PnlStatBox(
                                    label = "الكمية (أونصة)",
                                    value = "${String.format(Locale.US, "%.4f", result.quantityXau)} XAU",
                                    modifier = Modifier.weight(1f)
                                )
                                PnlStatBox(
                                    label = "نقطة التعادل",
                                    value = String.format(Locale.US, "%.2f", result.breakEvenExitPrice),
                                    valueColor = colors.gold,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PnlStatBox(
                                    label = "الربح الإجمالي قبل الرسوم",
                                    value = "${if (result.grossPnlUsdt >= 0) "+" else ""}${String.format(Locale.US, "%.2f", result.grossPnlUsdt)} USDT",
                                    modifier = Modifier.weight(1f)
                                )
                                PnlStatBox(
                                    label = "تقدير الرسوم",
                                    value = "-${String.format(Locale.US, "%.2f", result.estimatedFeesUsdt)} USDT",
                                    valueColor = colors.amber,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (result.stopLossPnlUsdt != null) {
                                Surface(
                                    color = colors.bg,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.border)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "مخاطرة الوقف SL: ${String.format(Locale.US, "%+.2f", result.stopLossPnlUsdt)} USDT",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 12.sp,
                                            color = colors.crimson
                                        )
                                        Text(
                                            text = result.riskRewardRatio?.let {
                                                "R:R 1:${String.format(Locale.US, "%.2f", it)}"
                                            } ?: "R:R —",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = colors.gold
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        color = colors.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Text(
                            text = "أدخل سعر الدخول وسعر الخروج المستهدف وحجم الصفقة لعرض الأرباح والخسائر مباشرة.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PnlNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val colors = BullionTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = { Text(placeholder) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.gold,
            unfocusedBorderColor = colors.border,
            focusedLabelColor = colors.gold
        )
    )
}

@Composable
private fun PnlStatBox(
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

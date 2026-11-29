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
import androidx.compose.material.icons.filled.AddAlert
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PriceAlertEntity
import com.example.engine.EngineSettings
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

private val VOLATILITY_WINDOW_PRESETS = listOf(0.25, 0.50, 1.00, 1.50)

private enum class TriggerFilter(val labelAr: String) {
    ALL("الكل"),
    ACTIVE("النشطة فقط"),
    INACTIVE("المنفذة / المتوقفة")
}

@Composable
fun TargetAlertsScreen(
    currentPrice: Double?,
    settings: EngineSettings,
    alerts: List<PriceAlertEntity>,
    onBack: () -> Unit,
    onAddAlert: (targetPrice: Double, condition: String, note: String, oneShot: Boolean) -> Unit,
    onToggleAlert: (id: Long, enabled: Boolean) -> Unit,
    onDeleteAlert: (id: Long) -> Unit,
    onClearAlerts: () -> Unit,
    onEnableTelegram: () -> Unit,
    onOpenTelegramSettings: () -> Unit,
    onSaveVolatilityThreshold: (enabled: Boolean, thresholdPercent: Double) -> Unit = { _, _ -> },
    isSendingVolatilityTelegram: Boolean = false,
    volatilityTelegramFeedback: String? = null,
    onSendVolatilityTelegramNow: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    var condition by remember { mutableStateOf("ABOVE") }
    var targetPriceInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var oneShot by remember { mutableStateOf(true) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var selectedFilter by remember { mutableStateOf(TriggerFilter.ALL) }

    var volatilityEnabled by remember(settings.volatilityAlertEnabled) {
        mutableStateOf(settings.volatilityAlertEnabled)
    }
    var volatilityThresholdInput by remember(settings.volatilityThresholdPercent) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.volatilityThresholdPercent))
    }
    var volatilityError by remember { mutableStateOf<String?>(null) }
    var volatilitySavedFeedback by remember { mutableStateOf(false) }

    val hasTelegramCreds = settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()
    val telegramReady = hasTelegramCreds && settings.telegramEnabled

    val parsedPrice = targetPriceInput.trim().replace(',', '.').toDoubleOrNull()
    val distanceText = remember(parsedPrice, currentPrice) {
        if (parsedPrice != null && parsedPrice > 0.0 && currentPrice != null && currentPrice > 0.0) {
            val diff = parsedPrice - currentPrice
            val pct = (diff / currentPrice) * 100.0
            val sign = if (diff >= 0) "+" else ""
            "الفارق عن السعر الحالي: $sign${String.format(Locale.US, "%.2f", diff)} ($sign${String.format(Locale.US, "%.2f", pct)}%)"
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
                .testTag("target_alerts_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("alerts_back_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "رجوع",
                                    tint = palette.gold
                                )
                            }
                            Column {
                                Text(
                                    text = "إعداد أهداف سعر ${settings.symbol}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.gold
                                )
                                Text(
                                    text = "تفعيل تنبيهات تيليجرام التلقائية عند وصول السعر أو التقلب الحاد",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                        }

                        Surface(
                            color = palette.surfaceHigh,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.border)
                        ) {
                            Text(
                                text = currentPrice?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = palette.gold,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            item {
                TelegramReadinessBanner(
                    telegramReady = telegramReady,
                    hasTelegramCreds = hasTelegramCreds,
                    onEnableTelegram = onEnableTelegram,
                    onOpenTelegramSettings = onOpenTelegramSettings
                )
            }

            item {
                ActiveTriggersSummaryCard(
                    alerts = alerts,
                    settings = settings,
                    isSendingVolatilityTelegram = isSendingVolatilityTelegram,
                    volatilityTelegramFeedback = volatilityTelegramFeedback,
                    onSendVolatilityTelegramNow = onSendVolatilityTelegramNow
                )
            }

            // 5-Minute High Volatility Telegram Alert Card
            item {
                Card(
                    modifier = Modifier.testTag("volatility_threshold_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    border = BorderStroke(1.dp, palette.amber.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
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
                                Icon(Icons.Default.Bolt, contentDescription = null, tint = palette.amber)
                                Column {
                                    Text(
                                        text = "تنبيه التقلب المرتفع (نافذة 5 دقائق)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.amber
                                    )
                                    Text(
                                        text = "يرسل إشعار تيليجرام فوري إذا تحرك السعر بنسبة تتجاوز العتبة خلال 5 دقائق",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                            Switch(
                                checked = volatilityEnabled,
                                onCheckedChange = {
                                    volatilityEnabled = it
                                    volatilitySavedFeedback = false
                                    val pct = volatilityThresholdInput.trim().replace(',', '.').toDoubleOrNull()
                                    if (pct != null && pct > 0.0) {
                                        onSaveVolatilityThreshold(it, pct)
                                    }
                                },
                                modifier = Modifier.testTag("alerts_volatility_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = palette.onGold,
                                    checkedTrackColor = palette.amber
                                )
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(VOLATILITY_WINDOW_PRESETS) { pct ->
                                val txt = String.format(Locale.US, "%.2f", pct)
                                FilterChip(
                                    selected = volatilityThresholdInput == txt,
                                    onClick = {
                                        volatilityThresholdInput = txt
                                        volatilityError = null
                                        volatilitySavedFeedback = false
                                    },
                                    label = {
                                        Text(
                                            text = "$txt%",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.amberContainer,
                                        selectedLabelColor = palette.amber
                                    )
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = volatilityThresholdInput,
                                onValueChange = {
                                    volatilityThresholdInput = it
                                    volatilityError = null
                                    volatilitySavedFeedback = false
                                },
                                label = { Text("عتبة الحركة خلال 5 دقائق (%)") },
                                singleLine = true,
                                isError = volatilityError != null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("alerts_volatility_threshold_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = palette.amber,
                                    unfocusedBorderColor = palette.border,
                                    focusedContainerColor = palette.bg,
                                    unfocusedContainerColor = palette.bg
                                ),
                                shape = RoundedCornerShape(12.dp)
                            )

                            OutlinedButton(
                                onClick = {
                                    val pct = volatilityThresholdInput.trim().replace(',', '.').toDoubleOrNull()
                                    if (pct == null || pct <= 0.0 || pct > 10.0) {
                                        volatilityError = "أدخل نسبة بين 0.05% و 10%"
                                    } else {
                                        volatilityError = null
                                        volatilitySavedFeedback = true
                                        onSaveVolatilityThreshold(volatilityEnabled, pct)
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("save_volatility_threshold_button"),
                                border = BorderStroke(1.dp, palette.amber.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("حفظ", color = palette.amber, fontWeight = FontWeight.Bold)
                            }
                        }

                        val errMsg = volatilityError
                        if (errMsg != null) {
                            Text(errMsg, style = MaterialTheme.typography.bodySmall, color = palette.crimson)
                        } else if (volatilitySavedFeedback) {
                            Text(
                                text = "تم حفظ عتبة التقلب (${volatilityThresholdInput}%) لتيليجرام ✓",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.emerald,
                                modifier = Modifier.testTag("volatility_threshold_saved_text")
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.AddAlert, contentDescription = null, tint = palette.gold)
                            Text(
                                text = "إضافة عتبة سعر جديدة (${settings.symbol})",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.gold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = condition == "ABOVE",
                                onClick = { condition = "ABOVE" },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("condition_above_chip"),
                                leadingIcon = {
                                    Icon(Icons.Default.TrendingUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("اختراق صاعد (≥)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.emeraldContainer,
                                    selectedLabelColor = palette.emerald,
                                    selectedLeadingIconColor = palette.emerald
                                )
                            )

                            FilterChip(
                                selected = condition == "BELOW",
                                onClick = { condition = "BELOW" },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("condition_below_chip"),
                                leadingIcon = {
                                    Icon(Icons.Default.TrendingDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("هبوط إلى (≤)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.crimsonContainer,
                                    selectedLabelColor = palette.crimson,
                                    selectedLeadingIconColor = palette.crimson
                                )
                            )
                        }

                        if (currentPrice != null && currentPrice > 0.0) {
                            val offsets = listOf(-10.0, -5.0, -2.0, 2.0, 5.0, 10.0)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(offsets) { delta ->
                                    val sign = if (delta > 0) "+" else ""
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            targetPriceInput = String.format(Locale.US, "%.2f", currentPrice + delta)
                                            condition = if (delta >= 0) "ABOVE" else "BELOW"
                                            validationError = null
                                        },
                                        label = {
                                            Text(
                                                text = "$sign${delta.toInt()}$",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = targetPriceInput,
                            onValueChange = {
                                targetPriceInput = it
                                validationError = null
                            },
                            label = { Text("السعر المستهدف لـ ${settings.symbol}") },
                            placeholder = {
                                val hint = currentPrice?.let { String.format(Locale.US, "%.2f", it + 5.0) } ?: "2685.00"
                                Text("مثال: $hint")
                            },
                            singleLine = true,
                            isError = validationError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("target_price_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.gold,
                                unfocusedBorderColor = palette.border,
                                focusedContainerColor = palette.bg,
                                unfocusedContainerColor = palette.bg
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        if (distanceText != null) {
                            Text(
                                text = distanceText,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = palette.cyan
                            )
                        }

                        validationError?.let { errMsg ->
                            Text(
                                text = errMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.crimson
                            )
                        }

                        OutlinedTextField(
                            value = noteInput,
                            onValueChange = { noteInput = it },
                            label = { Text("ملاحظة التنبيه (اختياري)") },
                            placeholder = { Text("مثال: منطقة عرض يومية / دعم رئيسي") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("target_note_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.gold,
                                unfocusedBorderColor = palette.border,
                                focusedContainerColor = palette.bg,
                                unfocusedContainerColor = palette.bg
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("تنبيه لمرة واحدة فقط", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (oneShot) "يتوقف الهدف تلقائياً بعد إرسال التنبيه" else "يتكرر كل 15 دقيقة طالما تحقق الشرط",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                            Switch(
                                checked = oneShot,
                                onCheckedChange = { oneShot = it },
                                modifier = Modifier.testTag("target_oneshot_switch"),
                                colors = SwitchDefaults.colors(checkedThumbColor = palette.onGold, checkedTrackColor = palette.gold)
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        val price = targetPriceInput.trim().replace(',', '.').toDoubleOrNull()
                        if (price == null || price <= 0.0) {
                            validationError = "أدخل سعراً مستهدفاً صحيحاً أكبر من 0"
                        } else {
                            onAddAlert(price, condition, noteInput, oneShot)
                            targetPriceInput = ""
                            noteInput = ""
                            validationError = null
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("add_price_alert_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.gold, contentColor = palette.onGold)
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("حفظ هدف السعر وتفعيل المراقبة", fontWeight = FontWeight.Bold)
                }
            }

            val filteredAlerts = when (selectedFilter) {
                TriggerFilter.ALL -> alerts
                TriggerFilter.ACTIVE -> alerts.filter { it.enabled }
                TriggerFilter.INACTIVE -> alerts.filter { !it.enabled }
            }
            val showActiveVolatilityItem = settings.volatilityAlertEnabled && selectedFilter != TriggerFilter.INACTIVE

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val activeCount = alerts.count { it.enabled }
                        Text(
                            text = "قائمة المحفزات والأهداف ($activeCount نشط من ${alerts.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.gold
                        )
                        if (alerts.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onClearAlerts,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("clear_alerts_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = "مسح الكل", tint = palette.crimson, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("مسح الكل", style = MaterialTheme.typography.bodySmall, color = palette.crimson)
                            }
                        }
                    }

                    LazyRow(
                        modifier = Modifier.testTag("triggers_filter_row"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(TriggerFilter.entries) { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                modifier = Modifier.testTag("triggers_filter_${filter.name}"),
                                label = { Text(filter.labelAr) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.goldContainer,
                                    selectedLabelColor = palette.gold
                                )
                            )
                        }
                    }
                }
            }

            if (showActiveVolatilityItem) {
                item {
                    ActiveVolatilityTriggerRow(
                        symbol = settings.symbol,
                        thresholdPercent = settings.volatilityThresholdPercent
                    )
                }
            }

            if (filteredAlerts.isEmpty() && !showActiveVolatilityItem) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = palette.surface),
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = palette.gold.copy(alpha = 0.75f),
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = when (selectedFilter) {
                                    TriggerFilter.ACTIVE -> "لا توجد محفزات نشطة ضمن هذا الفلتر"
                                    TriggerFilter.INACTIVE -> "لا توجد أهداف منفذة أو متوقفة"
                                    TriggerFilter.ALL -> "لا توجد أهداف سعر مضبوطة حالياً"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.gold
                            )
                            Text(
                                text = "أضف السعر المستهدف بالأعلى ليقوم التطبيق بمراقبته وإرسال تنبيه فوري عبر تيليجرام.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(filteredAlerts, key = { it.id }) { alert ->
                    PriceAlertRowCard(
                        alert = alert,
                        currentPrice = currentPrice,
                        onToggle = { onToggleAlert(alert.id, it) },
                        onDelete = { onDeleteAlert(alert.id) }
                    )
                }
            }
        }
    }
}

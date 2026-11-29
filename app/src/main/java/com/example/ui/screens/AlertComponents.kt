package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PriceAlertEntity
import com.example.engine.EngineSettings
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun ActiveTriggersSummaryCard(
    alerts: List<PriceAlertEntity>,
    settings: EngineSettings,
    isSendingVolatilityTelegram: Boolean,
    volatilityTelegramFeedback: String?,
    onSendVolatilityTelegramNow: () -> Unit
) {
    val palette = BullionTheme.colors
    val activePriceAlerts = alerts.filter { it.enabled }
    val activeAboveCount = activePriceAlerts.count { it.condition == "ABOVE" }
    val activeBelowCount = activePriceAlerts.count { it.condition == "BELOW" }
    val totalActiveTriggers = activePriceAlerts.size + if (settings.volatilityAlertEnabled) 1 else 0

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_triggers_summary_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.45f))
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = palette.gold)
                    Text(
                        text = "ملخص المحفزات النشطة (${settings.symbol})",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.gold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    color = if (totalActiveTriggers > 0) palette.emeraldContainer else palette.surfaceHigh,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("active_triggers_count_badge")
                ) {
                    Text(
                        text = "$totalActiveTriggers نشط",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (totalActiveTriggers > 0) palette.emerald else palette.textSecondary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TriggerStatPill(
                    label = "صعود ≥",
                    value = "$activeAboveCount",
                    accent = palette.emerald,
                    container = palette.emeraldContainer,
                    modifier = Modifier.weight(1f)
                )
                TriggerStatPill(
                    label = "هبوط ≤",
                    value = "$activeBelowCount",
                    accent = palette.crimson,
                    container = palette.crimsonContainer,
                    modifier = Modifier.weight(1f)
                )
                TriggerStatPill(
                    label = "تقلب 5د",
                    value = if (settings.volatilityAlertEnabled) {
                        "${String.format(Locale.US, "%.2f", settings.volatilityThresholdPercent)}%"
                    } else {
                        "متوقف"
                    },
                    accent = if (settings.volatilityAlertEnabled) palette.amber else palette.textSecondary,
                    container = if (settings.volatilityAlertEnabled) palette.amberContainer else palette.surfaceHigh,
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedButton(
                onClick = onSendVolatilityTelegramNow,
                enabled = !isSendingVolatilityTelegram,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("send_volatility_telegram_now_button"),
                border = BorderStroke(1.dp, palette.cyan.copy(alpha = 0.7f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isSendingVolatilityTelegram) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = palette.cyan
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = "إرسال تنبيه التقلب لتيليجرام",
                        tint = palette.cyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "إرسال حالة تقلب XAU/USDT إلى تيليجرام الآن",
                    color = palette.cyan,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
            }

            if (!volatilityTelegramFeedback.isNullOrBlank()) {
                val isOk = volatilityTelegramFeedback.contains("✓")
                Surface(
                    color = if (isOk) palette.emeraldContainer else palette.amberContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("volatility_telegram_feedback_banner")
                ) {
                    Text(
                        text = volatilityTelegramFeedback,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isOk) palette.emerald else palette.amber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TriggerStatPill(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    container: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = container,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun ActiveVolatilityTriggerRow(
    symbol: String,
    thresholdPercent: Double
) {
    val palette = BullionTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_volatility_trigger_card"),
        color = palette.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, palette.amber.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(color = palette.amberContainer, shape = RoundedCornerShape(8.dp)) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = palette.amber,
                        modifier = Modifier.padding(6.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "محفز تقلب $symbol (5 دقائق) ≥ ${String.format(Locale.US, "%.2f", thresholdPercent)}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.amber
                    )
                    Text(
                        text = "مراقبة تلقائية مستمرة وإرسال تنبيه Bot API عند تجاوز العتبة",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
            Surface(color = palette.emeraldContainer, shape = RoundedCornerShape(6.dp)) {
                Text(
                    text = "نشط",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.emerald,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
internal fun TelegramReadinessBanner(
    telegramReady: Boolean,
    hasTelegramCreds: Boolean,
    onEnableTelegram: () -> Unit,
    onOpenTelegramSettings: () -> Unit
) {
    val palette = BullionTheme.colors
    Surface(
        color = if (telegramReady) palette.emeraldContainer else palette.amberContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (telegramReady) palette.emerald else palette.amber)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        telegramReady -> "خدمة تيليجرام جاهزة ومفعّلة ✓"
                        hasTelegramCreds -> "بيانات تيليجرام محفوظة — الإرسال معطّل"
                        else -> "يلزم ضبط Bot Token و Chat ID"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (telegramReady) palette.emerald else palette.amber
                )
                Text(
                    text = if (telegramReady) {
                        "سيتم إرسال تنبيه فوري إلى تيليجرام بمجرد تحقق أي هدف أو تقلب حاد."
                    } else {
                        "فعّل تيليجرام لضمان وصول إشعارات الأهداف خارج التطبيق."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textPrimary
                )
            }

            if (!telegramReady) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { if (hasTelegramCreds) onEnableTelegram() else onOpenTelegramSettings() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("alerts_telegram_action_button"),
                    border = BorderStroke(1.dp, palette.amber)
                ) {
                    Text(
                        text = if (hasTelegramCreds) "تفعيل الآن" else "إعداد البوت",
                        color = palette.amber,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
internal fun PriceAlertRowCard(
    alert: PriceAlertEntity,
    currentPrice: Double?,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val palette = BullionTheme.colors
    val isAbove = alert.condition == "ABOVE"
    val accent = if (isAbove) palette.emerald else palette.crimson
    val badgeBg = if (isAbove) palette.emeraldContainer else palette.crimsonContainer
    val triggeredTime = remember(alert.lastTriggeredAt) {
        alert.lastTriggeredAt?.let { SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(it)) }
    }

    val proximityFraction = remember(alert.targetPrice, currentPrice) {
        if (currentPrice == null || currentPrice <= 0.0 || alert.targetPrice <= 0.0) {
            null
        } else {
            val pctGap = abs(alert.targetPrice - currentPrice) / currentPrice * 100.0
            (1.0 - (pctGap / 2.5)).toFloat().coerceIn(0.08f, 1.0f)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("alert_item_${alert.id}"),
        color = palette.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (alert.enabled) accent.copy(alpha = 0.55f) else palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = if (isAbove) "≥ صعود" else "≤ هبوط",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%.2f", alert.targetPrice),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                            color = if (alert.enabled) palette.gold else palette.textSecondary,
                            fontWeight = FontWeight.Bold
                        )
                        if (currentPrice != null && currentPrice > 0.0) {
                            val diff = alert.targetPrice - currentPrice
                            val pct = (diff / currentPrice) * 100.0
                            Text(
                                text = "(${if (diff >= 0) "+" else ""}${String.format(Locale.US, "%.2f", diff)} · ${if (pct >= 0) "+" else ""}${String.format(Locale.US, "%.2f", pct)}%)",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                                color = palette.textSecondary
                            )
                        }
                    }

                    if (alert.note.isNotBlank()) {
                        Text(
                            text = alert.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary
                        )
                    }

                    val stateBadge = if (alert.enabled) "يراقب الآن" else "متوقف"
                    val statusText = buildString {
                        append(stateBadge)
                        append(" · ")
                        append(if (alert.oneShot) "مرة واحدة" else "متكرر (15د)")
                        if (triggeredTime != null) {
                            append(" · تم التنبيه $triggeredTime ✓")
                        }
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            triggeredTime != null -> palette.emerald
                            alert.enabled -> palette.cyan
                            else -> palette.textSecondary
                        }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = alert.enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.testTag("alert_toggle_${alert.id}"),
                        colors = SwitchDefaults.colors(checkedThumbColor = palette.onGold, checkedTrackColor = accent)
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("alert_delete_${alert.id}")
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "حذف الهدف",
                            tint = palette.crimson
                        )
                    }
                }
            }

            if (alert.enabled && proximityFraction != null) {
                LinearProgressIndicator(
                    progress = { proximityFraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = accent,
                    trackColor = palette.surfaceHigh
                )
            }
        }
    }
}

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.EconomicCalendarEvent
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

private enum class CalendarFilter(val label: String) {
    ALL("الكل"),
    HIGH_IMPACT("عالي التأثير"),
    USD_ONLY("USD فقط")
}

@Composable
fun EconomicCalendarScreen(
    events: List<EconomicCalendarEvent>,
    isLoading: Boolean,
    errorMessage: String?,
    reminderFeedback: String?,
    onRefresh: () -> Unit,
    onSetReminder: (EconomicCalendarEvent) -> Unit,
    onDismissFeedback: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    var filter by remember { mutableStateOf(CalendarFilter.ALL) }

    val filteredEvents = remember(events, filter) {
        when (filter) {
            CalendarFilter.ALL -> events
            CalendarFilter.HIGH_IMPACT -> events.filter { it.impact.equals("High", ignoreCase = true) }
            CalendarFilter.USD_ONLY -> events.filter { it.country.equals("USD", ignoreCase = true) }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("economic_calendar_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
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
                                .testTag("economic_calendar_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "رجوع",
                                tint = palette.gold
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Column {
                            Text(
                                text = "المفكرة الاقتصادية المؤثرة على الذهب",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.gold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "أحداث الأسبوع الحية (CPI / FOMC / NFP) وتنبيهات الصدور",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("economic_calendar_refresh_button")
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
                                contentDescription = "تحديث المفكرة الاقتصادية",
                                tint = palette.gold
                            )
                        }
                    }
                }
            }

            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(CalendarFilter.entries) { _, item ->
                        FilterChip(
                            selected = filter == item,
                            onClick = { filter = item },
                            modifier = Modifier.testTag("econ_filter_${item.name}"),
                            label = { Text(item.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.gold,
                                selectedLabelColor = palette.onGold
                            )
                        )
                    }
                }
            }

            if (!reminderFeedback.isNullOrBlank()) {
                item {
                    Surface(
                        color = palette.emeraldContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.emerald.copy(alpha = 0.6f)),
                        onClick = onDismissFeedback,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("econ_reminder_feedback")
                    ) {
                        Text(
                            text = reminderFeedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.emerald,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        color = palette.crimsonContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.crimson.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("economic_calendar_error")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = palette.crimson, modifier = Modifier.size(18.dp))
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
                                Text("إعادة جلب المفكرة", color = palette.crimson)
                            }
                        }
                    }
                }
            }

            if (isLoading && events.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.surface),
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.gold)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "جاري تحميل أحداث المفكرة الاقتصادية الحية...",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            } else if (filteredEvents.isEmpty() && errorMessage.isNullOrBlank()) {
                item {
                    Card(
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
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = palette.gold, modifier = Modifier.size(34.dp))
                            Text(
                                text = "لا توجد أحداث مطابقة للفلتر المختار حالياً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(filteredEvents, key = { idx, ev -> "${ev.id}_$idx" }) { index, event ->
                    EconomicEventCard(
                        event = event,
                        index = index,
                        onSetReminder = { onSetReminder(event) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EconomicEventCard(
    event: EconomicCalendarEvent,
    index: Int,
    onSetReminder: () -> Unit
) {
    val palette = BullionTheme.colors
    val (impactColor, impactBg, impactLabel) = when (event.impact.lowercase(Locale.US)) {
        "high" -> Triple(palette.crimson, palette.crimsonContainer, "تأثير مرتفع")
        "medium" -> Triple(palette.amber, palette.amberContainer, "تأثير متوسط")
        else -> Triple(palette.textSecondary, palette.surfaceHigh, event.impact)
    }

    val now = System.currentTimeMillis()
    val diffMs = event.timestampMs - now
    val countdownText = when {
        diffMs <= -3600_000L -> "صدر مسبقاً"
        diffMs <= 0L -> "الآن / حديث الصدور"
        diffMs < 3600_000L -> "بعد ${(diffMs / 60_000L).coerceAtLeast(1)} دقيقة"
        diffMs < 86_400_000L -> "بعد ${diffMs / 3600_000L} ساعة"
        else -> "بعد ${diffMs / 86_400_000L} يوم"
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (event.impact.equals("High", ignoreCase = true) && event.country == "USD") {
                palette.crimson.copy(alpha = 0.55f)
            } else {
                palette.border
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("econ_event_card_$index")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = palette.goldContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = event.country,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = palette.gold,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = impactBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = impactLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = impactColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = countdownText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = if (diffMs > 0L) palette.cyan else palette.textSecondary
                )
            }

            Text(
                text = event.title,
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${event.formattedDateTime} · المتوقع ${event.forecast} · السابق ${event.previous}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onSetReminder,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("econ_remind_btn_$index")
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = "تفعيل تنبيه للخبر",
                        tint = palette.gold
                    )
                }
            }

            Surface(
                color = palette.bg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, palette.border)
            ) {
                Text(
                    text = event.goldSensitivityNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp)
                )
            }
        }
    }
}

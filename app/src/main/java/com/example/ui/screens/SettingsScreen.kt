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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAlert
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.TelegramSubscriberEntity
import com.example.data.remote.TelegramClient
import com.example.engine.EngineSettings
import com.example.ui.theme.BullionTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

private val VOLATILITY_PRESETS = listOf(0.25, 0.50, 1.00, 1.50)

@Composable
fun SettingsScreen(
    settings: EngineSettings,
    telegramFeedback: String?,
    activeAlertCount: Int = 0,
    subscribers: List<TelegramSubscriberEntity> = emptyList(),
    onSaveSettings: (EngineSettings) -> Unit,
    onAutoSyncTelegram: (String) -> Unit,
    onTestTelegram: () -> Unit,
    onOpenTargetAlerts: () -> Unit = {},
    onToggleDarkTheme: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    var draft by remember(settings) { mutableStateOf(settings) }
    var showToken by remember { mutableStateOf(false) }
    var ttlInput by remember(settings.ttlSeconds) { mutableStateOf(settings.ttlSeconds.toString()) }
    var rrInput by remember(settings.riskReward) { mutableStateOf(settings.riskReward.toString()) }
    var maxPerHourInput by remember(settings.maxSignalsPerHour) { mutableStateOf(settings.maxSignalsPerHour.toString()) }
    var portInput by remember(settings.httpPort) { mutableStateOf(settings.httpPort.toString()) }
    var pollInput by remember(settings.pollIntervalSec) { mutableStateOf(settings.pollIntervalSec.toString()) }
    var minScoreFloat by remember(settings.minScore) { mutableFloatStateOf(settings.minScore.coerceIn(90, 100).toFloat()) }
    var volThreshInput by remember(settings.volatilityThresholdPercent) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.volatilityThresholdPercent))
    }
    var saveNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings) {
        draft = settings
    }

    fun commitDraft() {
        val normalizedChatIds = TelegramClient.parseChatIds(draft.telegramChatId).joinToString(",")
        val updated = draft.copy(
            symbol = draft.symbol.trim().ifBlank { "XAU_USDT" },
            telegramBotToken = draft.telegramBotToken.trim(),
            telegramChatId = normalizedChatIds,
            minScore = minScoreFloat.toInt().coerceIn(90, 100),
            ttlSeconds = (ttlInput.toIntOrNull() ?: 150).coerceIn(60, 600),
            riskReward = (rrInput.toDoubleOrNull() ?: 2.0).coerceIn(1.0, 4.0),
            maxSignalsPerHour = (maxPerHourInput.toIntOrNull() ?: 6).coerceIn(1, 30),
            httpPort = (portInput.toIntOrNull() ?: 8765).coerceIn(1024, 65535),
            pollIntervalSec = (pollInput.toIntOrNull() ?: 1).coerceIn(1, 60),
            volatilityThresholdPercent = (volThreshInput.trim().replace(',', '.').toDoubleOrNull() ?: 0.50)
                .coerceIn(0.05, 10.0),
            genkitFlowUrl = ""
        )
        onSaveSettings(updated)
        saveNotice = "تم حفظ الإعدادات ✓"
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("settings_lazy_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Theme Switcher Card (Light / Dark mode for day vs night market hours)
            item {
                SectionCard(title = "المظهر والقراءة الليلية (Theme)") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (draft.darkThemeEnabled) Icons.Default.DarkMode else Icons.Default.LightMode,
                                contentDescription = "تبديل المظهر",
                                tint = palette.gold
                            )
                            Column {
                                Text(
                                    text = if (draft.darkThemeEnabled) "الوضع الليلي (Dark Mode)" else "الوضع النهاري (Light Mode)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "تبديل فوري بين الوضعين النهاري والليلي لراحة العين أثناء جلسات التداول",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        Switch(
                            checked = draft.darkThemeEnabled,
                            onCheckedChange = { enabled ->
                                draft = draft.copy(darkThemeEnabled = enabled)
                                onToggleDarkTheme(enabled)
                            },
                            modifier = Modifier.testTag("settings_theme_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = palette.onGold,
                                checkedTrackColor = palette.gold
                            )
                        )
                    }
                }
            }

            // Engine Master Toggle
            item {
                SectionCard(title = "المحرك الرئيسي") {
                    ToggleRow("تفعيل محرك التحليل (GoldScalp Pro)", draft.enabled) {
                        draft = draft.copy(enabled = it)
                    }
                    ToggleRow("تشغيل الخادم تلقائياً عند فتح التطبيق", draft.serverAutoStart) {
                        draft = draft.copy(serverAutoStart = it)
                    }
                    ToggleRow("تنبيه صوتي عند صدور إشارة جديدة", draft.soundEnabled) {
                        draft = draft.copy(soundEnabled = it)
                    }
                }
            }

            // Telegram Settings + 5-min Volatility Alert Config
            item {
                SectionCard(title = "تنبيهات تيليجرام") {
                    OutlinedTextField(
                        value = draft.telegramBotToken,
                        onValueChange = { draft = draft.copy(telegramBotToken = it) },
                        label = { Text("Bot Token (من @BotFather)") },
                        singleLine = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "إظهار التوكن"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draft.telegramChatId,
                        onValueChange = { draft = draft.copy(telegramChatId = it) },
                        label = { Text("Chat IDs (يدعم عدة حسابات، افصل بفاصلة)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_chat_ids_input")
                    )
                    val subById = subscribers.associateBy { it.chatId }
                    val savedIds = (subscribers.filter { it.enabled }.map { it.chatId } +
                        TelegramClient.parseChatIds(draft.telegramChatId)).distinct()
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "الحسابات المشتركة (${savedIds.size}): أي شخص يضغط /start في البوت تصله رسالة التفعيل والإشارات تلقائياً عند توفر الإنترنت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (savedIds.isNotEmpty()) palette.emerald else palette.textSecondary,
                        modifier = Modifier.testTag("telegram_subscribers_count_badge")
                    )
                    if (savedIds.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(savedIds, key = { it }) { cid ->
                                val title = subById[cid]?.chatTitle?.takeIf { it.isNotBlank() }
                                val chipLabel = if (title != null) "$title ($cid)" else cid
                                FilterChip(
                                    selected = true,
                                    onClick = {
                                        val remaining = TelegramClient.removeChatId(
                                            savedIds.joinToString(","),
                                            cid
                                        )
                                        draft = draft.copy(telegramChatId = remaining)
                                        onSaveSettings(draft.copy(telegramChatId = remaining))
                                    },
                                    modifier = Modifier.testTag("telegram_subscriber_chip_$cid"),
                                    label = { Text(chipLabel, fontFamily = JetBrainsMonoFamily) },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "إزالة الحساب $cid"
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.goldContainer,
                                        selectedLabelColor = palette.gold
                                    )
                                )
                            }
                        }
                    }
                    ToggleRow("إرسال الإشارات إلى تيليجرام", draft.telegramEnabled) {
                        draft = draft.copy(telegramEnabled = it)
                    }
                    ToggleRow(
                        label = "تنبيه التقلب المرتفع (High Volatility) خلال 5 دقائق",
                        checked = draft.volatilityAlertEnabled,
                        modifier = Modifier.testTag("settings_volatility_alert_switch")
                    ) {
                        draft = draft.copy(volatilityAlertEnabled = it)
                    }

                    if (draft.volatilityAlertEnabled) {
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(VOLATILITY_PRESETS) { pct ->
                                val str = String.format(Locale.US, "%.2f", pct)
                                FilterChip(
                                    selected = volThreshInput == str,
                                    onClick = { volThreshInput = str },
                                    label = { Text("$str%", fontFamily = JetBrainsMonoFamily) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.goldContainer,
                                        selectedLabelColor = palette.gold
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = volThreshInput,
                            onValueChange = { volThreshInput = it },
                            label = { Text("عتبة التقلب خلال 5 دقائق (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_volatility_threshold_input")
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                commitDraft()
                                onAutoSyncTelegram(draft.telegramBotToken)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sync_telegram_button")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("مزامنة Chat ID")
                        }
                        OutlinedButton(
                            onClick = {
                                commitDraft()
                                onTestTelegram()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_telegram_button")
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("اختبار تيليجرام")
                        }
                    }
                    if (!telegramFeedback.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(telegramFeedback, style = MaterialTheme.typography.bodySmall, color = palette.gold)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenTargetAlerts,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_target_alerts_from_settings"),
                        border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.65f))
                    ) {
                        Icon(Icons.Default.AddAlert, contentDescription = null, tint = palette.gold)
                        Spacer(Modifier.width(6.dp))
                        val tag = if (activeAlertCount > 0) " ($activeAlertCount نشط)" else ""
                        Text("إعداد أهداف سعر ${settings.symbol} لتيليجرام$tag", color = palette.gold)
                    }
                }
            }

            // Signal Quality & Risk
            item {
                SectionCard(title = "جودة الإشارات وإدارة المخاطر") {
                    Text(
                        text = "الحد الأدنى لقوة الصفقة (Min Score): ${minScoreFloat.toInt()}% (90% فأكثر فقط)",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.testTag("settings_min_score_label")
                    )
                    Slider(
                        value = minScoreFloat,
                        onValueChange = { minScoreFloat = it.coerceIn(90f, 100f) },
                        valueRange = 90f..100f,
                        steps = 9,
                        modifier = Modifier.testTag("settings_min_score_slider"),
                        colors = SliderDefaults.colors(thumbColor = palette.gold, activeTrackColor = palette.gold)
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ttlInput,
                            onValueChange = { ttlInput = it },
                            label = { Text("صلاحية الدخول (ث)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = rrInput,
                            onValueChange = { rrInput = it },
                            label = { Text("نسبة R:R") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = maxPerHourInput,
                            onValueChange = { maxPerHourInput = it },
                            label = { Text("أقصى إشارات / ساعة") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = draft.symbol,
                            onValueChange = { draft = draft.copy(symbol = it) },
                            label = { Text("الرمز (Symbol)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it },
                            label = { Text("منفذ HTTP المحلي") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = pollInput,
                            onValueChange = { pollInput = it },
                            label = { Text("تحديث الخادم (ث)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // All 6 Strategies
            item {
                SectionCard(title = "الاستراتيجيات الست (V42)") {
                    val st = draft.strategies
                    ToggleRow("Gold Prime — صيد السيولة + تباعد RSI + EMA200 + بوابة CVD", st.goldPrime) {
                        draft = draft.copy(strategies = st.copy(goldPrime = it))
                    }
                    ToggleRow("Session ORB — اختراق نطاق افتتاح لندن ونيويورك", st.sessionORB) {
                        draft = draft.copy(strategies = st.copy(sessionORB = it))
                    }
                    ToggleRow("Trend Pullback — ارتداد EMA21/VWAP مع اتجاه 5m", st.trendPullback) {
                        draft = draft.copy(strategies = st.copy(trendPullback = it))
                    }
                    ToggleRow("Asian Sweep — ضرب قمة/قاع الجلسة الآسيوية في الكيل زون", st.asianSweep) {
                        draft = draft.copy(strategies = st.copy(asianSweep = it))
                    }
                    ToggleRow("Mean Reversion — تشبع RSI عند حدود بروفايل السيولة", st.meanReversion) {
                        draft = draft.copy(strategies = st.copy(meanReversion = it))
                    }
                    ToggleRow("SMC Supply & Demand — مناطق الطلب والعرض 5m + BOS + لمس 1m", st.smc) {
                        draft = draft.copy(strategies = st.copy(smc = it))
                    }
                }
            }

            // Save Button
            item {
                Button(
                    onClick = { commitDraft() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_settings_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.gold, contentColor = palette.onGold)
                ) {
                    Text("حفظ جميع الإعدادات", fontWeight = FontWeight.Bold)
                }
                saveNotice?.let { msg ->
                    Spacer(Modifier.height(6.dp))
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = palette.emerald)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    val palette = BullionTheme.colors
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = palette.gold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = BullionTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            colors = SwitchDefaults.colors(checkedThumbColor = palette.onGold, checkedTrackColor = palette.gold)
        )
    }
}

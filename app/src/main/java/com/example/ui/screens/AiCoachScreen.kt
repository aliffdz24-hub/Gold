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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.ai.CoachChatMessage
import com.example.ui.theme.BullionTheme

private val QUICK_COACH_PROMPTS = listOf(
    "ما تقييمك لوضع XAU/USDT الحالي؟",
    "اقترح خطة إدارة مخاطر للسكالبينج الآن",
    "أين أقرب مناطق الدعم والمقاومة الحالية؟",
    "هل تدفق الأوامر CVD يدعم الشراء أم البيع؟"
)

@Composable
fun AiCoachScreen(
    messages: List<CoachChatMessage>,
    streamingText: String,
    isStreaming: Boolean,
    currentPrice: Double?,
    onSendMessage: (String) -> Unit,
    onResetChat: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, streamingText) {
        val total = messages.size + if (streamingText.isNotEmpty()) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    val sendAction: () -> Unit = {
        val trimmed = inputText.trim()
        if (trimmed.isNotEmpty() && !isStreaming) {
            inputText = ""
            onSendMessage(trimmed)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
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
                            .testTag("ai_coach_back_button")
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
                            text = "المدرب الذكي الداخلي (مجاني بدون توكن)",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.gold
                        )
                        Text(
                            text = "محادثة تفاعلية مرتبطة ببيانات MEXC الحية" +
                                (currentPrice?.let { " · XAU ${String.format(java.util.Locale.US, "%.2f", it)}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }

                IconButton(
                    onClick = onResetChat,
                    enabled = !isStreaming,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ai_coach_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "محادثة جديدة",
                        tint = palette.cyan
                    )
                }
            }

            // Quick prompts
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(QUICK_COACH_PROMPTS) { quick ->
                    AssistChip(
                        onClick = { if (!isStreaming) onSendMessage(quick) },
                        label = {
                            Text(
                                text = quick,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = palette.surface,
                            labelColor = palette.textPrimary
                        )
                    )
                }
            }

            // Messages List
            Surface(
                color = palette.bg,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (messages.isEmpty() && !isStreaming) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = palette.gold.copy(alpha = 0.8f),
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = "اسأل المدرب الذكي الداخلي عن وضع الذهب الآن",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.gold
                            )
                            Text(
                                text = "يحلل كل سؤال السياق المباشر من MEXC (آخر سعر، RSI، نظام السوق، وشموع 1m) محلياً ومجاناً بدون توكن أو API.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("ai_coach_list"),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            CoachMessageBubble(message = msg)
                        }
                        if (isStreaming) {
                            item(key = "streaming_bubble") {
                                CoachMessageBubble(
                                    message = CoachChatMessage(
                                        id = "streaming",
                                        isUser = false,
                                        text = streamingText.ifBlank { "جاري صياغة التحليل بالذكاء الداخلي..." }
                                    ),
                                    modifier = Modifier.testTag("ai_coach_streaming_bubble")
                                )
                            }
                        }
                    }
                }
            }

            // Input Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "اكتب سؤالك عن XAU/USDT أو إدارة المخاطر...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    maxLines = 3,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendAction() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.gold,
                        unfocusedBorderColor = palette.border,
                        focusedContainerColor = palette.surface,
                        unfocusedContainerColor = palette.surface
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_coach_input")
                )

                IconButton(
                    onClick = sendAction,
                    enabled = inputText.isNotBlank() && !isStreaming,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = palette.gold,
                        contentColor = palette.onGold,
                        disabledContainerColor = palette.surfaceHigh,
                        disabledContentColor = palette.textSecondary
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ai_coach_send_button")
                ) {
                    if (isStreaming) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.gold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "إرسال السؤال"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoachMessageBubble(
    message: CoachChatMessage,
    modifier: Modifier = Modifier
) {
    val palette = BullionTheme.colors
    val align = if (message.isUser) Alignment.CenterEnd else Alignment.CenterStart
    val bgColor = when {
        message.isError -> palette.crimsonContainer
        message.isUser -> palette.goldContainer
        else -> palette.surface
    }
    val borderColor = when {
        message.isError -> palette.crimson.copy(alpha = 0.6f)
        message.isUser -> palette.gold.copy(alpha = 0.5f)
        else -> palette.border
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = align
    ) {
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (message.isUser) "أنت" else if (message.isError) "تنبيه" else "المدرب الداخلي",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        message.isError -> palette.crimson
                        message.isUser -> palette.gold
                        else -> palette.cyan
                    }
                )
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (message.isError) palette.crimson else palette.textPrimary
                )
            }
        }
    }
}

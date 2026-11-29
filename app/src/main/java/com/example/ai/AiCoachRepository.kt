package com.example.ai

import com.example.engine.LiveMarketSnapshot
import com.example.engine.MultiTimeframeSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class CoachChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isError: Boolean = false
)

class AiCoachRepository {

    private var sessionTurnCount = 0

    fun resetSession() {
        sessionTurnCount = 0
    }

    fun sendCoachMessageStream(
        userQuestion: String,
        marketContextBlock: String,
        snapshot: LiveMarketSnapshot? = null,
        multiTimeframe: MultiTimeframeSnapshot? = null
    ): Flow<String> = flow {
        sessionTurnCount += 1
        val reply = InternalGoldAiEngine.generateCoachReply(
            userQuestion = userQuestion,
            marketContextBlock = marketContextBlock,
            snapshot = snapshot,
            multiTimeframe = multiTimeframe
        )
        val tokens = reply.split(" ")
        val sb = StringBuilder()
        for (i in tokens.indices) {
            if (i > 0) sb.append(' ')
            sb.append(tokens[i])
            if (i % 4 == 3 || i == tokens.lastIndex) {
                emit(sb.toString())
                if (i != tokens.lastIndex) delay(16L)
            }
        }
    }
}

package com.example.engine

import kotlin.math.round

object ScoreEngine {
    const val VERSION = "42.0.0"
    const val DEFAULT_MIN_SCORE = 90

    fun evaluate(context: ScoreContext): ScoreResult {
        val components = LinkedHashMap<String, Int>()
        val reasons = context.reasons.toMutableList()
        var score = context.baseScore
        components["base"] = score

        when (context.trendAligned) {
            true -> {
                components["trend"] = 8
                score += 8
                reasons.add("trend-aligned")
            }
            false -> {
                components["trend"] = -12
                score -= 12
                reasons.add("trend-against")
            }
            null -> Unit
        }

        context.flowStrength?.let { fs ->
            val clamped = fs.coerceIn(0, 100)
            val flowPts = round((clamped - 50) / 5.0).toInt()
            components["flow"] = flowPts
            score += flowPts
            reasons.add("flow-strength=$fs")
        }

        context.momentum?.let { mom ->
            val clamped = mom.coerceIn(0, 100)
            val momPts = round((clamped - 50) / 6.0).toInt()
            components["momentum"] = momPts
            score += momPts
        }

        if (context.sessionAdjustment != 0) {
            components["session"] = context.sessionAdjustment
            score += context.sessionAdjustment
        }

        when (context.volatilityOk) {
            true -> {
                components["volatility"] = 4
                score += 4
            }
            false -> {
                components["volatility"] = -8
                score -= 8
                reasons.add("volatility-out-of-band")
            }
            null -> Unit
        }

        if (context.vpConfluence) {
            components["volumeProfile"] = 6
            score += 6
            reasons.add("vp-confluence")
        }

        context.riskQuality?.let { rq ->
            val clamped = rq.coerceIn(0, 100)
            val riskPts = round((clamped - 50) / 8.0).toInt()
            components["risk"] = riskPts
            score += riskPts
        }

        val effectiveMin = context.minScore.coerceIn(DEFAULT_MIN_SCORE, 100)
        val finalScore = score.coerceIn(0, 100)
        return ScoreResult(
            score = finalScore,
            passed = finalScore >= effectiveMin,
            minScore = effectiveMin,
            components = components,
            reasons = reasons
        )
    }
}

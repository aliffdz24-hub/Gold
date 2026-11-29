package com.example.engine

import com.example.data.local.SignalEntity

data class StrategyPerformanceItem(
    val strategyName: String,
    val totalCount: Int,
    val approvedCount: Int,
    val vetoedCount: Int,
    val avgScore: Int,
    val approvalRatePercent: Int,
    val longCount: Int,
    val shortCount: Int
)

data class SessionPerformanceItem(
    val sessionName: String,
    val totalCount: Int,
    val approvedCount: Int,
    val avgScore: Int,
    val dominantDirection: String
)

data class PerformanceAnalyticsSummary(
    val totalSignals: Int,
    val approvedCount: Int,
    val vetoedCount: Int,
    val approvalRatePercent: Int,
    val avgScore: Int,
    val avgConfidence: Int,
    val avgRiskReward: Double,
    val strategyBreakdown: List<StrategyPerformanceItem>,
    val sessionBreakdown: List<SessionPerformanceItem>
)

object PerformanceAnalyticsCalculator {

    fun compute(signals: List<SignalEntity>): PerformanceAnalyticsSummary {
        if (signals.isEmpty()) {
            return PerformanceAnalyticsSummary(
                totalSignals = 0,
                approvedCount = 0,
                vetoedCount = 0,
                approvalRatePercent = 0,
                avgScore = 0,
                avgConfidence = 0,
                avgRiskReward = 0.0,
                strategyBreakdown = emptyList(),
                sessionBreakdown = emptyList()
            )
        }

        val approved = signals.count { it.analystVerdict == "APPROVE" }
        val vetoed = signals.count { it.analystVerdict == "VETO" }
        val total = signals.size
        val approvalRate = ((approved.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        val avgScore = (signals.sumOf { it.score }.toDouble() / total.toDouble()).toInt()
        val avgConf = (signals.sumOf { it.analystConfidence }.toDouble() / total.toDouble()).toInt()
        val avgRr = signals.sumOf { it.riskReward } / total.toDouble()

        val strategyBreakdown = signals.groupBy { it.strategy.ifBlank { "UNKNOWN" } }
            .map { (name, list) ->
                val app = list.count { it.analystVerdict == "APPROVE" }
                val vet = list.count { it.analystVerdict == "VETO" }
                val avg = (list.sumOf { it.score }.toDouble() / list.size.toDouble()).toInt()
                val rate = ((app.toDouble() / list.size.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                StrategyPerformanceItem(
                    strategyName = name.replace('_', ' '),
                    totalCount = list.size,
                    approvedCount = app,
                    vetoedCount = vet,
                    avgScore = avg,
                    approvalRatePercent = rate,
                    longCount = list.count { it.direction == "LONG" },
                    shortCount = list.count { it.direction == "SHORT" }
                )
            }
            .sortedByDescending { it.approvedCount * 100 + it.avgScore }

        val sessionBreakdown = signals.groupBy { it.session.ifBlank { "أخرى" } }
            .map { (session, list) ->
                val app = list.count { it.analystVerdict == "APPROVE" }
                val avg = (list.sumOf { it.score }.toDouble() / list.size.toDouble()).toInt()
                val longs = list.count { it.direction == "LONG" }
                val shorts = list.count { it.direction == "SHORT" }
                val dom = when {
                    longs > shorts -> "LONG"
                    shorts > longs -> "SHORT"
                    else -> "MIXED"
                }
                SessionPerformanceItem(
                    sessionName = session,
                    totalCount = list.size,
                    approvedCount = app,
                    avgScore = avg,
                    dominantDirection = dom
                )
            }
            .sortedByDescending { it.totalCount }

        return PerformanceAnalyticsSummary(
            totalSignals = total,
            approvedCount = approved,
            vetoedCount = vetoed,
            approvalRatePercent = approvalRate,
            avgScore = avgScore,
            avgConfidence = avgConf,
            avgRiskReward = avgRr,
            strategyBreakdown = strategyBreakdown,
            sessionBreakdown = sessionBreakdown
        )
    }
}

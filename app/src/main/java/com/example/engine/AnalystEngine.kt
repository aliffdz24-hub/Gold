package com.example.engine

import kotlin.math.abs
import kotlin.math.round

object AnalystEngine {
    const val VERSION = "42.0.0"
    const val APPROVE_MIN_CONFIDENCE = 60

    private val TREND_FOLLOWING = setOf("SESSION_ORB", "TREND_PULLBACK")
    private val REVERSALS = setOf("GOLD_PRIME", "MEAN_REVERSION", "ASIAN_SWEEP", "SMC_SUPPLY_DEMAND")

    fun review(
        signal: ScalpSignal,
        regime: MarketRegime?,
        bias15: String?,
        flow: FlowSnapshot?
    ): AnalystReview {
        val notes = ArrayList<String>()
        var confidence = signal.score.toDouble()
        val vp = signal.volumeProfile
        val atr = signal.atr ?: regime?.atr
        val isLong = signal.direction == "LONG"

        // 1) Dead market hard veto
        if (regime?.type == "dead") {
            return veto(confidence, "السوق ميت (تقلب شبه معدوم) — لا تداول", notes)
        }

        // 2) Volatile/news tape: only A+ setups may pass
        if (regime?.type == "volatile" && signal.score < 78) {
            return veto(confidence, "سوق متطاير (أخبار/طفرة) والإشارة ليست من فئة A+ (أقل من 78)", notes)
        }

        // 3) Trend-following against established regime trend
        if (regime?.type == "trend" && regime.direction != null &&
            signal.strategy in TREND_FOLLOWING && signal.direction != regime.direction
        ) {
            return veto(confidence, "إشارة تتبع اتجاه لكنها عكس اتجاه السوق الحالي (${regime.direction})", notes)
        }

        // 4) Strong recent 30m order flow directly against trade (Gold Prime exempt)
        if (signal.strategy != "GOLD_PRIME" && flow?.buyPressureWindow != null && flow.sellPressureWindow != null) {
            val against = if (isLong) flow.sellPressureWindow else flow.buyPressureWindow
            if (against >= 0.68) {
                return veto(confidence, "تدفق الأوامر الأخير (30 دقيقة) ضد اتجاه الصفقة بقوة ${round(against * 100).toInt()}%", notes)
            }
        }

        // Soft evidence
        if (regime != null) {
            when {
                regime.type == "trend" && signal.strategy in TREND_FOLLOWING && signal.direction == regime.direction -> {
                    confidence += 5
                    notes.add("الاستراتيجية مناسبة لنظام السوق: ترند ${if (regime.direction == "LONG") "صاعد" else "هابط"}")
                }
                regime.type == "range" && signal.strategy in REVERSALS -> {
                    confidence += 5
                    notes.add("الاستراتيجية مناسبة لنظام السوق: نطاق عرضي والانعكاسات تعمل فيه")
                }
                regime.type == "volatile" -> {
                    notes.add("تنبيه: السوق متطاير — حجم الصفقة يجب أن يكون أصغر من المعتاد")
                }
            }
        }

        if (bias15 != null) {
            if (signal.direction == bias15) {
                confidence += 4
                notes.add("متوافقة مع انحياز 15 دقيقة ($bias15)")
            } else if (signal.strategy in TREND_FOLLOWING) {
                confidence -= 8
                notes.add("تحذير: عكس انحياز 15 دقيقة")
            } else {
                confidence -= 4
                notes.add("انعكاس عكس انحياز 15 دقيقة — يحتاج قوة إضافية لتعويض ذلك")
            }
        }

        if (signal.cvdDivergence) {
            confidence += 5
            notes.add("يوجد تباعد CVD داعم للانعكاس")
        }
        signal.cvdStrength?.let { str ->
            if (str >= 80) {
                confidence += 4
                notes.add("تأكيد تدفق قوي جداً (CVD $str)")
            } else if (str < 70) {
                confidence -= 3
                notes.add("تأكيد CVD متوسط فقط ($str) وليس قوياً")
            }
        }

        if (vp != null && atr != null) {
            val pocDist = (vp.poc - signal.entry) * (if (isLong) 1.0 else -1.0)
            val tp1Dist = abs(signal.takeProfit1 - signal.entry)
            if (pocDist > 0.0 && pocDist < atr * 0.5 && pocDist < tp1Dist) {
                confidence -= 8
                notes.add("تحذير: POC قريب أمام الدخول (${String.format("%.2f", vp.poc)}) قد يجذب السعر ويعطّل الهدف الأول")
            } else if (abs(vp.poc - signal.entry) <= atr * 0.5 && pocDist <= 0.0) {
                confidence += 3
                notes.add("الدخول من عند POC — منطقة قيمة عادلة، انطلاقة نظيفة")
            }
        }

        when (signal.session) {
            "asia", "off-hours" -> {
                confidence -= 5
                notes.add("الجلسة ضعيفة السيولة (${signal.session}) — الحذر واجب")
            }
            "london-ny-overlap" -> {
                confidence += 4
                notes.add("أقوى فترة تداول: تداخل لندن ونيويورك")
            }
        }

        if ("structure-shift-confirmed" in signal.reasons) {
            confidence += 4
            notes.add("كسر هيكل مصغّر مؤكد بعد صيد السيولة")
        }

        val finalConf = round(confidence).toInt().coerceIn(0, 100)
        if (finalConf < APPROVE_MIN_CONFIDENCE) {
            return veto(finalConf.toDouble(), "ثقة المحلّل بعد المراجعة $finalConf أقل من الحد $APPROVE_MIN_CONFIDENCE", notes)
        }
        if (notes.isEmpty()) notes.add("كل الفحوصات الأساسية سليمة")
        return AnalystReview(
            verdict = "APPROVE",
            confidence = finalConf,
            hardVeto = null,
            notes = notes.take(4)
        )
    }

    private fun veto(confidence: Double, reason: String, notes: List<String>): AnalystReview {
        val merged = listOf(reason) + notes
        return AnalystReview(
            verdict = "VETO",
            confidence = round(confidence).toInt().coerceIn(0, 100),
            hardVeto = reason,
            notes = merged.take(4)
        )
    }
}

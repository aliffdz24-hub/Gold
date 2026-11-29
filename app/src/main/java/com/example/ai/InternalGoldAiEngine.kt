package com.example.ai

import com.example.engine.Candle
import com.example.engine.LiveMarketSnapshot
import com.example.engine.MultiTimeframeSnapshot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% Free, on-device quantitative AI engine for GoldScalp Pro.
 * Operates completely locally using live MEXC market telemetry, technical indicators,
 * linear regression, order-flow CVD, and macroeconomic lexicon scoring — with zero
 * external API keys or cloud tokens.
 */
object InternalGoldAiEngine {

    fun analyzeDailyVolatility(
        stats: RoomVolatilityStats?,
        snapshot: LiveMarketSnapshot? = null,
        candles1m: List<Candle> = emptyList()
    ): DailyVolatilityReport {
        val currentPrice = snapshot?.price ?: stats?.closePrice ?: candles1m.lastOrNull()?.c
        val highP = stats?.highPrice ?: candles1m.maxOfOrNull { it.h } ?: currentPrice
        val lowP = stats?.lowPrice ?: candles1m.minOfOrNull { it.l } ?: currentPrice
        val openP = stats?.openPrice ?: candles1m.firstOrNull()?.o ?: currentPrice
        val rangeUsd = stats?.rangeUsd ?: if (highP != null && lowP != null) (highP - lowP).coerceAtLeast(0.0) else 0.0
        val rangePct = stats?.rangePercent ?: if (openP != null && openP > 0.0) (rangeUsd / openP) * 100.0 else 0.0
        val stdDevUsd = stats?.stdDevUsd ?: computeCandleStdDev(candles1m)
        val netChangePct = stats?.netChangePercent ?: if (openP != null && currentPrice != null && openP > 0.0) {
            ((currentPrice - openP) / openP) * 100.0
        } else 0.0
        val samples = max(stats?.sampleCount ?: 0, candles1m.size)

        val rating = when {
            currentPrice == null && samples == 0 -> "قيد التجميع (في انتظار بيانات السوق)"
            rangePct >= 1.8 || stdDevUsd >= 12.0 -> "تقلب مرتفع (High Volatility)"
            rangePct >= 0.7 || stdDevUsd >= 4.5 -> "تقلب متوسط (Moderate Volatility)"
            else -> "تقلب منخفض / نطاق عرضي (Low Volatility)"
        }

        // Weighted multi-factor sentiment score (0..100)
        var score = 50.0
        val driverNotes = ArrayList<String>()

        if (currentPrice != null && highP != null && lowP != null && highP > lowP) {
            val pos = ((currentPrice - lowP) / (highP - lowP)).coerceIn(0.0, 1.0)
            score += (pos - 0.5) * 32.0
            driverNotes.add("موضع السعر في النطاق ${(pos * 100).roundToInt()}%")
        }

        val momAdj = (netChangePct * 12.0).coerceIn(-18.0, 18.0)
        score += momAdj
        if (abs(netChangePct) >= 0.05) {
            driverNotes.add("تغير ${String.format(Locale.US, "%+.2f", netChangePct)}%")
        }

        snapshot?.rsi1m?.let { rsi ->
            val rsiAdj = ((rsi - 50.0) / 50.0) * 12.0
            score += rsiAdj.coerceIn(-12.0, 12.0)
            driverNotes.add("RSI=${String.format(Locale.US, "%.1f", rsi)}")
        }

        val buyPressure = snapshot?.flow?.buyPressureWindow ?: snapshot?.flow?.buyPressure
        if (buyPressure != null) {
            val flowAdj = ((buyPressure - 0.5) * 24.0).coerceIn(-12.0, 12.0)
            score += flowAdj
            driverNotes.add("سيولة شراء ${(buyPressure * 100).roundToInt()}%")
        }

        when (snapshot?.bias15) {
            "LONG" -> score += 6.0
            "SHORT" -> score -= 6.0
        }

        val finalScore = score.roundToInt().coerceIn(5, 95)
        val sentimentLabel = when {
            finalScore >= 72 -> "تفاؤل صاعد قوي (Strong Bullish)"
            finalScore >= 56 -> "ميل صاعد (Bullish)"
            finalScore <= 28 -> "ضغط بيعي قوي (Strong Bearish)"
            finalScore <= 44 -> "ميل هابط (Bearish)"
            else -> "حياد وترقب (Neutral)"
        }

        val driversSummary = if (driverNotes.isNotEmpty()) {
            "ذكاء داخلي · ${driverNotes.joinToString(" · ")}"
        } else {
            "ذكاء داخلي · جاري قراءة الشموع الحية من MEXC ($samples شمعة/نقطة)"
        }

        val summaryBody = if (currentPrice != null && highP != null && lowP != null) {
            val curStr = String.format(Locale.US, "%.2f", currentPrice)
            val rangeStr = String.format(Locale.US, "%.2f", rangeUsd)
            val pctStr = String.format(Locale.US, "%.2f", rangePct)
            val stdStr = String.format(Locale.US, "%.2f", stdDevUsd)
            val netStr = String.format(Locale.US, "%+.2f", netChangePct)
            val regimeAr = when (snapshot?.regime?.type) {
                "trend" -> "اتجاهي واضح (Trend)"
                "range" -> "تذبذب عرضي (Range)"
                "volatile" -> "تقلب حاد (Volatile)"
                "dead" -> "سيولة ضعيفة (Dead)"
                else -> "قيد التقييم"
            }
            "يعمل محرك الذكاء الاصطناعي الداخلي المجاني حالياً على $samples نقطة/شمعة لزوج XAU_USDT عند السعر $curStr. " +
                "بلغ المدى المسجل $$rangeStr ($pctStr%) بانحراف معياري $$stdStr وتغير صافي $netStr%. " +
                "سلوك السوق الحالي: $regimeAr مع مؤشر معنويات $finalScore/100."
        } else {
            "محرك الذكاء الاصطناعي الداخلي جاهز ومجاني بالكامل دون توكن — في انتظار استلام أول قراءة شموع حية من MEXC."
        }

        val vp = snapshot?.volumeProfile
        val keyLevels = buildString {
            if (lowP != null && highP != null) {
                append("الدعم القريب: ${String.format(Locale.US, "%.2f", lowP)} · المقاومة القريبة: ${String.format(Locale.US, "%.2f", highP)}")
            } else {
                append("الدعم والمقاومة: قيد الحساب من الشموع الحية")
            }
            if (vp != null) {
                append(" · نقطة التوازن POC: ${String.format(Locale.US, "%.2f", vp.poc)}")
            }
        }

        val riskGuidance = when {
            rangePct >= 1.8 || snapshot?.regime?.type == "volatile" ->
                "التذبذب مرتفع: يُفضّل الاعتماد فقط على صفقات تقييم 90%+ مع وقف خسارة محكم وتوزيع الخروج على الأهداف 1 و 2 و 3."
            snapshot?.regime?.type == "dead" ->
                "السيولة منخفضة حالياً: يُنصح بالانتظار حتى افتتاح جلسة لندن أو نيويورك قبل فتح مراكز سكالبينج."
            else ->
                "التقلب متوازن للسكالبينج: التزم بإدارة المخاطر وفلتر الجودة الصارم (90%+) مع تأمين الربح عند الهدف 1."
        }

        return DailyVolatilityReport(
            title = "التقرير اليومي لتقلبات الذهب — ذكاء اصطناعي داخلي",
            volatilityRating = rating,
            summaryBody = summaryBody,
            keyLevelsNote = keyLevels,
            riskGuidance = riskGuidance,
            isSampleResponse = false,
            sentimentScore = finalScore,
            sentimentLabel = sentimentLabel,
            sentimentDrivers = driversSummary
        )
    }

    fun predictTrend(
        input: RoomTrendSeriesInput?,
        snapshot: LiveMarketSnapshot? = null,
        candles1m: List<Candle> = emptyList(),
        multiTimeframe: MultiTimeframeSnapshot? = null
    ): TrendPredictionResult {
        val prices: List<Double> = when {
            input != null && input.sampledTimeline.size >= 2 -> input.sampledTimeline.map { it.price }
            candles1m.size >= 5 -> candles1m.takeLast(60).map { it.c }
            else -> emptyList()
        }

        val latest = input?.latestPrice ?: snapshot?.price ?: prices.lastOrNull()
        val earliest = input?.earliestPrice ?: prices.firstOrNull() ?: latest
        if (latest == null || earliest == null || prices.size < 2) {
            throw IllegalStateException("في انتظار تجميع قراءات أو شموع MEXC كافية لتشغيل التنبؤ الداخلي بالاتجاه.")
        }

        val slopePct = linearRegressionSlopePercent(prices)
        val smaSpread = input?.smaSpreadUsd ?: run {
            val s10 = prices.takeLast(minOf(10, prices.size)).average()
            val s40 = prices.takeLast(minOf(40, prices.size)).average()
            s10 - s40
        }
        val recentChangePct = input?.recentHalfChangePercent
            ?: if (prices.size >= 4) {
                val mid = prices[prices.size / 2]
                if (mid > 0.0) ((latest - mid) / mid) * 100.0 else 0.0
            } else 0.0

        var bullPoints = 0.0
        var bearPoints = 0.0
        val catalysts = ArrayList<String>()

        if (slopePct > 0.015) {
            bullPoints += 26.0
            catalysts.add("انحدار خطي صاعد")
        } else if (slopePct < -0.015) {
            bearPoints += 26.0
            catalysts.add("انحدار خطي هابط")
        }

        if (smaSpread > 0.35) {
            bullPoints += 20.0
            catalysts.add("المتوسط السريع أعلى من البطيء (+${String.format(Locale.US, "%.2f", smaSpread)})")
        } else if (smaSpread < -0.35) {
            bearPoints += 20.0
            catalysts.add("المتوسط السريع أسفل البطيء (${String.format(Locale.US, "%.2f", smaSpread)})")
        }

        if (recentChangePct > 0.04) bullPoints += 14.0
        else if (recentChangePct < -0.04) bearPoints += 14.0

        snapshot?.rsi1m?.let { rsi ->
            when {
                rsi >= 55.0 -> bullPoints += 12.0
                rsi <= 45.0 -> bearPoints += 12.0
            }
        }

        when (snapshot?.bias15) {
            "LONG" -> {
                bullPoints += 14.0
                catalysts.add("انحياز 15m صاعد")
            }
            "SHORT" -> {
                bearPoints += 14.0
                catalysts.add("انحياز 15m هابط")
            }
        }

        val buyP = snapshot?.flow?.buyPressureWindow ?: snapshot?.flow?.buyPressure
        if (buyP != null) {
            if (buyP >= 0.56) {
                bullPoints += 14.0
                catalysts.add("تفوق سيولة الشراء (${(buyP * 100).roundToInt()}%)")
            } else if (buyP <= 0.44) {
                bearPoints += 14.0
                catalysts.add("ضغط سيولة البيع (${((1.0 - buyP) * 100).roundToInt()}%)")
            }
        }

        multiTimeframe?.let { mtf ->
            if (mtf.overallBias == "BULLISH") bullPoints += 10.0
            else if (mtf.overallBias == "BEARISH") bearPoints += 10.0
        }

        val netDiff = bullPoints - bearPoints
        val direction = when {
            netDiff >= 12.0 -> TrendDirection.BULLISH
            netDiff <= -12.0 -> TrendDirection.BEARISH
            else -> TrendDirection.NEUTRAL
        }

        val confidence = (52 + abs(netDiff).roundToInt()).coerceIn(52, 95)
        val minP = input?.minPrice ?: prices.minOrNull() ?: latest
        val maxP = input?.maxPrice ?: prices.maxOrNull() ?: latest
        val atr = snapshot?.atr1m ?: max(1.2, (maxP - minP) * 0.18)
        val vp = snapshot?.volumeProfile
        val support = vp?.valPrice?.takeIf { it <= latest } ?: min(minP, latest - atr * 1.4)
        val resistance = vp?.vah?.takeIf { it >= latest } ?: max(maxP, latest + atr * 1.4)

        val catalystText = catalysts.firstOrNull() ?: "توازن الزخم قصير المدى حول المتوسط"
        val sampleUsed = max(input?.sampleCount ?: 0, prices.size)
        val directionLabel = "${direction.labelAr} (${direction.tagEn})"
        val rationale = buildString {
            append("تم التحليل بالذكاء الاصطناعي الداخلي عبر الانحدار الخطي وتقاطع المتوسطات على $sampleUsed نقطة/شمعة حية: ")
            append("الميل السعري ${String.format(Locale.US, "%+.3f", slopePct)}% ")
            append("وفارق المتوسطات ${String.format(Locale.US, "%+.2f", smaSpread)}$. ")
            if (direction == TrendDirection.BULLISH) {
                append("الزخم وتدفق السيولة يدعمان استمرار الصعود نحو ${String.format(Locale.US, "%.2f", resistance)} بشرط الحفاظ على دعم ${String.format(Locale.US, "%.2f", support)}.")
            } else if (direction == TrendDirection.BEARISH) {
                append("الضغط البيعي يرجح اختبار الدعم القريب ${String.format(Locale.US, "%.2f", support)} ما لم يستعد السعر مقاومة ${String.format(Locale.US, "%.2f", resistance)}.")
            } else {
                append("السعر يتحرك في نطاق توازن ضيق بين ${String.format(Locale.US, "%.2f", support)} و ${String.format(Locale.US, "%.2f", resistance)} بانتظار كسر واضح.")
            }
        }

        return TrendPredictionResult(
            direction = direction,
            directionLabel = directionLabel,
            confidencePercent = confidence,
            horizonLabel = "قصير المدى (15m – 1h) · داخلي",
            projectedSupport = minOf(support, resistance),
            projectedResistance = maxOf(support, resistance),
            keyCatalyst = catalystText,
            rationale = rationale,
            sampleCountUsed = sampleUsed
        )
    }

    fun analyzeMarketNewsLocally(
        symbol: String,
        currentPrice: Double?,
        headlines: List<RawFinancialHeadline>
    ): MarketNewsDigest {
        var bullCount = 0
        var bearCount = 0

        val items = headlines.map { h ->
            val lower = h.title.lowercase(Locale.US)
            val bullHits = BULLISH_GOLD_KEYWORDS.count { lower.contains(it) }
            val bearHits = BEARISH_GOLD_KEYWORDS.count { lower.contains(it) }
            val impact = when {
                bullHits > bearHits -> {
                    bullCount++
                    NewsGoldImpact.BULLISH
                }
                bearHits > bullHits -> {
                    bearCount++
                    NewsGoldImpact.BEARISH
                }
                else -> NewsGoldImpact.NEUTRAL
            }
            val strength = when {
                HIGH_IMPACT_KEYWORDS.any { lower.contains(it) } || abs(bullHits - bearHits) >= 2 -> "HIGH"
                bullHits + bearHits >= 1 -> "MEDIUM"
                else -> "LOW"
            }
            val arabicTitle = buildArabicHeadlineSummary(h.title, impact)
            val note = when (impact) {
                NewsGoldImpact.BULLISH ->
                    "يدعم ضعف الدولار أو الطلب على الملاذ الآمن صعود $symbol" +
                        (currentPrice?.let { " فوق ${String.format(Locale.US, "%.2f", it)}." } ?: ".")
                NewsGoldImpact.BEARISH ->
                    "قوة الدولار أو ارتفاع العوائد قد تضغط مؤقتاً على $symbol" +
                        (currentPrice?.let { " قرب ${String.format(Locale.US, "%.2f", it)}." } ?: ".")
                NewsGoldImpact.NEUTRAL ->
                    "تأثير متوازن يترقب سيولة الجلسات الرئيسية وتأكيد الشموع على $symbol."
            }

            MarketNewsItem(
                id = "rss_${h.id}_${h.url.hashCode()}",
                title = arabicTitle,
                originalTitle = h.title,
                source = h.source,
                publishedAt = h.publishedAt,
                url = h.url,
                xauImpact = impact,
                impactStrength = strength,
                priceContextNote = note
            )
        }

        val overallBias = when {
            bullCount > bearCount -> NewsGoldImpact.BULLISH
            bearCount > bullCount -> NewsGoldImpact.BEARISH
            else -> NewsGoldImpact.NEUTRAL
        }

        val macroSummary = when (overallBias) {
            NewsGoldImpact.BULLISH ->
                "تصنيف الذكاء الاصطناعي الداخلي يرجّح ميلاً إيجابياً للذهب (${bullCount} أخبار داعمة مقابل ${bearCount} ضاغطة) — راقب فرص الشراء عالية التقييم (90%+)."
            NewsGoldImpact.BEARISH ->
                "تصنيف الذكاء الاصطناعي الداخلي يرصد ضغطاً من أخبار الدولار والعوائد (${bearCount} أخبار ضاغطة مقابل ${bullCount} داعمة) — راقب مناطق البيع أو كسر الدعوم."
            NewsGoldImpact.NEUTRAL ->
                "الأخبار المالية متوازنة حالياً (${items.size} عناوين حية) دون محفز أحادي حاد؛ الأولوية للبنية السعرية وتدفق الأوامر CVD."
        }

        return MarketNewsDigest(
            symbol = symbol,
            sourcePipeline = "ذكاء اصطناعي داخلي + أخبار حية (بدون توكن)",
            macroContextSummary = macroSummary,
            overallBias = overallBias,
            items = items
        )
    }

    fun generateCoachReply(
        userQuestion: String,
        marketContextBlock: String,
        snapshot: LiveMarketSnapshot?,
        multiTimeframe: MultiTimeframeSnapshot?
    ): String {
        val q = userQuestion.lowercase(Locale.US)
        val price = snapshot?.price
        val rsi = snapshot?.rsi1m
        val atr = snapshot?.atr1m ?: 2.0
        val vp = snapshot?.volumeProfile
        val flow = snapshot?.flow
        val buyPct = (flow?.buyPressureWindow ?: flow?.buyPressure)?.let { (it * 100.0).roundToInt() }
        val regime = snapshot?.regime?.type ?: "غير محدد"
        val bias15 = snapshot?.bias15 ?: "محايد"
        val mtfSummary = multiTimeframe?.let { "${it.overallBias} (${it.confluenceScore}%)" } ?: "قيد الحساب"

        return buildString {
            appendLine("🤖 تحليل الذكاء الاصطناعي الداخلي (مجاني · محلي 100%):")
            if (price != null) {
                appendLine("• السعر المباشر (${snapshot.symbol}): ${String.format(Locale.US, "%.2f", price)} | الجلسة: ${snapshot.session?.name ?: "—"}")
            }

            when {
                q.contains("دعم") || q.contains("مقاوم") || q.contains("support") || q.contains("resistance") -> {
                    val support = vp?.valPrice ?: price?.let { it - atr * 2.0 }
                    val poc = vp?.poc ?: price
                    val res = vp?.vah ?: price?.let { it + atr * 2.0 }
                    appendLine("• أقرب دعم فوري (VAL): ${support?.let { String.format(Locale.US, "%.2f", it) } ?: "—"}")
                    appendLine("• نقطة توازن السيولة (POC): ${poc?.let { String.format(Locale.US, "%.2f", it) } ?: "—"}")
                    appendLine("• أقرب مقاومة فورية (VAH): ${res?.let { String.format(Locale.US, "%.2f", it) } ?: "—"}")
                    append("• التوصية: انتظر ارتداداً مؤكداً مع CVD قوي وتقييم ≥ 90% قبل الدخول.")
                }

                q.contains("مخاطر") || q.contains("وقف") || q.contains("ربح") || q.contains("risk") || q.contains("sl") -> {
                    val slDist = max(1.5, atr * 1.4)
                    appendLine("• مسافة وقف الخسارة المقترحة وفق ATR الحالي (${String.format(Locale.US, "%.2f", atr)}): ±${String.format(Locale.US, "%.2f", slDist)} دولار.")
                    if (price != null) {
                        appendLine("• مثال شراء: دخول ${String.format(Locale.US, "%.2f", price)} | وقف ${String.format(Locale.US, "%.2f", price - slDist)} | هدف 1: ${String.format(Locale.US, "%.2f", price + slDist * 1.5)} | هدف 2: ${String.format(Locale.US, "%.2f", price + slDist * 2.0)} | هدف 3: ${String.format(Locale.US, "%.2f", price + slDist * 3.0)}")
                    }
                    append("• قاعدة الانضباط: التزم بحد مخاطرة 0.5%–1% لكل صفقة، وانقل الوقف لنقطة الدخول بعد تحقق أخذ ربح 1.")
                }

                q.contains("cvd") || q.contains("تدفق") || q.contains("سيول") || q.contains("أوامر") -> {
                    val cvdStr = flow?.cvd?.let { String.format(Locale.US, "%.1f", it) } ?: "0"
                    val deltaStr = flow?.lastDelta?.let { String.format(Locale.US, "%.1f", it) } ?: "0"
                    appendLine("• CVD التراكمي: $cvdStr | دلتا آخر دقيقة: $deltaStr")
                    appendLine("• ضغط الشراء (30د): ${buyPct?.let { "$it%" } ?: "قيد الجمع"}")
                    val flowAdvice = when {
                        buyPct != null && buyPct >= 60 -> "سيولة شرائية واضحة تدعم صفقات LONG المتوافقة مع 15m."
                        buyPct != null && buyPct <= 40 -> "سيولة بيعية مسيطرة تدعم صفقات SHORT المتوافقة مع 15m."
                        else -> "التدفق متعادل حالياً — لا تتعجل حتى يظهر اختلال واضح (>60% أو <40%)."
                    }
                    append("• الخلاصة: $flowAdvice")
                }

                else -> {
                    appendLine("• نظام السوق (Regime): $regime | انحياز 15m: $bias15 | توافق الأطر: $mtfSummary")
                    appendLine("• مؤشر RSI(1m): ${rsi?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} | ضغط الشراء: ${buyPct?.let { "$it%" } ?: "—"}")
                    if (marketContextBlock.isNotBlank()) {
                        val firstLine = marketContextBlock.lines().firstOrNull { it.contains("RSI") || it.contains("توافق") }
                        if (!firstLine.isNullOrBlank()) appendLine("• قراءة الشموع: $firstLine")
                    }
                    append("• تذكير المحرك: فلتر الصفقات مضبوط على ≥ 90% فقط لتصفية الصفقات العشوائية وإرسال أفضل الفرص بالعربي إلى تيليجرام مع أخذ ربح 1/2/3.")
                }
            }
        }
    }

    private fun linearRegressionSlopePercent(values: List<Double>): Double {
        val n = values.size
        if (n < 2) return 0.0
        val meanX = (n - 1) / 2.0
        val meanY = values.average()
        if (meanY <= 0.0) return 0.0
        var num = 0.0
        var den = 0.0
        for (i in 0 until n) {
            val dx = i - meanX
            num += dx * (values[i] - meanY)
            den += dx * dx
        }
        if (den <= 0.0) return 0.0
        val slopePerStep = num / den
        return ((slopePerStep * (n - 1)) / meanY) * 100.0
    }

    private fun computeCandleStdDev(candles: List<Candle>): Double {
        if (candles.size < 2) return 0.0
        val closes = candles.map { it.c }
        val mean = closes.average()
        val variance = closes.sumOf { (it - mean) * (it - mean) } / closes.size.toDouble()
        return kotlin.math.sqrt(variance)
    }

    private fun buildArabicHeadlineSummary(rawTitle: String, impact: NewsGoldImpact): String {
        val clean = rawTitle.substringBeforeLast(" - ").trim().ifBlank { rawTitle }
        val prefix = when (impact) {
            NewsGoldImpact.BULLISH -> "📈 داعم للذهب:"
            NewsGoldImpact.BEARISH -> "📉 ضاغط على الذهب:"
            NewsGoldImpact.NEUTRAL -> "📰 متابعة سوق:"
        }
        return "$prefix $clean"
    }

    private val BULLISH_GOLD_KEYWORDS = listOf(
        "rate cut", "cuts rate", "dovish", "yields fall", "yields drop", "yields ease",
        "dollar falls", "dollar drops", "weak dollar", "usd dips", "safe haven",
        "safe-haven", "central bank", "geopolitical", "inflation cools", "gold rises",
        "gold climbs", "gold gains", "gold rallies", "gold surges", "xauusd rallies",
        "stimulus", "recession fears", "unemployment rises"
    )

    private val BEARISH_GOLD_KEYWORDS = listOf(
        "rate hike", "hawkish", "yields rise", "yields surge", "yields jump",
        "dollar rises", "dollar surges", "strong dollar", "usd rallies", "gold falls",
        "gold drops", "gold slips", "gold retreats", "profit taking", "strong payrolls",
        "hot inflation", "higher for longer", "fed holds", "treasury yields climb"
    )

    private val HIGH_IMPACT_KEYWORDS = listOf(
        "fed", "fomc", "powell", "cpi", "inflation", "nfp", "payrolls", "interest rate",
        "treasury", "central bank", "gold"
    )
}

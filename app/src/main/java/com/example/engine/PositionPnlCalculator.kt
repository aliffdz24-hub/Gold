package com.example.engine

import kotlin.math.abs

enum class TradeSide {
    LONG,
    SHORT
}

enum class PositionSizeUnit {
    XAU_OUNCE,
    USDT_NOTIONAL
}

data class PnlCalculationInput(
    val side: TradeSide,
    val entryPrice: Double,
    val targetExitPrice: Double,
    val stopLossPrice: Double? = null,
    val positionSize: Double,
    val sizeUnit: PositionSizeUnit = PositionSizeUnit.XAU_OUNCE,
    val leverage: Int = 1,
    val takerFeePercent: Double = 0.0
)

data class PnlCalculationResult(
    val quantityXau: Double,
    val notionalEntryUsdt: Double,
    val marginRequiredUsdt: Double,
    val priceDelta: Double,
    val priceDeltaPercent: Double,
    val grossPnlUsdt: Double,
    val estimatedFeesUsdt: Double,
    val netPnlUsdt: Double,
    val roiOnMarginPercent: Double,
    val stopLossPnlUsdt: Double?,
    val riskRewardRatio: Double?,
    val breakEvenExitPrice: Double
)

object PositionPnlCalculator {

    fun calculate(input: PnlCalculationInput): PnlCalculationResult? {
        if (!input.entryPrice.isFinite() || input.entryPrice <= 0.0) return null
        if (!input.targetExitPrice.isFinite() || input.targetExitPrice <= 0.0) return null
        if (!input.positionSize.isFinite() || input.positionSize <= 0.0) return null

        val safeLeverage = input.leverage.coerceIn(1, 200)
        val feeRate = (input.takerFeePercent.coerceIn(0.0, 5.0)) / 100.0

        val quantityXau = when (input.sizeUnit) {
            PositionSizeUnit.XAU_OUNCE -> input.positionSize
            PositionSizeUnit.USDT_NOTIONAL -> input.positionSize / input.entryPrice
        }
        val notionalEntry = quantityXau * input.entryPrice
        val notionalExit = quantityXau * input.targetExitPrice
        val marginRequired = notionalEntry / safeLeverage.toDouble()

        val signedMove = when (input.side) {
            TradeSide.LONG -> input.targetExitPrice - input.entryPrice
            TradeSide.SHORT -> input.entryPrice - input.targetExitPrice
        }
        val movePct = (signedMove / input.entryPrice) * 100.0
        val grossPnl = signedMove * quantityXau
        val fees = (notionalEntry + notionalExit) * feeRate
        val netPnl = grossPnl - fees
        val roiPct = if (marginRequired > 0.0) (netPnl / marginRequired) * 100.0 else 0.0

        val stopLossPnl = input.stopLossPrice
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { sl ->
                val slMove = when (input.side) {
                    TradeSide.LONG -> sl - input.entryPrice
                    TradeSide.SHORT -> input.entryPrice - sl
                }
                val slFees = (notionalEntry + quantityXau * sl) * feeRate
                (slMove * quantityXau) - slFees
            }

        val riskReward = if (stopLossPnl != null && stopLossPnl < 0.0 && netPnl > 0.0) {
            netPnl / abs(stopLossPnl)
        } else {
            null
        }

        val breakEvenDelta = input.entryPrice * (feeRate * 2.0)
        val breakEvenExit = when (input.side) {
            TradeSide.LONG -> input.entryPrice + breakEvenDelta
            TradeSide.SHORT -> (input.entryPrice - breakEvenDelta).coerceAtLeast(0.0)
        }

        return PnlCalculationResult(
            quantityXau = quantityXau,
            notionalEntryUsdt = notionalEntry,
            marginRequiredUsdt = marginRequired,
            priceDelta = signedMove,
            priceDeltaPercent = movePct,
            grossPnlUsdt = grossPnl,
            estimatedFeesUsdt = fees,
            netPnlUsdt = netPnl,
            roiOnMarginPercent = roiPct,
            stopLossPnlUsdt = stopLossPnl,
            riskRewardRatio = riskReward,
            breakEvenExitPrice = breakEvenExit
        )
    }
}

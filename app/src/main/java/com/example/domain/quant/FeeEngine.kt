package com.example.domain.quant

import com.example.data.model.FeeBreakdown
import com.example.data.model.FeeSource
import com.example.data.model.MarketSnapshot
import com.example.data.model.OrderType
import com.example.data.model.RiskProfileDoc
import kotlin.math.abs
import kotlin.math.max

/**
 * Mandatory pre-trade & post-trade Fee Engine.
 * Calculates entry maker/taker fee, exit fee, expected slippage, spread cost,
 * and futures funding cost before permitting any order.
 */
class FeeEngine {

    fun estimateTradeCosts(
        snapshot: MarketSnapshot,
        notionalUsdt: Double,
        entryOrderType: OrderType,
        exitOrderType: OrderType,
        isFutures: Boolean,
        estimatedHoldingMinutes: Int,
        riskProfile: RiskProfileDoc,
        exchangeMakerBps: Double? = null,
        exchangeTakerBps: Double? = null
    ): FeeBreakdown {
        val usingAccountSchedule = exchangeMakerBps != null && exchangeTakerBps != null
        val makerBps = exchangeMakerBps ?: riskProfile.estimatedMakerFeeBps
        val takerBps = exchangeTakerBps ?: riskProfile.estimatedTakerFeeBps
        val feeSource = if (usingAccountSchedule) FeeSource.EXCHANGE_ACCOUNT else FeeSource.ESTIMATED

        val entryRate = (if (entryOrderType == OrderType.LIMIT) makerBps else takerBps) / 10_000.0
        val exitRate = (if (exitOrderType == OrderType.LIMIT) makerBps else takerBps) / 10_000.0

        val entryFee = notionalUsdt * entryRate
        val exitFee = notionalUsdt * exitRate

        val spreadCost = if (entryOrderType == OrderType.MARKET) {
            notionalUsdt * (snapshot.spreadBps / 10_000.0)
        } else {
            notionalUsdt * (snapshot.spreadBps * 0.15 / 10_000.0)
        }

        val depthFactor = if (snapshot.orderBookDepthUsdt > 0.0) {
            (notionalUsdt / snapshot.orderBookDepthUsdt).coerceIn(0.0, 0.02)
        } else {
            0.0025
        }
        val slippageRate = if (entryOrderType == OrderType.MARKET) {
            max(0.0002, depthFactor * 0.5)
        } else {
            0.00005
        }
        val expectedSlippage = notionalUsdt * slippageRate

        // Futures 8-hour funding cycle pro-rated by holding horizon
        val fundingCost = if (isFutures) {
            val fundingFraction = (estimatedHoldingMinutes.toDouble() / 480.0).coerceAtLeast(0.05)
            notionalUsdt * abs(snapshot.fundingRate) * fundingFraction
        } else {
            0.0
        }

        val totalCost = entryFee + exitFee + expectedSlippage + spreadCost + fundingCost

        return FeeBreakdown(
            entryFeeUsdt = entryFee,
            exitFeeUsdt = exitFee,
            expectedSlippageUsdt = expectedSlippage,
            spreadCostUsdt = spreadCost,
            fundingCostUsdt = fundingCost,
            totalCostUsdt = totalCost,
            makerFeeBps = makerBps,
            takerFeeBps = takerBps,
            feeSource = feeSource
        )
    }

    fun isNetExpectancySufficient(
        entryPrice: Double,
        takeProfit: Double,
        stopLoss: Double,
        notionalUsdt: Double,
        feeBreakdown: FeeBreakdown,
        minNetRewardToRisk: Double = 1.4
    ): Boolean {
        if (entryPrice <= 0.0 || notionalUsdt <= 0.0) return false
        val rewardPct = abs(takeProfit - entryPrice) / entryPrice
        val riskPct = abs(entryPrice - stopLoss) / entryPrice
        if (riskPct <= 0.0) return false

        val grossRewardUsdt = notionalUsdt * rewardPct
        val grossRiskUsdt = notionalUsdt * riskPct
        val netRewardUsdt = grossRewardUsdt - feeBreakdown.totalCostUsdt
        val netRiskUsdt = grossRiskUsdt + feeBreakdown.totalCostUsdt

        return netRewardUsdt > 0.0 && (netRewardUsdt / netRiskUsdt) >= minNetRewardToRisk
    }
}

package com.example.domain.quant

import com.example.data.model.FeeBreakdown
import com.example.data.model.MarketSnapshot
import com.example.data.model.OperatingMode
import com.example.data.model.RiskCheckResult
import com.example.data.model.RiskProfileDoc
import com.example.data.model.SignalDirection
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import kotlin.math.abs
import kotlin.math.floor

data class CircuitBreakerStatus(
    val shouldAutoPause: Boolean,
    val reason: String? = null,
    val dailyLossPctUsed: Double = 0.0,
    val consecutiveLosses: Int = 0
)

/**
 * Independent Risk Engine with final authority over trade execution.
 * Initial Demo defaults: 1x futures leverage, 0.25% risk/trade, max 2 open positions,
 * max 2% daily loss, max 3 consecutive losses, mandatory stop loss, emergency STOP.
 */
class RiskEngine {

    fun evaluateAccountCircuitBreakers(
        snapshots: List<MarketSnapshot>,
        operatingMode: OperatingMode,
        riskProfile: RiskProfileDoc,
        equityUsdt: Double,
        ledgerTrades: List<TradeRecordDoc>,
        credentialsConfiguredForMode: Boolean,
        liveSafetyConfirmed: Boolean
    ): CircuitBreakerStatus {
        val closedTrades = ledgerTrades.filter { it.safeStatus() == TradeStatus.CLOSED }
        val dailyPnl = computeTodayNetPnl(closedTrades)
        val dailyLossPctUsed = if (equityUsdt > 0.0 && dailyPnl < 0.0) {
            (abs(dailyPnl) / equityUsdt) * 100.0
        } else 0.0
        val consecutiveLosses = computeConsecutiveLosses(closedTrades)

        val pauseReason = when {
            riskProfile.emergencyStopActive ->
                "Global Emergency STOP is active."
            operatingMode != OperatingMode.PAPER && !credentialsConfiguredForMode ->
                "Missing encrypted API credentials for ${operatingMode.label}."
            operatingMode.isLive && (!riskProfile.liveTradingEnabled || !liveSafetyConfirmed) ->
                "Live safety lock or IP/withdrawal checklist incomplete."
            snapshots.isEmpty() || snapshots.all { it.isStale } ->
                "Market data feeds are stale or unreachable."
            snapshots.none { !it.isStale && it.spreadBps <= riskProfile.maxSpreadBps && it.volume24hUsdt >= riskProfile.minLiquidityUsdt } ->
                "Abnormal spreads (>${riskProfile.maxSpreadBps} bps) or low liquidity across all monitored pairs."
            dailyLossPctUsed >= riskProfile.maxDailyLossPct ->
                "Daily loss circuit breaker reached (${"%.2f".format(dailyLossPctUsed)}% / ${riskProfile.maxDailyLossPct}%)."
            consecutiveLosses >= riskProfile.maxConsecutiveLosses ->
                "Consecutive-loss cooldown triggered ($consecutiveLosses / ${riskProfile.maxConsecutiveLosses} losses)."
            else -> null
        }

        return CircuitBreakerStatus(
            shouldAutoPause = pauseReason != null,
            reason = pauseReason,
            dailyLossPctUsed = dailyLossPctUsed,
            consecutiveLosses = consecutiveLosses
        )
    }

    fun evaluateTradeProposal(
        snapshot: MarketSnapshot,
        direction: SignalDirection,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit: Double,
        operatingMode: OperatingMode,
        riskProfile: RiskProfileDoc,
        equityUsdt: Double,
        ledgerTrades: List<TradeRecordDoc>,
        feeEngine: FeeEngine,
        feeBreakdownPreview: FeeBreakdown,
        stepSize: Double = 0.001,
        minNotionalUsdt: Double = 10.0,
        liveUnlockConfirmed: Boolean = false,
        liveCredentialsConfigured: Boolean = false,
        liveSecurityChecklistConfirmed: Boolean = false,
        isAutoScalp: Boolean = false,
        demoTradesCompleted: Int = 0,
        maxSlippageBps: Double = 100.0,
        minNetRewardToRisk: Double = 1.4
    ): RiskCheckResult {
        val reasons = mutableListOf<String>()
        val openTrades = ledgerTrades.filter { it.safeStatus() == TradeStatus.OPEN }
        val closedTrades = ledgerTrades.filter { it.safeStatus() == TradeStatus.CLOSED }

        val dailyPnl = computeTodayNetPnl(closedTrades)
        val dailyLossPctUsed = if (equityUsdt > 0.0 && dailyPnl < 0.0) {
            (abs(dailyPnl) / equityUsdt) * 100.0
        } else 0.0

        val consecutiveLosses = computeConsecutiveLosses(closedTrades)

        if (operatingMode.isLive) {
            if (!riskProfile.liveTradingEnabled || !liveUnlockConfirmed) {
                reasons.add("Live Trading is locked. Enable the Account Live Mode confirmation toggle first.")
            }
            if (!liveCredentialsConfigured) {
                reasons.add("Live API credentials missing for ${operatingMode.label}. Demo keys cannot be used in Live mode.")
            }
            if (!liveSecurityChecklistConfirmed) {
                reasons.add("Live API safety checklist incomplete: confirm IP restrictions and withdrawals disabled in API Settings.")
            }
            if (!riskProfile.mandatoryStopLoss) {
                reasons.add("Mandatory stop loss cannot be disabled in Live Trading mode.")
            }
            if (isAutoScalp && demoTradesCompleted < 100) {
                reasons.add("Live Auto-Scalping requires 100+ verified Demo trades ($demoTradesCompleted/100 completed).")
            }
        }
        if (riskProfile.emergencyStopActive) {
            reasons.add("Global Emergency STOP is active.")
        }
        if (direction == SignalDirection.NO_TRADE) {
            reasons.add("Signal direction is NO_TRADE.")
        }
        if (!operatingMode.isFutures && direction == SignalDirection.SHORT) {
            reasons.add("Spot mode cannot open SHORT positions.")
        }
        if (snapshot.isStale) {
            reasons.add("Stale/unhealthy market feed: ${snapshot.staleReason ?: "stale quote"}")
        }
        if (snapshot.spreadBps > riskProfile.maxSpreadBps) {
            reasons.add("Spread ${"%.1f".format(snapshot.spreadBps)} bps exceeds limit ${riskProfile.maxSpreadBps} bps.")
        }
        if (snapshot.volume24hUsdt < riskProfile.minLiquidityUsdt) {
            reasons.add("24h liquidity $${"%.0f".format(snapshot.volume24hUsdt)} below minimum $${"%.0f".format(riskProfile.minLiquidityUsdt)}.")
        }
        if ((riskProfile.mandatoryStopLoss || operatingMode.isLive) && stopLoss <= 0.0) {
            reasons.add("Mandatory stop loss missing.")
        }
        if (entryPrice <= 0.0 || abs(entryPrice - stopLoss) <= 0.0) {
            reasons.add("Invalid entry or zero stop distance.")
        }
        if (direction == SignalDirection.LONG && (stopLoss >= entryPrice || takeProfit <= entryPrice)) {
            reasons.add("LONG order requires SL < Entry < TP.")
        }
        if (direction == SignalDirection.SHORT && (stopLoss <= entryPrice || takeProfit >= entryPrice)) {
            reasons.add("SHORT order requires TP < Entry < SL.")
        }
        if (openTrades.size >= riskProfile.maxSimultaneousPositions) {
            reasons.add("Max simultaneous positions reached (${openTrades.size}/${riskProfile.maxSimultaneousPositions}).")
        }
        if (openTrades.any { it.symbol == snapshot.symbol }) {
            reasons.add("Duplicate symbol guard: position already open for ${snapshot.symbol}.")
        }
        if (dailyLossPctUsed >= riskProfile.maxDailyLossPct) {
            reasons.add("Daily loss circuit breaker tripped (${"%.2f".format(dailyLossPctUsed)}% / ${riskProfile.maxDailyLossPct}%).")
        }
        if (consecutiveLosses >= riskProfile.maxConsecutiveLosses) {
            reasons.add("Max consecutive losses reached ($consecutiveLosses/${riskProfile.maxConsecutiveLosses}).")
        }
        if (equityUsdt <= minNotionalUsdt) {
            reasons.add("Available equity ($${"%.2f".format(equityUsdt)}) below minimum order notional.")
        }

        val riskAmountUsdt = equityUsdt * (riskProfile.riskPerTradePct / 100.0)
        val stopPct = if (entryPrice > 0.0) abs(entryPrice - stopLoss) / entryPrice else 0.0
        val rawNotional = if (stopPct > 0.0) riskAmountUsdt / stopPct else 0.0

        // Never increase leverage to recover losses; clamp by configured leverage & available equity
        val effectiveLeverage = if (operatingMode.isFutures) riskProfile.futuresLeverage.coerceIn(1, 5) else 1
        val maxNotionalByBalance = equityUsdt * effectiveLeverage * 0.90
        val boundedNotional = rawNotional.coerceAtMost(maxNotionalByBalance)

        val rawQty = if (entryPrice > 0.0) boundedNotional / entryPrice else 0.0
        val roundedQty = if (stepSize > 0.0) floor(rawQty / stepSize) * stepSize else rawQty
        val finalNotional = roundedQty * entryPrice

        if (finalNotional < minNotionalUsdt) {
            reasons.add("Sized notional $${"%.2f".format(finalNotional)} below exchange minNotional $${"%.2f".format(minNotionalUsdt)}.")
        }

        if (finalNotional > 0.0) {
            val slipBps = (feeBreakdownPreview.expectedSlippageUsdt / finalNotional.coerceAtLeast(1.0)) * 10_000.0
            if (slipBps > maxSlippageBps) {
                reasons.add("Expected slippage ${"%.1f".format(slipBps)} bps exceeds cap ${"%.1f".format(maxSlippageBps)} bps.")
            }
            if (!feeEngine.isNetExpectancySufficient(
                    entryPrice = entryPrice,
                    takeProfit = takeProfit,
                    stopLoss = stopLoss,
                    notionalUsdt = finalNotional,
                    feeBreakdown = feeBreakdownPreview,
                    minNetRewardToRisk = minNetRewardToRisk
                )
            ) {
                reasons.add("Post-fee net reward-to-risk is below ${"%.2f".format(minNetRewardToRisk)} safety threshold.")
            }
        }

        return RiskCheckResult(
            approved = reasons.isEmpty(),
            rejectionReasons = reasons,
            computedQuantity = roundedQty.coerceAtLeast(0.0),
            riskAmountUsdt = riskAmountUsdt,
            notionalUsdt = finalNotional,
            dailyLossPctUsed = dailyLossPctUsed,
            consecutiveLosses = consecutiveLosses,
            activePositionCount = openTrades.size
        )
    }

    private fun computeTodayNetPnl(closedTrades: List<TradeRecordDoc>): Double {
        val oneDayAgoMs = System.currentTimeMillis() - 86_400_000L
        return closedTrades
            .filter { (it.closedAt?.toDate()?.time ?: it.updatedAt?.toDate()?.time ?: 0L) >= oneDayAgoMs }
            .sumOf { it.netPnl }
    }

    private fun computeConsecutiveLosses(closedTrades: List<TradeRecordDoc>): Int {
        val ordered = closedTrades.sortedByDescending {
            it.closedAt?.toDate()?.time ?: it.updatedAt?.toDate()?.time ?: 0L
        }
        var streak = 0
        for (t in ordered) {
            if (t.netPnl < 0.0) streak++ else break
        }
        return streak
    }
}

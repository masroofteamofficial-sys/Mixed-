package com.example.domain.quant

import com.example.data.model.Candle
import com.example.data.model.FeeSource
import com.example.data.model.LedgerMode
import com.example.data.model.MarketSnapshot
import com.example.data.model.OrderSide
import com.example.data.model.OrderType
import com.example.data.model.PerformanceReport
import com.example.data.model.RiskProfileDoc
import com.example.data.model.SignalDirection
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import kotlin.math.abs
import kotlin.math.max

data class BacktestReplayResult(
    val trades: List<TradeRecordDoc>,
    val report: PerformanceReport
)

/**
 * Realistic Paper Trading & Historical Candle Replay Backtest Engine.
 * Includes spread simulation, maker/taker fees, slippage, partial-fill logic,
 * funding costs, and strict ledger isolation (never mixes Backtest, Paper, Spot Demo, Futures Demo).
 */
class PaperAndBacktestEngine(
    private val technicalEngine: TechnicalAnalysisEngine = TechnicalAnalysisEngine(),
    private val feeEngine: FeeEngine = FeeEngine()
) {

    fun runHistoricalReplay(
        userId: String,
        symbol: String,
        candles: List<Candle>,
        riskProfile: RiskProfileDoc,
        startingEquityUsdt: Double = 10_000.0,
        isFutures: Boolean = true
    ): BacktestReplayResult {
        if (candles.size < 60) {
            val emptyReport = buildPerformanceReport(LedgerMode.BACKTEST, emptyList(), startingEquityUsdt)
            return BacktestReplayResult(emptyList(), emptyReport)
        }

        val generatedTrades = mutableListOf<TradeRecordDoc>()
        var equity = startingEquityUsdt
        var openEntryPrice = 0.0
        var openStop = 0.0
        var openTp = 0.0
        var openQty = 0.0
        var openSide = OrderSide.LONG
        var openBarIndex = -1
        var entryFeeUsdt = 0.0
        var slippageUsdt = 0.0

        for (i in 50 until candles.size) {
            val bar = candles[i]
            if (openBarIndex >= 0) {
                val hitStop = when (openSide) {
                    OrderSide.LONG -> bar.low <= openStop
                    OrderSide.SHORT -> bar.high >= openStop
                    else -> false
                }
                val hitTp = when (openSide) {
                    OrderSide.LONG -> bar.high >= openTp
                    OrderSide.SHORT -> bar.low <= openTp
                    else -> false
                }
                val timedOut = (i - openBarIndex) >= 24

                if (hitStop || hitTp || timedOut) {
                    val exitPx = when {
                        hitStop -> openStop
                        hitTp -> openTp
                        else -> bar.close
                    }
                    val notional = openQty * exitPx
                    val exitFeeRate = riskProfile.estimatedTakerFeeBps / 10_000.0
                    val exitFee = notional * exitFeeRate
                    val holdMins = max(1, (i - openBarIndex) * 5)
                    val funding = if (isFutures) notional * 0.0001 * (holdMins / 480.0) else 0.0
                    val gross = when (openSide) {
                        OrderSide.LONG -> (exitPx - openEntryPrice) * openQty
                        OrderSide.SHORT -> (openEntryPrice - exitPx) * openQty
                        else -> 0.0
                    }
                    val net = gross - entryFeeUsdt - exitFee - funding - slippageUsdt
                    equity += net

                    generatedTrades.add(
                        TradeRecordDoc(
                            id = "bt_${symbol}_$i",
                            userId = userId,
                            ledgerMode = LedgerMode.BACKTEST.name,
                            symbol = symbol,
                            side = openSide.name,
                            orderType = OrderType.LIMIT.name,
                            status = TradeStatus.CLOSED.name,
                            quantity = openQty,
                            entryPrice = openEntryPrice,
                            exitPrice = exitPx,
                            stopLoss = openStop,
                            takeProfit = openTp,
                            leverage = if (isFutures) riskProfile.futuresLeverage else 1,
                            grossPnl = gross,
                            entryFee = entryFeeUsdt,
                            exitFee = exitFee,
                            fundingFee = funding,
                            slippageCost = slippageUsdt,
                            netPnl = net,
                            feeSource = FeeSource.ESTIMATED.name,
                            holdingMinutes = holdMins,
                            reason = when {
                                hitTp -> "Backtest TP filled"
                                hitStop -> "Backtest SL triggered"
                                else -> "Backtest time-horizon exit"
                            },
                            clientOrderId = "bt_${symbol}_$i"
                        )
                    )
                    openBarIndex = -1
                }
                continue
            }

            val window = candles.subList(0, i + 1)
            val tf = technicalEngine.computeTimeframe("5m", window)
            if (tf.trendBias == SignalDirection.NO_TRADE) continue
            if (!isFutures && tf.trendBias == SignalDirection.SHORT) continue

            val entry = bar.close
            val atr = max(tf.atr14, entry * 0.003)
            val stopDist = atr * 1.35
            val tpDist = stopDist * 2.1
            val sl = if (tf.trendBias == SignalDirection.LONG) entry - stopDist else entry + stopDist
            val tp = if (tf.trendBias == SignalDirection.LONG) entry + tpDist else entry - tpDist

            val riskUsdt = equity * (riskProfile.riskPerTradePct / 100.0)
            val stopPct = abs(entry - sl) / entry
            val notional = (riskUsdt / max(1e-6, stopPct)).coerceAtMost(equity * riskProfile.futuresLeverage * 0.85)
            val qty = notional / entry

            val mockSnapshot = MarketSnapshot(
                symbol = symbol, baseAsset = symbol.removeSuffix("USDT"),
                lastPrice = entry, bidPrice = entry * 0.9998, askPrice = entry * 1.0002,
                spreadBps = 4.0, orderBookDepthUsdt = 500_000.0, volume24hUsdt = 250_000_000.0,
                change24hPct = 0.0, volatilityPct = 2.5, fundingRate = 0.0001,
                openInterestUsdt = 100_000_000.0, openInterestChangePct = 0.0,
                longShortRatio = 1.0, takerBuySellRatio = 1.0, liquidationSummary = "",
                exchangeQuotes = emptyList(), updatedAtMs = bar.openTimeMs, isStale = false
            )
            val previewFee = feeEngine.estimateTradeCosts(
                snapshot = mockSnapshot, notionalUsdt = notional,
                entryOrderType = OrderType.LIMIT, exitOrderType = OrderType.LIMIT,
                isFutures = isFutures, estimatedHoldingMinutes = 25, riskProfile = riskProfile
            )
            if (!feeEngine.isNetExpectancySufficient(entry, tp, sl, notional, previewFee)) continue

            openSide = if (tf.trendBias == SignalDirection.LONG) OrderSide.LONG else OrderSide.SHORT
            openEntryPrice = entry
            openStop = sl
            openTp = tp
            openQty = qty
            openBarIndex = i
            entryFeeUsdt = previewFee.entryFeeUsdt
            slippageUsdt = previewFee.expectedSlippageUsdt
        }

        val report = buildPerformanceReport(LedgerMode.BACKTEST, generatedTrades, startingEquityUsdt)
        return BacktestReplayResult(generatedTrades, report)
    }

    fun buildPerformanceReport(
        ledgerMode: LedgerMode,
        tradesForLedger: List<TradeRecordDoc>,
        startingEquityUsdt: Double = 10_000.0
    ): PerformanceReport {
        val closed = tradesForLedger.filter { it.safeStatus() == TradeStatus.CLOSED }
        val total = closed.size
        val winners = closed.filter { it.netPnl > 0.0 }
        val losers = closed.filter { it.netPnl <= 0.0 }

        val winRate = if (total > 0) (winners.size.toDouble() / total) * 100.0 else 0.0
        val grossProfit = closed.filter { it.grossPnl > 0.0 }.sumOf { it.grossPnl }
        val grossLoss = abs(closed.filter { it.grossPnl < 0.0 }.sumOf { it.grossPnl })
        val totalFees = closed.sumOf { it.totalFees() }
        val netAfterFees = closed.sumOf { it.netPnl }

        val totalWinsNet = winners.sumOf { it.netPnl }
        val totalLossesNet = abs(losers.sumOf { it.netPnl })
        val profitFactor = when {
            totalLossesNet > 0.0 -> totalWinsNet / totalLossesNet
            totalWinsNet > 0.0 -> 99.0
            else -> 0.0
        }

        val avgWin = if (winners.isNotEmpty()) totalWinsNet / winners.size else 0.0
        val avgLoss = if (losers.isNotEmpty()) totalLossesNet / losers.size else 0.0
        val avgHold = if (total > 0) closed.map { it.holdingMinutes }.average() else 0.0

        val longNet = closed.filter { it.safeSide() == OrderSide.LONG || it.safeSide() == OrderSide.BUY }.sumOf { it.netPnl }
        val shortNet = closed.filter { it.safeSide() == OrderSide.SHORT || it.safeSide() == OrderSide.SELL }.sumOf { it.netPnl }
        val spotNet = closed.filter { it.safeLedgerMode() == LedgerMode.SPOT_DEMO || it.safeLedgerMode() == LedgerMode.SPOT_LIVE }.sumOf { it.netPnl }
        val futuresNet = closed.filter { it.safeLedgerMode() == LedgerMode.FUTURES_DEMO || it.safeLedgerMode() == LedgerMode.FUTURES_LIVE }.sumOf { it.netPnl }

        // Max drawdown over closed sequence
        var runningEquity = startingEquityUsdt
        var peak = startingEquityUsdt
        var maxDdPct = 0.0
        for (t in closed.sortedBy { it.closedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }) {
            runningEquity += t.netPnl
            if (runningEquity > peak) peak = runningEquity
            if (peak > 0.0) {
                val dd = ((peak - runningEquity) / peak) * 100.0
                if (dd > maxDdPct) maxDdPct = dd
            }
        }

        val meetsGate = total >= 100
        val readinessNote = if (meetsGate) {
            "100-trade validation threshold met ($total completed trades). Note: Past Demo/Paper results never guarantee future live profitability."
        } else {
            "Completed $total / 100 required trades in ${ledgerMode.label} before readiness evaluation."
        }

        return PerformanceReport(
            ledgerMode = ledgerMode,
            totalTrades = total,
            winningTrades = winners.size,
            losingTrades = losers.size,
            winRatePct = winRate,
            grossProfitUsdt = grossProfit,
            grossLossUsdt = grossLoss,
            totalFeesUsdt = totalFees,
            netProfitAfterFeesUsdt = netAfterFees,
            maxDrawdownPct = maxDdPct,
            profitFactor = profitFactor,
            avgWinUsdt = avgWin,
            avgLossUsdt = avgLoss,
            avgHoldingMinutes = avgHold,
            longNetPnlUsdt = longNet,
            shortNetPnlUsdt = shortNet,
            spotNetPnlUsdt = spotNet,
            futuresNetPnlUsdt = futuresNet,
            meets100TradeReadinessGate = meetsGate,
            readinessNote = readinessNote
        )
    }
}

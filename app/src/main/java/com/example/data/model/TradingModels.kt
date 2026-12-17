package com.example.data.model

enum class OperatingMode(
    val label: String,
    val isFutures: Boolean,
    val isLive: Boolean
) {
    PAPER("Internal Paper", false, false),
    SPOT_DEMO("Binance Spot Demo", false, false),
    FUTURES_DEMO("Binance USD-M Futures Demo", true, false),
    SPOT_LIVE("Binance Spot Live", false, true),
    FUTURES_LIVE("Binance USD-M Futures Live", true, true)
}

enum class LedgerMode(val label: String) {
    BACKTEST("Historical Backtest"),
    PAPER("Internal Paper"),
    SPOT_DEMO("Spot Demo"),
    FUTURES_DEMO("Futures Demo"),
    SPOT_LIVE("Spot Live"),
    FUTURES_LIVE("Futures Live")
}

enum class SignalDirection { LONG, SHORT, NO_TRADE }

enum class OrderSide { LONG, SHORT, BUY, SELL }

enum class OrderType { LIMIT, MARKET }

enum class TradeStatus { OPEN, CLOSED, CANCELLED, REJECTED }

enum class FeeSource { EXCHANGE_ACCOUNT, ESTIMATED }

enum class ExchangeSource(val displayName: String) {
    BINANCE("Binance"),
    BYBIT("Bybit"),
    OKX("OKX")
}

enum class NewsSentiment { BULLISH, BEARISH, NEUTRAL }

enum class ImpactLevel { HIGH, MEDIUM, LOW }

data class ExchangeQuote(
    val exchange: ExchangeSource,
    val symbol: String,
    val lastPrice: Double,
    val bidPrice: Double,
    val askPrice: Double,
    val volume24hUsdt: Double,
    val fundingRate: Double?,
    val openInterestUsdt: Double?,
    val longShortRatio: Double?,
    val takerBuySellRatio: Double?,
    val liquidation24hUsdt: Double?,
    val timestampMs: Long,
    val isHealthy: Boolean
)

data class MarketSnapshot(
    val symbol: String,
    val baseAsset: String,
    val lastPrice: Double,
    val bidPrice: Double,
    val askPrice: Double,
    val spreadBps: Double,
    val orderBookDepthUsdt: Double,
    val volume24hUsdt: Double,
    val change24hPct: Double,
    val volatilityPct: Double,
    val fundingRate: Double,
    val openInterestUsdt: Double,
    val openInterestChangePct: Double,
    val longShortRatio: Double,
    val takerBuySellRatio: Double,
    val liquidationSummary: String,
    val exchangeQuotes: List<ExchangeQuote>,
    val updatedAtMs: Long,
    val isStale: Boolean,
    val staleReason: String? = null
)

data class Candle(
    val openTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double
)

data class TimeframeTechnicals(
    val timeframe: String,
    val ema9: Double,
    val ema21: Double,
    val ema50: Double,
    val ema200: Double,
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val vwap: Double,
    val atr14: Double,
    val bbUpper: Double,
    val bbMiddle: Double,
    val bbLower: Double,
    val supportLevel: Double,
    val resistanceLevel: Double,
    val volumeProfilePoc: Double,
    val candlestickPattern: String,
    val trendBias: SignalDirection
)

data class MultiTimeframeIndicators(
    val symbol: String,
    val tf1m: TimeframeTechnicals,
    val tf5m: TimeframeTechnicals,
    val tf15m: TimeframeTechnicals,
    val tf1h: TimeframeTechnicals,
    val alignedTrend: SignalDirection,
    val compositeScore: Double,
    val candles1m: List<Candle>
)

data class NewsItem(
    val id: String,
    val headline: String,
    val publisher: String,
    val publishedAtMs: Long,
    val url: String,
    val affectedCoins: List<String>,
    val sentiment: NewsSentiment,
    val impactLevel: ImpactLevel,
    val confidenceScore: Double,
    val isConfirmed: Boolean,
    val isDuplicate: Boolean,
    val isStale: Boolean,
    val rationale: String
)

data class FeeBreakdown(
    val entryFeeUsdt: Double,
    val exitFeeUsdt: Double,
    val expectedSlippageUsdt: Double,
    val spreadCostUsdt: Double,
    val fundingCostUsdt: Double,
    val totalCostUsdt: Double,
    val makerFeeBps: Double,
    val takerFeeBps: Double,
    val feeSource: FeeSource
)

data class AiAnalysisReport(
    val symbol: String,
    val currentPrice: Double,
    val direction: SignalDirection,
    val relevantNews: List<String>,
    val longShortPositioning: String,
    val openInterestCondition: String,
    val volumeCondition: String,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val estimatedHoldingMinutes: Int,
    val feeBreakdown: FeeBreakdown,
    val estimatedNetProfitUsdt: Double,
    val estimatedNetProfitPct: Double,
    val riskRewardRatio: Double,
    val signalConfidence: Double,
    val calibrationNote: String,
    val reasons: List<String>,
    val providerUsed: String,
    val generatedAtMs: Long
)

data class RiskCheckResult(
    val approved: Boolean,
    val rejectionReasons: List<String>,
    val computedQuantity: Double,
    val riskAmountUsdt: Double,
    val notionalUsdt: Double,
    val dailyLossPctUsed: Double,
    val consecutiveLosses: Int,
    val activePositionCount: Int
)

data class PerformanceReport(
    val ledgerMode: LedgerMode,
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val winRatePct: Double,
    val grossProfitUsdt: Double,
    val grossLossUsdt: Double,
    val totalFeesUsdt: Double,
    val netProfitAfterFeesUsdt: Double,
    val maxDrawdownPct: Double,
    val profitFactor: Double,
    val avgWinUsdt: Double,
    val avgLossUsdt: Double,
    val avgHoldingMinutes: Double,
    val longNetPnlUsdt: Double,
    val shortNetPnlUsdt: Double,
    val spotNetPnlUsdt: Double,
    val futuresNetPnlUsdt: Double,
    val meets100TradeReadinessGate: Boolean,
    val readinessNote: String
)

data class ExchangeBalanceSummary(
    val spotUsdtFree: Double = 0.0,
    val spotUsdtLocked: Double = 0.0,
    val futuresUsdtAvailable: Double = 0.0,
    val futuresWalletBalance: Double = 0.0,
    val spotLiveUsdtFree: Double = 0.0,
    val spotLiveUsdtLocked: Double = 0.0,
    val futuresLiveUsdtAvailable: Double = 0.0,
    val futuresLiveWalletBalance: Double = 0.0,
    val paperEquityUsdt: Double = 10_000.0,
    val lastSyncedMs: Long = 0L,
    val spotConnected: Boolean = false,
    val futuresConnected: Boolean = false,
    val spotLiveConnected: Boolean = false,
    val futuresLiveConnected: Boolean = false,
    val lastError: String? = null
)

enum class EnginePhase(val label: String) {
    IDLE("IDLE"),
    SCANNING("SCANNING MARKETS"),
    EVALUATING_AI("AI + RISK EVALUATION"),
    EXECUTING("EXECUTING ORDER"),
    AUTO_PAUSED("AUTO-PAUSED (SAFETY)"),
    STOPPED("STOPPED"),
    EMERGENCY_STOP("EMERGENCY STOP")
}

enum class DecisionOutcome(val label: String) {
    EXECUTED("EXECUTED"),
    SKIPPED("SKIPPED"),
    BLOCKED_RISK("BLOCKED BY RISK"),
    AUTO_PAUSED("AUTO-PAUSED")
}

data class AutonomousDecisionTrace(
    val id: String,
    val symbol: String,
    val direction: SignalDirection,
    val outcome: DecisionOutcome,
    val modeLabel: String,
    val confidence: Double,
    val netRiskReward: Double,
    val estimatedNetProfitPct: Double,
    val totalCostUsdt: Double,
    val technicalSummary: String,
    val newsSummary: String,
    val positioningSummary: String,
    val riskGateSummary: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AutonomousEngineState(
    val phase: EnginePhase = EnginePhase.IDLE,
    val statusMessage: String = "Press Start to run continuous autonomous AI scanning and risk-gated execution.",
    val autoPauseReason: String? = null,
    val lastCycleAtMs: Long = 0L,
    val symbolsScanned: Int = 0,
    val executedInLastCycle: Int = 0,
    val skippedInLastCycle: Int = 0
)

enum class ExchangeAdapterVendor(val displayName: String, val supportsPassphrase: Boolean) {
    BINANCE("Binance (Primary)", false),
    BYBIT("Bybit V5 Adapter", false),
    OKX("OKX V5 Adapter", true),
    CUSTOM("Custom Binance-Compatible", true)
}

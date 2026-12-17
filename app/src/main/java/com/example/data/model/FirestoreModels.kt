package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class TradeRecordDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ledgerMode: String = LedgerMode.PAPER.name,
    val symbol: String = "",
    val side: String = OrderSide.LONG.name,
    val orderType: String = OrderType.LIMIT.name,
    val status: String = TradeStatus.OPEN.name,
    val quantity: Double = 0.0,
    val entryPrice: Double = 0.0,
    val exitPrice: Double? = null,
    val stopLoss: Double = 0.0,
    val takeProfit: Double = 0.0,
    val leverage: Int = 1,
    val grossPnl: Double = 0.0,
    val entryFee: Double = 0.0,
    val exitFee: Double = 0.0,
    val fundingFee: Double = 0.0,
    val slippageCost: Double = 0.0,
    val netPnl: Double = 0.0,
    val feeSource: String = FeeSource.ESTIMATED.name,
    val holdingMinutes: Int = 0,
    val reason: String = "",
    val clientOrderId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    val closedAt: Timestamp? = null
) {
    fun safeLedgerMode(): LedgerMode =
        enumValues<LedgerMode>().firstOrNull { it.name == ledgerMode } ?: LedgerMode.PAPER

    fun safeStatus(): TradeStatus =
        enumValues<TradeStatus>().firstOrNull { it.name == status } ?: TradeStatus.OPEN

    fun safeSide(): OrderSide =
        enumValues<OrderSide>().firstOrNull { it.name == side } ?: OrderSide.LONG

    fun safeFeeSource(): FeeSource =
        enumValues<FeeSource>().firstOrNull { it.name == feeSource } ?: FeeSource.ESTIMATED

    fun totalFees(): Double = entryFee + exitFee + fundingFee + slippageCost
}

@Keep
@IgnoreExtraProperties
data class RiskProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val futuresLeverage: Int = 1,
    val riskPerTradePct: Double = 0.25,
    val maxSimultaneousPositions: Int = 2,
    val maxDailyLossPct: Double = 2.0,
    val maxConsecutiveLosses: Int = 3,
    val maxSpreadBps: Double = 12.0,
    val minLiquidityUsdt: Double = 5_000_000.0,
    val mandatoryStopLoss: Boolean = true,
    val emergencyStopActive: Boolean = false,
    val liveTradingEnabled: Boolean = false,
    val estimatedMakerFeeBps: Double = 10.0,
    val estimatedTakerFeeBps: Double = 10.0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BotConfigDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val operatingMode: String = OperatingMode.SPOT_DEMO.name,
    val botRunning: Boolean = false,
    val autoScalpingEnabled: Boolean = false,
    val allowMarketOrders: Boolean = false,
    val maxSlippageBps: Double = 8.0,
    val scanIntervalSeconds: Int = 20,
    val minConfidenceScore: Double = 0.65,
    val minRiskReward: Double = 1.6,
    val notifyHighConfidence: Boolean = true,
    val notifyExecutions: Boolean = true,
    val notifyRiskEvents: Boolean = true,
    val notifyNews: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun safeOperatingMode(): OperatingMode =
        enumValues<OperatingMode>().firstOrNull { it.name == operatingMode } ?: OperatingMode.SPOT_DEMO
}

@Keep
@IgnoreExtraProperties
data class AuditLogDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = "EXECUTION",
    val severity: String = "INFO",
    val message: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AiReportDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val symbol: String = "",
    val direction: String = SignalDirection.NO_TRADE.name,
    val currentPrice: Double = 0.0,
    val entryPrice: Double = 0.0,
    val stopLoss: Double = 0.0,
    val takeProfit: Double = 0.0,
    val riskReward: Double = 0.0,
    val estimatedNetProfitPct: Double = 0.0,
    val confidenceScore: Double = 0.0,
    val providerUsed: String = "QUANT_DETERMINISTIC",
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.ExchangeBalanceSummary
import com.example.data.model.LedgerMode
import com.example.data.model.MarketSnapshot
import com.example.data.model.OperatingMode
import com.example.data.model.OrderSide
import com.example.data.model.OrderType
import com.example.data.model.RiskCheckResult
import com.example.data.model.RiskProfileDoc
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import com.example.ui.components.EmptyTerminalState
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanVector
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingViewModel

// 5 & 6. SPOT TRADING & FUTURES TRADING
@Composable
fun ExecutionTicketScreen(
    isFuturesScreen: Boolean,
    vm: TradingViewModel,
    snapshots: List<MarketSnapshot>,
    selectedSymbol: String,
    riskProfile: RiskProfileDoc,
    balances: ExchangeBalanceSummary,
    lastRiskCheck: RiskCheckResult?
) {
    val snap = snapshots.firstOrNull { it.symbol == selectedSymbol }
    val currentPx = snap?.lastPrice ?: 0.0
    // 0 = Demo, 1 = Live, 2 = Paper Sim
    var selectedVenue by remember(isFuturesScreen) { mutableStateOf(0) }
    var orderType by remember { mutableStateOf(OrderType.LIMIT) }
    var entryText by remember(selectedSymbol, currentPx) { mutableStateOf(if (currentPx > 0) "%.2f".format(currentPx) else "") }
    var slText by remember(selectedSymbol, currentPx) {
        mutableStateOf(if (currentPx > 0) "%.2f".format(currentPx * 0.994) else "")
    }
    var tpText by remember(selectedSymbol, currentPx) {
        mutableStateOf(if (currentPx > 0) "%.2f".format(currentPx * 1.012) else "")
    }

    val execMode = when (selectedVenue) {
        2 -> OperatingMode.PAPER
        1 -> if (isFuturesScreen) OperatingMode.FUTURES_LIVE else OperatingMode.SPOT_LIVE
        else -> if (isFuturesScreen) OperatingMode.FUTURES_DEMO else OperatingMode.SPOT_DEMO
    }
    val liveBlockers = vm.evaluateLiveModePrerequisites(execMode)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = when {
                    execMode.isLive && isFuturesScreen -> "USD-M Futures Live Execution"
                    execMode.isLive && !isFuturesScreen -> "Spot Live Execution"
                    isFuturesScreen -> "USD-M Futures Demo Execution"
                    else -> "Spot Demo Execution"
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (execMode.isLive) CrimsonRisk else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = when {
                    execMode == OperatingMode.PAPER -> "Internal Paper Simulation • Isolated Paper Ledger"
                    execMode == OperatingMode.FUTURES_LIVE -> "Endpoint: https://fapi.binance.com • Leverage: ${riskProfile.futuresLeverage}x • LIVE REAL CAPITAL"
                    execMode == OperatingMode.SPOT_LIVE -> "Endpoint: https://api.binance.com • Spot BUY/LONG only • LIVE REAL CAPITAL"
                    isFuturesScreen -> "Endpoint: https://demo-fapi.binance.com • Leverage: ${riskProfile.futuresLeverage}x • Supports LONG & SHORT"
                    else -> "Endpoint: https://demo-api.binance.com • Spot BUY/LONG only • Mandatory Stop-Loss"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (execMode.isLive) AmberWarn else TextSecondary
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(snapshots, key = { it.symbol }) { item ->
                    FilterChip(
                        selected = item.symbol == selectedSymbol,
                        onClick = { vm.selectSymbol(item.symbol) },
                        label = { Text("${item.baseAsset} $${"%.2f".format(item.lastPrice)}") },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedVenue == 0,
                        onClick = { selectedVenue = 0 },
                        label = { Text(if (isFuturesScreen) "Futures Demo" else "Spot Demo") },
                        modifier = Modifier.height(48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = selectedVenue == 1,
                        onClick = { selectedVenue = 1 },
                        label = { Text(if (isFuturesScreen) "Futures Live" else "Spot Live") },
                        modifier = Modifier.height(48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = selectedVenue == 2,
                        onClick = { selectedVenue = 2 },
                        label = { Text("Paper Sim") },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (liveBlockers.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CrimsonRisk, RoundedCornerShape(12.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Live Execution Locked", style = MaterialTheme.typography.labelLarge, color = CrimsonRisk)
                        liveBlockers.forEach { reason ->
                            Text("• $reason", style = MaterialTheme.typography.bodySmall, color = AmberWarn)
                        }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = orderType == OrderType.LIMIT,
                    onClick = { orderType = OrderType.LIMIT },
                    label = { Text("LIMIT (Maker Preferred)") },
                    modifier = Modifier.height(48.dp)
                )
                FilterChip(
                    selected = orderType == OrderType.MARKET,
                    onClick = { orderType = OrderType.MARKET },
                    label = { Text("MARKET") },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Available Balance: $${"%.2f".format(
                            when (execMode) {
                                OperatingMode.PAPER -> balances.paperEquityUsdt
                                OperatingMode.SPOT_DEMO -> balances.spotUsdtFree
                                OperatingMode.FUTURES_DEMO -> balances.futuresUsdtAvailable
                                OperatingMode.SPOT_LIVE -> balances.spotLiveUsdtFree
                                OperatingMode.FUTURES_LIVE -> balances.futuresLiveUsdtAvailable
                            }
                        )} USDT",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (execMode.isLive) AmberWarn else CyanVector
                    )
                    OutlinedTextField(
                        value = entryText,
                        onValueChange = { entryText = it },
                        label = { Text("Entry Price (USDT)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = slText,
                        onValueChange = { slText = it },
                        label = { Text("Mandatory Stop Loss (USDT)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tpText,
                        onValueChange = { tpText = it },
                        label = { Text("Take Profit Target (USDT)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Position size is auto-computed by Risk Engine (${riskProfile.riskPerTradePct}% risk / stop distance).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val entry = entryText.toDoubleOrNull() ?: currentPx
                                val sl = slText.toDoubleOrNull() ?: (entry * 0.994)
                                val tp = tpText.toDoubleOrNull() ?: (entry * 1.012)
                                vm.executeManualOrAiTrade(
                                    symbol = selectedSymbol,
                                    operatingMode = execMode,
                                    side = OrderSide.LONG,
                                    orderType = orderType,
                                    entryPrice = entry,
                                    stopLoss = sl,
                                    takeProfit = tp,
                                    reason = "Terminal ${execMode.label} LONG"
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("execute_long_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPulse, contentColor = ObsidianBg)
                        ) {
                            Text(if (isFuturesScreen) "Open LONG" else "Buy / LONG")
                        }

                        if (isFuturesScreen) {
                            Button(
                                onClick = {
                                    val entry = entryText.toDoubleOrNull() ?: currentPx
                                    val sl = if ((slText.toDoubleOrNull() ?: 0.0) > entry) {
                                        slText.toDoubleOrNull()!!
                                    } else entry * 1.006
                                    val tp = if ((tpText.toDoubleOrNull() ?: 0.0) < entry) {
                                        tpText.toDoubleOrNull()!!
                                    } else entry * 0.988
                                    vm.executeManualOrAiTrade(
                                        symbol = selectedSymbol,
                                        operatingMode = execMode,
                                        side = OrderSide.SHORT,
                                        orderType = orderType,
                                        entryPrice = entry,
                                        stopLoss = sl,
                                        takeProfit = tp,
                                        reason = "Terminal ${execMode.label} SHORT"
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("execute_short_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = CrimsonRisk, contentColor = ObsidianBg)
                            ) {
                                Text("Open SHORT")
                            }
                        }
                    }
                }
            }
        }

        if (lastRiskCheck != null) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, if (lastRiskCheck.approved) EmeraldPulse else AmberWarn, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (lastRiskCheck.approved) "Last Risk Gate: APPROVED" else "Last Risk Gate: BLOCKED",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (lastRiskCheck.approved) EmeraldPulse else AmberWarn
                        )
                        Text(
                            "Qty: ${"%.4f".format(lastRiskCheck.computedQuantity)} • Notional: $${"%.2f".format(lastRiskCheck.notionalUsdt)} • Daily Loss Used: ${"%.2f".format(lastRiskCheck.dailyLossPctUsed)}%",
                            style = MaterialTheme.typography.bodySmall
                        )
                        lastRiskCheck.rejectionReasons.forEach { reason ->
                            Text("• $reason", style = MaterialTheme.typography.bodySmall, color = CrimsonRisk)
                        }
                    }
                }
            }
        }
    }
}

// 7. OPEN POSITIONS
@Composable
fun OpenPositionsScreen(
    vm: TradingViewModel,
    trades: List<TradeRecordDoc>,
    snapshots: List<MarketSnapshot>
) {
    val openTrades = trades.filter { it.safeStatus() == TradeStatus.OPEN }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Open Positions (${openTrades.size})", style = MaterialTheme.typography.titleLarge)
        }
        if (openTrades.isEmpty()) {
            item {
                EmptyTerminalState(
                    title = "No Active Positions",
                    subtitle = "Open a Paper, Spot Demo, or Futures Demo trade when Risk & Fee gates approve a setup."
                )
            }
        } else {
            items(openTrades, key = { it.id }) { trade ->
                val markPx = snapshots.firstOrNull { it.symbol == trade.symbol }?.lastPrice ?: trade.entryPrice
                val isLong = trade.safeSide() == OrderSide.LONG || trade.safeSide() == OrderSide.BUY
                val unrealized = if (isLong) {
                    (markPx - trade.entryPrice) * trade.quantity
                } else {
                    (trade.entryPrice - markPx) * trade.quantity
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${trade.symbol} (${trade.side} • ${trade.safeLedgerMode().label})", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${if (unrealized >= 0) "+" else ""}$${"%.2f".format(unrealized)}",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (unrealized >= 0) EmeraldPulse else CrimsonRisk
                            )
                        }
                        Text(
                            "Qty ${"%.4f".format(trade.quantity)} | Entry $${"%.2f".format(trade.entryPrice)} | Mark $${"%.2f".format(markPx)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "SL $${"%.2f".format(trade.stopLoss)} | TP $${"%.2f".format(trade.takeProfit)} | Lev ${trade.leverage}x | Fees $${"%.2f".format(trade.totalFees())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = if (trade.stopLoss > 0.0) {
                                "Protection Active: ${trade.reason.substringAfter("| ", "Auto SL/TP Guard active")}"
                            } else {
                                "Warning: No Stop-Loss attached"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (trade.stopLoss > 0.0) EmeraldPulse else CrimsonRisk
                        )
                        OutlinedButton(
                            onClick = { vm.closePositionManually(trade) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Close Position Now")
                        }
                    }
                }
            }
        }
    }
}

// 8. ORDER HISTORY
@Composable
fun OrderHistoryScreen(
    trades: List<TradeRecordDoc>
) {
    var selectedLedger by remember { mutableStateOf<LedgerMode?>(null) }
    val filtered = trades.filter { selectedLedger == null || it.safeLedgerMode() == selectedLedger }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Order & Execution History (${filtered.size})", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedLedger == null,
                        onClick = { selectedLedger = null },
                        label = { Text("All Ledgers") },
                        modifier = Modifier.height(48.dp)
                    )
                }
                items(LedgerMode.entries) { mode ->
                    FilterChip(
                        selected = selectedLedger == mode,
                        onClick = { selectedLedger = mode },
                        label = { Text(mode.label) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyTerminalState(
                    title = "No Recorded Orders",
                    subtitle = "Executed orders across Paper, Spot Demo, and Futures Demo appear here with separate Gross & Net P&L."
                )
            }
        } else {
            items(filtered, key = { it.id }) { trade ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${trade.symbol} • ${trade.side} • ${trade.status}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Net ${if (trade.netPnl >= 0) "+" else ""}$${"%.2f".format(trade.netPnl)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (trade.netPnl >= 0) EmeraldPulse else CrimsonRisk
                            )
                        }
                        Text(
                            "${trade.safeLedgerMode().label} | Gross $${"%.2f".format(trade.grossPnl)} | Fees $${"%.2f".format(trade.totalFees())} (${trade.feeSource})",
                            style = MaterialTheme.typography.bodySmall,
                            color = CyanVector
                        )
                        Text(
                            "Entry $${"%.2f".format(trade.entryPrice)} -> Exit $${"%.2f".format(trade.exitPrice ?: trade.entryPrice)} | Hold ${trade.holdingMinutes}m",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(trade.reason, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}

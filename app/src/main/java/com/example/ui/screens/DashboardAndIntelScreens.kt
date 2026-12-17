package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AiAnalysisReport
import com.example.data.model.AutonomousDecisionTrace
import com.example.data.model.AutonomousEngineState
import com.example.data.model.BotConfigDoc
import com.example.data.model.DecisionOutcome
import com.example.data.model.EnginePhase
import com.example.data.model.ExchangeBalanceSummary
import com.example.data.model.MarketSnapshot
import com.example.data.model.MultiTimeframeIndicators
import com.example.data.model.OperatingMode
import com.example.data.model.RiskProfileDoc
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import com.example.ui.components.CandlestickTerminalChart
import com.example.ui.components.DirectionBadge
import com.example.ui.components.EmptyTerminalState
import com.example.ui.components.MetricCard
import com.example.ui.navigation.TerminalRoute
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanVector
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAi
import com.example.ui.viewmodel.TradingViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 1. MAIN DASHBOARD
@Composable
fun MainDashboardScreen(
    vm: TradingViewModel,
    snapshots: List<MarketSnapshot>,
    trades: List<TradeRecordDoc>,
    riskProfile: RiskProfileDoc,
    botConfig: BotConfigDoc,
    balances: ExchangeBalanceSummary,
    lastScanMs: Long,
    isScanning: Boolean,
    engineState: AutonomousEngineState,
    decisionTraces: List<AutonomousDecisionTrace>,
    onNavigate: (TerminalRoute) -> Unit
) {
    val scope = rememberCoroutineScope()
    var showStartLiveDialog by remember { mutableStateOf(false) }
    val closed = trades.filter { it.safeStatus() == TradeStatus.CLOSED }
    val active = trades.filter { it.safeStatus() == TradeStatus.OPEN }
    val now = System.currentTimeMillis()
    val dailyPnl = closed.filter { (it.closedAt?.toDate()?.time ?: now) >= now - 86_400_000L }.sumOf { it.netPnl }
    val weeklyPnl = closed.filter { (it.closedAt?.toDate()?.time ?: now) >= now - 7 * 86_400_000L }.sumOf { it.netPnl }
    val monthlyPnl = closed.filter { (it.closedAt?.toDate()?.time ?: now) >= now - 30L * 86_400_000L }.sumOf { it.netPnl }
    val totalFees = trades.sumOf { it.totalFees() }
    val winRate = if (closed.isNotEmpty()) {
        (closed.count { it.netPnl > 0.0 }.toDouble() / closed.size) * 100.0
    } else 0.0

    val activeMode = botConfig.safeOperatingMode()
    val displayBalance = when {
        activeMode == OperatingMode.SPOT_DEMO && balances.spotConnected -> balances.spotUsdtFree
        activeMode == OperatingMode.FUTURES_DEMO && balances.futuresConnected -> balances.futuresWalletBalance
        activeMode == OperatingMode.SPOT_LIVE && balances.spotLiveConnected -> balances.spotLiveUsdtFree
        activeMode == OperatingMode.FUTURES_LIVE && balances.futuresLiveConnected -> balances.futuresLiveWalletBalance
        activeMode.isLive -> 0.0
        else -> balances.paperEquityUsdt
    }
    val scanTimeText = if (lastScanMs > 0L) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(lastScanMs))
    } else "Pending"

    val riskLabel = when {
        riskProfile.emergencyStopActive -> "EMERGENCY STOP"
        activeMode.isLive -> "LIVE ACTIVE (${riskProfile.riskPerTradePct}%)"
        riskProfile.liveTradingEnabled -> "LIVE UNLOCKED"
        else -> "DEMO GUARDED (${riskProfile.riskPerTradePct}%)"
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(18.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.hero_terminal_banner_1797490511044),
                    contentDescription = "Mix Masti Market Terminal Banner",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(ObsidianBg.copy(alpha = 0.90f), ObsidianBg.copy(alpha = 0.45f))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${activeMode.label.uppercase()} ACTIVE",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanVector
                    )
                    Text(
                        text = "$${"%,.2f".format(displayBalance)} USDT",
                        style = MaterialTheme.typography.displaySmall,
                        color = EmeraldPulse
                    )
                    Text(
                        text = "Bot: ${if (botConfig.botRunning) "RUNNING" else "PAUSED"} • Scan: $scanTimeText • Risk: $riskLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (activeMode.isLive) CrimsonRisk else ObsidianBorder,
                        RoundedCornerShape(14.dp)
                    ),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("MODE CONTROLLER", style = MaterialTheme.typography.labelMedium, color = CyanVector)
                        Text(
                            text = if (activeMode.isLive) "LIVE (${if (activeMode.isFutures) "fapi.binance.com" else "api.binance.com"})"
                            else if (activeMode == OperatingMode.PAPER) "PAPER SIM"
                            else "DEMO (${if (activeMode.isFutures) "demo-fapi.binance.com" else "demo-api.binance.com"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activeMode.isLive) CrimsonRisk else EmeraldPulse
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(OperatingMode.entries) { modeItem ->
                            FilterChip(
                                selected = activeMode == modeItem,
                                onClick = { vm.switchOperatingMode(modeItem) },
                                label = { Text(modeItem.label.removePrefix("Binance ")) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("dashboard_mode_${modeItem.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (!botConfig.botRunning && activeMode.isLive) {
                            showStartLiveDialog = true
                        } else {
                            vm.toggleBotRunning()
                        }
                    },
                    modifier = Modifier
                        .weight(1.25f)
                        .height(50.dp)
                        .testTag("toggle_bot_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (botConfig.botRunning) AmberWarn else EmeraldPulse,
                        contentColor = ObsidianBg
                    )
                ) {
                    Icon(
                        imageVector = if (botConfig.botRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = "Start or Stop Autonomous Engine"
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (botConfig.botRunning) "STOP AUTONOMOUS" else "START AUTONOMOUS")
                }

                OutlinedButton(
                    onClick = { scope.launch { vm.refreshMarketScan() } },
                    enabled = !isScanning,
                    modifier = Modifier
                        .weight(0.75f)
                        .height(50.dp)
                        .testTag("refresh_scan_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "Scan Market")
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Scan")
                }
            }
        }

        item {
            val phaseColor = when (engineState.phase) {
                EnginePhase.SCANNING, EnginePhase.EVALUATING_AI, EnginePhase.EXECUTING -> EmeraldPulse
                EnginePhase.AUTO_PAUSED -> AmberWarn
                EnginePhase.EMERGENCY_STOP -> CrimsonRisk
                else -> CyanVector
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, phaseColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("AUTONOMOUS ENGINE STATUS", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Surface(color = phaseColor.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = engineState.phase.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = phaseColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(engineState.statusMessage, style = MaterialTheme.typography.bodySmall)
                    engineState.autoPauseReason?.let { pauseReason ->
                        Surface(color = CrimsonDim, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Safety Pause Reason: $pauseReason",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberWarn,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    if (engineState.lastCycleAtMs > 0L) {
                        Text(
                            text = "Last Cycle: ${engineState.symbolsScanned} pairs scanned • ${engineState.executedInLastCycle} executed • ${engineState.skippedInLastCycle} skipped",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "Runtime Note: Autonomous scanning, SL/TP protection & execution run continuously while the app is open. Uninterrupted 24/7 trading while offline/closed requires a dedicated backend worker (free-tier hosts may sleep).",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    label = "Daily Net P&L",
                    value = "${if (dailyPnl >= 0) "+" else ""}$${"%.2f".format(dailyPnl)}",
                    accentColor = if (dailyPnl >= 0) EmeraldPulse else CrimsonRisk,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    label = "Weekly Net P&L",
                    value = "${if (weeklyPnl >= 0) "+" else ""}$${"%.2f".format(weeklyPnl)}",
                    accentColor = if (weeklyPnl >= 0) EmeraldPulse else CrimsonRisk,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    label = "Monthly Net P&L",
                    value = "${if (monthlyPnl >= 0) "+" else ""}$${"%.2f".format(monthlyPnl)}",
                    accentColor = if (monthlyPnl >= 0) EmeraldPulse else CrimsonRisk,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    label = "Win Rate / Trades",
                    value = "${"%.1f".format(winRate)}% (${closed.size})",
                    subtext = "Active: ${active.size} • Fees: $${"%.2f".format(totalFees)}",
                    accentColor = CyanVector,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    label = "Risk Status",
                    value = riskLabel,
                    subtext = "Max Pos ${riskProfile.maxSimultaneousPositions} • Lev ${riskProfile.futuresLeverage}x",
                    accentColor = if (riskProfile.emergencyStopActive) CrimsonRisk else EmeraldPulse,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    label = "Total Fees Paid",
                    value = "$${"%.2f".format(totalFees)}",
                    subtext = "Live Mode: ${if (riskProfile.liveTradingEnabled) "UNLOCKED" else "LOCKED"}",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Text("TERMINAL MODULES (15 SCREENS)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TerminalRoute.entries) { route ->
                    FilterChip(
                        selected = route == TerminalRoute.DASHBOARD,
                        onClick = { onNavigate(route) },
                        label = { Text(route.title) },
                        leadingIcon = {
                            Icon(route.icon, contentDescription = route.title, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (decisionTraces.isNotEmpty()) {
            item {
                Text("AUTONOMOUS AI DECISIONS (WHY TAKEN / SKIPPED)", style = MaterialTheme.typography.labelMedium, color = CyanVector)
            }
            items(decisionTraces.take(5), key = { it.id }) { trace ->
                DecisionTraceCard(trace)
            }
        }

        item {
            Text("LIVE MULTI-EXCHANGE PULSE", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }

        if (snapshots.isEmpty()) {
            item {
                EmptyTerminalState(
                    title = "Synchronizing Binance, Bybit & OKX Feeds",
                    subtitle = "Tap Scan to pull normalized spot & perpetual order books."
                )
            }
        } else {
            items(snapshots.take(5), key = { it.symbol }) { snap ->
                MarketRowCard(snap) {
                    vm.selectSymbol(snap.symbol)
                    onNavigate(TerminalRoute.COIN_ANALYSIS)
                }
            }
        }
    }

    if (showStartLiveDialog) {
        AlertDialog(
            onDismissRequest = { showStartLiveDialog = false },
            title = { Text("Start Autonomous LIVE Trading?") },
            text = {
                Text("You are starting autonomous execution in ${activeMode.label} using real capital. Mandatory SL/TP and all risk/fee circuit breakers will guard every trade. Proceed?")
            },
            confirmButton = {
                TextButton(onClick = {
                    showStartLiveDialog = false
                    vm.toggleBotRunning()
                }) { Text("START LIVE", color = CrimsonRisk) }
            },
            dismissButton = {
                TextButton(onClick = { showStartLiveDialog = false }) { Text("Cancel") }
            }
        )
    }
}

// 2. AI MARKET INTELLIGENCE
@Composable
fun AiMarketIntelligenceScreen(
    vm: TradingViewModel,
    snapshots: List<MarketSnapshot>,
    reportsMap: Map<String, AiAnalysisReport>,
    selectedSymbol: String,
    isAnalyzingAi: Boolean,
    decisionTraces: List<AutonomousDecisionTrace>,
    onNavigateToCoin: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hybrid AI Decision Engine", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Combines 4-TF technicals, microstructure, OI, funding, news & fee expectancy. Never trades on LLM alone without Risk & Fee gates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { vm.analyzeSelectedCoinWithAi(useGemini = true) },
                    enabled = !isAnalyzingAi,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("run_gemini_analysis_button")
                ) {
                    if (isAnalyzingAi) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = "Run AI Analysis")
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Analyze $selectedSymbol")
                }
            }
        }

        if (decisionTraces.isNotEmpty()) {
            item {
                Text("AUTONOMOUS CYCLE AUDIT (${decisionTraces.size})", style = MaterialTheme.typography.labelMedium, color = CyanVector)
            }
            items(decisionTraces.take(10), key = { it.id }) { trace ->
                DecisionTraceCard(trace)
            }
        }

        if (reportsMap.isEmpty()) {
            item {
                EmptyTerminalState(
                    title = "No AI Signal Reports Yet",
                    subtitle = "Select a pair from Market Scanner or tap Analyze $selectedSymbol to run Gemini + Quant evaluation."
                )
            }
        } else {
            items(reportsMap.values.toList(), key = { it.symbol }) { report ->
                AiReportCard(report = report, onClick = {
                    vm.selectSymbol(report.symbol)
                    onNavigateToCoin(report.symbol)
                })
            }
        }
    }
}

@Composable
fun DecisionTraceCard(trace: AutonomousDecisionTrace) {
    val badgeColor = when (trace.outcome) {
        DecisionOutcome.EXECUTED -> EmeraldPulse
        DecisionOutcome.SKIPPED -> TextSecondary
        DecisionOutcome.BLOCKED_RISK -> AmberWarn
        DecisionOutcome.AUTO_PAUSED -> CrimsonRisk
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${trace.symbol} • ${trace.direction.name} (${trace.modeLabel})", style = MaterialTheme.typography.titleSmall)
                Surface(color = badgeColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = trace.outcome.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(trace.technicalSummary, style = MaterialTheme.typography.labelSmall, color = CyanVector)
            Text("News: ${trace.newsSummary}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(
                text = "Pos: ${trace.positioningSummary} | Est Fees $${"%.2f".format(trace.totalCostUsdt)} | Net R:R ${"%.2f".format(trace.netRiskReward)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(trace.riskGateSummary, style = MaterialTheme.typography.bodySmall, color = badgeColor)
        }
    }
}

// 3. MARKET SCANNER
@Composable
fun MarketScannerScreen(
    vm: TradingViewModel,
    snapshots: List<MarketSnapshot>,
    isScanning: Boolean,
    onOpenCoin: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var onlyHealthy by remember { mutableStateOf(true) }
    val filtered = remember(snapshots, onlyHealthy) {
        snapshots.filter { !onlyHealthy || !it.isStale }
            .sortedBy { it.spreadBps }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = onlyHealthy,
                    onClick = { onlyHealthy = !onlyHealthy },
                    label = { Text(if (onlyHealthy) "Tight Spread & Fresh Only" else "Showing All Pairs") },
                    modifier = Modifier.height(48.dp)
                )
                OutlinedButton(
                    onClick = { scope.launch { vm.refreshMarketScan() } },
                    enabled = !isScanning,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(if (isScanning) "Scanning..." else "Rescan")
                }
            }
        }

        items(filtered, key = { it.symbol }) { snap ->
            MarketRowCard(snap) {
                vm.selectSymbol(snap.symbol)
                onOpenCoin(snap.symbol)
            }
        }
    }
}

// 4. COIN ANALYSIS
@Composable
fun CoinAnalysisScreen(
    vm: TradingViewModel,
    snapshots: List<MarketSnapshot>,
    selectedSymbol: String,
    indicators: MultiTimeframeIndicators?,
    report: AiAnalysisReport?,
    isAnalyzingAi: Boolean
) {
    var activeTf by remember { mutableStateOf("5m") }
    val snap = snapshots.firstOrNull { it.symbol == selectedSymbol }
    val activeTech = when (activeTf) {
        "1m" -> indicators?.tf1m
        "15m" -> indicators?.tf15m
        "1h" -> indicators?.tf1h
        else -> indicators?.tf5m
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(snapshots, key = { it.symbol }) { item ->
                    FilterChip(
                        selected = item.symbol == selectedSymbol,
                        onClick = { vm.selectSymbol(item.symbol) },
                        label = { Text(item.symbol) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "$selectedSymbol  $${"%.2f".format(snap?.lastPrice ?: 0.0)}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = EmeraldPulse
                    )
                    Text(
                        text = "Spread ${"%.1f".format(snap?.spreadBps ?: 0.0)} bps • Exchanges: ${snap?.exchangeQuotes?.size ?: 0}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Button(
                    onClick = { vm.analyzeSelectedCoinWithAi(useGemini = true) },
                    enabled = !isAnalyzingAi,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = "AI Analyze")
                    Spacer(Modifier.width(6.dp))
                    Text(if (isAnalyzingAi) "Running..." else "AI Report")
                }
            }
        }

        item {
            CandlestickTerminalChart(
                candles = indicators?.candles1m.orEmpty(),
                technicals = activeTech
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1m", "5m", "15m", "1h").forEach { tf ->
                    FilterChip(
                        selected = activeTf == tf,
                        onClick = { activeTf = tf },
                        label = { Text(tf) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (activeTech != null) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("TECHNICALS (${activeTech.timeframe}) — ${activeTech.trendBias}", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                        Text("EMA 9/21/50/200: ${"%.1f".format(activeTech.ema9)} / ${"%.1f".format(activeTech.ema21)} / ${"%.1f".format(activeTech.ema50)} / ${"%.1f".format(activeTech.ema200)}", style = MaterialTheme.typography.labelMedium)
                        Text("RSI(14): ${"%.1f".format(activeTech.rsi14)} • MACD Hist: ${"%.3f".format(activeTech.macdHistogram)} • ATR: ${"%.2f".format(activeTech.atr14)}", style = MaterialTheme.typography.labelMedium)
                        Text("BB: [${"%.1f".format(activeTech.bbLower)} — ${"%.1f".format(activeTech.bbMiddle)} — ${"%.1f".format(activeTech.bbUpper)}]", style = MaterialTheme.typography.labelMedium)
                        Text("Support $${"%.2f".format(activeTech.supportLevel)} • Resist $${"%.2f".format(activeTech.resistanceLevel)} • POC $${"%.2f".format(activeTech.volumeProfilePoc)}", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        Text("Pattern: ${activeTech.candlestickPattern}", style = MaterialTheme.typography.bodySmall, color = EmeraldPulse)
                    }
                }
            }
        }

        if (report != null) {
            item {
                AiReportCard(report = report, onClick = {})
            }
        }
    }
}

@Composable
fun MarketRowCard(snap: MarketSnapshot, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, if (snap.isStale) CrimsonRisk.copy(alpha = 0.5f) else ObsidianBorder, RoundedCornerShape(14.dp))
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(snap.symbol, style = MaterialTheme.typography.titleMedium)
                    if (snap.isStale) {
                        Icon(Icons.Filled.Warning, contentDescription = "Stale Feed", tint = AmberWarn, modifier = Modifier.size(16.dp))
                    }
                }
                Text(
                    text = "Spread ${"%.1f".format(snap.spreadBps)}bps • Depth $${"%.0f".format(snap.orderBookDepthUsdt / 1000)}k • Vol $${"%.0f".format(snap.volume24hUsdt / 1_000_000)}M",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("$${"%.2f".format(snap.lastPrice)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = "${if (snap.change24hPct >= 0) "+" else ""}${"%.2f".format(snap.change24hPct)}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (snap.change24hPct >= 0) EmeraldPulse else CrimsonRisk
                )
            }
        }
    }
}

@Composable
fun AiReportCard(report: AiAnalysisReport, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("${report.symbol} @ $${"%.2f".format(report.currentPrice)}", style = MaterialTheme.typography.titleMedium)
                    Text(report.providerUsed, style = MaterialTheme.typography.labelSmall, color = VioletAi)
                }
                DirectionBadge(report.direction)
            }
            Text(
                "Entry $${"%.2f".format(report.entryPrice)} | SL $${"%.2f".format(report.stopLoss)} | TP $${"%.2f".format(report.takeProfit)}",
                style = MaterialTheme.typography.labelMedium,
                color = CyanVector
            )
            Text(
                "Net R:R ${"%.2f".format(report.riskRewardRatio)} | Est Net ${"%.2f".format(report.estimatedNetProfitPct)}% | Conf ${"%.0f".format(report.signalConfidence * 100)}% | Hold ~${report.estimatedHoldingMinutes}m",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Fees (${report.feeBreakdown.feeSource.name}): Total $${"%.2f".format(report.feeBreakdown.totalCostUsdt)} (Slippage $${"%.2f".format(report.feeBreakdown.expectedSlippageUsdt)}, Spread $${"%.2f".format(report.feeBreakdown.spreadCostUsdt)})",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            report.reasons.forEach { r ->
                Text("• $r", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Text(report.calibrationNote, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
    }
}

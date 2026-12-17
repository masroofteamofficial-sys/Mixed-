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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.example.data.model.LedgerMode
import com.example.data.model.MarketSnapshot
import com.example.data.model.NewsItem
import com.example.data.model.NewsSentiment
import com.example.ui.components.EmptyTerminalState
import com.example.ui.components.MetricCard
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanVector
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingViewModel

// 9. AI NEWS CENTER
@Composable
fun AiNewsCenterScreen(
    vm: TradingViewModel,
    newsItems: List<NewsItem>,
    newsNote: String?
) {
    var hideDuplicatesAndStale by remember { mutableStateOf(true) }
    val visible = newsItems.filter { !hideDuplicatesAndStale || (!it.isDuplicate && !it.isStale) }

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
                Column(modifier = Modifier.weight(1f)) {
                    Text("AI News & Macro Intelligence", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = newsNote ?: "Monitoring CoinDesk, Cointelegraph, Federal Reserve & SEC feeds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = { vm.refreshNews() },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh News")
                    Spacer(Modifier.width(4.dp))
                    Text("Fetch")
                }
            }
        }

        item {
            FilterChip(
                selected = hideDuplicatesAndStale,
                onClick = { hideDuplicatesAndStale = !hideDuplicatesAndStale },
                label = { Text(if (hideDuplicatesAndStale) "Fresh & Deduplicated" else "Showing All Stories") },
                modifier = Modifier.height(48.dp)
            )
        }

        if (visible.isEmpty()) {
            item {
                EmptyTerminalState(
                    title = "No Live News Stories Loaded",
                    subtitle = "Tap Fetch to pull public RSS feeds and classify macro/crypto catalysts."
                )
            }
        } else {
            items(visible, key = { it.id }) { item ->
                val badgeColor = when (item.sentiment) {
                    NewsSentiment.BULLISH -> EmeraldPulse
                    NewsSentiment.BEARISH -> CrimsonRisk
                    NewsSentiment.NEUTRAL -> CyanVector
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
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${item.publisher} • ${item.impactLevel.name}", style = MaterialTheme.typography.labelMedium, color = AmberWarn)
                            Surface(
                                color = if (item.sentiment == NewsSentiment.BULLISH) EmeraldDim else CrimsonDim,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "${item.sentiment.name} (${"%.0f".format(item.confidenceScore * 100)}%)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Text(item.headline, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Coins: ${item.affectedCoins.joinToString(", ")} • ${if (item.isConfirmed) "Confirmed Report" else "Speculative/Opinion"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CyanVector
                        )
                        Text(item.rationale, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}

// 10. LONG / SHORT INTELLIGENCE
@Composable
fun LongShortIntelligenceScreen(
    snapshots: List<MarketSnapshot>
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Cross-Exchange Positioning & Microstructure", style = MaterialTheme.typography.titleLarge)
            Text(
                "Normalized Binance, Bybit V5 & OKX V5 funding rates, open interest, L/S account ratios, taker buy/sell, and liquidations.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        if (snapshots.isEmpty()) {
            item {
                EmptyTerminalState(
                    title = "Awaiting Exchange Positioning Feeds",
                    subtitle = "Use Scan Now on the Dashboard to refresh Binance, Bybit, and OKX derivatives telemetry."
                )
            }
        } else {
            items(snapshots, key = { it.symbol }) { snap ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(snap.symbol, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Funding ${"%.4f".format(snap.fundingRate * 100)}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (snap.fundingRate >= 0) EmeraldPulse else CrimsonRisk
                            )
                        }
                        Text(
                            "Blended L/S Ratio: ${"%.2f".format(snap.longShortRatio)} • Taker B/S: ${"%.2f".format(snap.takerBuySellRatio)} • OI: $${"%.1f".format(snap.openInterestUsdt / 1_000_000)}M",
                            style = MaterialTheme.typography.bodySmall,
                            color = CyanVector
                        )
                        Text(snap.liquidationSummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        snap.exchangeQuotes.forEach { q ->
                            Text(
                                "• ${q.exchange.displayName}: $${"%.2f".format(q.lastPrice)} | Vol $${"%.1f".format(q.volume24hUsdt / 1_000_000)}M | L/S ${q.longShortRatio?.let { "%.2f".format(it) } ?: "N/A"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

// 11. PROFIT AND LOSS ANALYTICS (Strictly Separated Ledgers + 100-Trade Readiness Gate)
@Composable
fun PnlAnalyticsScreen(
    vm: TradingViewModel,
    selectedSymbol: String
) {
    var activeLedger by remember { mutableStateOf(LedgerMode.SPOT_DEMO) }
    val report = vm.buildReportForLedger(activeLedger)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Profit & Loss Analytics", style = MaterialTheme.typography.titleLarge)
            Text(
                "Strict ledger isolation: Backtest, Paper, Spot Demo, and Futures Demo results are never mixed.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LedgerMode.entries) { mode ->
                    FilterChip(
                        selected = activeLedger == mode,
                        onClick = { activeLedger = mode },
                        label = { Text(mode.label) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (activeLedger == LedgerMode.BACKTEST) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.runHistoricalBacktest(selectedSymbol, isFutures = true) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("run_backtest_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Run Backtest")
                        Spacer(Modifier.width(4.dp))
                        Text("Replay $selectedSymbol 5m")
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (report.meets100TradeReadinessGate) EmeraldPulse else AmberWarn,
                        RoundedCornerShape(14.dp)
                    ),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (report.meets100TradeReadinessGate) "100-Trade Readiness Gate: PASSED" else "100-Trade Readiness Gate: IN PROGRESS (${report.totalTrades}/100)",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (report.meets100TradeReadinessGate) EmeraldPulse else AmberWarn
                    )
                    Text(report.readinessNote, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Total / Win / Loss", "${report.totalTrades} / ${report.winningTrades} / ${report.losingTrades}", "Win Rate ${"%.1f".format(report.winRatePct)}%", modifier = Modifier.weight(1f))
                MetricCard("Net Profit After Fees", "$${"%.2f".format(report.netProfitAfterFeesUsdt)}", "Total Fees $${"%.2f".format(report.totalFeesUsdt)}", accentColor = if (report.netProfitAfterFeesUsdt >= 0) EmeraldPulse else CrimsonRisk, modifier = Modifier.weight(1f))
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Gross Profit / Loss", "+$${"%.2f".format(report.grossProfitUsdt)} / -$${"%.2f".format(report.grossLossUsdt)}", "Profit Factor ${"%.2f".format(report.profitFactor)}", modifier = Modifier.weight(1f))
                MetricCard("Max Drawdown", "${"%.2f".format(report.maxDrawdownPct)}%", "Avg Hold ${"%.1f".format(report.avgHoldingMinutes)}m", accentColor = CrimsonRisk, modifier = Modifier.weight(1f))
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Avg Win / Avg Loss", "$${"%.2f".format(report.avgWinUsdt)} / $${"%.2f".format(report.avgLossUsdt)}", modifier = Modifier.weight(1f))
                MetricCard("Long vs Short Net", "$${"%.2f".format(report.longNetPnlUsdt)} / $${"%.2f".format(report.shortNetPnlUsdt)}", "Spot $${"%.2f".format(report.spotNetPnlUsdt)} • Fut $${"%.2f".format(report.futuresNetPnlUsdt)}", modifier = Modifier.weight(1f))
            }
        }
    }
}

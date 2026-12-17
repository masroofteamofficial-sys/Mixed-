package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.vector.ImageVector

enum class TerminalRoute(
    val route: String,
    val title: String,
    val shortLabel: String,
    val icon: ImageVector,
    val group: String
) {
    DASHBOARD("dashboard", "Main Dashboard", "Home", Icons.Filled.Dashboard, "Core"),
    AI_INTELLIGENCE("ai_intelligence", "AI Market Intelligence", "AI Intel", Icons.Filled.AutoAwesome, "Research"),
    MARKET_SCANNER("market_scanner", "Market Scanner", "Scanner", Icons.Filled.Radar, "Research"),
    COIN_ANALYSIS("coin_analysis", "Coin Analysis", "Analysis", Icons.Filled.CandlestickChart, "Research"),
    SPOT_TRADING("spot_trading", "Spot Trading", "Spot", Icons.AutoMirrored.Filled.ShowChart, "Execution"),
    FUTURES_TRADING("futures_trading", "Futures Trading", "Futures", Icons.AutoMirrored.Filled.TrendingUp, "Execution"),
    OPEN_POSITIONS("open_positions", "Open Positions", "Positions", Icons.AutoMirrored.Filled.ViewList, "Portfolio"),
    ORDER_HISTORY("order_history", "Order History", "History", Icons.Filled.History, "Portfolio"),
    AI_NEWS("ai_news", "AI News Center", "News", Icons.Filled.Newspaper, "Intelligence"),
    LONG_SHORT("long_short", "Long/Short Intelligence", "L/S Intel", Icons.Filled.SwapHoriz, "Intelligence"),
    PNL_ANALYTICS("pnl_analytics", "Profit & Loss Analytics", "Analytics", Icons.Filled.Analytics, "Portfolio"),
    RISK_MANAGEMENT("risk_management", "Risk Management", "Risk", Icons.Filled.Security, "Control"),
    API_SETTINGS("api_settings", "API Connection Settings", "API Keys", Icons.Filled.Key, "Control"),
    BOT_CONFIG("bot_config", "Bot Configuration", "Bot", Icons.Filled.Settings, "Control"),
    EMERGENCY_STOP("emergency_stop", "Emergency STOP", "STOP", Icons.Filled.Warning, "Safety")
}

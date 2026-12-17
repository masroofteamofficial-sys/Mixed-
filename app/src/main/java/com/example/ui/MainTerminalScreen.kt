package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.repository.TradingRepository
import com.example.notifications.TerminalNotificationHelper
import com.example.security.SecretVault
import com.example.ui.auth.signOut
import com.example.ui.navigation.TerminalRoute
import com.example.ui.screens.AiMarketIntelligenceScreen
import com.example.ui.screens.AiNewsCenterScreen
import com.example.ui.screens.ApiConnectionSettingsScreen
import com.example.ui.screens.BotConfigurationScreen
import com.example.ui.screens.CoinAnalysisScreen
import com.example.ui.screens.EmergencyStopScreen
import com.example.ui.screens.ExecutionTicketScreen
import com.example.ui.screens.LongShortIntelligenceScreen
import com.example.ui.screens.MainDashboardScreen
import com.example.ui.screens.MarketScannerScreen
import com.example.ui.screens.OpenPositionsScreen
import com.example.ui.screens.OrderHistoryScreen
import com.example.ui.screens.PnlAnalyticsScreen
import com.example.ui.screens.RiskManagementScreen
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanVector
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTerminalScreen(
    currentUserId: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val accountLabel = remember(currentUserId) {
        Firebase.auth.currentUser?.email?.takeIf { it.isNotBlank() }
            ?: "Account ${currentUserId.take(10)}"
    }

    val vm: TradingViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val appCtx = context.applicationContext
                val dbId = appCtx.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                TradingViewModel(
                    currentUserId = currentUserId,
                    repository = TradingRepository(db),
                    secretVault = SecretVault(appCtx, currentUserId),
                    notificationHelper = TerminalNotificationHelper(appCtx)
                )
            }
        }
    )

    var currentRoute by remember { mutableStateOf(TerminalRoute.DASHBOARD) }
    var showModuleSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = currentRoute != TerminalRoute.DASHBOARD) {
        currentRoute = TerminalRoute.DASHBOARD
    }

    val snapshots by vm.snapshots.collectAsStateWithLifecycle()
    val selectedSymbol by vm.selectedSymbol.collectAsStateWithLifecycle()
    val selectedIndicators by vm.selectedIndicators.collectAsStateWithLifecycle()
    val aiReportsMap by vm.aiReportsMap.collectAsStateWithLifecycle()
    val newsItems by vm.newsItems.collectAsStateWithLifecycle()
    val newsNote by vm.newsNote.collectAsStateWithLifecycle()
    val tradesState by vm.tradesState.collectAsStateWithLifecycle()
    val riskProfile by vm.riskProfile.collectAsStateWithLifecycle()
    val botConfig by vm.botConfig.collectAsStateWithLifecycle()
    val auditLogs by vm.auditLogs.collectAsStateWithLifecycle()
    val credStatus by vm.credentialStatus.collectAsStateWithLifecycle()
    val balances by vm.balanceSummary.collectAsStateWithLifecycle()
    val lastScanMs by vm.lastScanMs.collectAsStateWithLifecycle()
    val isScanning by vm.isScanning.collectAsStateWithLifecycle()
    val isAnalyzingAi by vm.isAnalyzingAi.collectAsStateWithLifecycle()
    val statusBanner by vm.statusBanner.collectAsStateWithLifecycle()
    val lastRiskCheck by vm.lastRiskCheck.collectAsStateWithLifecycle()
    val engineState by vm.engineState.collectAsStateWithLifecycle()
    val decisionTraces by vm.decisionTraces.collectAsStateWithLifecycle()

    val trades = (tradesState as? UiState.Success)?.data.orEmpty()

    val primaryNavRoutes = listOf(
        TerminalRoute.DASHBOARD,
        TerminalRoute.AI_INTELLIGENCE,
        TerminalRoute.SPOT_TRADING,
        TerminalRoute.FUTURES_TRADING,
        TerminalRoute.PNL_ANALYTICS
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val useRail = maxWidth >= 700.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(
                    containerColor = ObsidianSurface,
                    modifier = Modifier.border(1.dp, ObsidianBorder)
                ) {
                    Spacer(Modifier.height(12.dp))
                    primaryNavRoutes.forEach { route ->
                        NavigationRailItem(
                            selected = currentRoute == route,
                            onClick = { currentRoute = route },
                            icon = { Icon(route.icon, contentDescription = route.shortLabel) },
                            label = { Text(route.shortLabel, maxLines = 1) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    NavigationRailItem(
                        selected = currentRoute == TerminalRoute.EMERGENCY_STOP,
                        onClick = { currentRoute = TerminalRoute.EMERGENCY_STOP },
                        icon = { Icon(Icons.Filled.Warning, contentDescription = "STOP", tint = CrimsonRisk) },
                        label = { Text("STOP", color = CrimsonRisk) }
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            Scaffold(
                containerColor = ObsidianBg,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianSurface),
                        title = {
                            Column {
                                Text(
                                    text = currentRoute.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val activeMode = botConfig.safeOperatingMode()
                                Text(
                                    text = "${activeMode.label} • ${
                                        when {
                                            riskProfile.emergencyStopActive -> "STOP ACTIVE"
                                            activeMode.isLive -> "LIVE REAL CAPITAL"
                                            else -> "Demo/Safe Guarded"
                                        }
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        riskProfile.emergencyStopActive || activeMode.isLive -> CrimsonRisk
                                        else -> CyanVector
                                    }
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = { currentRoute = TerminalRoute.EMERGENCY_STOP },
                                modifier = Modifier.testTag("topbar_emergency_stop_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = "Emergency STOP",
                                    tint = CrimsonRisk,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            IconButton(
                                onClick = { showModuleSheet = true },
                                modifier = Modifier.testTag("all_modules_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GridView,
                                    contentDescription = "All 15 Terminal Screens",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(containerColor = ObsidianSurface) {
                            primaryNavRoutes.forEach { route ->
                                NavigationBarItem(
                                    selected = currentRoute == route,
                                    onClick = { currentRoute = route },
                                    icon = { Icon(route.icon, contentDescription = route.shortLabel) },
                                    label = { Text(route.shortLabel, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    statusBanner?.let { banner ->
                        Snackbar(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            action = {
                                TextButton(onClick = { vm.dismissBanner() }) { Text("OK") }
                            }
                        ) {
                            Text(banner, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (tradesState is UiState.Error) {
                        Surface(
                            color = CrimsonDim,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = (tradesState as UiState.Error).message,
                                color = CrimsonRisk,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.widthIn(max = 900.dp).fillMaxSize()) {
                        when (currentRoute) {
                            TerminalRoute.DASHBOARD -> MainDashboardScreen(
                                vm = vm, snapshots = snapshots, trades = trades,
                                riskProfile = riskProfile, botConfig = botConfig,
                                balances = balances, lastScanMs = lastScanMs,
                                isScanning = isScanning,
                                engineState = engineState,
                                decisionTraces = decisionTraces,
                                onNavigate = { currentRoute = it }
                            )
                            TerminalRoute.AI_INTELLIGENCE -> AiMarketIntelligenceScreen(
                                vm = vm, snapshots = snapshots, reportsMap = aiReportsMap,
                                selectedSymbol = selectedSymbol, isAnalyzingAi = isAnalyzingAi,
                                decisionTraces = decisionTraces,
                                onNavigateToCoin = { currentRoute = TerminalRoute.COIN_ANALYSIS }
                            )
                            TerminalRoute.MARKET_SCANNER -> MarketScannerScreen(
                                vm = vm, snapshots = snapshots, isScanning = isScanning,
                                onOpenCoin = { currentRoute = TerminalRoute.COIN_ANALYSIS }
                            )
                            TerminalRoute.COIN_ANALYSIS -> CoinAnalysisScreen(
                                vm = vm, snapshots = snapshots, selectedSymbol = selectedSymbol,
                                indicators = selectedIndicators, report = aiReportsMap[selectedSymbol],
                                isAnalyzingAi = isAnalyzingAi
                            )
                            TerminalRoute.SPOT_TRADING -> ExecutionTicketScreen(
                                isFuturesScreen = false, vm = vm, snapshots = snapshots,
                                selectedSymbol = selectedSymbol, riskProfile = riskProfile,
                                balances = balances, lastRiskCheck = lastRiskCheck
                            )
                            TerminalRoute.FUTURES_TRADING -> ExecutionTicketScreen(
                                isFuturesScreen = true, vm = vm, snapshots = snapshots,
                                selectedSymbol = selectedSymbol, riskProfile = riskProfile,
                                balances = balances, lastRiskCheck = lastRiskCheck
                            )
                            TerminalRoute.OPEN_POSITIONS -> OpenPositionsScreen(
                                vm = vm, trades = trades, snapshots = snapshots
                            )
                            TerminalRoute.ORDER_HISTORY -> OrderHistoryScreen(trades = trades)
                            TerminalRoute.AI_NEWS -> AiNewsCenterScreen(
                                vm = vm, newsItems = newsItems, newsNote = newsNote
                            )
                            TerminalRoute.LONG_SHORT -> LongShortIntelligenceScreen(snapshots = snapshots)
                            TerminalRoute.PNL_ANALYTICS -> PnlAnalyticsScreen(
                                vm = vm, selectedSymbol = selectedSymbol
                            )
                            TerminalRoute.RISK_MANAGEMENT -> RiskManagementScreen(
                                vm = vm, riskProfile = riskProfile
                            )
                            TerminalRoute.API_SETTINGS -> ApiConnectionSettingsScreen(
                                vm = vm,
                                credStatus = credStatus,
                                balances = balances,
                                riskProfile = riskProfile,
                                accountLabel = accountLabel,
                                onSignOut = { signOut(credentialManager, scope) }
                            )
                            TerminalRoute.BOT_CONFIG -> BotConfigurationScreen(
                                vm = vm,
                                botConfig = botConfig,
                                riskProfile = riskProfile,
                                credStatus = credStatus,
                                accountLabel = accountLabel,
                                onSignOut = { signOut(credentialManager, scope) }
                            )
                            TerminalRoute.EMERGENCY_STOP -> EmergencyStopScreen(
                                vm = vm, riskProfile = riskProfile, auditLogs = auditLogs
                            )
                        }
                    }
                }
            }
        }
    }

    if (showModuleSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModuleSheet = false },
            containerColor = ObsidianSurface
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Mix Masti — All 15 Screens", style = MaterialTheme.typography.titleMedium)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(420.dp)
                ) {
                    items(TerminalRoute.entries) { route ->
                        Surface(
                            color = if (currentRoute == route) ObsidianSurfaceElevated else ObsidianBg,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 52.dp)
                                .border(
                                    1.dp,
                                    if (route == TerminalRoute.EMERGENCY_STOP) CrimsonRisk else ObsidianBorder,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    currentRoute = route
                                    showModuleSheet = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    route.icon,
                                    contentDescription = route.title,
                                    tint = if (route == TerminalRoute.EMERGENCY_STOP) CrimsonRisk else CyanVector,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = route.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (route == TerminalRoute.EMERGENCY_STOP) CrimsonRisk else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

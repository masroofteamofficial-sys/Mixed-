package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.exchange.BinanceFuturesDemoAdapter
import com.example.data.exchange.BinanceFuturesLiveAdapter
import com.example.data.exchange.BinanceSpotDemoAdapter
import com.example.data.exchange.BinanceSpotLiveAdapter
import com.example.data.exchange.ProtectiveOrdersResult
import com.example.data.model.AiAnalysisReport
import com.example.data.model.AiReportDoc
import com.example.data.model.AuditLogDoc
import com.example.data.model.AutonomousDecisionTrace
import com.example.data.model.AutonomousEngineState
import com.example.data.model.BotConfigDoc
import com.example.data.model.DecisionOutcome
import com.example.data.model.EnginePhase
import com.example.data.model.ExchangeBalanceSummary
import com.example.data.model.FeeSource
import com.example.data.model.LedgerMode
import com.example.data.model.MarketSnapshot
import com.example.data.model.MultiTimeframeIndicators
import com.example.data.model.NewsItem
import com.example.data.model.OperatingMode
import com.example.data.model.OrderSide
import com.example.data.model.OrderType
import com.example.data.model.PerformanceReport
import com.example.data.model.RiskCheckResult
import com.example.data.model.RiskProfileDoc
import com.example.data.model.SignalDirection
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import com.example.data.network.MarketDataAdapters
import com.example.data.network.NewsIntelligenceEngine
import com.example.data.repository.TradingRepository
import com.example.domain.quant.FeeEngine
import com.example.domain.quant.HybridAiDecisionEngine
import com.example.domain.quant.PaperAndBacktestEngine
import com.example.domain.quant.RiskEngine
import com.example.domain.quant.TechnicalAnalysisEngine
import com.example.notifications.TerminalNotificationHelper
import com.example.security.ExchangeCredentialStatus
import com.example.security.SecretVault
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class TradingViewModel(
    private val currentUserId: String,
    private val repository: TradingRepository,
    private val secretVault: SecretVault,
    private val notificationHelper: TerminalNotificationHelper,
    private val marketAdapters: MarketDataAdapters = MarketDataAdapters(),
    private val newsEngine: NewsIntelligenceEngine = NewsIntelligenceEngine(),
    private val technicalEngine: TechnicalAnalysisEngine = TechnicalAnalysisEngine(),
    private val feeEngine: FeeEngine = FeeEngine(),
    private val riskEngine: RiskEngine = RiskEngine(),
    private val aiEngine: HybridAiDecisionEngine = HybridAiDecisionEngine(feeEngine),
    private val paperBacktestEngine: PaperAndBacktestEngine = PaperAndBacktestEngine(technicalEngine, feeEngine),
    private val spotDemoAdapter: BinanceSpotDemoAdapter = BinanceSpotDemoAdapter(),
    private val futuresDemoAdapter: BinanceFuturesDemoAdapter = BinanceFuturesDemoAdapter(),
    private val spotLiveAdapter: BinanceSpotLiveAdapter = BinanceSpotLiveAdapter(),
    private val futuresLiveAdapter: BinanceFuturesLiveAdapter = BinanceFuturesLiveAdapter()
) : ViewModel() {

    private val _snapshots = MutableStateFlow<List<MarketSnapshot>>(emptyList())
    val snapshots: StateFlow<List<MarketSnapshot>> = _snapshots.asStateFlow()

    private val _selectedSymbol = MutableStateFlow("BTCUSDT")
    val selectedSymbol: StateFlow<String> = _selectedSymbol.asStateFlow()

    private val _selectedIndicators = MutableStateFlow<MultiTimeframeIndicators?>(null)
    val selectedIndicators: StateFlow<MultiTimeframeIndicators?> = _selectedIndicators.asStateFlow()

    private val _aiReportsMap = MutableStateFlow<Map<String, AiAnalysisReport>>(emptyMap())
    val aiReportsMap: StateFlow<Map<String, AiAnalysisReport>> = _aiReportsMap.asStateFlow()

    private val _newsItems = MutableStateFlow<List<NewsItem>>(emptyList())
    val newsItems: StateFlow<List<NewsItem>> = _newsItems.asStateFlow()

    private val _newsNote = MutableStateFlow<String?>(null)
    val newsNote: StateFlow<String?> = _newsNote.asStateFlow()

    private val _credentialStatus = MutableStateFlow(secretVault.getStatus())
    val credentialStatus: StateFlow<ExchangeCredentialStatus> = _credentialStatus.asStateFlow()

    private val _balanceSummary = MutableStateFlow(ExchangeBalanceSummary())
    val balanceSummary: StateFlow<ExchangeBalanceSummary> = _balanceSummary.asStateFlow()

    private val _backtestTrades = MutableStateFlow<List<TradeRecordDoc>>(emptyList())
    val backtestTrades: StateFlow<List<TradeRecordDoc>> = _backtestTrades.asStateFlow()

    private val _lastScanMs = MutableStateFlow(0L)
    val lastScanMs: StateFlow<Long> = _lastScanMs.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isAnalyzingAi = MutableStateFlow(false)
    val isAnalyzingAi: StateFlow<Boolean> = _isAnalyzingAi.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lastRiskCheck = MutableStateFlow<RiskCheckResult?>(null)
    val lastRiskCheck: StateFlow<RiskCheckResult?> = _lastRiskCheck.asStateFlow()

    private val _engineState = MutableStateFlow(AutonomousEngineState())
    val engineState: StateFlow<AutonomousEngineState> = _engineState.asStateFlow()

    private val _decisionTraces = MutableStateFlow<List<AutonomousDecisionTrace>>(emptyList())
    val decisionTraces: StateFlow<List<AutonomousDecisionTrace>> = _decisionTraces.asStateFlow()

    private val inFlightClientOrderIds = mutableSetOf<String>()
    private var spotFeeScheduleBps: Pair<Double, Double>? = null
    private var futuresFeeScheduleBps: Pair<Double, Double>? = null
    private var spotLiveFeeScheduleBps: Pair<Double, Double>? = null
    private var futuresLiveFeeScheduleBps: Pair<Double, Double>? = null
    private var workerJob: Job? = null
    private var tickerJob: Job? = null

    val tradesState: StateFlow<UiState<List<TradeRecordDoc>>> = repository.observeTrades()
        .map<List<TradeRecordDoc>, UiState<List<TradeRecordDoc>>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            val root = fsErr ?: error
            Log.w(TAG, "Error observing trades", root)
            emit(UiState.Error(root.message ?: "Failed to load trades"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val riskProfile: StateFlow<RiskProfileDoc> = repository.observeRiskProfile()
        .map { it ?: RiskProfileDoc(userId = currentUserId) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(RiskProfileDoc(userId = currentUserId))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RiskProfileDoc(userId = currentUserId))

    val botConfig: StateFlow<BotConfigDoc> = repository.observeBotConfig()
        .map { it ?: BotConfigDoc(userId = currentUserId) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(BotConfigDoc(userId = currentUserId))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), BotConfigDoc(userId = currentUserId))

    val auditLogs: StateFlow<List<AuditLogDoc>> = repository.observeAuditLogs()
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val savedAiReports: StateFlow<List<AiReportDoc>> = repository.observeAiReports()
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        viewModelScope.launch {
            repository.ensureDefaultProfiles()
        }
        startLiveTickerStream()
        startWorkerLoop()
        viewModelScope.launch {
            refreshNews()
            syncDemoBalances()
            syncLiveBalances()
        }
    }

    private fun startLiveTickerStream() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            marketAdapters.observeLiveTickerStream()
                .catch { e -> Log.w(TAG, "Ticker stream warning: ${e.message}") }
                .collect { livePrices ->
                    val current = _snapshots.value
                    if (current.isNotEmpty()) {
                        val now = System.currentTimeMillis()
                        _snapshots.value = current.map { snap ->
                            val newPrice = livePrices[snap.symbol]
                            if (newPrice != null && newPrice > 0.0) {
                                snap.copy(lastPrice = newPrice, updatedAtMs = now, isStale = false, staleReason = null)
                            } else snap
                        }
                    }
                }
        }
    }

    private fun startWorkerLoop() {
        workerJob?.cancel()
        workerJob = viewModelScope.launch {
            while (isActive) {
                refreshMarketScan()
                val intervalSec = botConfig.value.scanIntervalSeconds.coerceIn(10, 120)
                delay(intervalSec * 1000L)
            }
        }
    }

    fun selectSymbol(symbol: String) {
        _selectedSymbol.value = symbol
        viewModelScope.launch {
            loadIndicatorsForSymbol(symbol)
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    suspend fun refreshMarketScan() {
        if (_isScanning.value) return
        _isScanning.value = true
        val cfg = botConfig.value
        val risk = riskProfile.value
        try {
            if (cfg.botRunning && !risk.emergencyStopActive) {
                _engineState.value = _engineState.value.copy(
                    phase = EnginePhase.SCANNING,
                    statusMessage = "Scanning Binance, Bybit & OKX feeds in ${cfg.safeOperatingMode().label}..."
                )
            }
            val marketList = marketAdapters.fetchMultiExchangeSnapshots()
            if (marketList.isNotEmpty()) {
                _snapshots.value = marketList
                _lastScanMs.value = System.currentTimeMillis()
            }
            loadIndicatorsForSymbol(_selectedSymbol.value)
            evaluateOpenPositionsAgainstMarket(marketList)

            val freshCfg = botConfig.value
            val freshRisk = riskProfile.value
            if (freshCfg.botRunning && !freshRisk.emergencyStopActive) {
                runAutoScalpCycle(marketList, freshCfg, freshRisk)
            } else if (freshRisk.emergencyStopActive) {
                _engineState.value = _engineState.value.copy(
                    phase = EnginePhase.EMERGENCY_STOP,
                    statusMessage = "Global Emergency STOP is active. All autonomous entries blocked."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Market scan failed", e)
            val errMsg = "Connection/data issue during market scan: ${e.localizedMessage ?: "network error"}"
            _statusBanner.value = errMsg
            if (cfg.botRunning) {
                autoPauseEngine("Auto-paused: $errMsg")
            }
        } finally {
            _isScanning.value = false
        }
    }

    private suspend fun loadIndicatorsForSymbol(symbol: String) = coroutineScope {
        val c1 = async { marketAdapters.fetchCandles(symbol, "1m", 120) }
        val c5 = async { marketAdapters.fetchCandles(symbol, "5m", 120) }
        val c15 = async { marketAdapters.fetchCandles(symbol, "15m", 120) }
        val c1h = async { marketAdapters.fetchCandles(symbol, "1h", 210) }
        val mtf = technicalEngine.analyzeMultiTimeframe(symbol, c1.await(), c5.await(), c15.await(), c1h.await())
        _selectedIndicators.value = mtf

        val snap = _snapshots.value.firstOrNull { it.symbol == symbol } ?: return@coroutineScope
        val mode = botConfig.value.safeOperatingMode()
        val feePair = feePairForMode(mode)
        val equity = activeEquityForMode(mode)
        val detReport = aiEngine.computeDeterministicReport(
            snapshot = snap,
            indicators = mtf,
            news = _newsItems.value,
            operatingMode = mode,
            riskProfile = riskProfile.value,
            equityUsdt = equity,
            exchangeMakerBps = feePair?.first,
            exchangeTakerBps = feePair?.second
        )
        _aiReportsMap.value = _aiReportsMap.value + (symbol to detReport)
    }

    fun analyzeSelectedCoinWithAi(useGemini: Boolean = true) {
        viewModelScope.launch {
            _isAnalyzingAi.value = true
            try {
                val symbol = _selectedSymbol.value
                val snap = _snapshots.value.firstOrNull { it.symbol == symbol }
                if (snap == null) {
                    _statusBanner.value = "Waiting for live market snapshot for $symbol."
                    return@launch
                }
                if (_selectedIndicators.value?.symbol != symbol) {
                    loadIndicatorsForSymbol(symbol)
                }
                val mtf = _selectedIndicators.value ?: return@launch
                val mode = botConfig.value.safeOperatingMode()
                val feePair = feePairForMode(mode)
                val report = aiEngine.evaluateCandidate(
                    snapshot = snap,
                    indicators = mtf,
                    news = _newsItems.value,
                    operatingMode = mode,
                    riskProfile = riskProfile.value,
                    equityUsdt = activeEquityForMode(mode),
                    useGeminiOverlay = useGemini,
                    exchangeMakerBps = feePair?.first,
                    exchangeTakerBps = feePair?.second
                )
                _aiReportsMap.value = _aiReportsMap.value + (symbol to report)
                repository.saveAiReport(
                    AiReportDoc(
                        userId = currentUserId,
                        symbol = report.symbol,
                        direction = report.direction.name,
                        currentPrice = report.currentPrice,
                        entryPrice = report.entryPrice,
                        stopLoss = report.stopLoss,
                        takeProfit = report.takeProfit,
                        riskReward = report.riskRewardRatio,
                        estimatedNetProfitPct = report.estimatedNetProfitPct,
                        confidenceScore = report.signalConfidence,
                        providerUsed = if (report.providerUsed.contains("GEMINI")) "GEMINI_AI_LOGIC" else "QUANT_DETERMINISTIC",
                        summary = report.reasons.joinToString(" | ").ifBlank { report.calibrationNote }
                    )
                )
                if (botConfig.value.notifyHighConfidence &&
                    report.direction != SignalDirection.NO_TRADE &&
                    report.signalConfidence >= botConfig.value.minConfidenceScore
                ) {
                    notificationHelper.postAlert(
                        "High-Confidence ${report.direction.name}: ${report.symbol}",
                        "Entry $${"%.2f".format(report.entryPrice)} | Net R:R ${"%.2f".format(report.riskRewardRatio)} | Conf ${"%.0f".format(report.signalConfidence * 100)}%"
                    )
                }
                _statusBanner.value = "AI Report updated for $symbol (${report.direction.name})."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = "AI analysis error: ${e.localizedMessage}"
            } finally {
                _isAnalyzingAi.value = false
            }
        }
    }

    fun refreshNews() {
        viewModelScope.launch {
            try {
                val (items, note) = newsEngine.fetchAndAnalyzeNews()
                _newsItems.value = items
                _newsNote.value = note
                val highImpact = items.firstOrNull { !it.isDuplicate && !it.isStale && it.impactLevel.name == "HIGH" }
                if (highImpact != null && botConfig.value.notifyNews) {
                    notificationHelper.postAlert(
                        "Macro/Crypto Alert (${highImpact.publisher})",
                        highImpact.headline
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _newsNote.value = "News fetch failed: ${e.localizedMessage}"
            }
        }
    }

    private suspend fun runAutoScalpCycle(
        snapshots: List<MarketSnapshot>,
        cfg: BotConfigDoc,
        risk: RiskProfileDoc
    ) {
        val mode = cfg.safeOperatingMode()
        val creds = secretVault.getStatus()
        val hasModeCreds = hasCredentialsForMode(mode, creds)
        val liveSafetyConfirmed = creds.liveIpRestrictedConfirmed && creds.liveWithdrawalsDisabledConfirmed
        val allTrades = (tradesState.value as? UiState.Success)?.data.orEmpty()
        val ledgerMode = ledgerModeFor(mode)
        val ledgerTrades = allTrades.filter { it.safeLedgerMode() == ledgerMode }
        val equity = activeEquityForMode(mode)

        val breaker = riskEngine.evaluateAccountCircuitBreakers(
            snapshots = snapshots,
            operatingMode = mode,
            riskProfile = risk,
            equityUsdt = equity,
            ledgerTrades = ledgerTrades,
            credentialsConfiguredForMode = hasModeCreds,
            liveSafetyConfirmed = liveSafetyConfirmed
        )
        if (breaker.shouldAutoPause) {
            autoPauseEngine(breaker.reason ?: "Autonomous risk circuit breaker triggered.")
            return
        }

        _engineState.value = _engineState.value.copy(
            phase = EnginePhase.EVALUATING_AI,
            statusMessage = "Evaluating 4-TF technicals, news sentiment, positioning & fees (${mode.label})..."
        )

        val openSymbols = ledgerTrades
            .filter { it.safeStatus() == TradeStatus.OPEN }
            .map { it.symbol }
            .toSet()

        val eligible = snapshots
            .filter { !it.isStale && it.spreadBps <= risk.maxSpreadBps && it.volume24hUsdt >= risk.minLiquidityUsdt }
            .sortedBy { it.spreadBps }
            .take(5)

        var executedCount = 0
        var skippedCount = 0
        val cycleTraces = mutableListOf<AutonomousDecisionTrace>()

        for (snap in eligible) {
            if (snap.symbol in openSymbols) {
                skippedCount++
                cycleTraces.add(
                    AutonomousDecisionTrace(
                        id = "${snap.symbol}_${System.currentTimeMillis()}",
                        symbol = snap.symbol,
                        direction = SignalDirection.NO_TRADE,
                        outcome = DecisionOutcome.SKIPPED,
                        modeLabel = mode.label,
                        confidence = 0.0,
                        netRiskReward = 0.0,
                        estimatedNetProfitPct = 0.0,
                        totalCostUsdt = 0.0,
                        technicalSummary = "Open position already active on ${snap.symbol}",
                        newsSummary = "Skipped duplicate exposure",
                        positioningSummary = "Spread ${"%.1f".format(snap.spreadBps)} bps",
                        riskGateSummary = "Duplicate symbol guard active"
                    )
                )
                continue
            }

            val c1 = marketAdapters.fetchCandles(snap.symbol, "1m", 100)
            val c5 = marketAdapters.fetchCandles(snap.symbol, "5m", 100)
            val c15 = marketAdapters.fetchCandles(snap.symbol, "15m", 100)
            val c1h = marketAdapters.fetchCandles(snap.symbol, "1h", 205)
            val mtf = technicalEngine.analyzeMultiTimeframe(snap.symbol, c1, c5, c15, c1h)
            val feePair = feePairForMode(mode)

            val detReport = aiEngine.computeDeterministicReport(
                snapshot = snap,
                indicators = mtf,
                news = _newsItems.value,
                operatingMode = mode,
                riskProfile = risk,
                equityUsdt = equity,
                exchangeMakerBps = feePair?.first,
                exchangeTakerBps = feePair?.second
            )

            // Run Gemini AI overlay only when deterministic quant finds a directional setup (never LLM alone)
            val report = if (detReport.direction != SignalDirection.NO_TRADE &&
                detReport.signalConfidence >= (cfg.minConfidenceScore * 0.85)
            ) {
                aiEngine.evaluateCandidate(
                    snapshot = snap,
                    indicators = mtf,
                    news = _newsItems.value,
                    operatingMode = mode,
                    riskProfile = risk,
                    equityUsdt = equity,
                    useGeminiOverlay = true,
                    exchangeMakerBps = feePair?.first,
                    exchangeTakerBps = feePair?.second
                )
            } else detReport

            _aiReportsMap.value = _aiReportsMap.value + (snap.symbol to report)

            val techLine = "MTF ${mtf.alignedTrend.name} (5m RSI ${"%.0f".format(mtf.tf5m.rsi14)}, 15m=${mtf.tf15m.trendBias.name}, 1h=${mtf.tf1h.trendBias.name})"
            val newsLine = report.relevantNews.firstOrNull() ?: "No breaking news impact"
            val posLine = "${report.longShortPositioning} • Fund ${"%.4f".format(snap.fundingRate * 100)}%"

            if (report.direction == SignalDirection.NO_TRADE ||
                report.signalConfidence < cfg.minConfidenceScore ||
                report.riskRewardRatio < cfg.minRiskReward
            ) {
                skippedCount++
                val skipReason = when {
                    report.direction == SignalDirection.NO_TRADE -> report.reasons.lastOrNull() ?: "Mixed signals / fee hurdle"
                    report.signalConfidence < cfg.minConfidenceScore -> "Confidence ${"%.0f".format(report.signalConfidence * 100)}% < min ${"%.0f".format(cfg.minConfidenceScore * 100)}%"
                    else -> "Net R:R ${"%.2f".format(report.riskRewardRatio)} < min ${"%.2f".format(cfg.minRiskReward)}"
                }
                cycleTraces.add(
                    AutonomousDecisionTrace(
                        id = "${snap.symbol}_${System.currentTimeMillis()}",
                        symbol = snap.symbol,
                        direction = report.direction,
                        outcome = DecisionOutcome.SKIPPED,
                        modeLabel = mode.label,
                        confidence = report.signalConfidence,
                        netRiskReward = report.riskRewardRatio,
                        estimatedNetProfitPct = report.estimatedNetProfitPct,
                        totalCostUsdt = report.feeBreakdown.totalCostUsdt,
                        technicalSummary = techLine,
                        newsSummary = newsLine,
                        positioningSummary = posLine,
                        riskGateSummary = "SKIPPED: $skipReason"
                    )
                )
                continue
            }

            _engineState.value = _engineState.value.copy(
                phase = EnginePhase.EXECUTING,
                statusMessage = "Validating Risk & Fees for ${report.direction.name} ${snap.symbol}..."
            )
            val side = if (report.direction == SignalDirection.LONG) OrderSide.LONG else OrderSide.SHORT
            val orderType = if (cfg.allowMarketOrders && snap.spreadBps <= cfg.maxSlippageBps) OrderType.MARKET else OrderType.LIMIT
            val execOutcome = executeTradeInternal(
                symbol = snap.symbol,
                operatingMode = mode,
                side = side,
                orderType = orderType,
                entryPrice = report.entryPrice,
                stopLoss = report.stopLoss,
                takeProfit = report.takeProfit,
                reason = "AutoScalp (${report.providerUsed}): ${report.reasons.firstOrNull().orEmpty()}"
            )
            if (execOutcome.executed) {
                executedCount++
            } else {
                skippedCount++
            }
            cycleTraces.add(
                AutonomousDecisionTrace(
                    id = "${snap.symbol}_${System.currentTimeMillis()}",
                    symbol = snap.symbol,
                    direction = report.direction,
                    outcome = if (execOutcome.executed) DecisionOutcome.EXECUTED else DecisionOutcome.BLOCKED_RISK,
                    modeLabel = mode.label,
                    confidence = report.signalConfidence,
                    netRiskReward = report.riskRewardRatio,
                    estimatedNetProfitPct = report.estimatedNetProfitPct,
                    totalCostUsdt = report.feeBreakdown.totalCostUsdt,
                    technicalSummary = techLine,
                    newsSummary = newsLine,
                    positioningSummary = posLine,
                    riskGateSummary = execOutcome.detail
                )
            )
        }

        if (cycleTraces.isNotEmpty()) {
            _decisionTraces.value = (cycleTraces + _decisionTraces.value).take(40)
        }

        // Only update idle running banner if we did not auto-pause during execution
        if (botConfig.value.botRunning) {
            _engineState.value = _engineState.value.copy(
                phase = EnginePhase.SCANNING,
                statusMessage = "Autonomous ${mode.label} active • Scanned ${eligible.size} pairs (Executed $executedCount, Skipped $skippedCount)",
                autoPauseReason = null,
                lastCycleAtMs = System.currentTimeMillis(),
                symbolsScanned = eligible.size,
                executedInLastCycle = executedCount,
                skippedInLastCycle = skippedCount
            )
        }
    }

    private suspend fun autoPauseEngine(reason: String) {
        val currentCfg = botConfig.value
        if (currentCfg.botRunning || currentCfg.autoScalpingEnabled) {
            repository.saveBotConfig(
                currentCfg.copy(
                    botRunning = false,
                    autoScalpingEnabled = false
                )
            )
        }
        val mode = currentCfg.safeOperatingMode()
        _engineState.value = _engineState.value.copy(
            phase = EnginePhase.AUTO_PAUSED,
            statusMessage = "Engine auto-paused for capital protection.",
            autoPauseReason = reason,
            lastCycleAtMs = System.currentTimeMillis()
        )
        _decisionTraces.value = (listOf(
            AutonomousDecisionTrace(
                id = "pause_${System.currentTimeMillis()}",
                symbol = "ENGINE",
                direction = SignalDirection.NO_TRADE,
                outcome = DecisionOutcome.AUTO_PAUSED,
                modeLabel = mode.label,
                confidence = 0.0,
                netRiskReward = 0.0,
                estimatedNetProfitPct = 0.0,
                totalCostUsdt = 0.0,
                technicalSummary = "Autonomous loop halted",
                newsSummary = "Safety circuit breaker",
                positioningSummary = mode.label,
                riskGateSummary = reason
            )
        ) + _decisionTraces.value).take(40)
        _statusBanner.value = reason
        repository.appendAuditLog("RISK", "WARN", reason)
        if (currentCfg.notifyRiskEvents) {
            notificationHelper.postAlert("Mix Masti Auto-Paused", reason)
        }
    }

    fun executeManualOrAiTrade(
        symbol: String,
        operatingMode: OperatingMode,
        side: OrderSide,
        orderType: OrderType,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit: Double,
        reason: String
    ) {
        viewModelScope.launch {
            executeTradeInternal(symbol, operatingMode, side, orderType, entryPrice, stopLoss, takeProfit, reason)
        }
    }

    private data class ExecutionOutcome(val executed: Boolean, val detail: String)

    private suspend fun executeTradeInternal(
        symbol: String,
        operatingMode: OperatingMode,
        side: OrderSide,
        orderType: OrderType,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit: Double,
        reason: String
    ): ExecutionOutcome {
        val snap = _snapshots.value.firstOrNull { it.symbol == symbol }
        if (snap == null) {
            val msg = "Cannot place order: no live snapshot for $symbol."
            _statusBanner.value = msg
            return ExecutionOutcome(false, msg)
        }
        val risk = riskProfile.value
        val cfg = botConfig.value
        val credStatus = secretVault.getStatus()
        val ledgerMode = ledgerModeFor(operatingMode)
        val allTrades = (tradesState.value as? UiState.Success)?.data.orEmpty()
        val ledgerTrades = allTrades.filter { it.safeLedgerMode() == ledgerMode }
        val demoClosedCount = allTrades.count {
            it.safeStatus() == TradeStatus.CLOSED &&
                (it.safeLedgerMode() == LedgerMode.SPOT_DEMO || it.safeLedgerMode() == LedgerMode.FUTURES_DEMO)
        }
        val equity = activeEquityForMode(operatingMode)
        val signalDir = if (side == OrderSide.SHORT || side == OrderSide.SELL) SignalDirection.SHORT else SignalDirection.LONG

        val feePair = feePairForMode(operatingMode)
        val previewFee = feeEngine.estimateTradeCosts(
            snapshot = snap,
            notionalUsdt = max(50.0, equity * 0.05),
            entryOrderType = orderType,
            exitOrderType = OrderType.LIMIT,
            isFutures = operatingMode.isFutures,
            estimatedHoldingMinutes = 20,
            riskProfile = risk,
            exchangeMakerBps = feePair?.first,
            exchangeTakerBps = feePair?.second
        )

        val filters = when (operatingMode) {
            OperatingMode.SPOT_DEMO -> spotDemoAdapter.getSymbolFilters(symbol)
            OperatingMode.SPOT_LIVE -> spotLiveAdapter.getSymbolFilters(symbol)
            OperatingMode.FUTURES_DEMO -> futuresDemoAdapter.getSymbolFilters(symbol)
            OperatingMode.FUTURES_LIVE -> futuresLiveAdapter.getSymbolFilters(symbol)
            OperatingMode.PAPER -> com.example.data.exchange.SymbolFilters(symbol)
        }

        val liveCredsConfigured = when (operatingMode) {
            OperatingMode.SPOT_LIVE -> credStatus.spotLiveConfigured
            OperatingMode.FUTURES_LIVE -> credStatus.futuresLiveConfigured
            else -> false
        }
        val liveSafetyConfirmed = credStatus.liveIpRestrictedConfirmed && credStatus.liveWithdrawalsDisabledConfirmed

        val riskCheck = riskEngine.evaluateTradeProposal(
            snapshot = snap,
            direction = signalDir,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            takeProfit = takeProfit,
            operatingMode = operatingMode,
            riskProfile = risk,
            equityUsdt = equity,
            ledgerTrades = ledgerTrades,
            feeEngine = feeEngine,
            feeBreakdownPreview = previewFee,
            stepSize = filters.stepSize,
            minNotionalUsdt = filters.minNotional,
            liveUnlockConfirmed = risk.liveTradingEnabled,
            liveCredentialsConfigured = liveCredsConfigured,
            liveSecurityChecklistConfirmed = liveSafetyConfirmed,
            isAutoScalp = reason.startsWith("AutoScalp"),
            demoTradesCompleted = demoClosedCount,
            maxSlippageBps = cfg.maxSlippageBps,
            minNetRewardToRisk = cfg.minRiskReward.coerceAtLeast(1.4)
        )
        _lastRiskCheck.value = riskCheck

        if (!riskCheck.approved) {
            val msg = "Risk Engine rejected $symbol: ${riskCheck.rejectionReasons.joinToString("; ")}"
            _statusBanner.value = msg
            repository.appendAuditLog("RISK", "WARN", msg)
            if (riskCheck.dailyLossPctUsed >= risk.maxDailyLossPct && cfg.notifyRiskEvents) {
                notificationHelper.postAlert("Daily Loss Limit Reached", msg)
                if (cfg.botRunning) {
                    autoPauseEngine("Auto-paused: Daily loss cap reached (${"%.2f".format(riskCheck.dailyLossPctUsed)}% / ${risk.maxDailyLossPct}%).")
                }
            }
            return ExecutionOutcome(false, msg)
        }

        val clientOrderId = "apx_${ledgerMode.name.lowercase()}_${symbol}_${System.currentTimeMillis() / 10_000}"
        if (!inFlightClientOrderIds.add(clientOrderId)) {
            val dupMsg = "Duplicate order prevented ($clientOrderId)."
            _statusBanner.value = dupMsg
            return ExecutionOutcome(false, dupMsg)
        }

        try {
            val actualFees = feeEngine.estimateTradeCosts(
                snapshot = snap,
                notionalUsdt = riskCheck.notionalUsdt,
                entryOrderType = orderType,
                exitOrderType = OrderType.LIMIT,
                isFutures = operatingMode.isFutures,
                estimatedHoldingMinutes = 20,
                riskProfile = risk,
                exchangeMakerBps = feePair?.first,
                exchangeTakerBps = feePair?.second
            )

            var executedPrice = entryPrice
            var executedQty = riskCheck.computedQuantity
            var recordedEntryFee = actualFees.entryFeeUsdt
            var protectionSummary = "Terminal Guard SL ($${"%.2f".format(stopLoss)}) & TP ($${"%.2f".format(takeProfit)})"

            when (operatingMode) {
                OperatingMode.SPOT_DEMO -> {
                    val creds = secretVault.getSpotDemoCredentials()
                    if (creds == null) {
                        val msg = "Spot Demo API keys not configured in API Settings."
                        _statusBanner.value = msg
                        return ExecutionOutcome(false, msg)
                    }
                    val res = spotDemoAdapter.placeOrder(
                        creds = creds,
                        symbol = symbol,
                        side = side,
                        orderType = orderType,
                        quantity = riskCheck.computedQuantity,
                        price = if (orderType == OrderType.LIMIT) entryPrice else null,
                        clientOrderId = clientOrderId
                    )
                    if (!res.success) {
                        val errMsg = res.errorMessage ?: "Spot Demo order rejected"
                        _statusBanner.value = errMsg
                        repository.appendAuditLog("EXECUTION", "WARN", "Spot Demo rejected $symbol: $errMsg")
                        return ExecutionOutcome(false, errMsg)
                    }
                    if (res.avgPrice > 0.0) executedPrice = res.avgPrice
                    if (res.executedQty > 0.0) executedQty = res.executedQty
                    if (res.commissionUsdt > 0.0) recordedEntryFee = res.commissionUsdt
                    val prot = spotDemoAdapter.placeProtectiveOrders(creds, symbol, executedQty, stopLoss, takeProfit, filters.tickSize)
                    protectionSummary = prot.summary
                }
                OperatingMode.FUTURES_DEMO -> {
                    val creds = secretVault.getFuturesDemoCredentials()
                    if (creds == null) {
                        val msg = "Futures Demo API keys not configured in API Settings."
                        _statusBanner.value = msg
                        return ExecutionOutcome(false, msg)
                    }
                    val res = futuresDemoAdapter.placeOrder(
                        creds = creds,
                        symbol = symbol,
                        side = side,
                        orderType = orderType,
                        quantity = riskCheck.computedQuantity,
                        price = if (orderType == OrderType.LIMIT) entryPrice else null,
                        leverage = risk.futuresLeverage,
                        clientOrderId = clientOrderId
                    )
                    if (!res.success) {
                        val errMsg = res.errorMessage ?: "Futures Demo order rejected"
                        _statusBanner.value = errMsg
                        repository.appendAuditLog("EXECUTION", "WARN", "Futures Demo rejected $symbol: $errMsg")
                        return ExecutionOutcome(false, errMsg)
                    }
                    if (res.avgPrice > 0.0) executedPrice = res.avgPrice
                    if (res.executedQty > 0.0) executedQty = res.executedQty
                    val prot = futuresDemoAdapter.placeProtectiveOrders(creds, symbol, side, stopLoss, takeProfit, filters.tickSize)
                    protectionSummary = prot.summary
                }
                OperatingMode.SPOT_LIVE -> {
                    val creds = secretVault.getSpotLiveCredentials()
                    if (creds == null) {
                        val msg = "Spot Live API keys not configured in API Settings."
                        _statusBanner.value = msg
                        return ExecutionOutcome(false, msg)
                    }
                    val res = spotLiveAdapter.placeOrder(
                        creds = creds,
                        symbol = symbol,
                        side = side,
                        orderType = orderType,
                        quantity = riskCheck.computedQuantity,
                        price = if (orderType == OrderType.LIMIT) entryPrice else null,
                        clientOrderId = clientOrderId
                    )
                    if (!res.success) {
                        val errMsg = res.errorMessage ?: "Spot Live order rejected"
                        _statusBanner.value = errMsg
                        repository.appendAuditLog("EXECUTION", "CRITICAL", "Spot Live rejected $symbol: $errMsg")
                        return ExecutionOutcome(false, errMsg)
                    }
                    if (res.avgPrice > 0.0) executedPrice = res.avgPrice
                    if (res.executedQty > 0.0) executedQty = res.executedQty
                    if (res.commissionUsdt > 0.0) recordedEntryFee = res.commissionUsdt
                    val prot = spotLiveAdapter.placeProtectiveOrders(creds, symbol, executedQty, stopLoss, takeProfit, filters.tickSize)
                    protectionSummary = prot.summary
                    if (!prot.stopLossPlaced) {
                        repository.appendAuditLog("RISK", "CRITICAL", "Spot Live SL placement failed for $symbol; Terminal Guard SL active.")
                    }
                }
                OperatingMode.FUTURES_LIVE -> {
                    val creds = secretVault.getFuturesLiveCredentials()
                    if (creds == null) {
                        val msg = "Futures Live API keys not configured in API Settings."
                        _statusBanner.value = msg
                        return ExecutionOutcome(false, msg)
                    }
                    val res = futuresLiveAdapter.placeOrder(
                        creds = creds,
                        symbol = symbol,
                        side = side,
                        orderType = orderType,
                        quantity = riskCheck.computedQuantity,
                        price = if (orderType == OrderType.LIMIT) entryPrice else null,
                        leverage = risk.futuresLeverage,
                        clientOrderId = clientOrderId
                    )
                    if (!res.success) {
                        val errMsg = res.errorMessage ?: "Futures Live order rejected"
                        _statusBanner.value = errMsg
                        repository.appendAuditLog("EXECUTION", "CRITICAL", "Futures Live rejected $symbol: $errMsg")
                        return ExecutionOutcome(false, errMsg)
                    }
                    if (res.avgPrice > 0.0) executedPrice = res.avgPrice
                    if (res.executedQty > 0.0) executedQty = res.executedQty
                    val prot = futuresLiveAdapter.placeProtectiveOrders(creds, symbol, side, stopLoss, takeProfit, filters.tickSize)
                    protectionSummary = prot.summary
                    if (!prot.stopLossPlaced) {
                        // Never leave a Live Futures position unprotected if exchange STOP_MARKET fails
                        futuresLiveAdapter.closePositionMarket(creds, symbol, side, executedQty)
                        val failMsg = "Futures Live protective STOP_MARKET failed for $symbol; emergency-closed entry immediately."
                        repository.appendAuditLog("RISK", "CRITICAL", failMsg)
                        autoPauseEngine(failMsg)
                        return ExecutionOutcome(false, failMsg)
                    }
                }
                OperatingMode.PAPER -> {
                    val slipPct = actualFees.expectedSlippageUsdt / max(1.0, riskCheck.notionalUsdt)
                    executedPrice = if (signalDir == SignalDirection.LONG) {
                        entryPrice * (1.0 + slipPct)
                    } else {
                        entryPrice * (1.0 - slipPct)
                    }
                }
            }

            val fullReason = "${reason.ifBlank { "${operatingMode.label} entry" }} | $protectionSummary".take(590)
            val tradeDoc = TradeRecordDoc(
                userId = currentUserId,
                ledgerMode = ledgerMode.name,
                symbol = symbol,
                side = side.name,
                orderType = orderType.name,
                status = TradeStatus.OPEN.name,
                quantity = executedQty,
                entryPrice = executedPrice,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                leverage = if (operatingMode.isFutures) risk.futuresLeverage else 1,
                grossPnl = 0.0,
                entryFee = recordedEntryFee,
                exitFee = 0.0,
                fundingFee = 0.0,
                slippageCost = actualFees.expectedSlippageUsdt,
                netPnl = -(recordedEntryFee + actualFees.expectedSlippageUsdt),
                feeSource = actualFees.feeSource.name,
                holdingMinutes = 0,
                reason = fullReason,
                clientOrderId = clientOrderId
            )
            repository.recordTrade(tradeDoc)
            val okMsg = "Opened ${ledgerMode.label} ${side.name} $symbol qty=${"%.4f".format(executedQty)} @ $${"%.2f".format(executedPrice)} ($protectionSummary)"
            repository.appendAuditLog("EXECUTION", "INFO", okMsg)
            if (botConfig.value.notifyExecutions) {
                notificationHelper.postAlert(
                    "Order Executed (${ledgerMode.label})",
                    "${side.name} $symbol qty ${"%.4f".format(executedQty)} @ $${"%.2f".format(executedPrice)}"
                )
            }
            _statusBanner.value = okMsg
            return ExecutionOutcome(true, okMsg)
        } finally {
            inFlightClientOrderIds.remove(clientOrderId)
        }
    }

    private suspend fun evaluateOpenPositionsAgainstMarket(marketList: List<MarketSnapshot>) {
        val allTrades = (tradesState.value as? UiState.Success)?.data.orEmpty()
        val openTrades = allTrades.filter { it.safeStatus() == TradeStatus.OPEN }
        if (openTrades.isEmpty()) return

        for (trade in openTrades) {
            val snap = marketList.firstOrNull { it.symbol == trade.symbol } ?: continue
            if (snap.isStale) continue
            val px = snap.lastPrice
            val isLong = trade.safeSide() == OrderSide.LONG || trade.safeSide() == OrderSide.BUY
            val hitSl = if (isLong) px <= trade.stopLoss else px >= trade.stopLoss
            val hitTp = if (isLong) px >= trade.takeProfit else px <= trade.takeProfit
            if (hitSl || hitTp) {
                val exitReason = if (hitTp) "Take profit triggered @ $${"%.2f".format(px)}" else "Stop loss triggered @ $${"%.2f".format(px)}"
                closeOpenPositionInternal(trade, px, exitReason)
            }
        }
    }

    fun closePositionManually(trade: TradeRecordDoc) {
        viewModelScope.launch {
            val px = _snapshots.value.firstOrNull { it.symbol == trade.symbol }?.lastPrice ?: trade.entryPrice
            closeOpenPositionInternal(trade, px, "Manual close from terminal")
        }
    }

    private suspend fun closeOpenPositionInternal(trade: TradeRecordDoc, fallbackExitPrice: Double, reason: String) {
        var actualExitPrice = fallbackExitPrice
        when (trade.safeLedgerMode()) {
            LedgerMode.SPOT_DEMO -> secretVault.getSpotDemoCredentials()?.let { creds ->
                val res = spotDemoAdapter.closePositionMarket(creds, trade.symbol, trade.safeSide(), trade.quantity)
                if (res.success && res.avgPrice > 0.0) actualExitPrice = res.avgPrice
            }
            LedgerMode.FUTURES_DEMO -> secretVault.getFuturesDemoCredentials()?.let { creds ->
                val res = futuresDemoAdapter.closePositionMarket(creds, trade.symbol, trade.safeSide(), trade.quantity)
                if (res.success && res.avgPrice > 0.0) actualExitPrice = res.avgPrice
            }
            LedgerMode.SPOT_LIVE -> secretVault.getSpotLiveCredentials()?.let { creds ->
                val res = spotLiveAdapter.closePositionMarket(creds, trade.symbol, trade.safeSide(), trade.quantity)
                if (res.success && res.avgPrice > 0.0) actualExitPrice = res.avgPrice
            }
            LedgerMode.FUTURES_LIVE -> secretVault.getFuturesLiveCredentials()?.let { creds ->
                val res = futuresLiveAdapter.closePositionMarket(creds, trade.symbol, trade.safeSide(), trade.quantity)
                if (res.success && res.avgPrice > 0.0) actualExitPrice = res.avgPrice
            }
            else -> {}
        }

        val isLong = trade.safeSide() == OrderSide.LONG || trade.safeSide() == OrderSide.BUY
        val gross = if (isLong) {
            (actualExitPrice - trade.entryPrice) * trade.quantity
        } else {
            (trade.entryPrice - actualExitPrice) * trade.quantity
        }
        val notional = actualExitPrice * trade.quantity
        val exitFeeRate = riskProfile.value.estimatedTakerFeeBps / 10_000.0
        val exitFee = notional * exitFeeRate
        val createdMs = trade.createdAt?.toDate()?.time ?: System.currentTimeMillis()
        val holdMinutes = max(1, ((System.currentTimeMillis() - createdMs) / 60_000L).toInt())
        val isFutures = trade.safeLedgerMode() == LedgerMode.FUTURES_DEMO ||
            trade.safeLedgerMode() == LedgerMode.FUTURES_LIVE
        val funding = if (isFutures) notional * 0.0001 * (holdMinutes / 480.0) else 0.0
        val net = gross - trade.entryFee - exitFee - funding - trade.slippageCost

        if (trade.safeLedgerMode() == LedgerMode.PAPER) {
            val cur = _balanceSummary.value
            _balanceSummary.value = cur.copy(paperEquityUsdt = cur.paperEquityUsdt + net)
        }

        repository.closeOpenTrade(
            tradeId = trade.id,
            exitPrice = actualExitPrice,
            grossPnl = gross,
            exitFee = exitFee,
            fundingFee = funding,
            slippageCost = trade.slippageCost,
            netPnl = net,
            holdingMinutes = holdMinutes,
            reason = reason
        )
        repository.appendAuditLog(
            "EXECUTION",
            "INFO",
            "Closed ${trade.symbol} (${trade.ledgerMode}): Net ${"%.2f".format(net)} USDT ($reason)"
        )
        if (botConfig.value.notifyExecutions) {
            notificationHelper.postAlert(
                "Position Closed: ${trade.symbol}",
                "$reason | Net P&L: $${"%.2f".format(net)}"
            )
        }
    }

    fun runHistoricalBacktest(symbol: String, isFutures: Boolean) {
        viewModelScope.launch {
            _statusBanner.value = "Running historical 5m candle replay for $symbol..."
            val candles = marketAdapters.fetchCandles(symbol, "5m", 300)
            val replay = paperBacktestEngine.runHistoricalReplay(
                userId = currentUserId,
                symbol = symbol,
                candles = candles,
                riskProfile = riskProfile.value,
                startingEquityUsdt = 10_000.0,
                isFutures = isFutures
            )
            _backtestTrades.value = replay.trades
            _statusBanner.value = "Backtest complete: ${replay.report.totalTrades} trades | Net $${"%.2f".format(replay.report.netProfitAfterFeesUsdt)}."
        }
    }

    fun buildReportForLedger(mode: LedgerMode): PerformanceReport {
        val trades = when (mode) {
            LedgerMode.BACKTEST -> _backtestTrades.value
            else -> (tradesState.value as? UiState.Success)?.data.orEmpty()
                .filter { it.safeLedgerMode() == mode }
        }
        return paperBacktestEngine.buildPerformanceReport(mode, trades)
    }

    fun saveSpotDemoKeys(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        viewModelScope.launch {
            try {
                secretVault.saveSpotDemoCredentials(apiKey, apiSecret, ipRestricted, passphrase, adapterVendor, customEndpoint)
                _credentialStatus.value = secretVault.getStatus()
                repository.appendAuditLog("API", "INFO", "Spot Demo API credentials encrypted in KeyStore (${_credentialStatus.value.spotApiKeyMasked}).")
                syncDemoBalances()
                _statusBanner.value = "Spot Demo credentials encrypted and saved."
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Invalid Spot Demo key format"
            }
        }
    }

    fun saveFuturesDemoKeys(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        viewModelScope.launch {
            try {
                secretVault.saveFuturesDemoCredentials(apiKey, apiSecret, ipRestricted, passphrase, adapterVendor, customEndpoint)
                _credentialStatus.value = secretVault.getStatus()
                repository.appendAuditLog("API", "INFO", "Futures Demo API credentials encrypted in KeyStore (${_credentialStatus.value.futuresApiKeyMasked}).")
                syncDemoBalances()
                _statusBanner.value = "Futures Demo credentials encrypted and saved."
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Invalid Futures Demo key format"
            }
        }
    }

    fun saveSpotLiveKeys(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        withdrawalsDisabled: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        viewModelScope.launch {
            try {
                secretVault.saveSpotLiveCredentials(apiKey, apiSecret, ipRestricted, withdrawalsDisabled, passphrase, adapterVendor, customEndpoint)
                _credentialStatus.value = secretVault.getStatus()
                repository.appendAuditLog("API", "WARN", "Spot Live API credentials encrypted in isolated Live KeyStore (${_credentialStatus.value.spotLiveApiKeyMasked}).")
                syncLiveBalances()
                _statusBanner.value = "Spot Live credentials encrypted and saved."
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Invalid Spot Live key format"
            }
        }
    }

    fun saveFuturesLiveKeys(
        apiKey: String,
        apiSecret: String,
        ipRestricted: Boolean,
        withdrawalsDisabled: Boolean,
        passphrase: String = "",
        adapterVendor: String = "BINANCE",
        customEndpoint: String = ""
    ) {
        viewModelScope.launch {
            try {
                secretVault.saveFuturesLiveCredentials(apiKey, apiSecret, ipRestricted, withdrawalsDisabled, passphrase, adapterVendor, customEndpoint)
                _credentialStatus.value = secretVault.getStatus()
                repository.appendAuditLog("API", "WARN", "Futures Live API credentials encrypted in isolated Live KeyStore (${_credentialStatus.value.futuresLiveApiKeyMasked}).")
                syncLiveBalances()
                _statusBanner.value = "Futures Live credentials encrypted and saved."
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Invalid Futures Live key format"
            }
        }
    }

    fun updateLiveSafetyChecklist(ipRestricted: Boolean, withdrawalsDisabled: Boolean) {
        secretVault.saveLiveSafetyFlags(ipRestricted, withdrawalsDisabled)
        val status = secretVault.getStatus()
        _credentialStatus.value = status
        if ((!ipRestricted || !withdrawalsDisabled) && botConfig.value.safeOperatingMode().isLive) {
            revertFromLiveToDemo("Live safety checklist unchecked; reverted active mode to Demo.")
        }
    }

    fun clearExchangeKeys(isFutures: Boolean, isLive: Boolean = false) {
        if (isLive) {
            if (isFutures) secretVault.clearFuturesLiveCredentials() else secretVault.clearSpotLiveCredentials()
            val curBal = _balanceSummary.value
            _balanceSummary.value = if (isFutures) {
                curBal.copy(futuresLiveConnected = false, futuresLiveUsdtAvailable = 0.0, futuresLiveWalletBalance = 0.0)
            } else {
                curBal.copy(spotLiveConnected = false, spotLiveUsdtFree = 0.0, spotLiveUsdtLocked = 0.0)
            }
            if ((isFutures && botConfig.value.safeOperatingMode() == OperatingMode.FUTURES_LIVE) ||
                (!isFutures && botConfig.value.safeOperatingMode() == OperatingMode.SPOT_LIVE)
            ) {
                revertFromLiveToDemo("Live keys cleared; reverted active mode to Demo.")
            }
            _statusBanner.value = if (isFutures) "Futures Live keys cleared." else "Spot Live keys cleared."
        } else {
            if (isFutures) secretVault.clearFuturesDemoCredentials() else secretVault.clearSpotDemoCredentials()
            val curBal = _balanceSummary.value
            _balanceSummary.value = if (isFutures) {
                curBal.copy(futuresConnected = false, futuresUsdtAvailable = 0.0, futuresWalletBalance = 0.0)
            } else {
                curBal.copy(spotConnected = false, spotUsdtFree = 0.0, spotUsdtLocked = 0.0)
            }
            _statusBanner.value = if (isFutures) "Futures Demo keys cleared." else "Spot Demo keys cleared."
        }
        _credentialStatus.value = secretVault.getStatus()
    }

    fun syncDemoBalances() {
        viewModelScope.launch {
            val spotCreds = secretVault.getSpotDemoCredentials()
            val futCreds = secretVault.getFuturesDemoCredentials()
            var cur = _balanceSummary.value
            var errorMsg: String? = null

            if (spotCreds != null) {
                val res = spotDemoAdapter.getAccountInfo(spotCreds)
                res.onSuccess { info ->
                    if (info.makerBps != null && info.takerBps != null) {
                        spotFeeScheduleBps = info.makerBps to info.takerBps
                    }
                    cur = cur.copy(
                        spotUsdtFree = info.availableUsdt,
                        spotUsdtLocked = (info.walletUsdt - info.availableUsdt).coerceAtLeast(0.0),
                        spotConnected = true
                    )
                }.onFailure { err ->
                    cur = cur.copy(spotConnected = false)
                    errorMsg = err.localizedMessage
                }
            }

            if (futCreds != null) {
                val res = futuresDemoAdapter.getAccountInfo(futCreds)
                res.onSuccess { info ->
                    if (info.makerBps != null && info.takerBps != null) {
                        futuresFeeScheduleBps = info.makerBps to info.takerBps
                    }
                    cur = cur.copy(
                        futuresUsdtAvailable = info.availableUsdt,
                        futuresWalletBalance = info.walletUsdt,
                        futuresConnected = true
                    )
                }.onFailure { err ->
                    cur = cur.copy(futuresConnected = false)
                    errorMsg = err.localizedMessage
                }
            }

            _balanceSummary.value = cur.copy(
                lastSyncedMs = System.currentTimeMillis(),
                lastError = errorMsg
            )
        }
    }

    fun syncLiveBalances() {
        viewModelScope.launch {
            val spotLiveCreds = secretVault.getSpotLiveCredentials()
            val futLiveCreds = secretVault.getFuturesLiveCredentials()
            var cur = _balanceSummary.value
            var errorMsg: String? = null

            if (spotLiveCreds != null) {
                val res = spotLiveAdapter.getAccountInfo(spotLiveCreds)
                res.onSuccess { info ->
                    if (info.makerBps != null && info.takerBps != null) {
                        spotLiveFeeScheduleBps = info.makerBps to info.takerBps
                    }
                    cur = cur.copy(
                        spotLiveUsdtFree = info.availableUsdt,
                        spotLiveUsdtLocked = (info.walletUsdt - info.availableUsdt).coerceAtLeast(0.0),
                        spotLiveConnected = true
                    )
                }.onFailure { err ->
                    cur = cur.copy(spotLiveConnected = false)
                    errorMsg = err.localizedMessage
                }
            }

            if (futLiveCreds != null) {
                val res = futuresLiveAdapter.getAccountInfo(futLiveCreds)
                res.onSuccess { info ->
                    if (info.makerBps != null && info.takerBps != null) {
                        futuresLiveFeeScheduleBps = info.makerBps to info.takerBps
                    }
                    cur = cur.copy(
                        futuresLiveUsdtAvailable = info.availableUsdt,
                        futuresLiveWalletBalance = info.walletUsdt,
                        futuresLiveConnected = true
                    )
                }.onFailure { err ->
                    cur = cur.copy(futuresLiveConnected = false)
                    errorMsg = err.localizedMessage
                }
            }

            _balanceSummary.value = cur.copy(
                lastSyncedMs = System.currentTimeMillis(),
                lastError = errorMsg
            )
        }
    }

    fun evaluateLiveModePrerequisites(targetMode: OperatingMode): List<String> {
        if (!targetMode.isLive) return emptyList()
        val risk = riskProfile.value
        val creds = secretVault.getStatus()
        val missing = mutableListOf<String>()
        if (!risk.liveTradingEnabled) {
            missing.add("Owner Live Confirmation Toggle is OFF")
        }
        if (risk.emergencyStopActive) {
            missing.add("Global Emergency STOP is active")
        }
        if (!risk.mandatoryStopLoss) {
            missing.add("Mandatory Stop-Loss must be enabled for Live Trading")
        }
        val hasKeys = when (targetMode) {
            OperatingMode.SPOT_LIVE -> creds.spotLiveConfigured
            OperatingMode.FUTURES_LIVE -> creds.futuresLiveConfigured
            else -> false
        }
        if (!hasKeys) {
            missing.add("Encrypted ${targetMode.label} API credentials are missing")
        }
        if (!creds.liveIpRestrictedConfirmed || !creds.liveWithdrawalsDisabledConfirmed) {
            missing.add("Confirm IP Restrictions and Withdrawals Disabled in API Settings")
        }
        return missing
    }

    fun setOwnerLiveModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val updatedRisk = riskProfile.value.copy(liveTradingEnabled = enabled)
            repository.saveRiskProfile(updatedRisk)
            if (!enabled && botConfig.value.safeOperatingMode().isLive) {
                revertFromLiveToDemo("Owner Live Mode disabled; switched Mode Controller back to Demo.")
            } else {
                val sev = if (enabled) "WARN" else "INFO"
                val msg = if (enabled) {
                    "Owner Live Mode confirmation toggle ENABLED (strict safety gates active)."
                } else {
                    "Owner Live Mode confirmation toggle DISABLED (locked)."
                }
                repository.appendAuditLog("RISK", sev, msg)
                _statusBanner.value = msg
            }
        }
    }

    fun switchOperatingMode(targetMode: OperatingMode) {
        val blockers = evaluateLiveModePrerequisites(targetMode)
        if (blockers.isNotEmpty()) {
            val msg = "Cannot activate ${targetMode.label}: ${blockers.joinToString("; ")}"
            _statusBanner.value = msg
            viewModelScope.launch {
                repository.appendAuditLog("RISK", "WARN", msg)
            }
            return
        }
        saveBotConfig(botConfig.value.copy(operatingMode = targetMode.name))
    }

    private fun revertFromLiveToDemo(reason: String) {
        val currentMode = botConfig.value.safeOperatingMode()
        if (!currentMode.isLive) return
        val demoEquivalent = if (currentMode.isFutures) OperatingMode.FUTURES_DEMO else OperatingMode.SPOT_DEMO
        viewModelScope.launch {
            repository.saveBotConfig(
                botConfig.value.copy(
                    operatingMode = demoEquivalent.name,
                    botRunning = false,
                    autoScalpingEnabled = false
                )
            )
            repository.appendAuditLog("RISK", "WARN", reason)
            _statusBanner.value = reason
        }
    }

    fun saveRiskProfile(updated: RiskProfileDoc) {
        viewModelScope.launch {
            repository.saveRiskProfile(updated)
            if (!updated.liveTradingEnabled && botConfig.value.safeOperatingMode().isLive) {
                revertFromLiveToDemo("Live unlock disabled; reverted active mode to Demo.")
            }
            repository.appendAuditLog("RISK", "INFO", "Updated risk limits: ${updated.riskPerTradePct}% risk, ${updated.futuresLeverage}x lev, maxPos=${updated.maxSimultaneousPositions}, liveUnlock=${updated.liveTradingEnabled}")
            _statusBanner.value = "Risk parameters saved."
        }
    }

    fun saveBotConfig(updated: BotConfigDoc) {
        val targetMode = updated.safeOperatingMode()
        val blockers = evaluateLiveModePrerequisites(targetMode)
        if (blockers.isNotEmpty()) {
            val msg = "Blocked ${targetMode.label}: ${blockers.joinToString("; ")}"
            _statusBanner.value = msg
            viewModelScope.launch {
                repository.appendAuditLog("RISK", "WARN", msg)
            }
            return
        }
        viewModelScope.launch {
            repository.saveBotConfig(updated)
            _statusBanner.value = "Bot configuration updated (${targetMode.label})."
        }
    }

    fun toggleBotRunning() {
        val cfg = botConfig.value
        val risk = riskProfile.value
        val mode = cfg.safeOperatingMode()
        val creds = secretVault.getStatus()

        if (!cfg.botRunning) {
            if (risk.emergencyStopActive) {
                _statusBanner.value = "Reset Emergency STOP before starting the autonomous engine."
                return
            }
            if (mode != OperatingMode.PAPER && !hasCredentialsForMode(mode, creds)) {
                val msg = "Configure encrypted ${mode.label} API Key & Secret in API Settings before starting autonomous execution."
                _statusBanner.value = msg
                _engineState.value = _engineState.value.copy(
                    phase = EnginePhase.AUTO_PAUSED,
                    autoPauseReason = msg
                )
                return
            }
            val liveBlockers = evaluateLiveModePrerequisites(mode)
            if (liveBlockers.isNotEmpty()) {
                val msg = "Cannot start Live engine: ${liveBlockers.joinToString("; ")}"
                _statusBanner.value = msg
                _engineState.value = _engineState.value.copy(
                    phase = EnginePhase.AUTO_PAUSED,
                    autoPauseReason = msg
                )
                return
            }
            val next = cfg.copy(botRunning = true, autoScalpingEnabled = true)
            _engineState.value = _engineState.value.copy(
                phase = EnginePhase.SCANNING,
                statusMessage = "Starting autonomous ${mode.label} engine (one-click mode)...",
                autoPauseReason = null
            )
            viewModelScope.launch {
                repository.saveBotConfig(next)
                val msg = "Autonomous engine STARTED in ${mode.label} (auto-scan, SL/TP & risk gates active)."
                repository.appendAuditLog("EXECUTION", if (mode.isLive) "WARN" else "INFO", msg)
                _statusBanner.value = msg
                refreshMarketScan()
            }
        } else {
            val next = cfg.copy(botRunning = false, autoScalpingEnabled = false)
            _engineState.value = _engineState.value.copy(
                phase = EnginePhase.STOPPED,
                statusMessage = "Autonomous engine stopped by user. Existing open positions keep active SL/TP protection.",
                autoPauseReason = null
            )
            viewModelScope.launch {
                repository.saveBotConfig(next)
                val msg = "Autonomous engine STOPPED manually."
                repository.appendAuditLog("EXECUTION", "INFO", msg)
                _statusBanner.value = msg
            }
        }
    }

    fun triggerEmergencyStop() {
        viewModelScope.launch {
            val risk = riskProfile.value.copy(emergencyStopActive = true, liveTradingEnabled = false)
            val curMode = botConfig.value.safeOperatingMode()
            val safeMode = when (curMode) {
                OperatingMode.SPOT_LIVE -> OperatingMode.SPOT_DEMO
                OperatingMode.FUTURES_LIVE -> OperatingMode.FUTURES_DEMO
                else -> curMode
            }
            val cfg = botConfig.value.copy(
                operatingMode = safeMode.name,
                botRunning = false,
                autoScalpingEnabled = false
            )
            repository.saveRiskProfile(risk)
            repository.saveBotConfig(cfg)

            var cancelledCount = 0
            secretVault.getSpotDemoCredentials()?.let {
                cancelledCount += spotDemoAdapter.cancelAllOpenOrders(it, marketAdapters.liquidSymbols)
            }
            secretVault.getFuturesDemoCredentials()?.let {
                cancelledCount += futuresDemoAdapter.cancelAllOpenOrders(it, marketAdapters.liquidSymbols)
            }
            secretVault.getSpotLiveCredentials()?.let {
                cancelledCount += spotLiveAdapter.cancelAllOpenOrders(it, marketAdapters.liquidSymbols)
            }
            secretVault.getFuturesLiveCredentials()?.let {
                cancelledCount += futuresLiveAdapter.cancelAllOpenOrders(it, marketAdapters.liquidSymbols)
            }

            val msg = "EMERGENCY STOP activated: Bot halted, Live mode locked, new entries blocked, $cancelledCount symbol order books cleared."
            _engineState.value = _engineState.value.copy(
                phase = EnginePhase.EMERGENCY_STOP,
                statusMessage = msg,
                autoPauseReason = msg
            )
            repository.appendAuditLog("EMERGENCY_STOP", "CRITICAL", msg)
            notificationHelper.postAlert("EMERGENCY STOP ACTIVATED", msg)
            _statusBanner.value = msg
        }
    }

    fun resetEmergencyStop() {
        viewModelScope.launch {
            repository.saveRiskProfile(riskProfile.value.copy(emergencyStopActive = false))
            _engineState.value = _engineState.value.copy(
                phase = EnginePhase.STOPPED,
                statusMessage = "Emergency STOP cleared. Ready when you press Start.",
                autoPauseReason = null
            )
            repository.appendAuditLog("EMERGENCY_STOP", "WARN", "Emergency STOP reset by authenticated user.")
            _statusBanner.value = "Emergency STOP cleared. Bot remains paused and Live mode locked."
        }
    }

    private fun hasCredentialsForMode(mode: OperatingMode, creds: ExchangeCredentialStatus): Boolean =
        when (mode) {
            OperatingMode.PAPER -> true
            OperatingMode.SPOT_DEMO -> creds.spotDemoConfigured
            OperatingMode.FUTURES_DEMO -> creds.futuresDemoConfigured
            OperatingMode.SPOT_LIVE -> creds.spotLiveConfigured
            OperatingMode.FUTURES_LIVE -> creds.futuresLiveConfigured
        }

    private fun ledgerModeFor(operatingMode: OperatingMode): LedgerMode =
        when (operatingMode) {
            OperatingMode.PAPER -> LedgerMode.PAPER
            OperatingMode.SPOT_DEMO -> LedgerMode.SPOT_DEMO
            OperatingMode.FUTURES_DEMO -> LedgerMode.FUTURES_DEMO
            OperatingMode.SPOT_LIVE -> LedgerMode.SPOT_LIVE
            OperatingMode.FUTURES_LIVE -> LedgerMode.FUTURES_LIVE
        }

    private fun feePairForMode(mode: OperatingMode): Pair<Double, Double>? {
        return when (mode) {
            OperatingMode.SPOT_LIVE -> spotLiveFeeScheduleBps
            OperatingMode.FUTURES_LIVE -> futuresLiveFeeScheduleBps
            OperatingMode.FUTURES_DEMO -> futuresFeeScheduleBps
            OperatingMode.SPOT_DEMO, OperatingMode.PAPER -> spotFeeScheduleBps
        }
    }

    private fun activeEquityForMode(mode: OperatingMode): Double {
        val bal = _balanceSummary.value
        return when (mode) {
            OperatingMode.SPOT_DEMO -> if (bal.spotConnected && bal.spotUsdtFree > 0.0) bal.spotUsdtFree else 5_000.0
            OperatingMode.FUTURES_DEMO -> if (bal.futuresConnected && bal.futuresUsdtAvailable > 0.0) bal.futuresUsdtAvailable else 5_000.0
            OperatingMode.SPOT_LIVE -> if (bal.spotLiveConnected) bal.spotLiveUsdtFree else 0.0
            OperatingMode.FUTURES_LIVE -> if (bal.futuresLiveConnected) bal.futuresLiveUsdtAvailable else 0.0
            OperatingMode.PAPER -> bal.paperEquityUsdt
        }
    }

    override fun onCleared() {
        super.onCleared()
        workerJob?.cancel()
        tickerJob?.cancel()
    }

    companion object {
        private const val TAG = "TradingViewModel"
    }
}

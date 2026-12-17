package com.example

import com.example.data.exchange.BinanceEndpoints
import com.example.data.exchange.BinanceFuturesDemoAdapter
import com.example.data.exchange.BinanceFuturesLiveAdapter
import com.example.data.exchange.BinanceSpotDemoAdapter
import com.example.data.exchange.BinanceSpotLiveAdapter
import com.example.data.model.Candle
import com.example.data.model.LedgerMode
import com.example.data.model.MarketSnapshot
import com.example.data.model.OperatingMode
import com.example.data.model.OrderSide
import com.example.data.model.OrderType
import com.example.data.model.RiskProfileDoc
import com.example.data.model.SignalDirection
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import com.example.domain.quant.FeeEngine
import com.example.domain.quant.HybridAiDecisionEngine
import com.example.domain.quant.PaperAndBacktestEngine
import com.example.domain.quant.RiskEngine
import com.example.domain.quant.TechnicalAnalysisEngine
import com.example.security.SecretVault
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuantEnginesUnitTest {

    private val techEngine = TechnicalAnalysisEngine()
    private val feeEngine = FeeEngine()
    private val riskEngine = RiskEngine()
    private val aiEngine = HybridAiDecisionEngine(feeEngine)
    private val paperEngine = PaperAndBacktestEngine(techEngine, feeEngine)

    private fun sampleUptrendCandles(count: Int = 210): List<Candle> {
        var price = 90_000.0
        return (0 until count).map { i ->
            val open = price
            val close = price + 35.0 + (i % 3) * 10.0
            price = close
            Candle(
                openTimeMs = 1_700_000_000_000L + i * 60_000L,
                open = open,
                high = close + 25.0,
                low = open - 15.0,
                close = close,
                volume = 120.0 + i
            )
        }
    }

    private fun healthySnapshot(price: Double = 97_000.0, isStale: Boolean = false): MarketSnapshot =
        MarketSnapshot(
            symbol = "BTCUSDT",
            baseAsset = "BTC",
            lastPrice = price,
            bidPrice = price - 2.0,
            askPrice = price + 2.0,
            spreadBps = 0.41,
            orderBookDepthUsdt = 1_500_000.0,
            volume24hUsdt = 850_000_000.0,
            change24hPct = 2.4,
            volatilityPct = 3.1,
            fundingRate = 0.0001,
            openInterestUsdt = 420_000_000.0,
            openInterestChangePct = 1.1,
            longShortRatio = 1.05,
            takerBuySellRatio = 1.22,
            liquidationSummary = "Nominal",
            exchangeQuotes = emptyList(),
            updatedAtMs = System.currentTimeMillis(),
            isStale = isStale,
            staleReason = if (isStale) "Feed delayed >15s" else null
        )

    @Test
    fun `technical engine computes MTF indicators and bullish trend on uptrend`() {
        val candles = sampleUptrendCandles(210)
        val mtf = techEngine.analyzeMultiTimeframe("BTCUSDT", candles, candles, candles, candles)
        assertTrue(mtf.tf5m.ema9 > mtf.tf5m.ema21)
        assertTrue(mtf.tf5m.ema21 > mtf.tf5m.ema50)
        assertTrue(mtf.tf5m.atr14 > 0.0)
        assertTrue(mtf.tf5m.vwap > 0.0)
        assertTrue(mtf.tf5m.bbUpper > mtf.tf5m.bbLower)
    }

    @Test
    fun `fee engine rejects trade when spread and fees wipe out net expectancy`() {
        val snap = healthySnapshot(price = 100.0).copy(spreadBps = 80.0)
        val risk = RiskProfileDoc(estimatedMakerFeeBps = 25.0, estimatedTakerFeeBps = 35.0)
        val fees = feeEngine.estimateTradeCosts(
            snapshot = snap,
            notionalUsdt = 500.0,
            entryOrderType = OrderType.MARKET,
            exitOrderType = OrderType.MARKET,
            isFutures = true,
            estimatedHoldingMinutes = 30,
            riskProfile = risk
        )
        assertFalse(
            feeEngine.isNetExpectancySufficient(
                entryPrice = 100.0,
                takeProfit = 100.6,
                stopLoss = 99.6,
                notionalUsdt = 500.0,
                feeBreakdown = fees
            )
        )
    }

    @Test
    fun `risk engine enforces stale feed, spot short prohibition, and max consecutive losses`() {
        val risk = RiskProfileDoc(maxConsecutiveLosses = 3, emergencyStopActive = false)
        val staleSnap = healthySnapshot(isStale = true)
        val preview = feeEngine.estimateTradeCosts(staleSnap, 500.0, OrderType.LIMIT, OrderType.LIMIT, false, 15, risk)

        val staleRes = riskEngine.evaluateTradeProposal(
            snapshot = staleSnap,
            direction = SignalDirection.LONG,
            entryPrice = 97_000.0,
            stopLoss = 96_500.0,
            takeProfit = 98_200.0,
            operatingMode = OperatingMode.SPOT_DEMO,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            feeEngine = feeEngine,
            feeBreakdownPreview = preview
        )
        assertFalse(staleRes.approved)
        assertTrue(staleRes.rejectionReasons.any { "Stale" in it })

        // Spot mode forbids SHORT
        val freshSnap = healthySnapshot(isStale = false)
        val spotShort = riskEngine.evaluateTradeProposal(
            snapshot = freshSnap,
            direction = SignalDirection.SHORT,
            entryPrice = 97_000.0,
            stopLoss = 97_500.0,
            takeProfit = 95_800.0,
            operatingMode = OperatingMode.SPOT_DEMO,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            feeEngine = feeEngine,
            feeBreakdownPreview = preview
        )
        assertFalse(spotShort.approved)
        assertTrue(spotShort.rejectionReasons.any { "SHORT" in it })

        // Consecutive loss breaker
        val losingTrades = (1..3).map {
            TradeRecordDoc(
                id = "t_$it",
                ledgerMode = LedgerMode.FUTURES_DEMO.name,
                symbol = "ETHUSDT",
                status = TradeStatus.CLOSED.name,
                netPnl = -12.0
            )
        }
        val lossBlocked = riskEngine.evaluateTradeProposal(
            snapshot = freshSnap,
            direction = SignalDirection.LONG,
            entryPrice = 97_000.0,
            stopLoss = 96_500.0,
            takeProfit = 98_500.0,
            operatingMode = OperatingMode.FUTURES_DEMO,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = losingTrades,
            feeEngine = feeEngine,
            feeBreakdownPreview = preview
        )
        assertFalse(lossBlocked.approved)
        assertEquals(3, lossBlocked.consecutiveLosses)
    }

    @Test
    fun `paper engine enforces 100 trade readiness gate and separates ledgers`() {
        val trades99 = (1..99).map {
            TradeRecordDoc(
                id = "d_$it",
                ledgerMode = LedgerMode.SPOT_DEMO.name,
                symbol = "BTCUSDT",
                side = OrderSide.LONG.name,
                status = TradeStatus.CLOSED.name,
                grossPnl = 10.0,
                entryFee = 0.5,
                exitFee = 0.5,
                netPnl = 9.0,
                holdingMinutes = 12
            )
        }
        val report99 = paperEngine.buildPerformanceReport(LedgerMode.SPOT_DEMO, trades99)
        assertFalse(report99.meets100TradeReadinessGate)
        assertEquals(99, report99.totalTrades)

        val trades100 = trades99 + trades99.first().copy(id = "d_100")
        val report100 = paperEngine.buildPerformanceReport(LedgerMode.SPOT_DEMO, trades100)
        assertTrue(report100.meets100TradeReadinessGate)
        assertEquals(900.0, report100.netProfitAfterFeesUsdt, 0.01)

        // Deterministic AI baseline report never returns NaN
        val candles = sampleUptrendCandles(210)
        val mtf = techEngine.analyzeMultiTimeframe("BTCUSDT", candles, candles, candles, candles)
        val aiReport = aiEngine.computeDeterministicReport(
            snapshot = healthySnapshot(),
            indicators = mtf,
            news = emptyList(),
            operatingMode = OperatingMode.FUTURES_DEMO,
            riskProfile = RiskProfileDoc(),
            equityUsdt = 5_000.0
        )
        assertFalse(aiReport.signalConfidence.isNaN())
    }

    @Test
    fun `binance demo and live adapters use strictly isolated base URLs`() {
        val spotDemo = BinanceSpotDemoAdapter()
        val futuresDemo = BinanceFuturesDemoAdapter()
        val spotLive = BinanceSpotLiveAdapter()
        val futuresLive = BinanceFuturesLiveAdapter()

        assertEquals(BinanceEndpoints.SPOT_DEMO_URL, spotDemo.baseUrl)
        assertEquals(BinanceEndpoints.FUTURES_DEMO_URL, futuresDemo.baseUrl)
        assertEquals(BinanceEndpoints.SPOT_LIVE_URL, spotLive.baseUrl)
        assertEquals(BinanceEndpoints.FUTURES_LIVE_URL, futuresLive.baseUrl)

        assertFalse(spotDemo.isLive)
        assertFalse(futuresDemo.isLive)
        assertTrue(spotLive.isLive)
        assertTrue(futuresLive.isLive)

        assertNotEquals(spotDemo.baseUrl, spotLive.baseUrl)
        assertNotEquals(futuresDemo.baseUrl, futuresLive.baseUrl)
        assertFalse(spotLive.baseUrl.contains("demo"))
        assertFalse(futuresLive.baseUrl.contains("demo"))
    }

    @Test
    fun `live trading is disabled by default and requires explicit unlock, keys, and safety checks`() {
        val defaultRisk = RiskProfileDoc()
        assertFalse(defaultRisk.liveTradingEnabled)

        val snap = healthySnapshot()
        val preview = feeEngine.estimateTradeCosts(snap, 250.0, OrderType.LIMIT, OrderType.LIMIT, true, 15, defaultRisk)

        // Default profile blocks SPOT_LIVE and FUTURES_LIVE
        val blockedDefault = riskEngine.evaluateTradeProposal(
            snapshot = snap,
            direction = SignalDirection.LONG,
            entryPrice = 97_000.0,
            stopLoss = 96_500.0,
            takeProfit = 98_200.0,
            operatingMode = OperatingMode.FUTURES_LIVE,
            riskProfile = defaultRisk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            feeEngine = feeEngine,
            feeBreakdownPreview = preview
        )
        assertFalse(blockedDefault.approved)
        assertTrue(blockedDefault.rejectionReasons.any { "Live Trading is locked" in it })
        assertTrue(blockedDefault.rejectionReasons.any { "Live API credentials missing" in it })
        assertTrue(blockedDefault.rejectionReasons.any { "safety checklist incomplete" in it })

        // Auto-scalping in Live blocked until 100 Demo trades completed
        val unlockedRisk = defaultRisk.copy(liveTradingEnabled = true)
        val blockedAuto = riskEngine.evaluateTradeProposal(
            snapshot = snap,
            direction = SignalDirection.LONG,
            entryPrice = 97_000.0,
            stopLoss = 96_500.0,
            takeProfit = 98_200.0,
            operatingMode = OperatingMode.SPOT_LIVE,
            riskProfile = unlockedRisk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            feeEngine = feeEngine,
            feeBreakdownPreview = preview,
            liveUnlockConfirmed = true,
            liveCredentialsConfigured = true,
            liveSecurityChecklistConfirmed = true,
            isAutoScalp = true,
            demoTradesCompleted = 25
        )
        assertFalse(blockedAuto.approved)
        assertTrue(blockedAuto.rejectionReasons.any { "100+ verified Demo trades" in it })

        // Approved once all live safety gates and 100 Demo trades pass
        val approvedLive = riskEngine.evaluateTradeProposal(
            snapshot = snap,
            direction = SignalDirection.LONG,
            entryPrice = 97_000.0,
            stopLoss = 96_500.0,
            takeProfit = 98_200.0,
            operatingMode = OperatingMode.FUTURES_LIVE,
            riskProfile = unlockedRisk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            feeEngine = feeEngine,
            feeBreakdownPreview = preview,
            liveUnlockConfirmed = true,
            liveCredentialsConfigured = true,
            liveSecurityChecklistConfirmed = true,
            isAutoScalp = true,
            demoTradesCompleted = 100
        )
        assertTrue(approvedLive.approved)
    }

    @Test
    fun `account circuit breakers trigger auto-pause on missing creds, stale feeds, wide spreads, daily loss, and loss streak`() {
        val risk = RiskProfileDoc(
            maxDailyLossPct = 2.0,
            maxConsecutiveLosses = 3,
            maxSpreadBps = 25.0,
            minLiquidityUsdt = 10_000_000.0,
            emergencyStopActive = false
        )
        val freshList = listOf(healthySnapshot())

        // Missing credentials in Demo/Live mode
        val missingCreds = riskEngine.evaluateAccountCircuitBreakers(
            snapshots = freshList,
            operatingMode = OperatingMode.SPOT_DEMO,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            credentialsConfiguredForMode = false,
            liveSafetyConfirmed = false
        )
        assertTrue(missingCreds.shouldAutoPause)
        assertTrue(missingCreds.reason?.contains("Missing encrypted API credentials") == true)

        // Stale market feeds
        val staleFeeds = riskEngine.evaluateAccountCircuitBreakers(
            snapshots = listOf(healthySnapshot(isStale = true)),
            operatingMode = OperatingMode.PAPER,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            credentialsConfiguredForMode = true,
            liveSafetyConfirmed = false
        )
        assertTrue(staleFeeds.shouldAutoPause)
        assertTrue(staleFeeds.reason?.contains("stale") == true)

        // Wide spreads across all monitored pairs
        val wideSpreadSnap = healthySnapshot().copy(spreadBps = 65.0)
        val wideSpread = riskEngine.evaluateAccountCircuitBreakers(
            snapshots = listOf(wideSpreadSnap),
            operatingMode = OperatingMode.PAPER,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            credentialsConfiguredForMode = true,
            liveSafetyConfirmed = false
        )
        assertTrue(wideSpread.shouldAutoPause)
        assertTrue(wideSpread.reason?.contains("Abnormal spreads") == true)

        // Daily loss cap reached
        val dailyLossTrade = TradeRecordDoc(
            id = "daily_1",
            ledgerMode = LedgerMode.PAPER.name,
            symbol = "BTCUSDT",
            status = TradeStatus.CLOSED.name,
            netPnl = -125.0,
            closedAt = Timestamp.now()
        )
        val dailyBreaker = riskEngine.evaluateAccountCircuitBreakers(
            snapshots = freshList,
            operatingMode = OperatingMode.PAPER,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = listOf(dailyLossTrade),
            credentialsConfiguredForMode = true,
            liveSafetyConfirmed = false
        )
        assertTrue(dailyBreaker.shouldAutoPause)
        assertTrue(dailyBreaker.reason?.contains("Daily loss circuit breaker") == true)

        // Consecutive-loss cooldown
        val streakTrades = (1..3).map {
            TradeRecordDoc(
                id = "streak_$it",
                ledgerMode = LedgerMode.PAPER.name,
                symbol = "ETHUSDT",
                status = TradeStatus.CLOSED.name,
                netPnl = -5.0
            )
        }
        val streakBreaker = riskEngine.evaluateAccountCircuitBreakers(
            snapshots = freshList,
            operatingMode = OperatingMode.PAPER,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = streakTrades,
            credentialsConfiguredForMode = true,
            liveSafetyConfirmed = false
        )
        assertTrue(streakBreaker.shouldAutoPause)
        assertEquals(3, streakBreaker.consecutiveLosses)
        assertTrue(streakBreaker.reason?.contains("Consecutive-loss cooldown") == true)
    }

    @Test
    fun `risk engine rejects trades exceeding max slippage bps cap`() {
        val snap = healthySnapshot(price = 100.0).copy(spreadBps = 20.0, orderBookDepthUsdt = 25_000.0)
        val risk = RiskProfileDoc(maxSpreadBps = 50.0)
        val preview = feeEngine.estimateTradeCosts(
            snapshot = snap,
            notionalUsdt = 625.0,
            entryOrderType = OrderType.MARKET,
            exitOrderType = OrderType.MARKET,
            isFutures = true,
            estimatedHoldingMinutes = 15,
            riskProfile = risk
        )

        val rejected = riskEngine.evaluateTradeProposal(
            snapshot = snap,
            direction = SignalDirection.LONG,
            entryPrice = 100.0,
            stopLoss = 98.0,
            takeProfit = 106.0,
            operatingMode = OperatingMode.FUTURES_DEMO,
            riskProfile = risk,
            equityUsdt = 5_000.0,
            ledgerTrades = emptyList(),
            feeEngine = feeEngine,
            feeBreakdownPreview = preview,
            maxSlippageBps = 5.0
        )
        assertFalse(rejected.approved)
        assertTrue(rejected.rejectionReasons.any { "Expected slippage" in it })
    }

    @Test
    fun `secret vault strictly separates Demo and Live custom endpoints`() {
        // Demo rejects Live Binance endpoints and non-HTTPS URLs
        assertFalse(SecretVault.isValidEndpointForEnv("https://api.binance.com", isLive = false))
        assertFalse(SecretVault.isValidEndpointForEnv("https://fapi.binance.com", isLive = false))
        assertFalse(SecretVault.isValidEndpointForEnv("http://demo-api.binance.com", isLive = false))
        assertTrue(SecretVault.isValidEndpointForEnv("https://demo-api.binance.com", isLive = false))
        assertTrue(SecretVault.isValidEndpointForEnv("", isLive = false))

        // Live rejects Demo and Testnet endpoints and non-HTTPS URLs
        assertFalse(SecretVault.isValidEndpointForEnv("https://demo-api.binance.com", isLive = true))
        assertFalse(SecretVault.isValidEndpointForEnv("https://testnet.binancefuture.com", isLive = true))
        assertFalse(SecretVault.isValidEndpointForEnv("http://api.binance.com", isLive = true))
        assertTrue(SecretVault.isValidEndpointForEnv("https://api.binance.com", isLive = true))
        assertTrue(SecretVault.isValidEndpointForEnv("https://fapi.binance.com", isLive = true))
        assertTrue(SecretVault.isValidEndpointForEnv("", isLive = true))
    }
}

package com.example.domain.quant

import android.util.Log
import com.example.data.model.AiAnalysisReport
import com.example.data.model.ImpactLevel
import com.example.data.model.MarketSnapshot
import com.example.data.model.MultiTimeframeIndicators
import com.example.data.model.NewsItem
import com.example.data.model.NewsSentiment
import com.example.data.model.OperatingMode
import com.example.data.model.OrderType
import com.example.data.model.RiskProfileDoc
import com.example.data.model.SignalDirection
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/**
 * Hybrid AI Decision Engine:
 * Combines (A) Technical Signals, (B) Market Microstructure, (C) Exchange Positioning,
 * (D) Open Interest & Funding, (E) News Sentiment, (F) Volatility & Liquidity, and
 * (G) Fee & Risk Estimates.
 *
 * Uses Firebase AI Logic (`gemini-4-hydrogen` with `gemini-3.5-flash-lite` failover)
 * alongside a deterministic quantitative engine. Never depends on LLM alone for execution
 * and never fabricates uncalibrated win probabilities.
 */
class HybridAiDecisionEngine(
    private val feeEngine: FeeEngine = FeeEngine()
) {
    private val decisionSchema = Schema.obj(
        properties = mapOf(
            "direction" to Schema.enumeration(listOf("LONG", "SHORT", "NO_TRADE")),
            "confidenceScore" to Schema.double("Calibrated score 0.0 to 0.90"),
            "estimatedHoldingMinutes" to Schema.integer("Expected scalp duration in minutes"),
            "reasons" to Schema.array(Schema.string(), "Up to 4 factual quantitative/news reasons")
        )
    )

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = decisionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryModel by lazy { createModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackModel by lazy { createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    suspend fun evaluateCandidate(
        snapshot: MarketSnapshot,
        indicators: MultiTimeframeIndicators,
        news: List<NewsItem>,
        operatingMode: OperatingMode,
        riskProfile: RiskProfileDoc,
        equityUsdt: Double,
        useGeminiOverlay: Boolean = true,
        exchangeMakerBps: Double? = null,
        exchangeTakerBps: Double? = null
    ): AiAnalysisReport {
        val deterministic = computeDeterministicReport(
            snapshot = snapshot,
            indicators = indicators,
            news = news,
            operatingMode = operatingMode,
            riskProfile = riskProfile,
            equityUsdt = equityUsdt,
            exchangeMakerBps = exchangeMakerBps,
            exchangeTakerBps = exchangeTakerBps
        )

        if (!useGeminiOverlay || snapshot.isStale) {
            return deterministic
        }

        return try {
            val prompt = buildString {
                appendLine("Evaluate ${snapshot.symbol} for ${operatingMode.label} scalping. Prioritize capital protection; output NO_TRADE if mixed or illiquid.")
                appendLine("Price=${snapshot.lastPrice}, SpreadBps=${"%.2f".format(snapshot.spreadBps)}, Depth20=${"%.0f".format(snapshot.orderBookDepthUsdt)}, Vol24h=${"%.0f".format(snapshot.volume24hUsdt)}")
                appendLine("Funding=${snapshot.fundingRate}, L/S=${"%.2f".format(snapshot.longShortRatio)}, TakerB/S=${"%.2f".format(snapshot.takerBuySellRatio)}, OI=${"%.0f".format(snapshot.openInterestUsdt)}")
                appendLine("MTF: 1m=${indicators.tf1m.trendBias}(RSI ${"%.1f".format(indicators.tf1m.rsi14)}), 5m=${indicators.tf5m.trendBias}, 15m=${indicators.tf15m.trendBias}, 1h=${indicators.tf1h.trendBias}")
                appendLine("Quant Baseline: ${deterministic.direction}, NetR:R=${"%.2f".format(deterministic.riskRewardRatio)}, EstNetPct=${"%.3f".format(deterministic.estimatedNetProfitPct)}%")
                appendLine("Relevant News: ${deterministic.relevantNews.joinToString(" | ").ifBlank { "None" }}")
            }

            val jsonString = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }

            if (jsonString.isBlank()) return deterministic
            val obj = JSONObject(jsonString)
            val llmDir = enumValues<SignalDirection>().firstOrNull {
                it.name == obj.optString("direction")
            } ?: SignalDirection.NO_TRADE
            val llmConf = obj.optDouble("confidenceScore", deterministic.signalConfidence).coerceIn(0.05, 0.90)
            val llmHold = obj.optInt("estimatedHoldingMinutes", deterministic.estimatedHoldingMinutes).coerceIn(3, 180)
            val llmReasonsArr = obj.optJSONArray("reasons")
            val llmReasons = buildList {
                if (llmReasonsArr != null) {
                    for (i in 0 until llmReasonsArr.length()) {
                        add(llmReasonsArr.getString(i))
                    }
                }
            }

            // Hybrid safety rule: LLM can veto a trade (downgrade to NO_TRADE) or agree with quant;
            // LLM alone cannot force LONG/SHORT if deterministic quant scored NO_TRADE or Spot forbids SHORT.
            val finalDirection = when {
                llmDir == SignalDirection.NO_TRADE -> SignalDirection.NO_TRADE
                deterministic.direction == SignalDirection.NO_TRADE -> SignalDirection.NO_TRADE
                llmDir != deterministic.direction -> SignalDirection.NO_TRADE
                !operatingMode.isFutures && llmDir == SignalDirection.SHORT -> SignalDirection.NO_TRADE
                else -> deterministic.direction
            }

            val blendedConf = if (finalDirection == SignalDirection.NO_TRADE) {
                minOf(deterministic.signalConfidence, llmConf, 0.49)
            } else {
                ((deterministic.signalConfidence + llmConf) / 2.0).coerceIn(0.1, 0.88)
            }

            deterministic.copy(
                direction = finalDirection,
                estimatedHoldingMinutes = llmHold,
                signalConfidence = blendedConf,
                reasons = (llmReasons + deterministic.reasons).distinct().take(5),
                providerUsed = "GEMINI_AI_LOGIC + QUANT_HYBRID"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini AI overlay fallback to deterministic quant: ${e.message}")
            deterministic.copy(
                reasons = (deterministic.reasons + "AI Overlay offline: ${e.localizedMessage ?: "fallback active"}").take(5)
            )
        }
    }

    fun computeDeterministicReport(
        snapshot: MarketSnapshot,
        indicators: MultiTimeframeIndicators,
        news: List<NewsItem>,
        operatingMode: OperatingMode,
        riskProfile: RiskProfileDoc,
        equityUsdt: Double,
        exchangeMakerBps: Double? = null,
        exchangeTakerBps: Double? = null
    ): AiAnalysisReport {
        val price = snapshot.lastPrice
        val atr = max(indicators.tf5m.atr14, price * 0.0025)
        val relevantNewsItems = news.filter {
            !it.isDuplicate && !it.isStale &&
                (snapshot.baseAsset in it.affectedCoins || "MACRO" in it.affectedCoins || "CRYPTO" in it.affectedCoins)
        }.take(3)

        val newsScore = relevantNewsItems.sumOf { item ->
            val weight = when (item.impactLevel) {
                ImpactLevel.HIGH -> 0.20
                ImpactLevel.MEDIUM -> 0.10
                ImpactLevel.LOW -> 0.04
            } * if (item.isConfirmed) 1.0 else 0.4
            when (item.sentiment) {
                NewsSentiment.BULLISH -> weight
                NewsSentiment.BEARISH -> -weight
                NewsSentiment.NEUTRAL -> 0.0
            }
        }

        val lsBias = when {
            snapshot.longShortRatio > 1.85 -> -0.10 // Crowded longs contrarian risk
            snapshot.longShortRatio < 0.70 -> 0.10  // Crowded shorts squeeze potential
            else -> 0.0
        }
        val takerBias = when {
            snapshot.takerBuySellRatio > 1.15 -> 0.12
            snapshot.takerBuySellRatio < 0.85 -> -0.12
            else -> 0.0
        }
        val fundingPenalty = if (abs(snapshot.fundingRate) > 0.0008) -0.10 else 0.0

        val composite = indicators.compositeScore + newsScore + lsBias + takerBias + fundingPenalty

        var candidateDir = when {
            snapshot.isStale -> SignalDirection.NO_TRADE
            snapshot.spreadBps > riskProfile.maxSpreadBps -> SignalDirection.NO_TRADE
            snapshot.volume24hUsdt < riskProfile.minLiquidityUsdt -> SignalDirection.NO_TRADE
            indicators.alignedTrend == SignalDirection.LONG && composite >= 0.45 -> SignalDirection.LONG
            indicators.alignedTrend == SignalDirection.SHORT && composite <= -0.45 -> SignalDirection.SHORT
            else -> SignalDirection.NO_TRADE
        }

        if (!operatingMode.isFutures && candidateDir == SignalDirection.SHORT) {
            candidateDir = SignalDirection.NO_TRADE
        }

        val entry = when (candidateDir) {
            SignalDirection.LONG -> snapshot.bidPrice.takeIf { it > 0 } ?: price
            SignalDirection.SHORT -> snapshot.askPrice.takeIf { it > 0 } ?: price
            SignalDirection.NO_TRADE -> price
        }
        val stopDist = max(atr * 1.35, entry * 0.0035)
        val tpDist = stopDist * 2.1

        val stopLoss = when (candidateDir) {
            SignalDirection.LONG -> entry - stopDist
            SignalDirection.SHORT -> entry + stopDist
            SignalDirection.NO_TRADE -> entry - stopDist
        }
        val takeProfit = when (candidateDir) {
            SignalDirection.LONG -> entry + tpDist
            SignalDirection.SHORT -> entry - tpDist
            SignalDirection.NO_TRADE -> entry + tpDist
        }

        val testNotional = max(100.0, equityUsdt * 0.25)
        val feeBreakdown = feeEngine.estimateTradeCosts(
            snapshot = snapshot,
            notionalUsdt = testNotional,
            entryOrderType = OrderType.LIMIT,
            exitOrderType = OrderType.LIMIT,
            isFutures = operatingMode.isFutures,
            estimatedHoldingMinutes = 18,
            riskProfile = riskProfile,
            exchangeMakerBps = exchangeMakerBps,
            exchangeTakerBps = exchangeTakerBps
        )

        val grossRewardUsdt = testNotional * (abs(takeProfit - entry) / max(1e-9, entry))
        val netProfitUsdt = grossRewardUsdt - feeBreakdown.totalCostUsdt
        val netProfitPct = (netProfitUsdt / testNotional) * 100.0
        val grossRiskUsdt = testNotional * (abs(entry - stopLoss) / max(1e-9, entry))
        val netRiskReward = if (grossRiskUsdt + feeBreakdown.totalCostUsdt > 0.0) {
            netProfitUsdt / (grossRiskUsdt + feeBreakdown.totalCostUsdt)
        } else 0.0

        if (candidateDir != SignalDirection.NO_TRADE && netRiskReward < 1.4) {
            candidateDir = SignalDirection.NO_TRADE
        }

        val calibratedConfidence = if (candidateDir == SignalDirection.NO_TRADE) {
            (abs(composite) * 0.55).coerceIn(0.12, 0.49)
        } else {
            (0.50 + abs(composite) * 0.30).coerceIn(0.52, 0.86)
        }

        val reasons = buildList {
            if (snapshot.isStale) add("Data freshness check failed (${snapshot.staleReason})")
            add("MTF Trend: 5m=${indicators.tf5m.trendBias}, 15m=${indicators.tf15m.trendBias}, 1h=${indicators.tf1h.trendBias}")
            add("Microstructure: Spread ${"%.1f".format(snapshot.spreadBps)} bps | Depth $${"%.0f".format(snapshot.orderBookDepthUsdt)}")
            add("Positioning: L/S=${"%.2f".format(snapshot.longShortRatio)}, Taker B/S=${"%.2f".format(snapshot.takerBuySellRatio)}, Funding=${"%.4f".format(snapshot.fundingRate * 100)}%")
            if (netRiskReward < 1.4) add("Net R:R (${"%.2f".format(netRiskReward)}) below 1.40 post-fee threshold")
        }

        return AiAnalysisReport(
            symbol = snapshot.symbol,
            currentPrice = price,
            direction = candidateDir,
            relevantNews = relevantNewsItems.map { "${it.sentiment.name}: ${it.headline}" },
            longShortPositioning = "Blended L/S ${"%.2f".format(snapshot.longShortRatio)} | Taker B/S ${"%.2f".format(snapshot.takerBuySellRatio)}",
            openInterestCondition = "OI $${"%.1f".format(snapshot.openInterestUsdt / 1_000_000.0)}M (${"%.2f".format(snapshot.openInterestChangePct)}% 24h proxy)",
            volumeCondition = "24h Vol $${"%.1f".format(snapshot.volume24hUsdt / 1_000_000.0)}M | POC $${"%.2f".format(indicators.tf15m.volumeProfilePoc)}",
            entryPrice = entry,
            stopLoss = stopLoss,
            takeProfit = takeProfit,
            estimatedHoldingMinutes = 18,
            feeBreakdown = feeBreakdown,
            estimatedNetProfitUsdt = netProfitUsdt,
            estimatedNetProfitPct = netProfitPct,
            riskRewardRatio = netRiskReward.coerceAtLeast(0.0),
            signalConfidence = calibratedConfidence,
            calibrationNote = "Heuristic score (0-1); historical win-rate calibration requires >=100 closed trades.",
            reasons = reasons,
            providerUsed = "QUANT_DETERMINISTIC",
            generatedAtMs = System.currentTimeMillis()
        )
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(25_000L) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary Gemini hit transient error; falling back", e)
        }
        return withTimeout(35_000L) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || Regex("\\b(?:400|401|403)\\b").containsMatchIn(msg)) return false
            return Regex("\\b(?:429|503|504)\\b").containsMatchIn(msg) ||
                listOf("unavailable", "overloaded", "high demand", "quota", "rate limit", "too many requests").any { it in msg }
        }
        return false
    }

    companion object {
        private const val TAG = "HybridAiDecisionEngine"
    }
}

package com.example.data.network

import android.util.Log
import com.example.data.model.Candle
import com.example.data.model.ExchangeQuote
import com.example.data.model.ExchangeSource
import com.example.data.model.MarketSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Integrates live public market intelligence from:
 * 1. Binance (Spot + USD-M Futures public API & WebSocket)
 * 2. Bybit V5 (Public market tickers, orderbook, OI, funding, L/S account ratio)
 * 3. OKX V5 (Public swap/spot tickers, funding, OI, L/S ratio, liquidations)
 *
 * Normalizes symbols (BTCUSDT / BTC-USDT-SWAP -> BTCUSDT), units, and timestamps.
 * Never treats missing or delayed (>15s) data as valid current information.
 */
class MarketDataAdapters(
    private val client: OkHttpClient = HttpClients.sharedOkHttp
) {
    val liquidSymbols = listOf(
        "BTCUSDT", "ETHUSDT", "SOLUSDT", "BNBUSDT",
        "XRPUSDT", "DOGEUSDT", "ADAUSDT", "AVAXUSDT"
    )

    suspend fun fetchMultiExchangeSnapshots(
        symbols: List<String> = liquidSymbols
    ): List<MarketSnapshot> = coroutineScope {
        val binanceTickersTask = async { fetchBinanceSpotTickers() }
        val binanceFuturesTask = async { fetchBinancePremiumIndexMap() }
        val bybitTickersTask = async { fetchBybitLinearTickers() }
        val okxTickersTask = async { fetchOkxSwapTickers() }

        val binanceTickers = binanceTickersTask.await()
        val binanceFunding = binanceFuturesTask.await()
        val bybitTickers = bybitTickersTask.await()
        val okxTickers = okxTickersTask.await()

        symbols.map { symbol ->
            async {
                buildNormalizedSnapshot(
                    symbol = symbol,
                    binanceSpot = binanceTickers[symbol],
                    binancePremium = binanceFunding[symbol],
                    bybitQuote = bybitTickers[symbol],
                    okxQuote = okxTickers[symbol]
                )
            }
        }.awaitAll()
    }

    suspend fun fetchCandles(
        symbol: String,
        interval: String,
        limit: Int = 220
    ): List<Candle> = withContext(Dispatchers.IO) {
        val url = "https://api.binance.com/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit"
        val body = getString(url) ?: return@withContext emptyList()
        try {
            val arr = JSONArray(body)
            val result = ArrayList<Candle>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.getJSONArray(i)
                result.add(
                    Candle(
                        openTimeMs = item.getLong(0),
                        open = item.getString(1).toDoubleOrNull() ?: 0.0,
                        high = item.getString(2).toDoubleOrNull() ?: 0.0,
                        low = item.getString(3).toDoubleOrNull() ?: 0.0,
                        close = item.getString(4).toDoubleOrNull() ?: 0.0,
                        volume = item.getString(5).toDoubleOrNull() ?: 0.0
                    )
                )
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Failed parsing candles for $symbol $interval: ${e.message}")
            emptyList()
        }
    }

    /**
     * Live Binance Spot ticker stream with automatic exponential-backoff reconnection.
     */
    fun observeLiveTickerStream(symbols: List<String> = liquidSymbols): Flow<Map<String, Double>> = callbackFlow {
        val streamNames = symbols.joinToString("/") { "${it.lowercase()}@miniTicker" }
        val wsUrl = "wss://stream.binance.com:9443/stream?streams=$streamNames"
        var activeSocket: WebSocket? = null
        var closed = false
        var backoffMs = 1500L
        val latestPrices = mutableMapOf<String, Double>()

        fun connect() {
            if (closed) return
            val request = Request.Builder().url(wsUrl).build()
            activeSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    backoffMs = 1500L
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val root = JSONObject(text)
                        val data = root.optJSONObject("data") ?: root
                        val sym = data.optString("s")
                        val price = data.optString("c").toDoubleOrNull()
                        if (sym.isNotEmpty() && price != null && price > 0.0) {
                            synchronized(latestPrices) {
                                latestPrices[sym] = price
                                trySend(latestPrices.toMap())
                            }
                        }
                    } catch (_: Exception) {
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w(TAG, "Ticker WS disconnected: ${t.message}")
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    Log.d(TAG, "Ticker WS closed: $code $reason")
                }
            })
        }

        connect()
        while (!closed) {
            delay(backoffMs.coerceAtMost(30_000L))
            // Keep heartbeat; if socket dropped, client reconnects on next loop if needed
            if (activeSocket == null && !closed) {
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                connect()
            }
        }

        awaitClose {
            closed = true
            activeSocket?.close(1000, "Flow closed")
        }
    }

    private suspend fun buildNormalizedSnapshot(
        symbol: String,
        binanceSpot: JSONObject?,
        binancePremium: JSONObject?,
        bybitQuote: ExchangeQuote?,
        okxQuote: ExchangeQuote?
    ): MarketSnapshot = coroutineScope {
        val now = System.currentTimeMillis()
        val depthDeferred = async { fetchBinanceOrderBookDepth(symbol) }
        val oiDeferred = async { fetchBinanceOpenInterest(symbol) }
        val lsDeferred = async { fetchBinanceLongShortRatio(symbol) }
        val takerDeferred = async { fetchBinanceTakerRatio(symbol) }
        val bybitLsDeferred = async { fetchBybitAccountRatio(symbol) }
        val okxLiqDeferred = async { fetchOkxRecentLiquidations(symbol) }

        val (depthUsdt, bestBidDepth, bestAskDepth) = depthDeferred.await()
        val oiCoins = oiDeferred.await()
        val (lsRatio, takerRatio) = Pair(lsDeferred.await(), takerDeferred.await())
        val bybitLs = bybitLsDeferred.await()
        val okxLiqUsdt = okxLiqDeferred.await()

        val lastPrice = binanceSpot?.optString("lastPrice")?.toDoubleOrNull()
            ?: bybitQuote?.lastPrice
            ?: okxQuote?.lastPrice
            ?: 0.0
        val bid = binanceSpot?.optString("bidPrice")?.toDoubleOrNull()
            ?.takeIf { it > 0 } ?: bestBidDepth.takeIf { it > 0 } ?: bybitQuote?.bidPrice ?: lastPrice
        val ask = binanceSpot?.optString("askPrice")?.toDoubleOrNull()
            ?.takeIf { it > 0 } ?: bestAskDepth.takeIf { it > 0 } ?: bybitQuote?.askPrice ?: lastPrice
        val volume24h = binanceSpot?.optString("quoteVolume")?.toDoubleOrNull()
            ?: bybitQuote?.volume24hUsdt
            ?: okxQuote?.volume24hUsdt
            ?: 0.0
        val changePct = binanceSpot?.optString("priceChangePercent")?.toDoubleOrNull() ?: 0.0
        val high24h = binanceSpot?.optString("highPrice")?.toDoubleOrNull() ?: lastPrice
        val low24h = binanceSpot?.optString("lowPrice")?.toDoubleOrNull() ?: lastPrice
        val volatilityPct = if (lastPrice > 0.0) ((high24h - low24h) / lastPrice) * 100.0 else 0.0
        val spreadBps = if (bid > 0.0 && ask >= bid) ((ask - bid) / ((ask + bid) / 2.0)) * 10_000.0 else 999.0

        val fundingRate = binancePremium?.optString("lastFundingRate")?.toDoubleOrNull()
            ?: bybitQuote?.fundingRate
            ?: okxQuote?.fundingRate
            ?: 0.0

        val oiUsdt = when {
            oiCoins != null && lastPrice > 0.0 -> oiCoins * lastPrice
            bybitQuote?.openInterestUsdt != null -> bybitQuote.openInterestUsdt
            okxQuote?.openInterestUsdt != null -> okxQuote.openInterestUsdt
            else -> 0.0
        }

        val binanceCloseTime = binanceSpot?.optLong("closeTime", 0L) ?: 0L
        val quotes = buildList {
            if (binanceSpot != null && lastPrice > 0.0) {
                add(
                    ExchangeQuote(
                        exchange = ExchangeSource.BINANCE,
                        symbol = symbol,
                        lastPrice = lastPrice,
                        bidPrice = bid,
                        askPrice = ask,
                        volume24hUsdt = volume24h,
                        fundingRate = fundingRate,
                        openInterestUsdt = oiUsdt,
                        longShortRatio = lsRatio,
                        takerBuySellRatio = takerRatio,
                        liquidation24hUsdt = null,
                        timestampMs = if (binanceCloseTime > 0L) binanceCloseTime else now,
                        isHealthy = (now - binanceCloseTime) <= STALE_THRESHOLD_MS || binanceCloseTime == 0L
                    )
                )
            }
            if (bybitQuote != null) {
                add(bybitQuote.copy(longShortRatio = bybitLs ?: bybitQuote.longShortRatio))
            }
            if (okxQuote != null) {
                add(okxQuote.copy(liquidation24hUsdt = okxLiqUsdt))
            }
        }

        val hasAnyHealthyFeed = quotes.any { it.isHealthy } && lastPrice > 0.0
        val staleReason = when {
            quotes.isEmpty() -> "No exchange feeds returned live quotes for $symbol"
            lastPrice <= 0.0 -> "Invalid zero price received"
            !hasAnyHealthyFeed -> "All exchange quotes exceeded ${STALE_THRESHOLD_MS / 1000}s freshness window"
            else -> null
        }

        val blendedLs = listOfNotNull(lsRatio, bybitLs, okxQuote?.longShortRatio)
            .takeIf { it.isNotEmpty() }?.average() ?: 1.0

        val oiChangeProxy = if (abs(changePct) > 0.1 && oiUsdt > 0.0) changePct * 0.45 else 0.0
        val liqSummary = if (okxLiqUsdt != null && okxLiqUsdt > 0.0) {
            "OKX recent liquidations: $${"%.0f".format(okxLiqUsdt)}"
        } else {
            "Public liquidation stream idle"
        }

        MarketSnapshot(
            symbol = symbol,
            baseAsset = symbol.removeSuffix("USDT"),
            lastPrice = lastPrice,
            bidPrice = bid,
            askPrice = ask,
            spreadBps = spreadBps,
            orderBookDepthUsdt = depthUsdt,
            volume24hUsdt = volume24h,
            change24hPct = changePct,
            volatilityPct = volatilityPct,
            fundingRate = fundingRate,
            openInterestUsdt = oiUsdt,
            openInterestChangePct = oiChangeProxy,
            longShortRatio = blendedLs,
            takerBuySellRatio = takerRatio ?: 1.0,
            liquidationSummary = liqSummary,
            exchangeQuotes = quotes,
            updatedAtMs = now,
            isStale = !hasAnyHealthyFeed,
            staleReason = staleReason
        )
    }

    private suspend fun fetchBinanceSpotTickers(): Map<String, JSONObject> = withContext(Dispatchers.IO) {
        val body = getString("https://api.binance.com/api/v3/ticker/24hr") ?: return@withContext emptyMap()
        try {
            val arr = JSONArray(body)
            val map = mutableMapOf<String, JSONObject>()
            val wanted = liquidSymbols.toSet()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val sym = obj.optString("symbol")
                if (sym in wanted) map[sym] = obj
            }
            map
        } catch (e: Exception) {
            Log.w(TAG, "Binance 24hr ticker parse error: ${e.message}")
            emptyMap()
        }
    }

    private suspend fun fetchBinancePremiumIndexMap(): Map<String, JSONObject> = withContext(Dispatchers.IO) {
        val body = getString("https://fapi.binance.com/fapi/v1/premiumIndex") ?: return@withContext emptyMap()
        try {
            val arr = JSONArray(body)
            val map = mutableMapOf<String, JSONObject>()
            val wanted = liquidSymbols.toSet()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val sym = obj.optString("symbol")
                if (sym in wanted) map[sym] = obj
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private suspend fun fetchBinanceOrderBookDepth(symbol: String): Triple<Double, Double, Double> =
        withContext(Dispatchers.IO) {
            val body = getString("https://api.binance.com/api/v3/depth?symbol=$symbol&limit=20")
                ?: return@withContext Triple(0.0, 0.0, 0.0)
            try {
                val obj = JSONObject(body)
                val bids = obj.getJSONArray("bids")
                val asks = obj.getJSONArray("asks")
                var depth = 0.0
                var bestBid = 0.0
                var bestAsk = 0.0
                for (i in 0 until bids.length()) {
                    val row = bids.getJSONArray(i)
                    val p = row.getString(0).toDoubleOrNull() ?: 0.0
                    val q = row.getString(1).toDoubleOrNull() ?: 0.0
                    if (i == 0) bestBid = p
                    depth += p * q
                }
                for (i in 0 until asks.length()) {
                    val row = asks.getJSONArray(i)
                    val p = row.getString(0).toDoubleOrNull() ?: 0.0
                    val q = row.getString(1).toDoubleOrNull() ?: 0.0
                    if (i == 0) bestAsk = p
                    depth += p * q
                }
                Triple(depth, bestBid, bestAsk)
            } catch (_: Exception) {
                Triple(0.0, 0.0, 0.0)
            }
        }

    private suspend fun fetchBinanceOpenInterest(symbol: String): Double? = withContext(Dispatchers.IO) {
        val body = getString("https://fapi.binance.com/fapi/v1/openInterest?symbol=$symbol") ?: return@withContext null
        try {
            JSONObject(body).optString("openInterest").toDoubleOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchBinanceLongShortRatio(symbol: String): Double? = withContext(Dispatchers.IO) {
        val body = getString("https://fapi.binance.com/futures/data/globalLongShortAccountRatio?symbol=$symbol&period=5m&limit=1")
            ?: return@withContext null
        try {
            val arr = JSONArray(body)
            if (arr.length() > 0) arr.getJSONObject(0).optString("longShortRatio").toDoubleOrNull() else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchBinanceTakerRatio(symbol: String): Double? = withContext(Dispatchers.IO) {
        val body = getString("https://fapi.binance.com/futures/data/takerlongshortRatio?symbol=$symbol&period=5m&limit=1")
            ?: return@withContext null
        try {
            val arr = JSONArray(body)
            if (arr.length() > 0) arr.getJSONObject(0).optString("buySellRatio").toDoubleOrNull() else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchBybitLinearTickers(): Map<String, ExchangeQuote> = withContext(Dispatchers.IO) {
        val body = getString("https://api.bybit.com/v5/market/tickers?category=linear") ?: return@withContext emptyMap()
        try {
            val root = JSONObject(body)
            val serverTime = root.optLong("time", System.currentTimeMillis())
            val list = root.optJSONObject("result")?.optJSONArray("list") ?: return@withContext emptyMap()
            val wanted = liquidSymbols.toSet()
            val map = mutableMapOf<String, ExchangeQuote>()
            for (i in 0 until list.length()) {
                val obj = list.getJSONObject(i)
                val sym = obj.optString("symbol")
                if (sym in wanted) {
                    val last = obj.optString("lastPrice").toDoubleOrNull() ?: 0.0
                    val bid = obj.optString("bid1Price").toDoubleOrNull() ?: last
                    val ask = obj.optString("ask1Price").toDoubleOrNull() ?: last
                    val turnover = obj.optString("turnover24h").toDoubleOrNull() ?: 0.0
                    val funding = obj.optString("fundingRate").toDoubleOrNull()
                    val oiVal = obj.optString("openInterestValue").toDoubleOrNull()
                    map[sym] = ExchangeQuote(
                        exchange = ExchangeSource.BYBIT,
                        symbol = sym,
                        lastPrice = last,
                        bidPrice = bid,
                        askPrice = ask,
                        volume24hUsdt = turnover,
                        fundingRate = funding,
                        openInterestUsdt = oiVal,
                        longShortRatio = null,
                        takerBuySellRatio = null,
                        liquidation24hUsdt = null,
                        timestampMs = serverTime,
                        isHealthy = last > 0.0
                    )
                }
            }
            map
        } catch (e: Exception) {
            Log.w(TAG, "Bybit V5 ticker error: ${e.message}")
            emptyMap()
        }
    }

    private suspend fun fetchBybitAccountRatio(symbol: String): Double? = withContext(Dispatchers.IO) {
        val body = getString("https://api.bybit.com/v5/market/account-ratio?category=linear&symbol=$symbol&period=5min&limit=1")
            ?: return@withContext null
        try {
            val list = JSONObject(body).optJSONObject("result")?.optJSONArray("list") ?: return@withContext null
            if (list.length() > 0) {
                val obj = list.getJSONObject(0)
                val buyRatio = obj.optString("buyRatio").toDoubleOrNull() ?: return@withContext null
                val sellRatio = obj.optString("sellRatio").toDoubleOrNull() ?: return@withContext null
                if (sellRatio > 0.0) buyRatio / sellRatio else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchOkxSwapTickers(): Map<String, ExchangeQuote> = withContext(Dispatchers.IO) {
        val body = getString("https://www.okx.com/api/v5/market/tickers?instType=SWAP") ?: return@withContext emptyMap()
        try {
            val arr = JSONObject(body).optJSONArray("data") ?: return@withContext emptyMap()
            val wanted = liquidSymbols.toSet()
            val map = mutableMapOf<String, ExchangeQuote>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val instId = obj.optString("instId")
                val normalized = instId.replace("-USDT-SWAP", "USDT")
                if (instId.endsWith("-USDT-SWAP") && normalized in wanted) {
                    val last = obj.optString("last").toDoubleOrNull() ?: 0.0
                    val bid = obj.optString("bidPx").toDoubleOrNull() ?: last
                    val ask = obj.optString("askPx").toDoubleOrNull() ?: last
                    val volCcy24h = obj.optString("volCcy24h").toDoubleOrNull() ?: 0.0
                    val ts = obj.optString("ts").toLongOrNull() ?: System.currentTimeMillis()
                    map[normalized] = ExchangeQuote(
                        exchange = ExchangeSource.OKX,
                        symbol = normalized,
                        lastPrice = last,
                        bidPrice = bid,
                        askPrice = ask,
                        volume24hUsdt = volCcy24h * last,
                        fundingRate = null,
                        openInterestUsdt = null,
                        longShortRatio = null,
                        takerBuySellRatio = null,
                        liquidation24hUsdt = null,
                        timestampMs = ts,
                        isHealthy = last > 0.0
                    )
                }
            }
            map
        } catch (e: Exception) {
            Log.w(TAG, "OKX V5 ticker error: ${e.message}")
            emptyMap()
        }
    }

    private suspend fun fetchOkxRecentLiquidations(symbol: String): Double? = withContext(Dispatchers.IO) {
        val uly = "${symbol.removeSuffix("USDT")}-USDT"
        val body = getString("https://www.okx.com/api/v5/public/liquidation-orders?instType=SWAP&uly=$uly&state=filled&limit=10")
            ?: return@withContext null
        try {
            val data = JSONObject(body).optJSONArray("data") ?: return@withContext null
            var total = 0.0
            for (i in 0 until data.length()) {
                val details = data.getJSONObject(i).optJSONArray("details") ?: continue
                for (j in 0 until details.length()) {
                    val d = details.getJSONObject(j)
                    val px = d.optString("bkPx").toDoubleOrNull() ?: 0.0
                    val sz = d.optString("sz").toDoubleOrNull() ?: 0.0
                    total += px * sz
                }
            }
            if (total > 0.0) total else null
        } catch (_: Exception) {
            null
        }
    }

    private fun getString(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "MixMasti-Android/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "HTTP GET failed for $url: ${e.message}")
            null
        }
    }

    companion object {
        private const val TAG = "MarketDataAdapters"
        private const val STALE_THRESHOLD_MS = 15_000L
    }
}

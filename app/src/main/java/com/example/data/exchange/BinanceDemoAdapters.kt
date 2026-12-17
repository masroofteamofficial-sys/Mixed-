package com.example.data.exchange

import android.util.Log
import com.example.data.model.OrderSide
import com.example.data.model.OrderType
import com.example.data.network.HttpClients
import com.example.security.DecryptedApiPair
import com.example.security.SecretVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class SymbolFilters(
    val symbol: String,
    val stepSize: Double = 0.001,
    val tickSize: Double = 0.01,
    val minNotional: Double = 10.0
)

data class DemoOrderResponse(
    val success: Boolean,
    val orderId: String,
    val clientOrderId: String,
    val status: String,
    val executedQty: Double,
    val avgPrice: Double,
    val commissionUsdt: Double,
    val errorMessage: String? = null
)

data class DemoPositionInfo(
    val symbol: String,
    val positionAmt: Double,
    val entryPrice: Double,
    val unrealizedProfit: Double,
    val leverage: Int
)

data class DemoAccountInfo(
    val availableUsdt: Double,
    val walletUsdt: Double,
    val makerBps: Double?,
    val takerBps: Double?
)

data class ProtectiveOrdersResult(
    val stopLossPlaced: Boolean,
    val takeProfitPlaced: Boolean,
    val summary: String
)

object BinanceEndpoints {
    const val SPOT_DEMO_URL = "https://demo-api.binance.com"
    const val FUTURES_DEMO_URL = "https://demo-fapi.binance.com"
    const val SPOT_LIVE_URL = "https://api.binance.com"
    const val FUTURES_LIVE_URL = "https://fapi.binance.com"
}

/**
 * Shared Binance Spot REST adapter strictly isolated by [isLive].
 * Demo -> https://demo-api.binance.com
 * Live -> https://api.binance.com
 * Demo and Live base URLs are immutable and never mixed.
 */
open class BinanceSpotAdapter(
    val isLive: Boolean,
    private val client: OkHttpClient = HttpClients.sharedOkHttp
) {
    val baseUrl: String = if (isLive) BinanceEndpoints.SPOT_LIVE_URL else BinanceEndpoints.SPOT_DEMO_URL
    private val envTag: String = if (isLive) "BinanceSpotLive" else "BinanceSpotDemo"
    private val envLabel: String = if (isLive) "Spot Live" else "Spot Demo"

    init {
        if (isLive) {
            require(baseUrl == BinanceEndpoints.SPOT_LIVE_URL && !baseUrl.contains("demo")) {
                "Spot Live adapter must never point to a Demo endpoint."
            }
        } else {
            require(baseUrl == BinanceEndpoints.SPOT_DEMO_URL && baseUrl.contains("demo-api")) {
                "Spot Demo adapter must never point to a Live endpoint."
            }
        }
    }

    suspend fun testConnectivity(): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v3/ping").build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getAccountInfo(creds: DecryptedApiPair): Result<DemoAccountInfo> = withContext(Dispatchers.IO) {
        try {
            val json = signedRequest("GET", "/api/v3/account", emptyMap(), creds)
            val balances = json.optJSONArray("balances") ?: JSONArray()
            var freeUsdt = 0.0
            var lockedUsdt = 0.0
            for (i in 0 until balances.length()) {
                val b = balances.getJSONObject(i)
                if (b.optString("asset") == "USDT") {
                    freeUsdt = b.optString("free").toDoubleOrNull() ?: 0.0
                    lockedUsdt = b.optString("locked").toDoubleOrNull() ?: 0.0
                    break
                }
            }
            val rates = json.optJSONObject("commissionRates")
            val makerBps = rates?.optString("maker")?.toDoubleOrNull()?.let { it * 10_000.0 }
            val takerBps = rates?.optString("taker")?.toDoubleOrNull()?.let { it * 10_000.0 }
            Result.success(
                DemoAccountInfo(
                    availableUsdt = freeUsdt,
                    walletUsdt = freeUsdt + lockedUsdt,
                    makerBps = makerBps,
                    takerBps = takerBps
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getSymbolFilters(symbol: String): SymbolFilters = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v3/exchangeInfo?symbol=$symbol").build()
            val body = client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
                ?: return@withContext SymbolFilters(symbol)
            val symObj = JSONObject(body).optJSONArray("symbols")?.optJSONObject(0)
                ?: return@withContext SymbolFilters(symbol)
            val filters = symObj.optJSONArray("filters") ?: return@withContext SymbolFilters(symbol)
            var stepSize = 0.001
            var tickSize = 0.01
            var minNotional = 10.0
            for (i in 0 until filters.length()) {
                val f = filters.getJSONObject(i)
                when (f.optString("filterType")) {
                    "LOT_SIZE" -> stepSize = f.optString("stepSize").toDoubleOrNull() ?: stepSize
                    "PRICE_FILTER" -> tickSize = f.optString("tickSize").toDoubleOrNull() ?: tickSize
                    "NOTIONAL", "MIN_NOTIONAL" -> minNotional = f.optString("minNotional").toDoubleOrNull() ?: minNotional
                }
            }
            SymbolFilters(symbol, stepSize, tickSize, minNotional)
        } catch (_: Exception) {
            SymbolFilters(symbol)
        }
    }

    suspend fun placeOrder(
        creds: DecryptedApiPair,
        symbol: String,
        side: OrderSide,
        orderType: OrderType,
        quantity: Double,
        price: Double?,
        clientOrderId: String
    ): DemoOrderResponse = withContext(Dispatchers.IO) {
        try {
            val binanceSide = if (side == OrderSide.LONG || side == OrderSide.BUY) "BUY" else "SELL"
            val params = linkedMapOf(
                "symbol" to symbol,
                "side" to binanceSide,
                "type" to orderType.name,
                "quantity" to formatDecimal(quantity),
                "newClientOrderId" to clientOrderId
            )
            if (orderType == OrderType.LIMIT && price != null) {
                params["timeInForce"] = "GTC"
                params["price"] = formatDecimal(price)
            }
            val json = signedRequest("POST", "/api/v3/order", params, creds)
            val execQty = json.optString("executedQty").toDoubleOrNull() ?: quantity
            val cumQuote = json.optString("cummulativeQuoteQty").toDoubleOrNull() ?: 0.0
            val avgPx = if (execQty > 0.0 && cumQuote > 0.0) cumQuote / execQty else (price ?: 0.0)
            val fills = json.optJSONArray("fills")
            var fee = 0.0
            if (fills != null) {
                for (i in 0 until fills.length()) {
                    val f = fills.getJSONObject(i)
                    if (f.optString("commissionAsset") == "USDT") {
                        fee += f.optString("commission").toDoubleOrNull() ?: 0.0
                    }
                }
            }
            DemoOrderResponse(
                success = true,
                orderId = json.optLong("orderId").toString(),
                clientOrderId = json.optString("clientOrderId", clientOrderId),
                status = json.optString("status", "NEW"),
                executedQty = execQty,
                avgPrice = avgPx,
                commissionUsdt = fee
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DemoOrderResponse(
                success = false,
                orderId = "",
                clientOrderId = clientOrderId,
                status = "REJECTED",
                executedQty = 0.0,
                avgPrice = 0.0,
                commissionUsdt = 0.0,
                errorMessage = e.localizedMessage ?: "$envLabel order failed"
            )
        }
    }

    suspend fun cancelAllOpenOrders(creds: DecryptedApiPair, symbols: List<String>): Int = withContext(Dispatchers.IO) {
        var cancelled = 0
        for (sym in symbols) {
            try {
                signedRequest("DELETE", "/api/v3/openOrders", mapOf("symbol" to sym), creds)
                cancelled++
            } catch (_: Exception) {
            }
        }
        cancelled
    }

    /**
     * Automatically places protective Spot SL + TP via OCO, falling back to STOP_LOSS_LIMIT if OCO is unavailable.
     */
    suspend fun placeProtectiveOrders(
        creds: DecryptedApiPair,
        symbol: String,
        quantity: Double,
        stopLoss: Double,
        takeProfit: Double,
        tickSize: Double = 0.01
    ): ProtectiveOrdersResult = withContext(Dispatchers.IO) {
        val qtyStr = formatDecimal(quantity)
        val tpStr = formatPriceByTick(takeProfit, tickSize)
        val slTriggerStr = formatPriceByTick(stopLoss, tickSize)
        val slLimitStr = formatPriceByTick(stopLoss * 0.9985, tickSize)

        try {
            signedRequest(
                "POST",
                "/api/v3/order/oco",
                linkedMapOf(
                    "symbol" to symbol,
                    "side" to "SELL",
                    "quantity" to qtyStr,
                    "price" to tpStr,
                    "stopPrice" to slTriggerStr,
                    "stopLimitPrice" to slLimitStr,
                    "stopLimitTimeInForce" to "GTC"
                ),
                creds
            )
            return@withContext ProtectiveOrdersResult(
                stopLossPlaced = true,
                takeProfitPlaced = true,
                summary = "$envLabel OCO SL ($slTriggerStr) & TP ($tpStr) placed"
            )
        } catch (_: Exception) {
        }

        val slPlaced = try {
            signedRequest(
                "POST",
                "/api/v3/order",
                linkedMapOf(
                    "symbol" to symbol,
                    "side" to "SELL",
                    "type" to "STOP_LOSS_LIMIT",
                    "quantity" to qtyStr,
                    "stopPrice" to slTriggerStr,
                    "price" to slLimitStr,
                    "timeInForce" to "GTC"
                ),
                creds
            )
            true
        } catch (_: Exception) {
            false
        }

        ProtectiveOrdersResult(
            stopLossPlaced = slPlaced,
            takeProfitPlaced = false,
            summary = if (slPlaced) "$envLabel STOP_LOSS_LIMIT ($slTriggerStr) placed; TP monitored locally"
            else "$envLabel exchange SL unavailable; Terminal Guard SL ($slTriggerStr) active"
        )
    }

    suspend fun closePositionMarket(
        creds: DecryptedApiPair,
        symbol: String,
        entrySide: OrderSide,
        quantity: Double
    ): DemoOrderResponse = withContext(Dispatchers.IO) {
        try {
            signedRequest("DELETE", "/api/v3/openOrders", mapOf("symbol" to symbol), creds)
        } catch (_: Exception) {
        }
        val closeSide = if (entrySide == OrderSide.LONG || entrySide == OrderSide.BUY) OrderSide.SELL else OrderSide.BUY
        placeOrder(
            creds = creds,
            symbol = symbol,
            side = closeSide,
            orderType = OrderType.MARKET,
            quantity = quantity,
            price = null,
            clientOrderId = "close_${symbol}_${System.currentTimeMillis() / 1000}"
        )
    }

    private fun signedRequest(
        method: String,
        path: String,
        params: Map<String, String>,
        creds: DecryptedApiPair
    ): JSONObject {
        val expectedPrefix = if (isLive) BinanceEndpoints.SPOT_LIVE_URL else BinanceEndpoints.SPOT_DEMO_URL
        require(baseUrl == expectedPrefix) { "Blocked mismatched Spot endpoint $baseUrl" }

        val allParams = LinkedHashMap(params)
        allParams["recvWindow"] = "5000"
        allParams["timestamp"] = System.currentTimeMillis().toString()
        val queryString = allParams.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val signature = hmacSha256(queryString, creds.apiSecret)
        val fullUrl = "$baseUrl$path?$queryString&signature=$signature"
        val builder = Request.Builder()
            .url(fullUrl)
            .header("X-MBX-APIKEY", creds.apiKey)

        when (method) {
            "POST" -> builder.post("".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }

        client.newCall(builder.build()).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = try {
                    JSONObject(rawBody).optString("msg", "HTTP ${resp.code}")
                } catch (_: Exception) {
                    "HTTP ${resp.code}"
                }
                Log.w(envTag, "API error: ${SecretVault.redactSecrets(msg)}")
                throw IllegalStateException("Binance $envLabel error: $msg")
            }
            return if (rawBody.trim().startsWith("[")) {
                JSONObject().put("items", JSONArray(rawBody))
            } else {
                JSONObject(rawBody)
            }
        }
    }
}

/**
 * Official Binance Spot Demo Adapter (https://demo-api.binance.com).
 */
class BinanceSpotDemoAdapter(
    client: OkHttpClient = HttpClients.sharedOkHttp
) : BinanceSpotAdapter(isLive = false, client = client)

/**
 * Shared Binance USD-M Futures REST adapter strictly isolated by [isLive].
 * Demo -> https://demo-fapi.binance.com
 * Live -> https://fapi.binance.com
 */
open class BinanceFuturesAdapter(
    val isLive: Boolean,
    private val client: OkHttpClient = HttpClients.sharedOkHttp
) {
    val baseUrl: String = if (isLive) BinanceEndpoints.FUTURES_LIVE_URL else BinanceEndpoints.FUTURES_DEMO_URL
    private val envTag: String = if (isLive) "BinanceFuturesLive" else "BinanceFuturesDemo"
    private val envLabel: String = if (isLive) "Futures Live" else "Futures Demo"

    init {
        if (isLive) {
            require(baseUrl == BinanceEndpoints.FUTURES_LIVE_URL && !baseUrl.contains("demo")) {
                "Futures Live adapter must never point to a Demo endpoint."
            }
        } else {
            require(baseUrl == BinanceEndpoints.FUTURES_DEMO_URL && baseUrl.contains("demo-fapi")) {
                "Futures Demo adapter must never point to a Live endpoint."
            }
        }
    }

    suspend fun testConnectivity(): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/fapi/v1/ping").build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getAccountInfo(creds: DecryptedApiPair): Result<DemoAccountInfo> = withContext(Dispatchers.IO) {
        try {
            val json = signedRequest("GET", "/fapi/v2/account", emptyMap(), creds)
            val avail = json.optString("availableBalance").toDoubleOrNull() ?: 0.0
            val wallet = json.optString("totalWalletBalance").toDoubleOrNull() ?: avail
            val feeTier = json.optInt("feeTier", 0)
            // Retrieve commission rate for BTCUSDT to avoid hardcoding estimates when authenticated
            val commJson = try {
                signedRequest("GET", "/fapi/v1/commissionRate", mapOf("symbol" to "BTCUSDT"), creds)
            } catch (_: Exception) { null }
            val makerBps = commJson?.optString("makerCommissionRate")?.toDoubleOrNull()?.let { it * 10_000.0 }
            val takerBps = commJson?.optString("takerCommissionRate")?.toDoubleOrNull()?.let { it * 10_000.0 }
            Log.d(envTag, "Connected feeTier=$feeTier")
            Result.success(DemoAccountInfo(avail, wallet, makerBps, takerBps))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setLeverage(creds: DecryptedApiPair, symbol: String, leverage: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            signedRequest("POST", "/fapi/v1/leverage", mapOf("symbol" to symbol, "leverage" to leverage.toString()), creds)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun placeOrder(
        creds: DecryptedApiPair,
        symbol: String,
        side: OrderSide,
        orderType: OrderType,
        quantity: Double,
        price: Double?,
        leverage: Int,
        clientOrderId: String
    ): DemoOrderResponse = withContext(Dispatchers.IO) {
        try {
            setLeverage(creds, symbol, leverage)
            val binanceSide = if (side == OrderSide.LONG || side == OrderSide.BUY) "BUY" else "SELL"
            val params = linkedMapOf(
                "symbol" to symbol,
                "side" to binanceSide,
                "type" to orderType.name,
                "quantity" to formatDecimal(quantity),
                "newClientOrderId" to clientOrderId
            )
            if (orderType == OrderType.LIMIT && price != null) {
                params["timeInForce"] = "GTC"
                params["price"] = formatDecimal(price)
            }
            val json = signedRequest("POST", "/fapi/v1/order", params, creds)
            DemoOrderResponse(
                success = true,
                orderId = json.optLong("orderId").toString(),
                clientOrderId = json.optString("clientOrderId", clientOrderId),
                status = json.optString("status", "NEW"),
                executedQty = json.optString("executedQty").toDoubleOrNull() ?: quantity,
                avgPrice = json.optString("avgPrice").toDoubleOrNull()?.takeIf { it > 0 } ?: (price ?: 0.0),
                commissionUsdt = 0.0
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DemoOrderResponse(
                success = false,
                orderId = "",
                clientOrderId = clientOrderId,
                status = "REJECTED",
                executedQty = 0.0,
                avgPrice = 0.0,
                commissionUsdt = 0.0,
                errorMessage = e.localizedMessage ?: "$envLabel order failed"
            )
        }
    }

    suspend fun getOpenPositions(creds: DecryptedApiPair): List<DemoPositionInfo> = withContext(Dispatchers.IO) {
        try {
            val json = signedRequest("GET", "/fapi/v2/positionRisk", emptyMap(), creds)
            val arr = json.optJSONArray("items") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val p = arr.getJSONObject(i)
                    val amt = p.optString("positionAmt").toDoubleOrNull() ?: 0.0
                    if (amt != 0.0) {
                        add(
                            DemoPositionInfo(
                                symbol = p.optString("symbol"),
                                positionAmt = amt,
                                entryPrice = p.optString("entryPrice").toDoubleOrNull() ?: 0.0,
                                unrealizedProfit = p.optString("unRealizedProfit").toDoubleOrNull() ?: 0.0,
                                leverage = p.optString("leverage").toIntOrNull() ?: 1
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun getSymbolFilters(symbol: String): SymbolFilters = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/fapi/v1/exchangeInfo").build()
            val body = client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
                ?: return@withContext SymbolFilters(symbol)
            val symbolsArr = JSONObject(body).optJSONArray("symbols") ?: return@withContext SymbolFilters(symbol)
            var symObj: JSONObject? = null
            for (i in 0 until symbolsArr.length()) {
                val cand = symbolsArr.getJSONObject(i)
                if (cand.optString("symbol") == symbol) {
                    symObj = cand
                    break
                }
            }
            val filters = symObj?.optJSONArray("filters") ?: return@withContext SymbolFilters(symbol)
            var stepSize = 0.001
            var tickSize = 0.01
            var minNotional = 5.0
            for (i in 0 until filters.length()) {
                val f = filters.getJSONObject(i)
                when (f.optString("filterType")) {
                    "LOT_SIZE" -> stepSize = f.optString("stepSize").toDoubleOrNull() ?: stepSize
                    "PRICE_FILTER" -> tickSize = f.optString("tickSize").toDoubleOrNull() ?: tickSize
                    "MIN_NOTIONAL" -> minNotional = f.optString("notional").toDoubleOrNull() ?: minNotional
                }
            }
            SymbolFilters(symbol, stepSize, tickSize, minNotional)
        } catch (_: Exception) {
            SymbolFilters(symbol)
        }
    }

    /**
     * Automatically attaches exchange-side Futures STOP_MARKET and TAKE_PROFIT_MARKET protective orders.
     */
    suspend fun placeProtectiveOrders(
        creds: DecryptedApiPair,
        symbol: String,
        entrySide: OrderSide,
        stopLoss: Double,
        takeProfit: Double,
        tickSize: Double = 0.01
    ): ProtectiveOrdersResult = withContext(Dispatchers.IO) {
        val closeSide = if (entrySide == OrderSide.LONG || entrySide == OrderSide.BUY) "SELL" else "BUY"
        val slStr = formatPriceByTick(stopLoss, tickSize)
        val tpStr = formatPriceByTick(takeProfit, tickSize)

        val slPlaced = try {
            signedRequest(
                "POST",
                "/fapi/v1/order",
                linkedMapOf(
                    "symbol" to symbol,
                    "side" to closeSide,
                    "type" to "STOP_MARKET",
                    "stopPrice" to slStr,
                    "closePosition" to "true",
                    "workingType" to "MARK_PRICE"
                ),
                creds
            )
            true
        } catch (_: Exception) {
            false
        }

        val tpPlaced = try {
            signedRequest(
                "POST",
                "/fapi/v1/order",
                linkedMapOf(
                    "symbol" to symbol,
                    "side" to closeSide,
                    "type" to "TAKE_PROFIT_MARKET",
                    "stopPrice" to tpStr,
                    "closePosition" to "true",
                    "workingType" to "MARK_PRICE"
                ),
                creds
            )
            true
        } catch (_: Exception) {
            false
        }

        ProtectiveOrdersResult(
            stopLossPlaced = slPlaced,
            takeProfitPlaced = tpPlaced,
            summary = when {
                slPlaced && tpPlaced -> "$envLabel STOP_MARKET ($slStr) & TP_MARKET ($tpStr) placed"
                slPlaced -> "$envLabel STOP_MARKET ($slStr) placed; TP monitored by Terminal Guard"
                else -> "$envLabel exchange SL failed; Terminal Guard SL ($slStr) active"
            }
        )
    }

    suspend fun closePositionMarket(
        creds: DecryptedApiPair,
        symbol: String,
        entrySide: OrderSide,
        quantity: Double
    ): DemoOrderResponse = withContext(Dispatchers.IO) {
        try {
            signedRequest("DELETE", "/fapi/v1/allOpenOrders", mapOf("symbol" to symbol), creds)
        } catch (_: Exception) {
        }
        val closeSide = if (entrySide == OrderSide.LONG || entrySide == OrderSide.BUY) "SELL" else "BUY"
        try {
            val params = linkedMapOf(
                "symbol" to symbol,
                "side" to closeSide,
                "type" to "MARKET",
                "quantity" to formatDecimal(quantity),
                "reduceOnly" to "true",
                "newClientOrderId" to "close_${symbol}_${System.currentTimeMillis() / 1000}"
            )
            val json = signedRequest("POST", "/fapi/v1/order", params, creds)
            DemoOrderResponse(
                success = true,
                orderId = json.optLong("orderId").toString(),
                clientOrderId = json.optString("clientOrderId"),
                status = json.optString("status", "FILLED"),
                executedQty = json.optString("executedQty").toDoubleOrNull() ?: quantity,
                avgPrice = json.optString("avgPrice").toDoubleOrNull() ?: 0.0,
                commissionUsdt = 0.0
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DemoOrderResponse(
                success = false,
                orderId = "",
                clientOrderId = "",
                status = "REJECTED",
                executedQty = 0.0,
                avgPrice = 0.0,
                commissionUsdt = 0.0,
                errorMessage = e.localizedMessage ?: "$envLabel close order failed"
            )
        }
    }

    suspend fun cancelAllOpenOrders(creds: DecryptedApiPair, symbols: List<String>): Int = withContext(Dispatchers.IO) {
        var cancelled = 0
        for (sym in symbols) {
            try {
                signedRequest("DELETE", "/fapi/v1/allOpenOrders", mapOf("symbol" to sym), creds)
                cancelled++
            } catch (_: Exception) {
            }
        }
        cancelled
    }

    private fun signedRequest(
        method: String,
        path: String,
        params: Map<String, String>,
        creds: DecryptedApiPair
    ): JSONObject {
        val expectedPrefix = if (isLive) BinanceEndpoints.FUTURES_LIVE_URL else BinanceEndpoints.FUTURES_DEMO_URL
        require(baseUrl == expectedPrefix) { "Blocked mismatched Futures endpoint $baseUrl" }

        val allParams = LinkedHashMap(params)
        allParams["recvWindow"] = "5000"
        allParams["timestamp"] = System.currentTimeMillis().toString()
        val queryString = allParams.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val signature = hmacSha256(queryString, creds.apiSecret)
        val fullUrl = "$baseUrl$path?$queryString&signature=$signature"
        val builder = Request.Builder()
            .url(fullUrl)
            .header("X-MBX-APIKEY", creds.apiKey)

        when (method) {
            "POST" -> builder.post("".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }

        client.newCall(builder.build()).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = try {
                    JSONObject(rawBody).optString("msg", "HTTP ${resp.code}")
                } catch (_: Exception) {
                    "HTTP ${resp.code}"
                }
                Log.w(envTag, "API error: ${SecretVault.redactSecrets(msg)}")
                throw IllegalStateException("Binance $envLabel error: $msg")
            }
            return if (rawBody.trim().startsWith("[")) {
                JSONObject().put("items", JSONArray(rawBody))
            } else {
                JSONObject(rawBody)
            }
        }
    }
}

/**
 * Official Binance USD-M Futures Demo Adapter (https://demo-fapi.binance.com).
 */
class BinanceFuturesDemoAdapter(
    client: OkHttpClient = HttpClients.sharedOkHttp
) : BinanceFuturesAdapter(isLive = false, client = client)

private fun hmacSha256(data: String, secret: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    val keySpec = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256")
    mac.init(keySpec)
    val bytes = mac.doFinal(data.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}

private fun formatDecimal(value: Double): String {
    return "%.6f".format(value).trimEnd('0').trimEnd('.')
}

private fun formatPriceByTick(price: Double, tickSize: Double): String {
    if (tickSize <= 0.0) return formatDecimal(price)
    val rounded = kotlin.math.round(price / tickSize) * tickSize
    val decimals = when {
        tickSize >= 1.0 -> 0
        tickSize >= 0.1 -> 1
        tickSize >= 0.01 -> 2
        tickSize >= 0.001 -> 3
        tickSize >= 0.0001 -> 4
        else -> 6
    }
    return "%.${decimals}f".format(rounded)
}

package com.example.data.exchange

import com.example.data.network.HttpClients
import okhttp3.OkHttpClient

/**
 * Official Binance Spot Live Adapter.
 * Strictly isolated to https://api.binance.com (never mixed with Demo URLs).
 */
class BinanceSpotLiveAdapter(
    client: OkHttpClient = HttpClients.sharedOkHttp
) : BinanceSpotAdapter(isLive = true, client = client)

/**
 * Official Binance USD-M Futures Live Adapter.
 * Strictly isolated to https://fapi.binance.com (never mixed with Demo URLs).
 */
class BinanceFuturesLiveAdapter(
    client: OkHttpClient = HttpClients.sharedOkHttp
) : BinanceFuturesAdapter(isLive = true, client = client)

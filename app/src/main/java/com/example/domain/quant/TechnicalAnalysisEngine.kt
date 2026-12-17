package com.example.domain.quant

import com.example.data.model.Candle
import com.example.data.model.MultiTimeframeIndicators
import com.example.data.model.SignalDirection
import com.example.data.model.TimeframeTechnicals
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Computes institutional technical indicators across 1m, 5m, 15m, and 1h timeframes:
 * - EMA 9, 21, 50, 200
 * - RSI (14)
 * - MACD (12, 26, 9)
 * - VWAP
 * - ATR (14)
 * - Bollinger Bands (20, 2.0)
 * - Support & Resistance clusters
 * - Candlestick pattern recognition
 * - Volume Profile Point of Control (POC)
 */
class TechnicalAnalysisEngine {

    fun analyzeMultiTimeframe(
        symbol: String,
        candles1m: List<Candle>,
        candles5m: List<Candle>,
        candles15m: List<Candle>,
        candles1h: List<Candle>
    ): MultiTimeframeIndicators {
        val tf1m = computeTimeframe("1m", candles1m)
        val tf5m = computeTimeframe("5m", candles5m)
        val tf15m = computeTimeframe("15m", candles15m)
        val tf1h = computeTimeframe("1h", candles1h)

        val weightedVotes = listOf(
            tf1m.trendBias to 0.15,
            tf5m.trendBias to 0.25,
            tf15m.trendBias to 0.30,
            tf1h.trendBias to 0.30
        )

        val longWeight = weightedVotes.filter { it.first == SignalDirection.LONG }.sumOf { it.second }
        val shortWeight = weightedVotes.filter { it.first == SignalDirection.SHORT }.sumOf { it.second }

        val aligned = when {
            longWeight >= 0.60 && tf1h.trendBias != SignalDirection.SHORT -> SignalDirection.LONG
            shortWeight >= 0.60 && tf1h.trendBias != SignalDirection.LONG -> SignalDirection.SHORT
            else -> SignalDirection.NO_TRADE
        }

        return MultiTimeframeIndicators(
            symbol = symbol,
            tf1m = tf1m,
            tf5m = tf5m,
            tf15m = tf15m,
            tf1h = tf1h,
            alignedTrend = aligned,
            compositeScore = (longWeight - shortWeight),
            candles1m = candles1m
        )
    }

    fun computeTimeframe(timeframe: String, candles: List<Candle>): TimeframeTechnicals {
        if (candles.size < 30) {
            val last = candles.lastOrNull()?.close ?: 0.0
            return TimeframeTechnicals(
                timeframe = timeframe,
                ema9 = last, ema21 = last, ema50 = last, ema200 = last,
                rsi14 = 50.0, macdLine = 0.0, macdSignal = 0.0, macdHistogram = 0.0,
                vwap = last, atr14 = 0.0, bbUpper = last, bbMiddle = last, bbLower = last,
                supportLevel = last, resistanceLevel = last, volumeProfilePoc = last,
                candlestickPattern = "Insufficient Data",
                trendBias = SignalDirection.NO_TRADE
            )
        }

        val closes = candles.map { it.close }
        val ema9Series = emaSeries(closes, 9)
        val ema21Series = emaSeries(closes, 21)
        val ema50Series = emaSeries(closes, 50)
        val ema200Series = emaSeries(closes, min(200, closes.size))

        val ema9 = ema9Series.last()
        val ema21 = ema21Series.last()
        val ema50 = ema50Series.last()
        val ema200 = ema200Series.last()

        val rsi14 = computeRsi(closes, 14)

        val ema12 = emaSeries(closes, 12)
        val ema26 = emaSeries(closes, 26)
        val macdSeries = ema12.indices.map { ema12[it] - ema26[it] }
        val signalSeries = emaSeries(macdSeries, 9)
        val macdLine = macdSeries.last()
        val macdSignal = signalSeries.last()
        val macdHist = macdLine - macdSignal

        val vwap = computeVwap(candles.takeLast(60))
        val atr14 = computeAtr(candles, 14)
        val (bbUpper, bbMid, bbLower) = computeBollinger(closes, 20, 2.0)

        val recentSlice = candles.takeLast(60)
        val support = recentSlice.minOf { it.low }
        val resistance = recentSlice.maxOf { it.high }
        val poc = computeVolumeProfilePoc(recentSlice, bins = 18)
        val pattern = detectCandlestickPattern(candles)

        val lastPrice = closes.last()
        val bullPoints = listOf(
            ema9 > ema21,
            ema21 > ema50,
            lastPrice > vwap,
            macdHist > 0.0,
            rsi14 in 48.0..68.0
        ).count { it }

        val bearPoints = listOf(
            ema9 < ema21,
            ema21 < ema50,
            lastPrice < vwap,
            macdHist < 0.0,
            rsi14 in 32.0..52.0
        ).count { it }

        val bias = when {
            bullPoints >= 4 && lastPrice >= ema200 * 0.995 -> SignalDirection.LONG
            bearPoints >= 4 && lastPrice <= ema200 * 1.005 -> SignalDirection.SHORT
            else -> SignalDirection.NO_TRADE
        }

        return TimeframeTechnicals(
            timeframe = timeframe,
            ema9 = ema9,
            ema21 = ema21,
            ema50 = ema50,
            ema200 = ema200,
            rsi14 = rsi14,
            macdLine = macdLine,
            macdSignal = macdSignal,
            macdHistogram = macdHist,
            vwap = vwap,
            atr14 = atr14,
            bbUpper = bbUpper,
            bbMiddle = bbMid,
            bbLower = bbLower,
            supportLevel = support,
            resistanceLevel = resistance,
            volumeProfilePoc = poc,
            candlestickPattern = pattern,
            trendBias = bias
        )
    }

    fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val p = max(1, period)
        val k = 2.0 / (p + 1.0)
        val out = MutableList(values.size) { values[0] }
        var prev = values[0]
        for (i in 1 until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
            out[i] = prev
        }
        return out
    }

    fun computeRsi(closes: List<Double>, period: Int = 14): Double {
        if (closes.size <= period) return 50.0
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff > 0) avgGain += diff else avgLoss += -diff
        }
        avgGain /= period
        avgLoss /= period
        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0) diff else 0.0
            val loss = if (diff < 0) -diff else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period
            avgLoss = ((avgLoss * (period - 1)) + loss) / period
        }
        if (avgLoss == 0.0) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    fun computeVwap(candles: List<Candle>): Double {
        var pvSum = 0.0
        var vSum = 0.0
        for (c in candles) {
            val typical = (c.high + c.low + c.close) / 3.0
            pvSum += typical * c.volume
            vSum += c.volume
        }
        return if (vSum > 0.0) pvSum / vSum else (candles.lastOrNull()?.close ?: 0.0)
    }

    fun computeAtr(candles: List<Candle>, period: Int = 14): Double {
        if (candles.size <= period) return 0.0
        val trs = mutableListOf<Double>()
        for (i in 1 until candles.size) {
            val cur = candles[i]
            val prev = candles[i - 1]
            val tr = max(
                cur.high - cur.low,
                max(abs(cur.high - prev.close), abs(cur.low - prev.close))
            )
            trs.add(tr)
        }
        var atr = trs.take(period).average()
        for (i in period until trs.size) {
            atr = ((atr * (period - 1)) + trs[i]) / period
        }
        return atr
    }

    fun computeBollinger(closes: List<Double>, period: Int = 20, mult: Double = 2.0): Triple<Double, Double, Double> {
        val window = closes.takeLast(period)
        if (window.isEmpty()) return Triple(0.0, 0.0, 0.0)
        val mean = window.average()
        val variance = window.sumOf { (it - mean).pow(2) } / window.size
        val std = sqrt(variance)
        return Triple(mean + mult * std, mean, mean - mult * std)
    }

    fun computeVolumeProfilePoc(candles: List<Candle>, bins: Int = 16): Double {
        if (candles.isEmpty()) return 0.0
        val minLow = candles.minOf { it.low }
        val maxHigh = candles.maxOf { it.high }
        val range = maxHigh - minLow
        if (range <= 0.0) return candles.last().close

        val binVolumes = DoubleArray(bins)
        val step = range / bins
        for (c in candles) {
            val idx = (((c.close - minLow) / step).toInt()).coerceIn(0, bins - 1)
            binVolumes[idx] += c.volume
        }
        var maxIdx = 0
        for (i in 1 until bins) {
            if (binVolumes[i] > binVolumes[maxIdx]) maxIdx = i
        }
        return minLow + (maxIdx + 0.5) * step
    }

    fun detectCandlestickPattern(candles: List<Candle>): String {
        if (candles.size < 3) return "Neutral"
        val prev = candles[candles.size - 2]
        val cur = candles.last()
        val body = abs(cur.close - cur.open)
        val range = max(1e-9, cur.high - cur.low)
        val upperWick = cur.high - max(cur.open, cur.close)
        val lowerWick = min(cur.open, cur.close) - cur.low

        return when {
            cur.close > cur.open && prev.close < prev.open &&
                cur.close >= prev.open && cur.open <= prev.close -> "Bullish Engulfing"
            cur.close < cur.open && prev.close > prev.open &&
                cur.open >= prev.close && cur.close <= prev.open -> "Bearish Engulfing"
            lowerWick > body * 2.2 && upperWick < body * 0.6 -> "Bullish Hammer / Pin Bar"
            upperWick > body * 2.2 && lowerWick < body * 0.6 -> "Bearish Shooting Star"
            body / range < 0.12 -> "Doji Indecision"
            cur.close > cur.open -> "Bullish Momentum Bar"
            else -> "Bearish Momentum Bar"
        }
    }
}

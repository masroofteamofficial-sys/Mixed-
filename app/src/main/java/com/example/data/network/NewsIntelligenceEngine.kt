package com.example.data.network

import android.util.Log
import android.util.Xml
import com.example.data.model.ImpactLevel
import com.example.data.model.NewsItem
import com.example.data.model.NewsSentiment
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale

data class RawNewsHeadline(
    val title: String,
    val publisher: String,
    val url: String,
    val publishedAtMs: Long
)

/**
 * Monitors legitimate public RSS feeds for Bitcoin/Ethereum, regulation, Federal Reserve,
 * CPI/inflation, jobs, rates, DXY, geopolitical & exchange security events.
 * Deduplicates stories, flags stale (>24h) items, distinguishes confirmed facts from speculation,
 * and classifies via Firebase AI Logic with a deterministic fallback.
 */
class NewsIntelligenceEngine(
    private val client: OkHttpClient = HttpClients.sharedOkHttp
) {
    private val publicRssSources = listOf(
        "CoinDesk" to "https://www.coindesk.com/arc/outboundfeeds/rss/",
        "Cointelegraph" to "https://cointelegraph.com/rss",
        "Federal Reserve" to "https://www.federalreserve.gov/feeds/press_monetary.xml",
        "SEC Press" to "https://www.sec.gov/news/pressreleases.rss"
    )

    private val newsSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "index" to Schema.integer("Zero-based index of headline"),
                        "affectedCoins" to Schema.array(Schema.string(), "Affected tickers e.g. BTC, ETH, SOL, ALL"),
                        "sentiment" to Schema.enumeration(listOf("BULLISH", "BEARISH", "NEUTRAL")),
                        "impactLevel" to Schema.enumeration(listOf("HIGH", "MEDIUM", "LOW")),
                        "confidenceScore" to Schema.double("0.0 to 1.0 calibrated confidence"),
                        "isConfirmed" to Schema.boolean("True if confirmed official report/data, false if rumor/opinion"),
                        "rationale" to Schema.string("Concise 1-sentence reason")
                    )
                )
            )
        )
    )

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = newsSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryNewsModel by lazy { buildModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackNewsModel by lazy { buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    suspend fun fetchAndAnalyzeNews(): Pair<List<NewsItem>, String?> = coroutineScope {
        val rawBatches = publicRssSources.map { (publisher, url) ->
            async(Dispatchers.IO) { fetchRssFeed(publisher, url) }
        }.awaitAll()

        val allRaw = rawBatches.flatten()
            .sortedByDescending { it.publishedAtMs }
            .take(24)

        if (allRaw.isEmpty()) {
            return@coroutineScope emptyList<NewsItem>() to "Public RSS feeds temporarily unreachable."
        }

        val deduplicated = markDuplicatesAndStale(allRaw)
        val nonDuplicates = deduplicated.filter { !it.second }.map { it.first }.take(12)

        val aiClassifications = try {
            classifyWithGemini(nonDuplicates)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini news classification unavailable, using deterministic classifier: ${e.message}")
            null
        }

        val items = deduplicated.mapIndexed { idx, (raw, isDup) ->
            val aiMatch = if (!isDup) {
                val nonDupIndex = nonDuplicates.indexOf(raw)
                if (nonDupIndex >= 0) aiClassifications?.get(nonDupIndex) else null
            } else null

            val isStale = (System.currentTimeMillis() - raw.publishedAtMs) > STALE_NEWS_MS
            aiMatch?.let {
                NewsItem(
                    id = "news_${raw.url.hashCode()}_$idx",
                    headline = raw.title,
                    publisher = raw.publisher,
                    publishedAtMs = raw.publishedAtMs,
                    url = raw.url,
                    affectedCoins = it.affectedCoins.ifEmpty { listOf("BTC", "ETH") },
                    sentiment = it.sentiment,
                    impactLevel = it.impactLevel,
                    confidenceScore = it.confidenceScore.coerceIn(0.1, 0.95),
                    isConfirmed = it.isConfirmed,
                    isDuplicate = isDup,
                    isStale = isStale,
                    rationale = it.rationale
                )
            } ?: deterministicClassify(raw, idx, isDup, isStale)
        }

        val providerNote = if (aiClassifications != null) {
            "Classified ${items.size} live headlines via Gemini + deduplication"
        } else {
            "Classified ${items.size} live headlines via deterministic macro/crypto analyzer"
        }
        items to providerNote
    }

    private suspend fun classifyWithGemini(headlines: List<RawNewsHeadline>): Map<Int, AiClassifiedHeadline>? {
        if (headlines.isEmpty()) return emptyMap()
        val prompt = buildString {
            appendLine("Classify these live cryptocurrency & macroeconomic news headlines.")
            appendLine("Distinguish confirmed official reports/data (Fed, CPI, SEC, ETF filings, confirmed hacks) from rumors/speculation/price predictions.")
            headlines.forEachIndexed { index, item ->
                appendLine("[$index] (${item.publisher}) ${item.title}")
            }
        }

        val jsonText = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        if (jsonText.isBlank()) return null

        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("items") ?: JSONArray()
        val map = mutableMapOf<Int, AiClassifiedHeadline>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val index = obj.optInt("index", -1)
            if (index !in headlines.indices) continue
            val coinsArr = obj.optJSONArray("affectedCoins")
            val coins = buildList {
                if (coinsArr != null) {
                    for (c in 0 until coinsArr.length()) {
                        add(coinsArr.getString(c))
                    }
                }
            }
            val sentiment = enumValues<NewsSentiment>().firstOrNull {
                it.name == obj.optString("sentiment")
            } ?: NewsSentiment.NEUTRAL
            val impact = enumValues<ImpactLevel>().firstOrNull {
                it.name == obj.optString("impactLevel")
            } ?: ImpactLevel.LOW
            map[index] = AiClassifiedHeadline(
                affectedCoins = coins,
                sentiment = sentiment,
                impactLevel = impact,
                confidenceScore = obj.optDouble("confidenceScore", 0.55),
                isConfirmed = obj.optBoolean("isConfirmed", false),
                rationale = obj.optString("rationale", "Classified headline")
            )
        }
        return map
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(18_000L) { block(primaryNewsModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
        }
        return withTimeout(25_000L) { block(fallbackNewsModel) }
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || Regex("\\b(?:400|401|403)\\b").containsMatchIn(msg)) return false
            return Regex("\\b(?:429|503|504)\\b").containsMatchIn(msg) ||
                listOf("unavailable", "overloaded", "quota", "rate limit").any { it in msg }
        }
        return false
    }

    private fun markDuplicatesAndStale(rawList: List<RawNewsHeadline>): List<Pair<RawNewsHeadline, Boolean>> {
        val seenTokenSets = mutableListOf<Set<String>>()
        return rawList.map { item ->
            val tokens = item.title.lowercase()
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.length >= 4 }
                .toSet()
            val isDup = seenTokenSets.any { existing ->
                if (tokens.isEmpty() || existing.isEmpty()) false
                else {
                    val intersection = tokens.intersect(existing).size.toDouble()
                    val union = tokens.union(existing).size.toDouble()
                    (intersection / union) >= 0.55
                }
            }
            if (!isDup && tokens.isNotEmpty()) seenTokenSets.add(tokens)
            item to isDup
        }
    }

    private fun deterministicClassify(
        raw: RawNewsHeadline,
        idx: Int,
        isDuplicate: Boolean,
        isStale: Boolean
    ): NewsItem {
        val text = raw.title.lowercase()
        val coins = buildList {
            if ("bitcoin" in text || "btc" in text) add("BTC")
            if ("ethereum" in text || "eth" in text) add("ETH")
            if ("solana" in text || "sol" in text) add("SOL")
            if ("binance" in text || "bnb" in text) add("BNB")
            if ("fed" in text || "cpi" in text || "inflation" in text || "rate" in text || "sec" in text || "dollar" in text) {
                add("MACRO")
            }
            if (isEmpty()) add("CRYPTO")
        }

        val bullishHits = listOf("approval", "inflow", "rally", "cuts", "easing", "adoption", "surge", "breakout", "institutional").count { it in text }
        val bearishHits = listOf("hack", "exploit", "lawsuit", "ban", "outflow", "inflation rises", "hike", "crash", "liquidation", "breach").count { it in text }
        val sentiment = when {
            bullishHits > bearishHits -> NewsSentiment.BULLISH
            bearishHits > bullishHits -> NewsSentiment.BEARISH
            else -> NewsSentiment.NEUTRAL
        }

        val isHighImpact = listOf("fed", "fomc", "cpi", "payroll", "interest rate", "sec", "etf", "hack", "exploit", "binance", "blackrock").any { it in text }
        val impact = if (isHighImpact) ImpactLevel.HIGH else if (bullishHits + bearishHits > 0) ImpactLevel.MEDIUM else ImpactLevel.LOW
        val isSpeculative = listOf("rumor", "could", "might", "analyst says", "prediction", "may ").any { it in text }
        val isConfirmed = !isSpeculative && (raw.publisher in listOf("Federal Reserve", "SEC Press") || !isSpeculative)

        return NewsItem(
            id = "news_${raw.url.hashCode()}_$idx",
            headline = raw.title,
            publisher = raw.publisher,
            publishedAtMs = raw.publishedAtMs,
            url = raw.url,
            affectedCoins = coins,
            sentiment = sentiment,
            impactLevel = impact,
            confidenceScore = if (isConfirmed) 0.72 else 0.45,
            isConfirmed = isConfirmed,
            isDuplicate = isDuplicate,
            isStale = isStale,
            rationale = if (isConfirmed) "Confirmed headline keyword & source classification" else "Speculative/opinion phrasing flagged"
        )
    }

    private fun fetchRssFeed(publisher: String, feedUrl: String): List<RawNewsHeadline> {
        return try {
            val req = Request.Builder()
                .url(feedUrl)
                .header("User-Agent", "MixMasti-Android/1.0 (Public RSS Reader)")
                .build()
            val xml = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                resp.body?.string() ?: return emptyList()
            }
            parseRssXml(publisher, xml)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "RSS fetch failed for $publisher: ${e.message}")
            emptyList()
        }
    }

    private fun parseRssXml(publisher: String, xml: String): List<RawNewsHeadline> {
        val items = mutableListOf<RawNewsHeadline>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var insideItem = false
            var title = ""
            var link = ""
            var pubDate = ""

            while (eventType != XmlPullParser.END_DOCUMENT && items.size < 10) {
                val tag = parser.name?.lowercase()
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        if (tag == "item" || tag == "entry") {
                            insideItem = true
                            title = ""
                            link = ""
                            pubDate = ""
                        } else if (insideItem) {
                            when (tag) {
                                "title" -> title = parser.nextText().trim()
                                "link" -> {
                                    val href = parser.getAttributeValue(null, "href")
                                    link = href ?: parser.nextText().trim()
                                }
                                "pubdate", "updated", "published", "dc:date" -> {
                                    pubDate = parser.nextText().trim()
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if ((tag == "item" || tag == "entry") && insideItem) {
                            insideItem = false
                            if (title.isNotBlank()) {
                                items.add(
                                    RawNewsHeadline(
                                        title = title.replace(Regex("<[^>]+>"), "").trim(),
                                        publisher = publisher,
                                        url = link,
                                        publishedAtMs = parseDateMs(pubDate)
                                    )
                                )
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.w(TAG, "XML parse error for $publisher: ${e.message}")
        }
        return items
    }

    private fun parseDateMs(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX"
        )
        for (fmt in formats) {
            try {
                val parsed = SimpleDateFormat(fmt, Locale.US).parse(raw)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }

    private data class AiClassifiedHeadline(
        val affectedCoins: List<String>,
        val sentiment: NewsSentiment,
        val impactLevel: ImpactLevel,
        val confidenceScore: Double,
        val isConfirmed: Boolean,
        val rationale: String
    )

    companion object {
        private const val TAG = "NewsIntelligenceEngine"
        private const val STALE_NEWS_MS = 24 * 60 * 60 * 1000L
    }
}

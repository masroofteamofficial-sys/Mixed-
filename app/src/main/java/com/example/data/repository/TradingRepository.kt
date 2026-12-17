package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AiReportDoc
import com.example.data.model.AuditLogDoc
import com.example.data.model.BotConfigDoc
import com.example.data.model.RiskProfileDoc
import com.example.data.model.TradeRecordDoc
import com.example.data.model.TradeStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Firestore repository strictly bound to R.string.firestore_database_id.
 * All data is isolated under /users/{uid}/... and checked by firestore.rules.
 */
class TradingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Owner must be signed in with Google before accessing trading data.")
    }

    fun observeTrades(): Flow<List<TradeRecordDoc>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/trades"
        emitAll(
            db.collection("users").document(uid).collection("trades")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(TradeRecordDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeRiskProfile(): Flow<RiskProfileDoc?> = flow {
        val uid = requireUserId()
        val path = "users/$uid/risk_profiles/default"
        emitAll(
            db.collection("users").document(uid).collection("risk_profiles").document("default")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(RiskProfileDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeBotConfig(): Flow<BotConfigDoc?> = flow {
        val uid = requireUserId()
        val path = "users/$uid/bot_configs/default"
        emitAll(
            db.collection("users").document(uid).collection("bot_configs").document("default")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(BotConfigDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeAuditLogs(): Flow<List<AuditLogDoc>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/audit_logs"
        emitAll(
            db.collection("users").document(uid).collection("audit_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snap ->
                    snap.toObjects(AuditLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAiReports(): Flow<List<AiReportDoc>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/ai_reports"
        emitAll(
            db.collection("users").document(uid).collection("ai_reports")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { snap ->
                    snap.toObjects(AiReportDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureDefaultProfiles(): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            val riskRef = db.collection("users").document(uid).collection("risk_profiles").document("default")
            path = riskRef.path
            if (!riskRef.get().await().exists()) {
                val riskPayload = mapOf(
                    "userId" to uid,
                    "futuresLeverage" to 1,
                    "riskPerTradePct" to 0.25,
                    "maxSimultaneousPositions" to 2,
                    "maxDailyLossPct" to 2.0,
                    "maxConsecutiveLosses" to 3,
                    "maxSpreadBps" to 12.0,
                    "minLiquidityUsdt" to 5_000_000.0,
                    "mandatoryStopLoss" to true,
                    "emergencyStopActive" to false,
                    "liveTradingEnabled" to false,
                    "estimatedMakerFeeBps" to 10.0,
                    "estimatedTakerFeeBps" to 10.0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                riskRef.set(riskPayload).await()
            }

            val botRef = db.collection("users").document(uid).collection("bot_configs").document("default")
            path = botRef.path
            if (!botRef.get().await().exists()) {
                val botPayload = mapOf(
                    "userId" to uid,
                    "operatingMode" to "SPOT_DEMO",
                    "botRunning" to false,
                    "autoScalpingEnabled" to false,
                    "allowMarketOrders" to false,
                    "maxSlippageBps" to 8.0,
                    "scanIntervalSeconds" to 20,
                    "minConfidenceScore" to 0.65,
                    "minRiskReward" to 1.6,
                    "notifyHighConfidence" to true,
                    "notifyExecutions" to true,
                    "notifyRiskEvents" to true,
                    "notifyNews" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                botRef.set(botPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveRiskProfile(profile: RiskProfileDoc): Result<Unit> {
        var path = "users/unknown/risk_profiles/default"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("risk_profiles").document("default")
            path = ref.path
            val updateMap = mapOf(
                "futuresLeverage" to profile.futuresLeverage.coerceIn(1, 5),
                "riskPerTradePct" to profile.riskPerTradePct.coerceIn(0.05, 5.0),
                "maxSimultaneousPositions" to profile.maxSimultaneousPositions.coerceIn(1, 10),
                "maxDailyLossPct" to profile.maxDailyLossPct.coerceIn(0.5, 10.0),
                "maxConsecutiveLosses" to profile.maxConsecutiveLosses.coerceIn(1, 10),
                "maxSpreadBps" to profile.maxSpreadBps.coerceIn(1.0, 100.0),
                "minLiquidityUsdt" to profile.minLiquidityUsdt.coerceAtLeast(100_000.0),
                "mandatoryStopLoss" to profile.mandatoryStopLoss,
                "emergencyStopActive" to profile.emergencyStopActive,
                "liveTradingEnabled" to profile.liveTradingEnabled,
                "estimatedMakerFeeBps" to profile.estimatedMakerFeeBps.coerceIn(0.0, 50.0),
                "estimatedTakerFeeBps" to profile.estimatedTakerFeeBps.coerceIn(0.0, 50.0),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (ref.get().await().exists()) {
                ref.update(updateMap).await()
            } else {
                ref.set(
                    updateMap + mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveBotConfig(config: BotConfigDoc): Result<Unit> {
        var path = "users/unknown/bot_configs/default"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("bot_configs").document("default")
            path = ref.path
            val updateMap = mapOf(
                "operatingMode" to config.operatingMode,
                "botRunning" to config.botRunning,
                "autoScalpingEnabled" to config.autoScalpingEnabled,
                "allowMarketOrders" to config.allowMarketOrders,
                "maxSlippageBps" to config.maxSlippageBps.coerceIn(0.5, 100.0),
                "scanIntervalSeconds" to config.scanIntervalSeconds.coerceIn(5, 300),
                "minConfidenceScore" to config.minConfidenceScore.coerceIn(0.3, 0.99),
                "minRiskReward" to config.minRiskReward.coerceIn(1.0, 10.0),
                "notifyHighConfidence" to config.notifyHighConfidence,
                "notifyExecutions" to config.notifyExecutions,
                "notifyRiskEvents" to config.notifyRiskEvents,
                "notifyNews" to config.notifyNews,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (ref.get().await().exists()) {
                ref.update(updateMap).await()
            } else {
                ref.set(
                    updateMap + mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordTrade(trade: TradeRecordDoc): Result<String> {
        var path = "users/unknown/trades"
        return try {
            val uid = requireUserId()
            val docId = trade.id.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]+$")) }
                ?: db.collection("users").document(uid).collection("trades").document().id
            val ref = db.collection("users").document(uid).collection("trades").document(docId)
            path = ref.path
            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "ledgerMode" to trade.ledgerMode,
                "symbol" to trade.symbol,
                "side" to trade.side,
                "orderType" to trade.orderType,
                "status" to trade.status,
                "quantity" to trade.quantity,
                "entryPrice" to trade.entryPrice,
                "exitPrice" to trade.exitPrice,
                "stopLoss" to trade.stopLoss,
                "takeProfit" to trade.takeProfit,
                "leverage" to trade.leverage.coerceIn(1, 20),
                "grossPnl" to trade.grossPnl,
                "entryFee" to trade.entryFee.coerceAtLeast(0.0),
                "exitFee" to trade.exitFee.coerceAtLeast(0.0),
                "fundingFee" to trade.fundingFee,
                "slippageCost" to trade.slippageCost.coerceAtLeast(0.0),
                "netPnl" to trade.netPnl,
                "feeSource" to trade.feeSource,
                "holdingMinutes" to trade.holdingMinutes.coerceAtLeast(0),
                "reason" to trade.reason.take(600),
                "clientOrderId" to trade.clientOrderId.ifBlank { "cid_$docId" },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
                "closedAt" to if (trade.safeStatus() == TradeStatus.CLOSED) FieldValue.serverTimestamp() else null
            )
            @Suppress("UNCHECKED_CAST")
            val clean = payload.filterValues { it != null } as Map<String, Any>
            ref.set(clean).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun closeOpenTrade(
        tradeId: String,
        exitPrice: Double,
        grossPnl: Double,
        exitFee: Double,
        fundingFee: Double,
        slippageCost: Double,
        netPnl: Double,
        holdingMinutes: Int,
        reason: String
    ): Result<Unit> {
        var path = "users/unknown/trades/$tradeId"
        return try {
            val uid = requireUserId()
            require(tradeId.isNotBlank()) { "Trade ID required" }
            val ref = db.collection("users").document(uid).collection("trades").document(tradeId)
            path = ref.path
            ref.update(
                mapOf(
                    "status" to TradeStatus.CLOSED.name,
                    "exitPrice" to exitPrice.coerceAtLeast(0.0),
                    "grossPnl" to grossPnl,
                    "exitFee" to exitFee.coerceAtLeast(0.0),
                    "fundingFee" to fundingFee,
                    "slippageCost" to slippageCost.coerceAtLeast(0.0),
                    "netPnl" to netPnl,
                    "holdingMinutes" to holdingMinutes.coerceAtLeast(0),
                    "reason" to reason.take(600),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "closedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun appendAuditLog(category: String, severity: String, message: String): Result<Unit> {
        var path = "users/unknown/audit_logs"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("audit_logs").document()
            path = ref.path
            ref.set(
                mapOf(
                    "userId" to uid,
                    "category" to category,
                    "severity" to severity,
                    "message" to message.take(500).ifBlank { "System event" },
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveAiReport(report: AiReportDoc): Result<Unit> {
        var path = "users/unknown/ai_reports"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("ai_reports").document()
            path = ref.path
            ref.set(
                mapOf(
                    "userId" to uid,
                    "symbol" to report.symbol,
                    "direction" to report.direction,
                    "currentPrice" to report.currentPrice,
                    "entryPrice" to report.entryPrice,
                    "stopLoss" to report.stopLoss,
                    "takeProfit" to report.takeProfit,
                    "riskReward" to report.riskReward,
                    "estimatedNetProfitPct" to report.estimatedNetProfitPct,
                    "confidenceScore" to report.confidenceScore.coerceIn(0.0, 1.0),
                    "providerUsed" to report.providerUsed,
                    "summary" to report.summary.take(1200).ifBlank { "Analysis report" },
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}

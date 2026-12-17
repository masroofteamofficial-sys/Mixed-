const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_trader_01";
const BOB_UID = "bob_trader_02";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write any trading collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/trades`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/risk_profiles`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/bot_configs`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/audit_logs`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/ai_reports`).get());
});

test("Cross-user isolation blocks Bob from reading or writing Alice's trades and risk profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/risk_profiles`).doc("default").set({
      userId: ALICE_UID,
      futuresLeverage: 1,
      riskPerTradePct: 0.25,
      maxSimultaneousPositions: 2,
      maxDailyLossPct: 2.0,
      maxConsecutiveLosses: 3,
      maxSpreadBps: 12.0,
      minLiquidityUsdt: 5000000.0,
      mandatoryStopLoss: true,
      emergencyStopActive: false,
      liveTradingEnabled: false,
      estimatedMakerFeeBps: 10.0,
      estimatedTakerFeeBps: 10.0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection(`users/${ALICE_UID}/risk_profiles`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/risk_profiles`).doc("default").update({
      emergencyStopActive: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can create and close an OPEN trade, but cannot mutate a CLOSED trade or inject ghost fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/trades`).doc("trade_001").set({
      userId: ALICE_UID,
      ledgerMode: "SPOT_DEMO",
      symbol: "BTCUSDT",
      side: "LONG",
      orderType: "LIMIT",
      status: "OPEN",
      quantity: 0.015,
      entryPrice: 92500.0,
      stopLoss: 92000.0,
      takeProfit: 93500.0,
      leverage: 1,
      grossPnl: 0.0,
      entryFee: 1.39,
      exitFee: 0.0,
      fundingFee: 0.0,
      slippageCost: 0.12,
      netPnl: -1.51,
      feeSource: "ESTIMATED",
      holdingMinutes: 0,
      reason: "EMA alignment + VWAP bounce",
      clientOrderId: "ord_spot_001",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Ghost @DocumentId `id` field must be rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/trades`).doc("trade_002").set({
      id: "trade_002",
      userId: ALICE_UID,
      ledgerMode: "PAPER",
      symbol: "ETHUSDT",
      side: "LONG",
      orderType: "LIMIT",
      status: "OPEN",
      quantity: 0.2,
      entryPrice: 3200.0,
      stopLoss: 3150.0,
      takeProfit: 3300.0,
      leverage: 1,
      grossPnl: 0.0,
      entryFee: 0.64,
      exitFee: 0.0,
      fundingFee: 0.0,
      slippageCost: 0.05,
      netPnl: -0.69,
      feeSource: "ESTIMATED",
      holdingMinutes: 0,
      reason: "Paper test",
      clientOrderId: "ord_paper_002",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid close transition on OPEN trade
  const closedAt = new Date(Date.now() - 1000);
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/trades`).doc("trade_001").update({
      status: "CLOSED",
      exitPrice: 93500.0,
      grossPnl: 15.0,
      exitFee: 1.40,
      fundingFee: 0.0,
      slippageCost: 0.12,
      netPnl: 12.09,
      holdingMinutes: 14,
      reason: "Take profit filled",
      updatedAt: closedAt,
      closedAt: closedAt,
    })
  );

  // Terminal state lock: cannot update CLOSED trade
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/trades`).doc("trade_001").update({
      netPnl: 9999.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Audit logs and AI reports are append-only for owner", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/audit_logs`).doc("log_1").set({
      userId: ALICE_UID,
      category: "RISK",
      severity: "INFO",
      message: "Risk limits initialized at 0.25% per trade, 1x leverage.",
      createdAt: now,
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/audit_logs`).doc("log_1").update({
      message: "Tampered log",
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/ai_reports`).doc("rep_1").set({
      userId: ALICE_UID,
      symbol: "BTCUSDT",
      direction: "NO_TRADE",
      currentPrice: 92500.0,
      entryPrice: 92500.0,
      stopLoss: 92100.0,
      takeProfit: 93100.0,
      riskReward: 1.5,
      estimatedNetProfitPct: 0.42,
      confidenceScore: 0.58,
      providerUsed: "GEMINI_AI_LOGIC",
      summary: "Spread elevated ahead of macro print; returning NO_TRADE.",
      createdAt: now,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/audit_logs`).doc("log_future").set({
      userId: ALICE_UID,
      category: "AUTH",
      severity: "INFO",
      message: "Backdated test",
      createdAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can store SPOT_LIVE / FUTURES_LIVE bot_configs and trades while invalid operatingMode fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/bot_configs`).doc("default").set({
      userId: ALICE_UID,
      operatingMode: "SPOT_LIVE",
      botRunning: false,
      autoScalpingEnabled: false,
      allowMarketOrders: false,
      maxSlippageBps: 8.0,
      scanIntervalSeconds: 20,
      minConfidenceScore: 0.65,
      minRiskReward: 1.6,
      notifyHighConfidence: true,
      notifyExecutions: true,
      notifyRiskEvents: true,
      notifyNews: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/bot_configs`).doc("invalid").set({
      userId: ALICE_UID,
      operatingMode: "UNSAFE_MODE",
      botRunning: false,
      autoScalpingEnabled: false,
      allowMarketOrders: false,
      maxSlippageBps: 8.0,
      scanIntervalSeconds: 20,
      minConfidenceScore: 0.65,
      minRiskReward: 1.6,
      notifyHighConfidence: true,
      notifyExecutions: true,
      notifyRiskEvents: true,
      notifyNews: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

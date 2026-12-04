import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import {
  resolvePricingMode, resolveModeMultiplier, sanitizeModeMultiplierConfig, splitBillableUsage,
  applyModeMultiplier, pricingRuleScore, allowanceRemaining, isFreeTierPlanId, DEFAULT_ADVANCED_MODE_MULTIPLIER,
  MONTHLY_FREE_ALLOWANCES, COMPANION_TURN_CAPS
} from "../src/consumer-pricing-native.js";
import { meterConsumerRequest, holdMonthlyAllowance, settleMonthlyAllowance, monthlyQuotaPath } from "../src/consumer-metering-native.js";
import { calculateTokenCost } from "../src/token-billing-native.js";

const pricing = { configured: true, ruleId: "luna", ruleVersion: 4, sharedCreditMetering: {
  creditsPerInputToken: 0.000005833333333333333, creditsPerCachedInputToken: 0.0000005833333333333333,
  creditsPerOutputToken: 0.000029166666666666667, creditsPerReasoningToken: 0.000029166666666666667 } };

function fakeStore(initial = {}) {
  const docs = new Map(Object.entries(initial));
  let version = 0;
  const get = async path => { const d = docs.get(path); return d ? { ...structuredClone(d.data), __updateTime: d.updateTime } : null; };
  const commit = async writes => {
    for (const w of writes) {
      const cur = docs.get(w.path);
      if (w.exists === false && cur) throw new Error("exists");
      if (w.updateTime && (!cur || cur.updateTime !== w.updateTime)) throw new Error("precondition");
    }
    for (const w of writes) {
      const cur = docs.get(w.path);
      docs.set(w.path, { data: { ...(cur?.data || {}), ...structuredClone(w.data) }, updateTime: "v" + (++version) });
    }
  };
  const set = async (path, data) => { const cur = docs.get(path); docs.set(path, { data: { ...(cur?.data || {}), ...structuredClone(data) }, updateTime: "v" + (++version) }); };
  return { docs, get, commit, set };
}

function deps(store, { balance = 10, admin = false, covered = false, multiplierConfig = null } = {}) {
  const ledger = { balance, reservations: new Map(), charges: [] };
  if (multiplierConfig) store.docs.set("pricingModeMultipliers/config", { data: multiplierConfig, updateTime: "m" });
  return {
    ledger,
    firestoreGet: store.get, firestoreCommit: store.commit, firestoreSet: store.set,
    isAdminBypass: async () => admin, isHistoricallyCovered: async () => covered,
    resolveTokenPricing: async () => pricing, calculateTokenCost,
    normalizeProviderUsage: (_p, u) => ({ inputTokens: u.input_tokens ?? u.inputTokens ?? 0, outputTokens: u.output_tokens ?? u.outputTokens ?? 0, cachedInputTokens: 0, reasoningTokens: 0 }),
    recordTokenUsage: async entry => { ledger.lastUsage = entry; },
    chargeCredits: async (uid, amount, cap, user, opts) => {
      if (opts?.requireFull && ledger.balance < amount) throw Object.assign(new Error("out_of_credits"), { httpStatus: 402 });
      if (ledger.balance <= 0) throw Object.assign(new Error("out_of_credits"), { httpStatus: 402 });
      const take = Math.min(amount, ledger.balance); ledger.balance -= take;
      const id = "r" + (ledger.reservations.size + 1); ledger.reservations.set(id, take);
      return { reservationId: id, amount: take };
    },
    commitCredits: async () => {},
    settleCreditReservation: async (uid, id, finalAmount) => {
      const held = ledger.reservations.get(id); const extra = finalAmount - held;
      if (extra > ledger.balance + 1e-9) throw Object.assign(new Error("out_of_credits"), { httpStatus: 402 });
      ledger.balance -= extra; ledger.reservations.set(id, finalAmount); ledger.charges.push(finalAmount);
      return { amount: finalAmount };
    },
    reverseCredits: async (uid, id) => { ledger.balance += ledger.reservations.get(id) || 0; ledger.reservations.delete(id); }
  };
}
const user = { uid: "u1" };
const ok = (input, output) => async () => ({ text: "ok", providerId: "openai", modelId: "gpt-6-luna", usage: { input_tokens: input, output_tokens: output } });

test("standard mode multiplier is exactly 1 and advanced defaults to 3x", () => {
  assert.equal(resolveModeMultiplier({ defaults: { advanced: 9 } }, "chat", "standard").multiplier, 1);
  assert.equal(DEFAULT_ADVANCED_MODE_MULTIPLIER, 3);
  for (const [feature, mode] of [["chat", "advanced"], ["truth_guard", "deep"], ["learning_studio", "exam"], ["frontier_lab", "simulation"], ["chat", "research"]]) {
    assert.equal(resolveModeMultiplier({}, feature, mode).multiplier, 3);
  }
});

test("admin multiplier changes apply per feature and mode without a release", () => {
  const cfg = sanitizeModeMultiplierConfig({ defaults: { deep: 2.5 }, features: { truth_guard: { deep: 4 } } }, { version: 2 });
  assert.equal(cfg.version, 3);
  assert.equal(resolveModeMultiplier(cfg, "truth_guard", "deep").multiplier, 4);
  assert.equal(resolveModeMultiplier(cfg, "life_matters", "deep").multiplier, 2.5);
  assert.throws(() => sanitizeModeMultiplierConfig({ defaults: { deep: 0.5 } }), /invalid_mode_multiplier/);
});

test("clients cannot submit prices, multipliers or unknown modes", () => {
  assert.equal(resolvePricingMode("companion", { mode: "advanced", multiplier: 0.1 }), "standard");
  assert.equal(resolvePricingMode("truth_guard", { deepResearch: true }), "deep");
  assert.equal(resolvePricingMode("truth_guard", { mode: "simulation" }), "standard");
  assert.equal(resolvePricingMode("learning_studio", { feature: "exam" }), "exam");
  assert.equal(resolvePricingMode("frontier_lab", { mode: "research" }), "research");
  assert.equal(resolvePricingMode("chat", { deepResearch: true }), "research");
});

test("pricing rule precedence: exact model+feature+mode wins, mode-restricted rules never leak", () => {
  const ctx = { modelId: "gpt-6-luna", feature: "truth_guard", mode: "deep" };
  const scores = [
    { model: "gpt-6-luna", features: ["truth_guard"], modes: ["deep"] },
    { model: "gpt-6-luna", features: ["truthguard"] },
    { model: "*", features: ["truth_guard"], modes: ["deep"] },
    { model: "*", features: ["truth_guard"] },
    { model: "gpt-6-luna", features: [] },
    { model: "*" }
  ].map(rule => pricingRuleScore(rule, ctx));
  assert.deepEqual(scores, [...scores].sort((a, b) => a - b));
  assert.equal(pricingRuleScore({ model: "gpt-6-luna", features: ["truth_guard"], modes: ["standard"] }, ctx), null);
  assert.equal(pricingRuleScore({ model: "gpt-5.6-luna" }, ctx), null);
});

test("free allowance split never double-charges cached or reasoning tokens", () => {
  const split = splitBillableUsage({ inputTokens: 1000, outputTokens: 2000, cachedInputTokens: 500, reasoningTokens: 1000 }, 400, 1500);
  assert.equal(split.billableInputTokens, 600);
  assert.equal(split.billableOutputTokens, 500);
  assert.ok(split.billableUsage.cachedInputTokens <= 600);
  assert.ok(split.billableUsage.reasoningTokens <= 500);
  assert.equal(applyModeMultiplier(0.0123456, 3), 0.0370368);
});

test("allowances and caps match the approved quotas", () => {
  assert.deepEqual([MONTHLY_FREE_ALLOWANCES.life_matters.input, MONTHLY_FREE_ALLOWANCES.life_matters.output], [500, 600]);
  assert.deepEqual([MONTHLY_FREE_ALLOWANCES.learning_studio.input, MONTHLY_FREE_ALLOWANCES.learning_studio.output], [1000, 1500]);
  assert.deepEqual(COMPANION_TURN_CAPS, { input: 2000, output: 1000 });
  assert.equal(isFreeTierPlanId("companionfree"), true);
  assert.equal(isFreeTierPlanId("tgpro"), false);
});

test("free-allowance request costs nothing and settles atomically", async () => {
  const store = fakeStore(); const d = deps(store, { balance: 0 });
  const result = await meterConsumerRequest(d, { user, feature: "life_matters", requestId: "a1", estimatedInputTokens: 100, estimatedOutputTokens: 200, run: ok(100, 200) });
  assert.equal(result.creditsCharged, 0);
  assert.equal(result.freeAllowanceUsed, true);
  const quota = (await store.get(monthlyQuotaPath("u1"))).lifematters;
  assert.equal(quota.freeInputTokensUsed, 100);
  assert.deepEqual(quota.holds, {});
});

test("allowance crossing charges only the overage at the mode multiplier", async () => {
  const store = fakeStore(); const d = deps(store, { balance: 5 });
  const result = await meterConsumerRequest(d, { user, feature: "life_matters", body: { deep: true }, requestId: "a2", estimatedInputTokens: 700, estimatedOutputTokens: 800, run: ok(700, 800) });
  const base = calculateTokenCost({ usage: { inputTokens: 200, outputTokens: 200 }, pricing }).customerCredits;
  assert.equal(result.pricingMode, "deep");
  assert.equal(result.creditsCharged, applyModeMultiplier(base, 3));
  assert.equal(d.ledger.lastUsage.extra.freeInputTokens, 500);
});

test("zero balance after allowance returns 402 before generation and releases the hold", async () => {
  const store = fakeStore({ [monthlyQuotaPath("u1")]: { data: { lifematters: { freeInputTokensUsed: 500, freeOutputTokensUsed: 600 } }, updateTime: "x" } });
  const d = deps(store, { balance: 0 });
  let ran = false;
  await assert.rejects(meterConsumerRequest(d, { user, feature: "life_matters", requestId: "a3", estimatedInputTokens: 100, estimatedOutputTokens: 100, run: async () => { ran = true; } }), e => e.httpStatus === 402);
  assert.equal(ran, false);
});

test("provider failure refunds credits and releases the allowance hold", async () => {
  const store = fakeStore(); const d = deps(store, { balance: 1 });
  await assert.rejects(meterConsumerRequest(d, { user, feature: "learning_studio", requestId: "a4", estimatedInputTokens: 5000, estimatedOutputTokens: 5000, run: async () => { throw new Error("provider_down"); } }));
  assert.equal(d.ledger.balance, 1);
  assert.deepEqual((await store.get(monthlyQuotaPath("u1"))).learning.holds, {});
});

test("concurrent requests cannot both consume the same free allowance", async () => {
  const store = fakeStore(); const d = deps(store);
  const [a, b] = await Promise.all([
    holdMonthlyAllowance(d, { uid: "u1", feature: "life_matters", requestId: "c1", estimatedInputTokens: 400, estimatedOutputTokens: 500 }),
    holdMonthlyAllowance(d, { uid: "u1", feature: "life_matters", requestId: "c2", estimatedInputTokens: 400, estimatedOutputTokens: 500 })
  ]);
  assert.ok(a.input + b.input <= 500);
  assert.ok(a.output + b.output <= 600);
});

test("retried settlement is idempotent", async () => {
  const store = fakeStore(); const d = deps(store);
  const first = await settleMonthlyAllowance(d, { uid: "u1", feature: "learning_studio", requestId: "s1", usage: { inputTokens: 300, outputTokens: 300 } });
  const second = await settleMonthlyAllowance(d, { uid: "u1", feature: "learning_studio", requestId: "s1", usage: { inputTokens: 300, outputTokens: 300 } });
  assert.equal(second.duplicate, true);
  assert.equal(first.freeInputTokens, second.freeInputTokens);
  assert.equal((await store.get(monthlyQuotaPath("u1"))).learning.freeInputTokensUsed, 300);
});

test("a replayed request id returns the stored result without charging again", async () => {
  const store = fakeStore(); const d = deps(store, { balance: 5 });
  const first = await meterConsumerRequest(d, { user, feature: "companion", requestId: "dup", estimatedInputTokens: 100, estimatedOutputTokens: 100, run: ok(100, 100) });
  const balanceAfter = d.ledger.balance;
  const replay = await meterConsumerRequest(d, { user, feature: "companion", requestId: "dup", estimatedInputTokens: 100, estimatedOutputTokens: 100, run: ok(100, 100) });
  assert.equal(replay.duplicate, true);
  assert.equal(d.ledger.balance, balanceAfter);
  assert.equal(replay.creditsCharged, first.creditsCharged);
});

test("historical paid plans stay covered and admin bypass is free", async () => {
  for (const flags of [{ covered: true }, { admin: true }]) {
    const store = fakeStore(); const d = deps(store, { balance: 0, ...flags });
    const result = await meterConsumerRequest(d, { user, feature: "truth_guard", body: { deepResearch: true }, requestId: "h" + JSON.stringify(flags), run: ok(5000, 5000) });
    assert.equal(result.creditsCharged, 0);
  }
});

test("admin-edited multiplier is applied server-side", async () => {
  const store = fakeStore(); const d = deps(store, { balance: 5, multiplierConfig: { features: { truth_guard: { deep: 5 } } } });
  const result = await meterConsumerRequest(d, { user, feature: "truth_guard", body: { deepResearch: true }, requestId: "m1", estimatedInputTokens: 1000, estimatedOutputTokens: 1000, run: ok(1000, 1000) });
  const base = calculateTokenCost({ usage: { inputTokens: 1000, outputTokens: 1000 }, pricing }).customerCredits;
  assert.equal(result.multiplier, 5);
  assert.equal(result.creditsCharged, applyModeMultiplier(base, 5));
});

test("expired holds do not block the allowance", () => {
  const old = new Date(Date.now() - 3600_000).toISOString();
  const remaining = allowanceRemaining({ holds: { x: { inputTokens: 500, outputTokens: 600, at: old } } }, { input: 500, output: 600 });
  assert.deepEqual(remaining, { input: 500, output: 600 });
});

test("Worker consumer features are no longer blanket plan-covered", async () => {
  const source = await readFile(new URL("../src/index.js", import.meta.url), "utf8");
  assert.match(source, /const planWorkspaceCapabilities = new Set\(\["business_ai"\]\);/);
  assert.match(source, /if \(CONSUMER_AI_CAPABILITIES\.has\(capabilityName\)\) return json\(await consumerAi\(/);
  assert.equal(source.includes('new Error("frontier_plan_required")'), false);
  assert.equal(source.includes("lifeMathisUsageCounters\", user.uid, workspacePlan.monthKey"), false);
});

test("Learning exam pricing is derived from the session mode, never a client pricingMode", async () => {
  const legacy = await readFile(new URL("../src/legacy-native.js", import.meta.url), "utf8");
  assert.match(legacy, /feature:"learning_studio",body:\{feature,mode:\["exam","timed exam","past paper"\]\.includes\(mode\)\?"exam":"standard"\}/);
  assert.doesNotMatch(legacy, /b\.pricingMode/);
});

test("TruthGuard history has no plan-based limit", async () => {
  const src = await readFile(new URL("../src/index.js", import.meta.url), "utf8");
  assert.doesNotMatch(src, /truthguardfree"\?5:100/);
  assert.match(src, /return json\(await truthguardHistory\(u\.uid,100\)\)/);
});

/**
 * Shared consumer AI metering for the Android/Worker backend.
 *
 * Every consumer feature (Companion, TruthGuard, Learning Studio, Frontier
 * Lab, Life Mathis, data analysis, deep research) runs through
 * meterConsumerRequest(), which:
 *   1. honours historical paid entitlement coverage and admin bypass;
 *   2. resolves the server-selected pricing mode and admin multiplier;
 *   3. atomically holds any shared monthly free allowance;
 *   4. reserves credits for the estimated overage before generation and
 *      returns HTTP 402 if that cannot be reserved;
 *   5. settles the free allowance and credits idempotently to measured usage;
 *   6. releases allowance and credits on provider failure.
 *
 * Firestore and credit-ledger operations are injected so the same logic is
 * unit-tested without network access.
 */
import {
  PRICING_MODE_CONFIG_PATH, MONTHLY_FREE_ALLOWANCES, canonicalConsumerFeature,
  resolvePricingMode, resolveModeMultiplier, splitBillableUsage, applyModeMultiplier,
  allowanceMonthKey, allowanceRemaining, pruneHolds
} from "./consumer-pricing-native.js";

const HOLD_TTL_MS = 10 * 60 * 1000;

export function monthlyQuotaPath(uid, date = new Date()) {
  return "userMonthlyQuotas/" + uid + "_" + allowanceMonthKey(date);
}

function emptyFeatureDoc() {
  return { usedInputTokens: 0, usedOutputTokens: 0, freeInputTokensUsed: 0, freeOutputTokensUsed: 0, billableInputTokens: 0, billableOutputTokens: 0, requestCount: 0, holds: {} };
}

/** Atomically hold free tokens for one request (optimistic concurrency). */
export async function holdMonthlyAllowance(deps, { uid, feature, requestId, estimatedInputTokens, estimatedOutputTokens, now = new Date() }) {
  const limits = MONTHLY_FREE_ALLOWANCES[canonicalConsumerFeature(feature)];
  if (!limits) return { held: false, input: 0, output: 0, remainingBefore: null };
  const path = monthlyQuotaPath(uid, now);
  for (let attempt = 0; attempt < 6; attempt++) {
    const doc = await deps.firestoreGet(path).catch(() => null);
    const featureDoc = { ...emptyFeatureDoc(), ...(doc?.[limits.quotaKey] || {}) };
    featureDoc.holds = pruneHolds(featureDoc.holds, now.getTime(), HOLD_TTL_MS);
    if (featureDoc.holds[requestId]) {
      const existing = featureDoc.holds[requestId];
      return { held: true, input: existing.inputTokens, output: existing.outputTokens, path, quotaKey: limits.quotaKey, remainingBefore: allowanceRemaining(featureDoc, limits, now.getTime(), HOLD_TTL_MS) };
    }
    const remaining = allowanceRemaining(featureDoc, limits, now.getTime(), HOLD_TTL_MS);
    const input = Math.min(remaining.input, Math.max(0, Math.ceil(estimatedInputTokens)));
    const output = Math.min(remaining.output, Math.max(0, Math.ceil(estimatedOutputTokens)));
    if (input === 0 && output === 0) return { held: false, input: 0, output: 0, path, quotaKey: limits.quotaKey, remainingBefore: remaining };
    featureDoc.holds[requestId] = { inputTokens: input, outputTokens: output, at: now.toISOString() };
    const data = { uid, month: allowanceMonthKey(now), updatedAt: now.toISOString(), [limits.quotaKey]: featureDoc };
    try {
      await deps.firestoreCommit([doc ? { path, data, updateTime: doc.__updateTime } : { path, data, exists: false }]);
      return { held: true, input, output, path, quotaKey: limits.quotaKey, remainingBefore: remaining };
    } catch (error) {
      if (attempt === 5) throw Object.assign(new Error("allowance_hold_conflict"), { httpStatus: 409, safeError: "try_again" });
    }
  }
  return { held: false, input: 0, output: 0, path, quotaKey: limits.quotaKey, remainingBefore: null };
}

/**
 * Settle a request against the free allowance using measured usage. Uses an
 * exclusive settlement receipt in the same commit so retries never consume
 * the allowance twice. Returns the free tokens actually applied.
 */
export async function settleMonthlyAllowance(deps, { uid, feature, requestId, usage, now = new Date() }) {
  const limits = MONTHLY_FREE_ALLOWANCES[canonicalConsumerFeature(feature)];
  if (!limits) return { freeInputTokens: 0, freeOutputTokens: 0, remainingAfter: null, duplicate: false };
  const path = monthlyQuotaPath(uid, now);
  const receiptPath = "allowanceSettlements/" + requestId;
  for (let attempt = 0; attempt < 6; attempt++) {
    const receipt = await deps.firestoreGet(receiptPath).catch(() => null);
    if (receipt) return { freeInputTokens: Number(receipt.freeInputTokens || 0), freeOutputTokens: Number(receipt.freeOutputTokens || 0), remainingAfter: receipt.remainingAfter || null, duplicate: true };
    const doc = await deps.firestoreGet(path).catch(() => null);
    const featureDoc = { ...emptyFeatureDoc(), ...(doc?.[limits.quotaKey] || {}) };
    const holds = pruneHolds(featureDoc.holds, now.getTime(), HOLD_TTL_MS);
    delete holds[requestId];
    featureDoc.holds = holds;
    // Available = limit - settled free usage - other requests' active holds.
    const remaining = allowanceRemaining(featureDoc, limits, now.getTime(), HOLD_TTL_MS);
    const inputTokens = Math.max(0, Number(usage?.inputTokens || 0));
    const outputTokens = Math.max(0, Number(usage?.outputTokens || 0));
    const freeIn = Math.min(inputTokens, remaining.input);
    const freeOut = Math.min(outputTokens, remaining.output);
    featureDoc.usedInputTokens = Number(featureDoc.usedInputTokens || 0) + inputTokens;
    featureDoc.usedOutputTokens = Number(featureDoc.usedOutputTokens || 0) + outputTokens;
    featureDoc.freeInputTokensUsed = Number(featureDoc.freeInputTokensUsed || 0) + freeIn;
    featureDoc.freeOutputTokensUsed = Number(featureDoc.freeOutputTokensUsed || 0) + freeOut;
    featureDoc.billableInputTokens = Number(featureDoc.billableInputTokens || 0) + (inputTokens - freeIn);
    featureDoc.billableOutputTokens = Number(featureDoc.billableOutputTokens || 0) + (outputTokens - freeOut);
    featureDoc.requestCount = Number(featureDoc.requestCount || 0) + 1;
    const remainingAfter = { input: Math.max(0, limits.input - featureDoc.freeInputTokensUsed), output: Math.max(0, limits.output - featureDoc.freeOutputTokensUsed) };
    const data = { uid, month: allowanceMonthKey(now), updatedAt: now.toISOString(), [limits.quotaKey]: featureDoc };
    try {
      await deps.firestoreCommit([
        doc ? { path, data, updateTime: doc.__updateTime } : { path, data, exists: false },
        { path: receiptPath, data: { uid, feature: canonicalConsumerFeature(feature), requestId, freeInputTokens: freeIn, freeOutputTokens: freeOut, inputTokens, outputTokens, remainingAfter, createdAt: now.toISOString() }, exists: false }
      ]);
      return { freeInputTokens: freeIn, freeOutputTokens: freeOut, remainingAfter, duplicate: false };
    } catch (error) {
      if (attempt === 5) throw Object.assign(new Error("allowance_settlement_conflict"), { httpStatus: 409 });
    }
  }
  return { freeInputTokens: 0, freeOutputTokens: 0, remainingAfter: null, duplicate: false };
}

/** Release a hold after a failed request (no allowance consumed). */
export async function releaseMonthlyAllowance(deps, { uid, feature, requestId, now = new Date() }) {
  const limits = MONTHLY_FREE_ALLOWANCES[canonicalConsumerFeature(feature)];
  if (!limits) return;
  const path = monthlyQuotaPath(uid, now);
  for (let attempt = 0; attempt < 5; attempt++) {
    const doc = await deps.firestoreGet(path).catch(() => null);
    const featureDoc = doc?.[limits.quotaKey];
    if (!featureDoc?.holds?.[requestId]) return;
    const holds = { ...featureDoc.holds };
    delete holds[requestId];
    try {
      await deps.firestoreCommit([{ path, data: { [limits.quotaKey]: { ...featureDoc, holds }, updatedAt: now.toISOString() }, updateTime: doc.__updateTime }]);
      return;
    } catch {
      if (attempt === 4) return;
    }
  }
}

/** Public allowance status for UI (never trusted for billing). */
export async function readAllowanceStatus(deps, uid, now = new Date()) {
  const doc = await deps.firestoreGet(monthlyQuotaPath(uid, now)).catch(() => null);
  const out = {};
  for (const [feature, limits] of Object.entries(MONTHLY_FREE_ALLOWANCES)) {
    const featureDoc = doc?.[limits.quotaKey] || {};
    const remaining = allowanceRemaining(featureDoc, limits, now.getTime(), HOLD_TTL_MS);
    out[feature] = { month: allowanceMonthKey(now), limitInputTokens: limits.input, limitOutputTokens: limits.output, remainingInputTokens: remaining.input, remainingOutputTokens: remaining.output, active: remaining.input > 0 || remaining.output > 0 };
  }
  return out;
}

export async function readModeMultiplierConfig(deps) {
  return (await deps.firestoreGet(PRICING_MODE_CONFIG_PATH).catch(() => null)) || {};
}

/**
 * Run one metered consumer AI request.
 * deps: { firestoreGet, firestoreCommit, firestoreSet, chargeCredits, commitCredits,
 *   settleCreditReservation, reverseCredits, resolveTokenPricing, calculateTokenCost,
 *   normalizeProviderUsage, recordTokenUsage, isAdminBypass, isHistoricallyCovered }
 * run: async () => ({ text, providerId, modelId, usage })
 */
export async function meterConsumerRequest(deps, {
  user, feature, body = {}, requestId, providerId = "openai", modelId = "gpt-6-luna",
  estimatedInputTokens = 0, estimatedOutputTokens = 1200, run, chargeAllowanceFeature = true
}) {
  const canonical = canonicalConsumerFeature(feature);
  const pricingMode = resolvePricingMode(canonical, body);
  const uid = user.uid;
  const base = { feature: canonical, pricingMode };

  // Idempotency: a retried request with the same client key never charges
  // twice; a completed request returns its stored result.
  const receiptPath = "consumerRequests/" + requestId;
  if (deps.idempotent !== false) {
    const existing = await deps.firestoreGet(receiptPath).catch(() => null);
    if (existing?.status === "completed" && existing.uid === uid) {
      return { ...(existing.response || {}), ...base, duplicate: true };
    }
    if (existing?.status === "running" && existing.uid === uid && Date.now() - Date.parse(String(existing.createdAt || 0)) < HOLD_TTL_MS) {
      throw Object.assign(new Error("request_in_progress"), { httpStatus: 409, safeError: "request_in_progress" });
    }
    await deps.firestoreCommit([existing
      ? { path: receiptPath, data: { uid, feature: canonical, status: "running", createdAt: new Date().toISOString() }, updateTime: existing.__updateTime }
      : { path: receiptPath, data: { uid, feature: canonical, status: "running", createdAt: new Date().toISOString() }, exists: false }
    ]).catch(() => { throw Object.assign(new Error("request_in_progress"), { httpStatus: 409, safeError: "request_in_progress" }); });
  }
  const finish = async (response) => {
    if (deps.idempotent === false) return response;
    const stored = { ...response };
    delete stored.usageRaw;
    if (typeof stored.text === "string") stored.text = stored.text.slice(0, 20000);
    if (typeof stored.answer === "string") stored.answer = stored.answer.slice(0, 20000);
    await deps.firestoreSet(receiptPath, { uid, feature: canonical, status: "completed", response: JSON.parse(JSON.stringify(stored)), completedAt: new Date().toISOString() }, true).catch(() => {});
    return response;
  };
  const fail = async () => { if (deps.idempotent !== false) await deps.firestoreSet(receiptPath, { uid, status: "failed", failedAt: new Date().toISOString() }, true).catch(() => {}); };
  try {
    return await finish(await meterInner());
  } catch (error) {
    await fail();
    throw error;
  }

  async function meterInner() {

  if (await deps.isAdminBypass(user)) {
    const result = await run({ pricingMode });
    return { ...result, ...base, billing: "admin", creditsCharged: 0, freeAllowanceUsed: false, multiplier: 1 };
  }
  if (await deps.isHistoricallyCovered(uid, canonical)) {
    const result = await run({ pricingMode });
    const usage = deps.normalizeProviderUsage(result.providerId || providerId, result.usage || {});
    await deps.recordTokenUsage({ uid, feature: canonical, providerId: result.providerId || providerId, modelId: result.modelId || modelId, usage, pricing: null, calculation: null, requestId, chargedCredits: 0, planCovered: true, extra: { pricingMode, billing: "historical_plan" } }).catch(() => {});
    return { ...result, ...base, billing: "covered", creditsCharged: 0, freeAllowanceUsed: false, multiplier: 1 };
  }

  const pricing = await deps.resolveTokenPricing(providerId, modelId, canonical, { pricingMode });
  if (!pricing?.configured) throw Object.assign(new Error("token_pricing_not_configured"), { httpStatus: 503, safeError: "feature_temporarily_unavailable" });
  const modeConfig = await readModeMultiplierConfig(deps);
  const { multiplier, version: multiplierVersion, source: multiplierSource } = resolveModeMultiplier(modeConfig, canonical, pricingMode);

  // 1. Hold free allowance for the estimate.
  const hold = chargeAllowanceFeature
    ? await holdMonthlyAllowance(deps, { uid, feature: canonical, requestId, estimatedInputTokens, estimatedOutputTokens })
    : { held: false, input: 0, output: 0 };

  // 2. Reserve credits for the estimated overage before generation.
  const estimateSplit = splitBillableUsage({ inputTokens: estimatedInputTokens, outputTokens: estimatedOutputTokens }, hold.input, hold.output);
  const estimateBase = estimateSplit.billableInputTokens + estimateSplit.billableOutputTokens > 0
    ? Number(deps.calculateTokenCost({ usage: estimateSplit.billableUsage, pricing }).customerCredits || 0)
    : 0;
  const estimateCredits = applyModeMultiplier(estimateBase, multiplier);
  let reservation = { reservationId: null, amount: 0 };
  if (estimateCredits > 0) {
    try {
      reservation = await deps.chargeCredits(uid, estimateCredits, canonical + "_tokens", user, { allowFractional: true, requireFull: true, metered: true });
    } catch (error) {
      if (hold.held) await releaseMonthlyAllowance(deps, { uid, feature: canonical, requestId });
      throw error;
    }
  }

  let result;
  try {
    result = await run({ pricingMode, multiplier });
  } catch (error) {
    if (hold.held) await releaseMonthlyAllowance(deps, { uid, feature: canonical, requestId }).catch(() => {});
    if (reservation.reservationId) await deps.reverseCredits(uid, reservation.reservationId).catch(() => {});
    throw error;
  }

  // 3. Settle allowance and credits to measured usage.
  const usedProvider = result.providerId || providerId;
  const usage = deps.normalizeProviderUsage(usedProvider, result.usage || {});
  const allowance = chargeAllowanceFeature
    ? await settleMonthlyAllowance(deps, { uid, feature: canonical, requestId, usage })
    : { freeInputTokens: 0, freeOutputTokens: 0, remainingAfter: null };
  const split = splitBillableUsage(usage, allowance.freeInputTokens, allowance.freeOutputTokens);
  const calculation = split.billableInputTokens + split.billableOutputTokens > 0
    ? deps.calculateTokenCost({ usage: split.billableUsage, pricing })
    : { customerCredits: 0, providerCostUsd: 0, providerCostCredits: 0 };
  const due = applyModeMultiplier(calculation.customerCredits, multiplier);

  let creditsCharged = 0;
  let settlementGap = 0;
  if (reservation.reservationId) {
    try {
      const settled = await deps.settleCreditReservation(uid, reservation.reservationId, due, usedProvider);
      creditsCharged = Number(settled?.amount || 0);
    } catch (error) {
      // The reply was already generated: charge what was reserved and record
      // the shortfall for audit instead of discarding the reply.
      const settled = await deps.settleCreditReservation(uid, reservation.reservationId, Math.min(due, reservation.amount), usedProvider).catch(() => null);
      creditsCharged = Number(settled?.amount || 0);
      settlementGap = Math.max(0, due - creditsCharged);
    }
  } else if (due > 0) {
    const extra = await deps.chargeCredits(uid, due, canonical + "_tokens", user, { allowFractional: true, metered: true }).catch(() => null);
    if (extra?.reservationId) {
      await deps.commitCredits(uid, extra.reservationId, usedProvider);
      creditsCharged = Number(extra.amount || 0);
    }
    settlementGap = Math.max(0, due - creditsCharged);
  }
  if (settlementGap > 0 && deps.firestoreSet) {
    await deps.firestoreSet("billingSettlementGaps/" + requestId, { uid, feature: canonical, pricingMode, requestId, dueCredits: due, chargedCredits: creditsCharged, gapCredits: settlementGap, createdAt: new Date() }, true).catch(() => {});
  }

  await deps.recordTokenUsage({
    uid, feature: canonical, providerId: usedProvider, modelId: result.modelId || modelId, usage, pricing, calculation, requestId,
    chargedCredits: creditsCharged, planCovered: false,
    extra: {
      pricingMode, modeMultiplier: multiplier, modeMultiplierSource: multiplierSource, modeMultiplierVersion: multiplierVersion,
      pricingRuleId: pricing.ruleId || null, pricingRuleVersion: pricing.ruleVersion || null,
      freeInputTokens: split.freeInputTokens, freeOutputTokens: split.freeOutputTokens,
      billableInputTokens: split.billableInputTokens, billableOutputTokens: split.billableOutputTokens,
      baseCredits: Number(calculation.customerCredits || 0), dueCredits: due, settlementGapCredits: settlementGap,
      reservationId: reservation.reservationId || null
    }
  }).catch(() => {});

  return {
    ...result, ...base,
    billing: creditsCharged > 0 ? "credits" : (split.freeInputTokens + split.freeOutputTokens > 0 ? "free_allowance" : "credits"),
    creditsCharged,
    multiplier,
    freeAllowanceUsed: split.freeInputTokens + split.freeOutputTokens > 0,
    freeAllowanceRemaining: allowance.remainingAfter,
    usage: { inputTokens: usage.inputTokens, outputTokens: usage.outputTokens, freeInputTokens: split.freeInputTokens, freeOutputTokens: split.freeOutputTokens }
  };
  }
}

/** Stable request id from a client idempotency key, scoped by user + feature. */
export async function consumerRequestId(uid, feature, clientKey) {
  const key = String(clientKey || "").trim().slice(0, 120);
  if (!key || !/^[A-Za-z0-9._:-]{8,120}$/.test(key)) return crypto.randomUUID();
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(uid + ":" + canonicalConsumerFeature(feature) + ":" + key));
  return "cr_" + Array.from(new Uint8Array(digest)).slice(0, 20).map(v => v.toString(16).padStart(2, "0")).join("");
}

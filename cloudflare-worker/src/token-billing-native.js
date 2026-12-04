import { firestoreCreate, firestoreGet, firestoreQuery, firestoreSet } from "./firebase.js";

// Reporting reference only. Customer token rates below are already fully calculated credits per token.

/**
 * Allocate a reservation refund back to the same balance buckets that funded it.
 * Any mismatch is rejected rather than silently creating or losing credits.
 */
export function allocateReservationRefund(reservation = {}, refundNeeded = 0) {
  const requested = Number(refundNeeded);
  const allocations = ["fromPermanent", "fromSubscription", "fromTrial", "fromDaily"]
    .map(key => Number(reservation[key] ?? 0));
  if (!Number.isFinite(requested) || requested < 0 ||
      allocations.some(value => !Number.isFinite(value) || value < 0)) {
    throw Object.assign(new Error("credit_reservation_refund_mismatch"), { httpStatus: 409, safeError: "credit_reservation_refund_mismatch" });
  }
  let remaining = requested;
  const [fromPermanent, fromSubscription, fromTrial, fromDaily] = allocations;
  const refundPermanent = Math.min(remaining, fromPermanent); remaining -= refundPermanent;
  const refundSubscription = Math.min(remaining, fromSubscription); remaining -= refundSubscription;
  const refundTrial = Math.min(remaining, fromTrial); remaining -= refundTrial;
  const refundDaily = Math.min(remaining, fromDaily); remaining -= refundDaily;
  if (remaining > 0.0000001) {
    throw Object.assign(new Error("credit_reservation_refund_mismatch"), { httpStatus: 409, safeError: "credit_reservation_refund_mismatch" });
  }
  return { refundPermanent, refundSubscription, refundTrial, refundDaily };
}

function modalityTokens(details, modality) {
  const key = String(modality || "").toLowerCase();
  if (Array.isArray(details)) {
    const item = details.find(row => String(row?.modality || row?.type || "").toLowerCase() === key);
    return Math.max(0, Number(item?.tokenCount ?? item?.token_count ?? item?.tokens ?? 0));
  }
  if (!details || typeof details !== "object") return 0;
  const aliases = key === "audio" ? ["audio_tokens", "audioTokenCount"] : key === "image" ? ["image_tokens", "imageTokenCount"] : [];
  for (const field of aliases) if (details[field] != null) return Math.max(0, Number(details[field]) || 0);
  return 0;
}

export function normalizeProviderUsage(providerId, raw = {}) {
  const provider = String(providerId || "").toLowerCase();
  if (provider === "openai") {
    const inputDetails = raw.input_token_details || raw.input_tokens_details || raw.prompt_tokens_details || {};
    const outputDetails = raw.output_token_details || raw.output_tokens_details || raw.completion_tokens_details || {};
    return {
      inputTokens: Math.max(0, Number(raw.input_tokens ?? raw.prompt_tokens ?? 0)),
      outputTokens: Math.max(0, Number(raw.output_tokens ?? raw.completion_tokens ?? 0)),
      cachedInputTokens: Math.max(0, Number(inputDetails.cached_tokens ?? inputDetails.cache_read_input_tokens ?? 0)),
      reasoningTokens: Math.max(0, Number(outputDetails.reasoning_tokens ?? 0)),
      inputAudioTokens: Math.max(0, Number(raw.input_audio_tokens ?? inputDetails.audio_tokens ?? 0)),
      cachedInputAudioTokens: Math.max(0, Number(raw.cached_input_audio_tokens ?? inputDetails.cached_audio_tokens ?? 0)),
      outputAudioTokens: Math.max(0, Number(raw.output_audio_tokens ?? outputDetails.audio_tokens ?? 0)),
      inputImageTokens: Math.max(0, Number(raw.input_image_tokens ?? inputDetails.image_tokens ?? 0)),
      cachedInputImageTokens: Math.max(0, Number(raw.cached_input_image_tokens ?? inputDetails.cached_image_tokens ?? 0)),
      outputImageTokens: Math.max(0, Number(raw.output_image_tokens ?? outputDetails.image_tokens ?? 0)),
      modalityUsage: { input: inputDetails, output: outputDetails }
    };
  }
  if (["gemini", "google", "google-gemini"].includes(provider)) {
    const inputDetails = raw.promptTokensDetails || raw.prompt_tokens_details || [];
    const outputDetails = raw.candidatesTokensDetails || raw.candidates_tokens_details || [];
    return {
      inputTokens: Math.max(0, Number(raw.promptTokenCount ?? raw.prompt_token_count ?? 0)),
      outputTokens: Math.max(0, Number(raw.candidatesTokenCount ?? raw.candidates_token_count ?? 0)),
      cachedInputTokens: Math.max(0, Number(raw.cachedContentTokenCount ?? raw.cached_content_token_count ?? 0)),
      reasoningTokens: Math.max(0, Number(raw.thoughtsTokenCount ?? raw.thoughts_token_count ?? 0)),
      inputAudioTokens: modalityTokens(inputDetails, "audio"),
      outputAudioTokens: modalityTokens(outputDetails, "audio"),
      inputImageTokens: modalityTokens(inputDetails, "image"),
      cachedInputAudioTokens: modalityTokens(inputDetails, "cached_audio"),
      cachedInputImageTokens: modalityTokens(inputDetails, "cached_image"),
      outputImageTokens: modalityTokens(outputDetails, "image"),
      modalityUsage: { promptTokensDetails: inputDetails, candidatesTokensDetails: outputDetails }
    };
  }
  return {
    inputTokens: Math.max(0, Number(raw.inputTokens ?? raw.input_tokens ?? 0)),
    outputTokens: Math.max(0, Number(raw.outputTokens ?? raw.output_tokens ?? 0)),
    cachedInputTokens: Math.max(0, Number(raw.cachedInputTokens ?? raw.cached_input_tokens ?? 0)),
    reasoningTokens: Math.max(0, Number(raw.reasoningTokens ?? raw.reasoning_tokens ?? 0)),
    inputAudioTokens: Math.max(0, Number(raw.inputAudioTokens ?? raw.input_audio_tokens ?? 0)),
    cachedInputAudioTokens: Math.max(0, Number(raw.cachedInputAudioTokens ?? raw.cached_input_audio_tokens ?? 0)),
    outputAudioTokens: Math.max(0, Number(raw.outputAudioTokens ?? raw.output_audio_tokens ?? 0)),
    inputImageTokens: Math.max(0, Number(raw.inputImageTokens ?? raw.input_image_tokens ?? 0)),
    cachedInputImageTokens: Math.max(0, Number(raw.cachedInputImageTokens ?? raw.cached_input_image_tokens ?? 0)),
    outputImageTokens: Math.max(0, Number(raw.outputImageTokens ?? raw.output_image_tokens ?? 0)),
    modalityUsage: raw.modalityUsage || {}
  };
}

export function calculateTokenCost({ usage, pricing }) {
  const inputTokens = Math.max(0, Number(usage?.inputTokens || 0));
  const outputTokens = Math.max(0, Number(usage?.outputTokens || 0));
  const inputAudioTokens = Math.max(0, Number(usage?.inputAudioTokens || 0));
  const outputAudioTokens = Math.max(0, Number(usage?.outputAudioTokens || 0));
  const inputImageTokens = Math.max(0, Number(usage?.inputImageTokens || 0));
  const cachedInputAudioTokens = Math.min(inputAudioTokens, Math.max(0, Number(usage?.cachedInputAudioTokens || 0)));
  const cachedInputImageTokens = Math.min(inputImageTokens, Math.max(0, Number(usage?.cachedInputImageTokens || 0)));
  const outputImageTokens = Math.max(0, Number(usage?.outputImageTokens || 0));
  if (inputAudioTokens + inputImageTokens > inputTokens || outputAudioTokens + outputImageTokens > outputTokens) {
    throw Object.assign(new Error("provider_modality_usage_invalid"), { httpStatus: 409, safeError: "provider_unavailable" });
  }
  const textInputTokens = inputTokens - inputAudioTokens - inputImageTokens;
  const textOutputTokens = outputTokens - outputAudioTokens - outputImageTokens;
  const reasoningTokens = Math.min(textOutputTokens, Math.max(0, Number(usage?.reasoningTokens || 0)));
  const normalOutputTokens = textOutputTokens - reasoningTokens;
  const cachedInputTokens = Math.min(textInputTokens, Math.max(0, Number(usage?.cachedInputTokens || 0)));
  const uncachedInputTokens = Math.max(0, textInputTokens - cachedInputTokens);
  const providerCostUsd = 0;
  const inputCostUsd = 0;
  const cachedInputCostUsd = 0;
  const outputCostUsd = 0;
  const meter = pricing?.sharedCreditMetering;
  if (!meter || typeof meter !== "object") {
    throw Object.assign(new Error("token_pricing_not_configured"), { httpStatus: 409, safeError: "provider_unavailable" });
  }
  const inputCreditRate = Number(meter.creditsPerInputToken);
  const cachedCreditRate = Number(meter.creditsPerCachedInputToken);
  const outputCreditRate = Number(meter.creditsPerOutputToken);
  const reasoningCreditRate = Number(meter.creditsPerReasoningToken ?? meter.creditsPerOutputToken);
  const precision = 7;
  const modalityRates = [
    ["input audio", inputAudioTokens - cachedInputAudioTokens, meter.creditsPerInputAudioToken],
    ["cached input audio", cachedInputAudioTokens, meter.creditsPerCachedInputAudioToken],
    ["output audio", outputAudioTokens, meter.creditsPerOutputAudioToken],
    ["input image", inputImageTokens - cachedInputImageTokens, meter.creditsPerInputImageToken],
    ["cached input image", cachedInputImageTokens, meter.creditsPerCachedInputImageToken],
    ["output image", outputImageTokens, meter.creditsPerOutputImageToken]
  ];
  for (const [label, count, rate] of modalityRates) {
    if (count > 0 && (rate == null || !Number.isFinite(Number(rate)) || Number(rate) < 0)) {
      throw Object.assign(new Error("modality_token_pricing_not_configured:" + label), { httpStatus: 409, safeError: "provider_unavailable" });
    }
  }
  const values = [inputCreditRate, cachedCreditRate, outputCreditRate, reasoningCreditRate, precision];
  if (!values.every(Number.isFinite) || inputCreditRate < 0 || cachedCreditRate < 0 || outputCreditRate < 0 || reasoningCreditRate < 0 ||
      !Number.isInteger(precision) || precision < 0 || precision > 15) {
    throw Object.assign(new Error("shared_token_metering_invalid"), { httpStatus: 409, safeError: "provider_unavailable" });
  }
  const rawCredits =
    uncachedInputTokens * inputCreditRate +
    cachedInputTokens * cachedCreditRate +
    normalOutputTokens * outputCreditRate +
    reasoningTokens * reasoningCreditRate +
    (inputAudioTokens - cachedInputAudioTokens) * Number(meter.creditsPerInputAudioToken || 0) +
    cachedInputAudioTokens * Number(meter.creditsPerCachedInputAudioToken || 0) +
    outputAudioTokens * Number(meter.creditsPerOutputAudioToken || 0) +
    (inputImageTokens - cachedInputImageTokens) * Number(meter.creditsPerInputImageToken || 0) +
    cachedInputImageTokens * Number(meter.creditsPerCachedInputImageToken || 0) +
    outputImageTokens * Number(meter.creditsPerOutputImageToken || 0);
  // No minimum deduction: only measured token usage and configured rates are charged.
  const roundedCredits = rawCredits > 0
    ? Math.round((rawCredits + Number.EPSILON) * (10 ** precision)) / (10 ** precision)
    : 0;
  const grossUsageValueUsd = 0;
  const providerCostCredits = 0;
  const estimatedGrossProfitUsd = 0;
  return {
    inputTokens, outputTokens, cachedInputTokens, normalOutputTokens, reasoningTokens, inputAudioTokens, outputAudioTokens, inputImageTokens, outputImageTokens,
    inputCostUsd, cachedInputCostUsd, outputCostUsd, providerCostUsd,
    creditReferenceValueUsd: 0, customerMultiplier: 1, estimatedFeePercent: 0, estimatedFeeUsd: 0,
    providerCostCredits, customerCredits: roundedCredits, grossUsageValueUsd, estimatedGrossProfitUsd,
    estimatedNetProfitUsd: estimatedGrossProfitUsd
  };
}

export function matchesCustomerClass(rule, customerClass = "paid") {
  const configuredClass = String(rule?.customerClass || "all").toLowerCase();
  const requestedClass = customerClass === "free" ? "free" : "paid";
  return configuredClass === "all" || configuredClass === requestedClass;
}

function customerCreditsPerToken(rule, tokenField, legacyField) {
  const direct = rule?.[tokenField];
  if (typeof direct === "number" && Number.isFinite(direct)) return direct;
  const legacy = rule?.[legacyField];
  return typeof legacy === "number" && Number.isFinite(legacy) ? legacy / 1000 : Number.NaN;
}

export function pricingFeatureAliases(feature) {
  const aliases = new Set([...consumerFeatureAliases(feature)]);
  // Main Chat historically appears as either "chat" or "text-chat".
  if (aliases.has("chat")) aliases.add("text-chat");
  if (aliases.has("text-chat")) aliases.add("chat");
  // Team AI replies use the same Main Chat customer-credit price rules.
  if (aliases.has("team_chat")) {
    aliases.add("chat");
    aliases.add("text-chat");
  }
  if (aliases.has("image_generation") || aliases.has("image_edit")) {
    aliases.add("image_generation");
    aliases.add("image_edit");
  }
  return aliases;
}

import { consumerFeatureAliases, canonicalConsumerFeature, pricingRuleScore, CONSUMER_FEATURE_MODES } from "./consumer-pricing-native.js";

export async function resolveTokenPricing(providerId, modelId, feature, control = {}) {
  let model = null;
  const registryId = String(control.selectedRegistryModelId || control.modelRegistryId || control.id || "");
  if (/^[a-z0-9][a-z0-9-]{1,79}$/i.test(registryId)) {
    const candidate = await firestoreGet("aiModelRegistry/" + registryId);
    if (candidate &&
        String(candidate.providerId || "").toLowerCase() === String(providerId || "").toLowerCase() &&
        String(candidate.modelId || "") === String(modelId || "") &&
        (!feature || String(candidate.feature || "") === String(feature))) model = candidate;
  }
  if (!model) {
    const rows = await firestoreQuery("aiModelRegistry", { limit: 200 });
    model = rows.find(row =>
      String(row.providerId || "").toLowerCase() === String(providerId || "").toLowerCase() &&
      String(row.modelId || "") === String(modelId || "") &&
      (!feature || String(row.feature || "") === String(feature))
    ) || {};
  }
  const config = control.config && typeof control.config === "object" ? control.config : {};
  let tokenRules = await firestoreQuery("tokenPricingRules", { limit: 200 }).catch(() => []);
  // Seed the final BQ customer credit defaults once. Administrator edits remain authoritative.
  const featureAliases = pricingFeatureAliases(feature);
  const pricingMode = String(control.pricingMode || "standard").trim().toLowerCase() || "standard";
  const providerMatches = rule => {
    const ruleProvider = String(rule.provider || "").toLowerCase();
    const requested = String(providerId || "").toLowerCase();
    const gemini = ["gemini", "google", "google-gemini"], gateway = ["lovable-gateway", "lovable", "gateway"];
    if (gemini.includes(requested) && gemini.includes(ruleProvider)) return true;
    if (gateway.includes(requested) && gateway.includes(ruleProvider)) return true;
    return ruleProvider === requested;
  };
  const eligibleRules = (Array.isArray(tokenRules) ? tokenRules : []).filter(rule => {
    if (String(rule.status || "inactive") !== "active") return false;
    if (!matchesCustomerClass(rule, control.customerClass || "paid")) return false;
    if (!providerMatches(rule)) return false;
    if (Array.isArray(rule.plans) && rule.plans.length && (!control.planId || !rule.plans.includes(String(control.planId)))) return false;
    if (rule.effectiveFrom && new Date(rule.effectiveFrom).getTime() > Date.now()) return false;
    return true;
  });
  const rankRules = forFeature => eligibleRules
    .map(rule => ({ rule, score: pricingRuleScore(rule, { modelId, feature: forFeature, mode: pricingMode }) }))
    .filter(entry => entry.score !== null)
    .sort((a, b) => {
      if (a.score !== b.score) return a.score - b.score;
      const classSpecificity = (String(a.rule.customerClass || "all") === "all" ? 1 : 0) - (String(b.rule.customerClass || "all") === "all" ? 1 : 0);
      if (classSpecificity !== 0) return classSpecificity;
      const effective = new Date(b.rule.effectiveFrom || 0).getTime() - new Date(a.rule.effectiveFrom || 0).getTime();
      if (Number.isFinite(effective) && effective !== 0) return effective;
      return Number(b.rule.version || 0) - Number(a.rule.version || 0);
    });
  let tokenRule = rankRules(feature)[0]?.rule || null;
  // Consumer features without their own rule use the model's canonical
  // BQ-7-Star / BQ-Codron chat rate, so existing administrator chat prices
  // apply instead of being bypassed or overwritten.
  const consumerKey = canonicalConsumerFeature(feature);
  if (!tokenRule && CONSUMER_FEATURE_MODES[consumerKey] && consumerKey !== "chat") {
    tokenRule = rankRules("chat").find(entry => entry.score <= 1 || entry.score >= 4)?.rule || null;
  }

  // Keep fallback customer-credit defaults aligned with the website's canonical
  // tokenPricingRules for every built-in OpenAI model. Explicit admin rules win.
  const DEFAULT_TOKEN_RULES = {
    "gpt-6-luna": { inputCreditsPerToken: 0.000005833333333333333, cachedInputCreditsPerToken: 0.0000005833333333333333, outputCreditsPerToken: 0.000029166666666666667, reasoningCreditsPerToken: 0.000029166666666666667 },
    "gpt-5.6-luna": { inputCreditsPerToken: 0.000011666666666666668, cachedInputCreditsPerToken: 0.0000011666666666666668, outputCreditsPerToken: 0.00007, reasoningCreditsPerToken: 0.00007 },
    "gpt-image-2.5-sunburst": { inputCreditsPerToken: 0.0002916666666666667, cachedInputCreditsPerToken: 0.00007291666666666667, outputCreditsPerToken: 0, reasoningCreditsPerToken: 0, inputImageCreditsPerToken: 0.00046666666666666666, cachedInputImageCreditsPerToken: 0.00011666666666666667, outputImageCreditsPerToken: 0.00175 },
    "gpt-realtime-2.1-mini": { inputCreditsPerToken: 0.000035, cachedInputCreditsPerToken: 0.0000035, outputCreditsPerToken: 0.00014, reasoningCreditsPerToken: 0.0002, liveVoiceReasoningCreditsPerToken: 0.0002, liveCameraReasoningCreditsPerToken: 0.0006, inputAudioCreditsPerToken: 0.0005833333333333334, cachedInputAudioCreditsPerToken: 0.0000175, outputAudioCreditsPerToken: 0.0011666666666666668, inputImageCreditsPerToken: 0.00004666666666666667, cachedInputImageCreditsPerToken: 0.000004666666666666667 },
    "gpt-image-1-mini": { inputCreditsPerToken: 0.00011666666666666667, cachedInputCreditsPerToken: 0.000011666666666666668, outputCreditsPerToken: 0.00046666666666666666, reasoningCreditsPerToken: 0.00046666666666666666, inputImageCreditsPerToken: 0.00014583333333333335, cachedInputImageCreditsPerToken: 0.000014583333333333333, outputImageCreditsPerToken: 0.00046666666666666666 },
    "gpt-4o-mini-transcribe": { inputCreditsPerToken: 0, cachedInputCreditsPerToken: 0, outputCreditsPerToken: 0.0002916666666666667, reasoningCreditsPerToken: 0.0002916666666666667, inputAudioCreditsPerToken: 0.00007291666666666667 },
    "gpt-4o-mini-tts": { inputCreditsPerToken: 0.000035, cachedInputCreditsPerToken: 0.000035, outputCreditsPerToken: 0, reasoningCreditsPerToken: 0, outputAudioCreditsPerToken: 0.0007 },
    "text-embedding-3-small": { inputCreditsPerToken: 0.0000011666666666666668, cachedInputCreditsPerToken: 0.0000011666666666666668, outputCreditsPerToken: 0, reasoningCreditsPerToken: 0 },
    "omni-moderation-latest": { inputCreditsPerToken: 0.00001, cachedInputCreditsPerToken: 0.00001, outputCreditsPerToken: 0, reasoningCreditsPerToken: 0 }
  };
  const standardDefaults = String(providerId || "").toLowerCase() === "openai" ? DEFAULT_TOKEN_RULES[String(modelId || "")] : null;
  if (standardDefaults) {
    const hasAnyModelRule = (Array.isArray(tokenRules) ? tokenRules : []).some(rule =>
      String(rule.provider || "").toLowerCase() === "openai" && String(rule.model || "") === String(modelId || "")
    );
    if (!tokenRule && (!hasAnyModelRule || (CONSUMER_FEATURE_MODES[consumerKey] && consumerKey !== "chat"))) {
      tokenRule = { provider: "openai", model: String(modelId), customerClass: "all", status: "active", ...standardDefaults };
    } else if (tokenRule) {
      tokenRule = { ...tokenRule };
      for (const [field, fallback] of Object.entries(standardDefaults)) {
        if (typeof tokenRule[field] !== "number" || !Number.isFinite(tokenRule[field])) tokenRule[field] = fallback;
      }
    }
  }
  const applyFeeToUsage = false;

  // Provider/model context limits are provider-owned; BQ applies no token ceiling.
  const featureKey = String(feature || "").toLowerCase();
  const isTokenMeteredFeature = ["chat", "text-chat", "vision", "chat_attachment", "personal_intelligence", "team_chat", "live_camera", "live_voice", "web_search", "image_generation", "image_edit"].includes(featureKey) || Boolean(CONSUMER_FEATURE_MODES[consumerKey]);
  // Website tokenPricingRules are the canonical customer-credit prices for
  // both website and Android. All three customer rates must be explicit.
  const customerInputCreditsPerToken = customerCreditsPerToken(tokenRule, "inputCreditsPerToken", "inputCreditsPer1k");
  const customerCachedCreditsPerToken = customerCreditsPerToken(tokenRule, "cachedInputCreditsPerToken", "cachedInputCreditsPer1k");
  const customerOutputCreditsPerToken = customerCreditsPerToken(tokenRule, "outputCreditsPerToken", "outputCreditsPer1k");
  const customerReasoningCreditsPerToken = featureKey === "live_voice" && Number.isFinite(Number(tokenRule?.liveVoiceReasoningCreditsPerToken))
    ? Number(tokenRule.liveVoiceReasoningCreditsPerToken)
    : featureKey === "live_camera" && Number.isFinite(Number(tokenRule?.liveCameraReasoningCreditsPerToken))
      ? Number(tokenRule.liveCameraReasoningCreditsPerToken)
      : Number.isFinite(Number(tokenRule?.reasoningCreditsPerToken))
        ? Number(tokenRule.reasoningCreditsPerToken) : customerOutputCreditsPerToken;
  const hasCustomerCreditRule = !!tokenRule &&
    [customerInputCreditsPerToken, customerCachedCreditsPerToken, customerOutputCreditsPerToken, customerReasoningCreditsPerToken].every(rate => Number.isFinite(rate) && rate >= 0);
  if (isTokenMeteredFeature && !hasCustomerCreditRule) {
    throw Object.assign(new Error("token_pricing_not_configured"), { httpStatus: 503, safeError: "feature_temporarily_unavailable" });
  }
  const configured = isTokenMeteredFeature && hasCustomerCreditRule;
  const sharedCreditMetering = isTokenMeteredFeature ? {
    creditsPerInputToken: customerInputCreditsPerToken,
    creditsPerOutputToken: customerOutputCreditsPerToken,
    creditsPerReasoningToken: customerReasoningCreditsPerToken,
    creditsPerCachedInputToken: customerCachedCreditsPerToken,
    creditsPerInputAudioToken: typeof tokenRule.inputAudioCreditsPerToken === "number" ? tokenRule.inputAudioCreditsPerToken : null,
    creditsPerCachedInputAudioToken: typeof tokenRule.cachedInputAudioCreditsPerToken === "number" ? tokenRule.cachedInputAudioCreditsPerToken : null,
    creditsPerOutputAudioToken: typeof tokenRule.outputAudioCreditsPerToken === "number" ? tokenRule.outputAudioCreditsPerToken : null,
    creditsPerInputImageToken: typeof tokenRule.inputImageCreditsPerToken === "number" ? tokenRule.inputImageCreditsPerToken : null,
    creditsPerCachedInputImageToken: typeof tokenRule.cachedInputImageCreditsPerToken === "number" ? tokenRule.cachedInputImageCreditsPerToken : null,
    creditsPerOutputImageToken: typeof tokenRule.outputImageCreditsPerToken === "number" ? tokenRule.outputImageCreditsPerToken : null,
    minimumCredits: 0,
    fallbackCredits: 0,
    precision: 7
  } : null;
  return {
    configured,
    sharedCreditMetering,
    billingMode: isTokenMeteredFeature && hasCustomerCreditRule ? "token" : String(model.billingMode || control.billingMode || "fixed_credit"),
    modelRegistryId: model.id || null,
    ruleId: tokenRule?.id || tokenRule?.__name?.split("/").pop() || (tokenRule ? "builtin:" + String(modelId || "") : null),
    ruleVersion: tokenRule ? Number(tokenRule.version || 0) : null,
    pricingMode
  };
}

export function estimateTokenReservation({ message, system, pricing }) {
  const inputTokens = Math.max(0, Math.ceil((String(message || "").length + String(system || "").length) / 3.5));
  // Reservation output estimate only; this value is not sent as a provider output cap.
  const estimated = calculateTokenCost({
    usage: { inputTokens, outputTokens: 0, cachedInputTokens: 0 },
    pricing,
  });
  // Reserve a safety margin for tokenizer differences, then settle to exact
  // provider-reported usage after the request completes.
  return Math.max(0, estimated.customerCredits * 1.35);
}

export async function recordTokenUsage({ uid, feature, providerId, modelId, usage, pricing, calculation, requestId, chargedCredits, planCovered = false, modality = "text", unitCount = 0, extra = null }) {
  const requestKey = String(requestId || "").trim();
  let recordId = crypto.randomUUID();
  if (requestKey) {
    const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(uid || "") + ":" + requestKey));
    recordId = Array.from(new Uint8Array(digest)).map(value => value.toString(16).padStart(2, "0")).join("");
  }
  const createdAt = new Date();
  const actualChargedCredits = Math.max(0, Number(chargedCredits || 0));
  const reservation = requestKey ? await firestoreGet("creditReservations/" + requestKey).catch(error => { console.error("usage reservation snapshot read failed"); return null; }) : null;
  const creditsBefore = Math.max(0, Number(reservation?.balanceBefore || 0));
  const creditsAfter = reservation ? Math.max(0, creditsBefore - actualChargedCredits) : 0;
  const creditValue = 0;
  const grossUsageValueUsd = 0;
  const estimatedFeePercent = 0;
  const estimatedFeeUsd = 0;
  const estimatedGrossProfitUsd = 0;
  const estimatedNetProfitUsd = 0;
  const entry = {
    uid: String(uid || ""),
    feature: String(feature || ""),
    providerId: String(providerId || ""),
    modelId: String(modelId || ""),
    provider: String(providerId || ""),
    model: String(modelId || ""),
    modality,
    unitCount: Math.max(0, Number(unitCount || 0)),
    requestId: String(requestId || recordId),
    reservationId: reservation ? requestKey : "",
    source: "android",
    estimatedApiCostUsd: Number(calculation?.providerCostUsd || 0),
    creditsCharged: actualChargedCredits,
    creditsBefore,
    creditsAfter,
    freeRequest: actualChargedCredits === 0,
    adminBypass: false,
    status: "completed",
    totalTokens: Number(usage?.inputTokens || 0) + Number(usage?.outputTokens || 0),
    inputTokens: Number(usage?.inputTokens || 0),
    outputTokens: Number(usage?.outputTokens || 0),
    normalOutputTokens: Math.max(0, Number(usage?.outputTokens || 0) - Number(usage?.reasoningTokens || 0)),
    cachedInputTokens: Number(usage?.cachedInputTokens || 0),
    reasoningTokens: Number(usage?.reasoningTokens || 0),
    inputAudioTokens: Number(usage?.inputAudioTokens || 0),
    outputAudioTokens: Number(usage?.outputAudioTokens || 0),
    inputImageTokens: Number(usage?.inputImageTokens || 0),
    outputImageTokens: Number(usage?.outputImageTokens || 0),
    modalityUsage: usage?.modalityUsage && typeof usage.modalityUsage === "object" ? usage.modalityUsage : {},
    providerCostUsd: Number(calculation?.providerCostUsd || 0),
    providerCostCredits: Number(calculation?.providerCostCredits || 0),
    chargedCredits: actualChargedCredits,
    grossUsageValueUsd,
    estimatedGrossProfitUsd,
    estimatedFeePercent,
    estimatedFeeUsd,
    estimatedNetProfitUsd,
    creditReferenceValueUsd: creditValue,
    customerMultiplier: 1,
    planCovered: planCovered === true,
    costStatus: "measured_usage_and_configured_bq_credit_rates",
    ...(extra && typeof extra === "object" ? JSON.parse(JSON.stringify(extra)) : {}),
    createdAt
  };
  const path = "providerUsage/" + recordId;
  try {
    await firestoreCreate(path, entry);
  } catch (error) {
    const existing = await firestoreGet(path).catch(() => null);
    if (existing &&
        String(existing.uid || "") === String(uid || "") &&
        String(existing.requestId || "") === String(requestKey || recordId) &&
        String(existing.feature || "") === String(feature || "") &&
        String(existing.providerId || "") === String(providerId || "") &&
        String(existing.modelId || "") === String(modelId || "") &&
        Number(existing.chargedCredits || 0) === actualChargedCredits &&
        Number(existing.inputTokens || 0) === Number(usage?.inputTokens || 0) &&
        Number(existing.outputTokens || 0) === Number(usage?.outputTokens || 0) &&
        String(existing.modality || "text") === String(modality || "text")) {
      return { id: recordId, createdAt: String(existing.createdAt || createdAt.toISOString()), duplicate: true };
    }
    throw error;
  }
  return { id: recordId, createdAt: createdAt.toISOString(), duplicate: false };
}

export async function getTokenUsageReport({ limit = 100 } = {}) {
  const requestedLimit = Math.min(500, Math.max(1, Number(limit) || 100));
  const [canonicalRows, legacyRows] = await Promise.all([
    firestoreQuery("providerUsage", { limit: 500 }),
    firestoreQuery("aiUsageLedger", { limit: 500 }).catch(() => [])
  ]);
  // Canonical website rows win on duplicate request IDs; legacy rows remain
  // readable during the non-destructive migration window.
  const byRequest = new Map();
  const keyOf = row => {
    const uid = String(row.uid || "");
    const requestId = String(row.requestId || "");
    return requestId ? uid + ":" + requestId : uid + ":doc:" + String(row.id || row.__name || "");
  };
  for (const row of canonicalRows) byRequest.set(keyOf(row), row);
  for (const row of legacyRows) if (!byRequest.has(keyOf(row))) byRequest.set(keyOf(row), row);
  const rows = [...byRequest.values()].sort((a, b) => {
    const aTime = Date.parse(a.createdAt?.toDate?.() || a.createdAt || 0) || 0;
    const bTime = Date.parse(b.createdAt?.toDate?.() || b.createdAt || 0) || 0;
    return bTime - aTime;
  });
  const items = rows.slice(0, requestedLimit).map(row => ({
    id: String(row.id || String(row.__name || "").split("/").pop()),
    uid: String(row.uid || ""),
    feature: String(row.feature || ""),
    modality: String(row.modality || "text"),
    providerId: String(row.providerId || row.provider || ""),
    modelId: String(row.modelId || row.model || ""),
    inputTokens: Number(row.inputTokens || 0),
    outputTokens: Number(row.outputTokens || 0),
    cachedInputTokens: Number(row.cachedInputTokens || 0),
    unitCount: Number(row.unitCount || 0),
    providerCostUsd: Number(row.providerCostUsd ?? row.estimatedApiCostUsd ?? 0),
    chargedCredits: Number(row.chargedCredits ?? row.creditsCharged ?? 0),
    grossUsageValueUsd: Number(row.grossUsageValueUsd || 0),
    estimatedGrossProfitUsd: Number(row.estimatedGrossProfitUsd || 0),
    estimatedFeeUsd: Number(row.estimatedFeeUsd || 0),
    estimatedNetProfitUsd: Number(row.estimatedNetProfitUsd || 0),
    costStatus: String(row.costStatus || row.status || "unknown"),
    createdAt: row.createdAt || null
  }));
  return {
    items,
    totals: items.reduce((total, item) => ({
      requests: total.requests + 1,
      inputTokens: total.inputTokens + item.inputTokens,
      outputTokens: total.outputTokens + item.outputTokens,
      cachedInputTokens: total.cachedInputTokens + item.cachedInputTokens,
      units: total.units + item.unitCount,
      providerCostUsd: total.providerCostUsd + item.providerCostUsd,
      chargedCredits: total.chargedCredits + item.chargedCredits,
      grossUsageValueUsd: total.grossUsageValueUsd + item.grossUsageValueUsd,
      estimatedGrossProfitUsd: total.estimatedGrossProfitUsd + item.estimatedGrossProfitUsd,
      estimatedFeeUsd: total.estimatedFeeUsd + item.estimatedFeeUsd,
      estimatedNetProfitUsd: total.estimatedNetProfitUsd + item.estimatedNetProfitUsd
    }), { requests: 0, inputTokens: 0, outputTokens: 0, cachedInputTokens: 0, units: 0, providerCostUsd: 0, chargedCredits: 0, grossUsageValueUsd: 0, estimatedGrossProfitUsd: 0, estimatedFeeUsd: 0, estimatedNetProfitUsd: 0 })
  };
}

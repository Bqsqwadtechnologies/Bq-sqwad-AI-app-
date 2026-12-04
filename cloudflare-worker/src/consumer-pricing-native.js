/**
 * Consumer AI pricing primitives shared by every consumer feature
 * (Companion, TruthGuard, Learning Studio, Frontier Lab, Life Mathis,
 * main-chat research/advanced modes and data analysis).
 *
 * Pure functions only: the request handlers in index.js / legacy-native.js
 * own the Firestore reads and writes. The website mirrors these constants in
 * src/lib/pricing-modes.ts; both read the same administrator document
 * `pricingModeMultipliers/config`, so changing a multiplier in Admin applies
 * to the website and Android without a release.
 */

export const PRICING_MODE_CONFIG_PATH = "pricingModeMultipliers/config";

/** Every billable pricing mode the server can select. */
export const PRICING_MODES = ["standard", "deep", "advanced", "exam", "research", "simulation", "analysis"];

/** Default customer multiplier for every non-standard mode. Admin-editable. */
export const DEFAULT_ADVANCED_MODE_MULTIPLIER = 3;

/** Allowed modes per consumer feature (server allowlist). */
export const CONSUMER_FEATURE_MODES = {
  chat: ["standard", "deep", "research", "advanced"],
  companion: ["standard"],
  truth_guard: ["standard", "deep"],
  learning_studio: ["standard", "exam", "advanced"],
  life_matters: ["standard", "deep"],
  frontier_lab: ["standard", "research", "simulation", "advanced"],
  data_analysis: ["standard", "advanced", "analysis"],
  deep_research: ["research"]
};

/** Canonical consumer feature keys and their legacy aliases. */
const FEATURE_ALIASES = {
  chat: ["chat", "text-chat", "main_chat"],
  companion: ["companion", "companion_chat", "companion_checkin"],
  truth_guard: ["truth_guard", "truthguard", "truthguard_check"],
  learning_studio: ["learning_studio", "learning", "learning_tokens", "learn"],
  life_matters: ["life_matters", "lifematters", "life_mathis", "lifemathis"],
  frontier_lab: ["frontier_lab", "frontier", "frontierlab"],
  data_analysis: ["data_analysis", "data_analyst", "data_analysis_workspace"],
  deep_research: ["deep_research", "web.research"]
};

export function canonicalConsumerFeature(feature) {
  const key = String(feature || "").trim().toLowerCase();
  for (const [canonical, aliases] of Object.entries(FEATURE_ALIASES)) {
    if (aliases.includes(key)) return canonical;
  }
  return key;
}

export function consumerFeatureAliases(feature) {
  const canonical = canonicalConsumerFeature(feature);
  return new Set([String(feature || ""), canonical, ...(FEATURE_ALIASES[canonical] || [])]);
}

/** Monthly free token allowances (shared website + Android, per calendar month UTC). */
export const MONTHLY_FREE_ALLOWANCES = {
  life_matters: { quotaKey: "lifematters", input: 500, output: 600 },
  learning_studio: { quotaKey: "learning", input: 1000, output: 1500 }
};

/** Companion per-turn caps (not a free allowance). */
export const COMPANION_TURN_CAPS = { input: 2000, output: 1000 };

const lower = value => String(value ?? "").trim().toLowerCase();

/**
 * Select the pricing mode from trusted, server-validated request fields.
 * The client never sends a price or multiplier; unknown values fall back to
 * standard, and a mode not allowed for the feature is rejected to standard.
 */
export function resolvePricingMode(feature, body = {}) {
  const canonical = canonicalConsumerFeature(feature);
  const allowed = CONSUMER_FEATURE_MODES[canonical] || ["standard"];
  const requested = lower(body.pricingMode || body.mode || body.analysisMode || "");
  let mode = "standard";
  switch (canonical) {
    case "truth_guard":
      mode = body.deepResearch === true || body.deepEvidence === true || requested === "deep" ? "deep" : "standard";
      break;
    case "learning_studio": {
      const tool = lower(body.feature);
      if (requested === "exam" || tool === "exam" || tool === "exam_prep" || tool === "mock_exam") mode = "exam";
      else if (requested === "advanced" || body.advanced === true) mode = "advanced";
      break;
    }
    case "life_matters":
      mode = body.deep === true || body.deepGuidance === true || requested === "deep" ? "deep" : "standard";
      break;
    case "frontier_lab":
      if (["research", "simulation", "advanced"].includes(requested)) mode = requested;
      break;
    case "data_analysis":
      if (requested === "advanced" || body.advanced === true) mode = "advanced";
      else if (requested === "analysis") mode = "analysis";
      break;
    case "deep_research":
      mode = "research";
      break;
    case "chat":
      if (body.deepResearch === true || requested === "research" || requested === "deep_research") mode = "research";
      else if (requested === "advanced" || lower(body.reasoning) === "advanced" || body.advancedReasoning === true) mode = "advanced";
      else if (requested === "deep" || body.deepThinking === true) mode = "deep";
      break;
    default:
      mode = "standard";
  }
  return allowed.includes(mode) ? mode : "standard";
}

/**
 * Effective multiplier for a feature + mode. Standard is always exactly 1.
 * Admin config shape: { defaults: { [mode]: number }, features: { [feature]: { [mode]: number } }, version }
 */
export function resolveModeMultiplier(config, feature, mode) {
  const pricingMode = lower(mode) || "standard";
  if (pricingMode === "standard") return { multiplier: 1, source: "standard", version: Number(config?.version || 0) };
  const canonical = canonicalConsumerFeature(feature);
  const valid = value => typeof value === "number" && Number.isFinite(value) && value >= 1 && value <= 100;
  const featureValue = config?.features?.[canonical]?.[pricingMode];
  if (valid(featureValue)) return { multiplier: featureValue, source: "feature", version: Number(config?.version || 0) };
  const defaultValue = config?.defaults?.[pricingMode];
  if (valid(defaultValue)) return { multiplier: defaultValue, source: "default", version: Number(config?.version || 0) };
  return { multiplier: DEFAULT_ADVANCED_MODE_MULTIPLIER, source: "builtin", version: 0 };
}

/** Validate an administrator multiplier update. Returns a sanitized document. */
export function sanitizeModeMultiplierConfig(input = {}, previous = {}) {
  const out = { defaults: {}, features: {}, version: Number(previous?.version || 0) + 1 };
  const valid = value => typeof value === "number" && Number.isFinite(value) && value >= 1 && value <= 100;
  for (const mode of PRICING_MODES) {
    if (mode === "standard") continue;
    const value = input?.defaults?.[mode] ?? previous?.defaults?.[mode];
    if (value !== undefined) {
      if (!valid(Number(value))) throw Object.assign(new Error("invalid_mode_multiplier"), { httpStatus: 400 });
      out.defaults[mode] = Number(value);
    }
  }
  for (const [feature, modes] of Object.entries(CONSUMER_FEATURE_MODES)) {
    for (const mode of modes) {
      if (mode === "standard") continue;
      const value = input?.features?.[feature]?.[mode] ?? previous?.features?.[feature]?.[mode];
      if (value === undefined || value === null || value === "") continue;
      if (!valid(Number(value))) throw Object.assign(new Error("invalid_mode_multiplier"), { httpStatus: 400 });
      out.features[feature] = { ...(out.features[feature] || {}), [mode]: Number(value) };
    }
  }
  return out;
}

/**
 * Pricing-rule precedence (lower score wins):
 * 0 exact model + feature + mode, 1 exact model + feature, 2 wildcard model +
 * feature + mode, 3 wildcard model + feature, 4 exact model (any feature),
 * 5 wildcard model (any feature). A rule restricted to modes that exclude the
 * request mode never matches.
 */
export function pricingRuleScore(rule, { modelId, feature, mode }) {
  const exactModel = String(rule?.model || "*") !== "*" && String(rule.model) === String(modelId || "");
  if (String(rule?.model || "*") !== "*" && !exactModel) return null;
  const features = Array.isArray(rule?.features) ? rule.features.map(String) : [];
  const aliases = consumerFeatureAliases(feature);
  const featureMatch = features.length > 0 && features.some(name => aliases.has(name));
  if (features.length > 0 && !featureMatch) return null;
  const modes = Array.isArray(rule?.modes) ? rule.modes.map(lower).filter(Boolean) : [];
  const modeMatch = modes.length > 0 && modes.includes(lower(mode) || "standard");
  if (modes.length > 0 && !modeMatch) return null;
  if (exactModel && featureMatch && modeMatch) return 0;
  if (exactModel && featureMatch) return 1;
  if (!exactModel && featureMatch && modeMatch) return 2;
  if (!exactModel && featureMatch) return 3;
  if (exactModel) return modeMatch ? 4 : 4.5;
  return modeMatch ? 5 : 5.5;
}

/**
 * Split measured usage between the free allowance and billable tokens.
 * Cached-input and reasoning tokens are kept proportional so no token is
 * double charged.
 */
export function splitBillableUsage(usage = {}, freeInput = 0, freeOutput = 0) {
  const inputTokens = Math.max(0, Number(usage.inputTokens || 0));
  const outputTokens = Math.max(0, Number(usage.outputTokens || 0));
  const coveredInput = Math.min(inputTokens, Math.max(0, Number(freeInput || 0)));
  const coveredOutput = Math.min(outputTokens, Math.max(0, Number(freeOutput || 0)));
  const billableInputTokens = inputTokens - coveredInput;
  const billableOutputTokens = outputTokens - coveredOutput;
  const cached = Math.min(Math.max(0, Number(usage.cachedInputTokens || 0)), inputTokens);
  const reasoning = Math.min(Math.max(0, Number(usage.reasoningTokens || 0)), outputTokens);
  const inShare = inputTokens > 0 ? billableInputTokens / inputTokens : 0;
  const outShare = outputTokens > 0 ? billableOutputTokens / outputTokens : 0;
  const billableCached = Math.min(billableInputTokens, Math.round(cached * inShare));
  const billableReasoning = Math.min(billableOutputTokens, Math.round(reasoning * outShare));
  return {
    freeInputTokens: coveredInput,
    freeOutputTokens: coveredOutput,
    billableInputTokens,
    billableOutputTokens,
    billableUsage: {
      ...usage,
      inputTokens: billableInputTokens,
      outputTokens: billableOutputTokens,
      cachedInputTokens: billableCached,
      reasoningTokens: billableReasoning,
      normalOutputTokens: billableOutputTokens - billableReasoning,
      inputAudioTokens: 0, outputAudioTokens: 0, inputImageTokens: 0, outputImageTokens: 0,
      cachedInputAudioTokens: 0, cachedInputImageTokens: 0
    }
  };
}

/** Apply the mode multiplier to a base credit amount with 7-decimal precision. */
export function applyModeMultiplier(baseCredits, multiplier) {
  const value = Math.max(0, Number(baseCredits || 0)) * Math.max(1, Number(multiplier || 1));
  return value > 0 ? Math.round((value + Number.EPSILON) * 1e7) / 1e7 : 0;
}

/** Month key (UTC) for monthly allowances. */
export function allowanceMonthKey(date = new Date()) {
  return date.toISOString().slice(0, 7);
}

/** Free allowance still available after settled usage and active holds. */
export function allowanceRemaining(featureDoc = {}, limits = { input: 0, output: 0 }, now = Date.now(), holdTtlMs = 10 * 60 * 1000) {
  const holds = featureDoc?.holds && typeof featureDoc.holds === "object" ? featureDoc.holds : {};
  let heldIn = 0, heldOut = 0;
  for (const hold of Object.values(holds)) {
    const at = Date.parse(String(hold?.at || ""));
    if (Number.isFinite(at) && now - at > holdTtlMs) continue;
    heldIn += Math.max(0, Number(hold?.inputTokens || 0));
    heldOut += Math.max(0, Number(hold?.outputTokens || 0));
  }
  return {
    input: Math.max(0, limits.input - Number(featureDoc?.freeInputTokensUsed || 0) - heldIn),
    output: Math.max(0, limits.output - Number(featureDoc?.freeOutputTokensUsed || 0) - heldOut)
  };
}

/** Drop expired holds so abandoned requests release their allowance. */
export function pruneHolds(holds = {}, now = Date.now(), holdTtlMs = 10 * 60 * 1000) {
  const kept = {};
  for (const [id, hold] of Object.entries(holds || {})) {
    const at = Date.parse(String(hold?.at || ""));
    if (Number.isFinite(at) && now - at <= holdTtlMs) kept[id] = hold;
  }
  return kept;
}

/** Plan ids that represent free tiers and never grant historical coverage. */
export function isFreeTierPlanId(planId) {
  const id = lower(planId);
  return !id || /^(free|none|trial-free|explorer)$/.test(id) || /free$/.test(id);
}

import test from "node:test";
import assert from "node:assert/strict";
import worker, { isPublicCatalogPlan, isRootSuperAdmin, normalizeLivePricing, liveStartChargePolicy, settleLiveStartReservation } from "../src/index.js";
import { COMMERCIAL_CATALOG, canonicalPlayMappings, mergeCommercialCatalog } from "../src/plan-catalog-native.js";
import { playCatalog } from "../src/google-play.js";

globalThis.fetch = async () => new Response('{"ok":true}', { status: 200 });

test("admin test-mode bypass is restricted to verified root super-admins", () => {
  const env = { SUPER_ADMIN_EMAIL: "owner@example.com" };
  assert.equal(isRootSuperAdmin({ uid: "owner", email: "owner@example.com", emailVerified: true }, env), true);
  assert.equal(isRootSuperAdmin({ uid: "owner", email: "owner@example.com", emailVerified: false }, env), false);
  assert.equal(isRootSuperAdmin({ uid: "delegated", email: "admin@example.com", emailVerified: true, customAttributes: { admin: true, role: "admin" } }, env), false);
  assert.equal(isRootSuperAdmin({ uid: "root", email: "admin@example.com", customAttributes: { role: "super_admin" } }, env), true);
});

test("public catalog exposes shared credit packs and hides feature-specific credit plans", () => {
  for (const id of ["credit100", "credit250", "credit500", "credit1000"]) {
    assert.equal(isPublicCatalogPlan({ id, name: id, module: "credits", active: true, visible: true }), true);
  }
  for (const plan of [
    { id: "ai-live-m-credit", name: "AI Live M Credit", module: "live-camera", active: true, visible: true },
    { id: "live-camera-credits", name: "Live Camera Credits", module: "live-camera", active: true, visible: true },
    { id: "credit-special", name: "Special Credits", module: "credits", active: true, visible: true },
    { id: "ai-live-m", name: "AI Live M", module: "live-camera", active: true, visible: true }
  ]) {
    assert.equal(isPublicCatalogPlan(plan), false, JSON.stringify(plan));
  }
});

test("public catalog keeps Business plans and hides retired consumer workspace plans", () => {
  for (const plan of [
    { id: "businessenterprise", name: "Business Ultimate", module: "business", active: true, visible: true, contactSales: true },
    { id: "bizstarter", name: "Business Starter", module: "business", active: true, visible: true }
  ]) {
    assert.equal(isPublicCatalogPlan(plan), true, JSON.stringify(plan));
  }
  for (const plan of [
    { id: "explorer", name: "Explorer", module: "learning", active: true, visible: true, price: { free: 0 } },
    { id: "learnscholar", name: "Scholar", module: "learning", active: true, visible: true },
    { id: "companionpremium", name: "Companion Premium", module: "companion", active: true, visible: true },
    { id: "tgpro", name: "TruthGuard Pro", module: "truthguard", active: true, visible: true },
    { id: "lmplus", name: "Life Mathis Plus", module: "life-mathis", active: true, visible: true },
    { id: "frontierpro", name: "Frontier Pro", module: "frontier", active: true, visible: true }
  ]) {
    assert.equal(isPublicCatalogPlan(plan), false, JSON.stringify(plan));
  }
  assert.equal(isPublicCatalogPlan({ id: "hidden", name: "Hidden plan", module: "business", active: true, visible: false }), false);
  assert.equal(isPublicCatalogPlan({ id: "inactive", name: "Inactive plan", module: "business", active: false, visible: true }), false);
});

test("public catalog exposes canonical one-time shared credit packs", () => {
  for (const id of ["addon_credits_25", "addon_credits_50", "addon_credits_100", "addon_credits_200", "addon_credits_500"]) {
    assert.equal(isPublicCatalogPlan({ id, name: id, module: "credits", active: true, visible: true, productType: "inapp" }), true, id);
  }
  for (const id of ["creditaddon25", "addon-credits-25"]) {
    assert.equal(isPublicCatalogPlan({ id, name: id, module: "credits", active: true, visible: true, productType: "inapp" }), false, id);
  }
});

test("Learning free allowance covers tokens first, then bills the overage", async () => {
  const { applyLearningQuota, LEARNING_FREE_MONTHLY_TOKENS } = await import("../src/legacy-native.js");
  const fresh = applyLearningQuota({ inputTokens: 400, outputTokens: 900 }, {});
  assert.equal(fresh.billableInputTokens, 0);
  assert.equal(fresh.billableOutputTokens, 0);
  const crossing = applyLearningQuota({ inputTokens: 300, outputTokens: 800 }, { freeInputTokensUsed: 900, freeOutputTokensUsed: 1000 });
  assert.equal(crossing.coveredInputTokens, 100);
  assert.equal(crossing.billableInputTokens, 200);
  assert.equal(crossing.coveredOutputTokens, 500);
  assert.equal(crossing.billableOutputTokens, 300);
  const spent = applyLearningQuota({ inputTokens: 10, outputTokens: 10 }, { freeInputTokensUsed: LEARNING_FREE_MONTHLY_TOKENS.input, freeOutputTokensUsed: LEARNING_FREE_MONTHLY_TOKENS.output });
  assert.equal(spent.freeRemainingBefore, 0);
  assert.equal(spent.billableInputTokens + spent.billableOutputTokens, 20);
});

test("/health is public and ok", async () => {
  const res = await worker.fetch(new Request("https://x.dev/health"), {});
  assert.equal(res.status, 200);
  assert.equal((await res.json()).status, "ok");
});

test("routing never returns ReferenceError for feature paths", async () => {
  for (const [method, path] of [
    ["POST", "/ai"],
    ["POST", "/ai/stream"],
    ["GET", "/credits"], ["GET", "/entitlement"], ["GET", "/entitlements"],
    ["POST", "/web-search"],
    ["GET", "/history"], ["GET", "/memory"], ["GET", "/feature-settings"], ["POST", "/feedback"], ["POST", "/notifications/token"], ["GET", "/native/catalog"], ["GET", "/admin/issues"], ["POST", "/admin/self-test"], ["GET", "/admin/test-mode"], ["POST", "/admin/test-mode"], ["GET", "/admin/credit-trial"], ["POST", "/admin/credit-trial"], ["GET", "/admin/daily-free-credits"], ["POST", "/admin/daily-free-credits"], ["GET", "/admin/security/status"], ["POST", "/admin/security/password"], ["POST", "/admin/security/totp/start"], ["POST", "/admin/security/totp/confirm"], ["POST", "/admin/security/unlock"], ["GET", "/admin/security/biometric"], ["POST", "/admin/security/biometric/register"], ["POST", "/admin/security/biometric/challenge"], ["POST", "/admin/security/biometric/verify"], ["DELETE", "/admin/security/biometric"], ["POST", "/account/schedule-deletion"], ["POST", "/account/cancel-deletion"], ["GET", "/account/deletion-status"], ["DELETE", "/account"], ["POST", "/issues/report"], ["POST", "/diagnostics/client"], ["POST", "/realtime/session"], ["POST", "/realtime/heartbeat"], ["POST", "/business/plan-builder"], ["POST", "/business/advanced-ai"], ["POST", "/business/assistant"], ["GET", "/video/jobs/test/content"]
  ]) {
    const res = await worker.fetch(new Request("https://x.dev" + path, {
      method,
      body: method === "POST" ? "{}" : undefined
    }), {});
    const body = await res.text();
    assert.ok(!/is not defined/.test(body), method + " " + path + " -> " + body);
  }
});

test("social platforms reflect existing case-sensitive Worker secret bindings", async () => {
  const res = await worker.fetch(new Request("https://x.dev/social/platforms"), {
    X_client_id: "configured",
    X_client_secret: "configured",
    YOUTUBE_CLIENT_ID: "configured",
    YouTube_OAuth_Client_Secret: "configured",
    TikTok_client_key: "configured",
    TikTok_client_secret: "configured"
  });
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.deepEqual(body.platforms.sort(), ["tiktok", "x", "youtube"]);
});

test("public client diagnostics reject malformed reference codes without requiring sign-in", async () => {
  const res = await worker.fetch(new Request("https://x.dev/diagnostics/client", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refCode: "bad-code", route: "/ai", safeCode: "unknown" })
  }), {});
  assert.equal(res.status, 400);
  const body = await res.json();
  assert.equal(body.error, "diagnostic_ref_code_invalid");
});

test("account deletion cannot be performed immediately", async () => {
  const res = await worker.fetch(new Request("https://x.dev/account", { method: "DELETE" }), {});
  assert.equal(res.status, 405);
});

test("protected AI and entitlement routes reject missing auth with 401", async () => {
  for (const [path, method, body] of [
    ["/ai", "POST", "{}"],
    ["/entitlement", "GET", undefined],
    ["/entitlements", "GET", undefined]
  ]) {
    const res = await worker.fetch(new Request("https://x.dev" + path, { method, body }), {});
    assert.equal(res.status, 401, path);
  }
});

test("native BQ catalog is browseable without sign-in and falls back to canonical plans", async () => {
  const res = await worker.fetch(new Request("https://x.dev/native/catalog"), {});
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.ok(Array.isArray(body.plans) && body.plans.length > 0);
  assert.ok(body.plans.some(plan => plan.id === "credit100"));
  assert.ok(body.plans.some(plan => plan.id === "bizstarter"));
});

test("realtime voice and client issue reporting require Firebase auth", async () => {
  for (const [path, method] of [["/realtime/session", "POST"], ["/realtime/heartbeat", "POST"], ["/admin/self-test", "POST"], ["/admin/test-mode", "GET"], ["/admin/test-mode", "POST"], ["/admin/credit-trial", "GET"], ["/admin/credit-trial", "POST"], ["/admin/daily-free-credits", "GET"], ["/admin/daily-free-credits", "POST"], ["/issues/report", "POST"], ["/business/plan-builder", "POST"], ["/business/advanced-ai", "POST"], ["/business/assistant", "POST"]]) {
    const res = await worker.fetch(new Request("https://x.dev" + path, {
      method,
      body: method === "POST" ? "{}" : undefined
    }), {});
    assert.equal(res.status, 401, path);
  }
});

test("unmigrated routes return a safe branded service error", async () => {
  for (const path of ["/not-yet-migrated", "/video/jobs/test/content"]) {
    const res = await worker.fetch(new Request("https://x.dev" + path), {});
    assert.equal(res.status, 501);
    const body = await res.json();
    assert.equal(body.error, "service_temporarily_unavailable");
    assert.equal(body.path, undefined);
  }
});

test("CORS preflight returns 204", async () => {
  const res = await worker.fetch(new Request("https://x.dev/ai", { method: "OPTIONS" }), {});
  assert.equal(res.status, 204);
});


test("Worker fallback catalog exposes the canonical BQ Sqwad AI plans and shared credit packs", () => {
  const sections = COMMERCIAL_CATALOG.sections || {};
  const plans = Object.values(sections).flat();
  assert.ok(plans.length > 0, "fallback catalog should not be empty");
  const ids = new Set(plans.map(plan => plan.id));
  for (const id of ["credit100", "credit250", "credit500", "credit1000", "bizstarter"]) {
    assert.ok(ids.has(id), "fallback catalog is missing " + id);
  }
  // Companion, Learning, TruthGuard, Life Mathis and Frontier run on shared credits and sell no plans.
  for (const id of ["companionfree", "explorer", "truthguardfree", "frontierexplorer"]) {
    assert.ok(!ids.has(id), "retired consumer plan is still sold: " + id);
  }
  for (const plan of plans) {
    assert.match(String(plan.id || ""), /^[a-z0-9_-]+$/);
  }
});

test("Google Play catalog and verification share canonical fallback mappings", async () => {
  const mappings = canonicalPlayMappings();
  assert.ok(mappings.length > 0, "canonical Play mappings should not be empty");
  assert.ok(mappings.some(item => item.planId === "credit100" && item.creditGrant === 100));
  const result = await playCatalog({ get: async () => null });
  assert.ok(result.products.length > 0);
  assert.ok(result.products.some(item => item.planId === "credit100" && item.productId === "credit100"));
  for (const item of result.products) {
    assert.match(item.productId, /^[a-z0-9_-]+$/);
  }
});


test("partial Firestore catalog overrides do not remove other canonical plans", () => {
  const merged = mergeCommercialCatalog({
    sections: { companion: [{ id: "companionfree", active: false, name: "Companion Free (paused)" }] }
  });
  const plans = Object.values(merged.sections).flat();
  const byId = new Map(plans.map(plan => [plan.id, plan]));
  assert.ok(byId.has("credit100"));
  assert.ok(byId.has("bizstarter"));
  // Retired consumer sections cannot be reintroduced through saved overrides.
  assert.equal(byId.has("companionfree"), false);
  assert.deepEqual(merged.sections.companion, []);

  const paused = mergeCommercialCatalog({
    sections: { business: [{ id: "bizstarter", active: false, name: "Business Starter (paused)" }] }
  });
  const pausedById = new Map(Object.values(paused.sections).flat().map(plan => [plan.id, plan]));
  assert.equal(pausedById.get("bizstarter").active, false);
  assert.equal(pausedById.get("bizstarter").name, "Business Starter (paused)");
  assert.ok(pausedById.has("bizbasic"));
  assert.ok(pausedById.has("credit100"));
});

test("admin plan catalog drives Play mappings for custom eligible plans", async () => {
  const custom = {
    id: "custommonthly",
    name: "Custom Monthly",
    module: "chat",
    productId: "custommonthly",
    productType: "subs",
    basePlans: ["monthly"],
    playEligible: true,
    paymentChannel: "play",
    active: true,
    price: { monthly: 9.99 },
    entitlements: []
  };
  const result = await playCatalog({
    get: async path => path === "planCatalog/config"
      ? { catalog: { sections: { custom: [custom] } }, version: 8 }
      : null
  });
  assert.ok(result.products.some(item =>
    item.planId === "custommonthly" && item.productId === "custommonthly" && item.basePlanId === "monthly"
  ));
});


test("live pricing has no provider-cost markup fallback and validates paid rates and minimum balance", () => {
  const defaults = normalizeLivePricing({}, {}, "live_voice_pricing");
  assert.equal(defaults.creditsPerMinute, 0);
  assert.equal(defaults.startFeeCredits, 0);
  assert.equal(defaults.minimumBalanceToStart, 0);
  const paid = normalizeLivePricing({ creditsPerMinute: 1.5, startFeeCredits: 2, minimumBalanceToStart: 4 }, {}, "live_voice_pricing");
  assert.equal(paid.creditsPerMinute, 1.5);
  assert.equal(paid.startFeeCredits, 2);
  assert.equal(paid.minimumBalanceToStart, 4);
  assert.throws(() => normalizeLivePricing({ creditsPerMinute: -1 }, {}, "live_voice_pricing"), /invalid_live_pricing_creditsPerMinute/);
});

test("live start policy permits free sessions, checks paid minimums, and exempts super-admin", () => {
  assert.deepEqual(liveStartChargePolicy({ creditsPerMinute: 0, startFeeCredits: 0, minimumBalanceToStart: 0 }, 0, false), {
    allowed: true, free: true, requiredBalance: 0, startFeeCredits: 0
  });
  assert.equal(liveStartChargePolicy({ creditsPerMinute: 1, startFeeCredits: 0, minimumBalanceToStart: 3 }, 2, false).allowed, false);
  assert.deepEqual(liveStartChargePolicy({ creditsPerMinute: 1, startFeeCredits: 0, minimumBalanceToStart: 3 }, 3, false), {
    allowed: true, free: false, requiredBalance: 3, startFeeCredits: 0
  });
  assert.equal(liveStartChargePolicy({ creditsPerMinute: 5, startFeeCredits: 2, minimumBalanceToStart: 10 }, 0, true).allowed, true);
  assert.equal(liveStartChargePolicy({ creditsPerMinute: 5, startFeeCredits: 2, minimumBalanceToStart: 10 }, 0, true).startFeeCredits, 0);
});


test("live session commits the start-fee reservation only after session creation", async () => {
  const events = [];
  const result = await settleLiveStartReservation(
    "user-1",
    { reservationId: "reservation-1" },
    async (uid, id, provider) => { events.push(["commit", uid, id, provider]); },
    async (uid, id) => { events.push(["reverse", uid, id]); },
    async () => { events.push(["create"]); return "session-secret"; }
  );
  assert.equal(result, "session-secret");
  assert.deepEqual(events, [
    ["create"],
    ["commit", "user-1", "reservation-1", "openai"]
  ]);
});

test("live session reverses a reserved start fee when provider/session creation fails", async () => {
  const events = [];
  await assert.rejects(
    settleLiveStartReservation(
      "user-2",
      { reservationId: "reservation-2" },
      async (_uid, id) => { events.push(["commit", id]); },
      async (uid, id) => { events.push(["reverse", uid, id]); },
      async () => { events.push(["create"]); throw new Error("provider failed"); }
    ),
    /provider failed/
  );
  assert.deepEqual(events, [["create"], ["reverse", "user-2", "reservation-2"]]);
});

test("free live sessions create without commit or reverse calls", async () => {
  const events = [];
  const result = await settleLiveStartReservation(
    "user-free",
    null,
    async () => { events.push("commit"); },
    async () => { events.push("reverse"); },
    async () => { events.push("create"); return "free-session"; }
  );
  assert.equal(result, "free-session");
  assert.deepEqual(events, ["create"]);
});


test("live session starts require one minute at the configured per-second rate", () => {
  assert.deepEqual(liveStartChargePolicy({ creditsPerMinute: 2.7, minimumBalanceToStart: 2.7 }, 2.69, false), {
    allowed: false, free: false, requiredBalance: 2.7, startFeeCredits: 0
  });
  assert.equal(liveStartChargePolicy({ creditsPerMinute: 2.7, minimumBalanceToStart: 2.7 }, 2.7, false).allowed, true);
  assert.equal(liveStartChargePolicy({ creditsPerMinute: 5.4, minimumBalanceToStart: 5.4 }, 5.39, false).allowed, false);
  assert.equal(liveStartChargePolicy({ creditsPerMinute: 5.4, minimumBalanceToStart: 5.4 }, 5.4, false).allowed, true);
});

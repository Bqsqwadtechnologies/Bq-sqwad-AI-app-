import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const read = (path) => readFile(new URL(path, import.meta.url), "utf8");

test("TruthGuard no longer sells plan cards and keeps a five-check saved history list for free users", async () => {
  const ui = await read("../../app/src/main/java/com/bqsqwad/ai/ui/TruthGuardWorkspace.kt");
  const worker = await read("../src/index.js");
  const legacy = await read("../src/legacy-native.js");
  assert.doesNotMatch(ui, /TruthGuardPlanStrip\(plans, activePlanId, isAdmin, onOpenPlans\)/);
  assert.match(ui, /CreditTopupBottomSheet\(/);
  assert.match(ui, /activePlanId == "truthguardfree"/);
  assert.match(worker, /const historyLimit=catalog\.adminTestMode\?100:\(String\(catalog\.activePlanId\|\|""\)\.toLowerCase\(\)==="truthguardfree"\?5:100\)/);
  assert.match(legacy, /truthguardHistory\(uid,limit=100\)/);
  assert.match(legacy, /a\.slice\(0,safeLimit\)/);
});


test("TruthGuard website subscriptions unlock the app from verified server records and expire on time", async () => {
  const legacy = await read("../src/legacy-native.js");
  const worker = await read("../src/index.js");
  const app = await read("../../app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt");
  const catalog = await read("../../app/src/main/java/com/bqsqwad/ai/ui/ProductCatalogScreen.kt");
  assert.match(legacy, /solutionSubs\/"\+user\.uid\+"__truthguard/);
  assert.match(legacy, /state==="active"&&webPlan&&Number\.isFinite\(expiry\)&&expiry>Date\.now\(\)/);
  assert.match(worker, /solutionSubs\/" \+ user\.uid \+ "__truthguard/);
  assert.match(worker, /expiry > Date\.now\(\)/);
  assert.match(app, /Workspace\.TRUTH_GUARD -> "credits"/);
  assert.match(catalog, /initialSection\.equals\("truthguard", ignoreCase = true\) -> "credits"/);
});

test("TruthGuard Deep Evidence Sweep is open to every user, billed at the deep-mode multiplier, and uses Tavily plus GPT-6 Luna", async () => {
  const legacy = await read("../src/legacy-native.js");
  const ui = await read("../../app/src/main/java/com/bqsqwad/ai/ui/TruthGuardWorkspace.kt");
  assert.match(legacy, /const deep=b\.deepResearch===true;/);
  assert.doesNotMatch(legacy, /\["tgpro","tgteam"\]\.includes\(plan\)/);
  assert.match(legacy, /feature:"truth_guard",body:\{\.\.\.b,deepResearch:deep\}/);
  assert.match(legacy, /callTavily\(env,claim,sourceLimit,deep\)/);
  assert.match(legacy, /primaryModelId:"gpt-6-luna",fallbackProviderIds:\[\]/);
  assert.match(ui, /Deep Evidence Sweep/);
});

test("Device Intelligence defaults to GPT-6 Luna in both capability and published model registry", async () => {
  const worker = await read("../src/index.js");
  const registry = await read("../src/model-registry-native.js");
  assert.match(worker, /device_commands: \{ providerId: "openai", modelId: "gpt-6-luna"/);
  assert.match(worker, /primaryProviderId:control\.providerId\|\|"openai",primaryModelId:control\.modelId\|\|"gpt-6-luna"/);
  assert.match(worker, /else control=\{\.\.\.control,providerId:"openai",modelId:"gpt-6-luna"\}/);
  assert.match(registry, /feature: "device-commands", capability: "device_commands", providerId: "openai", modelId: "gpt-6-luna"/);
  assert.match(registry, /if \(definition\.feature === "device-commands"\) \{\s*providerId = "openai";\s*modelId = "gpt-6-luna";/);
});

test("Dictation waits for the user's explicit Transcribe tap instead of auto-charging", async () => {
  const app = await read("../../app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt");
  const worker = await read("../src/index.js");
  assert.doesNotMatch(app, /LaunchedEffect\(dictationReadyAudio\)[\s\S]{0,180}?transcribeDictation\(\)/);
  assert.match(app, /Button\(onClick = \{ transcribeDictation\(\) \}/);
  assert.match(worker, /activeGenerationRule\("speech\.transcribe"\)/);
  assert.match(worker, /chargeCredits\(user\.uid, chargeAmount, "dictation", user\)/);
});

test("Live voice lets Realtime server VAD create replies; transcription stays Smart-mode only", async () => {
  const android = await read("../../app/src/main/java/com/bqsqwad/ai/core/RealtimeVoiceSession.kt");
  const worker = await read("../src/index.js");
  assert.match(android, /put\("create_response", true\)/);
  assert.match(worker, /create_response: true/);
  assert.match(android, /if \(silentTextMode\) \{[\s\S]*?put\("transcription", JSONObject\(\)\.put\("model", "gpt-4o-mini-transcribe"\)\)/);
  assert.match(worker, /heartbeatBody\.smart === true\s*\? await activeGenerationRule\("speech\.transcribe"\)/);
});

test("workspace subscriptions are resolved from their own plan entitlements, not another module's root plan", async () => {
  const legacy = await read("../src/legacy-native.js");
  assert.match(legacy, /firestoreQuery\("plans",\{parent:"entitlements\/"\+user\.uid,limit:100\}\)/);
  assert.match(legacy, /const modulePlans=\(Array\.isArray\(rows\)\?rows:\[\]\)\s*\.filter\(isActive\)/);
  assert.match(legacy, /rootMatchesWorkspace=Boolean\(workspace&&allowed\[workspace\]\?\.has\(rootPlanId\)&&\(!rootModule\|\|rootModule===workspace\)\)/);
});

test("TruthGuard plan cards fall back to the canonical catalog when Firestore overrides are absent", async () => {
  const legacy = await read("../src/legacy-native.js");
  assert.match(legacy, /import \{ COMMERCIAL_CATALOG, mergeCommercialCatalog \} from "\.\/plan-catalog-native\.js"/);
  assert.match(legacy, /const catalog = mergeCommercialCatalog\(saved\?\.catalog \|\| COMMERCIAL_CATALOG\)/);
  assert.match(legacy, /export async function truthguardCatalog\(user,env\)/);
  assert.match(legacy, /section\(\"truthguard\"\)/);
});

test("Live Voice has one actionable Realtime error handler and no stale removed response flag", async () => {
  const android = await read("../../app/src/main/java/com/bqsqwad/ai/core/RealtimeVoiceSession.kt");
  assert.equal((android.match(/"error" -> \{/g) || []).length, 1);
  assert.doesNotMatch(android, /pendingAudioResponse/);
  assert.match(android, /"input_audio_buffer\.speech_stopped" -> \{[\s\S]*?onState\("thinking"\)/);
});

test("Worker text-generation capabilities are pinned to GPT-6 Luna without Gemini fallback", async () => {
  const worker = await read("../src/index.js");
  assert.match(worker, /gpt6TextCapabilities = new Set\(\["chat", "pdf", "vision", "business", "business_ai", "truth_guard", "companion", "companion_checkin", "learning", "learning_studio", "life_matters", "frontier_lab", "personal_intelligence", "data_analyst", "organization_studio", "device_commands"\]\)/);
  assert.match(worker, /providerId: pinToGpt6Luna \? "openai"/);
  assert.match(worker, /modelId: pinToGpt6Luna \? "gpt-6-luna"/);
  assert.match(worker, /fallbackProviderIds: pinToGpt6Luna \? \[\]/);
});

test("Firebase Functions legacy device commands also use GPT-6 Luna", async () => {
  const gateway = await read("../../functions/provider-gateway.js");
  const entry = await read("../../functions/index.js");
  assert.match(gateway, /device_commands: \{ primaryProviderId: "openai", primaryModelId: "gpt-6-luna", fallbackProviderIds: \[\]/);
  assert.match(gateway, /export async function callOpenAIDeviceCommand/);
  assert.match(gateway, /const modelId = "gpt-6-luna"/);
  assert.match(entry, /callOpenAIDeviceCommand\(/);
  assert.doesNotMatch(entry, /callGeminiDeviceCommand\(/);
});

test("published text-chat and device-command model registry entries cannot select Gemini", async () => {
  const registry = await read("../src/model-registry-native.js");
  assert.match(registry, /const OPENAI_ONLY_TEXT_FEATURES = new Set\(\["text-chat", "device-commands"\]\)/);
  assert.match(registry, /"text-chat": new Set\(\["openai"\]\)/);
  assert.match(registry, /"device-commands": new Set\(\["openai"\]\)/);
  assert.match(registry, /isAllowedProviderForFeature\(x\.providerId, x\.feature\)/);
  assert.match(registry, /row\.modelId !== definition\.modelId/);
});

test("legacy Firebase text routes also pin GPT-6 Luna and disable Gemini fallback", async () => {
  const gateway = await read("../../functions/provider-gateway.js");
  assert.match(gateway, /const GPT6_TEXT_CAPABILITIES = new Set/);
  assert.match(gateway, /primaryProviderId: GPT6_TEXT_CAPABILITIES\.has\(capability\) \? "openai"/);
  assert.match(gateway, /fallbackProviderIds: GPT6_TEXT_CAPABILITIES\.has\(capability\) \? \[\]/);
});

test("Life Mathis, Learning Studio, Frontier and Companion honour only verified historical paid plan records", async () => {
  const worker = await read("../src/index.js");
  assert.match(worker, /firestoreQuery\("plans", \{ parent: "entitlements\/" \+ uid, limit: 100 \}\)/);
  assert.match(worker, /life_matters: new Set\(\["lmstandard", "lmultimate"\]\)/);
  assert.match(worker, /frontier_lab: new Set\(\["frontierexplorer", "frontierpro", "frontierenterprise"\]\)/);
  assert.match(worker, /learning_studio: new Set\(\["learnscholar", "learnfamily", "learnschool"\]\)/);
  assert.match(worker, /truth_guard: new Set\(\["tgplus", "tgpro", "tgteam"\]\)/);
  assert.match(worker, /companion: new Set\(\["companionbasic", "companionplus", "companionpremium", "companionultimate"\]\)/);
});

test("Business plans use module-scoped entitlements and canonical catalog fallback", async () => {
  const business = await read("../src/business-native.js");
  assert.match(business, /firestoreQuery\("plans",\{parent:"entitlements\/"\+uid,limit:100\}\)/);
  assert.match(business, /module==="business"/);
  assert.match(business, /mergeCommercialCatalog\(catalog\?\.catalog\|\|COMMERCIAL_CATALOG\)/);
});

test("A verified Play purchase refreshes the plan screen after backend activation", async () => {
  const billing = await read("../../app/src/main/java/com/bqsqwad/ai/core/PlayBillingClient.kt");
  const screen = await read("../../app/src/main/java/com/bqsqwad/ai/ui/ProductCatalogScreen.kt");
  assert.match(billing, /connection\.outputStream\.use[\s\S]*?verifiedBody\.optBoolean\("ok", false\)/);
  assert.match(billing, /PlayPurchaseState\("success", "Purchase verified\. Your access is now active\."/);
  assert.match(screen, /"success" -> load\(\)/);
});

test("Learning AI, TruthGuard and Frontier keep GPT-6 Luna across every subscription tier", async () => {
  const worker = await read("../src/index.js");
  const catalog = await read("../src/plan-catalog-native.js");
  const planIds = [
    "explorer", "learnscholar", "learnfamily", "learnschool",
    "truthguardfree", "tgplus", "tgpro", "tgteam",
    "frontierexplorer", "frontierpro", "frontierenterprise"
  ];
  for (const planId of planIds) {
    assert.ok(catalog.includes('"' + planId + '"'), "missing plan " + planId);
  }

  // Plans control access and limits; they must never select another text model.
  assert.match(worker, /"truth_guard", "companion"[\s\S]*?"learning", "learning_studio"[\s\S]*?"frontier_lab"/);
  assert.match(worker, /modelId: pinToGpt6Luna \? "gpt-6-luna"/);
  assert.match(worker, /modelId: "gpt-6-luna",[\s\S]{0,100}fallbackModels: \{\}/);
});

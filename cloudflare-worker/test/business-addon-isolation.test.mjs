import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { isBusinessAddonMapping, businessAddonPlayWrite, PLAY_TO_WEB_ADDON_ID } from "../src/google-play.js";
import { expireBusinessAddon } from "../src/play-rtdn.js";
import { isPublicCatalogPlan, isValidPlayProductId, businessAddonRowsFromCatalog } from "../src/index.js";
import { COMMERCIAL_CATALOG } from "../src/plan-catalog-native.js";

test("Business add-on Play mappings are recognised from the catalog even without a module field", () => {
  assert.equal(isBusinessAddonMapping({ planId: "bizaoadvmultimodal" }), true);
  assert.equal(isBusinessAddonMapping({ planId: "bizaosupsetup", module: "business-addons" }), true);
  assert.equal(isBusinessAddonMapping({ planId: "companionplus" }), false);
  assert.equal(isBusinessAddonMapping({ planId: "addon_credits_25" }), false);
});

test("a Play add-on purchase writes the shared businessAddons store with the website id", () => {
  const write = businessAddonPlayWrite("u1", { json: JSON.stringify([{ id: "adv_ab_testing", quantity: 1, expiresAt: "2099-01-01T00:00:00.000Z" }]) },
    { planId: "bizaoadvindustrymodule", productType: "subs", amount: 9.99 },
    { expiryTime: "2030-01-01T00:00:00Z", basePlanId: "qty-5", reference: "cyc", now: Date.parse("2029-12-01T00:00:00Z") });
  assert.equal(write.path, "businessAddons/u1");
  const items = JSON.parse(write.data.json);
  assert.equal(items.length, 2);
  const industry = items.find(i => i.id === "adv_industry_module");
  assert.equal(industry.quantity, 5);
  assert.equal(industry.expiresAt, "2030-01-01T00:00:00.000Z");
  assert.equal(industry.source, "google_play");
  assert.equal(PLAY_TO_WEB_ADDON_ID.bizaoadvmultimodal, "adv_multimodal");
});

test("add-on purchases never overwrite the buyer's main plan", async () => {
  const source = await readFile(new URL("../src/google-play.js", import.meta.url), "utf8");
  assert.match(source, /const writes = businessAddon\s*\?/);
  assert.match(source, /if \(!businessAddon && mapping\.productType === "subs" && creditGrant <= 0\)/);
  assert.match(source, /const canonicalEntitlementWrite = businessAddon \? null :/);
  const index = await readFile(new URL("../src/index.js", import.meta.url), "utf8");
  assert.match(index, /business_plan_required_for_addon/);
});

test("RTDN revocation expires only the add-on", async () => {
  const docs = new Map([["businessAddons/u1", { json: JSON.stringify([{ id: "adv_multimodal", expiresAt: "2099-01-01T00:00:00.000Z" }, { id: "adv_proactive", expiresAt: "2099-01-01T00:00:00.000Z" }]) }]]);
  const firestore = { get: async p => docs.get(p), set: async (p, d) => docs.set(p, { ...(docs.get(p) || {}), ...d }) };
  const result = await expireBusinessAddon(firestore, "u1", "bizaoadvmultimodal", Date.parse("2027-01-01T00:00:00Z"));
  assert.equal(result.changed, true);
  const items = JSON.parse(docs.get("businessAddons/u1").json);
  assert.equal(items.find(i => i.id === "adv_multimodal").expiresAt, "2027-01-01T00:00:00.000Z");
  assert.equal(items.find(i => i.id === "adv_proactive").expiresAt, "2099-01-01T00:00:00.000Z");
});

test("public catalog excludes Business add-ons; the workspace screen gets them", () => {
  const rows = Object.values(COMMERCIAL_CATALOG.sections).flat();
  const addons = rows.filter(r => ["business-addon", "business-addons"].includes(String(r.module)));
  assert.ok(addons.length > 0);
  for (const row of addons) assert.equal(isPublicCatalogPlan(row), false, row.id);
  assert.ok(businessAddonRowsFromCatalog(COMMERCIAL_CATALOG).length > 0);
});

test("underscore Play product ids (addon_credits_*) are valid", () => {
  for (const id of ["addon_credits_25", "addon_credits_500", "companionplus", "bizaoadvmultimodal"]) assert.equal(isValidPlayProductId(id), true, id);
  for (const id of ["Bad Id", "UPPER", "a.b"]) assert.equal(isValidPlayProductId(id), false, id);
});

test("Play add-on writes carry an optimistic-concurrency precondition", async () => {
  const { businessAddonPlayWrite } = await import("../src/google-play.js");
  const mapping = { planId: "bizaoadvmultimodal", productType: "subs", module: "business-addons" };
  const fresh = businessAddonPlayWrite("u1", null, mapping, { now: 0 });
  assert.equal(fresh.exists, false);
  const existing = businessAddonPlayWrite("u1", { json: "[]", __updateTime: "2026-01-01T00:00:00.000000Z" }, mapping, { now: 0 });
  assert.equal(existing.updateTime, "2026-01-01T00:00:00.000000Z");
  assert.equal(existing.data.json.includes("adv_multimodal"), true);
});

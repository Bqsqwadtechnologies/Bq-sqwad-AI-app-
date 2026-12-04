import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { PLAN_CATALOG, COMMERCIAL_CATALOG, canonicalPlayProductId, validateCommercialCatalog } from "../plan-catalog.js";

test("canonical plan/product IDs contain no underscores or spaces", () => {
  for (const [group, rows] of Object.entries(PLAN_CATALOG)) {
    if (!Array.isArray(rows)) continue;
    for (const row of rows) {
      if (!Array.isArray(row)) continue;
      const id = String(row[0] || "");
      assert.match(id, /^[a-z0-9-]+$/, group + " contains invalid ID: " + id);
      assert.equal(canonicalPlayProductId(id), id);
    }
  }
});

test("trial is only the canonical 3-day offer and add-ons have no trial", () => {
  assert.equal(PLAN_CATALOG.trialOfferId, "trial-3d");
  assert.equal(PLAN_CATALOG.addOnTrial, false);
});

test("business price-limit blocked annual plans remain Contact Sales", () => {
  assert.equal(PLAN_CATALOG.notes.yearlyBusinessProfessional.includes("Contact Sales"), true);
  assert.equal(PLAN_CATALOG.notes.yearlyBusiness.includes("Contact Sales"), true);
  assert.equal(PLAN_CATALOG.notes.yearlyBusinessEnterprise.includes("Contact Sales"), true);
});


test("complete canonical catalog validates and has no underscore commercial IDs", () => {
  const result = validateCommercialCatalog(COMMERCIAL_CATALOG);
  assert.equal(result.ok, true);
  assert.ok(result.planCount > 0);
  assert.ok(result.productCount > 0);
  for (const rows of Object.values(COMMERCIAL_CATALOG.sections)) {
    for (const item of rows) {
      assert.match(item.id, /^[a-z0-9-]+$/);
      assert.equal(item.id.includes("_"), false);
      if (item.productId) assert.equal(String(item.productId).includes("_"), false);
      for (const tier of item.quantityTiers || []) assert.match(String(tier.tierId), /^[a-z0-9-]+$/);
    }
  }
});

test("business add-ons are admin-managed and the canonical fallback is explicit", async () => {
  assert.deepEqual(COMMERCIAL_CATALOG.sections.businessAddOns, []);
  const source = await readFile(new URL("../business-phases.js", import.meta.url), "utf8");
  assert.match(source, /collection\("addOns"\)\.where\("enabled", "==", true\)/);
  assert.match(source, /const fallback = COMMERCIAL_CATALOG\.sections\.businessAddOns \|\| \[\]/);
  assert.match(source, /configured\.empty \? fallback : configured\.docs\.map/);
});

test("credit subscriptions use internal credit IDs with a monthly-only base plan", () => {
  const credits = COMMERCIAL_CATALOG.sections.credits;
  assert.deepEqual(
    credits.map(x => x.id),
    ["credit100", "credit250", "credit500", "credit1000"]
  );
  for (const row of credits) {
    assert.equal(row.productId, row.id);
    assert.deepEqual(row.basePlans, ["monthly"]);
    assert.deepEqual(row.billingPeriods, ["monthly"]);
    assert.equal(row.price.yearly, undefined);
    assert.equal(row.productType, "subs");
    assert.equal(row.recurring, true);
    assert.match(row.entitlements[0], /^credit:(100|250|500|1000)$/);
  }
});

test("Business plans match the canonical Play/website payment channels", () => {
  const plans = COMMERCIAL_CATALOG.sections.business;
  assert.ok(plans.length >= 7);
  const expectedPlayEligible = new Map([
    ["bizstarter", true],
    ["bizbasic", true],
    ["bizstandard", true],
    ["bizprofessional", false],
    ["bizbusiness", true],
    ["bizenterprise", true],
    ["businessenterprise", false]
  ]);
  for (const plan of plans) {
    assert.equal(plan.module, "business");
    assert.equal(plan.playEligible, expectedPlayEligible.get(plan.id), plan.id + " has unexpected Play eligibility");
    if (plan.id === "bizprofessional" || plan.id === "businessenterprise") {
      assert.equal(plan.paymentChannel, plan.id === "businessenterprise" ? "contact_sales" : "website");
    }
    assert.ok(Array.isArray(plan.features) && plan.features.length > 0, plan.id + " needs feature entitlements");
    assert.ok(plan.limits && typeof plan.limits === "object", plan.id + " needs limits");
  }
});

test("Business add-ons are not exposed as native Play products", () => {
  for (const addon of COMMERCIAL_CATALOG.sections.businessAddOns) {
    assert.equal(addon.playEligible, false, addon.id + " must remain website-managed");
  }
});


test("Only Business AI and credits sell plans; retired consumer sections are empty", () => {
  for (const section of ["companion", "learning", "truthGuard", "lifeMathis", "frontier"]) {
    assert.deepEqual(COMMERCIAL_CATALOG.sections[section], [], section + " must not sell plans");
  }
  const modules = new Set(Object.values(COMMERCIAL_CATALOG.sections).flat().map(x => x.module));
  for (const module of modules) assert.ok(["business", "business-addons", "credits"].includes(module), module);
});

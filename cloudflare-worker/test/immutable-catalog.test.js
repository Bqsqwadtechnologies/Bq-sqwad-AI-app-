import test from "node:test";
import assert from "node:assert/strict";
import { COMMERCIAL_CATALOG, canonicalPlayMappings, validateCommercialCatalog } from "../src/plan-catalog-native.js";

// These IDs are externally configured in Play Console and must never be renamed
// as part of a pricing/catalog refactor.
test("Google Play credit subscription IDs and amounts remain immutable", () => {
  const rows = COMMERCIAL_CATALOG.sections.credits.filter(x => x.productType === "subs");
  assert.deepEqual(rows.map(x => [x.id, x.productId, x.entitlements]), [
    ["credit100", "credit100", ["credit:100"]],
    ["credit250", "credit250", ["credit:250"]],
    ["credit500", "credit500", ["credit:500"]],
    ["credit1000", "credit1000", ["credit:1000"]],
  ]);
  assert.deepEqual(rows.map(x => x.price.monthly), [11.99, 24.99, 44.99, 79.99]);
  // Yearly = monthly x 12 x 0.83. Weekly is no longer sold.
  assert.deepEqual(rows.map(x => x.price.yearly), [119.42, 248.9, 448.1, 796.7]);
  assert.ok(rows.every(x => !x.billingPeriods.includes("weekly") && !x.basePlans.includes("weekly")));
  assert.deepEqual(rows.map(x => x.basePlans), [
    ["monthly", "yearly"],
    ["monthly", "yearly"],
    ["monthly", "yearly"],
    ["monthly", "yearly"],
  ]);
});

test("canonical Play mappings match existing credit plans and one-time offers", () => {
  const mappings = canonicalPlayMappings();
  const creditRows = mappings.filter(x => ["credit100", "credit250", "credit500", "credit1000"].includes(x.productId));
  assert.deepEqual(
    creditRows.map(x => `${x.productId}:${x.basePlanId}`).sort(),
    [
      "credit100:monthly", "credit100:yearly",
      "credit250:monthly", "credit250:yearly",
      "credit500:monthly", "credit500:yearly",
      "credit1000:monthly", "credit1000:yearly",
    ].sort()
  );

  const creditOffers = mappings.filter(x => x.productId.startsWith("creditaddon"));
  assert.deepEqual(
    creditOffers.map(x => [x.productId, x.creditGrant, x.productType, x.basePlanId]).sort((a, b) => a[0].localeCompare(b[0])),
    [
      ["creditaddon25", 25, "inapp", null],
      ["creditaddon50", 50, "inapp", null],
      ["creditaddon100", 100, "inapp", null],
      ["creditaddon200", 200, "inapp", null],
      ["creditaddon500", 500, "inapp", null],
    ].sort((a, b) => a[0].localeCompare(b[0]))
  );

  const businessOneTime = mappings.filter(x => ["bizaosupmigration", "bizaosupsetup", "bizaosupdomain"].includes(x.productId));
  assert.equal(businessOneTime.length, 3);
  assert.ok(businessOneTime.every(x => x.productType === "inapp" && x.basePlanId === null));

  assert.ok(!mappings.some(x => x.productId === "companionbasic" && x.basePlanId === "yearly"));
  assert.ok(mappings.some(x => x.productId === "companionbasic" && x.basePlanId === "monthly"));

  const yearlyCreditMappings = mappings.filter(x =>
    ["credit100", "credit250", "credit500", "credit1000"].includes(x.productId) &&
    x.basePlanId === "yearly"
  );
  assert.equal(yearlyCreditMappings.length, 4);
  assert.ok(yearlyCreditMappings.every(x => x.billingPeriod === "yearly"));
  assert.deepEqual(yearlyCreditMappings.map(x => x.creditGrant), [1200, 3000, 6000, 12000]);
  assert.ok(!mappings.some(x => x.basePlanId === "weekly" || x.basePlanId === "weakly"));

  assert.ok(!mappings.some(x => ["frontierexplorer", "frontierpro", "frontierenterprise"].includes(x.productId)));
  assert.ok(!mappings.some(x => ["bizaoextraassistant", "bizaoteamuser"].includes(x.productId)));

  assert.equal(validateCommercialCatalog(COMMERCIAL_CATALOG).ok, true);
});

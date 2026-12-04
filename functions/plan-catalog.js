// BQ Sqwad AI canonical commercial catalog.
// This file is the single code-defined fallback catalog. Firestore admin configuration may override it.
// Commercial IDs intentionally contain no underscores or spaces.

export const PLAN_CATALOG_VERSION = 4;

// Credit subscriptions are monthly only (auto-renewing). Business AI keeps monthly and yearly.
// Pricing rule (yearly plans): yearly price = monthly price x 12 x 0.83, rounded to the cent.
// Google Play caps one product at US$999.99, so yearly plans above that stay website / Contact Sales.
// Companion Basic sells yearly on the "v2-yearly" base plan: the original "yearly" base plan in
// Play Console was created with a monthly billing period and must stay deactivated.

const plan = (module, id, name, options = {}) => ({
  module, id, name,
  productId: options.productId ?? id,
  productType: options.productType ?? "subs",
  recurring: options.recurring ?? true,
  billingPeriods: options.billingPeriods ?? ["monthly"],
  basePlans: options.basePlans ?? options.billingPeriods?.map(p => p === "monthly" ? "monthly" : p === "yearly" ? "yearly" : p) ?? ["monthly"],
  offerId: options.offerId ?? null,
  trialDays: options.trialDays ?? 0,
  trialEligible: options.trialEligible ?? false,
  price: options.price ?? {},
  // Optional admin-configured Naira prices, keyed by billing period. Never derive these from USD.
  priceNgn: options.priceNgn ?? {},
  playEligiblePeriods: options.playEligiblePeriods ?? null,
  proposalPeriods: options.proposalPeriods ?? [],
  priceStatus: options.priceStatus ?? "approved",
  playEligible: options.playEligible ?? false,
  paymentChannel: options.paymentChannel ?? (options.playEligible ? "play" : (options.contactSales ? "contact_sales" : "website")),
  popular: options.popular ?? false,
  contactSales: options.contactSales ?? false,
  active: options.active ?? true,
  limits: options.limits ?? {},
  features: options.features ?? [],
  entitlements: options.entitlements ?? [],
  countryAvailability: options.countryAvailability ?? { mode: "all", countries: [] },
  gracePeriodDays: options.gracePeriodDays ?? 7,
  accountHold: options.accountHold ?? "google-play-automatic",
  resubscribe: options.resubscribe ?? "allow",
  planChange: options.planChange ?? "charge-next-billing-date",
  localizedPlayPrice: options.localizedPlayPrice ?? "play-authoritative",
  currency: options.currency ?? "USD",
  tierId: options.tierId ?? null,
  quantityTiers: options.quantityTiers ?? [],
  addOnQuantityRules: options.addOnQuantityRules ?? null,
  includedAddOns: options.includedAddOns ?? [],
  configurationNotes: options.configurationNotes ?? []
});

const businessPlans = [
  plan("business","bizstarter","Business Starter",{productId:"bizstarter",billingPeriods:["monthly","yearly"],basePlans:["monthly","yearly"],offerId:"trial-3d",trialDays:3,trialEligible:true,paymentChannel:"play",playEligible:true,price:{monthly:29.99,yearly:298.70},limits:{assistants:2,teamMembers:5,aiMessagesPerMonth:25000,storageGb:20},features:["AI Chat","File Upload","Knowledge Base","Website Chat Widget","Email Support","Analytics Dashboard","Basic API","Organised Knowledge Vault","FAQ Knowledge Base","AI Business Plan Builder","Resolution Transparency Dashboard","Usage Forecasting","One-Click Multi-Channel Deploy","Custom AI Training"]}),
  plan("business","bizbasic","Business Basic",{productId:"bizbasic",billingPeriods:["monthly","yearly"],basePlans:["monthly","yearly"],offerId:"trial-3d",trialDays:3,trialEligible:true,paymentChannel:"play",playEligible:true,price:{monthly:59.99,yearly:597.50},limits:{assistants:4,teamMembers:10,aiMessagesPerMonth:60000,storageGb:50},features:["Everything in Business Starter","Knowledge Vault","FAQ Knowledge Base","AI Business Plan Builder","Email Support"]}),
  plan("business","bizstandard","Business Standard",{productId:"bizstandard",billingPeriods:["monthly","yearly"],basePlans:["monthly","yearly"],offerId:"trial-3d",trialDays:3,trialEligible:true,paymentChannel:"play",playEligible:true,price:{monthly:99.99,yearly:995.90},limits:{assistants:6,teamMembers:15,aiMessagesPerMonth:100000,storageGb:75},features:["Everything in Business Basic","Instagram","Telegram","Business Email","CRM","Lead Capture","Appointment Booking","Advanced Analytics","REST API"]}),
  plan("business","bizprofessional","Business Professional",{productId:"bizprofessional",billingPeriods:["monthly","yearly"],basePlans:["monthly","yearly"],offerId:"trial-3d",trialDays:3,trialEligible:true,paymentChannel:"website",popular:true,playEligible:false,playEligiblePeriods:["monthly"],price:{monthly:179.99,yearly:1792.70},limits:{assistants:10,teamMembers:25,aiMessagesPerMonth:150000,storageGb:100},features:["Everything in Business Standard","Live Chat","WhatsApp Business","YouTube","LinkedIn","Google Business Profile","Discord","SMS","Business Email Integration","CRM Integration","Shared Inbox","Team Roles/Permissions","AI Workflow Automation","Custom Branding","Priority Support","REST API","Webhooks"],configurationNotes:["Yearly Business billing is website-managed and may be configured as Contact Sales."]}),
  plan("business","bizbusiness","Business",{productId:"bizbusiness",billingPeriods:["monthly","yearly"],basePlans:["monthly","yearly"],offerId:"trial-3d",trialDays:3,trialEligible:true,paymentChannel:"play",playEligible:true,playEligiblePeriods:["monthly"],price:{monthly:299.99,yearly:2987.90},limits:{assistants:30,teamMembers:100,aiMessagesPerMonth:750000,storageGb:500},features:["Everything in Business Professional","Voice AI","OCR Document Reading","PDF Analysis","Image Understanding","Calendar Integration","Google Workspace","Microsoft 365","Slack","Advanced Analytics","Multi-language Support","AI Memory","SSO Login","Audit Logs","99.9% SLA"],configurationNotes:["Yearly price is Contact Sales until the higher applicable Play price limit is available."]}),
  plan("business","bizenterprise","Business Enterprise",{productId:"bizenterprise",billingPeriods:["monthly","yearly"],basePlans:["monthly","yearly"],offerId:"trial-3d",trialDays:3,trialEligible:true,paymentChannel:"play",playEligible:true,playEligiblePeriods:["monthly"],price:{monthly:599.99,yearly:5975.90},limits:{assistants:"unlimited under fair use",teamMembers:"unlimited under fair use",aiMessagesPerMonth:"unlimited under fair use",storageTb:5},features:["Everything in Business","Omnichannel AI","Call Center AI","Phone AI","Airline Booking","Banking","Insurance","Healthcare","Hotel","ERP","CRM","API Integration","AI Voice Calls","AI Video Calls","Live Translation","TikTok","X","AI Agent Builder","Multi-Department AI","White Label","Dedicated Account Manager","24/7 Premium Support","Priority Infrastructure"],configurationNotes:["Yearly price is Contact Sales until the higher applicable Play price limit is available."]}),
  plan("business","businessenterprise","Business Ultimate",{productId:null,productType:"custom",recurring:false,billingPeriods:["custom"],basePlans:[],price:{custom:"CONTACT"},playEligible:false,contactSales:true,limits:{everything:"unlimited"},features:["Unlimited Everything","Custom AI Model Deployment","Private Cloud","On-Premise","Zero Data Retention Option","Dedicated GPU Infrastructure","Enterprise Security","SOC 2 Ready","GDPR Support","ISO 27001 Ready","HIPAA Ready Architecture","Custom Integrations","Salesforce","SAP","Oracle","Microsoft Dynamics","ServiceNow","Airline Reservation Systems","Banking Core Systems Integration","Dedicated AI Engineers","Dedicated Customer Success Manager","99.99% SLA","24/7 Phone Support","Global Deployment","Custom Contract"]})
];






const creditPlans = [
  plan("credits","credit100","100 Credits",{productId:"credit100",billingPeriods:["monthly"],basePlans:["monthly"],playEligible:true,price:{monthly:11.99},productType:"subs",recurring:true,features:["100 credits per month"],entitlements:["credit:100"],configurationNotes:["Google Play subscription ID is credit100 with one auto-renewing monthly base plan. Credit subscriptions are monthly only."]}),
  plan("credits","credit250","250 Credits",{productId:"credit250",billingPeriods:["monthly"],basePlans:["monthly"],playEligible:true,price:{monthly:24.99},productType:"subs",recurring:true,features:["250 credits per month"],entitlements:["credit:250"],configurationNotes:["Google Play subscription ID is credit250 with one auto-renewing monthly base plan. Credit subscriptions are monthly only."]}),
  plan("credits","credit500","500 Credits",{productId:"credit500",billingPeriods:["monthly"],basePlans:["monthly"],playEligible:true,price:{monthly:44.99},productType:"subs",recurring:true,features:["500 credits per month"],entitlements:["credit:500"],configurationNotes:["Google Play subscription ID is credit500 with one auto-renewing monthly base plan. Credit subscriptions are monthly only."]}),
  plan("credits","credit1000","1,000 Credits",{productId:"credit1000",billingPeriods:["monthly"],basePlans:["monthly"],playEligible:true,price:{monthly:79.99},productType:"subs",recurring:true,features:["1,000 credits per month"],entitlements:["credit:1000"],configurationNotes:["Google Play subscription ID is credit1000 with one auto-renewing monthly base plan. Credit subscriptions are monthly only."]})
];

export const COMMERCIAL_CATALOG = {
  version: PLAN_CATALOG_VERSION,
  currency: "USD",
  contactSalesEmail: "hello@bqsqwadai.com",
  globalRules: {
    trial: {offerId:"trial-3d",durationDays:3,appliesTo:"eligible auto-renewing subscription base plans only"},
    addOnTrial: false,
    gracePeriodDays: 7,
    accountHold: "google-play-automatic",
    resubscribe: "allow",
    planChange: "charge-next-billing-date",
    localizedPlayPrice: "Google Play authoritative at checkout",
    countryAvailability: {mode:"all",countries:[]},
    internalIdsHiddenFromUsers: true,
    noUnderscoresInCommercialIds: true,
    secretHandling: "server-only"
  },
  sections: {
    business: businessPlans,
    // Business add-ons are admin-managed in Firestore. Keep an explicit empty
    // canonical fallback so callers and validators have a stable section.
    businessAddOns: [],
    // Companion, Learning, TruthGuard, Life Mathis and Frontier no longer
    // sell plans: they run on the shared credit balance. Empty sections are
    // kept so existing readers get a stable shape.
    companion: [],
    learning: [],
    truthGuard: [],
    lifeMathis: [],
    frontier: [],
    credits: creditPlans
  }
};

// Legacy compact shape retained for existing callers/tests; values are derived from the canonical objects above.
export const PLAN_CATALOG = Object.fromEntries(Object.entries(COMMERCIAL_CATALOG.sections).map(([section, rows]) => [
  section,
  rows.map(p => [p.id, p.name, p.price?.monthly ?? p.price?.free ?? null, p.price?.yearly ?? null, p.features || [], p.limits || {}])
]));
PLAN_CATALOG.trialOfferId = "trial-3d";
PLAN_CATALOG.addOnTrial = false;
PLAN_CATALOG.basePlanIds = ["monthly","yearly"];
PLAN_CATALOG.contactSalesEmail = COMMERCIAL_CATALOG.contactSalesEmail;
PLAN_CATALOG.notes = {
  yearlyBusinessProfessional:"Business Professional yearly is Contact Sales until the higher applicable Play price limit is available.",
  yearlyBusiness:"Business yearly is Contact Sales until the higher applicable Play price limit is available.",
  yearlyBusinessEnterprise:"Business Enterprise yearly is Contact Sales until the higher applicable Play price limit is available."
};

// Exact Google Play product IDs are preserved. Underscores are valid Play IDs
// (for example addon_credits_25) and are never stripped. Historical IDs are
// resolved only through this explicit alias map.
export const LEGACY_PLAY_PRODUCT_ALIASES = Object.freeze({
  creditaddon25: "addon_credits_25",
  creditaddon50: "addon_credits_50",
  creditaddon100: "addon_credits_100",
  creditaddon200: "addon_credits_200",
  creditaddon500: "addon_credits_500"
});
export function canonicalPlayProductId(id) {
  const exact = String(id || "").trim();
  return exact;
}
export function playProductAliases(id) {
  const exact = canonicalPlayProductId(id);
  const out = new Set([exact]);
  for (const [legacy, current] of Object.entries(LEGACY_PLAY_PRODUCT_ALIASES)) {
    if (exact === legacy) out.add(current);
    if (exact === current) out.add(legacy);
  }
  return [...out].filter(Boolean);
}

export function validateCommercialCatalog(catalog = COMMERCIAL_CATALOG) {
  const ids = [];
  const products = [];
  for (const rows of Object.values(catalog.sections || {})) {
    for (const item of rows || []) {
      const id = String(item.id || "");
      if (!id || !/^[a-z0-9-]+$/.test(id)) throw new Error("invalid_commercial_id:" + id);
      if (ids.includes(id)) throw new Error("duplicate_commercial_id:" + id);
      ids.push(id);
      if (item.productId) {
        if (!/^[a-z0-9-]+$/.test(String(item.productId))) throw new Error("invalid_product_id:" + item.productId);
        if (String(item.productId).includes("_")) throw new Error("underscore_product_id:" + item.productId);
        products.push(String(item.productId));
      }
      if (item.productType === "subs" && item.playEligible && (item.billingPeriods || []).includes("yearly")) {
        if (!(item.basePlans || []).some(base => base === "yearly" || String(base).endsWith("-yearly"))) {
          throw new Error("yearly_base_plan_required:" + id);
        }
      }
      for (const tier of item.quantityTiers || []) {
        if (!/^[a-z0-9-]+$/.test(String(tier.tierId || ""))) throw new Error("invalid_tier_id:" + tier.tierId);
      }
    }
  }
  return {ok:true,version:catalog.version,planCount:ids.length,productCount:products.length};
}

validateCommercialCatalog();

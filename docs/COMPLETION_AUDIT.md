# COMPLETION_AUDIT

## Phase 1 DictationState mapping — apply status

A verified 18-hunk patch exists in the agent workspace and applies cleanly to current `main` `BQSqwadApp.kt`.

The `docs/phase1-dictation-state.patch` file on GitHub may still be a few dozen bytes short of the verified local patch (apply can fail with "corrupt patch at line 241").

**Do not commit a partial migration.**

### How to finish Phase 1 shell mapping

Option A — agent provides complete patch in chat (ask for "paste full clean patch").

Option B — local machine with the verified patch file:

```bash
git fetch origin && git checkout main && git pull
# Place the verified 15784-byte patch as docs/phase1-dictation-state.patch
git apply --check docs/phase1-dictation-state.patch
git apply docs/phase1-dictation-state.patch
git add app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt
git commit -m "feat(android): Phase 1 map BQSqwadApp dictation onto DictationState"
git push origin main
```

After apply, confirm: `rg "var dictationState by remember" app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt`
And no: `rg "dictationRecording = true" app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt`

## Phase 0 — DONE in source (not live-verified)
## Phase 1 helpers / Teams / theme System default — DONE
## Phase 1 BQSqwadApp DictationState wiring — WAITING on clean full patch apply
## Phase 2 coverage — NOT fully complete
## Phase 3–5 — prior main work remains
## Phase 7 — builds/tests/QA NOT RUN

## Theme
- Default `system` (white surfaces when device is light). ThemeOncePicker recommends System.


## PDF Exact-Code Fix Prompt — Phase 1 Android white theme

- **DONE — not build-verified:** `ui/theme/Theme.kt` defaults to `light`; unknown/empty theme values resolve to White; explicit `system` and `ocean` retain system-dark behavior; status and navigation bars follow the active palette.
- **DONE — not build-verified:** `res/values/styles.xml` uses a light launch parent and white window/status/navigation backgrounds to prevent the dark launch flash.
- **DONE — not build-verified:** `MainActivity.onCreate` performs the one-time `white_default_v1` migration before Compose starts, respecting `bq_device_prefs.theme_chosen`.
- **DONE — not build-verified:** `BQSqwadApp.kt` uses Light as the settings default, marks explicit settings/onboarding theme choices, and places `light` first in the Appearance modes while retaining System and Dark.
- **DONE — not build-verified:** `OnboardingContract.kt` and `OnboardingSurveyScreen.kt` default to `light`.
- **DONE — reference scan only:** removed `ui/chat/ThemeOncePicker.kt`; repository code search found its helper/function names only in that file.
- **NOT RUN:** Android Gradle build, unit tests, emulator first-launch/status-bar checks. Owner to run these locally.
- **NOT CHANGED:** optional Phase 1.7 `bubbleAi` color adjustment; no visual evidence was available to justify changing call sites.


## Verification update — Android Phase 1

- GitHub Actions run [41492274141](https://github.com/Bqsqwadtechnologies/Bq-sqwad-AI-app-/actions/runs/41492274141) executed `:app:testDebugUnitTest :app:assembleDebug` against commit `fd94b737b3e666f72bb780dd43c0be6576b57267`.
- **FAILED at Kotlin compilation**; this is not a passing build. Compiler output includes: `DictationState.kt:23` needsCredits hides supertype member; `BQSqwadApp.kt:3651,3671,3672,3702` unresolved `ChatMessage.attachmentNames` (and dependent `put`); `BQSqwadApp.kt:4754,4772,4790,4808` missing exhaustive `TASKS` branches; `MyTasksWorkspace.kt:10` inaccessible RowColumnParentData.weight.
- These failures prevent claiming Phase 1 build verification. The workflow stopped before the remaining checks.


## PDF Exact-Code Fix Prompt — Android compile repair

- **DONE — source repaired, build pending:** `core/DictationState.kt` renames the `Failed` constructor flag to `requiresCredits`, preserving the base `needsCredits` computed property without a JVM/Kotlin member clash.
- **DONE — source repaired, build pending:** `ui/BQSqwadApp.kt` derives `ChatMessage.attachmentNames` from `attachments`, restoring TXT/JSON/CSV export references without duplicating stored attachment state.
- **DONE — source repaired, build pending:** `ui/BQSqwadApp.kt` adds explicit `Workspace.TASKS` branches to `featureLongDescription`, `featureHowItWorks`, `featurePermissions`, and `featurePrivacyHeading`.
- **DONE — source repaired, build pending:** `ui/MyTasksWorkspace.kt` removes the inaccessible `androidx.compose.foundation.layout.weight` import; `weight` resolves from the enclosing `RowScope`.
- **NOT VERIFIED:** Android compilation/tests are awaiting the existing GitHub Actions run for the repair commits.

## PDF Phase 3 — Firebase rules ownership and storage alignment

- **DONE — source aligned:** APP `firestore.rules` remains the sole deployed Firestore rules source. WEB `firebase.json` continues to deploy only `storage.rules`; no Firestore deploy target was added.
- **DONE — source aligned:** WEB `firestore.rules` is explicitly marked NOT DEPLOYED from the website repo and identifies APP `firestore.rules` as owner.
- **DONE — source aligned:** APP and WEB `storage.rules` now both include explicit deny rules for `/vault/**` and `/vaultIndex/**`; the final catch-all deny remains last in WEB rules.
- **NOT VERIFIED:** Firebase rules deployment/simulator checks have not yet been completed.

## PDF Phase 4 — Worker unwired modules

- **DONE — source:** `presence-route.js` is redundant because `/presence/ping` is implemented inline in `src/index.js` using `writePresence` from `presence-usage-native.js`; the redundant module is removed.
- **DONE — source:** `composio-tools-native.js` is redundant and its placeholder execution path is not used; `src/index.js` already implements authenticated Composio sessions, permission checks and execution. The duplicate module is removed.
- **NOT WIRED:** `business-tool-catalog.js` has no call site in the Worker request path; kept in place and not imported speculatively, as required by the prompt.
- **NOT VERIFIED:** Worker `npm test` is pending; run not available from the repository's existing workflow configuration.

## PDF Phase 5 — Live task timer events

- **DONE — source implemented, build pending:** Worker `/ai/stream` emits `taskStarted`, real `phase` updates for streaming and usage settlement, and `taskEnded` on success, failure and request abort; abort cancels the upstream reader and reverses the reservation.
- **DONE — source implemented, build pending:** Android `ChatApiClient` parses named SSE events; Main Chat stores the server `startedAt`, updates elapsed time once per second without resetting on recomposition, and displays `label · mm:ss`.
- **NOT VERIFIED:** Android/Worker automated checks are pending in GitHub Actions.

## PDF Phase 6 — Single-token pricing

- **DONE — source implemented, build pending:** Website shared helpers `creditsPerToken`, `cachedInputCreditsPerToken`, and `outputCreditsPerToken` normalize canonical per-token customer rates and legacy per-1k Firestore records.
- **DONE — source implemented, build pending:** Admin pricing writes canonical per-token fields; the server validates all three rates, preserves legacy input compatibility, and normalizes records. Website chat preflight and settlement consume the normalized values.
- **DONE — source implemented, build pending:** Worker `token-billing-native.js` reads canonical per-token customer rates first and converts legacy per-1k fields only as fallback. Provider USD per-token/per-million values remain internal cost telemetry.
- **DONE — test sources updated:** Both billing vector JSON files now express token prices per single token; vector and legacy-compatibility test cases were updated.
- **NOT VERIFIED:** Website tests/build and Worker tests await CI access; no website build has run because the shared verification workflow's website token receives HTTP 403.

## PDF Phase 7 — Website-only routes

- **NOT APPLICABLE TO ANDROID:** `verify.$token.tsx` and `/docs/business-ai/integration` are website TanStack Start routes. Android does not duplicate these routes; the app continues to use the configured business official-link handoff.

## PDF Phase 8 — Android admin UI inventory and website mapping (final phase)

| Android screen | Website admin equivalent | Mapping status |
|---|---|---|
| `AdminAppEditorPanel.kt` | `AdminAppConfig.tsx` | MAPPED |
| `AdminAuthBackgroundVideoPanel.kt` | `AdminAuthMedia.tsx` | MAPPED |
| `AdminContactSalesScreen.kt` | `AdminSalesRouting.tsx` | MAPPED |
| `AdminControlSurface.kt` | `AdminOverview.tsx` + `AdminStudio.tsx` | MAPPED |
| `AdminFeatureTestLab.kt` | `AdminTestCenter.tsx` + `AdminAiAgentLab.tsx` | MAPPED |
| `AdminFeedbackPanel.kt` | `AdminSupportInbox.tsx` | MAPPED |
| `AdminFileBoxRetentionPanel.kt` | `AdminFileBoxRetention.tsx` | MAPPED |
| `AdminLivePricingScreen.kt` | `AdminGenerationPricing.tsx` + `AdminTokenPricing.tsx` | MAPPED |
| `AdminModelManagement.kt` | `AdminAiProviders.tsx` + `AdminAssistant.tsx` | MAPPED |
| `AdminMonthlyFeedbackCampaign.kt` | `AdminMonthlyFeedback.tsx` | MAPPED |
| `AdminOperationsPanel.kt` | `AdminMonitoring.tsx` + `AdminIncidents.tsx` | MAPPED |
| `AdminOrganizationTestPanel.kt` | `AdminPlanTest.tsx` | MAPPED |
| `AdminPlanCatalogScreen.kt` | `AdminOrganizationPlans.tsx` | MAPPED |
| `AdminProviderSecretsScreen.kt` | `AdminAiProviders.tsx` + `AdminVideoProviders.tsx` | MAPPED |
| `AdminRuntimeScreen.kt` | `AdminStudio.tsx` + `AdminAppConfig.tsx` | MAPPED |
| `AdminSecurityScreen.kt` | `AdminSecurity.tsx` + `AdminVerification.tsx` | MAPPED |
| `AdminTrainingLibraryPanel.kt` | `AdminTrainingStorage.tsx` + `AdminLearningStudio.tsx` | MAPPED |
| `AdminWorkspaceScopeScreen.kt` | `AdminRoles.tsx` + `AdminTeams.tsx` | MAPPED |

- `BQSqwadApp.kt` contains **zero references** to the 18 listed screen names; there are no admin drawer/navigation entry points there to remove. The 18 UI screen files are not imported by the active app navigation. `Admin*Client.kt` and configuration readers remain untouched.
- Website `/admin` now runs `verifyAdminRouteAccess` server-side through `requirePermission()` before rendering the control center. `/admin/login` remains public by design; every privileged admin server function retains its own permission check.
- **Build gate:** `assembleDebug` completed and packaged the debug APK in run `41494815972`; unit tests had one failing `NoInfrastructureNamesInUserCopyTest` assertion. Admin UI files are being removed only after the entry-point audit; a fresh rebuild/test is required after deletion.

- **DONE — source changed, rebuild pending:** Removed the 18 listed Android `ui/Admin*.kt` screen files after confirming they had no active `BQSqwadApp.kt` entry points. Kept the core `Admin*Client.kt` and configuration-reading code. No `.github/` workflow files were changed.
- **DONE — source changed, not build-verified:** `src/routes/admin.tsx` now gates the dashboard through `AdminRouteGate` → `verifyAdminRouteAccess` → server-side `requirePermission()`. `src/routes/admin.login.tsx` remains public as the login route; privileged actions continue to require their own server permissions.
- **NOT VERIFIED:** Rebuild and unit tests after deleting the Android screens are queued in GitHub Actions. Website build remains blocked because `BQ_WEBSITE_REPO_TOKEN` receives HTTP 403.

- **DONE — source corrected after first rebuild:** Removed the remaining `Workspace.ADMIN` enum value, `AdminOnlyWorkspace`, all `AdminControlCenter` call sites, the Settings admin-dashboard callback, and the app's admin-access polling/diagnostic affordances. Cached admin/test-mode flags are ignored. The app retains non-UI configuration readers; all administrative controls remain website-only.
- **NOT VERIFIED:** The first post-deletion rebuild exposed three remaining `AdminControlCenter` references; those references and the Android admin workspace entry points are now removed. A fresh build/test run is pending.

- **Latest verification status:** The admin-workspace removal exposed a malformed sign-in dialog scope in `BQSqwadApp.kt`; the missing `Column` closure has been restored. Existing GitHub Actions run `41497742615` is currently queued/running the fresh Android unit-test and debug-build check. Do not mark Android verified until this run completes successfully.

## Phase 8 — Android admin ownership and release verification

- **DONE:** Removed the 18 Android admin UI screen files and removed the remaining Admin workspace enum, navigation, settings callback, dashboard renderer, polling and cached-admin affordances from the Android app. Android retains only non-UI configuration clients needed by normal app operation.
- **DONE — debug build and unit tests passed:** GitHub Actions run `41500248632`, step `Run Android unit tests and debug build`, passed for commit `dada5fd6890ace181c574dc3eb28b0ea004fce85`.
- **DONE — signed release outputs verified:** Existing signed release workflow run `41500248746` completed successfully for the same Android source commit. Both APK and AAB build steps, signature verification and artifact uploads passed.
- **NOTE:** Later commits in this phase changed only website code and Worker test files; no Android source changed after the verified Android commit.

## Release 1.0.23 (versionCode 24) — Google Play Rejection Resolution

### Summary of Changes Completed
1. **Version Bump (Step 1)**:
   - Bumped `versionCode` to 24 and `versionName` to "1.0.23" in `app/build.gradle.kts`.
2. **Weekly Credits Removal from Catalogs (Step 2)**:
   - Updated `cloudflare-worker/src/plan-catalog-native.js` credit subscription rows (`credit100`, `credit250`, `credit500`, `credit1000`) to remove weekly/weakly base plans and pricing, retaining only `monthly` (and `yearly` for 500/1000).
   - Updated `functions/plan-catalog.js` lines 90-93 to align credit plans with monthly/yearly base plans.
   - Updated `functions/test/plan-catalog.test.js` to assert credit plans contain monthly (and yearly) base plans without weekly.
3. **Worker Weekly Filtering & Stored Override Guard (Step 3)**:
   - In `cloudflare-worker/src/index.js`, added helpers `isWeeklyId`, `isWeeklyPlayProduct`, and `stripWeeklyFromCatalog` to ensure even stored Firestore catalog overrides or products never emit weekly entries.
   - Preserved `subscriptionPeriodFromBasePlan` in `google-play.js` for existing subscribers.
4. **App Weekly Options Removal (Step 4)**:
   - In `ProductCatalogScreen.kt`, updated `parseCatalog` to filter out any products with billingPeriod "weekly" or regex `week|weak` in basePlanId.
   - Updated `supportedPeriods` to exclude "weekly".
5. **Removed External Purchase Steering & Dead Buttons (Step 5)**:
   - In `ProductCatalogScreen.kt`, replaced the "Buy credits on website" / "Subscribe on website" buttons and external link navigation with informational text using `purchaseBlockReason` ("This option isn't available in the app right now.") in compliance with Google Play Payments policy.
6. **Replaced "Google Pay" Customer-Facing Strings (Step 6)**:
   - In `ProductCatalogScreen.kt`, replaced all instances of "Google Pay" with generic, store-neutral copy ("Purchases are available when you're back online.", "Your subscription", "Continue", etc.). Confirmed 0 remaining matches for "Google Pay" in `ProductCatalogScreen.kt`.
7. **Checkout Preflight Re-query & Store-Install Guard (Step 7)**:
   - In `PlayBillingClient.kt`, added `isInstalledFromStore()` to check for `com.android.vending` install source, preventing non-store builds from opening broken Play billing dialogs.
   - Added `refreshProductThen(productId, productType, onDone)` to re-query fresh product details and fresh offer tokens immediately prior to purchase, preventing stale offer token errors.
   - In `ProductCatalogScreen.kt`, integrated `billing?.isInstalledFromStore()` guard into `canPurchase` and `purchaseBlockReason`.
   - Updated the purchase click handler to call `refreshProductThen` before launching the purchase flow.

### Verification Status
- **Functions unit tests (`functions/test/plan-catalog.test.js`)**: 10 passed, 0 failed.
- **Weekly / weakly code scan**: `grep -rn -i "weekly\|weakly"` across `app/src/main`, `cloudflare-worker/src/plan-catalog-native.js`, and `functions/plan-catalog.js` confirmed no unexpected occurrences (only organization scheduler, the app filterNot guard, and educational plan feature bullet strings).
- **Version bump**: Verified `versionCode = 24`, `versionName = "1.0.23"` in `app/build.gradle.kts`.
- **Android Gradle build**: Local Android SDK is unavailable in this environment; full compilation and bundle assembly will run via repository GitHub Actions on `main`.

### OWNER ACTIONS (Play Console Manual Steps)
1. **Monetize → Subscriptions**: Ensure `credit100`, `credit250`, `credit500`, and `credit1000` each exist and be **Active**, with base plan **`monthly`** active (and **`yearly`** active for `credit500` and `credit1000`) and available in every country where the app is released (the reviewer used India). The base-plan IDs must match the app exactly: `monthly`, `yearly`.
2. **Deactivate weekly base plans**: **Deactivate** the old weekly base plans (`weakly` / `weekly`) on all four subscriptions in Google Play Console. Do not delete them if anyone already subscribed; deactivating only stops new purchases.
3. **Monetize → In-app products**: `creditaddon25` and `creditaddon50` **Active**.
4. **License Testers**: Add your own account and the reviewer test accounts as **license testers**; install the new build from the internal testing link (not by adb), and complete one test subscription and one one-time purchase before sending for review.
5. **App Access & Submission**: Upload the version code 24 bundle, signed with the same upload key, and in App content → App access give the reviewers sign-in details so they can reach Plans & Credits.
6. **Expected Result**: On a store install the "Continue" button opens the purchase sheet; on a non-store install the screen shows "In-app purchases are only available in the store version of BQ Sqwad AI." and no store error dialog appears.

### Release workflow cleanup
- Removed the unused alternate app-store build lane and restored the Google Play release build as the only Android store release target.

### Business AI, TruthGuard, and Executive Dashboard Integration
- Refactored `BusinessWorkspaceScreen.kt` to integrate a comprehensive business plan entitlement gate, executive overview dashboard with operational metrics and plan capacity add-on monitors, multi-step knowledge training ingestion pipeline, and an interactive step-by-step integration documentation guide.
- Added deep category navigation to `ProductCatalogScreen.kt` so selecting business subscriptions routes directly into the dedicated Business AI plans section (`category="business"`).
- Connected workspace plan navigation in `BQSqwadApp.kt` to select the business category when opening plans from the Business AI workspace.
- Updated Cloudflare Worker training asset finalizer to record structured domain knowledge training metadata upon file verification.

### Feature Reliability & Crash Prevention Audit (TruthGuard, Companion, Life Mathis, Learning Studio, Data Analysis)
1. **Crash Prevention & Null-Safe JSON Parsing**:
   - Replaced unsafe `getJSONObject(i)` calls with `optJSONObject(i)` null-safe filtering in `ProductCatalogScreen.kt` (`parseUserEntitlements`, `parseContactOptions`, `parseCatalog`, `parsePlans`, and sales status parsing) and `BQSqwadApp.kt` (settings entitlements parsing) to prevent NullPointerExceptions and JSONExceptions.
2. **Data Analysis Routing & Metering Fix**:
   - Registered `data_analysis_workspace` and `data_analyst` in Cloudflare Worker `index.js` under `TOKEN_METERED`, `gpt6TextCapabilities`, `planWorkspaceCapabilities`, and `CAPABILITY_PRICE_OPERATIONS`.
   - Mapped `dataanalysisworkspace` to canonical `data_analyst` in scope normalizer, preventing 503 `generation_price_not_configured` and 400 errors during SSE streaming.
3. **AI Companion Free Tier Unblock**:
   - Removed artificial `card_verification_required` ($0.50 hold) blocker in `legacy-native.js` for `companionfree` tier, restoring immediate functionality to free Companion chat and check-ins without policy friction.
4. **Workspace Scope Boundary Optimization**:
   - Broadened natural prompt acceptance in `legacy-native.js` for Companion, Life Mathis, and Data Analyst workspaces while maintaining strict redirection for completely out-of-scope tasks (e.g. asking a companion to code an app).
   - Verified 22/22 unit and integration tests passing in Cloudflare Worker suite.

## Release 1.0.2 (versionCode 3)

- Set `versionCode = 3` and `versionName = "1.0.2"` in `app/build.gradle.kts` at the owner's request.
- The previous build on `54c7908` did not fail on code: GitHub Actions never started its jobs because of an account billing / spending-limit block. Reviewed the unbuilt sign-in changes (`AuthPolicy.kt`, `BQSqwadApp.kt`, `AccountProtectionScreen.kt`, `AuthPolicyTest.kt`) for compile issues; none found. A full compile still needs Actions to run.
- Cloudflare Worker checks were failing 3 tests that still expected retired Companion/Learning/TruthGuard/Life Mathis/Frontier plans in the sellable catalog (they were retired on 2026-12-04 when only Business AI kept plans). Updated `test/routing.test.mjs` and `test/ai-plan-routing.test.mjs` to assert those sections stay empty and that admin overrides still pause Business plans; Worker code unchanged.


## Google sign-in diagnosis — Dec 23, 2026

- `app/google-services.json` registers only one certificate for `com.bqsqwad.ai.app`: SHA-1 `6a62f90263821bff846e272ae1cd56ba6a1338d5`. The Google Play release build log (run 50476244969) confirms this is the **upload key**. Play-installed copies are signed with Google's **app-signing key**, which is not registered for `com.bqsqwad.ai.app`, so Credential Manager rejects Google sign-in. Two other fingerprints (`e20be3b6…`, `5b7f384e…`) are registered under the old `com.bqsqwad.ai` app entry, where they have no effect. The previous runbook pointed at that entry, which was wrong; it is now corrected.
- Email/password: the Firebase API key accepts requests from `com.bqsqwad.ai.app` with any certificate (no Android key restriction); a test login returned the normal `INVALID_LOGIN_CREDENTIALS`. So email sign-in works on the server side.
- App changes: sign-in and sign-up always use a light theme; Google configuration errors (28444, status 10, DEVELOPER_ERROR, reauth failed, provider configuration) are detected and the message shows the running copy's real signing SHA-1 and app ID; a slow account picker no longer fails silently after 15 s (now 120 s, with a clear timeout message); unmapped failures show the error type; blocked-API-key email errors get a specific message.
- Owner action still required: add the Play **App signing key certificate** SHA-1/SHA-256 to Firebase app `com.bqsqwad.ai.app`. No rebuild is needed for the fingerprint itself.

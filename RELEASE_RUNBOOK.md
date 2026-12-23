# BQ Sqwad AI — Release Runbook

## Current status

Source changes only. Nothing has been deployed. Do not publish this batch as fully verified until the blockers below are resolved and the owner completes the device checks.

## Android app repository

Repository: `Bqsqwadtechnologies/Bq-sqwad-AI-app-`, branch `main`.

### Worker files changed in this work

- `cloudflare-worker/src/billing-core.js` — inspected; no source change in this batch.
- `cloudflare-worker/src/token-billing-native.js` — invalid canonical policy falls back to website defaults; missing OpenAI token rates use website reference rates; config errors use a safe public error.
- `cloudflare-worker/src/index.js` — live pricing defaults, server-timestamp heartbeat accounting, admin billing doctor data, admin-only chat self-test, generated-media deletion cleanup, sanitized billing errors.
- `cloudflare-worker/src/firebase.js` — service-account Storage upload and prefix-deletion helpers; Storage API scope added.
- `cloudflare-worker/src/generation-native.js` — generated/edited images are uploaded server-side when possible; response includes `imageUrl` while retaining `imageBase64`.
- `cloudflare-worker/test/billing-core.test.js` — added tests for missing/invalid defaults and zero-duration billing.

### Android files changed

- `app/src/main/java/com/bqsqwad/ai/core/NativeCameraPreview.kt`
- `app/src/main/java/com/bqsqwad/ai/core/BqLifecycleNotifications.kt`
- `app/src/main/java/com/bqsqwad/ai/core/LiveMediaForegroundService.kt`
- `app/src/main/java/com/bqsqwad/ai/core/WorkspaceApiClient.kt`
- `app/src/main/java/com/bqsqwad/ai/ui/theme/Theme.kt`
- `app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt`
- `app/src/main/java/com/bqsqwad/ai/ui/AdminControlSurface.kt`

### Owner deployment steps

1. Review and deploy the Worker source changes above using the existing Cloudflare Worker deployment process. Do not change secrets; the helper accepts the optional secret name `BQ_FIREBASE_STORAGE_BUCKET` and otherwise uses the app's configured Firebase Storage bucket.
2. Deploy the repository's current `storage.rules` and `firestore.rules` to Firebase. **Rules committed to this repository do nothing until deployed.**
3. Do not run a GitHub Actions workflow on behalf of the owner.
4. Run the consolidated owner test list in the task prompt on a physical Android device and the published website.

## Website repository

Repository: `bqsqwadai/bqsqwadai-b3064406`, branch `main`.

### Website files changed in this work

- `src/components/chat/ChatWindow.tsx` — renders legacy `imageUrl` fields in chat history.
- `src/lib/chat.server.ts` — normalizes a legacy HTTPS `imageUrl` into the standard image file part while preserving the original field.

Publish these website changes through the existing Lovable-connected workflow.

## Known release blockers

- The camera preview still needs a full-screen single-preview restructuring and portrait/landscape/front-camera device verification.
- Sky-blue/black/amber bubble styling is updated in the Main Chat renderer; workspace-specific message renderers still need a full consistency audit.
- Birthday sent-state is currently locally backfilled; server-persisted milestone state and comeback reminder edge-case tests remain.
- Billing doctor reports the canonical document presence and defaults, but invalid-status classification and the website's idempotent “Save current defaults” action remain.
- Server-authoritative heartbeat accounting still needs final-stop settlement and concurrency/retry tests.
- Generated image Storage upload and deletion are source changes only; they have not been tested against the live Firebase bucket or deployed Storage rules.
- No Android build, Worker test run, website build, deployment, or device test has been performed in this work.

## Google sign-in checklist (owner action; no rebuild for fingerprint registration)

1. In Google Play Console, open **Test and release → App integrity → App signing**. Copy the **SHA-1** (and SHA-256) from **App signing key certificate**. This is the key Google uses for every copy installed from Play. The **Upload key certificate** is the CI key (`6A:62:F9:02:63:82:1B:FF:84:6E:27:2A:E1:CD:56:BA:6A:13:38:D5`, already registered). Ignore other fingerprints on that page.
2. In Firebase Console, open **Project settings → Your apps** and pick the Android app **`com.bqsqwad.ai.app`** (the Play app ID). Do **not** use `com.bqsqwad.ai`; that is an old app entry and keys added there do nothing for the Play app. Click **Add fingerprint** and add the Play app-signing SHA-1 and SHA-256.
   - If unsure which SHA-1 is needed, open the Play-installed app and tap **Continue with Google**: when the key is missing, the error message shows the exact SHA-1 and app ID to register.
3. In Google Cloud Console, open **APIs & Services → OAuth consent screen**. Confirm the app is **In production** if it should be available to all users; if it is **Testing**, only listed test users can authenticate. Confirm the Web OAuth client referenced by `default_web_client_id` exists.
4. Wait a few minutes, then sign out and retry Google sign-in from the Play-installed app.
5. Only replace `app/google-services.json` after owner approval. Do not change package ID, signing, or release identifiers as part of this fix.

The app now maps known Google configuration failures to a safe message and submits only a sanitized configuration code to support diagnostics (no token or email). **This does not prove the Firebase/Google OAuth configuration is fixed**; the owner must complete the console checks and test the Play-installed app.

## Guest/auth, diagnostics, billing and connector sweep — source status

Source-only changes made on `main` for the current owner prompt:

- `app/src/main/java/com/bqsqwad/ai/ui/BqIssues.kt`: structured issue categories, safe messages, reference codes and sanitized diagnostics sender.
- `app/src/main/java/com/bqsqwad/ai/ui/BQSqwadApp.kt`: common error mapping, safer Google configuration messaging, guest gates for History/File Box/Connectors/Account Protection, guest labels, auth-video crop/scrim/controls, shared API base for Android connector calls, connector status refresh on resume, and account-creation-based AI age display.
- `app/src/main/java/com/bqsqwad/ai/core/WorkspaceApiClient.kt`: public native catalog read and client diagnostics request.
- `app/src/main/java/com/bqsqwad/ai/ui/ProductCatalogScreen.kt`: catalog errors use the shared mapper; guests can browse but paid checkout is sign-in gated.
- `app/src/main/java/com/bqsqwad/ai/core/PlayBillingClient.kt`: safe Google Play Billing response messages and sanitized billing diagnostics.
- `app/src/main/java/com/bqsqwad/ai/core/BqLifecycleNotifications.kt`: birthday/age source is the signed-in Firebase account creation timestamp, not guest first-open time.
- `cloudflare-worker/src/index.js`: rate-limited `POST /diagnostics/client`, Composio setup reporting, dynamic social-platform availability, and a single Worker social OAuth callback default.
- `cloudflare-worker/test/routing.test.mjs`: diagnostic endpoint validation coverage added.
- Website `src/components/settings/ConnectorsPanel.tsx`: safer connector errors, setup/auth status labels and refresh after returning from authorization.
- `SOCIAL_OAUTH_CALLBACKS_AND_PROVIDER_SETUP.md`: callback documentation aligned to the current Worker; Facebook/Instagram are marked unsupported by the current Worker.

**Verification:** changes are committed but source has not been built or tested here. No GitHub Actions workflow was triggered. No Cloudflare Worker deployment or website deployment was performed. Do not deploy the Worker until its test suite passes; the owner must register the canonical Worker callback in each supported provider console.

## Google Play broken-functionality rejection — 2026-11-12

The reviewer screenshot showed the retired Android Video Generation workspace underneath an overlapping workspace-redirect dialog. The Android source repair on main removes the native Video Generation workspace, its UI/API methods, and its native feature/admin catalogue entries. Unsupported redirect destinations now have a working Close action instead of an Open Main Chat fallback. Informational status chips that previously had empty click handlers are now disabled, and the chat header requires its More-menu callback.

**Not changed:** Worker/website video policy, backend generation routes, Android package/application ID, Gradle configuration, app version, signing, Firebase configuration, billing product IDs, or API base URL.

**Owner verification required before Play resubmission:**
1. Manually run the existing Android build/test workflow (the assistant must not dispatch or rerun workflows).
2. Install the exact resulting artifact on a physical Android device.
3. Confirm no Video Generation workspace, menu item, feature card, or redirect prompt is reachable from the app.
4. Tap every visible primary/secondary action in sign-in, Main Chat, history, settings, catalog/checkout, Learning, Companion, TruthGuard, Business and Organization screens; confirm each action navigates, performs its stated operation, or is visibly disabled.
5. Exercise online/offline, signed-out/signed-in, insufficient-credit, permission-denied and backend-error states; confirm retry/close/back actions remain usable.
6. Capture fresh evidence from the installed build before submitting the Play review.

No build, workflow, device test, deployment, or Play resubmission is claimed by this source-only repair.
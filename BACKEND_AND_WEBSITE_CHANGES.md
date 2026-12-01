# BQ Sqwad AI — Backend and Website Changes

## Scope
This repository contains the native Android app and its existing Firebase Functions backend. The native client never receives provider secrets.

## Google Play Billing
- Google Play Billing Library 9.1.0 is the current stable release verified against Android Developers documentation.
- Native purchases are sent to `/play/verify` with the Play purchase token.
- Entitlements and credit grants must be created only after server-side verification.
- `purchaseToken` is the idempotency key.
- The backend must verify subscriptions with `purchases.subscriptionsv2.get` and one-time products with `purchases.products.get`.
- Acknowledge non-consumable/subscription purchases only after verification and entitlement delivery.
- Consume configured consumable products only after verified delivery.
- Required secret: a Google Play service-account credential must exist in backend secret/environment storage. It must never be committed to GitHub or shipped in the APK.
- Required package: `com.bqsqwad.ai`.
- Required Play Console linkage: Google Play Developer API access for the service account and the BQ Sqwad AI application.

## Runtime Play catalogue
Firestore document: `playCatalog/config`
Each product entry must be explicitly configured by the administrator:
`planId`, `productId`, `basePlanId` (subscriptions), `productType` (`subs` or `inapp`), `enabled`, `consumable`, optional `creditGrant`, and entitlement mapping.

No product IDs, prices, or credit amounts are invented by Android.

## Entitlements
Use the existing central entitlement/credit model. A verified purchase must update the shared entitlement record and/or credit ledger atomically. Existing legacy entitlements remain untouched.

## RTDN
Configure Google Play Real-time Developer Notifications through Pub/Sub. The backend must process duplicate notifications idempotently and update renewal, cancellation, grace period, hold, pause, expiry, refund and revocation states.

## Business / Organization
Business AI and Organization AI remain in the native app. Native app screens do not show their plan prices. Business/Organization payment remains website-managed where applicable. The website-payment steering switch must remain OFF until explicitly configured and reviewed for applicable Google Play policy/program rules.

## Paystack
Paystack remains available to the website/backend for legacy subscribers and website Business/Organization payments. It must not be used as an in-app Android purchase flow.

## Required external setup
1. Create/configure Play subscription and one-time products in Play Console.
2. Approve stable product IDs/base-plan IDs.
3. Link the Play developer account to the Payments profile.
4. Grant the backend service account the required Play Developer API permissions.
5. Configure RTDN Pub/Sub.
6. Configure license testers and internal test track.
7. Populate `playCatalog/config` with approved product mappings.
8. Verify the backend against Play before enabling paid native purchases.

## Important
Until the approved Play catalogue and backend service-account configuration exist, the Android client must not claim a purchase is successful or grant entitlement locally.


## Implementation notes added in the native migration pass
- Verified Play purchases are keyed by a SHA-256 digest of the purchase token in `playPurchases`; the raw token is still stored only in the protected backend record for provider verification.
- The canonical entitlement document is `entitlements/{uid}`, matching the existing capability authorization path. This prevents a verified Play purchase from being written to a plan-suffixed document that the runtime would not read.
- A Pub/Sub RTDN handler `googlePlayRtdn` is exported from the existing Functions entry point. Configure the Google Play RTDN topic to `google-play-rtdn` in the same project/region before enabling it.
- RTDN events are idempotent by event ID and re-read subscription state from Google before updating the canonical entitlement.
- Native Paystack checkout/deep-link handling has been removed from the Android client. Existing backend Paystack functions remain for website/legacy use.
- The native app only displays Google Play localized prices obtained from Play product details; no native NGN price source is used by the purchase UI.


## Live Camera / Live Voice / Streaming phase

Implemented on the native Android app without changing the release workflow or creating a second project:

- Added a native Camera2 preview surface with front/back lens switching and periodic JPEG frame capture.
- Added authenticated backend camera-frame analysis through the existing provider gateway; image bytes and provider secrets stay server-side at the provider boundary.
- Added a visible Android foreground-service notification for active camera and microphone sessions, with Android 14+ camera/microphone foreground-service types already declared in the manifest.
- Upgraded the main chat client to authenticated SSE response streaming with a native Stop generating action that cancels the client connection.
- Added a live voice workspace using Android speech recognition partial results, AI replies, Android text-to-speech, and a visible foreground-session notification.
- Existing Firebase authentication and credit authorization remain the gate for AI requests.
- No provider key, token, product price, or Play product ID was added to the APK.

Not yet verified in this environment: signed APK/AAB build, physical-device camera/microphone QA, Play policy review, and production end-to-end streaming/vision latency. The release workflow was not modified.


## Native product catalog UI integration — 2026-09-21
- Added a professional native Products & Plans surface at `ProductCatalogScreen.kt`.
- The screen reads active plan metadata from the existing authenticated `/plans` endpoint and approved Google Play mappings from `/play/catalog`; it does not create a second pricing or entitlement system.
- Google Play `ProductDetails` remains the authoritative customer-facing price. The Android UI does not hard-code catalog prices or convert currencies.
- The screen groups Business AI, AI Companion, Learning AI, TruthGuard AI, AI Life Mathis, and Credits/Add-ons and provides loading, empty, retry/error, and cached offline states.
- Purchase actions are disabled when Google Play has no confirmed product price and report that access is granted only after backend verification.
- Google Play base-plan selection is now explicit when a catalog entry supplies a base-plan ID; this prevents the UI from accidentally launching a different billing period.
- Existing Paystack code remains backend/website/legacy-only. Native Android does not expose Paystack checkout.

## Required backend/config follow-up for the master prompt
- The native app now consumes the existing `playCatalog/config` and `plans` endpoints. The next catalog migration must extend the canonical configuration used by the website/admin rather than introducing another store.
- The authoritative product schema still needs to expose feature registry records, plan-feature bindings, quotas, availability, add-on eligibility, credit/rate-card metadata, plan versions, effective dates, and change notices to the native app. Do not invent those values in Android.
- The admin side must remain the writer of pricing/feature configuration; Android remains read-only for commercial configuration.
- Business AI in the native app is intended to use Google Play Billing for eligible digital plans/add-ons under the master prompt. Any legacy website-payment wording in older documentation should not be copied into the Android UI.


## Canonical catalog integration — continued
- Added authenticated `GET /native/catalog` as the native read-only catalog contract.
- The endpoint reads existing Firestore configuration without writing it and returns sanitized plan metadata, approved Play mappings, feature-registry records, plan-feature bindings, enabled add-ons, and whether `config/businessPricing` exists.
- Native product UI now reads the canonical catalog rather than maintaining a second hard-coded product grouping.
- Added authenticated `GET /entitlement` so the purchase surface can display backend-authoritative access state.
- Removed the obsolete native `NativeFeatureCatalog.kt`, which contained hard-coded commercial plan prices and feature/catalog data that conflicted with the master prompt's runtime-configuration requirement.
- The native catalog remains read-only: Android does not edit prices, feature bindings, quotas, add-ons, or Play mappings.

## Continued native completion — September 21, 2026
- Native product catalog now resolves feature states per plan-feature binding and displays live limits and coming-soon entries.
- Authenticated `/credits` and `/usage` endpoints expose the backend credit balance and append-only usage ledger to the native client.
- Native WorkspaceApiClient now reads the credit balance and usage history from those canonical endpoints.
- Admin configuration writes now create append-only `adminConfigAudit` records with configuration version, actor, previous state, and submitted change.
- Privileged admin APIs now require the configured super-admin email plus an existing server-side Firebase admin/super-admin role claim; client-side UI visibility is not treated as authorization.
- Google Play purchase verification rejects a Play purchase owned by another account and prevents a new Play purchase from duplicating an active legacy entitlement for the same plan.
- No GitHub Actions workflow was triggered during this work.


## Complete commercial catalog migration — September 22, 2026

- Replaced the code-defined commercial fallback with a single canonical catalog in `functions/plan-catalog.js`, version 3.
- All commercial plan/product IDs in the canonical catalog use lowercase letters, numbers and hyphens only; underscore IDs are rejected by validation and by the admin save endpoint.
- The catalog now carries product type, recurring/one-time behavior, billing periods, base-plan IDs, offer IDs, USD list prices, proposed-price status, Play eligibility by billing period, 3-day trial eligibility, 7-day grace period, Google-controlled account hold, resubscribe behavior, plan-change behavior, country availability, limits, features, entitlements, quantity tiers, add-on quantity rules, Contact Sales state and active state.
- Added the admin-only `GET /admin/plan-catalog` read contract backed by `planCatalog/config` with code-catalog fallback.
- Added the admin-only `POST /admin/plan-catalog` configuration contract. Writes are versioned and audited in `adminConfigAudit`. Server-side validation rejects invalid/duplicate commercial IDs, product IDs containing underscores, and invalid tier IDs.
- Native `/play/catalog` and `/native/catalog` now fall back to the canonical Play projection when Firestore Play configuration has not yet been populated. Firestore configuration remains authoritative once present.
- Google Play projection uses one subscription product ID with multiple base plans where configured; yearly Business Professional, Business, and Business Enterprise are Contact Sales in the catalog projection, while proposed TruthGuard and Life Mathis yearly prices are not silently published to Play.
- Native Play purchase selection now respects the configured base plan and available configured trial offer. The 3-day offer is not applied to add-ons or exam add-ons.
- Verified Play entitlements now retain product ID, plan ID, base-plan ID, offer ID, tier ID, quantity, purchase token/reference, source, subscription state, start/end information and active state. A per-purchase `playEntitlements` record is also stored while the existing canonical `entitlements/{uid}` compatibility record remains intact.
- Legacy Paystack backend functionality remains untouched and is not used by native Android checkout.
- No GitHub Actions workflow was modified or triggered by this catalog migration.


## End-to-end verification pass — September 22, 2026

- Google Play Billing remains intentionally deferred; no Play product creation or purchase testing was performed in this pass.
- Fixed backend SSE/system-prompt newline serialization so the existing Functions source emits valid JavaScript string literals and SSE frame separators.
- Removed the obsolete native Paystack callback/deep-link handling from MainActivity; legacy Paystack backend/website support remains untouched.
- Removed client-side super-admin email gating from the workspace navigation path; admin authorization remains server-side through the existing protected admin APIs.
- Fixed the native Contact Sales flow so a canonical commercial plan ID is preserved when a catalog product opens Contact Sales; server-side plan-name resolution remains the fallback.
- Fixed an invalid Kotlin source escape in the workspace routing branch.
- Attachment selection and persistent chat history are still identified as incomplete end-to-end areas and are not being marked complete until their full client→backend→storage/history flows are implemented and verified.
- No GitHub Actions workflow was triggered by this pass.


## End-to-end integration audit — September 22, 2026

- Verified the native purchase path: catalog fetch → Play ProductDetails query → base-plan/offer selection → Google Play Billing flow → server verification → Firestore entitlement → service restoration.
- Native verification now sends base-plan and offer context and the server independently verifies the subscription line item returned by Google Play.
- Restored purchases for both subscriptions and one-time products are routed through the same server verification path.
- Play subscription acknowledgement is performed only after successful server verification/entitlement persistence.
- RTDN updates subscription state and restores/deactivates services according to the verified Play state.
- Fixed a malformed duplicated rate-limit helper in `functions/capability-runtime.js` that could prevent backend syntax validation.
- Expanded the backend syntax-check script to include `google-play.js`, `play-catalog.js`, and `plan-catalog.js`.
- No workflow was triggered during this audit. A live Android build and live Google Play purchase test still require the existing manual workflow/test environment and Play Console configuration.


## 2026-09-22 — Main feature Phase 1 and Phase 2 completion work

### Phase 1 — Main Chat
- Connected the main-chat file picker to real local attachment processing instead of a placeholder message.
- Supported attachment pipeline now reads user-selected images and text-based documents through Android's document provider and sends the actual content to the existing authenticated AI backend.
- Image attachments use the existing authenticated vision endpoint; text attachments are included in the authenticated chat request.
- Unsupported binary document types are rejected explicitly instead of being falsely presented as attached.
- Added authenticated Firestore-backed chat history endpoints:
  - GET /history
  - GET /history/:id
  - POST /history
  - DELETE /history/:id
- History records are scoped to the verified Firebase uid on the server.
- Main chat automatically saves completed conversations after an AI response.
- Added native Chat History UI for listing, opening, and deleting saved conversations.
- No billing/catalog changes were made.

### Phase 2 — Authentication and Consent
- Added a server-verified consent requirement for protected API access.
- Firebase ID tokens continue to be verified server-side before user identity is used.
- Required consent is stored in the existing userConsents collection and checked before protected API routes are processed.
- Added a native consent gate that observes Firebase authentication state, loads the server consent record, and lets the user save required Terms/Privacy acceptance plus optional training consent.
- Existing local consent preferences remain only a convenience cache; the backend is the authority for protected access.
- No provider/API secrets were added to the Android app.
- No billing/catalog changes were made.

### Runtime verification boundary
- Source-to-backend wiring has been implemented and reviewed, but this environment did not execute a physical-device/emulator build or live Firebase request. A successful source change must not be described as a real-device runtime pass until that device test is performed.


## 2026-09-22 — Main feature Phase 3 and Phase 4 implementation

### Phase 3 — Web Search / Research
- Android Web Search now presents returned source URLs as actionable browser links.
- Search requests continue through the authenticated Firebase to backend /web-search path.
- Normal Search and Deep Research remain controlled by the server capability gate and configurable rules.
- Tavily credentials remain server-side.
- No billing/catalog changes were made.

### Phase 4 — Live Camera and Screen Viewer
- Added a native foreground camera capture session using Camera2/ImageReader.
- Live camera frames are captured by the foreground service rather than depending on the Compose screen remaining visible.
- The foreground service performs sampled vision requests through the existing authenticated /ai/vision backend.
- Added a visible foreground notification with an explicit Stop action.
- Camera permission is requested before the camera foreground service is started.
- Camera lens selection and live AI prompt can be updated while the service is active.
- Screen capture is now owned by the foreground service after Android MediaProjection consent.
- Screen viewer frames continue to the authenticated vision endpoint while the user leaves the app.
- Android MediaProjection stop/revocation is handled through MediaProjection.Callback.onStop(), which stops the session and foreground service.
- Screen and camera status/results are mirrored to app-local live-session state so the UI can reconnect to an active foreground session.
- The UI no longer automatically stops a live camera/screen session merely because the user navigates away from the workspace.
- No provider secrets are stored in the app.
- No billing/catalog changes were made.

### Runtime verification boundary
- Android source paths and service lifecycle were implemented against the current foreground-service and MediaProjection requirements. A physical-device/emulator run was not available in this environment, so real permission-dialog, camera hardware, screen-off, OEM battery-management, Android-version, and Firebase live-request tests remain device verification tasks rather than claims of runtime success.


## Phase 5 — native realtime voice
- Replaced the previous SpeechRecognizer → text chat → Android TTS chain with a native realtime speech-to-speech session.
- Added `RealtimeVoiceSession.kt` using a WebSocket transport and PCM microphone/speaker streams.
- Server creates an ephemeral OpenAI Realtime client secret; the OpenAI API key remains server-side.
- Server-side VAD is enabled and a `speech_started` event immediately cancels/flushes current output for barge-in.
- Live Voice remains owned by `LiveMediaForegroundService`, so leaving the screen does not dispose the realtime session.
- Voice UI no longer displays conversation transcripts or AI reply text.
- Added admin-controlled `live_voice_pricing` configuration. Native code reads pricing/config from the backend; no voice price is hardcoded in Android.
- Added admin GET/POST controls at `/admin/live-voice-pricing` and the authenticated `/realtime/session` endpoint.
- Added OkHttp only because the native realtime WebSocket transport requires it.
- No workflow was triggered.

## Phase 6 — Personal / AI Life Mathis / Learning Studio
- Workspace requests now use distinct backend capabilities: `personal_intelligence`, `life_matters`, and `learning_studio`.
- Personal Intelligence loads server-backed memory and exposes the memory enable/disable control.
- Workspace execution remains behind server capability/entitlement/credit controls.
- No prices were hardcoded into these workspace screens; commercial access remains backend/admin controlled.


## Phase 7/8 — social integrations and admin control
- Added a server-side social integration registry for Facebook Pages, Instagram, YouTube, TikTok, and X.
- Admin-configurable OAuth client IDs, scopes, callback URL, enable/disable state, and global test mode are stored in the backend configuration.
- Client secrets are encrypted through the existing server-side secret store; they are never stored in Android source code.
- Added admin endpoints for social configuration, secret storage, connection status, OAuth start/callback, and test mode.
- Connected account tokens are stored server-side and are not returned by account-list endpoints.
- Added OAuth state expiry and X PKCE handling.
- Test mode reports configuration/readiness without creating an external social post.
- Verified super-admin capability access bypasses normal entitlement/credit gating, so the designated admin can exercise paid capabilities for testing without purchasing each product.
- The external platforms still control their own OAuth approvals, scopes, audits, quotas and publishing restrictions. For example, TikTok requires the relevant Content Posting scope and user authorization, and unaudited clients can be restricted to private posts; YouTube upload also requires OAuth authorization and may be restricted for unverified projects. citeturn0search0turn0search1turn0search4turn0search16
- No GitHub Actions workflow was triggered.


## Phase 9 — Central Provider Credentials & Live Configuration
- Added centralized server-side provider secret lifecycle.
- Admin Control Center now exposes API & Provider Secrets for Gemini, OpenAI, Tavily, legacy Paystack credentials, social credentials, and arbitrary future provider IDs.
- Secrets are encrypted with AES-256-GCM using the BQ_SECRET_ENCRYPTION_KEY runtime secret; plaintext secrets are never returned by status APIs or stored in Android.
- Admin can save/replace/remove credentials without an APK update.
- Provider status reports only configured/source/updated metadata.
- Credential changes are audited without recording the secret value.
- Provider gateway continues to resolve secrets server-side.

## Phase 10 — Gemini Command Orchestration & Admin Security
- Device-command execution is now forced through the configured Gemini model; OpenAI is not used as the device-command provider.
- Added Gemini function calling for the safe Android device-command tool, with Android-side final action policy enforcement.
- Added Admin Security service with optional admin password and RFC 6238-compatible TOTP authenticator enrollment.
- When security factors are configured, sensitive admin endpoints require a recent step-up verification.
- Admin unlock sets a short-lived custom-claim verification timestamp; secret/password/TOTP values are not exposed by status endpoints.
- Added native Admin Security UI and provider-secret UI to the existing Admin Control Center.
- No GitHub Actions workflow was triggered.


## Authenticator QR update
- Added native Compose QR rendering for the TOTP `otpauth://` enrollment URI.
- The QR is generated locally on Android from the enrollment URI; no QR image or secret is uploaded to a third party.
- The setup secret and URI remain available as fallback if scanning is unavailable.


## Phase 11 — Account protection, passkeys, and admin biometric security
- Added authenticated user Account Protection settings inside Settings → Account.
- Users can connect/disconnect Google and email/password Firebase authentication providers while preserving the same Firebase UID.
- Added native Android Credential Manager passkey creation, disconnect, and passkey sign-in.
- Added server-side WebAuthn registration/authentication using @simplewebauthn/server. Passkey private keys remain in the credential provider; only verified public-key credentials are stored server-side.
- Added passkey inventory/status and credential removal endpoints.
- Added admin passkey creation/disconnect controls inside the Admin Security dashboard.
- Added cryptographic admin biometric enrollment using an Android Keystore EC signing key protected by strong biometric authentication; the server verifies the signature before granting an admin biometric step-up claim.
- Admin biometric unlock is a direct step-up path; password/authenticator remains the recovery path. Admin step-up accepts either a recent password/authenticator verification or a recent verified biometric unlock.
- Added admin biometric enrollment/disconnect/unlock endpoints and audit events.
- Added Digital Asset Links metadata in the native app pointing to https://bqsqwadai.com/.well-known/assetlinks.json.
- Passkeys require the website Digital Asset Links file to contain the correct Play App Signing SHA-256 certificate fingerprint and the backend passkey origin allowlist to include the corresponding android:apk-key-hash origin. Those values cannot be safely invented and must be configured with the real release signing certificate before production passkey verification can be considered complete.
- No GitHub Actions workflow was triggered.


## Phase 11 — Final native UI/UX completion — September 22, 2026

- Polished the shared native BQ Sqwad Material 3 design system with reusable section, loading, empty, error, and navigation-card components.
- Improved the shared top-bar menu affordance to use the native menu icon instead of an unrelated decorative icon.
- Standardized interactive navigation surfaces around accessible Material 3 clickable cards with clear hierarchy and trailing navigation affordances.
- Standardized settings cards, spacing, typography weight, and surface treatment through the shared design system.
- Preserved System, Light, Dark, and AMOLED theme choices and the existing configurable accent palette.
- No MainActivity, Gradle, release workflow, package ID, or Firebase project changes were made.

## Phase 12 — Verification and release-readiness audit — September 22, 2026

- Audited the current main branch for the Phase 11 UI surface and the previously implemented Phase 1–10 feature wiring.
- Confirmed the release workflow remains manual-only via workflow_dispatch and was not modified.
- Confirmed the latest previously completed release workflow run was successful, while noting that it predates the current Phase 11 UI commits.
- Confirmed the current main branch is c1268691a5967cd32f40a14087141a22dfda5ec8 after the Phase 11 UI commits.
- Confirmed no new automatic workflow run was triggered by the UI commits.
- A current-commit signed APK/AAB build and physical-device regression run require manually dispatching the existing release workflow; this repository connection does not provide workflow-dispatch capability, so no false runtime/build-success claim is recorded.


## Privacy hardening — September 22, 2026

- Added a native Privacy & Legal Center reachable from Settings.
- Privacy and Terms topics now open the corresponding public-policy heading using browser text-fragment navigation.
- Added direct full Privacy Policy and Terms links.
- Added in-app account deletion with authenticated server-side deletion of the Firebase account and operational user data.
- Added an external web deletion path through the public Privacy Policy deletion section for users who no longer have the app installed.
- Added server cleanup for chat history, memory, business workspace/training records, social connections, passkeys, organization data, runtime records, credits/entitlements and related user-scoped records.
- Added business-training object cleanup from Cloud Storage.
- Advanced consent version from 2026-01 to 2026-09.
- Added docs/LEGAL-POLICY-SYNC-2026-09.md documenting the native data map and the public-policy statements that must remain synchronized.
- Important: the public website policy was inspected and currently contains legacy statements about Paystack, Google Analytics and the PWA. Those statements must be corrected on the website deployment so the public policy matches the current native Android architecture. The website is outside this Android repository, so this repository cannot publish that website change.


## Business Phases 3–5 implementation — 2026-09
- Added workspace-scoped Business automation execution with condition evaluation, record/inbox/activity actions, execution status, and secure webhook-token entry point.
- Added native API methods and UI controls for running Business automations.
- Added unified social-channel account listing, OAuth-start flow, and publishing API for configured Facebook, Instagram, and X accounts.
- Added native Business Channels UI and publishing flow.
- Social provider credentials/tokens remain server-side; no provider secret is embedded in Android.
- External provider publishing requires the corresponding provider application, OAuth configuration, permissions, and account connection in the existing admin configuration.


## Business Phases 6–9 implementation — 2026-09
- Added advanced Business AI task/job service using the existing server-side provider gateway, including image-capable AI requests and persisted job records.
- Added native Advanced AI controls and job API.
- Added a Business integration registry for Google Workspace, Microsoft 365, calendars, Shopify, WooCommerce, WordPress, Zapier, CRM/API, webhooks, email and SMS. Integration credentials remain server-side and each provider must be configured before use.
- Added enterprise workspace configuration for SSO provider metadata, audit-log policy, departments, white-label settings, SLA targets and security policy.
- Added native Enterprise controls and integration visibility.
- Phase 9 canonical commercial catalog/admin controls remain server-authoritative through the existing plan-catalog and Google Play projection; admin-only catalog IDs, validation, versioning and audit records are preserved.


## 2026-09 End-to-End Phases 0-3 implementation notes

### Phase 0
- Required Terms/Privacy consent is now enforced after Firebase authentication and before Main Chat/protected API access. Account creation no longer requires pre-account consent.
- Rejecting the post-auth consent gate signs the user out; returning without accepted server consent shows the gate again.
- Account-deletion collection cleanup now paginates until all matching user records are removed instead of stopping at the first 500.

### Phase 1
- Existing Main Chat streaming, history, attachment analysis, camera vision, voice, memory and capability-credit infrastructure remain on the centralized capability authorization/credit path.
- New media and research work reuses the same server capability/credit gate instead of creating a second billing mechanism.

### Phase 2
- Added server-side credit-gated image generation endpoint: POST /ai/image.
- Added dedicated Video Generation workspace and native client.
- Added asynchronous video job creation/status/content-storage pipeline: POST /video/generate and GET /video/jobs/:jobId.
- Generated media is stored in Firebase Storage and exposed through time-limited signed URLs; provider credentials remain server-side.
- IMPORTANT: the currently documented OpenAI Videos API/Sora 2 service is scheduled for shutdown on 2026-09-24. The workspace is therefore provider-isolated so a supported replacement can be configured without exposing provider secrets in Android. Do not treat the deprecated Sora endpoint as a permanent production dependency.

### Phase 3
- Web Search and Deep Research use the centralized capability authorization and credit reservation system.
- Admin Control Center already exposes Web Search pricing controls including normal-search credits, Deep Research credits, result-page credits, result limits, daily limits and plan overrides.
- Deep Research now performs Tavily retrieval followed by an AI synthesis with numbered source references and returns the synthesis to the native Web Search workspace.
- The capability/admin configuration remains the authoritative place for credit costs; no Android price is hardcoded for these features.


## 2026-09-23 — Live plans, credit wallet, and expiry status UI
- Added authenticated GET `/entitlements` to return the user's verified native Play entitlements, including plan/product IDs, state, renewal state, and start/end dates. The response merges the primary entitlement with `playEntitlements` records and never exposes purchase tokens.
- Native Plans & Products now uses the entitlement list for a professional Current Plans surface and shows a red in-app expiry alert when a plan has 7 days or less remaining.
- Native Plans & Products now presents the server-backed credit wallet with available and reserved balances. Credit pricing remains catalog/Google Play controlled; no Android price source was hardcoded.
- Native Settings now has expanded feature-specific controls for chat/history/memory/web search, voice/camera/Companion, TruthGuard/Frontier, notifications/sound/vibration, appearance/accessibility, privacy, and account/security.


## 2026-09-23 — End-to-end native feature connectivity hardening

- Added authenticated server-backed per-workspace user feature settings at `GET/POST /feature-settings`.
- Added organization scheduled AI task storage, create/update/run endpoints and a five-minute backend scheduler.
- Scheduled organization AI tasks use the shared AI runtime and credit reservation/commit/reversal flow.
- Added cleanup of feature settings and organization scheduled tasks to account deletion.
- Streaming AI requests now preserve the optional system context sent by the native app.
- Organization Studio AI Director now uses the streaming AI path with organization capability context.
- Added organization scheduled-task controls to the native Organization Studio screen.
- Expanded native feature settings into account-backed behavior settings for streaming, web search, memory, personalization, history, generated files, notifications, automation, background jobs and supported voice responses.
- Commercial prices remain controlled by the existing canonical admin/Play catalog architecture; no native price source was hard-coded by these changes.


## 2026-09-23 — Native advanced capability control-plane integration
- Added server-authoritative admin controls for user-facing advanced capabilities so native feature-hub entries can be enabled, disabled, rolled out, priced in credits, assigned plan IDs, routed, rate-limited, and killed from Admin Control Center.
- Internal/admin-only BQ Sqwad AI Agent remains excluded from the user-facing native feature catalog.
- Existing `/ai` and `/ai/stream` routes remain the shared execution path; no provider secrets are placed in Android.

## 2026-09-23 — Credit subscription IDs and Google Play base plans
- Credit subscription IDs now use the internal IDs without underscores: `credit100`, `credit250`, `credit500`, `credit1000`.
- Each credit subscription is configured with Google Play base-plan IDs: `daily`, `weekly`, and `monthly`.
- Existing approved monthly USD prices remain unchanged: 100=$11.99, 250=$24.99, 500=$44.99, 1000=$79.99.
- Daily and weekly prices are intentionally not invented; they must be configured before those base plans are published/returned as purchasable Play offers.
- Native Android reads the canonical backend/Play catalog and does not hard-code these commercial prices.


## 2026-09-23 — Credit base-plan correction
- Removed the unsupported `daily` Google Play credit base plan.
- Credit subscriptions now use only `weekly` and `monthly` base plans.
- Subscription IDs remain `credit100`, `credit250`, `credit500`, and `credit1000`.
- Existing monthly USD prices remain unchanged. Weekly prices remain unconfigured until explicitly approved/configured.


## 2026-09-23 — Business AI end-to-end hardening
- Business AI remains a separate Business product from Organization AI; Business Enterprise is still Business AI for large companies.
- The five Business AI areas are covered by the native/backend architecture: Business AI/chat, Business Plan Builder, Business Knowledge/FAQ, Business CRM/analytics, and Business Agents/Automation/Research/Enterprise operations.
- Business plans and Business add-ons are website-managed and excluded from the Google Play catalogue.
- Business access is now server-authorized against the active Business entitlement; changing a workspace `planId` alone cannot grant paid access.
- Runtime admin plan configuration is honored for Business feature entitlements and limits.
- Admin-only Business test sessions can temporarily unlock a selected Business plan without granting that entitlement to customers.
- Admin-only Business plan status controls can deactivate/reactivate plans and are audited.
- The Admin Control Center now includes a Business AI End-to-End Test Lab with isolated smoke testing for the selected plan.
- Business usage warnings are returned when configured limits reach 80%+ and eligible add-ons are returned for remediation; users can be directed toward an appropriate plan upgrade rather than being silently cut off.
- Legacy Business routes were routed through the canonical plan-enforced workspace services to avoid entitlement bypasses.
- Business training assets are workspace-scoped and protected by Business access.
- Business social/OAuth accounts are workspace-scoped and channel-plan gated.
- YouTube Business publishing now uses server-side OAuth refresh and a private-by-default video upload path. Public publishing remains subject to YouTube's own API/project requirements.
- Business Plan Builder is now a real server workflow with credit reservation, audit activity and safeguards against fabricated legal/regulatory/financial guarantees.
- Business Enterprise controls are restricted to the Business Enterprise plan.
- These controls reduce billing/access ambiguity but do not constitute legal advice or a guarantee of compliance with every jurisdiction or industry regulation. Business customers should receive the applicable Terms, Privacy Policy, data-processing terms and sector-specific agreements before relying on regulated workflows.


## 2026-09-23 — Business verification and social hardening follow-up
- Added explicit server-side confirmation for Business plan deactivation; reactivation remains immediate and all status changes remain audit logged.
- Added a 30-minute server scheduler for Business usage-threshold notifications. The notification record includes current usage/limit, severity, and matching eligible add-on recommendations. Notifications are deduplicated per workspace/limit/month.
- Repaired malformed social integration control flow and callback configuration serialization in `functions/social-integrations.js`.
- The social backend currently supports OAuth account connections for Facebook Pages, Instagram, YouTube, TikTok and X, with workspace/channel-plan enforcement and server-only token storage.
- YouTube refresh-token handling and resumable video publishing remain server-side.
- External providers that require their own developer application, OAuth approval, or API credentials are not marked live until those provider-side requirements are configured and tested.
- The website and native app continue to use the existing Firebase/backend architecture; no second payment backend or client-side provider secret was introduced.


## 2026-09-25 — OpenAI streaming reliability
- Updated `functions/provider-gateway.js` SSE parsing to accept both LF and CRLF event separators.
- This fixes a server-side buffering condition where valid `response.output_text.delta` events could remain unparsed and the Android client could surface an AI streaming error instead of receiving the response.
- OpenAI credentials remain server-side through the existing provider secret store; no API key was added to the Android app.
- The current OpenAI default model remains `gpt-5.6-luna`, which is an available Responses API model.


## AI provider control plane — 2026-09-25

- OpenAI remains the default server-side provider for general AI capabilities.
- Gemini is the standard fallback for general AI routes when no explicit admin route overrides it.
- Device-command routing remains Gemini-specific because that capability uses Gemini function calling.
- Admin provider secrets are stored encrypted in Firestore through the existing `adminProviderSecrets` collection.
- Added/verified admin endpoints for provider status, secure secret replacement/removal, and capability routing.
- The native Admin Control Center now exposes secure provider-key management and server-side primary/fallback routing without displaying stored secret values.
- Added provider status coverage for OpenAI, Gemini, Tavily, YouTube OAuth, X OAuth, TikTok OAuth, Meta and legacy Paystack credentials.

## 2026-09-26 — Canonical catalog, Organization AI / Studio, and social/provider verification wiring

- GET /native/catalog now treats planCatalog/config as the authoritative admin catalog when present, then falls back to the legacy plans collection, then the code catalog.
- Added admin-only POST /admin/plan/status for Activate/Deactivate and POST /admin/plan/popular for the exclusive Popular flag. Both require server-side admin authorization and write audit records.
- Google Play verification now checks the authoritative admin catalog before granting a new purchase, so a deactivated plan cannot be newly purchased even if a stale Play projection remains.
- Renamed the native Organization workspace to Organization AI / Studio while retaining its combined organization intelligence + production/studio functionality.
- Provider configuration remains server-side: OpenAI is the default route, Gemini is the fallback/default alternative, and provider secrets are stored through the encrypted secret store.
- YouTube and X OAuth use the encrypted saved client secrets and encrypted account tokens server-side; refresh logic remains server-side and no secret is placed in the APK.
- Fixed the website-plan CTA so Android obtains LocalContext in composable scope and opens the BQ Sqwad AI website without using composable APIs inside a click callback.

## 2026-09-26 — Live Camera / Live Voice / Organization AI integration pass

- Restored the complete native workspace tail in `BQSqwadApp.kt` after the file had been truncated at the `CameraWorkspace()` declaration.
- Live Camera now renders the existing native `NativeCameraPreview` while the foreground session is active instead of a static placeholder.
- Live media UI state now has an in-process `StateFlow`; camera/voice screens no longer poll SharedPreferences every 500–750ms for live state.
- Realtime Voice now exposes normalized PCM RMS audio levels for microphone and model output, plus finalized input/output transcript events.
- Live Voice UI uses the real audio level for an animated speaker visual and displays a scrolling activity/transcript log.
- Organization scheduler now supports weekly recurring tasks in addition to hourly/daily/minute schedules.
- Provider credentials remain server-side through `adminProviderSecrets`; OpenAI remains the default provider and Gemini remains available as fallback/configurable provider. YouTube and X OAuth client secrets are resolved from the same encrypted provider-secret store; OAuth access/refresh tokens remain encrypted server-side.
- Google Play subscription management remains Google-authoritative: admin/user controls must open the Play management surface rather than fabricating a cancellation or reactivation in Firestore.


## 2026-09-26 — Authentication, Consent, Live Credits & Organization AI verification

### Authentication / consent
- Fixed the authenticated root flow so a signed-in account cannot enter Main Chat merely by checking the consent checkbox.
- Required consent is now treated as server state; the UI checkbox is only the user's pending choice.
- Main Chat is entered from the consent screen only after `POST/consent` save succeeds.
- Rejecting the required consent signs the Firebase account out and returns the app to the signed-out shell/auth path.
- Added an explicit email-verification checkpoint for password accounts before required consent. The checkpoint supports resend, refresh/check-again, and sign-out. Google-authenticated accounts continue when Firebase reports them verified.
- App relaunch re-checks the server consent state rather than trusting the local preference as an authorization decision.

### Entitlement / workspace gating
- Current Android workspace access is enforced through `WorkspaceAccessGate` and loaded from the live catalog plus `GET /entitlements`.
- Server-verified admin Test Mode is the only navigation bypass for protected workspaces.
- `AdminConfigScreen` and the old `CapabilityGate` name are no longer present in the current Android source; `WorkspaceAccessGate` is the active navigation gate.

### Shared credits
- Current backend `POST /realtime/session` reserves credits under the shared `chat` pool and reverses the reservation on configuration/upstream failure.
- Current YouTube live-start route `POST /organization/production/youtube/live` also reserves and commits from the same `chat` pool and reverses on failure.
- Therefore Chat, Live Voice, and starting an Organization YouTube Live session use the same shared credit balance. Live-session status transitions do not charge a second start fee.

### Provider secrets / social streaming
- OpenAI remains the default provider.
- Gemini remains available as a configured provider/fallback.
- Provider secrets are handled by the encrypted backend secret store; the Android client receives status/configuration metadata, not secret values.
- YouTube live creation reads `youtube_client_secret` from the server secret store.
- X OAuth/publishing reads `x_client_secret` from the server secret store.
- X is presented as post-event publishing where live ingest is not available; the Organization AI / Studio destination UI does not claim fabricated X live-ingest support.

### Verification boundary
- Source-level route and state tracing was performed against the current `main` source.
- A real Firebase test-account flow, physical-device camera/microphone session, staging Functions deployment, Google Play sandbox purchase, signed release APK/AAB build, and live device smoke test still require the user's Android/CI environment. They are not claimed as completed by this source audit alone.

## TruthGuard AI — completed plan-gated backend integration (2026-09-26)

- Added a server-owned `POST /truthguard/check` flow. A TruthGuard check now performs the verified capability/plan gate, evidence retrieval, TruthGuard analysis, per-plan usage accounting, and per-user history persistence as one backend operation.
- TruthGuard plans are explicitly recognized by the capability runtime: `truthguardfree`, `tgplus`, `tgpro`, and `tgteam`.
- Free TruthGuard access is allowed without a paid entitlement and is limited server-side to 5 checks/month. Plus is limited to 150/month, Pro to 1,000/month, and Team uses fair-use without the hard monthly ceiling.
- Paid TruthGuard access requires the corresponding verified active entitlement. Admin Test Mode remains the only server-authorized bypass.
- Added authenticated `GET /truthguard/history` and isolated records by Firebase UID.
- Android TruthGuard now reads its active plan from `/native/catalog` + `/entitlements`, presents tier-specific capabilities, locks Deep verification for Free, opens the live Plans catalog for upgrades, and displays saved verification history.


## 2026-09-26 — Life Mathis plan-gate integration
- Added a dedicated Life Mathis plan gate that reads the canonical `native/catalog` plan data and verified `/entitlements` state.
- Life Mathis displays its own Free, Standard and Ultimate plans with monthly/yearly pricing from the canonical catalog; internal plan IDs remain implementation/admin data rather than normal-user UI.
- Monthly and yearly subscription selection maps to the existing `monthly` and `yearly` base-plan IDs.
- Purchase unlock messaging is explicitly server-verification based; the Android client does not grant entitlement from a local purchase claim.
- Wired the Life Mathis plan gate into the Life workspace while preserving the existing planning/goals/routines/tasks feature surface.
- The global catalog keeps Business AI first and renders workspace plans from the canonical BQ Sqwad AI catalog rather than displaying a separate Google Play catalog.
- Existing server-side `capability_life_matters` entitlement and monthly-limit enforcement remains authoritative.


## 2026-09-26 — Main Chat / Credits / Admin Verification
- Kept the native app on the existing Firebase + Cloud Functions backend; no second AI backend was introduced.
- Main Chat continues to use the existing OpenAI primary route with the configured Gemini fallback through `provider-gateway.js`.
- Super-admin access is now unlimited server-side for AI capability entitlement/credit charging; customer balances are still charged normally.
- Business AI now gives the sole super-admin unrestricted verification access without requiring a customer Business entitlement.
- Added a protected admin endpoint to grant credits to a customer by email, with an admin audit record and a `creditLedger` entry.
- Added the corresponding Admin Control Center action for granting free credits.
- Main Chat Private Chat mode intentionally skips Chat History persistence.
- Main Chat header was consolidated around the existing BQ logo, horizontal `BQ Sqwad AI` branding, overflow actions, and account/settings icon.
- Android activity now requests `adjustResize` and the composer uses navigation-bar + IME insets so the keyboard does not cover typed text.


## 2026-09-26 — Business AI Catalog, Entitlement Gate & Admin Subscription Controls
- Kept the existing Firebase/Cloud Functions Business AI architecture and canonical commercial catalog.
- Hardened `effectiveBusinessPlan`: super-admin status no longer grants unconditional Business access. Admin bypass is available only through an active, expiring server-side Business test session.
- Business test sessions now also respect Business plan activation status.
- Added server-side per-customer Business access overrides in `businessSubscriptionOverrides`; deactivation immediately blocks Business workspace access without pretending that the Google Play purchase itself was cancelled or refunded.
- Added protected admin endpoints to list Business subscriptions and toggle individual Business access overrides. All changes are audited.
- Existing global Business plan activation/deactivation remains separate from per-customer access controls.
- Business workspace UI now shows only the tool groups included in the current plan and displays the complete included feature list.
- Business access failures now present a dedicated plan gate with a link to the existing Plans & Products screen.
- User-facing catalog no longer exposes Google Play product IDs/base-plan IDs; Google Play remains the checkout mechanism behind the BQ Sqwad AI catalog.
- Business plans with configured product IDs are marked Play-eligible in the canonical catalog projection; Business Ultimate remains contact-sales/custom because it has no Play product ID.
- Admin Business Test Lab now displays verified Business customer subscriptions and provides per-customer access on/off controls.

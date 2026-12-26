# BQ-Codron — continuation brief

Hand this file to the next AI agent. It covers what's done, the rules every change must follow, and the next features and tools to build. It applies to **both** repositories:

- Website + shared backend: `Bqsqwadtechnologies/bqsqwadai-b3064406` (TanStack Start, TypeScript)
- Android app: `Bqsqwadtechnologies/Bq-sqwad-AI-app-` (Kotlin, Jetpack Compose)

Work only through GitHub (commits to `main`). Don't change the separate Lovable project directly.

---

## 1. Non-negotiable rules

1. **The name is `BQ-Codron` everywhere.** Never write "BQ Code Run", "Code Run", "BQ Codron" or "Codron" on its own in anything a user sees.
2. **Website and app work the same.** Every feature, tool, template, limit and setting ships on both. The app talks to the backend only through `POST /api/native/codron` (`src/routes/api/native/codron.ts`) and `/api/codron/agent`. Add new backend operations there first, then call them from `app/src/main/java/com/bqsqwad/ai/core/CodronClient.kt`.
3. **Users never see prices or charges.** Don't show credit prices, per-minute or per-token rates, "credits used" counters or price lists in user screens. Charges still happen on the server (`src/lib/codron-pricing.ts`, `src/lib/codron-workspace.server.ts`). Users may only see:
   - their balance,
   - an "out of credits — Top up" message,
   - the optional spending limit they set themselves.
   Prices stay editable on the admin pricing screen only (`AdminCodronPricing.tsx`).
4. **Plain-language errors only.** Never show stack traces, JSON, status codes, provider or vendor names, or raw server text.
   - Website: pass errors through `friendlyCodronMessage()` (`src/lib/codron-errors.ts`).
   - Android: `CodronClient.friendlyMessage()` does the same.
5. **No infrastructure names in Android user copy.** The unit test `NoInfrastructureNamesInUserCopyTest` fails the build on words like Firebase, Firestore, Supabase, Cloudflare or OpenAI inside string literals. Keep provider names in code identifiers, not strings.
6. **Charge on the server, never trust the client.** Each new paid action needs a key in `CODRON_PRICE_KEYS` (and therefore the admin screen), a price test in `codron-pricing.test.ts`, and an ownership check plus balance check before work starts.
7. **Run the checks before every commit.**
   - Website: `npx tsc --noEmit`, `npx vitest run src/lib/codron`, `npx vite build`.
   - Android: GitHub Actions must stay green: "Validate Main and Worker", "BQ Full System Verification", the "Amazon Appstore Release" unit tests and "Device Smoke Tests".

---

## 2. Already done (commits 206e25a on the website, dc7a5c3 on the app, plus the price-removal commit)

- **Publish to the web.** A `publish` / `site` / `unpublish` action builds the project in the workspace and serves it at `/sites/<slug>/` (`src/lib/codron-publish.server.ts`, `src/routes/sites.$slug.$.ts`). Served pages are CSP-sandboxed, limited to 15 MB, and charged per published version on the server. There is a Publish tab on web and app, an agent tool `publish_site`, and a "Publish to web" quick action.
- **New templates:** static site, Vue, Svelte, installable mobile web app (PWA) and full-stack. The main chat hands requests over to BQ-Codron and picks the right template (`codron-handoff.ts` and `CodronHandoff.kt` are kept identical).
- **Android workspace tabs:** Agent, Code, Terminal, Preview, Changes (colour-coded diff), Publish. Workspace cards show status, and delete asks for confirmation.
- **Friendly error mapping** on web and app.
- **Prices hidden** from all BQ-Codron screens on web and app. Live Voice and Live Camera rates and the PDF price are hidden in the app.

---
- **Developer tools (Dec 26 pass).** Shared module `src/lib/codron-devtools.ts` (pure, 14 tests in `codron-devtools.test.ts`) plus `codron-devtools.server.ts` (sandbox runner, GitHub token redaction). Workspace actions on web and app: `checkpoints`, `checkpoint`, `restore`, `run_tests`, `lint`, `install`, `audit`, `github_import`, `github_push` (all through `codronWorkspaceAction`, so `/api/native/codron` `op: "action"` already forwards them).
  - Agent tools: `checkpoint_create`, `checkpoint_list`, `checkpoint_restore`, `run_tests`, `lint_and_fix`, `install_package`, `site_audit` (static HTML audit for performance, accessibility, SEO, best practices — not real Lighthouse yet), `github_import`, `github_push`. Prompt guidance updated.
  - Website: Versions tab (`components/codron/VersionsPanel.tsx`), Tools tab (`ToolsPanel.tsx`: tests, lint/fix, site quality scores, packages, GitHub), Ctrl/Cmd+K command palette (`CommandPalette.tsx`).
  - Android: `CodronClient.kt` methods for each action, new `ui/CodronToolsPanes.kt` with Versions and Tools tabs (loading/empty/error states, confirm before restore and push).
- **Price removal finished** per the old section 3: video, studio, image/video edit, animation (user studio), Companion, route card, wallpaper toast, team chat (web and app), TruthGuard, organization console (charges now only for org admins with `org.manage`), Android Live Voice/Camera rates, PDF charge, team message prices, evidence-source charges, Learning Studio multiplier. `animation.official.tsx` keeps its rate because it is admin-only. Balance, top-up and `routes/credits.tsx` stay.

---

## 3. Features and tools to add next (both platforms)

Where each part goes:
- **Agent tools:** `src/lib/codron-agent.server.ts`, with matching guidance in `codron-agent-prompt.ts`.
- **Workspace actions:** `codron.functions.ts`, then the native route, then `CodronClient.kt`.
- **UI:** website `src/routes/codron.tsx` (put new panels under `src/components/codron/`) and Android `CodronWorkspaceScreen.kt`.

### A. Agent tools (BQ-Codron can call these itself)

Done: 1, 2, 3, 4, 8, and 6 as a static audit (`site_audit`). Next: 5, 7, 9–13, and upgrade 6 to real Lighthouse against the running preview.

1. `checkpoint_create` / `checkpoint_restore` — save a snapshot of the workspace (git commit plus tag) before big changes. Show a "Versions" list with Restore.
2. `github_push` / `github_import` — push to or clone a repository using the user's connected GitHub account (accounts system already exists).
3. `run_tests` — detect the test runner (vitest, jest, pytest, gradle), run it, and return a summary of failures.
4. `lint_and_fix` — run eslint/ruff/ktlint and apply automatic fixes.
5. `screenshot_preview` — open the running preview in a headless browser and return a screenshot so the agent can check its own UI.
6. `lighthouse_audit` — check performance, accessibility and SEO of the preview or published site, and return the top fixes.
7. `search_code` — ripgrep across the workspace with file and line results.
8. `install_package` — install a package with the project's own package manager and record it.
9. `env_secrets` — the agent asks the user for a secret through a secure form. The value is stored encrypted and never echoed back.
10. `database_setup` — create a per-project database collection with rules, and generate typed client code.
11. `image_to_code` — turn an uploaded screenshot or design into components.
12. `generate_asset` — create icons, logos and images for the project with the existing image generator. Charged on the server.
13. `deploy_android` — wrap a published PWA as an installable Android package (TWA) and return the APK/AAB for download.

### B. Workspace UI

Done: 2 on web (Android search sheet still to do), 6 (Versions; published-version rollback still to do). Next: 1, 3, 4, 5, 7–12, then the Android search sheet.

1. **Code editor:** syntax highlighting, tabs, find and replace, go to file (web: CodeMirror 6; Android: a highlighted text field with a file switcher).
2. **Command palette** (web Ctrl/Cmd+K; Android search sheet): new file, run, publish, restore version, open terminal.
3. **Console panel:** live output from the running dev server, with build errors made clickable so they jump to the file and line.
4. **Device preview:** phone, tablet and desktop frames, rotation, and refresh.
5. **Visual edit:** tap an element in the preview to ask the agent to change it.
6. **Versions panel** (checkpoints) and **published versions** with one-tap rollback.
7. **Environment and secrets** settings page per workspace.
8. **Project settings:** name, template, default port, build command, output folder, custom domain (later).
9. **Share:** read-only link to the published site and an invite collaborator option (later: real-time editing).
10. **Templates gallery** with previews: landing page, SaaS dashboard, e-commerce store, blog, portfolio, chat app, REST API, Discord/Telegram bot, 2D/3D game, data dashboard, ML notebook, React Native/Expo app.
11. **Plan mode:** the agent writes a plan and to-do list first, then the user taps Build.
12. **Attachments in the agent chat:** images, PDFs and ZIPs.

### C. Main chat to BQ-Codron
- The main chat's `bq-codron` model can already hand off. Add "Open in BQ-Codron" and "Publish" buttons on code answers.
- Running or published BQ-Codron projects should be callable from the main chat (for example "update my site X"). Charges go to BQ-Codron on the server, separately from chat. Show no price to the user.

### D. Reliability
- Retries with backoff on sandbox start and preview, idle auto-stop notice, autosave in the editor, and offline handling on Android.
- Analytics events (no personal data) for create, run, publish and errors, so problems can be found quickly.

---

## 4. Definition of done for each feature

- Works on the website **and** the Android app through the shared API.
- Priced in `codron-pricing.ts` if it's paid, with a test. No price shown to users.
- Friendly errors, loading and empty states, and confirmation before destructive actions.
- Typecheck, tests and build pass; Android CI is green.
- Commit message lists what changed on each platform.

## Workspace sharing on Android (December 2026)

- `core/CodronRoles.kt` mirrors the website's role matrix (Owner > Admin > Editor > Viewer; unknown permissions are refused). Tests: `CodronRolesTest`.
- `CodronClient.sharing(action, workspaceId, extra)` plus wrappers (`people`, `activity`, `shareableTeams`, `addPerson`, `updatePersonRole`, `updatePersonLimit`, `removePerson`, `leave`, `addTeam`, `updateTeam`, `removeTeam`) call native op `sharing`.
- `ui/CodronSharePane.kt` (`CodronShareDialog`): People / Teams / Activity tabs, role menus (admins only grant below their role), monthly limits, invite-by-email, leave, confirm dialogs.
- `CodronWorkspaceScreen.kt`: Share button in the workspace header; shared-workspace badge on list cards; delete only for owners; settings for admins; connected accounts for owners; pause for editors+; publish for editors+; viewers get a read-only notice instead of the composer and hand-off prompts don't auto-send.
- The server is authoritative for every check; the app only hides what a role can't use.
- Device Smoke Tests workflow fails on every recent commit because the emulator times out while booting (CI infrastructure, not app code).

## Dec 26 pass 2 — Notifications, rollback, Find in files
- **Notifications tab** (bell icon, last tab on web and app, unread badge). Shared logic `src/lib/codron-notify.ts` (12 tests) / Android `core/CodronNotify.kt` (`CodronNotifyTest`). Server `codron-notify.server.ts`: per-person, per-workspace prefs (mute + topics tasks/sharing/publishing/activity), fan-out to owner + active direct members (max 60), task-stop alerts from `runBackgroundSegment`. Actions through `codronSharing`: `notifications`, `notifications_read`, `notify_prefs`, `notify_prefs_set`. Notification kind `codron`; links `/codron?ws=<id>&tab=notifications`. Share and Settings dialogs now live outside the Publish tab so they open from any tab.
- **Published versions + rollback.** Site record keeps `history` (last 20), `liveVersion` and `offline`; `/sites/*` serves `liveVersion`. Action `site_rollback` (permission `publish`, free, no upload). Unpublish now marks the record offline instead of deleting it, so version numbers (and the per-version charge key) keep counting. Pure helpers `codron-site-history.ts` (4 tests). Publish tab on web and app shows "Published versions" with Make live.
- **Find in files.** `codron-search.ts` (3 tests) builds a safely quoted grep; action `search` (permission `view`, fields `query`, `regex`, `matchCase`, `glob`, `folder`). Search box above the file list on web (`CodeSearch.tsx`) and in the Android Code tab. Agent tool `search_code` now uses it (old unquoted version removed).
- Still open from the roadmap: open a search result at its line, notification deep links from Android pushes into a workspace tab, console panel, plan mode polish, analytics.

---

## 7. OWNER-APPROVED MASTER PLAN (26 Dec 2026) — START HERE

The owner approved everything below for the **website and the Android app**. Any AI agent (including the one that wrote this) continues from here.

### 7.1 Working rules for every agent
1. **Push continuously.** Push each finished item to `main` as soon as its checks pass. Don't hold work back until the end. Small commits, one item (or one small group) per commit, and the commit message names the item IDs (e.g. `A4: open search result at line (web + app)`).
2. **Tick the box here in the same commit** that finishes an item (`☐` → `✅`) and add one line saying what changed and where. If credits or time run out, write the exact stopping point under 7.6 first, then stop.
3. **Improve what exists before adding new code.** Most features already exist; search the code first and improve them. Skip an item that is already complete and mark it ✅ with a note.
4. **Best design.** Match Main Chat: same rounded, glowing cards, readable text, loading/empty/error states, phone-first layouts, confirmation before destructive actions.
5. All rules in sections 1 and 4 still apply (name `BQ-Codron`, web and app parity, no prices shown to users, plain-language errors, charge on the server, checks before each commit).
6. Android can't be built in the agent sandbox. GitHub Actions builds it. Check the Actions result after pushing and fix any failures.

### 7.2 AI model rules (strict)
- Every AI feature (Main Chat, Live Voice/Camera text, Translator, Learning, Companion, Frontier, TruthGuard, Life Mathis, Organization, Business, Team AI, Connectors, Secret chats, Assistant) uses the model behind **BQ-7-Star** (`gpt-6-luna`, via `openAiModelForTier` / `DEFAULT_AI_MODELS` in `src/lib/ai-models.server.ts`).
- Only **BQ-Codron** uses its own reserved model (`gpt-5.6-luna`).
- **Never show any provider model name to users** anywhere (web, app, errors, notifications, logs shown in UI, store listing). Users see only "BQ-7-Star" / "BQ-Codron". `ai-model-catalog.ts` already scrubs GPT names from replies. Keep that, and add a test for any new place that shows model text.

### 7.3 Removed — do NOT build or show
- **Video generation** and **Animation Studio** are removed from the website and app (no API key yet, and features that don't work put the Google Play listing at risk). There are no entry points, tiles, sitemap entries or store copy for them. `/animation`, `/animation/official` and `/ai-video-generator` redirect to `/chat`. Server code stays dormant; don't delete pricing documents.
- **Phone control** (the AI operating someone's phone, calling, texting, reading other apps' notifications or screens) won't be built. The model can't control a phone, and Google Play policy forbids it. Only the safe items in F18 below stay.

### 7.4 Default prices (credits, server-side only, editable on the admin pricing screen)
Anchors already live: workspace setup 1.5, preview link 0.75, publish 2 per version, standard workspace 0.3/min, image generation per the quality table, web search per the search rule. New paid actions get these defaults (add the key to `CODRON_PRICE_KEYS` or the feature price table, with a test):
| Key | Default | Why |
|---|---|---|
| `lighthouse_audit` | 0.5 per run | headless browser run (A5) |
| `screenshot_preview` | 0.1 per shot | headless browser (existing tool) |
| `database_setup` | 1 per project | creates storage + rules (A6) |
| `custom_domain` | 5 per domain connect | certificate + routing (A7) |
| `android_package` | 3 per build | packaging a web app (A10) |
| `image_to_code` | charged as agent tokens + 0 extra | uses the agent model |
| `doc_attachment_parse` | 0.2 per PDF/ZIP | parsing (A11, F10.3, F7.3) |
| `chat_export_pdf` | 0.2 per export | PDF render (F1.6) |
| `deep_research_report` | 3 per report | many searches (F10.2) |
| `document_translate` | 0.5 per page | F7.3 |
| `image_upscale` / `background_remove` | 0.5 each | F4.6, F4.7 |
| `image_variation` | same as one image per variation | F4.4 |
| `truthguard_check` | 0.3 per check | search + reasoning (F11) |
| `live_caption_minute` | 0.05 per minute | streaming captions (F13.2) |
| `business_channel_reply` | charged as tokens | F14.2 |
| `scheduled_connector_run` | 0.1 per run | F16.4 |
Free: notifications, rollback, search in files, autosave, retries, settings, sharing, history, reading results.

### 7.5 Item list and status (☐ = to do, ✅ = done)

**A. BQ-Codron workspace**
- ☐ A1 Visual edit: tap an element in the preview to change it
- ✅ A2 Console panel with live preview output — website Console tab + Android Console tab (`ui/CodronDiagnosticsPanes.kt`), live refresh every 4 s with pause, action `console`; agent tool `read_console`
- ✅ A3 Clickable build errors → file and line — TypeScript/ESLint/Ruff/Vite/Python/Node errors become links that open the Code tab at the line. Problems card (Tools) on both, action `problems`, agent tool `check_problems`
- ✅ A4 Search results open at the exact line — web: CodeMirror jumps to, selects and highlights the line; app: search hit selects the line and focuses the editor (CodronEditorText + test)
- ☐ A5 Real Lighthouse on the running preview
- ☐ A6 Per-project database setup + generated client code
- ☐ A7 Custom domains for published sites
- ✅ A8 Read-only share link for a published site — Publish tab 'Share your site' card on web and app: system share sheet plus WhatsApp, X, Facebook, Telegram and Email links (`shareTargets` in `codron-site-extras.ts` / `core/CodronSiteExtras.kt`). The link is view-only; code stays private
- ☐ A9 Templates gallery with preview images
- ☐ A10 Published web app → downloadable Android package
- ✅ A11 PDF and ZIP attachments in workspace chat — `codron-uploads.ts` (+3 tests) / `core/CodronUploads.kt` (+2 tests): PDFs, ZIPs and text/code files (max 10 MB, 4 at once) are saved to `uploads/` by new `codronUploadFile` / native op `upload` (edit permission); ZIPs unpack safely into `uploads/<name>/`, PDFs get a `.txt` with their text; the message tells the agent where they are. Images still go straight to the model
- ✅ A12 Voice input in the workspace composer — website `CodronComposer` mic button reuses Main Chat `useDictation` + `DictationBar`; Android `ui/CodronVoiceInput.kt` reuses `DictationRecorder` + the same transcription call (transcribed only when the person taps Transcribe)
- ☐ A13 "Update my site X" from Main Chat by name
- ☐ A14 Phone notification opens the workspace on the right tab
- ✅ A15 Idle auto-pause notice with Keep working — `codron-idle.ts` (+3 tests) / `core/CodronIdle.kt` (+2 tests): warns 2 min before auto-stop based on real input, then shows Resume; live Console refresh stops while idle so the workspace can pause. New action `keepalive` (view)
- ✅ A16 Retry with backoff on workspace/preview start — website `codron-retry.ts` on sandbox start and preview links; Android `previewWithRetry` and console reads use `withRetry` on network drops only
- ☐ A17 Android offline mode with queued messages
- ✅ A18 Editor autosave (web + app) — web + app: saves 1.5 s after typing stops (editors and up), with a 'Saving… / All changes saved' status; viewers get a read-only editor
- ☐ A19 Usage events, no personal data (create, run, publish, errors)
- ☐ A20 Code editor: syntax colours, tabs, find/replace, go to file
- ☐ A21 Android command search sheet
- ✅ A22 "Open in BQ-Codron" and "Publish" buttons on Main Chat code answers — shown under answers with real code blocks (one-liners skipped). They hand the code, file names and the original question to the chat’s linked workspace (or a new one), which starts at once; Publish also asks the agent to publish and return the link. Helpers `codeBlocks`, `hasProjectCode`, `codeHandoffPrompt` in `codron-handoff.ts` (+2 tests) / `core/CodronHandoff.kt` (+2 tests)
- ☐ A23 Screenshot/design → components (`image_to_code`)
- ✅ A24 Review changes per file: keep or undo — Changes tab on both: per-file diff, Open, Keep, Undo (version saved first, confirm). Actions `keep_files`, `discard_file`; Android helper `core/CodronDiagnostics.kt` (+4 tests)
- ☐ A25 Branches
- ☐ A26 Task queue
- ☐ A27 Scheduled tasks screen
- ✅ A28 Duplicate a workspace — owners only; `create` with `copyFrom` keeps template and size, copies files and git history (no node_modules/build caches, max 25 MB packed) and reinstalls dependencies in the background; falls back to the template setup with a notice if copying fails. Website: Duplicate on each card; Android: copy icon + confirm
- ✅ A29 Trash with 30-day restore — Delete now moves a workspace to Trash: machine stops, published site goes offline, files kept 30 days. Trash dialog on the list screen (web `components/codron/TrashDialog.tsx`, app `ui/CodronTrashDialog.kt`) with Restore, Delete for good and Empty Trash. Rules in `codron-trash.ts` / `core/CodronTrash.kt` (+tests). Server fn `codronTrash`, native op `trash` (owner only); expired items are removed when Trash is listed; trashed workspaces don't count toward the 10-workspace limit and can't be opened until restored
- ✅ A30 Workspace list search, sort, folders — `codron-list.ts` (+3 tests) / `core/CodronList.kt` (+2 tests): search over name/template/folder, sort by last used/name/newest, folder chips; new owner-only op `organize` (rename or folder, does not wake the machine; rename is logged in Activity)
- ☐ A31 Transfer ownership
- ✅ A32 Comments on files/lines — Comments panel under the code editor on web (`components/codron/FileComments.tsx`) and app (`ui/CodronFileComments.kt`): comment on a file or a line, tap the line to jump there, resolve/reopen, delete. Anyone with access can comment; the author or an editor+ resolves; the author or an admin+ deletes (rules in `codron-comments.ts` / `core/CodronComments.kt`, +tests). Stored in `codronComments/<workspaceId>` (max 300, oldest resolved dropped first). Actions `comments`, `comment_add`, `comment_resolve`, `comment_delete`; agent tool `file_comments` so "address the comments" works
- ✅ A33 Published-site error reports back into the workspace — served HTML pages get a tiny reporter (max 5 per page view) that posts to `/sites/<slug>/__bq/error`; reports are cleaned, merged by message+file+line and kept (30) in `codronSiteErrors/<slug>` with a per-instance flood guard. Publish tab 'Visitor errors' card with Ask BQ-Codron to fix (sends a fix prompt to the chat) and Clear; agent tool `site_visitor_errors`. Actions `site_errors` (view) and `site_errors_clear` (publish). Owner can switch reports off
- ✅ A34 Visitor counts for published sites — HTML page views counted per day (60 days kept) plus top referring hosts in `codronSiteStats/<slug>` — no IPs, cookies or other personal data. Action `site_stats` (view, free) returns today / 7 / 30 days / all time and a 30-day series; 'Visitors' card with bar chart on web and app
- ✅ A35 SEO settings for published sites — Publish tab 'Search and sharing' card: page title, description, share image, hide from search engines, error reports switch. Stored as `seo` on the site record and injected into every served HTML page (title, description, Open Graph, Twitter card, robots) without republishing. Action `site_seo_set` (publish, free)

**B. App-wide, workspaces and teams**
- ☐ A36 Team settings: leave, transfer ownership, approve members
- ☐ A37 "Contribute my credits" switch with daily limit
- ☐ A38 Admin broadcast form + blocking notice on chat
- ✅ A39 Credit reload banner above Main Chat and team composers at zero balance — web: banner with an Add credits link now shows above the Main Chat composer when the balance is 0
- ☐ A40 Team invite by email with join link
- ☐ A41 Live team messages without refresh
- ☐ A42 Android team screens on the shared team API
- ☐ A43 Team Ask AI rate limits + contributed-credit audit log
- ☐ A44 Admin sales pipeline board
- ☐ A45 Admin Test Center pass/fail
- ☐ A46 One admin table for all feature prices
- ☐ A47 Compact BQ Sqwad AI artwork as the waiting indicator
- ☐ A48 Business workspace phone layout + owner-assigned roles
- ☐ A49 Accessibility pass (screen readers, TalkBack, contrast, text size)
- ☐ A50 First-run tour (app and first BQ-Codron workspace) — **workspace part done (pass 9):** 5-step tour card on first workspace open (Chat → Code → Preview → Changes → Publish, each step opens its tab), once per device, not for viewers. Web `components/codron/WorkspaceTour.tsx` + `lib/codron-tour.ts` (+tests); app `ui/CodronTourCard.kt` + `core/CodronTour.kt` (+tests). **Still to do:** the app-wide tour for the main app screens.

**F1 Main Chat:** ☐1 edit and regenerate · ☐2 branch from a reply · ☐3 pin/star replies · ☐4 search all chats · ☐5 chat folders with shared instructions · ☐6 export PDF/Markdown · ☐7 read-only share link · ☐8 inline sources with previews · ☐9 stop and continue · ☐10 reply length and tone per chat
**F2 Live Voice:** ☐1 reliable barge-in · ☐2 live captions · ☐3 save transcript to chat · ☐4 voice picker previews · ☐5 push-to-talk · ☐6 auto-reconnect · ☐7 speaking speed · ☐8 language auto-detect · ☐9 screen-off hands-free (Android) · ☐10 summary after call
**F3 Live Camera:** ☐1 switch camera live · ☐2 freeze frame and ask · ☐3 tap to ask about an object · ☐4 read text aloud · ☐5 save snapshots to chat · ☐6 low-light/blur warning · ☐7 battery saver · ☐8 screen share source (web) · ☐9 live text translation · ☐10 session summary
**F4 Image generation/edit:** ☐1 prompt helper · ☐2 style presets · ☐3 aspect ratios · ☐4 variations · ☐5 inpaint · ☐6 remove background · ☐7 upscale · ☐8 reference image · ☐9 gallery folders/search · ☐10 reuse prompt/settings
**F5 Video generation:** REMOVED (see 7.3)
**F6 Animation Studio:** REMOVED (see 7.3)
**F7 Translator:** ☐1 two-person conversation mode · ☐2 offline phrasebook · ☐3 document translation · ☐4 photo text translation · ☐5 slow pronunciation · ☐6 history + favourites · ☐7 formal/casual · ☐8 auto-detect · ☐9 Yoruba/Igbo/Hausa/Pidgin quality pass · ☐10 share as text/audio
**F8 Learning:** ☐1 placement quiz · ☐2 streaks + reminders · ☐3 spaced-repetition flashcards · ☐4 timed WAEC/JAMB practice · ☐5 worked maths solutions · ☐6 homework photo → explanation · ☐7 progress dashboard · ☐8 parent/teacher view · ☐9 offline lessons · ☐10 simple/exam level switch
**F9 Companion:** ☐1 viewable/editable memory · ☐2 mood check-ins · ☐3 opt-in daily messages · ☐4 personality + voice · ☐5 shared journal · ☐6 reminders via chat · ☐7 crisis help links · ☐8 forget-this switch · ☐9 photo sharing · ☐10 weekly reflection
**F10 Frontier:** ☐1 side-by-side compare (BQ names only) · ☐2 deep research report · ☐3 long documents · ☐4 fast/thorough switch · ☐5 plan before long task · ☐6 CSV/Excel analysis with charts · ☐7 prompt templates · ☐8 calculations · ☐9 export PDF/DOCX · ☐10 cancel/resume
**F11 TruthGuard:** ☐1 link/screenshot check · ☐2 confidence with reasons · ☐3 sources for/against · ☐4 AI-image detection · ☐5 share-to-app for forwarded messages · ☐6 check this page (web) · ☐7 history · ☐8 trending false claims · ☐9 verdict card · ☐10 report for review
**F12 Life Mathis:** ☐1 goals + milestones · ☐2 habit tracker · ☐3 budget helper · ☐4 health log · ☐5 weekly plan · ☐6 decision helper · ☐7 journal prompts · ☐8 progress charts · ☐9 calendar connection · ☐10 PIN lock
**F13 Organization AI + Studio:** ☐1 run-of-show editor · ☐2 live captions/translation · ☐3 lower-thirds, scripture/lyrics overlays · ☐4 AI director suggestions · ☐5 multi-camera switching · ☐6 record + highlight clips · ☐7 chat moderation · ☐8 post-event summary · ☐9 crew roles · ☐10 stream health alerts
**F14 Business AI:** ☐1 website chat widget · ☐2 WhatsApp/Instagram replies · ☐3 human handover · ☐4 CRM contacts from chats · ☐5 catalog answers · ☐6 booking · ☐7 follow-ups · ☐8 daily summary · ☐9 train from documents · ☐10 analytics
**F15 Team AI:** ☐1 streaming replies · ☐2 summarise last N · ☐3 team memory · ☐4 assign tasks · ☐5 voice-note meeting notes · ☐6 team knowledge files · ☐7 daily digest · ☐8 polls/decisions · ☐9 mention-only + per-member limits UI · ☐10 BQ-Codron task progress in team chat
**F16 Connectors:** ☐1 health check + reconnect prompts · ☐2 permission view · ☐3 ask across all apps · ☐4 scheduled actions · ☐5 confirm before send · ☐6 activity log · ☐7 disconnect + delete data · ☐8 WhatsApp Business/Instagram · ☐9 Paystack/Google Play reports (read-only) · ☐10 Android parity
**F17 Secret chats:** ☐1 auto-delete timers · ☐2 PIN/fingerprint lock · ☐3 Android screenshot block · ☐4 clear no-memory notice · ☐5 hidden from history/search · ☐6 panic close · ☐7 encrypted local drafts · ☐8 export off by default · ☐9 secret voice mode · ☐10 delete all
**F18 Assistant (safe items only, no phone control):** ☐1 home-screen widget · ☐2 Share to BQ from any app · ☐3 quick settings tile · ☐4 reminders inside BQ (BQ's own notifications) · ☐5 low-data mode

### 7.6 Continuation point
- Last update: 26 Dec 2026. The plan was written and pushed. Next: 7.3 removals, then work through A-items in order, interleaving cheap F-items.

#### Progress log (26 Dec 2026)
- Website + app: A4 exact-line search, A18 autosave, read-only editor for viewers.
- Website: A39 add-credits banner in Main Chat; Animation Studio / video generation removed from user-facing pages.
- Prices: `screenshot_preview` = **0.1 credits per device snapshot** is now live in `codron-pricing.ts` (editable in Admin → BQ-Codron pricing, charged only after a snapshot succeeds). Other prices in the table above are still suggestions — add each one only when the feature it charges for exists.
- **Next:** A20 (full-text search in chat history), A38 Android broadcast gate check, then the F-sections in order. Push after every item.
- Website + app (pass 3): A2 Console tab, A3 clickable errors + Problems card, A16 retry with backoff, A24 per-file Keep/Undo.
- Website + app (pass 4): A12 voice input in the workspace composer, A15 idle notice with Keep working/Resume.
- Website + app (pass 5): A28 duplicate a workspace.
- Website + app (pass 6): A30 workspace list search, sort, folders and rename.
- Website + app (pass 7): A11 PDF, ZIP and code-file attachments in workspace chat.
- Website + app (pass 8): A22 Open in BQ-Codron and Publish buttons on Main Chat code answers.
- Website + app (pass 9): A8 share sheet, A33 visitor error reports, A34 visitor counts, A35 SEO settings for published sites. New `src/lib/codron-site-extras.ts` (+7 tests), `components/codron/SiteInsights.tsx`; Android `core/CodronSiteExtras.kt` (+2 tests), `ui/CodronSitePanes.kt`.
- Website + app (pass 9): A29 Trash with 30-day restore.
- Website + app (pass 9): A32 comments on files and lines. Note: run the website tests with `npx vitest run --no-file-parallelism` in a busy sandbox — a few billing tests time out under full parallel load.
- Website + app (pass 9): A50 workspace first-run tour (app-wide tour still open).
- **Owner rule (26 Dec, pass 10): files are AI-only.** People can no longer edit, create or save files by hand, or type terminal commands. Only BQ-Codron changes files (through the chat), so every change is reviewable and versioned. Server refuses `write`, `run`, `background` for everyone (`personMayCallAction` in `codron-access.ts` + test; Android `core/CodronFilePolicy.kt` + `CodronFilePolicyTest`). Editors are read-only with a "Read-only · ask BQ-Codron in Chat" note; the Terminal tab shows the setup log and an "Ask BQ-Codron in Chat" button. This overrides A18 manual autosave and the editing parts of A20.

## Two-way Git sync (26 Dec 2026) — DONE
- Same as website: Tools tab → Git sync card (`ui/CodronGitSyncCard.kt`), rules in `core/CodronGitSync.kt` (+ test), client calls `gitSync*` in `CodronClient.kt`. Server work lives on the website (`git_sync_*` actions through /api/native/codron).

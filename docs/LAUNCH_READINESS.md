# Spartan — Launch Readiness Report (2026-07-09; re-verified 2026-07-13 for 1.1.0)

Verdict from a 4-dimension multi-agent audit (security/privacy, store policy, code correctness,
docs truthfulness) plus fresh build evidence, covering both platforms.

## 1.1.0 delta (2026-07-13)

Two features landed after the original audit, both re-verified with the same gauntlet
(unit tests · lint · debug + androidTest + R8 release builds all green):

1. **WHOOP CSV import** — the user's real data with zero credentials (Connections → Import WHOOP
   export). Fully local; adversarially reviewed (25-agent pass, 2 major + 11 minor findings fixed);
   e2e-verified on an emulator with a real 45-day export. Privacy policy updated for the new data
   categories (incl. journal flags). This resolves the old "sample-data-only 1.0" listing caveat:
   the listing can now truthfully say real WHOOP data works via CSV import.
2. **Guided training videos** — every generated training activity links a specific follow-along
   YouTube video (large channels only; every URL verified live via oEmbed), and each trainable
   metric has a "Train this metric" section that flags out-of-range readings and hands the user
   the sessions that target that number. Opening a video is an explicit user tap that leaves the
   app; Spartan itself still makes no network calls. Clinician-first metrics (ApoB, Lp(a), CAC)
   and pain/clinician activities deliberately get no video.

Version bumped to 1.1.0 (versionCode 2).

## Verdict

**Android: NOT READY TO SUBMIT.** The 6 human/account steps below are needed, but they do not
cover every gate. Submit only once every row of the release ledger (RELEASE_EVIDENCE.md) has
passed on the final candidate or the owner has accepted it, and the owner has lifted the
distribution hold (ledger O13). Beyond the 6 steps:

- Step 2's commit makes a new candidate. Step 3's build and inspection cover the checks behind
  E01 and E15–E21, apart from E17's match against the store inventory, which is checked
  separately; the emulator acceptance (E02–E14) must also run again on its QA copy.
- E07 failed on the `7a7d86d` build: just after midnight the evening reflection sheet opened for
  the new day. It needs its own fix and test. E09 failed too: at 200% text on a small screen,
  some titles break inside a word. E13 stays open until a candidate run checks stored tokens,
  with the instrumented tests of RELEASE_EVIDENCE step 6.
- RELEASE_CHECKLIST §1 also asks for the release tests under conflicting configuration, the
  Security gate and an on-device SafetyEngine copy pass. V2_STORE_READINESS asks for the privacy
  controls, export destination notice included, to be checked on the final release build.
- COMPLIANCE.md's release review requirements apply as well, among them a review of all visible
  copy, charts, accessibility descriptions, screenshots, notifications, hidden or restored routes
  and exports for clinical or prediction claims, and confirming the target audience, jurisdiction,
  developer identity, retention commitments and legal duties, with qualified advice as needed,
  before publication.
- The human reviews H01–H06 and the owner rows O05 and O08–O10 are open.

Even then the app cannot be *live* on Google Play tomorrow: new apps and health-category apps go
through Play review (typically days for a first submission).

**iOS: core is built and validated; the app shell needs one Xcode pass.** The entire coaching
domain (same rules, thresholds, copy, and safety engine) is ported to `ios/SpartanKit` and
**verified on this machine — 27 tests / 30,413 assertions / 0 failures**, including the 756-plan
eval sweep. The SwiftUI app layer (~1,500 lines: check-in hero, connections/consent, onboarding,
settings, JSON persistence, quiet-hours notifications) is source-complete but **compile-unverified**
(no Xcode on this machine — Command Line Tools only). Same App Store reality: Apple review is
typically 24–48h+; live tomorrow is not plausible for a first submission.

## Audit evidence (Android)

- Fresh full gauntlet green after audit fixes: 73 unit/Robolectric tests · 0 lint errors ·
  debug + androidTest + R8 release (~3.2 MB) all build.
- Verified clean: no secrets ever committed (history checked); minimal permissions; cleartext
  disabled; backup exclusions match policy; zero PHI-capable log statements; tokens never in
  Room/URLs; exported components all justified; blocked-phrase safety engine enforced over all
  generated coaching copy.
  December 2026 recheck: the exported components include Health Connect's `HealthDataSdkService`,
  which has no permission and verifies its caller's package in code (keeping it is an open owner
  decision), and the `DUMP`-protected `DiagnosticsReceiver` and `ProfileInstallReceiver`. See
  [release evidence](RELEASE_EVIDENCE.md).

## Fixed during this audit (were real findings)

1. **[BLOCKER→fixed]** In-app privacy text falsely claimed "no network calls or API keys included"
   while the binary declares INTERNET + ships the OAuth/REST stack → rewritten truthfully.
2. **[RISK→fixed]** Disconnect/delete didn't clear OAuth tokens (policy said it did) →
   `disconnectWhoop/Calendar` and `deleteAllLocalData` now call the auth managers' `disconnect()`.
3. **[RISK→fixed]** AppAuth claimed the whole `spartan://` scheme, colliding with
   `spartan://today|connections` deep links → OAuth moved to its own `com.spartan.oauth` scheme
   (repo-wide: BuildConfig, .env.example, docs).
4. **[RISK→fixed]** Play listing implied live WHOOP sign-in works in 1.0 → reworded ("coming in an
   update"); privacy policy "per-source purge" overclaim reworded; unused `logging-interceptor`
   removed from release deps.

## Remaining HUMAN steps for Android submission

1. Google Play developer account + create the app (fee if new account).
2. Add the developer identity and a monitored support and privacy contact to PRIVACY_POLICY.md and
   Console (ledger O01; the checklist's `support@spartan.app` is a placeholder). Host the policy at
   a public URL and commit the URL as the `SPARTAN_PRIVACY_POLICY_URL` default in
   `app/build.gradle.kts` (RELEASE_CHECKLIST §3, ledger O02): the candidate takes the policy link
   only from the committed default. Decide the version (O11) and `HealthDataSdkService` (O12)
   first; a change to either belongs in the same code change, before the build.
3. Generate the upload keystore (RELEASE_CHECKLIST §2.1). Build the candidate from that commit with
   `scripts/release-evidence/build_candidate.sh --sign-qa`, which also makes the QA copy for device
   tests and screenshots. Inspect it with `scripts/release-evidence/inspect_artifacts.py
   --candidate`, and sign a copy of the inspected AAB outside Gradle (§3, ledger O06 in
   RELEASE_EVIDENCE.md).
4. Produce store assets: 512px icon PNG, 1024×500 feature graphic, and the seven 9:16 screenshots
   of VISUAL_AND_VIDEO_GUIDE's shot list (an eighth is optional), taken from the candidate's QA
   copy on an emulator or a test device with no personal data, in sample mode ("Explore a sample
   day") (PLAY_STORE_LISTING, Console preparation).
5. Play Console forms: content rating, health-apps declaration (O03), and Data safety, reviewed SDK
   by SDK (O04, V2_STORE_READINESS).
6. **Physical-device smoke test of the candidate's QA copy** (10-item list, §6.3), before any
   upload; an upload waits for the owner to lift the hold (O13). An earlier minified QA build
   installed and launched on a physical phone on December 12, 2026 (DAYBREAK_BUILD.md). QA copies
   of the `7a7d86d` build have run only on emulators, and the final candidate, built after step 2's
   commit, does not exist yet. Use a test device with no personal data: the list deletes local
   data (§3).

## Remaining steps for iOS submission

1. On a Mac with Xcode: `brew install xcodegen && cd ios/SpartanApp && xcodegen generate` → build,
   fix any compile drift in the SwiftUI layer (domain layer is already test-verified), run
   `swift test` on SpartanKit (XCTest works under full Xcode).
2. Apple Developer Program account, bundle id, automatic signing, archive → TestFlight.
3. App Store Connect: listing (written: `ios/docs/APP_STORE_LISTING.md`), privacy nutrition labels
   (written: `APP_STORE_PRIVACY_LABELS.md`), review notes for Guideline 5.1.3 (health) explaining
   sample-data mode. Checklist: `ios/docs/IOS_RELEASE_CHECKLIST.md`.

## Accepted risks (documented, not blocking a sample-data 1.0)

- Warm-app deep-link tap may not renavigate (cold start works; Today is the start tab) — verify in
  the device smoke test; fix queued.
- Snooze that lands inside quiet hours (22:00–07:00) is intentionally silent; the activity still
  reappears as PLANNED. Documented behavior.
- `WHOOP_CLIENT_SECRET` flows through BuildConfig — blank in the mock build; must move to a
  backend/PKCE-only flow before real WHOOP ships (flagged in checklist).
- Instrumentation tests run in CI's API 34 emulator job and, for a candidate, on a disposable
  emulator (RELEASE_EVIDENCE step 6), never on a phone with personal data.
- ViewModel captures "today" at construction; multi-day background sessions refresh via the 04:00
  worker. Edge accepted for 1.0.

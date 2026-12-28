# Spartan — iOS App Store release checklist

The engineer's step-by-step path from this repo to a live App Store listing.

Scope: **Spartan iOS 1.0.0** (bundle id `com.spartan`, build 1 — keep the bundle id identical to
whatever `ios/SpartanApp/project.yml` declares; they must match App Store Connect exactly).
Companion documents: [APP_STORE_LISTING.md](APP_STORE_LISTING.md) (store copy, matched to the app on 2026-12-28),
[APP_STORE_PRIVACY_LABELS.md](APP_STORE_PRIVACY_LABELS.md) (App Privacy answers + privacy
manifest), [docs/PRIVACY_POLICY.md](../../docs/PRIVACY_POLICY.md) (must be iOS-adapted and hosted
at a public URL), and the Android counterpart
[docs/RELEASE_CHECKLIST.md](../../docs/RELEASE_CHECKLIST.md).

**The owner must supply a monitored support contact, a support page and a public privacy-policy address.
None exists yet, and no placeholder may be submitted.**

---

## 0. Where this stands

The app has **not been compiled with Xcode or run on an iPhone or in the Simulator**. On a Mac with
Command Line Tools only, the following was checked on 2026-12-28:

- The rules, words and storage pass their tests, and 1,500 made-up days give the same plan as Android.
- Every screen compiles for macOS and was drawn and looked at in light, dark and large text, 320 and
  393 points wide.
- The iOS-only code type-checks against the Mac's own copy of UIKit. That is not an iOS build.

App Review usually takes a day or two, and longer for some first submissions. Its timing and its answer
are not in our control.

## 1. Apple Developer Program enrollment

- [ ] Enroll at developer.apple.com/programs (USD 99/year). **Individual** enrollment usually
      activates in 24–48 hours. **Organization** enrollment requires a D-U-N-S number and legal
      entity verification — budget days to weeks. Start this before anything else; nothing below
      works without it.
- [ ] Decide who owns the account (it owns the app's identity forever) and enable two-factor
      authentication on the Apple ID.
- [ ] Accept the latest Apple Developer Program License Agreement in App Store Connect (uploads
      silently fail on an unaccepted agreement).

## 2. Bundle id, signing, capabilities

- [ ] **Register the bundle id**: developer.apple.com → Certificates, Identifiers & Profiles →
      Identifiers → new App ID, explicit (not wildcard), `com.spartan`, platform iOS.
- [ ] **Capabilities: none beyond defaults.** Spartan 1.0 uses local notifications only (no push
      entitlement needed), no HealthKit, no App Groups, no iCloud. Do not add HealthKit "for
      later" — an unused HealthKit entitlement invites review questions the app cannot answer.
- [ ] **Signing: let Xcode do it.** In the generated project, Signing & Capabilities → check
      "Automatically manage signing", select the team. Xcode creates and rotates the development
      and distribution certificates and provisioning profiles. Do not hand-manage certificates
      for a one-app, one-team setup.
- [ ] Confirm `ITSAppUsesNonExemptEncryption` is set to `NO` in the Info.plist (the app uses only
      standard TLS, which is exempt) — this skips the export-compliance question on every upload.

## 3. Pre-flight code checklist

- [ ] **SpartanKit green.** From `ios/SpartanKit`: `swift run SpartanChecks`, and `swift test` where
      Xcode is installed (it has not been run yet: the same tests, through XCTest).
- [ ] **Generate and build the app.** Requires a Mac with full Xcode (not just Command Line
      Tools):
  ```bash
  brew install xcodegen
  cd ios/SpartanApp
  xcodegen generate
  open SpartanApp.xcodeproj
  ```
  Build for a simulator, then for "Any iOS Device (arm64)".
- [ ] **Data sources confirmed.** 1.0 reads only the WHOOP CSV files the person picks, or the sample day
      they ask for, which is labeled on every tab that shows it. Confirm **zero network requests** with
      Xcode's network instrument, including one import.
- [x] **App icon replaced** with full-bleed artwork, from `docs/assets/store/source/icon.html`. Still to
      see: how it looks on a real Home Screen.
- [ ] **Privacy policy address set** in `SpartanPrivacyPolicyURL` in `project.yml`, and its link on the
      Privacy page opens it.
- [ ] **No secrets tracked.** Same rule as the repo root: only `.env.example` placeholders may be
      committed. `git ls-files | grep -iE '\.env$|\.env\.local|\.p8|\.p12|\.mobileprovision'`
      must come back empty.
- [ ] **Version/build set.** Marketing version `1.0.0`, build `1`. Every subsequent upload to the
      same version needs a strictly higher build number.
- [ ] **Privacy manifest present** (`PrivacyInfo.xcprivacy`) and consistent with
      [APP_STORE_PRIVACY_LABELS.md](APP_STORE_PRIVACY_LABELS.md) — missing required-reason API
      declarations are an automatic upload rejection.
- [ ] **SafetyEngine copy pass.** Spot-check generated plan text on a device or simulator:
      wellness framing only, no diagnosis, the clinician-referral nudge renders as "talk to a
      clinician", never a diagnosis. Same rule ids, thresholds, and copy as Android — if the two
      platforms disagree, stop and fix before shipping either.
- [ ] **What only an iPhone can show**, on a small and a large one, in light, dark and the largest text:
  - The clock and signal stay readable over each tab's color, and pulling past the top or bottom shows
    that color.
  - The date and "Sample data" in the top bar are not cut or restyled by the system.
  - Import from Files and from iCloud Drive: one file, all four, an unzipped folder's files, a wrong file,
    and Cancel. Both dates on Today are right afterwards.
  - Turning reminders on asks once. Allow, deny, then allow in Settings. The morning and evening notes and
    a snoozed step arrive on time, nothing arrives between 10 PM and 7 AM, and a locked phone shows only
    the generic words.
  - Check off a workout from its sheet: the sheet closes and "How was it?" opens.
  - Snooze, Skip and Add each offer Undo, above the tab bar.
  - Force-quit and reopen: everything is as it was. Leave it open past midnight: the new day appears.
  - Export opens the share sheet with `spartan-export.csv`. Delete returns to the welcome page and
    clears pending reminders.
  - Lock the phone during an import. Nothing is lost.
  - VoiceOver can go from the welcome page to a checked-off step, reads the chart day by day, and the
    steppers adjust with a swipe. Reduce Motion shows the score in place.
  - Restore a backup to another phone: no Spartan data comes with it.
  - Airplane mode, start to finish.

## 4. Archive and upload

- [ ] In Xcode: select the "Any iOS Device (arm64)" destination → Product → **Archive**.
- [ ] Xcode **Organizer** opens with the archive → **Validate App** first (catches signing,
      icon, and privacy-manifest problems in minutes instead of after review) → then
      **Distribute App** → App Store Connect → Upload. Automatic signing handles the
      distribution certificate and profile.
- [ ] Wait for processing in App Store Connect (minutes to ~an hour). The build then appears
      under TestFlight and becomes selectable for the release.
- [ ] CLI alternative for repeatability (optional):
  ```bash
  xcodebuild -project SpartanApp.xcodeproj -scheme SpartanApp \
    -destination 'generic/platform=iOS' archive -archivePath build/SpartanApp.xcarchive
  xcodebuild -exportArchive -archivePath build/SpartanApp.xcarchive \
    -exportOptionsPlist ExportOptions.plist -exportPath build/export
  ```

## 5. App Store Connect setup

- [ ] **Read the listing against the build** once more. The name is reserved when the record is created.
- [ ] **Create the app record.** App Store Connect → My Apps → "+" → New App: platform iOS,
      name from APP_STORE_LISTING.md,
      primary language en-US, bundle id `com.spartan`, SKU `spartan-ios-001`, price **free**.
- [ ] **Store listing.** Copy every field from
      [APP_STORE_LISTING.md](APP_STORE_LISTING.md) — name, subtitle, promotional text,
      description, keywords, screenshots, What's New. Do not improvise copy;
      it is written to the same safety constraints as the app.
- [ ] **App Privacy.** Answer per [APP_STORE_PRIVACY_LABELS.md](APP_STORE_PRIVACY_LABELS.md):
      Data Not Collected; tracking No; privacy policy URL live and iOS-accurate.
- [ ] **Age rating** answered from the real app (APP_STORE_LISTING.md).
- [ ] **Category** Health & Fitness; support URL and marketing URL fields filled (support URL is
      required).
- [ ] **App Review information**: contact name/phone/email; **no demo account needed** — state it
      (§8 notes); attachments none.

## 6. OAuth production readiness (before any live-integration release — not 1.0)

None of this is in the iOS app today, and 1.0 does not need it.

- [ ] **WHOOP developer app (production).** Redirect URI `spartan://oauth/whoop` (must match the
      iOS URL scheme registered in Info.plist and the Android build verbatim). Read-only scopes:
      `read:recovery read:sleep read:workout read:cycles read:profile offline`. Confirm WHOOP's
      production review requirements and turnaround early.
- [ ] **Google Cloud OAuth.** iOS OAuth client type (registered by **bundle id** — iOS has no
      SHA-1 fingerprint step, unlike Android). Scope `calendar.freebusy` (add `calendar.events`
      only if opt-in event creation ships). Sensitive-scope verification requires a homepage,
      hosted privacy policy, scope justification, often a demo video — **budget weeks, not
      days**; until verified, consent is capped at 100 test users with a warning screen.
- [ ] Redirect URI `spartan://oauth/google` via AppAuth-iOS (ASWebAuthenticationSession under the
      hood); tokens must go to the Keychain, never to logs or files.
- [ ] Re-verify the App Privacy answers per APP_STORE_PRIVACY_LABELS.md before shipping the
      live build.

## 7. TestFlight

- [ ] **Internal testing** (up to 100 members of your App Store Connect team): add testers to an
      internal group, enable the build — available on their devices within minutes of processing,
      **no Beta App Review needed**. Run the §3 smoke list on TestFlight-delivered builds (they
      are App Store-signed, closest to what users get).
- [ ] **External testing** (optional for 1.0, up to 10,000 testers): the first build in an
      external group goes through **Beta App Review** (usually about a day — health apps can get
      the same extra scrutiny as §9). Because the product is a daily loop, hold at least a few
      days of real daily use here or internally: one session does not exercise snoozed and missed
      steps.
- [ ] TestFlight builds expire after 90 days — irrelevant for a fast launch, relevant if the
      submission slips.

## 8. Submission and App Review notes

- [ ] Select the processed build on the version page, complete every red-badge section, and
      **Submit for Review**.
- [ ] **Paste into the App Review notes** (Guideline 5.1.3 is the health-data guideline —
      wellness framing, no diagnosis, health data never used for advertising or data mining;
      answer it before it is asked):

  ```
  Review notes: Spartan 1.0.0

  • No login and no demo account. On the first screen choose "Explore a sample day": every screen then
    works with made-up readings, labeled "Sample data".
  • People can import their own CSV files from WHOOP's data export (You, WHOOP data). The files are read
    on the device, stored with complete file protection, left out of backups, and can be deleted in the
    app (You, Privacy). The app itself makes no network requests. Video links open outside the app.
  • Spartan is a general wellness app. It gives no medical advice, diagnosis or treatment, and shows
    readings only against the person's own history. It does not use HealthKit. The developer has no
    server and collects no data.
  • WHOOP is named only to describe which files can be imported. The description says that Spartan is
    independent.
  ```

- [ ] Guidelines worth pre-reading, in likely order of reviewer interest: **5.1.3** (health data),
      **5.1.1/5.1.2** (privacy, permissions — only notification permission is requested, in
      context), **2.3.7** (metadata: WHOOP is not in the name, subtitle or keywords),
      **4.2** (minimum functionality — the sample day is a complete, working plan, and the listing says
      plainly that it is sample data).

## 9. Review timelines and release options

- [ ] **Typical review: 24–48 hours** (Apple states most submissions are reviewed within a day;
      plan on two). **Health & Fitness apps and first submissions sometimes take longer** — the
      category gets manual attention, and a privacy-label-vs-policy mismatch is the classic slow
      path. A rejection restarts the clock; respond in the Resolution Center same-day.
- [ ] **Release option:** set **"Manually release this version"** at submission — approval then
      parks the app until you press Release, which decouples "Apple approved it" from "users see
      it" and lets launch happen on your clock.
- [ ] **Phased release** (7-day gradual rollout) only affects **automatic updates to existing
      users** — for a 1.0 with zero installed base it does nothing. Enable it anyway so it is
      already on for 1.0.1; unlike Play's staged rollout percentages, new users always get the
      new version immediately.
- [ ] If a critical issue demands speed later, an **expedited review** can be requested (sparingly)
      via App Store Connect support.

## 10. Post-launch

- [ ] **No crash SDK — by design**, same privacy posture as Android. The monitoring surface is
      App Store Connect → Analytics/Metrics plus Xcode Organizer crash reports (opt-in users
      only, so the signal is thinner than Play vitals — check daily for the first two weeks).
      Never add logging of metric values, plan contents, or tokens in a hotfix.
- [ ] **No rollback exists on the App Store.** You cannot revert to a previous build; the only fix
      is a new version with a higher build number (expedited review if severe). Keep every
      shipped archive (`.xcarchive`) so any prior build can be re-issued as a new version fast.
- [ ] **Update cadence:** patch as metrics demand; otherwise a small monthly release keeps
      dependencies, Xcode/SDK requirements, and the review relationship warm. Every release
      repeats §3, §4, and the smoke list, and bumps the build number.
- [ ] Keep iOS and Android in lockstep on rule ids, thresholds, and coaching copy — a divergence
      between platforms is a correctness bug, not a style difference.

# Spartan — Google Play release checklist

> **2026-10-26 v2 update:** [V2_STORE_READINESS.md](V2_STORE_READINESS.md) is the current wellness/store gate and SDK inventory. Older version numbers, legal conclusions, SDK omissions, and prefilled Data safety answers below are historical, not release evidence. Public policy URL and real support contact remain blocked; no submission is authorized by this document.

The engineer's step-by-step path from this repo to a live Play listing.

Scope: **Spartan 1.1.0** (`com.spartan`, `minSdk 26`, `targetSdk 36`). Companion documents:
[PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md) (store copy),
[PRIVACY_POLICY.md](PRIVACY_POLICY.md) (must be hosted at a public URL),
[V2_STORE_READINESS.md](V2_STORE_READINESS.md) (submission gates, SDK inventory, Data safety),
[SECURITY_PRIVACY_CHECKLIST.md](SECURITY_PRIVACY_CHECKLIST.md) (per-release security gate).

Contact email used throughout: `support@spartan.app` — **placeholder; replace with a monitored
mailbox before submission.**

Conventions: run Gradle tasks **serially** (this Hilt/KSP project can race on generated files when
parallelized). All commands assume the repo root.

```bash
export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"   # needs platform android-36
```

---

## 1. Pre-flight code checklist

- [ ] **Tests green.** `./gradlew --no-daemon :app:testDebugUnitTest`
- [ ] **Lint green.** `./gradlew --no-daemon :app:lintDebug` — resolve or explicitly baseline every
      release-blocking issue.
- [ ] **Release build compiles.** `./gradlew --no-daemon :app:assembleRelease` builds an unsigned
      APK. R8 and resource shrinking are on, so smoke-test the minified candidate on a device
      (§3, §6.3) — Hilt, Room, AppAuth, and kotlinx.serialization all need correct keep rules.
- [ ] **No secrets tracked.** All of the following must come back clean:
  ```bash
  git ls-files | grep -E '\.env$|\.env\.local|local\.properties|\.keystore|\.jks' && echo LEAK || echo clean
  git grep -iE 'client_secret|api[_-]?key.*=.*[A-Za-z0-9]{16,}' -- ':!*.md' ':!.env.example'
  ```
  Only `.env.example` (placeholders) may be tracked.
- [ ] **Verify the version.** The current local version is `1.1.0` with code `2`.
      Verify the release code against prior Console uploads before submission.
- [ ] **Verify integration availability in the exact artifact.** Default builds use sample
      data or an on-device WHOOP export and a stub calendar. WHOOP authorization is limited
      to the explicitly configured personal debug build in §5. The `release` build type in
      `app/build.gradle.kts` pins mock WHOOP, the stub calendar, Health Connect off, blank
      WHOOP and Google client values and a disabled, unexported `com.spartan.CalendarRedirect`,
      whatever `local.properties` or the environment say. Check the final merged manifest and
      installed behavior: no sign-in button and no provider callback.
- [ ] **Release pins hold under conflicting configuration.** Run the release unit tests twice with
      synthetic opt-in values (never real credentials). A `local.properties` key wins over these
      variables; the pins must hold either way. `SPARTAN_USE_HEALTH_CONNECT=true` turns the personal
      WHOOP path off, so the second run leaves it out to exercise the WHOOP client ID and secret.
      `--rerun` makes Gradle run the tests even though the pinned release inputs did not change.
      Run these from a checkout without `local.properties` (CI, or a scratch worktree with
      `ANDROID_HOME` set), so Gradle reads the synthetic values rather than a personal setting.
      Rebuild without these variables before producing an artifact.
  ```bash
  SPARTAN_USE_MOCK_CALENDAR=false GOOGLE_OAUTH_CLIENT_ID=synthetic-calendar-client \
  SPARTAN_USE_HEALTH_CONNECT=true SPARTAN_USE_MOCK_WHOOP=false \
  WHOOP_CLIENT_ID=synthetic-whoop-id WHOOP_CLIENT_SECRET=synthetic-whoop-secret \
  ./gradlew --no-daemon :app:testReleaseUnitTest --rerun
  SPARTAN_USE_MOCK_WHOOP=false WHOOP_CLIENT_ID=synthetic-whoop-id WHOOP_CLIENT_SECRET=synthetic-whoop-secret \
  SPARTAN_USE_MOCK_CALENDAR=false GOOGLE_OAUTH_CLIENT_ID=synthetic-calendar-client \
  ./gradlew --no-daemon :app:testReleaseUnitTest --rerun
  ```
  `.github/workflows/ci.yml` does not run these yet. Adding them as CI steps is an owner decision.
- [ ] **Manifest posture unchanged.** `allowBackup="false"`, `dataExtractionRules` excluding the
      database/prefs/DataStore, cleartext traffic disabled. (Verified present; do not regress.)
- [ ] **Security gate.** Complete the "Pre-release gate" section of
      [SECURITY_PRIVACY_CHECKLIST.md](SECURITY_PRIVACY_CHECKLIST.md).
- [ ] **SafetyEngine copy pass.** Spot-check generated plan text on device: wellness framing only,
      no diagnosis, `CLINICIAN_REFERRAL` nudge renders as "talk to a clinician", never a diagnosis.

## 2. Signing

### 2.1 Generate the upload keystore (once)

Keep the keystore **outside the repo** (e.g. `~/keystores/`). `*.keystore`, `*.jks`, and
`local.properties` are gitignored, but the safest keystore is one that never enters the worktree.

```bash
mkdir -p ~/keystores
keytool -genkeypair -v \
  -keystore ~/keystores/spartan-upload.jks \
  -alias spartan-upload \
  -keyalg RSA -keysize 4096 \
  -validity 10000 \
  -storetype PKCS12
```

Record the store password and the distinguished-name answers in your password manager. Losing the
upload key is recoverable (Play lets you register a new one), but it costs support round-trips.

### 2.2 Gradle signing config (not used for the 1.0 candidate — NEVER commit keystore or passwords)

Current state: upload signing is not configured, and the repository has no `signingConfigs`. The
1.0 path does not add one. `scripts/release-evidence/build_candidate.sh` builds the unsigned
candidate from a clean clone and refuses to start while `~/.gradle/gradle.properties` holds
anything but Gradle runtime settings (the `SPARTAN_UPLOAD_*` keys below included) or while
`SPARTAN_*`, signing or `ORG_GRADLE_PROJECT_*` variables are set. The owner signs a copy of the
inspected AAB with the upload key afterwards, outside Gradle (§3), and records it in
[RELEASE_EVIDENCE.md](RELEASE_EVIDENCE.md). A Gradle signing config signs only what Gradle builds
from a working tree, which is not the inspected candidate. The rest of this section is for a local
experiment only; remove its keys before a candidate build.

For a local experiment, put credentials in **`~/.gradle/gradle.properties`** (user-level, never in
the repo):

```properties
SPARTAN_UPLOAD_STORE_FILE=/Users/<you>/keystores/spartan-upload.jks
SPARTAN_UPLOAD_STORE_PASSWORD=...
SPARTAN_UPLOAD_KEY_ALIAS=spartan-upload
SPARTAN_UPLOAD_KEY_PASSWORD=...
```

Then add to `android { ... }` in `app/build.gradle.kts` (the repo has no `signingConfigs` block
yet — add it, and add the `signingConfig` line to the existing `release` build type without
removing its `offlineProviders()` call; property lookup degrades gracefully so CI/dev machines
without the keystore still build debug):

```kotlin
signingConfigs {
    create("release") {
        val storeFilePath = (findProperty("SPARTAN_UPLOAD_STORE_FILE") as String?)
        if (storeFilePath != null) {
            storeFile = file(storeFilePath)
            storePassword = findProperty("SPARTAN_UPLOAD_STORE_PASSWORD") as String?
            keyAlias = findProperty("SPARTAN_UPLOAD_KEY_ALIAS") as String?
            keyPassword = findProperty("SPARTAN_UPLOAD_KEY_PASSWORD") as String?
        }
    }
}

buildTypes {
    release {
        offlineProviders() // already present: keeps every release build offline
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        signingConfig = signingConfigs.getByName("release")
    }
}
```

- [ ] Keystore generated and stored outside the repo; passwords in a password manager.
- [ ] `git status` shows no keystore or credential files, and `~/.gradle/gradle.properties` holds
      no `SPARTAN_UPLOAD_*` keys when a candidate is built.
- [ ] If R8 breaks the release build, add keep rules to `app/proguard-rules.pro`. A build with R8
      turned off cannot be a candidate: the inspection requires R8 shrinking, and resource
      shrinking needs it too.

### 2.3 Play App Signing

- [ ] Enroll in **Play App Signing** when creating the app in Play Console (default for new apps).
      Google holds the app signing key; your keystore above is only the **upload key**.
- [ ] After enrollment, note the **app signing key SHA-1** from Play Console → Setup → App
      integrity — you will need it in §5.3.

## 3. Build the release candidate (AAB)

Build one commit from a clean clone, then inspect it, as [RELEASE_EVIDENCE.md](RELEASE_EVIDENCE.md)
describes. A build from the working checkout is not a candidate.

- [ ] Before the build, host the privacy policy and commit its URL as the
      `SPARTAN_PRIVACY_POLICY_URL` default in `app/build.gradle.kts` (§4, ledger O02). Without it,
      the candidate says that the policy link is not configured.

```bash
JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
ANDROID_HOME="$HOME/Library/Android/sdk" \
scripts/release-evidence/build_candidate.sh --commit <sha> --out <new folder outside the repository>
```

Add `--sign-qa`, with `EVIDENCE_QA_KS_PASS` set to the debug keystore password, to get the QA copy
for device tests. Without it there is no `qa-only/` folder.

Artifacts, under the `--out` folder:

| Artifact | Path |
|---|---|
| Release bundle, unsigned (left as inspected; the owner signs a copy and uploads the copy) | `artifacts/app-release.aab` |
| R8 mapping file (upload with each release) | `artifacts/mapping.txt` |
| Release APK, unsigned (inspection only; it does not install) | `artifacts/app-release-unsigned.apk` |
| Release APK signed with a local debug key (`--sign-qa`; device QA only, never uploaded) | `qa-only/` |

- [ ] Check the candidate with `inspect_artifacts.py --candidate` and record hashes and results in
      [RELEASE_EVIDENCE.md](RELEASE_EVIDENCE.md).
- [ ] Sign a copy of the inspected bundle with the upload key, outside Gradle, and record the
      copy's SHA-256 next to the unsigned hash (ledger O06). Leave `artifacts/` as it is: without
      `-signedjar`, `jarsigner` signs the file in place, which changes the file that was hashed and
      inspected. `<out>` is the `--out` folder. Put the copy outside it and outside the repository,
      which does not ignore `.aab` files, at a path that does not exist yet (`ls` reports no such
      file). Start again if `jarsigner` reports an error: a failed signing leaves an older file at
      that path as it was, and an older signed copy passes every check below. First check that
      `shasum -a 256` prints the AAB hash recorded in E01, so that the copy is made from the
      inspected file. The copy is good only if `jarsigner -verify` prints `jar verified.` with no
      warning about unsigned entries or about signed entries for files that do not exist, and
      `keytool -printcert -jarfile` shows the upload certificate's SHA-256 fingerprint, the one the
      last command shows once you enter the keystore password. `jarsigner -verify` alone also
      passes an unsigned file and a file signed with any other key.
  ```bash
  shasum -a 256 <out>/artifacts/app-release.aab
  ls <signed copy>
  jarsigner -keystore ~/keystores/spartan-upload.jks \
    -signedjar <signed copy, a new path outside the --out folder and the repository> \
    <out>/artifacts/app-release.aab spartan-upload
  jarsigner -verify <signed copy>
  keytool -printcert -jarfile <signed copy>
  keytool -list -v -keystore ~/keystores/spartan-upload.jks -alias spartan-upload
  ```
- [ ] Before uploading, run the §6.3 smoke list with the QA copy on a physical test device that
      holds no personal data. The QA copy has the package name `com.spartan` and a debug key,
      like a personal debug build. On a phone with that build, it installs as an update and keeps
      the personal data, and step 7 then deletes it. After an upload (only once the owner lifts the
      hold, ledger O13), repeat the list on the internal-track install (§6.1).
- [ ] Keep `mapping.txt` alongside every uploaded `versionCode` (needed to deobfuscate Play crash
      stacks — Spartan ships no crash SDK, so Play vitals is the only crash source, §7).

## 4. Play Console setup

- [ ] **Create the app.** Play Console → Create app → name "Spartan", default language en-US,
      app (not game), **free**. One-time developer registration fee applies if the account is new.
- [ ] **Store listing.** Copy the title, short description and full description verbatim from
      [PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md). The 512×512 icon, the 1024×500 feature
      graphic and the screenshots still have to be made, to the rules and shot list in
      [VISUAL_AND_VIDEO_GUIDE.md](VISUAL_AND_VIDEO_GUIDE.md) (LAUNCH_READINESS step 4), with the
      icon matching the app's launcher icon. Do not upload the July
      `docs/assets/play-icon-512.png` (the earlier helmet icon) or
      `docs/assets/play-feature-graphic-1024x500.png` (not sample data, in the earlier palette).
      Do not improvise copy; the listing text has been written to the same safety constraints as
      the app (no medical claims, no hype).
- [ ] **Privacy policy URL.** Host [PRIVACY_POLICY.md](PRIVACY_POLICY.md) at a stable public URL
      (e.g. GitHub Pages or the product site) and paste that URL into App content → Privacy policy.
      Commit the same URL as the `SPARTAN_PRIVACY_POLICY_URL` default in `app/build.gradle.kts`
      before the candidate build, so the in-app link matches; the candidate script refuses local
      configuration. A reachable privacy policy URL is mandatory for apps that declare health data.
- [ ] **App content declarations** (Play Console → App content):
  - **Health apps declaration:** declare Spartan as a **health & wellness** app (fitness/wellness
    category). It is not a medical device and makes no diagnostic claims; the listing and in-app
    copy must agree with this.
  - **Data safety form:** review it SDK by SDK with [V2_STORE_READINESS.md](V2_STORE_READINESS.md)
    and the Data safety note in [PRIVACY_POLICY.md](PRIVACY_POLICY.md) (LAUNCH_READINESS step 5).
    The summary that follows is historical (see the note at the top): all data is stored on
    device; nothing is collected by the developer or shared with third parties; no
    analytics/telemetry/ads SDKs; OAuth traffic (when real integrations are enabled) goes directly
    from the device to WHOOP/Google under the user's own consent; users can delete all data in-app.
  - **Ads:** declare **contains no ads**.
  - **Target audience:** 18 and over (health coaching context; not designed for or directed at
    children). Do not opt into any families program.
  - **Financial features / government app / news app:** none.
- [ ] **Content rating questionnaire (IARC):** complete honestly — no violence, no sexual content,
      no gambling, no user-generated content, no user-to-user interaction. Health/fitness reference
      content only. Expected outcome: Everyone / PEGI 3-equivalent.
- [ ] **App access:** if reviewers need anything beyond a clean install, say so. In sample-data
      mode the app runs fully with no credentials — state "no login required; app ships with
      labeled sample data" in the App access notes.

## 5. OAuth production readiness (required before any release can use a live integration)

Skip this section entirely if 1.0 ships in sample-data mode, but read the lead-time notes in §8.
Setting `USE_MOCK_*` to false no longer affects release builds: the `release` build type pins
them. A live integration in release needs a reviewed change to that build type plus this section.

### 5.1 WHOOP personal debug only

Release builds always use mock WHOOP and contain no WHOOP client credentials.
There are no production credentials or production approval in this setup. A public integration
requires a separate security, privacy and provider review before release.

- [ ] The owner must verify that WHOOP accepts exactly `com.spartan.oauth://whoop`
      (`WhoopConfig.REDIRECT_URI`) in the developer dashboard. If HTTPS is mandatory, stop.
      A verified App Link would need separate implementation and acceptance.
- [ ] Register only `read:recovery read:sleep read:cycles read:profile offline`.
- [ ] For a personal debug build only, set `SPARTAN_USE_MOCK_WHOOP=false`,
      `WHOOP_CLIENT_ID` and `WHOOP_CLIENT_SECRET` in untracked `local.properties` or the environment.
      Never distribute the resulting debug APK. It contains the secret.
- [ ] Verify the consent, cancellation, refresh, revocation, disconnect and erasure flows on
      the owner’s device. Erasure deletes all of the app's local data on that device, so check it
      last and export anything worth keeping first. Confirm that release still has mock WHOOP and
      blank credentials.

### 5.2 Google Cloud OAuth consent screen

Release builds always use the stub calendar, blank Google client values and a disabled Calendar
callback. A Calendar client ID only affects a debug build (§5.3).

- [ ] Create a Google Cloud project; configure the OAuth consent screen as **External /
      In production**.
- [ ] Scopes: **`https://www.googleapis.com/auth/calendar.freebusy`** for reads. Add
      **`calendar.events`** only if the opt-in "create calendar event" write ships in this build —
      otherwise leave it off (each scope widens the review).
- [ ] **Sensitive-scope verification:** `calendar.freebusy` and `calendar.events` are sensitive
      scopes. Google requires app verification — homepage, hosted privacy policy URL (§4), an
      explanation of scope usage, and often a demo video. **Budget weeks, not days** (§8). Until
      verification completes, consent shows an "unverified app" warning and is capped at 100 test
      users.
- [ ] Redirect URI: **`com.spartan.oauth://google`** (custom-scheme, via AppAuth).

### 5.3 Android client registration (package name + SHA-1)

- [ ] Create an **Android** OAuth client ID in Google Cloud → Credentials with:
  - Package name: `com.spartan`
  - SHA-1: the **app signing key** SHA-1 from Play Console (§2.3) — this is what Play-delivered
    builds are signed with.
- [ ] Add a second Android client (or additional fingerprint) for the **upload key** SHA-1 so
      internal-track and locally installed release builds can also complete OAuth once a reviewed
      build change allows live Calendar in release.
- [ ] For a debug build only, set `SPARTAN_USE_MOCK_CALENDAR=false` and `GOOGLE_OAUTH_CLIENT_ID`
      in `local.properties`; rebuild; verify the round trip (consent → redirect → token in
      `EncryptedTokenStore`, never logged). Release builds ignore both values.

## 6. Testing tracks and rollout

### 6.1 Track progression

- [ ] **Internal testing** (up to 100 testers, minutes to propagate): upload the AAB, run the §6.3
      smoke list on Play-delivered builds (this catches Play App Signing + OAuth SHA-1 mismatches
      that sideloaded builds hide).
- [ ] **Closed beta:** a small external cohort; watch pre-launch report, ANRs, and battery. Hold
      here at least one week of real daily use (the product is a daily loop — one day of testing
      does not exercise snooze/missed/reschedule paths).
- [ ] **Production, staged rollout:** release at **10%**, monitor vitals for 2–3 days, then
      **50%**, then **100%**. Never jump straight to 100% on a first release.

### 6.2 Play pre-launch report

- [ ] Review the pre-launch report on every upload: crawler crashes, rendering issues across
      device classes, accessibility warnings, and the security scan. Treat accessibility findings
      as fix-before-launch, not advisories.

### 6.3 Physical-device smoke test (run on the release build, every upload)

Use a test device that holds no personal data: step 7 deletes the app's data, and the QA copy
installs over a personal debug build (§3).

1. [ ] On a fresh install, select **Explore a sample day**. Confirm that Today shows
       a labeled example without credentials or network access. On separate clean launches,
       test import cancellation, retry and **Continue without data**.
2. [ ] Check off an activity → progress updates ("1 of N · x min") → force-stop the app →
       relaunch → state persisted.
3. [ ] **Notification tap:** wait for (or trigger) the daily check-in notification; tapping it
       opens the Today screen directly.
4. [ ] **Snooze wake:** snooze an activity → the follow-up reminder fires at the snoozed time and
       respects quiet hours.
5. [ ] Skip and reschedule an activity; verify the schedule flow proposes a free/busy gap and the
       card shows its scheduled time.
6. [ ] Check that importing a file shows **IMPORTED**. Confirming removal clears the imported
       source and preserves normalized history. A separate personal debug sign-out clears local
       tokens and preserves any imported file. Cancel either action and verify no changes.
7. [ ] Press "Delete my data" and relaunch. Confirm first-run state, no active tokens, photos, health
       records or pending reminders, and no automatic return of samples after onboarding.
8. [ ] **Dark/light:** toggle system theme; every screen readable in both, no unreadable
       contrast, no clipped layouts.
9. [ ] **TalkBack pass:** navigate onboarding → Today → check off an activity entirely by
       TalkBack; every actionable element has a sensible label and 48dp touch target.
10. [ ] Airplane mode end-to-end: the full daily loop works offline (local-first claim must be
        literally true); no error toasts caused by absent network.

## 7. Post-launch

- [ ] **Play vitals is the only telemetry — by design.** Spartan ships no in-app
      analytics/telemetry/crash SDKs, so Android vitals (crash rate, ANR rate, wake locks,
      excessive background work) in Play Console is the monitoring surface. Check daily for the
      first two weeks, then weekly. Alert thresholds: crash rate > 1.09% or ANR > 0.47% (Google's
      bad-behavior bars) — these also suppress store visibility.
- [ ] **Crash triage without PII:** deobfuscate stacks with the archived `mapping.txt` (§3). Play
      crash reports contain no Spartan health data; keep it that way — never add logging of metric
      values, plan contents, or tokens in a hotfix.
- [ ] **Update cadence:** patch releases as vitals demand; otherwise a small monthly release keeps
      the pre-launch report, targetSdk requirements, and dependency updates from batching up.
      Every release repeats §1, §3, and §6.3, and bumps `versionCode`.
- [ ] **Rollback plan:**
  - During a staged rollout: **halt the rollout** in Play Console (stops new users getting the
    bad build; it does not uninstall from users who already updated).
  - After 100%: create a new release from the **previous known-good AAB** with a **higher
    `versionCode`** (Play cannot ship a lower versionCode). Keep every shipped AAB + mapping file
    archived for this reason.

## 8. Known 1.0 launch decisions and risks

| Decision / risk | Position for 1.0 | Impact / mitigation |
|---|---|---|
| Sample-data release (`USE_MOCK_* = true`, pinned by the `release` build type) | Ship 1.0 in clearly-labeled sample-data mode | Honest and reviewable with zero credentials, but the listing must say "sample data" plainly or reviews will call it out. Real integrations need a reviewed release build change and a completed §5 before any update ships them. |
| Google sensitive-scope verification lead time | Not started until a public privacy policy URL and homepage exist | **Weeks** of lead time; unverified apps are capped at 100 users with a warning screen. Start verification the day the privacy policy is hosted, even if 1.0 ships mock. |
| WHOOP production app approval | Developer app exists only in dev/mock form | WHOOP's production review timeline is external and uncontrolled; confirm requirements early so a future live WHOOP release is not blocked on paperwork. Release builds stay on mock WHOOP until then. |
| Health-app review lead time on Play | Health apps declaration adds manual review | First submission of a health-declared app can take noticeably longer than a standard app review; submit to internal/closed tracks early so the listing review runs in parallel with beta. |
| No `signingConfigs` in the repository; the `release` build type exists and pins providers off with `offlineProviders()` | The owner signs a copy of the inspected, unsigned candidate AAB with the upload key outside Gradle (§3, ledger O06) | The repo intentionally carries no signing material, and the candidate script refuses to build while signing keys are configured (§2.2). Document the holder of the upload keystore. |
| R8 minify and resource shrinking are on in the release build | Smoke-test the minified candidate on a physical device (§6.3) and keep `mapping.txt` with each upload | The emulator acceptance runs use a QA-signed copy of the minified candidate ([RELEASE_EVIDENCE.md](RELEASE_EVIDENCE.md)). Keep-rule gaps show only at runtime, so repeat the check on every upload. |
| Version `1.1.0` (code `2`) is already used by local QA builds | Owner keeps it or chooses new values before the candidate build | The version alone cannot tell the candidate from QA builds; record the choice in [RELEASE_EVIDENCE.md](RELEASE_EVIDENCE.md). Every later upload needs a higher `versionCode`. |
| Support contact | `support@spartan.app` placeholder | Replace with a monitored mailbox before submission; Play requires a working support email. |
| No crash SDK | Deliberate (privacy posture) | Slower crash signal than Crashlytics-style tooling; mitigated by staged rollout + daily vitals checks (§7). |

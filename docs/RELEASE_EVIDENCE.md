# Spartan release evidence

Android release candidate ledger • opened December 15, 2026

**Distribution: HOLD.** Nothing is uploaded, pushed, deployed or published until the owner names
the exact commit and target in a new message. Passing builds and ledger rows do not lift the hold.

This ledger tracks Build 5 evidence for one release candidate. The baseline is the
[Daybreak build](DAYBREAK_BUILD.md) and the gate list is [store readiness](V2_STORE_READINESS.md).
It holds repository-relative paths, hashes and short summaries only. Screenshots, logs, database
pulls, build outputs and device identifiers stay outside the repository or in ignored `app/build/`.

## Producing the evidence

1. **Build.** `scripts/release-evidence/build_candidate.sh --commit <sha> --out <new folder outside
   every git work tree>` clones the repository with `git clone --no-local`, checks the commit out
   detached and requires a clean tree. A real clone lets the Android Gradle plugin embed the
   commit; a worktree build records no revision. Its git commands ignore the caller's git
   configuration, attributes files and `GIT_*` variables, so a setting such as `core.autocrlf` or
   an `eol` rule in `~/.config/git/attributes` cannot change the checked-out files. Before it
   creates anything, the script stops, naming keys but never values, if configuration could reach
   the build: a JVM or Gradle option variable (`JAVA_TOOL_OPTIONS`,
   `JDK_JAVA_OPTIONS`, `_JAVA_OPTIONS`, `JAVA_OPTS`, `GRADLE_OPTS`), an `ORG_GRADLE_PROJECT_*`,
   `SPARTAN_*`, `WHOOP_*`, `GOOGLE_*` or signing variable, a Gradle init script
   (`~/.gradle/init.gradle`, `init.gradle.kts` or `init.gradle.dcl`, or a `*.gradle`,
   `*.gradle.kts` or `*.gradle.dcl` file in `~/.gradle/init.d` or in the wrapper distribution's
   `init.d`, hidden ones included, also when `init.d` is a link), a `gradle.properties` in the
   wrapper distribution, `~/.m2/settings.xml` (it can move the folder Robolectric downloads into),
   or a `~/.gradle/gradle.properties` key other than a Gradle runtime setting (`org.gradle.*`,
   except `org.gradle.jvmargs`) or one written with a backslash escape or continuation. It also
   stops if `HOME` is not the folder Java uses as `user.home`, where Gradle and Robolectric find
   `~`. The clone must not contain `local.properties` or `.env`. Each Gradle task runs under `env -i`
   with only `HOME`, a system `PATH`, `LANG`, `TMPDIR`, `JAVA_HOME` and `ANDROID_HOME`, so the
   candidate gets repository defaults plus those runtime settings, which the record lists by name.
   Gradle runs offline, one task per invocation, under a lock (`~/.gradle/spartan-candidate.lock`)
   shared by candidate builds: `assembleRelease`, `bundleRelease`, the release runtime dependency
   report, `testReleaseUnitTest`, `lintRelease`, `assembleDebug`, `assembleDebugAndroidTest`
   (step 6's test APK), `testDebugUnitTest`, `lintDebug` and `koverVerifyDomain`. Then come
   `git diff --check`, a check that no tracked file changed and a check that the release APK is
   unsigned. `--artifacts-only` runs the first three tasks and ends its record with
   `result: artifacts-only tasks passed (tests, lint, debug build and Kover not run)`; it is not a
   candidate. Gradle's offline mode does not cover Robolectric, which downloads a missing
   `android-all` jar itself (`robolectric.offline` in `gradle.properties` does not reach the test
   JVM). The full mode fails if the jar folder in `~/.m2` changed during the tests, so the jars
   for every SDK level the tests use (API 34 today) must already be there.
2. **Inspect.** `python3 -I scripts/release-evidence/inspect_artifacts.py --candidate <folder>
   --evidence <new folder outside every git work tree> --expect-commit <full 40-character sha>
   --expect-deps <last reviewed dependency list>` writes `inventory.json`, `SHA256SUMS` and the raw
   tool output. With `--candidate`, both expectations are required, the hashes must match
   `artifacts/SHA256SUMS`, and the build record must come from a full run (not
   `--artifacts-only`), name the same commit and end with `result: all tasks and checks passed`.
   It fails on any unexpected permission, exported component, backup or cleartext setting,
   version, SDK level, embedded revision, 16 KB alignment or dependency change, if the release APK
   or the AAB is signed, or if a QA copy has anything but one Android debug signer. It records
   signing certificate digests only, and its tools run without JVM option variables. `--apk`,
   `--aab`, `--mapping` and `--qa-apk` check files without a build record, for example from an
   artifacts-only build; that check fills no ledger row.
3. **Fixtures.** `python3 -I scripts/release-evidence/make_fixtures.py <new folder outside every
   git work tree> [--today YYYY-MM-DD]` writes two synthetic WHOOP CSV sets (21 days ending today,
   and 21 days ending three days earlier), a CSV with an unknown header and a generated photo, and
   lists their hashes in `FIXTURES.txt`. `--today` moves both end dates back, for example to
   yesterday for a set whose newest day is yesterday; the files and hashes change with it. A
   future date is refused. Destructive device tests use these only.
4. **Unit guards.** `ReleaseManifestTest` and `BackupRulesTest` in
   `app/src/test/java/com/spartan/robolectric/` pin the same manifest, network security and backup
   expectations in both unit-test variants.
5. **Emulator acceptance.** `python3 -I scripts/release-evidence/emulator_acceptance.py --serial
   emulator-NNNN --avd <AVD name> --apk <candidate>/qa-only/<QA copy> --out <new folder outside
   every git work tree> <scenario>...` installs the QA copy on one emulator, drives the app with
   `adb` and `uiautomator`, and writes screenshots, screen text, app-file listings and database
   copies to `--out`. `upgrade` also needs `--from <previous QA APK>`, and `import` needs
   `--fixtures <folder from step 3>` made on the day of the run. Before anything else, and again
   before every scenario and every restore, the driver checks that the target is an emulator
   running the named AVD, so a physical phone cannot pass. It holds a lock per emulator, uses
   synthetic inputs only, restores every device setting it changes (also after a failure) and
   keeps only `com.spartan` records in the evidence. A restore that leaves an error runs once
   more, and if an error remains, no later scenario runs. Each scenario ends PASS, FAIL, ERROR,
   INCONCLUSIVE (with the reason) or CAPTURED (screens for human review; nothing else is
   claimed). `--list` names the scenarios, and `--self-test` checks the driver's helpers offline.
   The driver needs a POSIX host and Python 3.9 or later, standard library only.
6. **Instrumented tests.** On one disposable emulator, check that
   `adb -s emulator-NNNN shell getprop ro.boot.qemu` prints `1` and that
   `adb -s emulator-NNNN shell getprop ro.boot.qemu.avd_name` prints the AVD you mean. In the
   candidate's folder, `(cd artifacts && shasum -a 256 -c SHA256SUMS)` must print `OK` for every
   file, `app-debug.apk` and `app-debug-androidTest.apk` among them. Remove any earlier install,
   whose data would change what the tests see: `adb -s emulator-NNNN uninstall com.spartan.test`,
   then `adb -s emulator-NNNN uninstall com.spartan`, and check that
   `adb -s emulator-NNNN shell pm list packages com.spartan` prints nothing: removing a package
   that is not installed can print `Failure [DELETE_FAILED_INTERNAL_ERROR]`, as a failed removal
   does. Wake and unlock the screen (`adb -s emulator-NNNN shell input keyevent KEYCODE_WAKEUP`,
   then `adb -s emulator-NNNN shell wm dismiss-keyguard`), install both APKs with
   `adb -s emulator-NNNN install -r -t <apk>`, and run
   `adb -s emulator-NNNN shell am instrument -w -r com.spartan.test/androidx.test.runner.AndroidJUnitRunner`.
   Keep its output with the hash check's output and the `pm list` result. The run passes only
   if the output holds `OK (N tests)` and no `FAILURES!!!`, `INSTRUMENTATION_FAILED` or
   `Process crashed`. Do not go by the exit status, which is 0 when tests fail. Then uninstall
   both packages again, as the tests leave the app's token file behind.
   The tests change and erase the app's data, so never run them where that data matters, and never
   through Gradle's `connected*` tasks, which run on every attached device and remove the app.
   They test the debug build: the QA copy is minified, so they cannot run against it.

CI (`.github/workflows/ci.yml`) runs the debug unit tests, Kover, `lintDebug`, debug and unsigned
release assembly, and API 34 instrumentation. It does not run `testReleaseUnitTest`, `lintRelease`
or `bundleRelease`, so those results come only from the candidate run recorded here.

## Candidate rules

- The candidate is the code commit that `build_candidate.sh` built from a clean clone. The
  embedded `META-INF/version-control-info.textproto` records HEAD only, not whether the tree was
  clean. Record the code commit and the artifact hashes; a later documentation commit is not the
  candidate.
- Earlier outputs are not candidates. The December 12 QA APK (`917ba2a0…`) embeds `0daeb83`.
- The store AAB stays unsigned as inspected; the owner signs a copy with the upload key outside this
  flow (O06). No `signingConfigs` is added. `--sign-qa` signs a copy of the release APK with a local
  Android debug key so that it installs on test devices. Before the build, the script checks that
  `EVIDENCE_QA_KS_PASS` is set, the keystore and `apksigner` exist, and the key is a single
  certificate whose owner and issuer are `CN=Android Debug, O=Android, C=US`. It checks the signed
  copy again and deletes it on a mismatch, a failure or an interruption. That copy is for QA only
  and is never uploaded or distributed.
- Re-verify every fact in this file on the final candidate. Results from earlier builds or from
  the dry run below are not candidate evidence.

## Candidate

The release candidate is `7a7d86d2b664b73f60c38312b80c50c2602317a7` ("Match two habit-goal test
comments to what they check (Android)"). Later commits change only documentation, the
release-evidence scripts and tests, none of which goes into the APK or AAB, so they are not the
candidate (Candidate rules).

- **Build.** December 16, 2026, 10:24:06 UTC: `build_candidate.sh --sign-qa` in full mode from a
  clean clone. Every task and check passed, with Gradle limited to the allowlisted environment.
- **Rebuild.** 10:42:01 UTC: `--artifacts-only` from another clean clone gave the same APK, AAB,
  mapping and SDK-list hashes.
- **Inspection.** `inspect_artifacts.py --candidate`: 72 checks, 0 failed.
- **Script notes.** Four later commits tighten `build_candidate.sh`; none fixes anything that
  affected this build. `48981ca` reads `.properties` files as bytes. At `7a7d86d`, under a UTF-8
  locale, a byte that is not valid UTF-8 could hide later keys from the refusal checks; this build
  ran with no `LANG` or `LC_*` variable, and the committed `gradle.properties` is valid UTF-8.
  `cace5d1` refuses a `HOME` other than Java's `user.home`, init scripts that are hidden or sit in a
  wrapper distribution, and a key that starts with a vertical tab. This build ran with `HOME` equal
  to `user.home`, with no init script in any of those places, and neither properties file holds a
  vertical tab. `545dc20` also refuses init scripts in an `init.d` that is a link, a wrapper
  distribution's own `gradle.properties` and `~/.m2/settings.xml`. The build machine has none of
  them. `422eda4` also refuses `~/.gradle/init.gradle.dcl`, which it does not have either. A fifth
  commit, `d693f34`, also builds the instrumented-test APK for step 6; this build did not make it.
- **Device acceptance.** The QA copy on three emulators of the AVD `nqs60test` (Android 15, API 35,
  arm64 userdebug, build `AE3A.240806.043`; 1080x2400 unless a row says otherwise), driven on
  December 16, 2026 by `scripts/release-evidence/emulator_acceptance.py` at `4d7b3de` (SHA-256
  `66bc226249d42546a5fcdb9922b5fa8a3fcb7b7085cc7268176cd0949dc04740`). emu-a ran from 13:22 to
  13:45 UTC, before that commit was made at 13:46:57 UTC, on a copy saved with the same SHA-256;
  `acceptance/driver/PROVENANCE.txt` records which copy each emulator ran, which the run summaries
  do not. All 18 scenarios ran: 14 PASS, 3 CAPTURED (the small screen, the tablet, and the 200%
  text and reduced-motion aids for H04 and H05) and 1 FAIL. Every device setting the driver
  changed was restored and read back. Later commits change the driver. `8392b0d`, `07a9481` and
  `432d0dc` change what it does and records when adbd or a restore fails or is interrupted,
  `33ca666` writes that record before printing it, `bf895e0` prints it even when that write fails,
  and `8392b0d` makes the tablet scenario turn the display to portrait itself. None of that
  happened in this run: no restore reported an error or
  was interrupted, no run lost its emulator, and the tablet run started in portrait (its portrait
  captures are 1600x2560). `d44db62` captures Reminders
  first, which opens the You tab's Plan group for the tabs that follow (E09, E10). The aids scenario
  also turned on the grayscale filter, but its captures came out in color: the filter is a display
  transform that screenshots leave out. A later check on the same emulator image found
  SurfaceFlinger holding the grayscale matrix while neither `screencap` nor the emulator console's
  screenshot showed it. `e57e5ff` drops that pass; H03 needs a person looking at a device's screen.
- **Failures.** E07: just after midnight the evening reflection sheet ("How did today feel?") opened
  for the new day, at 00:00:51, and the app closed it again. The hour and the date come from two
  separate once-a-minute loops in `MainViewModel`, so for up to a minute after midnight the app can
  pair the old hour with the new date. The defect is older than this build and needs its own fix and
  test. E09: on a 720x1552 screen at 200% text, the "Lab results" heading on Insights and the "Sleep
  performance" trend title on Progress break inside a word. Nothing is cut off, and at 1080x2400
  both wrap between words. The supplementary run found two more on the You tab, in the
  "High-pressure windows" heading and in "breathing-reset" in its text.
- **Not the final candidate.** `7a7d86d` has a blank in-app policy link (O02) and the version that
  QA builds already used (O11). The owner's decisions add a code commit before the store build: the
  policy URL default at least, and O11's version or O12's service if either changes. That commit
  makes a new candidate, and every E row must be run again on it (Candidate rules).
- **Evidence.** The lead keeps it outside the repository, in a folder named
  `Spartan-evidence/candidate-7a7d86d/` beside the checkout. The evidence paths in the ledger are
  relative to that folder. `acceptance/` holds the runs above. `acceptance-supplement-e57e5ff/`
  holds the small-screen, tablet and aids scenarios run again on the same QA copy, for the You
  tab's Plan rows (E09, E10). They ran from 15:06 to 15:12 UTC on a saved copy of the driver that
  was committed unchanged as `e57e5ff` at 15:13 UTC; the folder's `PROVENANCE.txt` gives the hash.
  `token-tests-after-candidate/` holds the red and green runs of the token tests in E13's note,
  and its `PROVENANCE.txt` says what each run changed and which commit it ran on.
  `acceptance-early-driver-ef10cd76/` and `acceptance-driver-b0ae6228/` hold earlier runs with
  superseded driver versions. Neither these two nor the token tests fill a row.
- **Reviewer.** The lead (Claude) ran and checked every filled row, including the screens that the
  driver only captures. The owner has not reviewed them yet.

| file | SHA-256 |
| --- | --- |
| `candidate/artifacts/app-release.aab` | `876ee2a60c87bbbc49f04d50fd65729b3fde6e4d3e61832537afda046d3b4b84` |
| `candidate/artifacts/app-release-unsigned.apk` | `4e4ecf643117d12dd9c47225e87822907e81d82c2f5915abe0de386c1e9f4feb` |
| `candidate/artifacts/mapping.txt` | `bf8fed25877e05ed1ae9f0470d7f210d10efc66fe8b135ee5a1f131d10f9acec` |
| `candidate/artifacts/app-debug.apk` | `36fd2c51b5373218a8a3002a3b0326436b0bbac297eeeae26ad908b8e1d82cbc` |
| `candidate/qa-only/spartan-7a7d86d2b664-QA-ONLY-debug-signed.apk` (QA only, never uploaded) | `cc31e8cbc4e0c07b2e2254213e991124887f9f16d214cd7bfbd13d003f0ae09e` |
| previous QA build used by `upgrade` (the December 12 QA APK, embeds `0daeb83`) | `917ba2a0eecf75ddb717bc031821c7fb641a6d6d164cd0a5100179e4e180cb13` |

## Ledger

Result is PASS, FAIL, BLOCKED or OPEN. Engineering rows stay OPEN until the lead fills them from
the candidate run. Human and owner rows stay OPEN until the reviewer or the owner completes them.
Leave every unrun check open.

### Engineering

| id | check | device and configuration | OS build | candidate SHA-256 | commit | result | evidence location | reviewer | date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| E01 | Rebuild the exact candidate from a clean clone; hash the APK and AAB | Build host: macOS 27.2.1 arm64, JDK 17.0.19, Gradle 8.13 offline | — | APK `4e4ecf64…`, AAB `876ee2a6…` | `7a7d86d` | PASS | `candidate/build-record.txt` (full mode, every task and check passed); `rebuild-artifacts-only/` gave the same APK, AAB, mapping and SDK-list hashes | lead (Claude) | 2026-12-16 |
| E02 | Upgrade in place over the prior QA build; data and reminders kept | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-b, 1080x2400 | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…`; previous QA build `917ba2a0…` | `7a7d86d` | PASS | `acceptance/emu-b/upgrade/`: updated in place over the December 12 QA build (versionCode 2 both times, O11); first-install time kept, no onboarding, dismissed reminder offer stayed dismissed, Exercise 07:35 Daily kept with the same job and next run, sample day unchanged; 12 of 12 checks | lead (Claude) | 2026-12-16 |
| E03 | Clean install and first-launch choices | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-a, 1080x2400, airplane mode | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-a/clean-install/`: installed APK equals the QA copy, three onboarding choices shown; `acceptance/emu-a/sample-tabs/`: each tab selected, SAMPLE DATA chip and disclaimer on Today. "Continue without data" was shown but not chosen on the device; `WellnessPresentationTest` and `SourceRemovalTest.continuingWithoutData_isNotSampleMode` cover that choice in the release unit tests (E20) | lead (Claude) | 2026-12-16 |
| E04 | Offline import and retry (fixture set A) | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-b, 1080x2400, airplane mode | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-b/import/`: after the refused `bad.csv`, set A imported offline; Today shows set A's own 70% recovery for Dec 16 with no SAMPLE label | lead (Claude) | 2026-12-16 |
| E05 | Stale input (fixture set S) and an unknown file (`bad.csv`) | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-b, 1080x2400, airplane mode | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-b/import/`: `bad.csv` refused with "Import didn't work" and what to pick instead; set S (newest Dec 13) shows "Waiting on newer WHOOP data · newest from Sun, Dec 13" | lead (Claude) | 2026-12-16 |
| E06 | Denial of a previously enabled permission (notifications) | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-c, 1080x2400 | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-c/notif-revoke/`: granted, then revoked, both with `pm` over adb, not through the app's prompt or the Settings screen; Reminders shows the denied note and the saved 07:35 Daily Exercise reminder stays on. `acceptance/emu-c/notif-deny/`: denied at the offer's prompt; permission stays off and Reminders says so | lead (Claude) | 2026-12-16 |
| E07 | Time changes: time zone, daylight saving and manual clock | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-a and emu-b, 1080x2400; clock and zone set by the driver | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | FAIL | `acceptance/emu-a/time-rollover/`: the date header follows midnight in the foreground and after a resume, and zone moves both ways, but the evening reflection sheet opened at 00:00:51 for the new day (app defect older than this build; Candidate section); `acceptance/emu-b/reminder-zone/` and `reminder-dst/`: PASS | lead (Claude) | 2026-12-16 |
| E08 | Rotation | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-a, 1080x2400 | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-a/rotation/`: each of the four tabs stays selected in landscape and back in portrait; after process death the task returns to Insights | lead (Claude) | 2026-12-16 |
| E09 | Small phone layout | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-c (supplement: emu-a), 720x1552 at density 360 and 200% text | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | FAIL | `acceptance/emu-c/small-200/`, reviewed by the lead: nothing is cut off or overlaps on any tab or Reminders, but two headings break inside a word, "Lab result/s" on Insights and "Sleep performanc/e" on Progress (cosmetic; at 1080x2400 and 200% they wrap between words). These captures show the You tab's Plan group collapsed; `acceptance-supplement-e57e5ff/emu-a/small-200/`, the same QA copy driven by `e57e5ff`, shows it open: nothing on the You tab is cut off or overlaps, but its "High-pressure windows" row breaks inside two more words, "High-pressur/e windows" and "breathing-rese/t nudge" | lead (Claude) | 2026-12-16 |
| E10 | Tablet layout | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-c (supplement: emu-b), 1600x2560 at density 320, portrait and landscape | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-c/tablet/`, reviewed by the lead: every tab and Reminders in both orientations with the navigation rail, nothing cut off or overlapping. The portrait captures show the You tab's Plan group collapsed and the landscape ones show it open; `acceptance-supplement-e57e5ff/emu-b/tablet/`, driven by `e57e5ff`, shows it open in both: the Plan rows fit, with nothing cut off or overlapping | lead (Claude) | 2026-12-16 |
| E11 | Reminders post at the chosen local time | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-a, 1080x2400 | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-a/reminder/`: posted once at the chosen 05:40, not before, next run the next day at 05:40; `acceptance/emu-a/reminder-late/`: held back by a force-stop past its time, posted once when the app started, then back to the chosen time (not Doze coverage) | lead (Claude) | 2026-12-16 |
| E12 | Private photo lifecycle: add, crop, replace and remove | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-b, 1080x2400 | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `acceptance/emu-b/photo/`: two synthetic PNGs with EXIF orientations 6 and 3 picked and cropped (both crops upright, reviewed by the lead), saved as one private 0600 JPEG without EXIF; replace changed it; remove deleted it and the add offer returned; originals unchanged | lead (Claude) | 2026-12-16 |
| E13 | Local erasure removes records, tokens, photo, exports and reminder jobs | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-b, 1080x2400 | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | OPEN | `acceptance/emu-b/erase/`: with a photo, an export, a live reminder job and settings in place, Delete local data returned to onboarding; photo folder and exports empty, no reminder job, every table empty, audit only ALL_DATA_DELETED, settings cleared but for the two sample-data flags. Tokens keep the row open: the candidate run did not check them, as sample mode stores none. Three tests added after the candidate, with the app code unchanged since `7a7d86d`, check them (`token-tests-after-candidate/`). `SourceRemovalTest.deletingLocalData_clearsEveryStoredToken` saves a token under every key constant the token store defines, runs the view model's erase with the in-memory store and finds them all gone. `AuthManagerTest.releaseAndDefaultBuilds_useTheKeystoreStoreOnlyWhenATokenFileExists` checks that a release or default build uses the Keystore-backed store exactly when an earlier build left its token file. The instrumented `EncryptedTokenStoreTest.clearingBothProviders_removesTheirTokens`, run on emu-a, saves a token under every key constant of that store, clears both providers and finds them all gone. Each fails with what it checks taken out. The row closes when the final candidate's run includes all three: the unit tests in step 1 and the instrumented one in step 6 | lead (Claude) | 2026-12-16 |
| E14 | Destructive tests used synthetic fixtures only (`FIXTURES.txt` hashes) | Emulator, AVD nqs60test (sdk_gphone64_arm64), emu-b, import, photo and erase | Android 15 (API 35) userdebug, AE3A.240806.043 | QA copy `cc31e8cb…` of APK `4e4ecf64…` | `7a7d86d` | PASS | `fixtures/FIXTURES.txt` (SHA-256 `7069d744…`, marked not real health data; each pushed file matched its listed hash before the push); `acceptance/emu-b/photo/inputs/SHA256SUMS` and `acceptance/emu-b/erase/inputs/SHA256SUMS` (generated synthetic pictures) | lead (Claude) | 2026-12-16 |
| E15 | Signed manifest: six permissions, seven exported components and their guards, backup and cleartext settings, SDK levels | Candidate files, checked with aapt2, bundletool, apksigner and zipalign | — | APK `4e4ecf64…`, AAB `876ee2a6…`, QA copy `cc31e8cb…` | `7a7d86d` | PASS | `inspection/inspect.log` (72 checks, 0 failed) and `inventory.json`: six permissions, seven exported components with their guards, no backup or cleartext, minSdk 26, targetSdk 36 | lead (Claude) | 2026-12-16 |
| E16 | Resolved runtime dependencies equal the last reviewed list, or every change is reviewed | Candidate files, checked with aapt2, bundletool, apksigner and zipalign | — | AAB `876ee2a6…` | `7a7d86d` | PASS | 186 components, equal to the list reviewed at `1e930e9` (−0 +0): `inspection/inspect.log`, `inspection/expected-deps-1e930e9-report.txt` | lead (Claude) | 2026-12-16 |
| E17 | SDK disclosures: bundle dependency metadata present; network-capable SDKs match the store inventory | Candidate files, checked with aapt2, bundletool, apksigner and zipalign | — | AAB `876ee2a6…` | `7a7d86d` | PASS | Bundle dependency metadata present; the 34 libraries named in V2_STORE_READINESS match at their versions; no analytics, advertising or crash SDK: `inspection/inspect.log`, `inspection/e17-inventory-check.txt` | lead (Claude) | 2026-12-16 |
| E18 | Backup and device-transfer exclusions in the packaged rules | Candidate files, checked with aapt2, bundletool, apksigner and zipalign | — | APK `4e4ecf64…`, AAB `876ee2a6…` | `7a7d86d` | PASS | Cloud-backup and device-transfer rules exclude every health-data store, with no includes; cloud backup requires end-to-end encryption: `inspection/inspect.log` | lead (Claude) | 2026-12-16 |
| E19 | Version code and name match the owner's choice (O11) | Candidate files, checked with aapt2, bundletool, apksigner and zipalign | — | APK `4e4ecf64…`, AAB `876ee2a6…` | `7a7d86d` | BLOCKED | Built as 1.1.0 (2), which QA builds already used; waits for the owner's choice (O11): `inspection/inspect.log` | lead (Claude) | 2026-12-16 |
| E20 | Release unit tests and release lint, which CI does not run | Build host: macOS 27.2.1 arm64, JDK 17.0.19, Gradle 8.13 offline | — | APK `4e4ecf64…`, AAB `876ee2a6…` | `7a7d86d` | PASS | `testReleaseUnitTest` 1027 tests, 0 failures, 0 skipped; `lintRelease` passed with 29 warnings and 1 hint: `candidate/reports/summary.txt` | lead (Claude) | 2026-12-16 |
| E21 | 16 KB page size: `zipalign -P 16` and native library LOAD alignment | Candidate files, checked with aapt2, bundletool, apksigner and zipalign | — | APK `4e4ecf64…`, AAB `876ee2a6…`, QA copy `cc31e8cb…` | `7a7d86d` | PASS | `zipalign -c -P 16` passes on the APK and the QA copy; every native library's LOAD segments are aligned to 16 KB or more in the APK and AAB: `inspection/inspect.log` | lead (Claude) | 2026-12-16 |

### Human review

| id | check | device and configuration | OS build | candidate SHA-256 | commit | result | evidence location | reviewer | date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| H01 | TalkBack spoken output on the four tabs, a metric detail, settings and photo crop | — | — | — | — | OPEN | — | — | — |
| H02 | Accessibility Scanner (needs a Play-enabled device) | — | — | — | — | OPEN | — | — | — |
| H03 | Grayscale | — | — | — | — | OPEN | — | — | — |
| H04 | 200% text | — | — | — | — | OPEN | — | — | — |
| H05 | Reduced motion | — | — | — | — | OPEN | — | — | — |
| H06 | Physical photo replacement and removal on a test profile | — | — | — | — | OPEN | — | — | — |

### Owner

| id | check | device and configuration | OS build | candidate SHA-256 | commit | result | evidence location | reviewer | date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| O01 | Developer identity and a monitored support and privacy contact | — | — | — | — | OPEN | — | — | — |
| O02 | Public HTTPS policy, linked in the app and in Console (`SPARTAN_PRIVACY_POLICY_URL` is blank in a default candidate; a candidate takes the URL only from a committed default in `app/build.gradle.kts`) | — | — | — | — | OPEN | — | — | — |
| O03 | Health apps declaration | — | — | — | — | OPEN | — | — | — |
| O04 | Data safety, reviewed SDK by SDK | — | — | — | — | OPEN | — | — | — |
| O05 | Wearable disclosure | — | — | — | — | OPEN | — | — | — |
| O06 | Signed upload artifact: the owner signs a copy of the final candidate's unsigned AAB, hashed in E01 once E01 is run on it (`876ee2a6…` is the `7a7d86d` build, not for signing) | — | — | — | — | OPEN | — | — | — |
| O07 | Store screenshots, taken from the final candidate's QA copy on an emulator or a test device with no personal data, in sample mode | — | — | — | — | OPEN | — | — | — |
| O08 | Complete general-wellness disclaimer retained in the app and listing | — | — | — | — | OPEN | — | — | — |
| O09 | Real WHOOP and overnight testing stay on the [personal debug track](ANDROID_PERSONAL_SYNC.md) | — | — | — | — | OPEN | — | — | — |
| O10 | No live-sync claims for the public build | — | — | — | — | OPEN | — | — | — |
| O11 | Version: 1.1.0 (2) is already used by QA builds; keep it or choose new values | — | — | — | — | OPEN | — | — | — |
| O12 | Keep the exported, caller-verified `HealthDataSdkService` (rationale in [store readiness](V2_STORE_READINESS.md)) or remove it from the public build | — | — | — | — | OPEN | — | — | — |
| O13 | Lift the distribution HOLD in a message naming the exact commit and target | — | — | — | — | OPEN | — | — | — |

Removing `HealthDataSdkService` (O12) would change the manifest: update
`robolectric/ReleaseManifestTest.kt` and `EXPORTED` in `inspect_artifacts.py` with it. A new
version (O11) likewise updates `app/build.gradle.kts`, the test and the inspection defaults.

## Harness dry run (not a candidate)

December 15 and 16, 2026. These runs checked the scripts end to end, on `1e930e9` and, the last,
on `d693f34`. They are not candidate evidence and fill no ledger row.

- Five builds from fresh clones of `1e930e9`, three artifacts-only and two full (the last full and
  artifacts-only runs used an earlier version of the scripts in `d902e78`, from before git also
  ignored attributes files), produced identical files:

  | file | SHA-256 |
  | --- | --- |
  | `app-release-unsigned.apk` | `ba9dcbdd32397c625b8331897f138c85dff207d244c3df22620897e13825f927` |
  | `app-release.aab` | `f2897280352bce92e8266e9fe7ceb3495e0bbfefd1f02cbf4ed87c7b630e1a10` |
  | `mapping.txt` | `fc0ad887cb8cab4ea858132bc3182a752d16978faf23c27d97290ce0befc6633` |

- The APK and AAB embed revision `1e930e97eb8f360a65e2a306c3035812820d28e5`.
  `inspect_artifacts.py --candidate` passed all 72 checks on the latest full run: a full build
  record, version 1.1.0 (2), minSdk 26 and targetSdk 36, the six permissions, the seven exported
  components, backup and cleartext settings, an unsigned APK and AAB, 16 KB alignment, the R8
  mapping, 186 runtime dependencies equal to the reviewed `1e930e9` list, and a QA copy with one
  debug signer. On the latest artifacts-only run it failed only the two build-record checks (the
  result line and the full run), as intended; the same files passed all 66 checks when named with
  `--apk`, `--aab`, `--mapping` and `--qa-apk`.
- Both full runs passed all nine Gradle tasks with Gradle limited to the allowlisted environment:
  951 release and 951 debug unit tests with no failures or skips, 29 lint warnings and 1 hint in
  each variant, and Kover. Robolectric downloaded nothing.
- `--sign-qa` with a throwaway debug key produced a QA copy whose contents equal the release APK.
  Its hash depends on the key, so it is not recorded.
- On December 16 a full run on `d693f34`, the commit that adds the instrumented-test APK, checked
  steps 1, 2 and 6 as then written, with `--min-free-gib 5` (this machine had 7 GiB free) and
  without `--sign-qa`.
  All ten Gradle tasks passed: 1029 release and 1029 debug unit tests, `SourceRemovalTest` and
  `AuthManagerTest` among them, 29 lint warnings and 1 hint in each variant, and Kover.
  `inspect_artifacts.py --candidate` passed 67 checks, the 72 without the QA copy's five. Its
  `app-debug.apk` is the candidate's, byte for byte; its release APK and AAB differ from the
  candidate's only in `META-INF/version-control-info.textproto`, which names the commit. Step 6 on
  emu-a with its two debug APKs passed, OK (9 tests), `EncryptedTokenStoreTest` among them; it
  installed over the app already there, which the step did not yet ask to remove. Step 6 as
  `250ffa5` rewrote it passed later on the same emulator and APKs, OK (9 tests). Both records are
  in the evidence folder's `dryrun-d693f34/`.

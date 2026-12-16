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
   `SPARTAN_*`, `WHOOP_*`, `GOOGLE_*` or signing variable, a Gradle init script (a `*.gradle`,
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
   report, `testReleaseUnitTest`, `lintRelease`, `assembleDebug`, `testDebugUnitTest`,
   `lintDebug` and `koverVerifyDomain`. Then come `git diff --check`, a check that no tracked
   file changed and a check that the release APK is unsigned. `--artifacts-only` runs the first
   three tasks and ends its record with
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

## Ledger

Result is PASS, FAIL, BLOCKED or OPEN. Engineering rows stay OPEN until the lead fills them from
the candidate run. Human and owner rows stay OPEN until the reviewer or the owner completes them.
Leave every unrun check open.

### Engineering

| id | check | device and configuration | OS build | candidate SHA-256 | commit | result | evidence location | reviewer | date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| E01 | Rebuild the exact candidate from a clean clone; hash the APK and AAB | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E02 | Upgrade in place over the prior QA build; data and reminders kept | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E03 | Clean install and first-launch choices | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E04 | Offline import and retry (fixture set A) | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E05 | Stale input (fixture set S) and an unknown file (`bad.csv`) | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E06 | Denial of a previously enabled permission (notifications) | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E07 | Time changes: time zone, daylight saving and manual clock | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E08 | Rotation | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E09 | Small phone layout | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E10 | Tablet layout | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E11 | Reminders post at the chosen local time | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E12 | Private photo lifecycle: add, crop, replace and remove | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E13 | Local erasure removes records, tokens, photo, exports and reminder jobs | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E14 | Destructive tests used synthetic fixtures only (`FIXTURES.txt` hashes) | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E15 | Signed manifest: six permissions, seven exported components and their guards, backup and cleartext settings, SDK levels | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E16 | Resolved runtime dependencies equal the last reviewed list, or every change is reviewed | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E17 | SDK disclosures: bundle dependency metadata present; network-capable SDKs match the store inventory | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E18 | Backup and device-transfer exclusions in the packaged rules | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E19 | Version code and name match the owner's choice (O11) | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E20 | Release unit tests and release lint, which CI does not run | — | — | — | — | OPEN | lead fills after the candidate run | — | — |
| E21 | 16 KB page size: `zipalign -P 16` and native library LOAD alignment | — | — | — | — | OPEN | lead fills after the candidate run | — | — |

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
| O06 | Signed upload artifact: the owner signs a copy of the unsigned candidate AAB hashed in E01 | — | — | — | — | OPEN | — | — | — |
| O07 | Store screenshots | — | — | — | — | OPEN | — | — | — |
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

December 15 and 16, 2026. These runs checked the scripts end to end on `1e930e9`. They are not
candidate evidence and fill no ledger row.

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

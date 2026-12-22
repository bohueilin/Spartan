# Spartan Android v2 implementation report

Prepared 2026-10-26. The Android presentation, private profile-photo workflow, and general-wellness copy are implemented against the owner-supplied specification; the public-safe contract is [SPARTAN_ANDROID_V2_SPEC.md](SPARTAN_ANDROID_V2_SPEC.md). Existing four-destination navigation and plan-generation engines remain in place. Automated debug/release verification and the recorded emulator checks pass; store submission and complete human device acceptance remain open.

## Implemented behavior

- White light canvas, ink and secondary text, deep-teal controls, soft-teal heroes, 16dp gutters, shared radii and the existing open Inter typeface. New selectors and photo controls provide at least 48dp touch targets; text flows or scrolls instead of relying on fixed-height text blocks.
- Today uses a date pill, one greeting headline, runtime recovery and personal-history context, leading completion controls, a teal completed state, and horizontally browsable activity steps. The existing Today, Insights, Progress and You destinations and icons are retained.
- Insights offers Today/Week/Month and category selectors with one signal per carousel page. Charts, dates, latest values and captions use runtime readings. Missing selections show an empty state. Future/nonfinite readings are excluded, and personal baselines are rebuilt when filtering changes their history. Metric detail and lab rows show recorded values and personal trends without clinical classifications or population bands.
- Progress retains the goal-first layout, real weekly-review copy, active-day definitions, sample counts and forgiving consistency. The illustrative projection surface is removed.
- You retains five settings groups and adds a private photo/initials avatar, selected-goal description, and mutually exclusive Add/Change photo controls, with Remove when a saved copy exists.
- Android Photo Picker selects one image without storage permission. Its stream is copied into private staging; bounded decoding and all EXIF orientations precede an accessible square-crop dialog. Save creates a 768px JPEG without source EXIF and atomically replaces `filesDir/profile/profile.jpg`. Cancel preserves the saved copy; Remove and local-data erasure delete private copies only. Generation checks reject stale work; pending crops can be restored after process recreation. Errors use initials.
- Supplied check-off and recovery motion is adapted for Android parsing and runtime recovery values. State changes use springs, one-shot playback does not loop, and reduced motion snaps to final states. Loading placeholders and import status avoid continuous animation.
- Full “not a medical device” language appears in onboarding/About and prepared store copy. Legacy range routes show recorded history. Connection copy reflects actual mock/stub build flags. A configured HTTPS privacy-policy link opens only after a tap; the blank default is explicitly unresolved.

## File-by-file changes

Paths below are repository-relative. Original user-supplied root package files remain inputs and are excluded from this implementation inventory.

| File | Change |
| --- | --- |
| `.gitignore` | Keeps the owner-supplied private/reference package local; app assets remain tracked. |
| `AGENTS.md` | Makes the public v2 wellness contract authoritative over legacy clinical display examples. |
| `.env.example` | Adds a blank, documented `SPARTAN_PRIVACY_POLICY_URL` configuration placeholder. |
| `app/build.gradle.kts` | Exposes that policy URL through BuildConfig and adds AndroidX ExifInterface for local photo orientation. |
| `app/src/main/AndroidManifest.xml` | Removes WorkManager's unused merged foreground-service permission; adds no storage/media permission. |
| `app/src/main/java/com/spartan/ui/theme/Theme.kt` | Applies the white/ink/secondary/deep-teal light palette while retaining dark-theme support. |
| `app/src/main/java/com/spartan/ui/theme/Tokens.kt` | Updates small radius, hero/zone/completion colors and live system reduced-motion observation. |
| `app/src/main/java/com/spartan/ui/theme/Typography.kt` | Adjusts small body and label sizes while retaining bundled Inter. |
| `app/src/main/java/com/spartan/ui/components/Components.kt` | Sets the shared 16dp gutter and updates hero/button presentation. |
| `app/src/main/java/com/spartan/ui/components/Charts.kt` | Integrates the recovery component, live reduced-motion handling, band fade, and visible/spoken date/value-axis captions. |
| `app/src/main/java/com/spartan/ui/components/LottieMoments.kt` | Adapts check-off JSON ordering/layering, teal colors, static fallback, one-shot suppression and bounded completion-radius spring. |
| `app/src/main/java/com/spartan/ui/components/RecoveryLottieRing.kt` — new | Adapts the supplied ring to runtime recovery, with one-shot/reduced-motion behavior and a static fallback. |
| `app/src/main/java/com/spartan/ui/navigation/SpartanRoot.kt` | Wires existing routes to photo operations and the Today progress shortcut; honors reduced motion in transitions. |
| `app/src/main/java/com/spartan/ui/screens/CheckInScreen.kt` | Adds date navigation, greeting, personal-history context, leading checks, wrapping plan header and activity-step carousel. |
| `app/src/main/java/com/spartan/ui/screens/InsightsScreen.kt` | Adds selectors/carousel, finite/date filtering with baseline reconstruction, compact value/trend presentation, shared valid-history presentation, axis descriptions and neutral lab history. |
| `app/src/main/java/com/spartan/ui/screens/MetricDetailScreen.kt` | Removes clinical/target interpretation surfaces; adds generic professional guidance, accessible chart-axis context and a wrapping/stacked action footer for narrow or large-text layouts. |
| `app/src/main/java/com/spartan/ui/screens/ProgressScreen.kt` | Removes the illustrative trajectory card while preserving goal, weekly stats, consistency and review behavior. |
| `app/src/main/java/com/spartan/ui/screens/YouScreen.kt` | Adds the photo picker/header/controls and goal description; removes the population-ranges entry from settings. |
| `app/src/main/java/com/spartan/ui/screens/ProfilePhotoCropDialog.kt` — new | Provides scrollable square preview, labeled zoom/position sliders, Save and Cancel controls. |
| `app/src/main/java/com/spartan/data/profile/ProfilePhotoStore.kt` — new | Implements bounded private copy/decode, EXIF correction, crop/resize/re-encode, atomic replacement, restoration and generation-guarded cleanup. |
| `app/src/main/java/com/spartan/ui/screens/MainViewModel.kt` | Integrates photo state and IO operations, cancellation/error handling and private-photo deletion into local-data erasure. |
| `app/src/main/java/com/spartan/ui/screens/PlanSettingsScreens.kt` | Converts the restored legacy ranges route into a personal recorded-history screen. |
| `app/src/main/java/com/spartan/ui/screens/Screens.kt` | Uses the full wellness disclaimer, validates/opens the configured policy URL, neutralizes legacy clinical labels and updates onboarding motion. |
| `app/src/main/java/com/spartan/ui/screens/ConnectionsScreen.kt` | Matches disclosure text to import/sample/live flags and exposes import progress without looping animation. |
| `app/src/main/java/com/spartan/ui/screens/SkeletonComponents.kt` | Replaces continuously animated placeholders with still loading state. |
| `app/src/main/res/raw/spartan_checkoff_v2.json` — new | Bundles the supplied local check-off animation. |
| `app/src/main/res/raw/spartan_ring_v2.json` — new | Bundles the supplied local recovery animation; presentation replaces its example score. |
| `app/src/main/res/values/profile_photo.xml` — new | Adds photo selection, crop, privacy, progress/error and accessibility copy. |
| `app/src/main/res/values/strings_airbnb_v2_insights.xml` — new | Adds selectors, empty states, own-history comparisons and runtime axis captions. |
| `app/src/main/res/values/strings_wellness_v2.xml` — new | Adds generic professional guidance, policy-link states and accurate import/sample disclosures. |
| `app/src/main/res/values/strings.xml` | Updates disclaimer, onboarding, privacy/deletion, connections, history and neutral status copy. |
| `app/src/main/res/values/strings_goals.xml` | Removes goal-wizard wording that promised tighter population ranges. |
| `app/src/main/res/values/strings_labs.xml` | Uses a generic healthcare-professional prompt. |
| `app/src/main/res/xml/data_extraction_rules.xml` | Excludes the entire private profile directory from cloud backup and device transfer. |
| `app/src/test/java/com/spartan/data/profile/ProfilePhotoStoreTest.kt` — new | Exercises crop pixels, eight EXIF orientations, bounded decoding, metadata removal, replacement/cancel/remove, corrupt/interrupted input, restoration and stale-work erasure. |
| `app/src/test/java/com/spartan/ui/AirbnbV2InsightsTest.kt` — new | Tests category/date selection, card-to-detail consistency with future/nonfinite history, and suppression of clinical interpretations in rendered lab/detail surfaces. |
| `app/src/test/java/com/spartan/ui/PrivacyPolicyLinkTest.kt` — new | Tests accepted HTTPS URLs and rejection of malformed, non-HTTPS or credential-bearing destinations. |
| `app/src/test/java/com/spartan/ui/WellnessPresentationTest.kt` — new | Tests the legacy history route and configured/unconfigured policy-link behavior. |
| `app/src/test/java/com/spartan/ui/AboutScreenTest.kt` | Verifies the full disclaimer. |
| `app/src/test/java/com/spartan/ui/CalmThemeTest.kt` | Adds live system animation-scale handling coverage. |
| `app/src/test/java/com/spartan/ui/InsightsHelpersTest.kt` | Covers selected date windows, future/nonfinite readings and sanitized baseline behavior. |
| `app/src/test/java/com/spartan/ui/InsightsScreenTest.kt` | Updates carousel, own-history and neutral-lab assertions. |
| `app/src/test/java/com/spartan/ui/LottieMomentsTest.kt` | Tests supplied parsing/rendering, recovery adaptation, check-off state and reduced-motion behavior. |
| `app/src/test/java/com/spartan/ui/MetricDetailScreenTest.kt` | Updates lab-detail expectations to personal-history presentation; adds a native-rendered 360dp/200% action-title overflow regression. |
| `app/src/test/java/com/spartan/ui/ProgressScreenTest.kt` | Verifies projection removal and retained weekly-review behavior. |
| `app/src/test/java/com/spartan/ui/TodayScreenTest.kt` | Adds runtime recovery/personal-usual coverage, including exclusion of future wearable readings. |
| `app/src/test/java/com/spartan/ui/TokenContrastTest.kt` | Updates contrast assertions for the v2 hero/completion palette. |
| `app/src/test/java/com/spartan/ui/YouScreenTest.kt` | Covers profile/photo control states, cancellation, initials, goal description and retained settings groups. |
| `docs/COMPLIANCE.md` | Replaces unsupported readiness claims with current release gates and wellness positioning. |
| `docs/PLAY_STORE_LISTING.md` | Prepares unpublished general-wellness copy with hardware/source disclosures and the full disclaimer. |
| `docs/PRIVACY_POLICY.md` | Prepares an unpublished policy describing local data/photos, SDK/external flows, deletion limits and missing contact/URL. |
| `docs/RELEASE_CHECKLIST.md` | Links v2 readiness requirements and submission gates. |
| `docs/SECURITY_PRIVACY_CHECKLIST.md` | Updates private-photo, backup, SDK and data-safety checks. |
| `docs/V2_STORE_READINESS.md` — new | Records public-policy/contact blockers, SDK/permission inventory, Console requirements and acceptance gates. |
| `docs/superpowers/plans/2026-10-26-spartan-airbnb-v2.md` — new | Records scope, implementation steps and remaining acceptance work. |
| `docs/SPARTAN_ANDROID_V2_SPEC.md` — new | Publishes the technical contract without owner health/profile references. |
| `docs/V2_DEVICE_ACCEPTANCE.md` — new | Records additional emulator privacy, permission, missing-data and accessibility checks. |
| `docs/V2_PIXEL_TEST_BUILD.md` — new | Records the local QA installation and feedback steps without personal installation history. |
| `docs/V2_IMPLEMENTATION_REPORT.md` — new | Records this change inventory, verified results and handoff limits. |

## Verified automated results

| Check | Result |
| --- | --- |
| `./gradlew --no-daemon :app:assembleDebug` | Passed. |
| `./gradlew --no-daemon :app:testDebugUnitTest` | 734 tests passed; 0 failures, 0 errors, 0 skipped across 67 XML suites. |
| `./gradlew --no-daemon :app:lintDebug` | 0 errors, 86 warnings; XML also contains 1 informational hint. This is not a lint-clean claim. |
| `./gradlew --no-daemon :app:assembleRelease` | Passed; minified release rebuilt after the final footer fix. |
| `./gradlew --no-daemon :app:testReleaseUnitTest` | 734 tests passed; 0 failures, 0 errors, 0 skipped across 67 XML suites. |
| `:app:koverVerifyDomain` | Passed; 2,268 / 2,292 domain lines covered (98.95%), above the 95% gate. |
| Emulator instrumentation | 7 tests passed: Room migrations, encrypted token storage, Compose smoke and accessibility targets/semantics. Explicitly run on the emulator only. |
| `swift run SpartanChecks` | 107 tests, 32,573 assertions, 0 failures. |
| `git diff --check` | Passed. |

Unit-test evidence is in `app/build/test-results/testDebugUnitTest/` and `app/build/test-results/testReleaseUnitTest/`; lint evidence is in `app/build/reports/lint-results-debug.xml` and the corresponding HTML report. These generated outputs are local build artifacts.

Environment: JDK 17 (`JAVA_HOME` must point to a local JDK 17 installation) and Android SDK 36 (`sdk.dir` in ignored `local.properties`, or `ANDROID_HOME`, must point to the local SDK).

The earlier installed minified release QA APK is `app/build/outputs/v2-verification/spartan-v2-local-release.apk` (SHA-256 `c74f9df79308a76f181e4a57b1800a4176ad808eb7d91564ac070afd2a58747b`). It is signed with the local debug key for installation checks and **is not a store submission artifact**. The subsequent pre-push validation fix for future/nonfinite wearable history is newer than that Pixel-installed APK; the installation evidence remains tied to its recorded SHA-256.

## Pre-push validation and public commit contents

A fresh review found and fixed a wearable-history mismatch: Insights filtered
future/nonfinite values while Metric Detail could still show them, and Today
could lose its personal usual band. Three regression tests were observed failing
before the shared presentation filter and passing afterward. The fix leaves
stored readings and planning engines unchanged, preserves raw dated audit rows,
and retains existing lab-entry date semantics. Invalid raw values display Pending.

The complete debug/release suites, builds, lint, CI coverage gate, seven emulator
instrumentation tests and iOS check executable were verified after this fix.
The rebuilt release was installed and launched on the emulator. The validated QA
APK is `app/build/outputs/v2-verification/spartan-v2-validated-release.apk`, SHA-256
`d614f3b8c09efa321a3934362c340920e5003bb1ec7b15f52a4de083af033f4b`.
It uses a local debug key and is not a store artifact. The Pixel was left on its
previously installed candidate so this validation would not interrupt owner testing.

The repository is public. `.gitignore` preserves the root owner-supplied specs,
reference PNG/WebP/MP4 files, duplicate HTML prototypes and superseded research/
Lottie references locally. Some explicitly contain readings/profile details from
real screens. They are not part of the public commit. The used, shape-only
Lottie assets under `app/src/main/res/raw/` are included, together with all
implementation/test changes and the sanitized technical specification. The
original local files were not deleted. A credential-marker review found no
private-key or provider-token patterns in the candidate files; this is a bounded
check, not a comprehensive security assessment.

Git publication requires the owner's exact-commit/target authorization under the
original request. Store submission remains independently blocked by the gates below.

## Release-device validation

The original redesign acceptance was exercised locally on `emulator-5554`, Android API 35. In the owner-requested follow-up, the same release APK was installed in place on a Pixel test device without clearing app data or changing Pixel settings; see [V2_PIXEL_TEST_BUILD.md](V2_PIXEL_TEST_BUILD.md). The app used sample data with the existing default integration flags and the emulator in airplane mode. Screenshots are local, ignored artifacts in `app/build/outputs/v2-verification/`.

| Check | Observed evidence / limits |
| --- | --- |
| Real values and completion | Today showed the runtime 42% Yellow recovery and 56–63% personal usual band. A breathing action changed the actual counter from 0 of 5 to 1 of 5, with a filled teal check, soft tint and unchanged full-strength text. Undo restored 0 of 5. The example 64% / three actions was not inserted. |
| Photo Picker lifecycle | Single-image Android picker opened without any photo/storage permission prompt. Cancel retained initials. A synthetic 6000×4000 JPEG with EXIF orientation 6 appeared correctly rotated in the app's square crop. Save displayed its circular private copy; force-stop/restart retained it. Replacing it with an app-owned image changed the avatar; Remove restored initials and Add photo. Both gallery fixture files remained present. |
| Crop rotation | Rotating the emulator to landscape retained the pending crop; returning to portrait allowed Save. The dialog is scrollable when controls exceed viewport height. |
| 200% font scale | Captured Today, Insights, Progress, You and Plan Settings at 200%. Text reflowed, filters scrolled, day labels thinned and navigation labels stayed visible. Scrolled Insights retained readable axes, units, dates and latest value. Review found and fixed Metric Detail's long footer title; its native 360dp/200% regression proves the full title and 48dp Add control fit. The rebuilt release was reopened on HRV at 200%; the complete “5-minute breathing protocol” title and its stacked status remained visible (`hrv-footer-font200-final-release.png`). |
| Small phone / tablet | Captured all four main screens at 360×640dp and 800×1280dp. Existing adaptive navigation uses the same four labeled destinations (bottom bar on phones, existing rail on tablets). No parallel navigation was added. |
| Reduced motion | Device runtime animation scale was toggled between 1 and 0; the completed/check states remained correct. Automated tests cover immediate final states, live changes, one-shot consumption, rendering and actual ring values. Original emulator animation setting was restored. |
| TalkBack | TalkBack 15 bound successfully and a visible focus ring was observed in Metric Detail. Semantic tests cover recovery zone/value, chart summary with units/dates, checkbox state and crop controls. This is a service/focus smoke check, **not complete human spoken-output or navigation acceptance**. |
| Offline / disconnected | Sample-based Today, Insights, Progress, You and photo editing worked in airplane mode without a connected wearable. Actual provider disconnect/reconnect, each data-type denial and real integration error flows were **not exercised**: live integrations and Health Connect are disabled in this candidate. |
| Manifest | The freshly packaged release declares notifications, Internet and required local scheduling/AndroidX receiver permissions. No storage/media, camera, foreground-service, body-sensor or Health Connect permissions. See `release-permissions.txt`. |

Contrast calculations: ink on white **15.91:1**; secondary on white **9.15:1**; white on primary teal **7.81:1**; secondary on hero tint **8.05:1**; all three zone text colors on the hero tint **≥5.71:1**. Existing token contrast tests pass. Zone words, percentages and ring shape provide information beyond color. The OS grayscale toggle did not produce a transformed screenshot. Follow-up luminance-only screenshot inspection confirmed that zone words, ring shape, latest-point labels, chart axes, action labels and settings remain understandable without color; evidence is `grayscale-acceptance-contact-sheet.png`. This is screenshot-level inspection, not an OS display capture.

Follow-up notification denial, export cancellation and accessibility evidence is tracked in [V2_DEVICE_ACCEPTANCE.md](V2_DEVICE_ACCEPTANCE.md). Remaining human gates include comprehensive TalkBack spoken-output review and physical-device/OEM picker coverage. Accessibility Scanner is not installed; the emulator has only the Play licensing package, with no official store activity to install it. Live WHOOP/Calendar/Health Connect permissions are not applicable to this import/sample configuration; enabling those adapters requires a new permission/disconnection acceptance pass. Corrupt/interrupted-photo and all eight EXIF orientations are covered by unit tests; only the described large rotated image was exercised through the device picker. No store-readiness claim follows from emulator tests.

## Recommendation

Keep the work local for review and complete the remaining human/device acceptance before treating the v2 candidate as ready. Store submission remains blocked on the requirements in [V2_STORE_READINESS.md](V2_STORE_READINESS.md): a public non-geofenced/non-PDF policy URL, real monitored support/privacy contact, exact-release Health apps/Data safety declarations, and human device/accessibility acceptance.

No Airbnb logo, wordmark, proprietary font, photos, screenshots, copy or badge assets were copied. The UI uses open Inter and Spartan's own tokens; the user-supplied motion was adapted locally. The implementation and acceptance passes performed no remote deployment, publication, Console submission or paid API call. Git publication is a separate owner-authorized step.

## Top risks + mitigations

- **Acceptance evidence is incomplete:** finish and record device checks; keep human accessibility gates explicit.
- **Release disclosures can drift from flags/SDKs:** review the final artifact, public policy, live-integration flags and Console answers together.
- **Warnings remain:** triage the 86 lint warnings before store release; successful assembly and unit tests do not resolve them automatically.

## Next 3 actions

1. Complete the remaining human accessibility, physical-device and privacy-control acceptance checks.
2. Supply the real contact and hosted policy URL, configure the link, and complete artifact-specific Console declarations.
3. Review the local diff and residual lint warnings; prepare production signing only after release approval.

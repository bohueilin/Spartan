# Spartan v2 — wellness and store readiness

Local build review updated December 12, 2026. The policy references below retain their original review date. Console declarations, publication and approval remain unverified. This checklist supersedes older release-document claims about clinical presentation, SDKs, and Data safety.

## Decision

Position Spartan as an independent, founder-led general-wellness app for turning exported wearable data into a daily activity plan. Show recorded values and changes against the user's own history. Do not present clinical classifications, population reference bands, predicted health outcomes, or medication/supplement advice. Existing internal clinical models are legacy implementation details, not a user-facing interpretation service.

The visible disclaimer in About and onboarding, and the full store description, must say: Spartan is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. Consult a healthcare professional for medical advice, diagnosis, or treatment.

## Submission gates

| Gate | Current evidence / required action |
| --- | --- |
| Android target | Daybreak compiles and targets API 36. Recheck the final upload artifact, its version code and device behavior. Local QA signing does not authorize a store upload. See [Daybreak evidence](DAYBREAK_BUILD.md). |
| Health apps declaration | **Not submitted/verified.** Complete the declaration for the actual health and fitness features in the candidate artifact. Select the current Console categories that accurately describe activity planning, sleep, and wearable-data use. |
| Public privacy policy | **Blocked.** No public Spartan policy URL exists in the repository/configuration reviewed. `SPARTAN_PRIVACY_POLICY_URL` defaults to blank. Supply an owner-approved, active HTTPS HTML URL available without login or geofencing, readable without downloads and not editable by visitors. A candidate takes it only from a committed default, because `build_candidate.sh` refuses `SPARTAN_*` configuration: commit the approved URL as the default of `cfg("SPARTAN_PRIVACY_POLICY_URL", …)` in `app/build.gradle.kts` before the candidate build, enter it in Console and verify the in-app link on a device. Do not substitute a repository Markdown path or an invented URL. |
| Developer/contact identity | **Blocked.** A real monitored support/privacy contact has not been supplied. The old `support@spartan.app` address was a placeholder, not verified contact information. Confirm the developer identity shown in Console and policy. |
| Data safety | **Not submitted/verified.** Review every runtime SDK and the exact release flags. Do not infer “no collection” from “no Spartan server.” Third-party transmission counts even if the developer receives nothing; Google's definitions include specific exceptions that must be assessed per flow. |
| Wearable disclosure | Describe WHOOP data export as the current real-data source. A WHOOP device/account is needed to obtain the user's own WHOOP export; sample mode requires neither. The phone does not measure recovery, HRV, sleep, or lab values. No affiliation or endorsement is claimed. |
| Health Connect | Adapter dependency exists; `USE_HEALTH_CONNECT=false` by default and pinned false in every release build, no health permissions. Keep off in this candidate. Any activation needs a reviewed build change plus separate permissions, consent, disclosure, feature validation and declaration review. |
| Live integrations | WHOOP sign-in is limited to [explicitly configured personal debug builds](ANDROID_PERSONAL_SYNC.md). Whatever `local.properties` or the environment say, release compiles empty WHOOP and Google client values, omits the WHOOP callback, disables the Calendar callback and keeps the stub calendar. Do not advertise live sync or real Calendar availability. Recheck the exact artifact before submission. |
| Privacy controls | Verify import consent, disconnect, export destination notice, local delete, private-photo removal, and backup/transfer exclusions on the final release build. User-created exports and provider-held data remain under the user's control outside Spartan. |
| Device and accessibility checks | [Daybreak device results](DAYBREAK_BUILD.md) cover the Pixel update, tab navigation, plan explanation and picker cancellation. Emulator checks include large fonts, reduced motion, the photo lifecycle, offline flow and TalkBack focus. Human spoken-output review, physical photo replacement and removal, and Accessibility Scanner remain open. |

## SDK and data-flow inventory

Source: `app/build.gradle.kts`, `MainActivity`, integration adapters, export formatter and manifest. Version numbers below are directly declared, not a complete transitive dependency bill of materials. For the final candidate, `scripts/release-evidence/build_candidate.sh` captures `:app:dependencies --configuration releaseRuntimeClasspath` and `inspect_artifacts.py` compares the bundle's dependency metadata with the last reviewed list. Review every changed or transitive dependency before answering Console forms, and record the result in [release evidence](RELEASE_EVIDENCE.md).

| Runtime libraries / direct versions | Purpose and data handling to verify |
| --- | --- |
| Compose BOM 2024.12.01: Material 3, adaptive navigation/adaptive, icons, UI, preview; Activity Compose 1.9.3; Core KTX 1.15.0; Splashscreen 1.0.1 | Local UI and Android lifecycle. No app analytics or remote media added. Photo Picker is a user-directed OS selection flow, not whole-library access. |
| Lifecycle runtime/viewmodel Compose 2.8.7; Navigation Compose 2.8.5 | Local state/navigation. |
| Room KTX 2.6.1; DataStore Preferences 1.1.1 | On-device readings, profile, plans, preferences and journal/reflection records. |
| WorkManager runtime KTX 2.10.0; Hilt Android 2.52; Hilt Work 1.2.0; Hilt Navigation Compose 1.2.0 | Local work scheduling and dependency injection. Review merged scheduling permissions. |
| AndroidX concurrent-futures KTX 1.1.0 and Guava 31.1-android | Await local WorkManager schedule changes. Guava is explicitly available at compile time and resolved separately through runtime dependencies. Neither change introduces a network service. |
| Glance AppWidget 1.1.1 | Local home-screen widget; user-selected surface can reveal an activity title. |
| Lottie Compose 6.6.2 | Bundled local animation JSON. No remote animations or tracking. |
| Security Crypto 1.1.0 | Keystore-backed OAuth token storage. Hardware backing depends on the device; do not promise it universally. |
| Kotlinx Serialization JSON 1.7.3; OkHttp 4.12.0; Retrofit and serialization converter 2.11.0; AppAuth 0.11.1 | Optional provider API/OAuth traffic in explicitly configured debug builds only. Release builds pin mock/stub mode, so they do not start provider sign-in or sync. Tokens are sent to the relevant provider for authentication only when enabled and consented. |
| Health Connect client 1.1.0 | Present but disabled. No permission grant or health access in this candidate. |
| Google Play Review KTX 2.0.2 | Used by `MainActivity` at a completion milestone. Google handles ratings and review text; public reviews appear on Play, closed-track feedback can be visible to the developer. The user can delete reviews via Play/Google. Include the SDK in the form assessment; do not claim all SDKs stay offline. |
| AndroidX ExifInterface 1.3.7 | Reads orientation for the user-selected image before creating the metadata-free private copy. Photo is local-only and omitted from text exports. |
| Transitive libraries in the `1e930e9` release report (186 components): Play Review 2.0.2, Play Core common 2.0.4, Play services basement 18.4.0 and tasks 18.2.0 (from Play Review KTX); Tink 1.8.0 and Gson 2.8.9 (from Security Crypto); AndroidX Browser 1.3.0 (Custom Tabs, from AppAuth); Okio (DataStore, OkHttp, Lottie) | Arrive with the direct libraries above; no analytics, advertising or crash-reporting library is named in the report. Re-run the comparison on the final candidate and assess each change for the Data safety form. |
| Compiler/test/debug-only dependencies | Room/Hilt KSP, JUnit, Robolectric, test core, WorkManager testing, Espresso, Compose test/tooling and instrumentation runner are not release app collection SDKs. Confirm release resolution. |

There is no declared analytics, advertising, crash-reporting, or cloud backend SDK. This is a dependency/source audit, not proof of all runtime network behavior.

Explicit user actions also cross app boundaries: opening a YouTube video, opening the public policy, sharing an export, and submitting Play feedback. These must be described accurately. A URI for a video carries its public video ID, not health values; the destination still applies its own privacy practices.

## Permission audit

The app source declares `POST_NOTIFICATIONS` (optional local reminders) and `INTERNET` (flag-gated integrations; do not treat it as consent). The merged artifact also contains WorkManager's `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, and AndroidX's app-scoped dynamic-receiver signature permission. These support local workers/restoration. No camera, location, contacts, media-library/storage, body-sensor, or Health Connect permission is required for this version.

`FOREGROUND_SERVICE` came from WorkManager but no `setForeground`, `ForegroundInfo`, or foreground service invocation exists in app code. The source manifest removes that unused merged permission. Repeat the manifest audit and reminder checks on the final signed candidate. Future long-running work must separately justify its permission and service type.

Exported components in the release manifest are `MainActivity` (launcher) and the home-screen widget receiver, plus library components behind system permissions: Glance's `GlanceRemoteViewsService` (`BIND_REMOTEVIEWS`), WorkManager's `SystemJobService` (`BIND_JOB_SERVICE`), WorkManager's `DiagnosticsReceiver` and Profile Installer's `ProfileInstallReceiver` (`DUMP`). The Health Connect client merges an exported `HealthDataSdkService` without a permission; its calls accept only the Health Connect app's package (`com.google.android.apps.healthdata`) and reject other callers. Keeping it with this rationale or removing it from the public build is an open owner decision. `ReleaseManifestTest` pins this list and the permissions above, and `inspect_artifacts.py` rechecks them on the built candidate.

## Official references checked on 2026-10-26

- [Health Content and Services](https://support.google.com/googleplay/android-developer/answer/16679511?hl=en): health declaration, complete disclaimer, healthcare-professional reminder, required hardware transparency, minimum permissions, public policy requirements.
- [User Data](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en): handling disclosures, developer contact, retention/deletion, policy access, SDK responsibility.
- [Data safety form definitions](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en): on-device processing, third-party SDK traffic, user-directed sharing exceptions, testing-track requirements.
- [Google Play In-App Reviews data handling](https://developer.android.com/guide/playcore/in-app-review?hl=en): ratings/review-text flow and deletion. Developer remains responsible for form answers.

These policy checks inform release preparation. Store approval and regulatory status are not established by source review or by a disclaimer.

## Recommendation

Finish the private v2 validation and keep store submission blocked until the public policy, contact, exact SDK/flag inventory, and device evidence are ready.

## Top risks + mitigations

- Stale clinical copy can reappear through legacy routes: test the rendered routes and keep clinical engine output out of UI/export interpretation.
- Local-first can be overstated: disclose user-directed external flows and Play Review, and verify the exact candidate. Release builds pin the provider flags, but debug builds can differ.
- Documentation can precede implementation: keep unperformed Console/device actions unchecked and verify the fresh merged manifest and resolved dependencies.

## Next 3 actions

1. Supply the real support contact and an approved hosted policy URL; configure and exercise the in-app link.
2. Review the final release dependency tree/manifest and complete Health apps and Data safety declarations for that artifact.
3. Record release-device, accessibility, photo lifecycle, motion, privacy-control and offline acceptance results before submission.

## Local validation evidence

- `WellnessPresentationTest`: 3 rendered-UI tests passed in the combined targeted run on 2026-10-26. They cover the restored legacy history route without population bands, blank policy-link behavior, and opening only the configured URL after a tap.
- `PrivacyPolicyLinkTest` covers malformed/non-HTTPS/credential-bearing destinations and preserved explicit HTTPS destinations; include it in the final unit-test run.
- All `strings*.xml` resources parse; prepared store title/short/full copy lengths are 28/77/2377 characters (limits 30/80/4000), rechecked 2026-12-15.
- 2026-10-26: the newly merged debug manifest contains no `FOREGROUND_SERVICE` permission. Fresh release permissions and the resolved runtime dependency tree were captured; debug/release assembly and both 734-test suites pass, and lint has 0 errors / 86 warnings. Detailed evidence and remaining device gates are recorded in [V2_IMPLEMENTATION_REPORT.md](V2_IMPLEMENTATION_REPORT.md).
- 2026-12-15: `:app:testDebugUnitTest` and `:app:testReleaseUnitTest` each pass 962 tests with 0 failures and 0 skipped. The release tests also pass under both synthetic conflicting provider configurations, with and without Health Connect (see [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md)). `:app:lintDebug` and `:app:lintRelease` each report 0 errors, 29 warnings and 1 hint. `WellnessPresentationTest` (16 tests) now also covers release Connections copy and the import-removal dialog at 200% text. `SourceRemovalTest` covers the welcome sample and no-data choices, import removal, re-import, a simulated restart and Delete local data through the view model. The release merged manifest still contains the library-exported `HealthDataSdkService`; removing it is an owner decision.
- These checks do not establish Play approval, public-policy reachability or device acceptance. No publish/submit action was taken.

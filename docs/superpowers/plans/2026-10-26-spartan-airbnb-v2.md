# Spartan Android v2 Implementation Plan

> **For agentic workers:** Use executing-plans with bounded parallel tasks; the owner's supplied specification authorizes implementation. The original implementation scope was local-only; later commit/push requests are separate owner-controlled steps.

**Goal:** Apply the supplied Android presentation, private profile photo, and general-wellness store requirements to Spartan's existing screens.

**Architecture:** Keep `SpartanRoot`, `MainUiState`, existing history signals, and plan generation. Change presentation at existing screen/component seams; add an app-private photo store and crop sheet, with lifecycle state in the existing view model.

**Tech Stack:** Kotlin, Compose, Room/DataStore, Inter, existing Lottie; Android Photo Picker and ExifInterface for private image processing.

**Spec:** owner-supplied v2 spec, read in full and authoritative over supplied visuals. The public-safe contract is [SPARTAN_ANDROID_V2_SPEC.md](../../SPARTAN_ANDROID_V2_SPEC.md); private references remain local.

## Global constraints

- Local only: no push, deploy, publish, paid API calls, or modifications to plan rules.
- White light canvas, #222222 ink, #484848 secondary, #0B5D4E teal, #E7F3F0 tint; hero 28dp, card 20dp, small 14dp, gutter 16dp, touch targets at least 48dp.
- Runtime values and dates only; missing data never becomes zero. Retain four nav destinations and icons.
- Photo Picker single ImageOnly; no storage permission or retained URI; bounded decode, EXIF correction, square crop, 768px metadata-free JPEG, atomic replacement and local-only removal.
- No clinical classifications/bands or disease/threshold prompts in user-facing presentation; full general-wellness disclaimer.
- Spring state-change motion; immediate final states for reduced motion; one-shot supplied Lotties, with recovery geometry driven by runtime score.

## Review focus

- Corrupt, rotated, mirrored, and very large photos must not destroy the previous saved photo or leak an original URI/EXIF.
- Empty/partial history must yield neutral absence and honest sample counts.
- 200% text, narrow phones, tablet and rotation must retain readable controls and labels.
- Reduced motion changed while visible must snap to final state, without replay on ordinary recomposition.
- Legacy hidden screens and exports must not expose clinical classification text after the main tabs are updated.

## Tasks

- [x] Preflight all nine files, read full spec, inventory exact screen files and inspect references.
- [x] Baseline: `:app:testDebugUnitTest` succeeds on original tracked sources.
- [x] Tokens first: Theme/Tokens/Typography, 16dp PageGutter; run existing contrast checks.
- [x] Today/navigation/motion: date pill, single greeting headline, runtime verdict with usual comparison, checkable plan/carousel steps, teal completion, supplied Lottie assets, reduced-motion navigation.
- [x] You/photo: `ProfilePhotoStore`, crop sheet, `ProfilePhotoUiState` and VM methods; You header and five groups. Tests cover processing, replacement, removal and picker cancellation.
- [x] Insights/Progress/MetricDetail/Charts: period and category pills, one-signal carousel, labelled history bands/axes/latest point, goal-first progress and forgiving consistency; remove clinical/false-precision presentation.
- [x] Store-readiness preparation: remaining clinical surfaces, disclaimers, configurable policy link, actual SDK/permission checklist and store description. No public policy URL was supplied or invented; submission gates remain open in `docs/V2_STORE_READINESS.md`.
- [x] Integrate and review; run assembleDebug, all debug unit tests, lintDebug, release build/unit checks and emulator checks where feasible. Record failures and any manual accessibility/store gates that remain.
- [x] Deliver file-by-file change report, evidence, open store gates and explicit no-publication/brand-copy statement.

Automated integration evidence: debug and standalone release assembly passed; debug and release unit suites each passed all 734 tests; lintDebug reports 0 errors and 86 warnings. `docs/V2_IMPLEMENTATION_REPORT.md` contains the file inventory and verified evidence. Release emulator evidence is recorded in the report, including photo lifecycle, rotated large image, offline operation, 200% text, narrow/tablet layouts, motion/check state and the final HRV footer recheck. Human accessibility, physical-device/integration privacy acceptance and store gates remain explicitly open.

## Verified checkout inventory

`CheckInScreen.kt` (Today), `InsightsScreen.kt`, `ProgressScreen.kt`, `YouScreen.kt`, `PlanSettingsScreens.kt`, `MetricDetailScreen.kt`, `ui/navigation/SpartanRoot.kt`, `ui/theme/Theme.kt`, `Tokens.kt`, `Typography.kt`, `screens/MainViewModel.kt`. No parallel navigation is planned.

Pre-push validation additionally passed the 95% domain coverage gate (98.95% lines), all seven emulator instrumentation tests and 107 iOS checks. Shared wearable presentation filtering was regression-tested across Insights, detail and Today. Public-safe specification/documentation are included; original private references remain local.

# Spartan Daybreak for Android

Local build review • December 12, 2026 • Baseline `0daeb83` • Android 1.1.0 (2)

This report covers the interface up to December 22, 2026. The [design system](DESIGN_SYSTEM.md)
describes the one that replaced it.

Daybreak keeps the existing four destinations, data model and daily planning rules.
The artwork is original. No personal design references, example health records or
profile photos are included as app resources. Live WHOOP sign-in stays disabled in
release. The personal debug opt-in and its separate acceptance work are unchanged.

## What to try

1. On a clean installation, choose **Explore a sample day** or **Continue without data**.
   To test an import, select unzipped CSV files using **Import my WHOOP export**.
   An update preserves the existing setup. No reset is needed to try the new screens.
2. In Today, open the highlighted row and check that it leaves completion alone.
   Mark an action with the circle, then undo. A completed exercise can open a debrief.
   The date control shows recorded recovery history when available. It does not select
   a historical plan. The current view model supplies actions for today only.
3. Open **Why this plan?**. Compare the explanation with Insights. Expand the readings
   list to inspect actual dates and any gaps. Switch signals and check that the date
   range, units and spoken chart description follow the selection.
4. In Progress, set a goal. Check the first-week plan and the review. A new sleep goal
   may need another recorded night before it can show progress. The weekly means
   use only the dates with readings. Days with an action count once each.
5. In You, change the profile name or private photo. Expand Plan and Display.
   Data opens the existing Connections page with import and disconnect controls.

## Changes by file

| Files | Change |
| --- | --- |
| `app/build.gradle.kts` | Targets API 36. The minimum stays at 26. |
| `ui/theme/Tokens.kt`, `Typography.kt` | Sky colors, landscape sizing, heading scale and tracking. Existing Inter font, light, dark, calm and optional wallpaper schemes remain. |
| `ui/components/DaybreakHero.kt` | Scalable text on solid sky with a separate decorative landscape. |
| `drawable-nodpi/daybreak_dawn.webp`, `daybreak_dusk.webp`, matching `drawable-night-nodpi` variants | Four local illustrations for the morning and evening views. |
| `drawable/ic_launcher_foreground.xml`, `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`, both launcher PNGs in each mdpi through xxxhdpi folder, `values/colors.xml`, `values/styles.xml` | Sunrise and path launcher identity, themed-icon silhouette and splash. The vector replaces the previous nodpi foreground PNG. |
| `ui/navigation/SpartanRoot.kt` | Retains the existing navigation graph. Adds selected-tab pills and shares the document picker between welcome and Connections. |
| `ui/screens/Screens.kt`, `ConnectionsScreen.kt`, `data/local/PreferencesStore.kt`, `ui/screens/MainViewModel.kt` | Welcome choices, shared import feedback, first-launch source decision and profile persistence under the local erasure guard. |
| `ui/screens/CheckInScreen.kt`, `ui/components/LottieMoments.kt` | Verdict and explanation, dated history, live count and one highlighted row. The open and check controls are separate. The empty circle contrasts with the highlighted surface. |
| `ui/screens/InsightsScreen.kt`, `MetricDetailScreen.kt`, `ui/components/Charts.kt` | Chart before explanations, signal browsing, dated readings, calendar-aware plots and missing-day gaps. |
| `ui/screens/ProgressScreen.kt` | Dusk goal hero, recorded counts, day markers, definitions and review. |
| `ui/screens/YouScreen.kt`, `PlanSettingsScreens.kt`, `SampleDataChip.kt` | Grouped settings, photo privacy notice, optional name, height and age in the existing editor, sample provenance. |
| `values/strings.xml`, `strings_redesign_today.xml`, `strings_today.xml`, `daybreak_today.xml`, `daybreak_insights.xml`, `daybreak_profile.xml` | Welcome, action, chart and profile copy, plural forms and accessible labels. |
| `CheckInScreenTest.kt`, `PlanPreferencesTest.kt`, `WellnessPresentationTest.kt` | Entry points, source selection and erasure, optional profile validation and enlarged text. |
| `TodayScreenTest.kt`, `TodayNextStepTest.kt`, `ChartLayoutTest.kt`, `TrendChartTest.kt`, `InsightsScreenTest.kt`, `ProgressScreenTest.kt`, `YouScreenTest.kt` | Action and checkbox behavior, green-score adjustment, large text, chart gaps and disclosure controls, weekly definitions and grouped settings. |
| `README.md`, `docs/TRY_IT_LOCALLY.md`, `ANDROID_PERSONAL_SYNC.md`, `RELEASE_CHECKLIST.md`, `V2_STORE_READINESS.md`, `DAYBREAK_BUILD.md` | Updated local routes, target and acceptance evidence. |

No Airbnb logo, wordmark, font, signature color, photography, screenshots, copy,
ratings or badges were used.

## Local build and evidence

This checkout produced a minified release APK signed with the local debug key for
device testing. The release bundle is unsigned. Both are local build outputs and
can be removed by a clean build. The package is `com.spartan`.

| Local output | Purpose |
| --- | --- |
| `app/build/outputs/daybreak/Spartan-Daybreak-QA.apk` | Installable release variant for local review. APK signature and 16 KB alignment checks passed for this `0daeb83` QA build. |
| `app/build/outputs/daybreak/Spartan-Daybreak-Android.png` | Four release screens captured on the emulator after a synthetic CSV import. |
| `app/build/outputs/daybreak/Spartan-Daybreak-Screens.zip` | First launch, all tabs, import error, missing data, action check, photo, dark tablet, rotation, enlarged text and TalkBack focus captures. |
| `app/build/outputs/bundle/release/app-release.aab` | Unsigned bundle for inspection. |

The QA APK and the emulator's installed base APK had the same SHA-256 digest,
`917ba2a0eecf75ddb717bc031821c7fb641a6d6d164cd0a5100179e4e180cb13`.
A second build after a trailing blank line was removed reproduced the test
results. The unsigned APK hash changed. A file comparison against the tested APK
found only signing entries, R8 mapping IDs and dependent DEX and baseline profile
checksums differed. The executable instructions and resources matched. The QA
download retains the exact signed file exercised on the emulator.

### Release candidate evidence

The QA APK above (`917ba2a0…`) embeds revision `0daeb83`, the baseline in the header. It is the
prior QA build, not a release candidate, and its signing, alignment and update results describe
that build only. A candidate is rebuilt from a clean clone of one code commit with
`scripts/release-evidence/build_candidate.sh` and checked with `inspect_artifacts.py`. The embedded
`version-control-info` records HEAD only, not a clean tree, so only that clean-clone build counts.
[Release evidence](RELEASE_EVIDENCE.md) tracks the candidate's hashes, device results and the open
human and owner checks. Re-verify every signing, alignment, manifest and dependency fact on the
final candidate. Distribution stays on hold for the owner.

### Pixel 10 Pro XL device check

On December 12, 2026 the signed QA build updated the existing installation in place
on Android API 37. The signing certificate matched before installation. Android's
first-install timestamp stayed unchanged and the installed APK matched the QA digest
above. The app launched with target SDK 36. No data reset or permission grant was used.

- All four tabs reported the expected selected state on a round trip from Today.
  Each tab measured 255 × 195 pixels, about 105 × 80dp at 390 dpi.
- Opening **Why this plan?** moved the plan header down. Closing it restored the
  original header position. No plan action was changed.
- The Android Photo Picker opened directly from You. Cancelling returned to You
  with the same photo action available. No gallery item was selected. The app
  returned to Today. No physical-device screenshots or UI dumps were saved.
- The process was alive with no crash or ANR exit recorded after the update.
  Android reported 12 janky frames out of 1,153 during this session. This was a
  short interactive check. Repeatable performance measurements remain separate.

### Automated checks

The final offline build used JDK 17 and the local Android SDK.

```sh
./gradlew --no-daemon --offline :app:assembleDebug :app:assembleDebugAndroidTest \
  :app:testDebugUnitTest :app:lintDebug :app:assembleRelease :app:bundleRelease \
  :app:testReleaseUnitTest :app:lintRelease --rerun-tasks --continue --console=plain
```

| Check | Result |
| --- | --- |
| Debug and release builds | Passed, including test APK and release bundle. |
| Unit and Robolectric tests | 920 passed in each variant across 73 suites. No failures, errors or skipped tests. |
| Android lint | Each variant had 0 errors, 29 warnings and 1 hint. Findings cover Kotlin extensions, plurals, launcher shapes, attribute compatibility, resource qualifiers and state boxing. |
| Offline API 35 emulator, debug instrumentation | 8 of 8 passed on each of three configurations. Standard phone at 1080 × 2400, compact phone at 720 × 1440 with 200% text, and tablet at 1600 × 1200. These are 24 executions of the same eight checks. |

The unit test process printed image decoder “unimplemented” messages. No test
failed. The release emulator displayed the artwork and completed the photo flow.

### Contrast checks

Calculated from the foreground and solid background tokens using relative luminance.
The hero text sits above the illustration. These figures exclude user-selected
wallpaper colors and do not cover every rendered pixel.

| Pair | Contrast ratio |
| --- | --- |
| Light canvas with ink, secondary text and teal | 15.91 to 1, 9.15 to 1 and 7.81 to 1 |
| Main heading on dawn and dusk, standard light | 12.79 to 1 and 12.46 to 1 |
| Main heading on dawn and dusk, standard dark | 10.21 to 1 and 11.06 to 1 |
| Green, Yellow and Red labels on dawn, light | 5.89 to 1, 5.67 to 1 and 5.72 to 1 |
| Green, Yellow and Red labels on dawn, dark | 6.59 to 1, 6.85 to 1 and 4.58 to 1 |

The red label on dark dawn is the closest to the 4.5 to 1 text threshold.
Recheck this pair if the dark sky or label changes.

### Release interaction checks

All captures use synthetic data on an isolated Android 15 emulator. Wi-Fi and
mobile data were off. The emulator reported no active default network.

- **Welcome and Today.** An unrecognized file showed a retry message. A subsequent
  valid export loaded the plan. No data showed “No score for today.” The explanation
  expanded and a check changed the count from 0 of 3 to 1 of 3 with full-strength text.
- **Insights and Progress.** A missing Thursday reading left a gap in the plot.
  The weekly averages showed six days with recovery and seven with strain. The
  trend compares the means of the older and newer halves of the readings. In
  this fixture the latest reading rose even though the weekly trend fell.
- **You.** Picker cancellation left the avatar alone. A rotated 6000 × 4000 JPEG
  (EXIF orientation 6) appeared upright in the crop and profile. Replacement and
  removal worked. Initials returned and hashes of both gallery originals were
  unchanged. The picker required no storage permission.
- **Display and accessibility.** Reviewed all four tabs at 320dp width and 200%
  text (720 × 1552, 360 dpi), tablet dark mode, rotation with Progress selected
  and disabled animator duration. With TalkBack 15 enabled, keyboard focus
  reached the date, explanation, separate action and checkbox controls, Insights
  selectors, goal setup, photo, profile and Plan controls. Automated checks also
  cover contrast, touch sizing, Lottie parsing and reduced motion. Focus captures
  establish traversal only. Human listening and Scanner checks are still open.
- **Release configuration.** WHOOP and Calendar remain in mock mode, Health Connect
  stays disabled and the release has no WHOOP credentials. No camera, storage,
  media-library, body-sensor or Health Connect permissions appear in the QA APK.
  No live wearable disconnect or per-type health permission test was performed.

## Recommendation

Use this build for private feedback. Keep store submission on hold. The existing
[store checklist](V2_STORE_READINESS.md) tracks the owner and Console decisions.

## Top risks + mitigations

- Check photo replacement and removal with test data on the physical device.
  Review permission denials, spoken feedback, grayscale, reduced motion and
  Accessibility Scanner findings.
- Describe the export workflow and device requirements in the listing. Keep live
  sync out of release claims. Review every SDK, including Play Review, against
  the final Data safety answers.
- Keep the QA key out of submission. Verify the version code, upload signing,
  privacy disclosures and final release artifact together.

## Next 3 actions

1. Collect hands-on feedback on the updated Pixel, especially the plan and chart explanations.
2. Finish physical accessibility and privacy checks. Record acceptance or defects.
3. Configure and test a monitored support contact and public non-geofenced HTML
   privacy policy in the app and Play Console. Complete Health apps, wearable
   disclosure, SDK and Data safety review before preparing a signed store build.

# Spartan Android build review

December 12, 2026 · Local working tree on `phase1-today-goals-lottie` · Android 1.1.0 (2)

**Decision** — Continue private testing with synthetic data or a user-selected export. Keep the personal WHOOP build private and all live defaults disabled. Play submission remains blocked.

## Starting point

The previous Android redesign and private photo picker landed in `c5657dc`. The subsequent design review in `5c58ead` improved Today, Insights and empty states. The most recent checked-out change, `0ff785c`, gave live data precedence over an existing import. This local build completes the surrounding debug-only consent and refresh path and addresses remaining Android usability and reliability issues. It keeps the four destinations, planning rules and local data model. iOS was outside this build.

## What changed for a user

| Area | Behavior to check |
| --- | --- |
| Today | A score carries a zone word and ring. Source, freshness, pending status and the reason for the plan are explicit. Action steps have a page count and controls. Checking an action preserves full-strength text. |
| Insights and Metric Detail | Date and signal filters wrap. The chart shows one signal, its units, date range, personal band and latest value. A spoken summary covers the same data. Missing and future entries do not become personal observations. |
| Progress and Plan Settings | Weekly stats say what was recorded over the last seven days. A sleep or weight goal waits for a new observation before reporting a change. A baseline captured after setup stays anchored. A fractional sleep target is no longer truncated in the progress summary. |
| You and profile photo | The profile actions adapt to available space. Crop sliders have distinct labels and 48dp controls. Photo access uses Android's single-image picker and a private resized copy. |
| Plan consistency | Both workout forms save a pain report and the existing engine's revised plan in one database transaction. A later refresh reconciles an older saved plan even offline. Completed and user-added items survive. The widget refreshes and the app dismisses reminders for workouts set aside. History sheets keep completed and skipped records without replaying training advice. |
| Data and privacy | The default build stays on sample or imported data. Personal sign-in requires a configured debug artifact and consent. Source transitions replace open generated actions. A confirmed local deletion can resume after interruption. The app retains no authority to delete gallery originals or recall shared exports. |
| Reminders | Permission and the user's choices are independent. Saving an edited reminder starts the delay from that edit. Switching off a reminder dismisses its visible notification without disturbing other choices. The morning refresh targets 04:00 local time, with at most one eligible pending retry around 07:00. The summary targets 07:15. Local-time checks protect evening nudges and pre-event breathing reminders. An expired grant retires the stale live summary and can use the current labelled import. Android can delay or skip work. |

The UI uses Spartan's own styling, text, type and imagery. The design uses ordinary selector, card and scrolling patterns. No Airbnb marks, wordmarks, proprietary fonts, accent colors, photos, screenshots, copy, badges or ratings were included. Original reference media stays outside version control.

### Follow-up to the personal sync plan

| Step | Local result | Evidence still needed |
| --- | --- | --- |
| A · Sign-in | You → Connections offers browser consent only on a configured personal debug build. An existing import survives cancellation. | Real provider registration and consent return on the Pixel. |
| B · Source order | Preserved the previous live-first change and checked the labelled CSV fallback. Missing or pending records remain distinct from scores. | Compare the same three local days with the owner’s provider account. |
| C · Before consent | Mocked tests cover missing credentials, invalid grants, consent, token expiry and disconnect. A configured account requires a valid token and consent to read. | Real network and provider-side revocation behavior. |
| D · Morning | A pending eligible refresh gets at most one retry before the digest. On loss of authorization, a still-current import can replace the pending live summary. | Overnight physical-device timing and a real unscored cycle. |
| E · Scopes | The requested set excludes workout access. Local import still supports workout data. | Confirm actual grants in the authorization response. |
| F · Language | Ordinary builds offer import. The signed-out personal build can also offer sign-in. An existing local action is acknowledged after disconnect. | Founder feedback on clarity and timing. |

## Validation

The tested minified APK uses the local Android debug key for installation only. SHA-256 `96e64aa10de18a81cab86802cac2ffbf3b16a22769eee09d6ffcd12da232e28e`. The signed artifact verified with APK Signature Schemes v2 and v3. The minified build was produced in an isolated local Android build directory. Both installed APKs returned the same hash as the signed file. A separate unsigned build in the checkout matched 1,408 of 1,409 entries byte for byte. Only `META-INF/version-control-info.textproto` differed because the isolated build directory had no Git metadata. All 1,409 unsigned entries were preserved in the signed APK.

| Local gate | Result |
| --- | --- |
| Gradle | Debug APK, debug instrumentation APK and minified release APK built offline with JDK 17 and the local Android SDK. |
| JVM | Both the isolated build and the final checkout passed 905 debug and 905 release-variant cases each, covering 73 test classes in each variant. Zero failures, errors or skips. The initial checkout had 747 JVM cases. Counts across variants overlap. |
| Lint | The checkout and the isolated build each had zero errors, 32 warnings and one hint in each variant. The 33 findings comprise 13 Kotlin extension suggestions, seven plural candidates, five launcher-shape findings, three unused attributes, two monochrome icon findings, one obsolete SDK check and one target API finding. |
| Kover | For the time-edit build, domain line coverage 99.32% (2,336 of 2,352), above the 95% gate. Domain branch coverage 91.97%. Overall line coverage 72.67%, branch coverage 61.88%. |
| Permissions | Final APK declares notifications, internet, wake lock, network state, boot completed and an app-scoped signature permission. No camera, media, storage, Health Connect or body-sensor permission. |
| Dependencies | The offline release runtime graph resolved 186 components, including 32 direct entries. The inventory includes transitive dependencies and platform modules. It does not establish transmission behavior. |
| Default configuration | Both variants use mock WHOOP with empty client ID and secret. Neither contains the WHOOP alias. The Calendar callback is disabled. |
| Opt-in configuration | The earlier personal build with synthetic values passed 902 debug tests. Lint returned zero errors, 30 warnings and one hint. Subsequent changes affect local reminder scheduling and test cleanup. Only this debug manifest registered the WHOOP callback. The corresponding release APK before signing had the same SHA-256 with and without the synthetic build inputs. |
| Contrast | On white, ink measures 15.91:1, secondary 9.15:1 and primary 7.81:1. Token tests cover light, dark and calmer palettes, including text on hero surfaces and graphics against their tracks. These token checks cover specified color pairs. A pixel-level review of every state remains open. |

All emulator records are synthetic. These checks used no real provider authorization, cloud deployment or store submission.

### Physical installation

The signed QA APK above was installed as an in-place update on a Pixel 10 Pro XL running Android 17. The signing certificate matched the existing install. Android retained the original installation date, the installed base APK matched the signed SHA-256, and MainActivity launched successfully. No uninstall, app data reset or permission grant was needed. This confirms installation and startup only. Live WHOOP is disabled in this build.

### Device observations

The following observations span the local test sequence. Earlier measurements on targeted builds are identified separately from repeat checks on the signed candidate.

### Notification opt-out

The signed opt-out build, SHA-256 `c1008d6bfabb979b6efd2e7e01cf4fac072680649a71e92d41c4f478d3e811b5`, replaced the previous version on both API 35 emulators without erasing data. The two installed APK hashes matched. All eight instrumentation tests passed again on each of the three screen configurations described below.

The preceding APK delivered an Exercise reminder at 08:00. Disabling it removed the next job but left the current notification visible. Two regression tests cover the fix for individual and plan reminders.

- On the updated build, the test phone had two posted notifications. Turning off Exercise left Health logging visible and its next job in the queue. Turning off Health logging cleared the last notification and its job. The independent morning and evening checks remained scheduled. All three choices were off on restart.
- On the second emulator, an Exercise reminder persisted across an app update and was visible at 08:22:00. Switching it off dismissed the notification, removed the next job and survived a restart.
- At 18:00 with only Exercise enabled, no plan nudge appeared. This is separate from the positive evening check below.

**Editing an existing reminder.** The UI showed a saved Exercise time of 13:26. The notification appeared at 13:25:27 in the signed opt-out build. The Android work queue had retained the original enqueue time when the user edited the delay. The follow-up fix starts the new delay when the edit is saved, replacing only the edited job. The focused test failed on the prior scheduler and passed after the change. The updated debug app passed all eight instrumentation tests on each of the three layouts. On the follow-up builds the edited reminders were first observed at 13:33:00 for a 13:33 selection on debug and at 08:35:00 for 08:35 on the minified release. Switching off Exercise cleared its notification and its next job on both. The saved time and off state survived an in-place upgrade to the signed candidate. These two observations do not guarantee exact delivery. Android can defer work.

### Preceding signed build

The walkthroughs below used a signed build with SHA-256 `677a6e58685a8d713f88570f038511a0106b5e40a3f7d24f2f102346b4d0ef60`. The subsequent reminder changes leave the visual flows and the personal sync path unchanged.

Both API 35 test emulators received the minified APK through an in-place update. The installed package on each matched that earlier signed file. On the disconnected emulator, a saved action remained available after the update. There was no invented score or sample label. On the other emulator, the pending snooze and the independent daily schedules remained in the Android job queue.

The instrumentation APK was run with the default debug build. All eight tests passed on the 411dp phone with animation enabled, the 320 × 568dp phone at 200% text with animations off, and the 800 × 1200dp tablet at 200% with animations off. The suite covers schema migrations, secure token storage, sample onboarding, the verdict, the checkbox target, skip and undo, and chart semantics and filters. These are eight unique tests across three configurations.

One earlier tablet run timed out in `skippingAnActivity_confirmsWithAnUndoableSnackbar` while waiting for Today’s plan after onboarding. The same test passed on five isolated cold starts and six full tablet reruns, including the opt-out and time-edit builds. No timeout or assertion was weakened. The cause is unconfirmed, so the first failure log remains in the evidence.

Android resolved the WHOOP link only on the opt-in debug install with synthetic inputs. The unknown and disabled Calendar hosts resolved to no activity. Reinstalling the signed release on the same emulator removed the WHOOP handler. No real browser authorization occurred.

**Notification to Today.** A workout reminder snoozed for one hour, due around 07:38, was visible at 07:40:04. It showed the saved title and duration. Tapping Done dismissed it, removed its pending work and advanced the visible plan from 0 of 3 to 1 of 3. Restart retained the filled check and the next action. On the same device, undo followed by a new check-off opened the exercise debrief. A synthetic pain report retained the completed session, showed gentle guidance and left the history sheet free of training instructions, video, scheduling and snooze. Today, Insights and Metric Detail agreed after restart.

**Revision before delivery.** A second release test enabled plan reminders while leaving exercise and health logging off. A synthetic import produced a 46-minute plan. Logging a pain report from Weekly plan before 07:15 replaced the queued work and changed Today and the widget immediately. One notification was visible at 07:15:06 local. It identified the import, used the gentle headline and showed three activities totaling 16 minutes. Tapping it opened the same plan and removed the notification. No alarm or worker was forced in either delivery check.

**Photos and reminders.** Cancel kept the current avatar. Save, restart, replacement with an EXIF-rotated image, device rotation and removal were exercised on the signed release. Both synthetic originals had identical checksums before and after. Denying notification permission left all three choices off. Accepting a later request for Exercise enabled that choice alone. Revoking OS permission on a different emulator displayed the denial and kept the user’s saved preference separate. Turning that preference off worked while permission was denied.

### Screen checks

| Screen | Interaction and accessibility observed |
| --- | --- |
| Today | Green score, ring, source and next action on imported data. Missing data has no number. TalkBack exposed the zone and percent. Forward navigation found an unchecked action. A TalkBack double-tap changed the item to checked and completed. |
| Insights | Month and Recovery controls reached at the minimum size in instrumentation. TalkBack reached a single chart summary with the latest value, personal band, range, trend and dates. |
| Metric Detail | Opened from the focused Today card. The chart exposed the number of readings, dates, latest, low, high and usual band. On the 320dp phone the body scrolls separately from the bottom action. |
| Progress | Walked through the goal header, seven-day stats and consistency. A new goal waits for another recorded night. |
| You | The initials, name, avatar actions and plan group were reachable. TalkBack opened Plan settings. |
| Plan settings | Small portrait and landscape bodies scroll independently of Save and Cancel. At 200% the last choices could be reached. TalkBack moved through the time choices and usual sleep window. |
| Crop | Zoom and both pan controls measured 126px at 420dpi. TalkBack swipes changed zoom from 0% to 15% of the slider range, horizontal position from 50% to 60% and vertical from 50% to 55%. A double-tap on Save applied the change. |

The signed release was checked with synthetic data on a 411dp phone at normal text size and on 320 × 568dp and 800 × 1200dp displays at 200% text with animations disabled. Partial controls at a scroll boundary were checked again after scrolling the content area. The tablet uses the existing navigation rail. These checks sampled views and accessibility focus. They do not certify every possible state.

A local bounds audit covered 777 observations across 110 synthetic screen captures. Repeated controls and scroll positions are counted separately. Of these, 719 exposed at least 48dp in both dimensions. The remaining 58 were partial controls at viewport edges, including 25 detected at scroll container bounds and 33 reviewed against the screen boundaries. A subsequent scroll exposed the full controls, including the smallest time choices, wake time action, exercise choices and last plan exclusions. There were no confirmed undersized fully visible targets in this sample. It does not replace Accessibility Scanner.

**Motion.** Six screen recordings paired normal and zero system animation scales on the signed release. A sample ring resolved to the current 42% score. An imported day showed the 82% score. A hydration check, undo and second check left the count at 1 of 3. Insights transitioned between signals. Sampled frames showed intermediate ring fill, chart line progression and check scaling with motion on. There was no corresponding visible sweep in the off recordings. The JVM suite separately tests Lottie parsing, one-shot state and reduced-motion completion. The recordings do not establish performance on a physical phone.

### Earlier targeted checks

- The pre-fix build showed a strength session in Today and the widget after a pain report, even following a refresh and restart. An in-place upgrade retired the stale action in the widget before the app opened. Today kept the wearable score and presented gentle guidance. Reopening the completed strength session previously showed its training video and scheduling buttons. The updated sheet showed completed history and undo. Undo set the session aside, and skipping it kept the training prompts hidden. Removing the import and restarting retained the local guidance in Today and the widget.
- A sleep goal initially showed progress on day one from two different history windows. After the fix, advancing the device date alone left it waiting. Adding a newer recorded night unlocked the comparison. A regression verifies that a fractional target does not become a smaller integer.
- A late 04:00 job in the baseline moved the next job roughly 24 hours from execution. On the revised worker, a forced standby condition held the 04:00 job through 04:02. After releasing standby and opening the app, the next job targeted 04:00 the following day. These are observed schedules. Android controls actual execution.
- Android delivered the opt-in sample summary at 07:20 for a 07:15 target. Its sample label was visible and tapping opened Today. The imported summary on the next test first appeared at 07:26:36 local for a 07:15 target. It showed the import label and the saved plan’s three actions and 46 minutes. Tapping opened the matching day and dismissed it. The evening nudge appeared around 18:00 and its next check targeted the next local 18:00. With permission denied, settings reported denial and left reminder choices off.
- The private picker flow covered cancellation, replacement, removal, a 7,200 × 4,800 image, EXIF orientation 6, crop adjustments, rotation, 200% text, restart and fallback to initials. Gallery checksums stayed unchanged. The debug copy was 768 × 768 with no original EXIF. The local release crop controls measured 126 pixels at 420 dpi, or 48dp.
- A canceled deletion retained the profile. A confirmed deletion interrupted by force-stop resumed to empty onboarding. No prior work was scheduled after restarting, and no old avatar or imported plan returned. These UI checks do not establish forensic erasure.
- An opt-in debug build using fake values exposed sign-in, including with a CSV present. Browser cancellation, rotation and restart retained local state. A signed-out upgrade dropped sample actions. Upgrading to release retained the import and disabled the callback. No real authorization code was exchanged.
- TalkBack directional navigation was exercised on Today, Insights, Progress, You, Plan Settings, Metric Detail and crop. Observed focus included the recovery summary, chart dates and readings, the action completion state and named sliders. Large-text and rotation checks included compact and tablet layouts. Lottie parsing, final frames with motion off and checkbox states have automated coverage.

### Reproduce the local build

Set `JAVA_HOME` to JDK 17 and `ANDROID_HOME` to the installed Android SDK. The offline invocation requires a populated dependency cache.

```bash
./gradlew --offline --no-daemon --max-workers=2 \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug \
  :app:testReleaseUnitTest :app:assembleRelease :app:lintRelease \
  :app:koverXmlReport :app:koverVerifyDomain :app:koverXmlReportDomain --continue
```

Use a disposable emulator for instrumentation because tests can reset app state. Run `./gradlew --offline --no-daemon :app:connectedDebugAndroidTest` with only the intended test emulator connected. Use [the local tour](TRY_IT_LOCALLY.md) for manual review.

## Limits and release gates

- Human listening with TalkBack, Accessibility Scanner and a physical-device photo and notification pass remain open. Focus traces record navigation and exposed semantics. They cannot establish spoken clarity or every accessibility outcome.
- Live authorization, actual provider grants, revocation, refresh-token rotation, real response formats, account disconnection and an overnight run require owner-controlled testing. Verify three local dates against WHOOP. The personal debug APK contains an extractable secret. Never distribute it. See [personal setup and checks](ANDROID_PERSONAL_SYNC.md).
- Sample mode, local CSV, mocked provider failures and synthetic partial grants are separate tests. Health Connect is off and the default build requests no per-type health permissions. No Health Connect denial test was possible on that configuration.
- Existing stored baselines without provenance remain unchanged. Compare a migrated goal with its history before relying on it. A new goal uses personal entries. Device standby and time changes can delay an update. The next periodic run is scheduled back toward local wall time after execution.
- The full wellness disclaimer is in the app and [store copy draft](PLAY_STORE_LISTING.md). The [submission checklist](V2_STORE_READINESS.md) still requires an owner-approved support identity, public non-geofenced HTTPS privacy policy in HTML linked in the app and Console, Health apps declaration, Data safety answers covering the actual SDKs, wearable disclosure and final permission and artifact review. Recheck the target SDK before submission. No store or policy approval is implied.

## Next three checks

1. On the installed Pixel build, check Today, a photo replacement, the new goal state, large text, TalkBack speech, Scanner and denied notifications.
2. Separately test the owner-only debug build against real provider data, including offline fallback, an unscored morning, disconnect and token expiry.
3. Close the disclosure and identity gaps, then repeat release verification on the exact candidate before any distribution decision.

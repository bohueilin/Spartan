# Spartan v2 device acceptance follow-up

2026-10-26. Local QA release `1.1.0` (version code 2), APK SHA-256 `c74f9df79308a76f181e4a57b1800a4176ad808eb7d91564ac070afd2a58747b`. This follow-up extends [V2_IMPLEMENTATION_REPORT.md](V2_IMPLEMENTATION_REPORT.md); it does not imply Play approval or complete human accessibility acceptance.

The owner-requested in-place Pixel installation also succeeded; see [V2_PIXEL_TEST_BUILD.md](V2_PIXEL_TEST_BUILD.md) for device/build evidence and the feedback checklist.

## Additional emulator checks completed

Device: `emulator-5554`, Android API 35. Only synthetic app records were changed. No physical-device commands were used for this acceptance pass. Airplane mode remained on; no real provider connection or third-party share occurred.

| Check | Result and local evidence |
| --- | --- |
| Notification permission denied | Enabled the Exercise reminder, received Android's Spartan notification prompt, and selected **Don't allow**. The app remained usable and displayed **Notifications are currently denied in system settings.** The test reminder was turned off afterward. Screenshots: `acceptance-notification-prompt.png`, `acceptance-notification-denied-result.png`. Scheduled delivery/reboot timing was not evaluated. |
| Export disclosure and cancel | Privacy displayed a sample-data export preview, the number of additional lines, and a notice that sharing may send health data to the chosen app. **Share local export** opened Android's chooser with `spartan-export.txt`. Canceled without selecting a destination or sending anything. Screenshot: `acceptance-export-chooser.png`. |
| Delete confirmation/cancel | **Delete local data** presented the irreversible-action confirmation and explicitly distinguished gallery originals, shared exports and provider records. Cancel returned to the populated preview. Screenshot: `acceptance-delete-confirm.png`. |
| Confirmed local deletion | Confirmed deletion of the emulator's synthetic Tester records. The app returned to onboarding with a blank name field. A new synthetic Acceptance profile then showed no wearable readings or scheduled actions. Both gallery photo fixtures remained present. Screenshot: `acceptance-deleted-local-data.png`. This is UI-level deletion evidence; no forensic-storage erasure claim is made. |
| Missing-data state | After the test erase, Today displayed **Plan pending**, **No WHOOP data yet**, and no sleep measurement; Insights displayed **No readings for this selection yet**; Progress omitted missing health averages and displayed **Starting this week**. No absent reading appeared as numeric zero. Screenshots: `acceptance-talkback-today.png`, `acceptance-empty-insights.png`, `acceptance-empty-progress.png`. |
| TalkBack service/focus smoke | TalkBack 15 bound with touch exploration and spoken-feedback capability. Visible accessibility focus was observed on onboarding, Today date selector and Progress heading while navigating the app. Scripted next/previous attempts did not establish reliable full traversal or spoken-output acceptance. No claim that all screens pass human TalkBack review is made. Screenshots: `acceptance-talkback-tab.png`, `acceptance-talkback-forward.png`, `acceptance-talkback-hardware-forward.png`. |
| Grayscale screenshot inspection | The coordinating agent inspected a luminance-only contact sheet of the existing Today, Insights, Progress and You QA screenshots. Zone words, percentages/ring shape, chart labels and controls retain meaning without color. Artifact: `grayscale-acceptance-contact-sheet.png`. This is screenshot-level inspection, not an OS-rendered grayscale capture. |

All referenced screenshots are in the ignored local directory `app/build/outputs/v2-verification/`.

## Accessibility Scanner blocker

The emulator does not have Accessibility Scanner. Its `com.android.vending` package is the system **LicenseChecker 1.8** at `/product/app/LicenseChecker`, exposing a licensing service and no Play Store activity. Both a launcher-resolution query and opening the official Scanner `market://details?id=com.google.android.apps.accessibility.auditor` destination reported no matching activity. Therefore official Play installation cannot run on this emulator. No third-party APK source was used.

## Remaining acceptance

- Human TalkBack forward/back traversal and spoken feedback on each main screen, Plan Settings, Metric Detail and photo crop; verify checkbox announcement and chart summary once each. Service/focus smoke and semantic unit tests support this check but do not replace it.
- Run the official Accessibility Scanner on a Play-enabled test device and triage its findings.
- Physical-device Photo Picker cancel/crop/replace/remove and OEM/large-photo behavior. Emulator and photo-processing tests already cover the documented cases.
- Reminder delivery/reboot timing if reminders are part of the acceptance scope. Permission denial behavior passed.
- Import consent and real export-file consumer inspection can be reviewed with the owner's chosen local fixture/destination. No external sharing was performed during this pass.

Live WHOOP/Calendar and Health Connect per-data permission flows are **not applicable to this configured import/sample candidate**: live integration flags and Health Connect are off, and no health/storage permissions are declared. Enabling those features later requires a new consent, permission-denial and disconnect/reconnect acceptance matrix.

## Restored environment

TalkBack was disabled after the smoke check and its temporary notification grant revoked. Emulator settings remain font scale 1.0, animator scale 0, automatic rotation enabled, user rotation 0, accessibility services null, and airplane mode 1. Display dimensions/density were not changed in this pass. The emulator app is left in the explicitly tested empty-data state under a synthetic Acceptance profile. The user's Pixel and its data were not involved in this pass.

# Spartan v2 Pixel feedback build

Installed locally on a Pixel test device running Android 17 / API 37 on 2026-10-26. Personal device identifiers and exact installation history are omitted from this public report.

- Package: `com.spartan`, version `1.1.0`, version code `2`.
- Artifact: `app/build/outputs/v2-verification/spartan-v2-local-release.apk`.
- SHA-256: `c74f9df79308a76f181e4a57b1800a4176ad808eb7d91564ac070afd2a58747b`.
- Minified release variant, signed with the existing local debug key for device testing. Not a production-signed store artifact.
- `adb install -r --no-incremental` succeeded. No uninstall, app-data clearing, permission change or device-setting change was performed on the Pixel.
- Package metadata confirmed an in-place update with the original first-install record preserved. The package is no longer debuggable, as expected for the release variant.
- MainActivity launched and remained the resumed activity. A later process/exit-history check showed the same running process and no new crash/ANR entry after the expected package-update exit.
- The same default mock/import integration configuration is retained. Existing local data is retained by the in-place package update; no storage migration was introduced by this redesign.

The later pre-push wearable-history validation fix is newer than this installed APK. It was rebuilt/tested on the emulator; the Pixel was left undisturbed for owner feedback. See the implementation report for the newer validated artifact.

## Feedback pass

1. **Today and charts:** check the recovery value/zone against your imported data, check and undo one action, switch Insights filters, open a metric and inspect its usual band/date/unit labels. Confirm Progress describes the actual goal/week.
2. **Photo:** in You, add a photo, cancel once, save a crop, replace it and remove it. The avatar should fall back to initials; the gallery original should remain. No photo/storage permission should be requested.
3. **Accessibility and feel:** try Android 200% text and Remove animations, then TalkBack if used. Report the screen, action, expected behavior and actual result. Screenshots may contain private health data; share only what you want reviewed.

Detailed implementation evidence: [V2_IMPLEMENTATION_REPORT.md](V2_IMPLEMENTATION_REPORT.md). Additional emulator acceptance: [V2_DEVICE_ACCEPTANCE.md](V2_DEVICE_ACCEPTANCE.md).

Store publication remains a separate decision. The installation pass performed only the requested local device update. It performed no remote deployment, publication, Console submission or paid API call.

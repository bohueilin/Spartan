# Try Spartan locally

Test Spartan on your Mac without credentials or a network connection. The default Android
build offers a sample day, an on-device WHOOP file import and a way to start without data.

## Android vs iOS — what you can test today

| | Android (repo root) | iOS (`ios/`) |
| --- | --- | --- |
| Full app UI | ✅ Emulator or device (Paths A–C below) | Needs one Xcode pass (see the iOS section) |
| Shared coaching core (rules, safety, CSV parser, video library, CoachingGym) | ✅ `./gradlew :app:testDebugUnitTest` — the full suite | ✅ `swift run SpartanChecks` — the full suite, no Xcode needed |
| Real WHOOP data via CSV import | ✅ In-app (Connections screen) | Domain layer ported; UI wiring lands with the Xcode pass |
| Follow-along training videos | ✅ Activity cards and optional video guides in Metric Detail | Library ported (9 verified videos); UI wiring pending |

See the [Android build report](ANDROID_BUILD_REPORT.md#validation) for Android test results.

The two platforms share one coaching spec: the same rules, thresholds, safety engine, CSV
parsing, video catalog, and the same CoachingGym reward bar (see `docs/COACH_GYM.md`). If a
behavior differs between platforms, that's a bug — the dual test suites exist to catch it.

## What you'll see

Spartan is an independent general-wellness planner for people using WHOOP exports.
Choose **Explore a sample day** to walk through the app. The sample label stays on
screens with example readings. Add optional details later in **You → Edit profile**.

| Screen | Where | Check |
| --- | --- | --- |
| Daily plan | Today | Recovery word, number, ring and source, plan reason, activities, snooze, undo and debrief |
| Trends | Insights | Today, Week and Month filters, one signal with its own history, chart summary and Metric Detail |
| Goal | Progress | Goal, last seven days with sample counts, weekly review and consistency |
| Profile | You | Photo or initials, personal goal and grouped settings |
| Preferences | You → Plan → Plan settings | Time available, sleep window and activities to avoid |
| Sources | You → Data | Consent, CSV import, status, disconnect and the optional debug-only personal sign-in |
| Local data | You → Privacy | Export preview, Android share chooser, cancel and erase |
| Widget | Android home screen → Widgets → Spartan | Today’s next activity and the source of a current verdict |
| Notifications | You → Plan → Reminders | Plan summaries, exercise and logging are separate choices. Android controls delivery. |

### Use a WHOOP export without credentials

Unzip your export on a device you trust. Use **Import my WHOOP export** on first launch
or **You → Data → Import WHOOP export** later. In either case,
select the relevant CSV files in the Android document picker. Use a synthetic export on a shared emulator.
Check the accepted day count and date range. A pending cycle should stay pending.
Once the provider scores it, import the updated data to see the completed verdict.

Removing an import stops using its raw cycles and workouts. Recorded history stays local.
Use **You → Privacy → Delete local data** to erase that history. After deletion the next
profile starts empty. The app requires an explicit choice to use sample data again.

For local setup and acceptance of optional automatic sync, see [Personal WHOOP sync](ANDROID_PERSONAL_SYNC.md).

## Path A (recommended): Android Studio

The easiest way to get an emulator. Android Studio bundles its own JDK, so you don't need the
Homebrew JDK on this path.

1. **Install Android Studio** — download the Mac (Apple silicon) build from
   <https://developer.android.com/studio> and drag it into Applications.
2. **First-run setup wizard** — pick "Standard". Studio will either detect the existing SDK at
   `~/android-sdk` or install its own copy under `~/Library/Android/sdk`; both work. Let it finish
   downloading components.
3. **Open the project** — *File → Open…* → select the repo root
   (not `app/`). Wait for the Gradle sync to finish (first sync downloads
   dependencies; a few minutes is normal).
   - If Studio uses its own SDK at a different path, it will offer to update `local.properties`
     — accept.
4. **Create an emulator** — *Tools → Device Manager → Add a new device (+)* → pick a **Pixel 7**
   (any Pixel is fine) → choose a system image, **API 34 or 35, arm64** → Finish.
5. **Run** — select the device in the toolbar and press **Run ▶**.
6. **First launch** — Choose **Explore a sample day**. Open the highlighted activity
   to see its steps. Tap the separate circle to complete it. The counter and weekly
   summary should update. On Android 13 and later, enabling reminders requests permission.

## Path B: pure command line (no Android Studio)

Set `ANDROID_HOME` to your installed Android SDK. If your local `local.properties` defines
`sdk.dir`, it should point to that same directory. The example uses the Android Studio default on macOS.

1. **Environment** (put in `~/.zshrc` if you like):

   ```bash
   export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
   export ANDROID_HOME="$HOME/Library/Android/sdk"
   export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
   ```

2. **Get `sdkmanager`** (one-time) — download "Command line tools only" from
   <https://developer.android.com/studio#command-line-tools-only>, then:

   ```bash
   mkdir -p "$ANDROID_HOME/cmdline-tools"
   unzip ~/Downloads/commandlinetools-mac-*_latest.zip -d "$ANDROID_HOME/cmdline-tools"
   mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
   ```

3. **Install the emulator and an arm64 system image** (Apple silicon — do not pick x86_64):

   ```bash
   sdkmanager "platform-tools" "platforms;android-36" "emulator" "system-images;android-35;google_apis;arm64-v8a"
   sdkmanager --licenses   # review and accept the SDK licenses when prompted
   ```

4. **Create and boot a virtual device:**

   ```bash
   avdmanager create avd -n spartan -k "system-images;android-35;google_apis;arm64-v8a" -d pixel_7
   emulator -avd spartan &
   adb wait-for-device
   ```

5. **Build and install** (from the repo root; run Gradle tasks serially — this Hilt/KSP project
   can race when parallelized):

   ```bash
   ./gradlew --no-daemon :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

6. **Launch** — tap the Spartan icon, or jump straight to the check-in via the deep link:

   ```bash
   adb shell am start -a android.intent.action.VIEW -d "spartan://today" com.spartan
   ```

   `spartan://connections` deep-links to the Connections screen the same way.

## Path C: physical Android device

1. On the phone: *Settings → About phone → tap "Build number" 7 times* to enable Developer
   options, then *Settings → System → Developer options → USB debugging → on*.
2. Plug in via USB, accept the "Allow USB debugging?" prompt on the phone, and confirm the device
   shows as `device` (not `unauthorized`):

   ```bash
   adb devices
   ```

3. Build and install exactly as in Path B step 5.
4. On Android 13 and later, enable a reminder to request notification permission.
   Denial keeps notifications off. Opt-in plan reminders target 07:15 and 18:00 local time.
   WorkManager can run late. Test the widget and scheduled delivery on physical hardware.

## iOS: test the shared core now, the app with Xcode

The entire coaching domain is a Swift package at `ios/SpartanKit` — same rules, same copy, same
CSV parser, same video catalog, same CoachingGym as Android. It verifies on any Mac with just
Command Line Tools (**no Xcode required**):

```bash
cd ios/SpartanKit
swift build
swift run SpartanChecks   # expect "ALL CHECKS PASSED"
```

`SpartanChecks` covers the coaching engine + 756-plan eval sweep, the safety engine, the WHOOP
CSV parser/merger (`csv.*` checks), the video library (`video.*`), and the CoachingGym reward
bar (`gym.*`). With full Xcode installed, `swift test` runs the identical suite via XCTest.

To run the actual iOS app (SwiftUI shell in `ios/SpartanApp`), you need one Xcode pass:

```bash
brew install xcodegen
cd ios/SpartanApp && xcodegen generate   # then open in Xcode → run on a simulator
```

The shell is source-complete but compile-unverified without Xcode — details and the App Store
checklist live in `ios/README.md` and `ios/docs/IOS_RELEASE_CHECKLIST.md`. The CSV-import file
picker and video buttons are Android-only UI today; their shared logic is already in SpartanKit,
so the iOS wiring is thin SwiftUI work during that pass.

## Coaching quality bar (both platforms)

Beyond unit tests, the **CoachingGym** grades every generated plan on readiness alignment,
hard-gated safety, and coaching quality across ~790 gold scenarios, and fails the build if the
engine drops below its reward floor (see `docs/COACH_GYM.md`):

```bash
# Android
./gradlew :app:testDebugUnitTest --tests "com.spartan.domain.CoachingGymTest"
# iOS (included in SpartanChecks as the gym.* checks)
cd ios/SpartanKit && swift run SpartanChecks
```

## Inspecting and tweaking the UI

- **Screens** live in `app/src/main/java/com/spartan/ui/screens/` — `CheckInScreen.kt` (hero),
  `InsightsScreen.kt`, `ProgressScreen.kt`, `YouScreen.kt`, `PlanSettingsScreens.kt`,
  `MetricDetailScreen.kt`, `ConnectionsScreen.kt` and `Screens.kt`.
  Navigation lives in `ui/navigation/SpartanRoot.kt` and the
  home-screen widget in `ui/widget/NextActivityWidget.kt`.
- **Design tokens** (colors, readiness bands, spacing) are in `ui/theme/Tokens.kt` and
  `ui/theme/Theme.kt` — edit here for app-wide visual changes.
- **Compose previews** (Android Studio only): open a screen file and use the Split/Design pane.
  `ui/screens/FontScalePreviews.kt` renders the check-in at **1.0×, 1.5×, and 2.0× font scale** —
  the fastest way to check large-text behavior without a device.
- **Dark/light**: the app follows the system theme — flip it in the emulator via
  *Settings → Display → Dark theme*.
- **Font scale on device**: *Settings → Display → Display size and text* — drag Font size up and
  watch the layouts reflow.
- **TalkBack**: *Settings → Accessibility → TalkBack* — the ring, cards, and menus all carry
  content descriptions (see `docs/ACCESSIBILITY.md`).
- **Diagnostics screen**: in debug builds only, *You → Diagnostics* shows the operational
  log (scheduling decisions, worker runs) — useful for understanding why a reminder fired.

## Quick verification checklist

- [ ] Onboarding shows the general-wellness disclaimer. Confirm the source label matches the displayed data.
- [ ] On a completed day, Today and Metric Detail agree on the latest reading. A missing night stays unscored.
- [ ] Check an action, open a training debrief, undo a skip and verify a snooze time.
- [ ] Compare a chart’s dates, unit and usual band with the TalkBack description.
- [ ] Test the filters on a compact phone at 200% font scale. Turn off animations and confirm final states appear immediately.
- [ ] Confirm Progress shows the selected goal and explains which days count toward each average.
- [ ] Cancel, save, replace and remove a photo. Check that the gallery originals remain.
- [ ] Decline notifications and verify the planner still works. Separately opt in and check that a plan notification opens Today.
- [ ] Cancel sharing in Privacy. Only test confirmed deletion with disposable data.

## Troubleshooting

- **Gradle fails with a JDK/toolchain error** — `JAVA_HOME` isn't set in that shell. Re-export it
  (Path B step 1) and retry. `java -version` should report 17.
- **"SDK location not found"** — Check `ANDROID_HOME` and any `sdk.dir` value in the ignored
  `local.properties` file. Both should refer to the SDK directory on this computer.
- **Emulator won't start / crawls on Apple silicon** — you installed an `x86_64` image. Delete the
  AVD and recreate it with the `arm64-v8a` image from Path B step 3.
- **First build is slow** — Gradle downloads the whole dependency tree once (several minutes).
  Later builds are incremental. Keep `--no-daemon` and run tasks one at a time.
- **Want a clean slate** — On a disposable test profile, use You → Privacy → *Delete local data*.
  Keep existing installations with personal data intact. If an update reports a signing mismatch,
  stop and check the signing key before continuing.

<div align="center">

<img src="docs/assets/spartan-github.png" alt="Spartan — your daily readiness, decided" width="100%" />

# SPARTAN

**Your daily readiness, decided.**

*An independent, founder-led general-wellness planner that turns exported wearable data
and a personal goal into practical daily actions.*

`Android · Kotlin/Compose` &nbsp;·&nbsp; `iOS · Swift/SwiftUI` &nbsp;·&nbsp; `Local-first` &nbsp;·&nbsp; `No Spartan account · No ads · No analytics SDK`

</div>

---

## Vision

**Increase human longevity by providing personalized habit building and an engaging community.**
Spartan's bet: longevity is won through small daily habits your own physiology chooses for you —
and kept through people doing it together. The full coach architecture (goals, stress patterns,
age/sex-aware education, community roadmap) lives in [docs/COACH_DESIGN.md](docs/COACH_DESIGN.md).

## The problem

Wearables are excellent at measuring and terrible at deciding. They hand you a recovery score at
6 a.m. and leave the hard part — *so what should I actually do today?* — to you. Most people
either ignore the data or over-train against it.

Spartan combines the readings you choose to import with your goal and the time you
have available. Each action explains what to do, how long it takes and why it’s on
your plan. Complete it, move it or skip it. The default calendar is a simulation.

## What the Android app does

The app looks like the day it plans. On first launch, import a WHOOP export, explore a
labeled sample day or continue without data. Set a goal from Progress. Name, height and
age are optional under **You → Edit**.

| Destination | What to expect |
| --- | --- |
| Today | This morning’s recovery as a sun over your own usual range, one reason with “Why?”, the steps in the order of the day with the next one raised, and tonight’s bedtime |
| Insights | Every reading against your own usual, in words and in one picture. Open one for its week or month |
| Progress | What you did in the last seven days, one goal, a weekly review and the weekly plan |
| You | Plan settings, reminders, WHOOP data, privacy, display and an optional private photo |

## Privacy

Records live in local Android storage. The default configuration uses sample data
or user-selected exports. Spartan has no cloud backend or analytics SDK.
Sharing an export, opening a video or submitting Play feedback involves another app
or service. Release builds keep provider integrations off. A debug build can opt in
with local configuration, and a live connection still needs consent.

Removing an import deletes its raw records and turns sample data off; saved readings
stay until a new import replaces them or you delete local data.
**You → Privacy → Delete my data** removes
local records, the private photo, stored tokens and scheduled work. Provider data,
gallery originals and copies already shared remain outside Spartan’s control.
See the [privacy policy draft](docs/PRIVACY_POLICY.md) and [store readiness checklist](docs/V2_STORE_READINESS.md).

## Validation

| Surface | Status |
|---|---|
| Android app (Kotlin · Compose · Hilt · Room) | The unit tests, lint and builds below cover the current interface. The [Daybreak build report](docs/DAYBREAK_BUILD.md) and the [Android build report](docs/ANDROID_BUILD_REPORT.md) record earlier builds. |
| iOS core (`ios/SpartanKit`) | Run `swift run SpartanChecks` from `ios/SpartanKit` for separate iOS evidence. Android presentation and integration changes do not establish iOS parity. |
| Coaching quality | Scenario tests exercise plan invariants and edge cases. Check each platform’s results separately. |
| Domain metrics & rewards | A **[CoachingGym](docs/COACH_GYM.md)** grades every plan on readiness alignment, hard-gated safety, and coaching quality (0.35/0.25/0.40 weighted reward) across 600+ scripted scenarios. It is scenario-driven invariant/regression testing of safety and consistency, not evidence of health outcomes — and the eval/RL seam any future AI recommendation source is measured against |
| CI | GitHub Actions: unit tests with a Kover coverage gate, lint, debug/release assembly, emulator instrumentation job, iOS `SpartanChecks` job — zero secrets needed |

Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease`,
`./gradlew :app:connectedDebugAndroidTest` (only with a disposable emulator as the sole attached device: it runs on
every attached device, resets the app and removes it), and
`cd ios/SpartanKit && swift run SpartanChecks`.

The iOS SwiftUI shell is source-complete and awaits its first Xcode build
([ios/README.md](ios/README.md)).

## Try it

```bash
git clone https://github.com/bohueilin/Spartan.git
# open in Android Studio → Run ▶  (sample data, no credentials needed)
```

Full walkthrough — emulator or device, CLI or Studio, plus a tour of what to inspect:
**[docs/TRY_IT_LOCALLY.md](docs/TRY_IT_LOCALLY.md)**

## Documentation

| | |
|---|---|
| Product & design | [PRD](docs/Spartan_PRD.md) · [Architecture](docs/Spartan_Architecture.md) · [Decisions](docs/Spartan_Decisions.md) · [UX roadmap prompts](docs/UX_ROADMAP_PROMPTS.md) |
| Launch | [Launch readiness](docs/LAUNCH_READINESS.md) · [Play checklist](docs/RELEASE_CHECKLIST.md) · [App Store checklist](ios/docs/IOS_RELEASE_CHECKLIST.md) · [Store listing](docs/PLAY_STORE_LISTING.md) |
| Quality & trust | [Compliance pack (PII/PHI · HIPAA · GDPR)](docs/COMPLIANCE.md) · [Accessibility](docs/ACCESSIBILITY.md) · [Cert-pinning runbook](docs/CERT_PINNING_RUNBOOK.md) · [Enhancement backlog (with statuses)](docs/Spartan_Enhancements.md) · [ADA runway](docs/APPLE_DESIGN_AWARD_RUNWAY.md) |

## Status

Android 1.1.0 is a local test build. Play submission remains blocked.
After first launch, use **You → WHOOP data → Import a newer export** to update your readings.
[Personal WHOOP sign-in](docs/ANDROID_PERSONAL_SYNC.md) requires a separately configured debug build.
WHOOP automatic sync is disabled in release. The iOS shell has a separate validation path.

> Spartan is a general-wellness planner. It is not a medical device and does not diagnose,
> treat, cure, or prevent any medical condition. Consult a healthcare professional for
> medical advice, diagnosis, or treatment.

## Brand & marketing

- [Visual & Video Guide](docs/VISUAL_AND_VIDEO_GUIDE.md) — palette, screenshot shot list,
  app-preview storyboard, AI video-generation prompts, and the ffmpeg pipeline.
- [Landing page](docs/brand/landing.html) — self-contained; its colors and type predate the
  December redesign, so it does not match the app yet.

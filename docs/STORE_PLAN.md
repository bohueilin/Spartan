# Plan to reach both stores

Started December 28, 2026 on branch `android-day-redesign`, from commit `f5f7d6d`. The owner's goal: Spartan available
on Google Play and the App Store. This page is the working plan. The formal gates stay in
[RELEASE_EVIDENCE.md](RELEASE_EVIDENCE.md), [V2_STORE_READINESS.md](V2_STORE_READINESS.md) and the
[iOS checklist](../ios/docs/IOS_RELEASE_CHECKLIST.md).

## Where each app stands at the start

| | Android | iOS |
|---|---|---|
| Features | Complete for a first release | One check-in screen, settings, connections and file import |
| Design | The approved redesign, on every tab | The earlier design |
| Proof | 1,263 tests in each build type; run on emulators and one phone | Shared logic tested; the app has never been compiled for iOS |
| Ready to submit | **No.** Owner steps and a final candidate are open | **No.** Needs the port, Xcode and an Apple account |

## After the first night (December 28)

| | Android | iOS |
|---|---|---|
| Design | The approved redesign, reviewed again on small, large-text and tablet screens | The same design on Today, Insights, Progress and You |
| Proof | 1,282 tests in each build type; the scenarios below on emulators | 187 checks on a Mac; 1,500 made-up cases give the same plan, answer and words as Android |
| Ready to submit | **No.** The owner's steps and the final candidate are open | **No.** Never compiled for iOS or run on an iPhone |

What changed for the person using it:

- On a day without a score, Today asks "How do you feel today?" and plans from the answer: worn out, a bit tired or
  good. It never shows a number for it and never plans a hard session. A score, a pain report or an unusual reading
  comes first.
- Export now carries that answer. The page is white, the tab names share one size, and "No reading" replaces "pending".

## Android

| Step | What | Done when |
|---|---|---|
| A1 | Run the store acceptance scenarios on the redesign and fix what they find | Every scenario passes, or its screens have been reviewed |
| A2 | Look at every secondary screen as a new user would and fix what is unclear | No screen breaks the design rules |
| A3 | A first week that makes sense with little history | Each tab is useful on days 1, 3 and 7 |
| A4 | Store pictures, icon and feature graphic from the real app with sample data | Seven phone pictures at 1080x1920, a 512 icon and a 1024x500 graphic |
| A5 | A privacy page that is ready to host | Only the owner's name, contact address and web address are missing |
| A6 | A trial candidate through the same build and inspection as the real one | Build and inspection pass |
| A7 | "How do you feel today?" for days without a score | Done: tested on both platforms and on an emulator |

Status: A1 to A7 are done, except that the pictures of the screen-reader and grayscale runs still need a person's eyes.
The store files are in `docs/assets/store/`. The trial candidate was built from uncommitted work, so it proves the
process. The real one must be built from the commit the owner chooses.

## iOS

| Step | What | Done when |
|---|---|---|
| I1 | Bring the shared logic level with Android | The same inputs give the same plan, answer and words |
| I2 | Move the screens into a package that also compiles on a Mac without Xcode | It compiles here, and each screen can be rendered as a picture |
| I3 | Today, Insights, Progress and You in the approved design | Pictures reviewed in light, dark and large text |
| I4 | First run, file import, reminders, export and delete | Logic tested; every control leads somewhere |
| I5 | First real iOS build | Compiles with Xcode and runs in the Simulator. **Blocked here: this Mac has no Xcode** |
| I6 | App Store pictures, listing and privacy answers | The words match what the app does |

Status: I1 to I4 are done as far as a Mac without Xcode can show. I5 can happen on GitHub without Xcode here: the
`ios-app` job in `.github/workflows/ci.yml` builds the app for the Simulator after the next push. I6 has its words;
the pictures need the Simulator. What iOS leaves out for now is listed at the end of its
[listing](../ios/docs/APP_STORE_LISTING.md).

## After the first release

1. **Readings without a daily export.** WHOOP lets a person export once every 24 hours, by email. Live sign-in, Health
   Connect or Apple Health would end that chore. Each one needs the owner's yes, a new privacy review and new store
   answers.
2. The iOS features left out, starting with the weekly plan and the evening reflection.

## Only the owner can do these

1. Google Play and Apple developer accounts, their fees and agreements.
2. A support address that someone reads, and the developer name for the policy.
3. A public web address for the privacy policy.
4. The Android upload key, and iOS signing.
5. Install Xcode.
6. The version for the store: 1.1.0 (2) was already used by test builds, so 1.1.0 (3) is suggested.
7. Whether to remove the unused `HealthDataSdkService` from the store build. Suggested: yes.
8. The store questionnaires, and the final word to submit.

## Rules for this work

No new permissions, services, analytics, accounts or paid APIs. Nothing is pushed, published or submitted without a
message that names it. Made-up data only.

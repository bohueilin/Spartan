# Spartan: App Store privacy answers

Rewritten 2026-12-28 from the code of the iOS app. Check it again against Apple's current definitions and
the uploaded build before answering in App Store Connect.

## The answers for 1.0.0

- **Data collection: Data Not Collected.** Apple counts data as collected when it leaves the device in a
  way the developer or a partner can read later. Spartan has no server, no account and no outside code
  library, and its own code makes no network request.
- **Tracking: No.** There is no advertising identifier and no tracking prompt.

This does not settle Google's answers for Android, which are a separate assessment.

## What the app holds, all on the device

| What | Where it comes from |
|---|---|
| Recovery, sleep, strain, energy, HRV, resting heart rate, respiratory rate, sleep times, workouts, and whether caffeine, alcohol or a late meal was logged | The WHOOP CSV files the person picks |
| Daily plans and what was done, skipped or snoozed | The app |
| Effort, minutes and pain after a workout, and how the day feels when there is no score | The person's answers |
| Goal, time budget, sleep times, a free-text note about limits, what to leave out | The person's choices |
| Reminder and sample-data choices | The person's choices |

It is two JSON files in the app's Application Support folder, written with complete file protection and
marked to be left out of backups. **Delete my data** removes both, and all pending reminders.

## What can leave, only when the person acts

- **Export my data** hands a CSV file to the app they choose in the share sheet.
- **Videos** and the privacy policy open outside the app. A video link holds only the video's public id.

Reminders are local. They never carry a reading or the name of a step.

## Privacy manifest

`SpartanApp/PrivacyInfo.xcprivacy` declares no tracking, no collected data and no required-reason API. The
app uses no `UserDefaults` and reads no file dates. Check both again before each upload, since a missing
declaration is refused.

## Privacy policy

A public address is required, and guideline 5.1.1 also wants the policy reachable inside the app. Put the
approved address in `SpartanPrivacyPolicyURL` in `SpartanApp/project.yml`; the link on the Privacy page
appears once it is set.

The [current draft](../../docs/PRIVACY_POLICY.md) describes Android. Before publishing, give iOS its own
passages or a section that says what differs. The iOS app has no profile or photo, hand-entered
measurements, reflections, pressure windows, sample calendar, widget, store-review prompt, stored
credentials or record of a deletion. It does have the backup exclusion and the lock-screen wording.

## If live sign-in is added later

Data would then move between the device and WHOOP. Work out these answers again before turning it on.

# Personal WHOOP sync on Android

Automatic sync is an owner-only debug option. An ordinary debug install and every
release build use the local WHOOP path. Importing an export works without signing in.

## Build choices

| Configuration | Result |
| --- | --- |
| Default debug | Sample data or a selected CSV import. The WHOOP OAuth callback is absent from the manifest. |
| Missing or blank credentials, or the exact placeholder values from `.env.example` | The build uses the same offline path, even with the mock flag turned off. |
| Configured personal debug | Select Continue without data or import files at first launch. You → Data offers sign-in, including when an export is already present. |
| Release with or without personal WHOOP, Calendar or Health Connect settings | The WHOOP and Calendar mock flags are true, Health Connect is off, every provider credential field is empty, the WHOOP callback is absent and the Calendar callback is disabled and unexported. |

For a personal build, register the exact callback `com.spartan.oauth://whoop` in the
owner’s provider app. Supply `WHOOP_CLIENT_ID` and `WHOOP_CLIENT_SECRET` in ignored
`local.properties` or environment variables. Set `SPARTAN_USE_MOCK_WHOOP=false`
and leave Health Connect off. Gradle includes the personal debug manifest only when
the configuration is complete. A key in `local.properties` takes precedence over the
environment, even when blank. Gradle does not read `.env`. Leave Calendar in stub mode for this test.

Run `./gradlew --no-daemon :app:assembleDebug` locally. A configured debug APK
contains an extractable client secret. Keep it and its generated build files private.
Use an owner-controlled device. Check the signing key before replacing an existing
install, since uninstalling it destroys local data. The last acceptance row below erases
all local data, so run it last and export anything worth keeping first. Never include a
credentialed APK, generated BuildConfig, account screenshot or personal export in a design
review.

## What the app does

1. The user starts browser consent. Spartan requests `read:recovery`, `read:sleep`,
   `read:cycles`, `read:profile` and `offline`. Workout minutes come from the user’s
   import. No workout permission is requested. An explicitly incomplete grant is rejected.
2. AppAuth uses an authorization code with PKCE. A callback must match the pending
   request. A canceled browser or stale callback cannot authorize new data access.
   Tokens are held in the secure token store. The local integration record holds consent.
3. A current token and matching consent are required for live reads. The app requests
   recovery, sleep and cycles for the last seven days. A live response takes priority.
   If live data is unavailable, an existing export can supply a labelled fallback.
   An empty personal install never invents a recovery score or substitutes a sample day.
4. A source change refreshes open generated actions. Completed and user-added actions
   stay in place. When a pending cycle is scored, Today can replace its holding plan.
5. After onboarding, WorkManager targets 04:00 local time. If still pending, a signed-in
   account can have one additional attempt around 07:00. The optional morning summary
   targets 07:15. The evening nudge targets 18:00. Permission, user choices, quiet
   hours and Android standby can affect delivery. No exact alarm is requested.
6. Sign-out clears the local session and attempts provider revocation when a live
   session is available. Removing a CSV source is separate. Recorded history remains
   on the device until deletion. Confirmed local deletion clears the private photo,
   app records, credentials, staged exports and scheduled work. A pending deletion
   resumes on app launch. It cannot recall exports already shared.

## Owner acceptance

Use a private build and keep comparison data on-device. Record pass or fail without
copying personal readings into the repository.

| Check | Expected result |
| --- | --- |
| Before consent | No automatic WHOOP request. CSV import remains available. |
| Cancel, deny, rotate or close during consent | An existing import and completed actions remain. A fresh attempt is possible. |
| Successful sign-in | Compare three local dates with the provider, including recovery, HRV, resting heart rate and sleep performance. Check midnight boundaries and a pending cycle. |
| Overnight | Compare the morning plan and its source, then check summary delivery with permission enabled and disabled. Allow for inexact scheduling. |
| Airplane mode and restored network | The source and freshness stay explicit. A subsequent refresh can recover without repeating completed actions. |
| Revocation and expiry | Confirm refresh works once and a rejected grant leads to sign-in again. Verify revocation in the provider account after an offline disconnect. |
| Sign out, remove import, erase and reopen | No automatic reconnection. Clearing an import preserves recorded history. Full deletion returns to empty onboarding. |

Live sign-in, real provider response compatibility and overnight Pixel behavior remain
separate acceptance gates. The release configuration stays disabled regardless of these results.

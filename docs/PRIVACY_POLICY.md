# Spartan privacy policy — draft

Prepared 2026-10-26; revised 2026-12-28. **Not yet effective or published.** Before publication, supply the developer identity and real monitored privacy contact, confirm the final release behavior, and approve a public policy URL. The repository has no verified public Spartan policy URL. The earlier support address was a placeholder and is not a contact channel.

## 1. What Spartan does

Spartan is an independent, founder-led general-wellness planner. It helps you make a daily activity plan and review recorded wearable data and completed actions. It has no Spartan account or cloud backend. Data used for plans is held on your device; the developer does not receive your health records through a Spartan server.

At first launch you choose to import your WHOOP data export, explore a clearly labeled sample day, or continue without data and import later. A sample WHOOP day appears only when you choose it, at first launch or later in WHOOP data, or on an install updated from an earlier version that already showed it; continuing without data shows no sample plan. This version does not offer live WHOOP or Google Calendar sign-in or Health Connect. Finding a time for an activity uses a sample calendar with example free/busy times, labeled "sample calendar"; it does not read or write your Google Calendar. An enabled integration would require an explicit connection and provider consent; it is not enabled by granting Android notification permission.

## 2. Data stored on your device

- **Imported wearable data:** recovery, sleep, strain, energy burned, HRV, resting heart rate, respiratory rate, sleep timing, workout records and journal flags from the WHOOP CSV files you select. Import parsing happens locally. Journal patterns are observations, not evidence that a behavior caused a health change.
- **Manual entries:** measurements, their dates and notes, and personal targets you choose to save. Spartan presents history without diagnosing or assigning a clinical risk classification.
- **Optional profile:** display name, height, age/birth year, sex at birth and profile photo. Age can inform training-video choices. A photo is selected through Android Photo Picker, copied into private app storage, cropped/resized and saved without the original photo metadata. Spartan does not keep access to the picked URI or request access to your entire photo library. Removing or replacing the private copy does not change your gallery original. Photos are not used to measure health.
- **Plan and reflection records:** daily activities, completions, workout effort/pain answers, goals, constraints, reminders, pressure windows, reflection moods and optional free-text notes.
- **How you feel today:** on a day without a recovery score, the one answer you may choose (worn out, a bit tired or good). It is kept only to plan that day and is replaced by the next answer, or removed when a score arrives.
- **Settings and local records:** consent and connection status, timestamps, local audit events and preferences. OAuth credentials, when an integration is enabled, are kept in separate Android-Keystore-backed encrypted storage, not the health database.

Local records remain until you delete them. App-private storage uses Android's sandbox and device security; it is not a promise that a compromised or unlocked device cannot expose data. Database, preferences, tokens and private profile photos are excluded from app backup and device transfer.

## 3. Services and actions outside Spartan

There is no declared analytics, advertising, crash-reporting, or remote push-notification SDK. Some explicit actions and SDK features nevertheless involve outside services:

- **Google Play reviews:** the app can request Google's review dialog. If you submit a rating or review text, Google handles it. Public reviews appear on Play; closed-testing feedback may be visible to the developer. You can delete your review through Google Play or your Google Account. See [Google's privacy policy](https://policies.google.com/privacy).
- **Optional video and policy links:** tapping a link opens an external browser or app. Video links contain the public video ID, not your health values. The destination may process network/device information under its own policy. Spartan does not control that service's data handling.
- **Export:** sharing an export gives the selected destination app access to the exported file. It contains local records and can contain health data and free-text notes. The private profile photo and OAuth tokens are not included. The receiving app may store or transmit the file under its own policy; deletion within Spartan cannot delete those copies.
- **WHOOP and Google Calendar, if enabled in a later release:** authenticated traffic would go directly between your device and the provider over TLS. WHOOP supplies wearable records; Calendar supplies free/busy availability, not event titles, descriptions or attendees. An optional event write sends the chosen activity/title and time to Google only after confirmation. Provider credentials are sent to that provider for authentication. Such a release requires an updated disclosure review. See [WHOOP's privacy policy](https://www.whoop.com/privacy/) and [Google's privacy policy](https://policies.google.com/privacy).

Health Connect's client library is present but its adapter is disabled and no Health Connect permissions are requested in this version. Android Photo Picker and Google Play have their own operating-system/service behavior; a local-first app is not a claim that the phone or those services never communicate.

## 4. Your controls

- **Import and sample choice:** choose the files you import. No automatic upload of those files occurs. Exploring a sample day and continuing without data are separate choices: only the first shows sample data, and either way you can import later.
- **Disconnect:** stop a connected source and clear local credentials. Provider token revocation is best-effort; if offline, also revoke access in the provider's account settings.
- **Remove an import:** removing an imported WHOOP source deletes its raw cycle and workout records, clears today's unfinished suggestions based on them and turns sample data off, so plans wait for a new import or a renewed sample choice. The export files you picked are not changed. Readings already saved to your measurement history stay unless a later import replaces the same days and measurements or you delete your data.
- **Photo controls:** Add photo, Change photo and Remove photo affect only Spartan's private photo. The gallery original remains yours.
- **Delete my data:** clear app-held health/profile/plan records, preferences, credentials, the private photo, reminders and notifications, and return to first run. One local entry noting that a deletion happened remains, and sample data stays off until you choose it again. This does not delete original CSVs/photos, exports already shared, provider records or Play reviews. The operating system controls physical storage reclamation.
- **Export my data:** review what is in the file and choose whether and where to share it. The text export is a record summary, not a complete backup; it excludes the private profile image and credentials.

## 5. Notifications and permissions

Notification permission is optional. Reminders are scheduled locally and can be switched off in Spartan or Android settings; there is no remote push service. Lock-screen public text is generic, but unlocked notifications and the optional home-screen widget can show an activity title.

This version does not request camera, location, contacts, broad storage/media-library, body-sensor or Health Connect permissions. The Photo Picker grants access only to the image you select. Network access is not itself consent to a health-data integration.

## 6. Health disclaimer

Spartan is for general wellness. It is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. Consult a healthcare professional for medical advice, diagnosis, or treatment. Do not use Spartan to make medical decisions or to override professional guidance. Stop any activity that causes pain.

## 7. Contact and updates

**Release owner must supply a real monitored privacy contact and the developer identity before this policy is published.** No email or public URL is implied by this draft. Put the approved contact in the published policy and Console, set the effective date, and explain material updates in release notes.

Confirm target audience and any applicable child/privacy obligations before submission. No universal claim about legal exemptions or regulatory approval is made by this draft.

## Release-only note: Data safety mapping

Do not publish this note as a completed Console declaration. Google's “collection” definition concerns transmission off-device, including third-party SDKs; receiving nothing at a Spartan backend is not enough to answer “no.” Assess locally processed health/profile/photo data, user-directed exports, Play Review, external links, and all enabled provider traffic under the current definitions and exceptions. See [V2_STORE_READINESS.md](V2_STORE_READINESS.md) for sources and an SDK checklist. The final Console answers must match the actual release artifact.

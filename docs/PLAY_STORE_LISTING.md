# Spartan — Google Play listing draft

Prepared 2026-10-26; revised 2026-12-28 for the "day" redesign. This is a draft, not a published listing. Confirm the candidate version in `app/build.gradle.kts` before submission. See [V2_STORE_READINESS.md](V2_STORE_READINESS.md) for the current submission gates and SDK inventory.

**Submission blocked:** a real monitored support/privacy contact and a public privacy-policy URL have not been supplied. No placeholder address or invented URL is approved for publication.

## App title

```text
Spartan: daily wellness plan
```

## Short description

```text
Turn exported wearable data into a daily wellness plan. Your data, on device.
```

## Full description

```text
Spartan turns your exported WHOOP data into a short daily wellness plan, with time for movement, rest, and everyday routines.

An independent, founder-led app, Spartan helps you choose manageable actions and look back on what you completed. It shows recorded recovery, sleep, strain, HRV, and resting heart rate alongside your own recent history. Your readings describe past activity; they do not predict your health or guarantee a result.

Import the CSV files from your WHOOP data export, explore a clearly labeled sample day, or continue without data and import later. The import is processed on your phone. No Spartan account or cloud backend is required. Live WHOOP and Google Calendar sign-in are not available in this version; the sample calendar uses example free/busy times.

What you can do
• Build a daily activity plan from imported recovery, sleep, and strain data
• On a day without a score, say how you feel and get a plan from that, never a hard session
• Check activities off, snooze, skip, or reschedule them
• See recorded values and changes against your own history
• Set a personal goal and review completed actions
• Use optional local reminders with quiet hours
• Add an optional profile photo through Android Photo Picker
• Open optional follow-along videos in YouTube or your browser
• Export your local data to an app you choose, or delete data held by Spartan

Your health records, profile photo, journal entries, and plan history are stored on your device. There is no Spartan analytics, advertising, or crash-reporting SDK. Android backup and device transfer are disabled for the private app data. Opening external links, sharing an export, or submitting a Google Play review involves the destination service and its privacy practices. Google Play handles any rating or review you choose to submit.

Spartan is for general wellness. It is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. Consult a healthcare professional for medical advice, diagnosis, or treatment. Do not use Spartan to make medical decisions or to override professional guidance. Stop any activity that causes pain.

To use your own WHOOP data, you need a WHOOP wearable and account that can provide a WHOOP data export. Sample mode needs neither. Spartan does not measure health values using your phone or profile photo. WHOOP is a trademark of its owner. Spartan is independent and is not affiliated with or endorsed by WHOOP.
```

## Console preparation

- Application type: App. Intended category: Health & Fitness. Select current tags that describe the shipped wellness/activity/sleep features; do not claim Medical Device status.
- Complete the Health apps declaration using the exact available feature categories and actual release behavior. A library's presence alone is different from an enabled integration; explain the disabled Health Connect adapter accurately.
- Complete Data safety after reviewing all SDKs and release flags. Do not prefill a blanket “no collection/no sharing” based solely on the absence of a Spartan server. Include Google Play Review in the assessment.
- Enter the approved public privacy-policy URL in Console, and commit it as the `SPARTAN_PRIVACY_POLICY_URL` default in `app/build.gradle.kts` before the candidate build (the candidate script refuses local configuration); verify the in-app link. It must be active, publicly readable without geofencing/login, non-PDF and not visitor-editable.
- Enter a real monitored support contact. Confirm that the policy identifies Spartan and the developer identity used by Console.
- Answer the current content-rating and target-audience questionnaires from the actual app. Do not promise a rating or use guessed questionnaire answers. Journal imports can include alcohol/caffeine context even though Spartan does not promote substance use.
- Use screenshots from the actual candidate's QA copy, taken on an emulator or a test device with no personal data, in sample mode, with sample provenance visible when applicable. No clinical-range labels, predicted outcomes, ratings, awards or endorsement badges. Check all screenshot text as well as app text.
- Record the release-device checks and Console decisions in [V2_STORE_READINESS.md](V2_STORE_READINESS.md). A prepared draft is not store approval.

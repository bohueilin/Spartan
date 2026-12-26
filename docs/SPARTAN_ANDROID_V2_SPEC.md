# Spartan Android v2 — public implementation contract

This is the public-safe technical contract derived from the owner-supplied v2
package. The original specifications, mockups, videos and HTML prototypes include
private health/profile references and remain local. No owner readings, personal
photo or import history is reproduced here. Runtime data overrides illustrative
values in all reference media.

## Scope and source of truth

Spartan is an independent general-wellness planner that turns exported wearable
data into goal-based daily actions. Preserve the existing plan engines and four
destinations: Today, Insights, Progress and You, with the existing icons and visible
labels. Use real readings, dates, goals, counts, denominators and week boundaries.
Missing readings are absence, never zero. No live integration, cloud backend,
analytics or medical interpretation is added by this presentation change.

## Design system and screens

[DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) holds the idea, the tokens and the parts. The contract for each screen:

- One headline per screen, and it is the answer. One filled button per view. Open Inter
  typeface, 20dp side gutters, interactive targets of at least 48dp.
- Today: the runtime recovery verdict as a sun whose height is the actual score on a
  0 to 100 scale, against the person's own usual, always with its zone word and number.
  No score means no sun. Checkable steps in the order of the day, with filled teal checks and
  full-strength text. No fading or strikethrough after completion.
- Insights: every signal at once against one band that is the person's usual, a headline
  that says in words which are outside it, and each row opening its reading. A reading's own
  page has the week and month chart with the usual band, the latest point labeled, units,
  gaps left as gaps and one useful TalkBack summary, and explains how the usual is worked out.
- Progress: the last seven days as done or not, one goal, the check-in when it is due and the
  weekly review when one exists. No invented status, reset punishment or false-precision
  projections.
- You: circular photo or initials, name, then Plan, Your data and App groups whose rows say
  how each setting stands. Exactly Add photo when absent; Change photo and Remove photo when
  saved. No unlabeled health dashboard on this screen.
- Reuse general interaction patterns only. Do not copy another product's logos, wordmarks,
  proprietary fonts, accent colors, photos, screenshots, copy, ratings or award badges.

## Private profile photo

Use Android `PickVisualMedia` with `ImageOnly`, single selection and no storage
permission. Cancel leaves the saved avatar unchanged. Copy the selected stream
through `ContentResolver.openInputStream` into private staging immediately; do
not retain the picker URI or interpret its path as a file. Bound source/decode
size, apply EXIF orientation, provide an in-app square crop, resize to 512–1024px
and re-encode without source metadata. Atomically replace
`filesDir/profile/profile.jpg` using a temporary file and rename. Replace uses
the same destination. Remove deletes private copies only. Placeholder/error
states use initials. Exclude the private profile directory from backup/transfer.

## Wellness and store constraints

Remove lab-style clinical classifications and population reference bands.
Show recorded value and trend against personal history, with a generic prompt to
consult a healthcare professional, naming no disease or diagnostic threshold.
No diagnosis, illness prediction, medication/supplement advice, causal journal
claims, or ECG/blood-pressure/blood-oxygen sensor claims.

The full disclaimer appears in-app and in the prepared store description:
Spartan is not a medical device and does not diagnose, treat, cure, or prevent
any medical condition. Consult a healthcare professional for medical advice,
diagnosis, or treatment.

Before submission: complete the Health apps declaration; supply a public,
non-geofenced, non-PDF privacy-policy URL in-app and in Console; disclose all
SDK data handling honestly in Data safety; describe required wearable/export
sources and independent status; remove unused permissions. Repository publication
does not establish store readiness.

## Motion and acceptance

Motion explains a state change. Reduced Motion shows final states immediately, including when
changed while a screen is visible. The check-off animation plays once, on check-off only. The sun
rises once, on the first sight of a day's score, to the actual score. No loops.

Verify parsing and rendered output, contrast, 48dp targets, 200% text, TalkBack,
grayscale meaning, reduced motion, photo cancel/replace/remove/large/rotated
images, absence of picker permissions, offline and missing-data states, rotation,
small phones and tablets. Record release-device evidence and explicitly retain
unperformed human/Scanner checks. Permission/disconnection tests apply to enabled
integrations; activating disabled adapters requires a new acceptance pass.

See [V2_IMPLEMENTATION_REPORT.md](V2_IMPLEMENTATION_REPORT.md),
[V2_DEVICE_ACCEPTANCE.md](V2_DEVICE_ACCEPTANCE.md) and
[V2_STORE_READINESS.md](V2_STORE_READINESS.md) for implementation and open gates.

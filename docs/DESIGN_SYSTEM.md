# Spartan Android design system

The [Android v2 contract](SPARTAN_ANDROID_V2_SPEC.md) governs this interface. Use
`ui/theme/Theme.kt`, `Tokens.kt`, `Typography.kt` and `ui/components/` for the
implementation. The private design package stays outside the repository.

## What each screen should answer

Keep one headline and one main task per screen. The four root destinations retain visible
labels. Details and settings use the existing navigation graph and a labelled Back control.

| Destination | User question | Presentation |
|---|---|---|
| Today | What fits today? | Plain date pill, greeting, one verdict, a button naming the next action, a checkable plan, a short reason, tonight’s plan and recent history. A completed action keeps its full text and gains a filled teal check. |
| Insights | What has changed? | Time and metric filters, a counted signal pager, one chart at a time, a quiet value and trend line, an optional plan action and recorded lab results. Distinguish an empty filter from a complete absence of readings. |
| Progress | How is my goal going? | One goal or a setup invitation, defined statistics for the last seven days, forgiving consistency and a weekly review when recent sessions exist. Hide progress judgments without supporting observations. Keep projections off screen. |
| You | What can I control? | Circular photo or initials, name, goal and grouped Plan, Data, Display, Privacy and About settings. The user can change or remove the private photo here. |

### Data and copy

- Tell the user whether a value comes from an import, a signed-in refresh or an example.
  A file alone cannot establish an active account connection. Sign-in appears only in a
  separately configured personal debug build. Default and release builds offer local imports.
- Reserve the sample label for visible sample values. Keep sample readings out of personal
  baselines and journal comparisons. A missing night has no measured value. Give an
  appropriate next step without a zero, warning colour or fabricated status.
- Compare each daily signal with the middle half of the user's prior observations.
  `SignalEngine` needs at least five prior days. Show a learning state before that.
  Explain observed differences without inferring causes from a journal entry.
- Label both axes in text, including the metric, units and actual dates. Put the latest
  point label outside the plotted line and label the personal band. Provide a single
  TalkBack summary with the date span, value, unit, direction and usual range when known.
- Show recorded lab values and personal history only. Keep clinical ranges and
  classifications out of the interface. Use the general healthcare-professional prompt and
  the complete disclaimer in the [wellness contract](SPARTAN_ANDROID_V2_SPEC.md).
- Clearly identify optional external videos, their creators and the destination before
  opening YouTube. Keep the action instructions usable offline without video playback.

## Tokens

| Role | Default Android value |
|---|---|
| Canvas, ink, secondary text | `#FFFFFF`, `#222222`, `#484848` |
| Primary and hero tint | `#0B5D4E`, `#E7F3F0` |
| Green, Yellow and Red text on the hero | `#15693C`, `#875200`, `#B3261E` |
| Spacing | 4, 8, 12, 16, 20 and 24dp. Use 16dp side gutters and 24–32dp between sections. |
| Corners | 14dp tiles, 20dp cards, 28dp heroes and fully rounded pill selectors |
| Touch targets | At least 48 × 48dp for every action, including chips and icon buttons. Primary and secondary buttons have a 52dp minimum height. |

Use the Material 3 roles from `SpartanTheme` for dark mode, Calmer and optional wallpaper
colours. `heroColors()` keeps the recovery zone readable on the hero. Every scored zone
has a word, a number and a visual mark. Colour alone never conveys the verdict.
`TokenContrastTest` checks built-in text pairs at 4.5∶1 and meaningful non-text marks
at 3∶1. Check device-generated wallpaper palettes separately.

### Type

Use [Inter under the SIL Open Font License](licenses/Inter-OFL.txt) through the Compose
typography roles. Allow text to grow and wrap. A date, a status pill or an action must
be able to move to another line when space runs out.

| Role | Size / line height in sp | Weight |
|---|---|---|
| Display small | 34 / 40 | 800 |
| Headline large, medium, small | 30 / 36, 26 / 32, 22 / 28 | 700 |
| Title large, medium, small | 20 / 26, 17 / 24, 15 / 20 | 600 |
| Body large, medium, small | 16 / 24, 15 / 22, 14 / 20 | 400 |
| Label large, medium, small | 15 / 20, 14 / 20, 12 / 18 | 600 |

## Reusable behavior

- Use `ScreenTitle` and `SectionHeader` for hierarchy, `SpartanCard` for outlined content,
  `HeroCard` for the main decision, and `DetailPage` or `DetailScaffold` for secondary pages.
  An interactive tile should name the destination both visually and in its accessibility action.
- Give the signal and step pagers previous and next controls with a position and total.
  Keep pills that look selectable interactive. The Today date label has no menu affordance.
- Keep the plan actions and numbered steps together. Show immediate confirmation and offer
  Undo for reversible changes. Regenerating a plan preserves completed and user-added items.
- Use `Motion.measure()` for measured fills and `Motion.settle()` for state changes.
  Draw the ring to the actual score on reveal. Use `CompletionCheck` for a new check-off
  only. A restored completion or a recomposition must stay still.
- `rememberReducedMotion()` observes Android’s animator duration and Calmer.
  Show the final state immediately when motion is disabled, including mid-animation.
- The photo picker accepts a single image. The in-app square crop previews the circle,
  labels each slider and disables movement where no extra image area exists.
  Cancel keeps the previous file. Remove restores initials without affecting the gallery.

## Acceptance

Exercise small phones, tablets, rotation and 200% font scale, including open dialogs.
Verify keyboard and TalkBack traversal, selected states, chart summaries, the check-off
announcement, grayscale interpretation and reduced motion. Test missing readings,
offline startup, permission denial, disconnection and deletion across a restart.
Record the exact build and device for each check. An automated semantics assertion cannot
establish the quality of spoken output. See the [device record](V2_DEVICE_ACCEPTANCE.md)
and [store gates](V2_STORE_READINESS.md) for historical evidence and remaining checks.

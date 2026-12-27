# Spartan Android design system

The [Android v2 contract](SPARTAN_ANDROID_V2_SPEC.md) governs this interface. This page is what is built; the
[next design](DESIGN_PLAN_NEXT.md) is approved for Today, which is built, and proposed for the other tabs. The code is in `ui/theme/` and
`ui/components/`. The private design package stays outside the repository.

## The idea: the screen is the day

Spartan turns a morning reading into one day of movement and rest, so the app looks like a day. Today opens on
a poster that says what to do, the plan runs down one line from morning to night, and the night ends the page. Three marks mean the same thing on every screen:

| Mark | Meaning | Where |
|---|---|---|
| Sun-colored dot | Your latest reading | Scales and charts. Never on Today's poster, whose marker is the poster's own ink |
| Pale band | The person's own usual. A place to be inside or outside of, never a grade | Today's poster, `UsualRows`, `TrendChart`, recovery history |
| Teal | Something to press, or something done | Buttons, links, checks |

One exception: "Import a newer export" is a sun-colored button (`TodayButton`) with 20sp words, because it is what brings
today in.

The landscape is the signature. It appears at the night end of Today, the first screen and the goal choices, and
nowhere as decoration behind a list. Today, Insights and Progress each open with one solid block of color; You has none.

## What each screen answers

| Screen | Question | What answers it |
|---|---|---|
| Today | What fits today? | A headline of a few words from the plan, the score and its zone word, its place against the usual, "Why?", the next step raised on the poster, the rest of the day in order, tonight's bedtime |
| Insights | Which readings are outside my usual, and which way? | A headline that counts them, those readings first with an arrow for which way, what they put in today's plan, then the rest. Each row opens its reading |
| One reading | How far is this from my usual, and what fits today? | The number, its place against the usual, one sentence of meaning, the week or month, at most two suggestions |
| Progress | What did I do in the last seven days? | One large number, seven large days, one goal, what is next in the plan, and the weekly review once there is something to review |
| You | Where do I change my plan, my data or the app? | The last import, then three groups of rows whose second line says how each setting stands |

One question a page, one filled button a view. A fact is said once. Settings pages have no pictures.

## Data and copy

- The last import leads Today, Insights and WHOOP data. Today and Insights name both dates on one button. WHOOP data is green when the files reach today and amber when they do not. When
  files came in and the newest day they hold are two dates, and each is named. The outcome of an import stands above both.
- Say where a value comes from. "Sample data" shows wherever a sample number shows and opens the WHOOP data
  page. A file alone never counts as a signed-in account. Sign-in exists only in a separately configured personal
  debug build; the default and release builds import files.
- A missing reading is never a zero, a sun or a color. A reading from an earlier day says its day.
- "Your usual" is where about 8 in 10 of the person's own last 30 days fell, so most days are inside it. `SignalEngine`
  needs five earlier days; until then the app says how many it has. The planner has its own rules and does not use it.
- Strain and energy add up all day, so only finished days are compared with the usual.
- Above and below are directions, never better or worse. Only recovery has a zone, always with its word.
- Plain words, short lines, sentence case, no dashes in anything seen or heard, no streaks and no shame. A gap in
  the week costs nothing.
- Recorded lab values and personal history only. Clinical ranges and classes stay out of the interface. Keep the
  healthcare-professional line and the full disclaimer from the [contract](SPARTAN_ANDROID_V2_SPEC.md).
- Name a video's maker and say that it opens YouTube before it is pressed. The steps work without it.

## Tokens

| Role | Light | Dark |
|---|---|---|
| Page, text, quiet text | `#F7FAF8`, `#12241F`, `#47574F` | `#0C1312`, `#EAF1EF`, `#A3B6B0` |
| Press or done | `#0B5D4E` | `#84D5C4` |
| Blocks of rows | `#EBF2EE` | `#182220` |
| Your usual | `#D3E8DF` | `primaryContainer` |
| Today | `#C65210` | `#F6A862` |
| Poster, Green | White on `#0A6B4C` | `#5CE09D` on `#0F3523` |
| Poster, Yellow | `#12241F` on `#FFC72E` | `#F7C628` on `#2C2205` |
| Poster, Red | White on `#B3321D` | `#FF8E7A` on `#381510` |
| Poster, no score | `#12241F` on `#FFF3D6` | White on `#16302A` |
| Poster, held back for pain or a reading, or loading | `#12241F` on `#E4ECE9` | Text on `#1C2B27` |
| Insights block | White on `#12241F` | Text on `#1C2B27` |
| Progress block | White on `#0B5D4E` | White on `#16302A` |

`Scene.kt` holds the poster, skies, hills and night. `SpartanTheme` also offers Calmer, which quiets the poster and the landscape, and
wallpaper colors on Android 12 and later. `TokenContrastTest` holds text at 4.5:1 and marks at 3:1 in every
theme and zone; check wallpaper palettes by eye.

- Space: 4, 8, 12, 16, 20, 24 and 32dp. Everything on the left starts at the 20dp gutter. 12dp between items, 32dp
  above a section. Content stops at 600dp wide. On a page narrower than 360dp the answer and
  the score shrink with it, so a small phone still shows the action.
- Corners: 20dp blocks, 22dp with a 2dp outline for Today's next step and the goal, 28dp sheets, full pills for buttons and chips.
- Targets are at least 48dp. Rows are at least 64dp, buttons 56dp.

### Type

[Inter](licenses/Inter-OFL.txt), through the Compose roles only. [Archivo](licenses/Archivo-OFL.txt), wide and heavy,
for Today's answer and its score only: 54dp, smaller when its longest word would not fit. Text grows and wraps; nothing is under 13sp.

| Role | Size / line in sp |
|---|---|
| Display large, small | 48 / 52, 36 / 40 |
| Headline large, medium, small | 30 / 36, 26 / 32, 22 / 28 |
| Title large, medium, small | 20 / 26, 17 / 24, 15 / 22 |
| Body large, medium, small | 16 / 24, 15 / 22, 14 / 20 |
| Label large, medium, small | 16 / 20, 14 / 20, 13 / 18 |

## Parts

- `TabHeader` opens You. `LoudText` is the answer on every block, `PosterTop` the tab's name above it, and `StatusStrip`
  carries the block behind the clock. `DetailScaffold` is every pushed page: title, one sentence, a bottom bar
  for the page's one action. `SpartanSheet` is every sheet; its actions stay in reach.
- `RowGroup` with `GroupRow`, `SwitchRow` or `DisclosureRow` is every list. A row that opens a page has no arrow; its
  second line says what is there.
- `RecoveryScale` draws a measurement: the marker is the score on a true 0 to 100 scale, and the band is the usual on
  the same scale. `Landscape` is a place with nothing to read in it.
- `UsualRows` puts several readings on one band, in "Why?" on Today. `WeekPicture` is the seven days: filled with a check, or an outline. `TrendChart` puts one reading's days on it.
- `ImportDates` is both dates at the top of Today and Insights. `ImportStatusCard` is the same on WHOOP data, with the date large.
- A 2dp outline marks Today's next step and the goal, and nothing else. While a newer export is needed there is no raised step.
- `ClockDialog` picks a time with Android's own clock.

- `PosterPage` holds the block and the rows. On a tablet the block stands on the left, from top to bottom, with the rows
  on the right. You has no block, so it stays one column.
- The home screen widget is Today's block in small: the same colors, answer and next step. When short it leaves the
  answer out. The morning reminder is titled with the same answer, after "Sample data" or "From your import".
- TalkBack says a row once. Words inside a row that has its own sentence are marked with `saidAlready()`.

## Motion

Motion explains a change and ends within about 300ms. The marker slides once, on the first sight of a day's score. A
check plays once, when it is made. `rememberReducedMotion()` follows Android's animation setting and Calmer and
shows the final state at once. Nothing loops, and numbers never count.

## Acceptance

Look at every screen in light and dark, on a 320dp phone, a 411dp phone and a tablet, at 200% text, and with no
data, old data, sample data and a gentle plan. Check TalkBack order, grayscale and reduced motion. Record the
exact build and device. A passing semantics test does not prove that speech sounds right. See the
[device record](V2_DEVICE_ACCEPTANCE.md) and the [store gates](V2_STORE_READINESS.md).

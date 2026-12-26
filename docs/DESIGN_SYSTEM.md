# Spartan Android design system

The [Android v2 contract](SPARTAN_ANDROID_V2_SPEC.md) governs this interface. This page is what is built; the
[next design](DESIGN_PLAN_NEXT.md) is a proposal. The code is in `ui/theme/` and
`ui/components/`. The private design package stays outside the repository.

## The idea: the screen is the day

Spartan turns a morning reading into one day of movement and rest, so the app looks like a day. Today opens on
the landscape from the launcher mark, the plan runs down one line from morning to night, and the night ends the
page. Three marks mean the same thing on every screen:

| Mark | Meaning | Where |
|---|---|---|
| Sun-colored dot | Your latest reading, or today | The recovery sun, scales, charts, the week |
| Pale band | The person's own usual. A place to be inside or outside of, never a grade | Today's picture, `UsualRows`, `TrendChart`, recovery history |
| Teal | Something to press, or something done | Buttons, links, checks |

One exception: "Import a newer export" is a sun-colored button (`TodayButton`) with 20sp words, because it is what brings
today in.

The landscape is the signature. It appears on Today, the first screen, the goal choices, the week and an empty
Insights, and nowhere as decoration behind a list.

## What each screen answers

| Screen | Question | What answers it |
|---|---|---|
| Today | What fits today? | The sun's height against the usual band, a headline of a few words, one reason with "Why?", the day's steps in order with the next one raised, tonight's bedtime |
| Insights | Which readings are outside my usual, and which way? | A headline that says it in words and one picture with every reading against one shared band. Each row opens its reading |
| One reading | How far is this from my usual, and what fits today? | The number, its place against the usual, one sentence of meaning, the week or month, at most two suggestions |
| Progress | What did I do in the last seven days? | Seven marks, one goal, and the weekly review once there is something to review |
| You | Where do I change my plan, my data or the app? | Three groups of rows whose second line says how each setting stands |

One question a page, one filled button a view. A fact is said once. Settings pages have no pictures.

## Data and copy

- The last import leads Today, Insights and WHOOP data: green when the files reach today, amber when they do not. When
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
| Sun by zone: Green, Yellow, Red | `#C98500`, `#C65210`, `#B5341F`, each in a white glow | `#F0C24B`, `#F6A862`, `#FF9478` |

`Scene.kt` holds the skies, hills and night. `SpartanTheme` also offers Calmer, which quiets the landscape, and
wallpaper colors on Android 12 and later. `TokenContrastTest` holds text at 4.5:1 and marks at 3:1 in every
theme and zone; check wallpaper palettes by eye.

- Space: 4, 8, 12, 16, 20, 24 and 32dp. Everything on the left starts at the 20dp gutter. 12dp between items, 32dp
  above a section. Content stops at 600dp wide.
- Corners: 20dp blocks, 24dp for Today's next step, 28dp sheets, full pills for buttons and chips.
- Targets are at least 48dp. Rows are at least 64dp, buttons 56dp.

### Type

[Inter](licenses/Inter-OFL.txt), through the Compose roles only. Text grows and wraps; nothing is under 13sp.

| Role | Size / line in sp |
|---|---|
| Display large, small | 48 / 52, 36 / 40 |
| Headline large, medium, small | 30 / 36, 26 / 32, 22 / 28 |
| Title large, medium, small | 20 / 26, 17 / 24, 15 / 22 |
| Body large, medium, small | 16 / 24, 15 / 22, 14 / 20 |
| Label large, medium, small | 16 / 20, 14 / 20, 13 / 18 |

## Parts

- `TabHeader` opens a tab with its answer. `DetailScaffold` is every pushed page: title, one sentence, a bottom bar
  for the page's one action. `SpartanSheet` is every sheet; its actions stay in reach.
- `RowGroup` with `GroupRow`, `SwitchRow` or `DisclosureRow` is every list. A row that opens a page has no arrow; its
  second line says what is there.
- `Horizon` draws a measurement: the sun's height is the score on a true 0 to 100 scale, and the band is the usual on
  the same scale. `Landscape` is the same place with nothing to read in it.
- `UsualRows` puts several readings on one band. `TrendChart` puts one reading's days on it.
- `ImportLabel` is the last import at the top of a tab. `ImportStatusCard` is the same on WHOOP data, with the date large.
- White with a shadow marks Today's next step and nothing else.
- `ClockDialog` picks a time with Android's own clock.

## Motion

Motion explains a change and ends within about 300ms. The sun rises once, on the first sight of a day's score. A
check plays once, when it is made. `rememberReducedMotion()` follows Android's animation setting and Calmer and
shows the final state at once. Nothing loops, and numbers never count.

## Acceptance

Look at every screen in light and dark, on a 320dp phone, a 411dp phone and a tablet, at 200% text, and with no
data, old data, sample data and a gentle plan. Check TalkBack order, grayscale and reduced motion. Record the
exact build and device. A passing semantics test does not prove that speech sounds right. See the
[device record](V2_DEVICE_ACCEPTANCE.md) and the [store gates](V2_STORE_READINESS.md).

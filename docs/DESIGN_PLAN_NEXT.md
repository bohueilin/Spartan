# Next design: say it out loud

Status: **proposal, not built.** Written December 26, 2026 after the owner's first test on a phone.
To get other opinions, use the [shareable prompt](DESIGN_PROMPT.md). The look that is in the app today is described
in [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md).

![Four proposed screens: Today with a score, Today waiting for data, Insights and Progress](design-next/proposed.png)

The picture is a drawing with made-up numbers.

## What the test found

> "The design is a little bit misleading and the thing is too chill."

| Problem | Where it shows |
|---|---|
| **The app whispers what matters.** The import date and "Import a newer export" were small and quiet | Today, WHOOP data. Fixed in this version, and now a rule for every screen |
| **A color says one thing and the word another.** "Yellow recovery" is drawn as an orange sun | Today |
| **The picture comes before the answer.** You have to learn that the sun's height is the score | Today |
| **Everything weighs the same.** Pale green is the page, the cards, the usual band and the second button | Every tab |
| **Two plans can disagree.** Today says "easier" while the weekly plan still says "steady cardio, 30 min" | Today, Progress, You |
| **Too much empty calm.** Progress is mostly blank until a goal is set | Progress |

## The idea

**One loud answer, then one clear action, then the quiet details.** The top of each tab is a solid block of color that
answers the tab's question from arm's length. Below it the page is white and plain. The hills stay as a thin line at
the foot of the block, so it is still Spartan, but they no longer carry the information.

| Tab | The loud answer | The one action |
|---|---|---|
| Today, with a score | The score, its zone word and "Go easier today", on the zone's own color | Start the next step |
| Today, no score | "No score for today yet", the last import and the newest reading, on dark ink | Import a newer export |
| Insights | "3 readings are outside your usual", those three first, then what they changed today | Open a reading |
| Progress | "4 of 7 days active" and the week as seven large blocks | Choose or continue the goal |
| You | No block. Settings stay plain, with the last import as the first row | None |

## Rules

1. **Data status is always at the top**, as a chip: "Imported 7:12 AM" or "Not up to date". The import date and the
   newest reading are two facts and are never merged.
2. **The color is the word.** Yellow recovery is yellow. Color never stands alone: the word and number are with it.
3. **Orange means "this needs you today"** and nothing else. Teal means press or done.
4. **One block of color a screen.** No second one, no gradients, no colored cards below it.
5. **One plan.** The weekly plan shows today's adjusted step, so the two can never disagree.
6. **Say what changed.** "Strength moved to another day" is worth more than another chart.
7. Outside your usual is a direction, never good or bad. No clinical ranges, diagnosis, streaks or shame.

## Tokens

Contrast is by WCAG 2.x. Text needs 4.5:1.

| Role | Light: words on block | Ratio | Dark: words on block | Ratio |
|---|---|---|---|---|
| Green day | `#FFFFFF` on `#0A6B4C` | 6.5 | `#06281C` on `#4CCB97` | 7.8 |
| Yellow day | `#12241F` on `#FFC72E` | 10.4 | `#2A1D00` on `#F2BE3A` | 9.6 |
| Red day | `#FFFFFF` on `#B3321D` | 6.2 | `#2E0A04` on `#FF8F78` | 8.1 |
| No score | `#FFFFFF` on `#16302A` | 14.1 | same | 14.1 |
| Needs you today | `#FFFFFF` on `#C65210` | 4.6 | `#2A1A00` on `#F6A862` | 8.6 |
| Up to date chip | `#0B2E28` on `#BFE8D6` | 11.0 | same | 11.0 |
| Not up to date chip | `#2A1A00` on `#FFD9A8` | 12.6 | same | 12.6 |
| Page, text, quiet text | `#FFFFFF`, `#12241F`, `#47574F` | 16.2, 7.7 | as today | |

- **Type:** Inter. Score 112sp, answer 35sp, action 19sp, rows 17sp, notes 15sp. Nothing under 14sp.
- **Shape:** the block runs edge to edge. Cards are 22dp with a 2dp ink outline, only on the next step and the goal.
- **Motion:** the marker slides to its place once a day, in 300ms. Nothing loops. Reduced motion shows the end state.

## How to build it

Each step can be tried on a phone before the next.

| Step | What | Done when |
|---|---|---|
| 1 | Today's block in all four states: green, yellow, red, no score | Someone new says what kind of day it is and what to do within five seconds |
| 2 | Next step and the day's list | One filled button on the screen; every step still opens its instructions |
| 3 | Insights: outside first, then "What this changed today" | Every line comes from the real plan, and is absent when nothing changed |
| 4 | One plan: Progress and You show today's adjusted step | A test proves that Today and the weekly plan cannot disagree |
| 5 | Progress block and goal | Useful with no goal and with an empty week |
| 6 | Dark, 200% text, 320dp phone, tablet, TalkBack, widget and notifications | The checks in [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) pass |
| 7 | iOS, then new store pictures | The owner has approved Android |

Step 4 changes how plans are shown and may change how they are made, so it needs the owner's yes. The rest is display only.

## Risks

- **A red block can feel like a verdict.** The words stay kind ("Make room for rest"), and the Calmer setting swaps the
  blocks for their pale versions.
- **Yellow and orange are close.** Orange fills only buttons and today's mark, and a no-score day has no zone color.
- **A loud top costs space.** At 200% text the block grows and the list moves down. The action must stay in the first
  screen on a 411dp phone at normal text size.

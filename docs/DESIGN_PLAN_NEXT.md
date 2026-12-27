# Next design: say it out loud

Status: **Today is approved. Every Android step is built and waits for the owner's look; iOS is not started.** Three other AIs reviewed the first proposal on
December 26, 2026, and the owner approved the combined design below. The [shareable prompt](DESIGN_PROMPT.md) and the
[first proposal](design-next/proposed.png) are kept for the record.

![The approved Today screen: a yellow day, a day without a score, a gentle day after pain, and dark mode](design-next/approved-today.png)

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
answers the tab's question from arm's length. Below it the page is white and plain. The sun and hills are gone from the
top of Today. They stay on the first screen and at the night end of the day.

| Tab | The loud answer | The one action |
|---|---|---|
| Today, with a score | What to do, taken from the plan: "Go easier today". The score is beside it, on the zone's own color | See the next step's instructions |
| Today, no score | "No score for today yet" on pale paper | Import a newer export |
| Today, held back for pain or a reading | "Make room for rest" on a neutral color, whatever the score | Review today's guidance |
| Insights | "3 readings are outside your usual", those three first, then what they changed today | Open a reading |
| Progress | "4 of 7 days active" and the week as seven large blocks | Choose or continue the goal |
| You | No block. Settings stay plain, with the last import as the first row | None |

## Rules

1. **Both dates are always at the top** when files are in use: the last import and the newest reading. They are two
   facts and are never merged.
2. **The color is the word.** Yellow recovery is yellow. Color never stands alone: the word and number are with it.
3. **Orange means "this needs you today"** and nothing else. Teal means press or done.
4. **One block of color a screen.** No second one, no gradients, no colored cards below it.
5. **One plan.** Progress, You and the weekly plan name today's sessions from Today's own list, so they cannot disagree.
6. **Say what changed, and only what is true.** The planner never moves a session to another day, so no screen says so.
7. **A small habit never goes ahead of a session.** Water is raised only when no session can still be done.
8. Outside your usual is a direction, never good or bad. No clinical ranges, diagnosis, streaks or shame.

## Tokens

Contrast is by WCAG 2.x. Text needs 4.5:1.

| Role | Light: words on block | Ratio | Dark: words on block | Ratio |
|---|---|---|---|---|
| Green day | `#FFFFFF` on `#0A6B4C` | 6.5 | `#5CE09D` on `#0F3523` | 8.1 |
| Yellow day | `#12241F` on `#FFC72E` | 10.4 | `#F7C628` on `#2C2205` | 9.8 |
| Red day | `#FFFFFF` on `#B3321D` | 6.2 | `#FF8E7A` on `#381510` | 7.3 |
| No score | `#12241F` on `#FFF3D6` | 14.7 | `#FFFFFF` on `#16302A` | 14.1 |
| Gentle day | `#12241F` on `#E4ECE9` | 13.5 | `#EAF1EF` on `#1C2B27` | 12.9 |
| Needs you today | `#FFFFFF` on `#C65210` | 4.6 | `#2A1A00` on `#F6A862` | 8.6 |
| Page, text, quiet text | `#FFFFFF`, `#12241F`, `#47574F` | 16.2, 7.7 | as today | |

- **Type:** Archivo, wide and heavy, for Today's answer (54dp) and its score only. Inter for everything else. The answer
  shrinks until its longest word fits, so 200% text never breaks a word.
- **Shape:** the block runs edge to edge. Cards are 22dp with a 2dp ink outline, only on the next step and the goal.
- **Motion:** the marker slides to its place once a day, in 300ms. Nothing loops. Reduced motion shows the end state.

## How to build it

Each step can be tried on a phone before the next.

| Step | What | Done when |
|---|---|---|
| 1, built | Today's poster in every state: green, yellow, red, no score, gentle, and all in the dark | Someone new says what kind of day it is and what to do within five seconds |
| 2, built | Next step and the day's list | One filled button on the screen; every step still opens its instructions |
| 3, built | Insights: outside first, then "What this changed today" | Every line comes from the real plan, and is absent when nothing changed |
| 4, built | One plan: Progress and You show today's adjusted step | A test proves that Today and the weekly plan cannot disagree |
| 5, built | Progress block and goal | Useful with no goal and with an empty week |
| 6, built | Dark, 200% text, 320dp phone, tablet, TalkBack, widget and notifications | The checks in [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) pass |
| 7 | iOS, then new store pictures | The owner has approved Android |

Steps 3 to 5 show today's real plan in more places and do not change how plans are made. Step 6 comes next. Insights sits on
dark ink (`#12241F`, white words) and Progress on teal, so neither can be taken for a recovery color.

## Risks

- **A red block can feel like a verdict.** The words stay kind ("Make room for rest"), and the Calmer setting swaps the
  blocks for their pale versions.
- **Yellow and orange are close.** Orange fills only buttons and today's mark, and a no-score day has no zone color.
- **A loud top costs space.** At 200% text the block grows and the list moves down. The action must stay in the first
  screen on a 411dp phone at normal text size.

# Design prompt to share

For a second opinion from Muse, Gemini, Codex or any other AI. Copy the **shared brief**, add the **one task** for that
AI, and attach the pictures if it cannot open links. Everything here uses made-up data. Do not attach a screenshot of
your own app: it shows your health readings.

Pictures: [Today up to date](design-next/now-today.png) ·
[Today waiting for data](design-next/now-today-waiting.png) · [WHOOP data](design-next/now-whoop-data.png) ·
[Insights](design-next/now-insights.png) · [Progress](design-next/now-progress.png) ·
[the current proposal](design-next/proposed.png)

## Shared brief

```text
You are a senior mobile product designer. Help me redesign Spartan, an Android app (Kotlin, Jetpack Compose,
Material 3) for people who wear a WHOOP band. Every morning it turns their exported readings (recovery, sleep, heart
rate, strain) into a short plan for the day. It is local-first: no account, no cloud, no ads.

CODE AND PICTURES (public)
Repository: https://github.com/bohueilin/Spartan/tree/android-day-redesign   (use this branch, not master)
Read first: docs/DESIGN_PLAN_NEXT.md (the proposal), docs/DESIGN_SYSTEM.md (what is built), docs/design-next/ (pictures)
If you cannot open links, say so and work from the attached pictures. Do not guess what a screen looks like.

WHAT IS WRONG TODAY
My first test on a phone: "The design is a little bit misleading and too chill." In detail:
1. It whispers what matters. Status and actions are small and pale.
2. Colors contradict words: "Yellow recovery" is drawn as an orange sun.
3. The landscape comes before the answer, and people must learn that the sun's height is the score.
4. Pale green is used for everything, so nothing stands out.
5. Progress feels empty, and the weekly plan can disagree with Today.

THE FOUR TABS AND THE QUESTION EACH ONE ANSWERS
- Today: what fits today, and what do I do next?
- Insights: which readings are outside my usual, and what did that change?
- Progress: what did I do in the last 7 days, and how is my one goal?
- You: plan settings, reminders, WHOOP data, privacy, display.

STATES EVERY IDEA MUST HANDLE
Green, yellow and red recovery. No score yet, because the last export ends yesterday. No data at all. Sample data.
Import running, complete and failed. Plan finished. A gentle day after reported pain.

RULES THAT CANNOT CHANGE
- The last import date and the newest reading are two separate facts, at the top, and easy to read.
- General wellness only. No diagnosis, no medical or population ranges, no supplement or medicine advice, and never
  "push through pain". Compare a person only with their own usual.
- Outside your usual is a direction, not good or bad. No streaks, no shame, no alarm.
- A missing reading is never shown as zero. Sample data is always labeled.
- Color never carries meaning alone. Text contrast is at least 4.5:1, touch targets at least 48dp.
- It must work at 200% text, on a 320dp phone, in dark mode, with TalkBack and with reduced motion.
- Plain short words in sentence case. No jargon.
- No new permissions, accounts, analytics, network calls or paid services. Do not copy WHOOP's or any brand's look.

WHAT GOOD LOOKS LIKE
Someone who has never seen the app can say what kind of day it is and what to do next within five seconds, from arm's
length. It has energy and a point of view. It could not be mistaken for a template or for another fitness app.

Be direct. Tell me where the current proposal is wrong. Mark anything you are assuming.
```

## Task for Muse: explore the look

```text
TASK
Make three clearly different visual directions for Today, not three color versions of one idea. For each, show the same
two states side by side: yellow recovery at 42% with a usual of 52 to 68%, and "No score for today yet" with last import
Sat, Dec 26 and newest reading Fri, Dec 25. Use exactly those numbers and spell every word correctly.
For each direction give: a name, one sentence on the idea, the colors as hex, the typeface (openly licensed), and the
one thing a person would remember. Finish by choosing one and saying why.
Portrait phone screens, 1080 x 2400. Flat interface pictures: no hands, no phone mockups, no people, no logos.
```

## Task for Gemini: critique and improve

```text
TASK
1. Go through each attached screen. List what a first-time user would misread or miss, worst first. For each, quote the
   exact words or name the exact element, then give the exact fix (size, color, words, position).
2. Judge the proposal in docs/DESIGN_PLAN_NEXT.md the same way. Keep, change or drop each of its seven rules.
3. Specify the four tabs you recommend: order of elements, sizes in sp and dp, hex colors with contrast ratios, and the
   real words for every state listed above.
4. Give me a five-minute test for five people: the tasks, the questions and what result would prove the design wrong.
Limit the critique to the 12 findings that matter most.
```

## Task for Codex: build the first step

```text
TASK
Work in the repository on a new branch from android-day-redesign. Read AGENTS.md first and follow it.
Build only step 1 of docs/DESIGN_PLAN_NEXT.md: the block at the top of Today, in its green, yellow, red and no-score
states. Change what is shown, not how the plan is made.
Start with: app/src/main/java/com/spartan/ui/screens/TodayHero.kt, CheckInScreen.kt and ImportStatus.kt;
ui/components/Horizon.kt; ui/theme/Scene.kt and Theme.kt.
- Reuse the existing parts, tokens and strings. Put new words in strings files. Add no dependency.
- Keep the last import and "Import a newer export" at least as clear as they are now.
- Update TodayScreenTest and TokenContrastTest, and add a test for each of the four states.
- Run, one at a time: ./gradlew :app:assembleDebug, :app:testDebugUnitTest, :app:lintDebug
- Use only sample data or files from scripts/release-evidence/make_fixtures.py. Never run connected tests on a real
  phone. Never commit health data, credentials or build outputs.
- Do not push or merge. Show me the diff, the test results, and pictures of all four states in light and dark.
```

## Comparing the answers

Give each answer a score from 1 to 5 on: understood in five seconds, energy, honest about data, still kind on a bad
day, and possible to build. Take the best idea from each into [DESIGN_PLAN_NEXT.md](DESIGN_PLAN_NEXT.md) before any code
is written, so there is one plan.

# Spartan: accessibility

`TokenContrastTest` checks every pair of colors the Android app draws, in light, dark, both Calmer
themes and the night section of Today, each time the tests run: text at 4.5:1 and marks at 3:1 (WCAG 2.x
AA, tints composited over what they sit on). Change a color and the test tells you. The iOS app still has
the October 2026 palette; its audit is in this file's history before December 24, 2026.

## The main pairs

| Pair | Light | Dark | Calmer light | Calmer dark |
|---|---|---|---|---|
| Text on the page | 15.40 | 16.40 | 15.40 | 16.40 |
| Text on a block of rows | 14.23 | 14.22 | 14.23 | 14.22 |
| Quiet text on the page | 7.28 | 8.84 | 7.28 | 8.84 |
| Quiet text on a block of rows | 6.73 | 7.66 | 6.73 | 7.66 |
| Teal text on the page | 7.43 | 11.00 | 6.43 | 9.89 |
| Main button label | 7.81 | 7.65 | 6.76 | 8.50 |
| Second button label | 11.41 | 9.77 | 13.63 | 10.05 |
| Field and switch outline on the page | 3.85 | 5.90 | 3.85 | 5.90 |

The dot that means today is 4.33:1 on the light page and 3.55:1 on the usual band, 9.57:1 and 6.27:1 in the
dark. By day a white glow parts the sun from the sky: Green 3.07:1, Yellow 4.55:1, Red 6.04:1. Wallpaper
colors come from Android and are checked by eye.

## The contract

- **Color is never the only signal.** Recovery is its zone word and its number. Outside the usual is said in
  words, with its direction. A finished step has a filled check and says Completed. A finished day in the week
  has a check, an empty one has none.
- **A reading is one stop.** Today's picture is silent and the headline, zone, number, comparison and data day
  are spoken together. Each reading on Insights is one button that says its name, value, place and direction. A
  chart is one sentence: range of days, lowest, highest, latest and usual.
- **Rows are one stop** with their second line. A switch row is one switch. A closed section says that it is
  collapsed.
- **Targets are at least 48dp**, including the check on a step (48dp around a 28dp circle).
- **Text follows the system size** to 200% and wraps. No text sits in a box of fixed height and nothing is under
  13sp. Side by side parts stack when they no longer fit.
- One exception: the labels in the bottom bar grow to 1.3 times at most and step down until the word fits on
  one line, as system bars do, because a single word cannot wrap.
- **Titles are headings**, on pages, sections and sheets.
- **Motion stops** with Android's animation setting or the Calmer theme. The final state shows at once.
- **Time limits:** none. Undo stays until it is dismissed or the next change.

## TalkBack script

About ten minutes, before each release, on the release candidate. Turn TalkBack on and install fresh.

1. **First screen.** The picture is skipped. Hear the headline, what the app does, then three buttons, then the
   disclaimer.
2. **Explore a sample day.** On Today, hear the date ("opens your recent recovery"), Sample data, then the day in
   one stop: headline, zone and percent, comparison with your usual, data day. Then Why, then the first step.
3. **A step.** Open it. The sheet's title is a heading, the steps read in order, and the video says that it opens
   YouTube. Close it and land back on the step.
4. **Check a step off.** Hear its name, "Not completed" and checkbox. Double-tap and hear "Completed", then the
   new count without moving.
5. **Insights.** Hear the headline, then each reading as one button with its value, place and direction.
6. **One reading.** Hear the number, the comparison, the meaning, then the chart as one sentence.
7. **Progress.** Hear the headline, then the week as one stop that names the days with an action.
8. **You.** Each row says its name and how it stands. Turn Calmer theme on and off.
9. **Reminders.** Turn one on, open its clock and save a time. Hear the new time on the row.
10. **Privacy.** Open the delete question. Focus stays inside it. Cancel is reachable and nothing is deleted.
11. **Bottom bar.** Each tab says its name and whether it is selected.
12. **At 200% text**, repeat steps 2 to 5. Nothing is cut off or out of reach.

Record a pass or fail for each step with the exact build and device.

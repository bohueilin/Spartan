# Spartan — Visual & Video Guide

How Spartan looks, what to shoot, and exactly what to type into a video model to get assets that
match. Written to be executed by someone who is not a designer.

Everything here inherits three hard rules from `docs/AGENTS.md` and `docs/Spartan_Decisions.md`:

1. **No medical claims, ever.** Not in a voiceover, not in a caption, not in a chyron. Spartan gives
   wellness and fitness guidance. Never "diagnose", "treat", "cure", "fix your heart", "lower your
   blood pressure", "medical-grade".
2. **No fabricated data presented as real.** Any number in a screenshot or video is sample data and
   must be visibly labeled "Sample data", as the app labels every screen that shows it. Do not
   retouch a screenshot to show a nicer recovery score.
3. **No before/after bodies, no scales, no calorie counts, no shame.** This is a readiness product,
   not a weight-loss product. The research file `docs/research/HABIT_RETENTION_UX_2026.md` is
   explicit that loss-framing and streak-anxiety are what churn users.

---

## 1. The visual system

Take every color, size and typeface from [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md); the code is in `ui/theme/`.
`ios/SpartanApp/Sources/SpartanApp.swift` still carries the earlier look until the iOS redesign lands,
so use the Android values in every external asset.

### The look in one sentence
> The screen is the day: one sun over quiet teal hills, a plan that runs from morning to night, plain
> words, and nothing drawn that does not mean something.

### Anti-patterns (what makes it look generic)
- Purple/blue SaaS gradients, glassmorphism, floating 3D blobs
- Stock "fitness people smiling at a phone"
- Confetti, trophies, flames, streak counters — deliberately rejected by the product
- Fake dashboards with dense charts Spartan does not have
- Neon glow on everything; teal and the sun earn attention by being rare
- The landscape as wallpaper behind a list or a chart

---

## 2. Asset inventory (what to produce, exact specs)

### Already in the repo
`docs/assets/spartan-github.png` · `spartan-poster.png`. The July icon `play-icon-512.png` and
feature graphic `play-feature-graphic-1024x500.png` (the graphic made by
`render_feature_graphic.py`) are not for the store:
the icon predates the launcher icon, and the graphic is not sample data (rule 2) and uses the
earlier palette (§1).

### Still needed

| Asset | Spec | Where it goes |
|---|---|---|
| Play icon | 512×512 PNG that matches the launcher icon | Play listing |
| Feature graphic | 1024×500 PNG; any number labeled "Sample data" (rule 2); Android palette (§1) | Play listing |
| Phone screenshots: the shot list's seven, plus the optional eighth | 9:16 PNG from the candidate's QA copy (see the shot list) | Play listing, landing |
| App preview video | 1080×1920, ≤30s, H.264/HEVC | Play "promo video" (a YouTube URL, §6) |
| Landing hero loop | 1920×1080, 8–12s, silent, seamless loop, ≤3MB webm + mp4 | Website hero |
| Social launch card | 1200×630 | X / LinkedIn / OG image |
| Onboarding hero still | 1200×1200 | README, press kit |

App Store screenshots and previews come from the iOS app, not from this Android build:
`ios/docs/APP_STORE_LISTING.md` §8 plans its own screenshots; no App Store preview is planned yet.

### Screenshot shot list (in order, with captions)

Capture the candidate's QA copy on an emulator or a test device with no personal data, in sample
mode ("Explore a sample day"), as PLAY_STORE_LISTING's Console preparation requires. Use the
light theme for the store set (dark as an alternate). Play takes 16:9 or 9:16 (§6), and a
1080×2400 capture is 20:9, so pad each one to 9:16, bare or framed, as §5 step 4 does for video.
The captions are the marketing copy — the screenshot itself must be unretouched.

1. **Today**: the sun at 42% under the usual band, "An easier day" and the next step. Caption: *"What fits today?"*
2. **Today, further down**: the steps running into the night and the bedtime. Caption: *"One plan, morning to night."*
3. **A step**: its sheet with the steps and the video card. Caption: *"Every step says how, and why."*
4. **Insights**: every reading against one band. Caption: *"Your own usual, not a population average."*
5. **One reading**: its number, its week and what fits today. Caption: *"From a number to a next step."*
6. **Progress**: the last seven days and the goal. Caption: *"Your week at a glance."*
7. **WHOOP data**: what is in use and how to import. Caption: *"Always says where a number comes from."*
8. *(optional)* **Privacy**: export and delete. Caption: *"On your phone. Yours to delete."*

Capture command, naming that device so that no other attached device is used:

```bash
adb -s <serial> shell screencap -p /sdcard/s.png && adb -s <serial> pull /sdcard/s.png ./shot.png
adb -s <serial> shell rm /sdcard/s.png
```

Frame them in a device bezel for the store with any mockup tool, or keep them bare — bare
screenshots read as more confident. Either way, pad the result to 9:16.

---

## 3. Video strategy

Four videos, in priority order. Only the first is required to ship.

### V1 — App preview (store), 20–25s
The one that converts. Structure, one beat per screen, no voiceover (stores autoplay muted):

| Time | Beat | On screen |
|---|---|---|
| 0–3s | Hook | The sun rises to 42% against the usual band. Text: *"What fits today?"* |
| 3–8s | The answer | "An easier day"; "Why?" opens the readings behind it |
| 8–13s | The plan | The day scrolls from morning to night; one step is checked off |
| 13–18s | The how | A step's sheet opens: its steps, then the video card |
| 18–22s | Trust | "Sample data" and the Privacy page; text: *"On your phone. Yours to delete."* |
| 22–25s | Mark | The app icon on its deep teal `#084D44` |

**Make it from real screen recordings, not AI.** Store rules (Apple especially) require app previews
to be captured from the actual app. For Play, record the screenshots' QA copy on the same device;
an App Store preview comes from the iOS app:

```bash
# <width>x<height>: the size that adb -s <serial> shell wm size prints
adb -s <serial> shell screenrecord --size <width>x<height> --bit-rate 12000000 /sdcard/demo.mp4
# ...drive the app...
adb -s <serial> pull /sdcard/demo.mp4
```

Then cut with ffmpeg (see §5). AI video is for the *landing page*, not the store preview.

### V2 — Landing hero loop, 8–12s, silent, seamless
Abstract, generated. No UI, no people. This is where AI video earns its place. Prompts in §4.

### V3 — Feature micro-loops, 3–5s each, silent
One per landing-page section: the sun rising, a step checking off, the week filling in.
Screen-recorded and cropped, or re-created as Lottie/CSS if you want them under 100KB.

### V4 — Founder/《why》 video, 45–60s
Only if you want it. Talking head, no B-roll of gyms. The honest positioning — local-first, no
servers, no ads, rules you can read — is the story. Do not claim medical benefit.

---

## 4. Video generation prompts

For **Sora 2 / Veo 3 / Runway Gen-4 / Kling 2.x / Pika**. Each is self-contained: paste as-is.
Always append the negative list. Generate 3–4 takes per prompt and pick.

Shared **style suffix** (append to every prompt):

> Style: flat layered landscape illustration, calm and spacious, pale mint to warm peach sky, soft teal
> hills #0B5D4E fading into mist, one orange sun #C65210, fine grain, no text, no logos, no people, no
> UI elements, still camera, 24fps, slow deliberate motion, seamless loop.

Shared **negative prompt**:

> people, faces, hands, gym equipment, weights, food, pills, medical imagery, hospital, stethoscope,
> heartbeat EKG line, text, watermark, logo, UI, charts, purple, birds, lake, confetti,
> lens flare, fast cuts, shaky camera, stock footage look

---

**P1 — Hero loop: "first light"** *(primary landing hero)*
> Four lines of low teal hills, each paler and further away, small pines along the nearest. A single
> orange sun sits in the dip between two hills. Mist drifts slowly through the valleys and the sky warms
> and cools by a shade, like one breath. Nothing else moves. 10 seconds, seamless loop.

**P2 — Hero loop: "morning to night"**
> The same hills. The sky passes from pale mint and peach through dusk to deep teal night with a few
> stars, and back to morning. The hills never move. Slow and even, like a day remembered. 12 seconds,
> seamless loop.

**P3 — Texture loop: "mist"**
> Soft bands of pale teal mist crossing between two lines of hills, fine grain, no sun and no objects.
> Feels like waking up rested. 12 seconds, seamless loop.

**P4 — Section loop: "the line finds its shape"**
> A single teal line draws itself left to right across a pale page, gently rising and falling, with a
> wide paler band behind it. A small orange dot lands on the final point and rests. 5 seconds.

**P5 — Section loop: "the check"**
> A teal circle outline on a pale page. The circle fills with teal and a white checkmark strokes in with
> one confident motion, then rests. Tactile and quiet. 3 seconds.

**P6 — Social card motion: "the path"**
> A pale path winds from the foreground through teal hills toward a low orange sun. The camera glides
> forward a little and stops. Flat shapes, fine grain. 6 seconds.

**Audio** (if you add any): no music on store previews. For the landing loop, silence is stronger.
If you must, quiet morning air; no drums, no EDM.

### Image models (Midjourney / Flux / Ideogram) for stills

> flat layered landscape poster, four lines of soft teal hills fading into mist, small pines, one orange
> sun #C65210 in the valley, pale mint to peach sky, vast calm space above, fine grain, no people, no
> text --ar 16:9 --style raw

Swap `--ar 40:21` for the 1200×630 social card, `--ar 9:16` for phone wallpapers.

---

## 5. Production pipeline

Record the screenshots' QA copy on the same device, then cut locally. All ffmpeg, no editor
needed.

```bash
# 1. Record (stop with ctrl-C, max 3 min per clip; <width>x<height> as adb -s <serial> shell wm size prints)
adb -s <serial> shell screenrecord --size <width>x<height> --bit-rate 12000000 /sdcard/demo.mp4
adb -s <serial> pull /sdcard/demo.mp4 raw.mp4

# 2. Trim a beat (start 4.0s, length 5.0s)
ffmpeg -ss 4.0 -i raw.mp4 -t 5.0 -c:v libx264 -crf 18 -preset slow -an beat1.mp4

# 3. Concatenate beats
printf "file 'beat1.mp4'\nfile 'beat2.mp4'\n" > list.txt
ffmpeg -f concat -safe 0 -i list.txt -c copy preview.mp4

# 4. Store-safe encode (H.264, yuv420p, no audio track)
ffmpeg -i preview.mp4 -vf "scale=1080:1920:force_original_aspect_ratio=decrease,pad=1080:1920:(ow-iw)/2:(oh-ih)/2:color=0xF7FAF8" \
  -c:v libx264 -profile:v high -pix_fmt yuv420p -crf 20 -movflags +faststart -an app-preview.mp4

# 5. Landing loop: webm + mp4, tiny
ffmpeg -i hero.mp4 -c:v libvpx-vp9 -crf 34 -b:v 0 -an -movflags +faststart hero.webm
ffmpeg -i hero.mp4 -c:v libx264 -crf 24 -pix_fmt yuv420p -an -movflags +faststart hero.mp4

# 6. Poster frame for the <video> tag
ffmpeg -i hero.mp4 -vframes 1 -q:v 2 hero-poster.jpg
```

Embed the landing loop as: `<video autoplay muted loop playsinline poster="hero-poster.jpg">` —
`muted` + `playsinline` are required or mobile Safari will not autoplay. Always provide the poster
so the hero has something on first paint, and respect `prefers-reduced-motion` by pausing it.

---

## 6. Store listing requirements (quick reference)

**Google Play:** icon 512×512 PNG · feature graphic 1024×500 · 2–8 phone screenshots, 16:9 or 9:16,
min 320px, max 3840px · promo video is a **YouTube URL**, not an upload.

**App Store:** icon 1024×1024, no alpha, no rounded corners · screenshots for 6.9" and 6.5" · app
previews 15–30s, captured from the app, up to 3 per size.

**Health-category note:** both stores review health apps harder. The listing must not imply
diagnosis or treatment. Spartan's existing disclaimer line ("wellness and fitness guidance, not
medical advice") should appear in the listing description, not only in-app.

---

## 7. Ideas not built

- **Share card**: a finished day as a 1080×1080 image. It must carry "Sample data" when the numbers are.
- **App icon motion** for the store (Play supports an animated icon in some placements).

# Exercise Instructor — OLY Recovery & Workday Breaks

A workday micro-break coach tailored around **Olympic weightlifting** recovery and home equipment (**Stall Bars / Puolapuut**, pull-up bar, resistance bands, weights, foam roller, massage balls, and bodyweight).

Includes two clients sharing the same 36-exercise catalog and recovery engine:
- **Installable Web App (PWA) (`web/`)** — Hosted free on **GitHub Pages**. Installs directly to your Android home screen via Chrome with **no APK / unknown-sources required** (works on work-managed Android phones!) and also runs on your Mac laptop for desktop break notifications.
- **Native Android App (`app/`)** — Kotlin + Jetpack Compose sideloadable `.apk` built automatically by GitHub Actions (for personal Android devices or private Google Play Internal Testing).

---

## Quick Start: Install the Web App (PWA) on Android & Mac

1. **Enable GitHub Pages once** in your repo:
   - Go to **Settings → Pages** → under **Build and deployment**, set **Source** to **GitHub Actions**.
   - Re-run or wait for the **Deploy PWA to GitHub Pages** workflow under **Actions**.
2. **Open on your Android phone (Chrome):**
   - Visit `https://harripekonen.github.io/exercise_instructor/`
   - Tap the Chrome menu (**⋮**) → **Add to Home screen** / **Install app**.
   - Launches full-screen like a native app, works offline, keeps screen awake during breaks, plays audio/vibration cues, embeds YouTube demos, and stores local recorded clips offline in IndexedDB.
3. **Open on your Mac laptop while working:**
   - Open the same URL in Chrome/Safari, go to **Schedule → Enable Notifications**, and keep the tab open for desktop break notifications & chimes right at your desk (plus quick **Meeting Pause** and `.ics` calendar reminder export).

---

## Features (Iteration 1)

- **Olympic Weightlifting Recovery Engine:** Pre-seeded with your weekly schedule (**Mon 18:00–20:00**, **Wed 17:00–19:00**, **Sat 09:00–11:00**, fully editable in Settings) to automatically switch between:
  - **Pre-Lifting Prep** (Mon & Wed daytime — low-fatigue mobility & posture resets)
  - **Post-Lifting Recovery** (Tue & Thu — soft tissue release, Stall Bars decompression hangs, gentle blood flow)
  - **Active Desk-Antidote** (Fri — upper posture, bands & light activation while keeping legs fresh for Saturday morning lifting)
- **3-Second Daily Soreness Check-In:** Tap any sore regions (`Quads & Hips`, `Lower Back`, `Upper Back & Lats`, `Shoulders & Thoracic`, `Wrists & Forearms`, `Calves & Feet`) on the Today screen to immediately bias that day's breaks toward releasing them.
- **3–5 Min Paired Micro-Breaks:** Two complementary moves per break with countdown timer, audio chimes & vibration haptics, automatic halfway **Switch Sides** cues for unilateral moves, and one-tap **Swap Exercise** (including *"Standing / no-floor"* swaps).
- **Hybrid Video Demos:**
  - Curated 36-exercise library with setup notes, form cues, and one-tap **YouTube Demo** search.
  - Paste any YouTube URL / Shorts link (with optional start timestamp) to embed it natively inside the Break Player.
  - Record a quick clip with your phone camera or pick a local MP4 video to loop **100% offline** via Media3 ExoPlayer.
- **Smart Workday Notifications & Optional Calendar Check:**
  - Configurable workdays, hours, and break interval (default Mon–Fri, 08:30–16:30, every 75 min).
  - Notification buttons for **Start Now**, **Snooze 15m**, and **Skip**.
  - Opt-in local **Android Calendar** check (`CalendarContract`) automatically defers reminders until 2 minutes after your meeting finishes — 100% on-device.

---

## How to Build & Install the APK on Your Android Phone

Because builds run in **GitHub Actions**, you don't need to install Java or Android Studio on your Mac:

1. **Create a GitHub repository** (private or public) and push this folder:
   ```bash
   git add .
   git commit -m "Initial Exercise Instructor Android app (Iteration 1)"
   git remote add origin https://github.com/<your-username>/<your-repo>.git
   git push -u origin main
   ```
2. **Wait ~2–3 minutes** for the **Build Android APK** workflow under the **Actions** tab on GitHub to finish (it runs all unit tests and compiles `ExerciseInstructor-debug.apk`).
3. **Download on your Android phone:**
   - Open your GitHub repository in Chrome on your Android phone → **Actions** → tap the latest green **Build Android APK** run → download the **ExerciseInstructor-APK** artifact zip and extract `ExerciseInstructor-debug.apk`.
   - *(Tip: Pushing a version tag like `git tag v1.0.0 && git push origin v1.0.0` also creates a GitHub Release with `ExerciseInstructor-debug.apk` directly downloadable with one tap, no zip extraction needed!)*
4. **Install (Sideload):**
   - Tap `ExerciseInstructor-debug.apk` on your phone.
   - If prompted once, enable **Install unknown apps** for your browser/Files app, then tap **Install**.

---

## First-Launch Verification Checklist

1. Open **Schedule** tab → tap **Send Test Notification** → verify **Start Now**, **Snooze 15m**, and **Skip** work from your notification shade.
2. *(Optional)* Toggle **Calendar Meeting Check** on, grant local calendar permission, and select your synced work calendar(s).
3. On **Today**, tap a sore body region (e.g., *Quads & Hips*) and verify the upcoming paired micro-break updates automatically.
4. Tap **Start Break** to test the countdown timer, halfway left/right chime, **Swap Exercise**, and attaching either a YouTube URL or a quick recorded clip.

---

## Roadmap — Iteration 2 (Planned)

- **Google Sheets OLY Training Log Sync:** Connects to your weightlifting spreadsheet (e.g., *Harjoitus 19*) via the `TrainingLoadProvider` interface already built into `domain/TrainingLoadProvider.kt` to parse Finnish lift names (`Tempaus`, `Kyykky rinnalle`, `Ylöstyöntö saksiin`, `Kulmasoutu`, `Pystysoutu`, `Käsipainopunnerrus`), detect `85–95%` CNS intensity peaks, and automatically suggest next-day recovery priorities.

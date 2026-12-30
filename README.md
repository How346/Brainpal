# BrainPulse v2 — Short-Video Counter & Daily Limits

A standalone Native Android app (`com.brainpulse.app`) built with Kotlin & Jetpack Compose.

## What Changed in v2
1. **Detection & Counting Accuracy Overhaul (`ScrollTrackerService.kt`)**:
   - **Non-starving throttled evaluation**: Prevents rapid content-change events (progress bars, live captions, audio marquees) from blocking the detector during playback.
   - **Geometric right-edge column check**: Verifies vertically aligned action icons on the right edge instead of fragile view IDs alone, preventing Home-feed false positives on Instagram, Facebook, YouTube, and Snapchat.
   - **Normalized video identity & similarity matching**: Strips volatile numbers, likes, views, timestamps, and boilerplate labels so liking a video or updating counts never triggers duplicate increments.
   - **Accurate comments/share sheet guard**: Fixes the bug where Facebook/Instagram comment button IDs froze counting permanently.
   - **Screen-off listener**: Immediately pauses the live scroll timer and hides the floating pill when the screen locks.
   - **Built-in Detection Diagnostics & Sensitivity (`Strict` / `Balanced` / `Responsive`)**: Inspect live detection logs and fine-tune swipe thresholds right inside the app, plus manual `-1/+1` adjustments per platform.
2. **Editorial Neutral Dark UI**:
   - Replaces neon gradients and glowing borders with a restrained graphite palette (`#0D0E11` canvas, `#15171C` surfaces, `#262A33` hairline borders, `#F2F3F5` alabaster primary actions).
   - Minimal precision tick-dial meter with understated line-art brain glyph and tabular numerals.
   - Clean persistent 4-tab bottom navigation bar (`Today`, `Limits`, `Compare`, `Insights`).
   - Matte obsidian floating counter pill with subtle hairline rim and quick expand controls.

## Build via GitHub Actions
1. Push all 26 files (including `.github/workflows/build.yml`) to your BrainPulse GitHub repository.
2. Open **Actions** -> **Build BrainPulse v2 APK**.
3. Download **`BrainPulse-v2-debug-apk`** from **Artifacts** and install on Android.

# BrainPulse v3 — Short-Video Counter & Feed Limits

Standalone Android app (`com.brainpulse.app`) built with Kotlin & Jetpack Compose.

## What Was Fixed & Improved in v3
1. **Reliable "Close feed" Across All 4 Apps (`ScrollTrackerService.kt` + `BrainBreakOverlay.kt` + `BrainIslandOverlay.kt`)**:
   - Fixed the focus-stealing overlay race where `dismiss()` ran a 140ms fade animation while `GLOBAL_ACTION_BACK` was fired immediately into the overlay window instead of Instagram/YouTube/Facebook/Snapchat.
   - Added synchronous `dismissImmediate()` / `hideImmediate()` before closing, followed by a 3-stage `forceCloseShortFeed()` flow:
     1. Taps the target app's own safe tab (**Home** on Instagram/YouTube/Facebook, **Chat/Camera** on Snapchat) so DMs stay open.
     2. Verifies after 380ms and sends `GLOBAL_ACTION_BACK` if still in a short feed.
     3. Verifies after another 420ms and falls back to `GLOBAL_ACTION_HOME` if the app still refuses to leave the feed.
2. **True Minimalist Tonal UI (`MainActivity.kt`)**:
   - Open typographic hero inspired by Apple Screen Time & Things 3 (no boxed-card borders, no neon glows, no demo simulate sliders on Home).
   - Proportional multi-platform bar, clean segmented pickers, and tap-any-platform control sheet.

## Build via GitHub Actions
1. Replace files in your BrainPulse repository with all 24 files from `BrainPulse-Android-Project-v3.zip`.
2. Open **Actions** -> **Build BrainPulse v3 APK**.
3. Download **`BrainPulse-v3-debug-apk`** from **Artifacts** and install.

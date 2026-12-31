# BrainPulse v4 — Instant Short-Video Blocker & Counter

Standalone Native Android app (`com.brainpulse.app`) built with Kotlin & Jetpack Compose.

## What Was Fixed in v4
1. **Zero-Delay Instant Block Screen**:
   - `notificationTimeout="0"` for instant Accessibility event delivery.
   - Intercepts taps (`TYPE_VIEW_CLICKED`) directly on Reels, Shorts, and Spotlight tabs/cards so the block screen appears in **0ms** before the video even starts.
   - Synchronous fast-path window scan when blocking is active (bypasses the 180-420ms tracking debounce completely).
   - Synchronous opaque `WindowManager.addView` (`alpha = 1f`, `PixelFormat.OPAQUE`) with zero fade-in lag and `isCurrentlyShowing()` anti-flicker guard.
   - Immediately blocks on the exact moment your daily limit is reached.
2. **Overlay & Logic Glitch Fixes**:
   - Fixed a bug where disabling **Tracking** on a platform accidentally prevented **Block feed today** from working.
   - Automatically dismisses the block overlay when switching to Home/another app or turning off the screen so it can never get stuck.
   - Faster 3-stage `forceCloseShortFeed()` (40ms -> 260ms -> 300ms) that releases the exit guard immediately once the feed closes so re-tapping Reels blocks instantly again.

## Build via GitHub Actions
1. Replace files in your BrainPulse repository with all 24 files from `BrainPulse-Android-Project-v4.zip`.
2. Open **Actions** -> **Build BrainPulse v4 APK**.
3. Download **`BrainPulse-v4-debug-apk`** from **Artifacts** and install.

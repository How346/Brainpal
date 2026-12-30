# BrainPulse — BrainPal-Style Reels, Shorts & Spotlight Counter + Dynamic Island

A standalone Native Android app (`com.brainpulse.app`) built with Kotlin, Jetpack Compose, and custom Vector SVG artwork — completely separate from FocusGuard.

## Features
- **Real-Time 4-Platform Short-Video Counter**: Accurately counts every **Instagram Reel**, **YouTube Short**, **Facebook Reel**, and **Snapchat Spotlight** (with off-screen pager filtering, comments-sheet pause, and 25-video LRU anti-double-count).
- **Live Degrading Brain Visual**: Starts as a glowing healthy brain, cracks as your count climbs, overheats with smoke wisps, and shatters if you doomscroll past your limit — plus an interactive **Preview Decay** slider (`0 -> 220`).
- **Auto-Appearing Dynamic Island**: Pops in automatically whenever you enter Reels, Shorts, Facebook Reels, or Spotlight showing live count, scroll timer, and a draining Brain Health ring — tap to expand **Exit Reels** or **Block Feed**.
- **Smart Reel Blocks (100% Free)**: Cap your daily reel count or block short feeds per-platform while keeping DMs and normal app features usable, plus **Dopamine Breaks** every 10/15/25/40 reels.
- **Scroll Battles**: Challenge friends via offline shareable WhatsApp Battle Codes (`BP1:...`) or compete against built-in daily challengers — **lower count wins!**
- **Custom Vector SVGs**: Custom adaptive brain launcher icon, platform vector SVGs, streak flame, and battle swords.

## Build via GitHub Actions
1. Create a NEW GitHub repository (separate from FocusGuard) and upload all extracted files including `.github/workflows/build.yml`.
2. Open the **Actions** tab and run **Build BrainPulse APK**.
3. Download `BrainPulse-debug-apk` from **Artifacts** and install on your phone.
4. Enable **Accessibility** and **Dynamic Island Overlay** from the top setup cards.

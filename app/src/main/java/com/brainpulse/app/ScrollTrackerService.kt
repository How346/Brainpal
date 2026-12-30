package com.brainpulse.app

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.ArrayDeque

class ScrollTrackerService : AccessibilityService() {

    companion object {
        @Volatile
        var isServiceRunning: Boolean = false
    }

    private lateinit var prefs: PrefsManager
    private lateinit var island: BrainIslandOverlay
    private lateinit var breakOverlay: BrainBreakOverlay
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeAppPackage: String = ""
    private var activePlatform: ShortPlatform? = null
    private var currentlyInShortFeed: Boolean = false

    private var lastCountTimeMs: Long = 0L
    private var lastBlockTimeMs: Long = 0L
    private var lastExitFeedTimeMs: Long = 0L
    private var lastFullScreenScrollMs: Long = 0L
    private var scrollBurstDeltaY: Int = 0
    private var lastPagerIndex: Int = -1
    private var pendingPagerAdvance: Boolean = false

    private var lastCountedFingerprint: String = ""
    private val recentFingerprints = ArrayDeque<String>()

    private val evaluateRunnable = Runnable { evaluateWindow() }

    private val scrollTickerRunnable = object : Runnable {
        override fun run() {
            if (currentlyInShortFeed && !MainActivity.isForeground) {
                val sec = prefs.addScrollSeconds(1)
                if (prefs.dynamicIslandEnabled) {
                    island.updateLiveTimer(sec)
                }
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceRunning = true
        prefs = PrefsManager(this)
        initOverlays()
    }

    private fun initOverlays() {
        if (!::island.isInitialized) {
            island = BrainIslandOverlay(
                context = this,
                onExitFeedRequested = { performGlobalAction(GLOBAL_ACTION_BACK) },
                onBlockPlatformRequested = {
                    activePlatform?.let { prefs.setPlatformBlocked(it, true) }
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            )
        }
        if (!::breakOverlay.isInitialized) {
            breakOverlay = BrainBreakOverlay(this) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        mainHandler.removeCallbacks(evaluateRunnable)
        mainHandler.removeCallbacks(scrollTickerRunnable)
        if (::island.isInitialized) island.hide()
        if (::breakOverlay.isInitialized) breakOverlay.dismiss()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!::prefs.isInitialized) prefs = PrefsManager(this)
        initOverlays()

        val pkg = event.packageName?.toString() ?: return

        // Ignore our own overlay window events; only reset when MainActivity is foreground
        if (pkg == this.packageName) {
            if (MainActivity.isForeground) {
                exitShortFeedIfActive()
                breakOverlay.dismiss()
            }
            return
        }

        if (pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true)
        ) {
            return
        }

        val platform = ShortPlatform.fromPackage(pkg)
        if (platform == null || !prefs.isPlatformTracked(platform)) {
            exitShortFeedIfActive()
            return
        }

        if (activePlatform != platform) {
            exitShortFeedIfActive()
            activePlatform = platform
        }
        activeAppPackage = pkg

        val now = System.currentTimeMillis()

        // Track full-screen vertical pager swipes
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            val dm = resources.displayMetrics
            val source = event.source
            var isMainVerticalPager = false

            if (source != null) {
                val r = Rect()
                source.getBoundsInScreen(r)
                isMainVerticalPager =
                    r.height() > dm.heightPixels * 0.50f &&
                    r.width() > dm.widthPixels * 0.65f
            } else {
                val dy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    kotlin.math.abs(event.scrollDeltaY)
                } else {
                    0
                }
                if (dy > dm.heightPixels * 0.08f || (event.fromIndex >= 0 && event.toIndex >= 0)) {
                    isMainVerticalPager = true
                }
            }

            if (isMainVerticalPager) {
                if (now - lastFullScreenScrollMs > 900L) scrollBurstDeltaY = 0
                lastFullScreenScrollMs = now
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    scrollBurstDeltaY += kotlin.math.abs(event.scrollDeltaY)
                }
                val idx = if (event.toIndex >= 0) event.toIndex else event.fromIndex
                if (idx >= 0 && idx != lastPagerIndex) {
                    if (lastPagerIndex != -1 && idx > lastPagerIndex) {
                        pendingPagerAdvance = true
                    }
                    lastPagerIndex = idx
                }
            }
        }

        mainHandler.removeCallbacks(evaluateRunnable)
        val delayMs = when {
            !currentlyInShortFeed -> 140L
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED -> 250L
            else -> 230L
        }
        mainHandler.postDelayed(evaluateRunnable, delayMs)
    }

    private fun findTargetAppRoot(targetPkg: String): AccessibilityNodeInfo? {
        try {
            val allWindows = windows
            if (allWindows != null) {
                for (win in allWindows) {
                    if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val r = win.root
                        if (r != null && r.packageName?.toString() == targetPkg) {
                            return r
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        val active = rootInActiveWindow
        return if (active?.packageName?.toString() == targetPkg) active else null
    }

    private fun evaluateWindow() {
        if (MainActivity.isForeground) {
            exitShortFeedIfActive()
            return
        }
        val platform = activePlatform ?: return
        val root = findTargetAppRoot(activeAppPackage) ?: return
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        val scan = when (platform) {
            ShortPlatform.INSTAGRAM -> scanInstagramReels(root, screenW, screenH)
            ShortPlatform.YOUTUBE -> scanYouTubeShorts(root, screenW, screenH)
            ShortPlatform.FACEBOOK -> scanFacebookReels(root, screenW, screenH)
            ShortPlatform.SNAPCHAT -> scanSnapchatSpotlight(root, screenW, screenH)
        }

        if (scan.isOverlaySheetOpen && currentlyInShortFeed) {
            pendingPagerAdvance = false
            scrollBurstDeltaY = 0
            return
        }

        if (!scan.isShortFeed) {
            exitShortFeedIfActive()
            return
        }

        val now = System.currentTimeMillis()
        val limit = prefs.dailyLimit
        val totalToday = prefs.getTodayTotal()
        val isLimitReached = limit > 0 && totalToday >= limit && prefs.autoBlockAtLimit
        val isAllDay = prefs.blockAllDay || prefs.isPlatformBlocked(platform)

        if (isAllDay || isLimitReached) {
            exitShortFeedIfActive(hideIsland = true)
            if (now - lastBlockTimeMs > 1400L) {
                lastBlockTimeMs = now
                prefs.incrementBlockedAttempts()
                breakOverlay.showLimitLocked(
                    platformName = platform.displayName,
                    todayCount = totalToday,
                    dailyLimit = limit,
                    brainHealth = prefs.computeBrainHealth(totalToday),
                    isAllDayBlock = isAllDay,
                    onTurnOffAllDay = if (isAllDay) {
                        {
                            prefs.blockAllDay = false
                            prefs.setPlatformBlocked(platform, false)
                        }
                    } else {
                        null
                    }
                )
            }
            return
        }

        // Tracking Mode: Auto-appear Dynamic Island + 1-to-1 Count
        val justEntered = !currentlyInShortFeed
        if (justEntered) {
            currentlyInShortFeed = true
            mainHandler.removeCallbacks(scrollTickerRunnable)
            mainHandler.postDelayed(scrollTickerRunnable, 1000L)
        }

        val fp = scan.fingerprint
        val hasFp = fp.isNotEmpty()
        val isUnseenFp = hasFp && fp != lastCountedFingerprint && !recentFingerprints.contains(fp)
        val recentSwipe = (now - lastFullScreenScrollMs) < 2800L
        val largeSwipe = scrollBurstDeltaY > (screenH * 0.18f).toInt()

        val shouldIncrement = when {
            justEntered -> {
                val quickReturnSame = hasFp && fp == lastCountedFingerprint && (now - lastExitFeedTimeMs < 15000L)
                !quickReturnSame
            }
            isUnseenFp && (recentSwipe || (lastCountedFingerprint.isNotEmpty() && now - lastCountTimeMs > 1400L)) -> true
            !hasFp && (pendingPagerAdvance || largeSwipe) && (now - lastCountTimeMs > 1050L) -> true
            hasFp && pendingPagerAdvance && fp != lastCountedFingerprint && (now - lastCountTimeMs > 950L) -> true
            else -> false
        }

        if (shouldIncrement) {
            lastCountTimeMs = now
            pendingPagerAdvance = false
            scrollBurstDeltaY = 0
            if (hasFp) {
                lastCountedFingerprint = fp
                rememberFingerprint(fp)
            }
            val pCount = prefs.incrementCount(platform)
            val newTotal = prefs.getTodayTotal()
            val health = prefs.computeBrainHealth(newTotal)
            val sec = prefs.getTodayScrollSeconds()

            if (prefs.dynamicIslandEnabled) {
                island.showLiveCounter(
                    feedLabel = platform.feedLabel,
                    platformCount = pCount,
                    totalCount = newTotal,
                    dailyLimit = limit,
                    brainHealth = health,
                    scrollSeconds = sec,
                    accentHex = platform.accentHex,
                    animateIncrement = true
                )
            }

            // Dopamine Break Nudge every N reels (if enabled)
            val breakStep = prefs.breakEveryNReels
            if (breakStep > 0 && newTotal > 0 && newTotal % breakStep == 0 && (limit == 0 || newTotal < limit)) {
                breakOverlay.showScrollBreak(
                    todayCount = newTotal,
                    brainHealth = health,
                    onStopScrolling = {
                        exitShortFeedIfActive(hideIsland = true)
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    },
                    onContinueScrolling = { }
                )
            }
        } else {
            if (hasFp && lastCountedFingerprint.isEmpty()) {
                lastCountedFingerprint = fp
                rememberFingerprint(fp)
            }
            if (justEntered && prefs.dynamicIslandEnabled) {
                val pCount = prefs.getTodayCount(platform)
                val newTotal = prefs.getTodayTotal()
                island.showLiveCounter(
                    feedLabel = platform.feedLabel,
                    platformCount = pCount,
                    totalCount = newTotal,
                    dailyLimit = limit,
                    brainHealth = prefs.computeBrainHealth(newTotal),
                    scrollSeconds = prefs.getTodayScrollSeconds(),
                    accentHex = platform.accentHex,
                    animateIncrement = false
                )
            }
        }
    }

    private fun rememberFingerprint(fp: String) {
        if (recentFingerprints.contains(fp)) return
        recentFingerprints.addLast(fp)
        while (recentFingerprints.size > 25) recentFingerprints.removeFirst()
    }

    private fun exitShortFeedIfActive(hideIsland: Boolean = true) {
        if (currentlyInShortFeed) {
            currentlyInShortFeed = false
            lastExitFeedTimeMs = System.currentTimeMillis()
            lastPagerIndex = -1
            pendingPagerAdvance = false
            scrollBurstDeltaY = 0
            mainHandler.removeCallbacks(scrollTickerRunnable)
            if (hideIsland && ::island.isInitialized) island.hide()
        }
    }

    private data class ScanResult(
        val isShortFeed: Boolean,
        val isOverlaySheetOpen: Boolean,
        val fingerprint: String
    )

    private fun isCenterOnScreen(rect: Rect, screenW: Int, screenH: Int): Boolean {
        if (rect.width() <= 0 || rect.height() <= 0) return false
        val cx = (rect.left + rect.right) / 2
        val cy = (rect.top + rect.bottom) / 2
        return cx in 0..screenW && cy in 0..screenH
    }

    private fun isCompletelyOffScreen(rect: Rect, screenW: Int, screenH: Int): Boolean {
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return rect.right < -20 || rect.left > screenW + 20 || rect.bottom < -20 || rect.top > screenH + 20
    }

    private fun scanInstagramReels(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundId = false
        var tabSelected = false
        var rightActions = 0
        var overlayOpen = false
        var author = ""
        var audio = ""
        var caption = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 650) {
            val node = queue.removeFirst()
            visited++
            node.getBoundsInScreen(rect)
            if (visited > 1 && isCompletelyOffScreen(rect, screenW, screenH)) continue

            val onScreen = node.isVisibleToUser && isCenterOnScreen(rect, screenW, screenH)
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString()?.trim() ?: ""
            val text = node.text?.toString()?.trim() ?: ""
            val cls = node.className?.toString() ?: ""

            if (onScreen) {
                if (cls.contains("EditText", true) || id.contains("comment_composer", true) || id.contains("bottom_sheet", true)) {
                    overlayOpen = true
                }
                if (id.contains("clips_viewer_view_pager", true) ||
                    id.contains("clips_viewer_video_layout", true) ||
                    id.contains("clips_video_container", true) ||
                    id.contains("clips_swipe_refresh_container", true) ||
                    id.contains("clips_ufi_component", true) ||
                    id.contains("reel_viewer", true)
                ) {
                    foundId = true
                }
                if (rect.top > screenH * 0.84f &&
                    (desc.equals("Reels", true) || text.equals("Reels", true)) && node.isSelected
                ) {
                    tabSelected = true
                }
                val onRight = rect.left > screenW * 0.68f && rect.top > screenH * 0.25f && rect.bottom < screenH * 0.93f
                if (onRight && (desc.equals("Like", true) || desc.equals("Unlike", true) ||
                        desc.contains("Comment", true) || desc.contains("Send", true) ||
                        desc.contains("Share", true) || desc.contains("Audio", true) || desc.contains("More", true))
                ) {
                    rightActions++
                }
                val inLower = rect.top > screenH * 0.52f && rect.bottom < screenH * 0.94f && rect.left < screenW * 0.82f
                if (inLower) {
                    if (author.isEmpty()) {
                        if (id.contains("clips_author_username", true) && text.isNotBlank()) author = text.take(28)
                        else if (desc.contains("Reel by", true)) author = desc.take(32)
                        else if (desc.startsWith("Profile picture of", true)) author = desc.take(32)
                    }
                    if (audio.isEmpty() && (desc.contains("Audio", true) || text.contains("Original audio", true))) {
                        audio = (if (desc.isNotEmpty()) desc else text).take(28)
                    }
                    if (caption.isEmpty() && text.length >= 5 && !text.equals("Follow", true) && !text.equals("Following", true)) {
                        caption = text.take(28)
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        val fp = listOf(author, audio, caption).filter { it.isNotEmpty() }.joinToString("|")
        return ScanResult(foundId || tabSelected || rightActions >= 3, overlayOpen, fp)
    }

    private fun scanYouTubeShorts(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundId = false
        var tabSelected = false
        var regularPlayer = false
        var rightActions = 0
        var overlayOpen = false
        var handle = ""
        var title = ""
        var sound = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 650) {
            val node = queue.removeFirst()
            visited++
            node.getBoundsInScreen(rect)
            if (visited > 1 && isCompletelyOffScreen(rect, screenW, screenH)) continue

            val onScreen = node.isVisibleToUser && isCenterOnScreen(rect, screenW, screenH)
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString()?.trim() ?: ""
            val text = node.text?.toString()?.trim() ?: ""
            val cls = node.className?.toString() ?: ""

            if (onScreen) {
                if (cls.contains("EditText", true) || id.contains("engagement_panel", true) || id.contains("comment_composer", true)) {
                    overlayOpen = true
                }
                if (id.contains("reel_player_page_container", true) ||
                    id.contains("reel_watch_fragment_root", true) ||
                    id.contains("reel_recycler", true) ||
                    id.contains("reel_progress_bar", true) ||
                    id.contains("shorts_player_view", true) ||
                    id.contains("reel_pivot_button", true) ||
                    id.contains("reel_dyn_", true)
                ) {
                    foundId = true
                }
                if (id.contains("watch_while_time_bar", true) || id.contains("next_gen_watch_layout", true)) {
                    regularPlayer = true
                }
                if (rect.top > screenH * 0.84f &&
                    (desc.equals("Shorts", true) || text.equals("Shorts", true)) && node.isSelected
                ) {
                    tabSelected = true
                }
                val onRight = rect.left > screenW * 0.68f && rect.top > screenH * 0.20f && rect.bottom < screenH * 0.93f
                if (onRight) {
                    if (desc.contains("Dislike", true) || desc.contains("Remix", true) ||
                        text.equals("Remix", true) || desc.contains("comment", true) ||
                        desc.contains("Share", true) || desc.contains("like this video", true) || desc.contains("Sound", true)
                    ) {
                        rightActions++
                    }
                    if (sound.isEmpty() && (desc.contains("Sound", true) || desc.contains("Audio", true))) sound = desc.take(26)
                }
                val inLower = rect.top > screenH * 0.52f && rect.bottom < screenH * 0.93f && rect.left < screenW * 0.80f
                if (inLower) {
                    if (handle.isEmpty()) {
                        if (text.startsWith("@") && text.length > 2) handle = text.take(28)
                        else if (desc.startsWith("Subscribe to ", true)) handle = desc.removePrefix("Subscribe to ").take(28)
                        else if (desc.startsWith("Go to channel ", true)) handle = desc.removePrefix("Go to channel ").take(28)
                    }
                    if (title.isEmpty() && text.length >= 5 && !text.startsWith("@") &&
                        !text.equals("Subscribe", true) && !text.equals("Subscribed", true) && !text.equals("Shorts", true)
                    ) {
                        title = text.take(30)
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        val isShorts = (foundId || tabSelected || rightActions >= 2) &&
            !(regularPlayer && !foundId && !tabSelected && rightActions < 2)
        val fp = listOf(handle, title, sound).filter { it.isNotEmpty() }.joinToString("|")
        return ScanResult(isShorts, overlayOpen, fp)
    }

    private fun scanFacebookReels(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundId = false
        var hasReelsHeader = false
        var rightActions = 0
        var overlayOpen = false
        var creator = ""
        var caption = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 650) {
            val node = queue.removeFirst()
            visited++
            node.getBoundsInScreen(rect)
            if (visited > 1 && isCompletelyOffScreen(rect, screenW, screenH)) continue

            val onScreen = node.isVisibleToUser && isCenterOnScreen(rect, screenW, screenH)
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString()?.trim() ?: ""
            val text = node.text?.toString()?.trim() ?: ""
            val cls = node.className?.toString() ?: ""

            if (onScreen) {
                if (cls.contains("EditText", true) || id.contains("comment", true) && rect.top > screenH * 0.45f) {
                    overlayOpen = true
                }
                if (id.contains("fb_shorts", true) ||
                    id.contains("reels_viewer", true) ||
                    id.contains("short_form_video", true) ||
                    id.contains("reels_overlay", true)
                ) {
                    foundId = true
                }
                if (rect.top < screenH * 0.16f && (text.equals("Reels", true) || desc.equals("Reels", true))) {
                    hasReelsHeader = true
                }
                val onRight = rect.left > screenW * 0.70f && rect.top > screenH * 0.30f && rect.bottom < screenH * 0.92f
                if (onRight && (desc.contains("Like", true) || desc.contains("Comment", true) ||
                        desc.contains("Share", true) || desc.contains("Send", true) || desc.contains("More", true))
                ) {
                    rightActions++
                }
                val inLower = rect.top > screenH * 0.56f && rect.bottom < screenH * 0.93f && rect.left < screenW * 0.78f
                if (inLower && text.length >= 4 && !text.equals("Follow", true) && !text.equals("Original audio", true)) {
                    if (creator.isEmpty()) creator = text.take(28)
                    else if (caption.isEmpty()) caption = text.take(28)
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        val fp = listOf(creator, caption).filter { it.isNotEmpty() }.joinToString("|")
        return ScanResult(foundId || (hasReelsHeader && rightActions >= 2) || rightActions >= 3, overlayOpen, fp)
    }

    private fun scanSnapchatSpotlight(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundSpotlightId = false
        var spotlightTabSelected = false
        var isCameraOrChat = false
        var rightActions = 0
        var overlayOpen = false
        var creator = ""
        var caption = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 650) {
            val node = queue.removeFirst()
            visited++
            node.getBoundsInScreen(rect)
            if (visited > 1 && isCompletelyOffScreen(rect, screenW, screenH)) continue

            val onScreen = node.isVisibleToUser && isCenterOnScreen(rect, screenW, screenH)
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString()?.trim() ?: ""
            val text = node.text?.toString()?.trim() ?: ""
            val cls = node.className?.toString() ?: ""

            if (onScreen) {
                if (id.contains("camera_capture_button", true) || id.contains("chat_input_text_field", true)) {
                    isCameraOrChat = true
                }
                if (cls.contains("EditText", true)) {
                    overlayOpen = true
                }
                if (id.contains("spotlight", true) ||
                    id.contains("opera_view_pager", true) ||
                    id.contains("spotlight_chrome", true) ||
                    id.contains("spotlight_action", true)
                ) {
                    foundSpotlightId = true
                }
                if (rect.top > screenH * 0.84f &&
                    (desc.contains("Spotlight", true) || text.equals("Spotlight", true)) && node.isSelected
                ) {
                    spotlightTabSelected = true
                }
                val onRight = rect.left > screenW * 0.70f && rect.top > screenH * 0.30f && rect.bottom < screenH * 0.90f
                if (onRight && (desc.contains("Favorite", true) || desc.contains("Like", true) ||
                        desc.contains("Share", true) || desc.contains("Send", true) ||
                        desc.contains("Comment", true) || desc.contains("Remix", true) ||
                        desc.contains("Sound", true) || desc.contains("Bookmark", true))
                ) {
                    rightActions++
                }
                val inLower = rect.top > screenH * 0.56f && rect.bottom < screenH * 0.90f && rect.left < screenW * 0.78f
                if (inLower && text.length >= 3 && !text.equals("Subscribe", true) && !text.equals("Spotlight", true)) {
                    if (creator.isEmpty()) creator = text.take(28)
                    else if (caption.isEmpty()) caption = text.take(28)
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        val isSpotlight = !isCameraOrChat && (foundSpotlightId || spotlightTabSelected || rightActions >= 3)
        val fp = listOf(creator, caption).filter { it.isNotEmpty() }.joinToString("|")
        return ScanResult(isSpotlight, overlayOpen, fp)
    }

    override fun onInterrupt() {
        isServiceRunning = false
        mainHandler.removeCallbacks(evaluateRunnable)
        mainHandler.removeCallbacks(scrollTickerRunnable)
        if (::island.isInitialized) island.hide()
        if (::breakOverlay.isInitialized) breakOverlay.dismiss()
    }
}

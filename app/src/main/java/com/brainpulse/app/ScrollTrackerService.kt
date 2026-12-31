package com.brainpulse.app

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class ScrollTrackerService : AccessibilityService() {

    companion object {
        @Volatile
        var isServiceRunning: Boolean = false

        @Volatile
        var currentActiveFeed: String = "Idle"

        private val logLock = Any()
        private val diagnosticEntries = ArrayDeque<String>()

        fun recordDiag(message: String) {
            val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            synchronized(logLock) {
                diagnosticEntries.addFirst("$ts  $message")
                while (diagnosticEntries.size > 14) diagnosticEntries.removeLast()
            }
        }

        fun getDiagLogs(): List<String> {
            synchronized(logLock) {
                return diagnosticEntries.toList()
            }
        }

        fun clearDiagLogs() {
            synchronized(logLock) {
                diagnosticEntries.clear()
            }
        }
    }

    private lateinit var prefs: PrefsManager
    private lateinit var island: BrainIslandOverlay
    private lateinit var breakOverlay: BrainBreakOverlay
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeAppPackage: String = ""
    private var activePlatform: ShortPlatform? = null
    private var currentlyInShortFeed: Boolean = false
    private var consecutiveMisses: Int = 0
    private var consecutiveHits: Int = 0

    // Non-starving throttle + instant block check throttle + close cooldown
    private var evalScheduled: Boolean = false
    private var lastEvalCompletedMs: Long = 0L
    private var lastFastBlockScanMs: Long = 0L
    private var exitSuppressUntilMs: Long = 0L

    private var lastCountTimeMs: Long = 0L
    private var lastBlockIncrementMs: Long = 0L
    private var lastExitFeedTimeMs: Long = 0L

    // Scroll burst & pager tracking
    private var lastPagerScrollMs: Long = 0L
    private var lastScrollEventTimeMs: Long = 0L
    private var burstScrollDeltaY: Int = 0
    private var lastPagerIndex: Int = -1
    private var pendingForwardAdvance: Boolean = false
    private var pendingSwipeConfirm: Boolean = false

    // Stable video identity tracking
    private var lastCountedId: String = ""
    private var lastCountedPlatform: ShortPlatform? = null
    private val recentIds = ArrayDeque<String>()

    private var screenReceiverRegistered = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                if (::breakOverlay.isInitialized) breakOverlay.dismissImmediate()
                if (::island.isInitialized) island.hideImmediate()
                exitShortFeedIfActive(hideIsland = false, reason = "screen off")
            }
        }
    }

    private val evaluateRunnable = Runnable {
        evalScheduled = false
        lastEvalCompletedMs = System.currentTimeMillis()
        try {
            evaluateWindow()
        } catch (_: Exception) {
        }
    }

    private val scrollTickerRunnable = object : Runnable {
        override fun run() {
            if (currentlyInShortFeed && !MainActivity.isForeground) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                val interactive = pm?.isInteractive ?: true
                if (!interactive) {
                    if (::breakOverlay.isInitialized) breakOverlay.dismissImmediate()
                    exitShortFeedIfActive(hideIsland = true, reason = "non-interactive")
                    return
                }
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
        registerScreenReceiver()
        recordDiag("Service connected")
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        try {
            registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun initOverlays() {
        if (!::island.isInitialized) {
            island = BrainIslandOverlay(
                context = this,
                onExitFeedRequested = { forceCloseShortFeed(activePlatform, activeAppPackage) },
                onBlockPlatformRequested = {
                    val p = activePlatform
                    val pkg = activeAppPackage
                    p?.let { prefs.setPlatformBlocked(it, true) }
                    forceCloseShortFeed(p, pkg)
                }
            )
        }
        if (!::breakOverlay.isInitialized) {
            breakOverlay = BrainBreakOverlay(this) {
                forceCloseShortFeed(activePlatform, activeAppPackage)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        currentActiveFeed = "Idle"
        mainHandler.removeCallbacksAndMessages(null)
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenReceiverRegistered = false
        }
        if (::island.isInitialized) island.hideImmediate()
        if (::breakOverlay.isInitialized) breakOverlay.dismissImmediate()
        recordDiag("Service stopped")
    }

    private fun isPlatformAllDayBlocked(platform: ShortPlatform): Boolean {
        return prefs.blockAllDay || prefs.isPlatformBlocked(platform)
    }

    private fun isDailyLimitBlocking(): Boolean {
        val limit = prefs.dailyLimit
        return limit > 0 && prefs.autoBlockAtLimit && prefs.getTodayTotal() >= limit
    }

    private fun shouldBlockPlatformNow(platform: ShortPlatform): Boolean {
        return isPlatformAllDayBlocked(platform) || isDailyLimitBlocking()
    }

    private fun triggerBlockOverlayNow(platform: ShortPlatform, isAllDay: Boolean, sourceTag: String) {
        val now = System.currentTimeMillis()
        // Never rebuild/flicker if already covering the screen
        if (breakOverlay.isCurrentlyShowing()) return

        // Cancel any pending evaluation and hide Dynamic Island synchronously first
        mainHandler.removeCallbacks(evaluateRunnable)
        evalScheduled = false
        if (::island.isInitialized) island.hideImmediate()
        exitShortFeedIfActive(hideIsland = false, reason = "blocked ($sourceTag)")

        if (now - lastBlockIncrementMs > 1200L) {
            lastBlockIncrementMs = now
            prefs.incrementBlockedAttempts()
        }
        val totalToday = prefs.getTodayTotal()
        recordDiag("${platform.shortCode} instant block ($sourceTag)")

        breakOverlay.showLimitLocked(
            platformName = platform.displayName,
            todayCount = totalToday,
            dailyLimit = prefs.dailyLimit,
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

    // =========================================================================
    // FAST 3-STAGE FEED CLOSER (releases suppress immediately once closed!)
    // =========================================================================
    private fun forceCloseShortFeed(platform: ShortPlatform?, targetPkg: String) {
        val now = System.currentTimeMillis()
        // Short guard only while our automated close sequence runs
        exitSuppressUntilMs = now + 1300L

        if (::breakOverlay.isInitialized) breakOverlay.dismissImmediate()
        if (::island.isInitialized) island.hideImmediate()
        exitShortFeedIfActive(hideIsland = false, reason = "close requested")

        // Stage 1 (+40ms): Tap app's safe tab (Home/Chat) OR send Back
        mainHandler.postDelayed({
            val clickedSafeTab = if (platform != null && targetPkg.isNotEmpty()) {
                tryClickSafeExitTab(platform, targetPkg)
            } else {
                false
            }
            if (clickedSafeTab) {
                recordDiag("Close 1: safe tab (${platform?.shortCode})")
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK)
                recordDiag("Close 1: Back")
            }

            // Stage 2 (+260ms): Verify exit; if already exited, release guard immediately!
            mainHandler.postDelayed({
                if (!isStillInsideShortFeed(platform, targetPkg)) {
                    exitSuppressUntilMs = System.currentTimeMillis() + 180L
                    recordDiag("Closed (stage 1)")
                    return@postDelayed
                }
                performGlobalAction(GLOBAL_ACTION_BACK)
                recordDiag("Close 2: Back")

                // Stage 3 (+300ms): Guaranteed Home fallback
                mainHandler.postDelayed({
                    if (!isStillInsideShortFeed(platform, targetPkg)) {
                        exitSuppressUntilMs = System.currentTimeMillis() + 180L
                        recordDiag("Closed (stage 2)")
                        return@postDelayed
                    }
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    exitSuppressUntilMs = System.currentTimeMillis() + 250L
                    recordDiag("Close 3: Home fallback")
                }, 300L)
            }, 260L)
        }, 40L)
    }

    private fun isStillInsideShortFeed(platform: ShortPlatform?, targetPkg: String): Boolean {
        if (platform == null || targetPkg.isEmpty()) return false
        val root = findTargetAppRoot(targetPkg) ?: return false
        val dm = resources.displayMetrics
        val scan = when (platform) {
            ShortPlatform.INSTAGRAM -> scanInstagramReels(root, dm.widthPixels, dm.heightPixels)
            ShortPlatform.YOUTUBE -> scanYouTubeShorts(root, dm.widthPixels, dm.heightPixels)
            ShortPlatform.FACEBOOK -> scanFacebookReels(root, dm.widthPixels, dm.heightPixels)
            ShortPlatform.SNAPCHAT -> scanSnapchatSpotlight(root, dm.widthPixels, dm.heightPixels)
        }
        return scan.isShortFeed
    }

    private fun tryClickSafeExitTab(platform: ShortPlatform, targetPkg: String): Boolean {
        val root = findTargetAppRoot(targetPkg) ?: return false
        val dm = resources.displayMetrics
        val screenH = dm.heightPixels
        val rect = Rect()

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0

        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            node.getBoundsInScreen(rect)
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString()?.trim() ?: ""
            val text = node.text?.toString()?.trim() ?: ""

            val inBottomBar = rect.top > screenH * 0.84f && rect.height() > 0 && node.isVisibleToUser
            val inTopBack = rect.bottom < screenH * 0.16f && rect.left < dm.widthPixels * 0.25f && node.isVisibleToUser

            val isTargetExitNode = when (platform) {
                ShortPlatform.INSTAGRAM -> (inBottomBar && (id.contains("feed_tab", true) || desc.equals("Home", true) || text.equals("Home", true))) ||
                    (inTopBack && (desc.contains("Back", true) || desc.contains("Navigate up", true)))
                ShortPlatform.YOUTUBE -> (inBottomBar && (desc.equals("Home", true) || text.equals("Home", true))) ||
                    (inTopBack && (desc.contains("Navigate up", true) || desc.contains("Back", true)))
                ShortPlatform.FACEBOOK -> (inBottomBar && (desc.equals("Home", true) || desc.contains("News Feed", true))) ||
                    (inTopBack && (desc.contains("Back", true) || desc.contains("Close", true)))
                ShortPlatform.SNAPCHAT -> inBottomBar && (desc.equals("Chat", true) || text.equals("Chat", true) || desc.equals("Camera", true))
            }

            if (isTargetExitNode && !node.isSelected) {
                var clickableNode: AccessibilityNodeInfo? = node
                var hops = 0
                while (clickableNode != null && !clickableNode.isClickable && hops < 4) {
                    clickableNode = clickableNode.parent
                    hops++
                }
                if (clickableNode != null && clickableNode.isClickable) {
                    if (clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    // =========================================================================
    // ZERO-DELAY CLICK INTERCEPTOR (Catches tapping Reels / Shorts / Spotlight tab!)
    // =========================================================================
    private fun isClickOpeningShortFeed(event: AccessibilityEvent, platform: ShortPlatform): Boolean {
        val evDesc = event.contentDescription?.toString()?.trim() ?: ""
        val evText = event.text.joinToString(" ").trim()
        if (matchesShortFeedTriggerLabel(platform, "", evDesc, evText)) {
            return true
        }
        var node: AccessibilityNodeInfo? = try { event.source } catch (_: Exception) { null }
        var hops = 0
        while (node != null && hops < 3) {
            val id = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString()?.trim() ?: ""
            val text = node.text?.toString()?.trim() ?: ""
            if (matchesShortFeedTriggerLabel(platform, id, desc, text)) {
                return true
            }
            node = try { node.parent } catch (_: Exception) { null }
            hops++
        }
        return false
    }

    private fun matchesShortFeedTriggerLabel(
        platform: ShortPlatform,
        id: String,
        desc: String,
        text: String
    ): Boolean {
        return when (platform) {
            ShortPlatform.INSTAGRAM -> id.contains("clips_tab", true) ||
                desc.equals("Reels", true) ||
                text.equals("Reels", true) ||
                desc.startsWith("Reel by", true)
            ShortPlatform.YOUTUBE -> id.contains("reel_item", true) ||
                id.contains("shorts_lockup", true) ||
                desc.equals("Shorts", true) ||
                text.equals("Shorts", true) ||
                desc.contains(" - play Short", true)
            ShortPlatform.FACEBOOK -> id.contains("reels_tab", true) ||
                id.contains("fb_shorts", true) ||
                desc.equals("Reels", true) ||
                text.equals("Reels", true)
            ShortPlatform.SNAPCHAT -> id.contains("spotlight_tab", true) ||
                id.contains("ngs_spotlight", true) ||
                desc.equals("Spotlight", true) ||
                text.equals("Spotlight", true)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!::prefs.isInitialized) prefs = PrefsManager(this)
        initOverlays()

        val pkg = event.packageName?.toString() ?: return

        if (pkg == this.packageName) {
            if (MainActivity.isForeground) {
                exitShortFeedIfActive(hideIsland = true, reason = "app foreground")
                breakOverlay.dismissImmediate()
            }
            return
        }

        if (pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", true) ||
            pkg.contains("keyboard", true) ||
            pkg.contains("honeyboard", true)
        ) {
            return
        }

        val platform = ShortPlatform.fromPackage(pkg)

        // If user switched to Home launcher or another unrelated app, immediately clear ANY overlay!
        if (platform == null) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                breakOverlay.dismissImmediate()
                exitShortFeedIfActive(hideIsland = true, reason = "left to $pkg")
            }
            return
        }

        val isTracked = prefs.isPlatformTracked(platform)
        val isAllDayBlocked = isPlatformAllDayBlocked(platform)
        val isBlockedNow = isAllDayBlocked || isDailyLimitBlocking()

        // Allow through if EITHER tracking OR blocking is enabled for this platform
        if (!isTracked && !isBlockedNow) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                breakOverlay.dismissImmediate()
                exitShortFeedIfActive(hideIsland = true, reason = "untracked ${platform.shortCode}")
            }
            return
        }

        val now = System.currentTimeMillis()
        if (now < exitSuppressUntilMs) {
            return
        }

        if (activePlatform != platform) {
            breakOverlay.dismissImmediate()
            exitShortFeedIfActive(hideIsland = true, reason = "switch to ${platform.shortCode}")
            activePlatform = platform
            lastPagerIndex = -1
            consecutiveHits = 0
            consecutiveMisses = 0
        }
        activeAppPackage = pkg

        // =====================================================================
        // ZERO-DELAY INSTANT BLOCK FAST-PATH
        // When blocking is active, NEVER wait for 180-420ms debounce!
        // =====================================================================
        if (isBlockedNow) {
            if (breakOverlay.isCurrentlyShowing()) return

            // 1. Intercept tap on Reels / Shorts / Spotlight tab immediately (0ms!)
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
                isClickOpeningShortFeed(event, platform)
            ) {
                triggerBlockOverlayNow(platform, isAllDayBlocked, "tap")
                return
            }

            // 2. Synchronous immediate scan on window/content/scroll events (light 35ms CPU guard)
            if (now - lastFastBlockScanMs >= 35L) {
                lastFastBlockScanMs = now
                val root = findTargetAppRoot(pkg)
                if (root != null) {
                    val dm = resources.displayMetrics
                    val scan = scanForPlatform(platform, root, dm.widthPixels, dm.heightPixels)
                    if (scan.isShortFeed) {
                        triggerBlockOverlayNow(platform, isAllDayBlocked, "instant")
                        return
                    }
                }
            }
            // Also schedule one quick follow-up check in 70ms in case the tab view inflates right after click
            scheduleEval(throttleMs = 70L, forceReset = false)
            return
        }

        // =====================================================================
        // NORMAL TRACKING MODE (Dynamic Island + Accurate 1-to-1 Counting)
        // =====================================================================
        val dm = resources.displayMetrics

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            var isVerticalFullScreen = false
            var dy = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dy = abs(event.scrollDeltaY)
                val dx = abs(event.scrollDeltaX)
                if (dx > dy && dx > dm.widthPixels * 0.08f) {
                    scheduleEval(throttleMs = 240L, forceReset = false)
                    return
                }
            }

            val src = try { event.source } catch (_: Exception) { null }
            if (src != null) {
                val r = Rect()
                try {
                    src.getBoundsInScreen(r)
                    val tallEnough = r.height() >= dm.heightPixels * 0.56f
                    val wideEnough = r.width() >= dm.widthPixels * 0.72f
                    val clsName = src.className?.toString() ?: ""
                    val viewId = src.viewIdResourceName ?: ""
                    val isListLike = clsName.contains("RecyclerView", true) ||
                        clsName.contains("ViewPager", true) ||
                        clsName.contains("ScrollView", true) ||
                        clsName.contains("ListView", true) ||
                        viewId.contains("pager", true) ||
                        viewId.contains("recycler", true) ||
                        viewId.contains("clips", true) ||
                        viewId.contains("reel", true) ||
                        viewId.contains("spotlight", true) ||
                        viewId.contains("opera", true)
                    isVerticalFullScreen = tallEnough && wideEnough && (isListLike || dy > 0)
                } catch (_: Exception) {
                }
            } else {
                if (dy > dm.heightPixels * 0.07f || (event.fromIndex >= 0 && event.toIndex >= 0 && event.itemCount > 1)) {
                    isVerticalFullScreen = true
                }
            }

            if (isVerticalFullScreen) {
                if (now - lastScrollEventTimeMs > 750L) {
                    burstScrollDeltaY = 0
                }
                lastScrollEventTimeMs = now
                lastPagerScrollMs = now
                burstScrollDeltaY += dy

                val toIdx = event.toIndex
                val fromIdx = event.fromIndex
                val candidateIdx = when {
                    toIdx >= 0 && fromIdx >= 0 && toIdx == fromIdx -> toIdx
                    toIdx >= 0 -> toIdx
                    else -> fromIdx
                }
                if (candidateIdx >= 0 && event.itemCount != 1) {
                    if (lastPagerIndex != -1 && candidateIdx != lastPagerIndex) {
                        if (candidateIdx > lastPagerIndex) {
                            pendingForwardAdvance = true
                        }
                        pendingSwipeConfirm = true
                        recordDiag("${platform.shortCode} pager $lastPagerIndex->$candidateIdx")
                    }
                    lastPagerIndex = candidateIdx
                } else {
                    val threshold = (dm.heightPixels * prefs.sensitivity.swipeRatioThreshold).toInt()
                    if (burstScrollDeltaY >= threshold) {
                        pendingSwipeConfirm = true
                    }
                }

                scheduleEval(throttleMs = 280L, forceReset = true)
                return
            }
        }

        val desiredDelay = when {
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> 140L
            !currentlyInShortFeed -> 200L
            else -> 380L
        }
        scheduleEval(throttleMs = desiredDelay, forceReset = false)
    }

    private fun scheduleEval(throttleMs: Long, forceReset: Boolean) {
        if (forceReset) {
            mainHandler.removeCallbacks(evaluateRunnable)
            evalScheduled = true
            mainHandler.postDelayed(evaluateRunnable, throttleMs)
            return
        }
        if (evalScheduled) return
        val elapsed = System.currentTimeMillis() - lastEvalCompletedMs
        val delay = (throttleMs - elapsed).coerceAtLeast(50L)
        evalScheduled = true
        mainHandler.postDelayed(evaluateRunnable, delay)
    }

    private fun findTargetAppRoot(targetPkg: String): AccessibilityNodeInfo? {
        try {
            val allWindows = windows
            if (allWindows != null) {
                for (win in allWindows) {
                    if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION && win.isFocused) {
                        val r = win.root
                        if (r != null && r.packageName?.toString() == targetPkg) return r
                    }
                }
                for (win in allWindows) {
                    if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val r = win.root
                        if (r != null && r.packageName?.toString() == targetPkg) return r
                    }
                }
            }
        } catch (_: Exception) {
        }
        val active = try { rootInActiveWindow } catch (_: Exception) { null }
        return if (active?.packageName?.toString() == targetPkg) active else null
    }

    private fun scanForPlatform(
        platform: ShortPlatform,
        root: AccessibilityNodeInfo,
        screenW: Int,
        screenH: Int
    ): ScanResult {
        return when (platform) {
            ShortPlatform.INSTAGRAM -> scanInstagramReels(root, screenW, screenH)
            ShortPlatform.YOUTUBE -> scanYouTubeShorts(root, screenW, screenH)
            ShortPlatform.FACEBOOK -> scanFacebookReels(root, screenW, screenH)
            ShortPlatform.SNAPCHAT -> scanSnapchatSpotlight(root, screenW, screenH)
        }
    }

    private fun evaluateWindow() {
        val now = System.currentTimeMillis()
        if (now < exitSuppressUntilMs) return
        if (MainActivity.isForeground) {
            exitShortFeedIfActive(hideIsland = true, reason = "foreground")
            return
        }
        val platform = activePlatform ?: return
        val root = findTargetAppRoot(activeAppPackage) ?: return
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        val scan = scanForPlatform(platform, root, screenW, screenH)

        if (scan.isOverlaySheetOpen && currentlyInShortFeed) {
            pendingForwardAdvance = false
            pendingSwipeConfirm = false
            burstScrollDeltaY = 0
            return
        }

        if (!scan.isShortFeed) {
            consecutiveHits = 0
            consecutiveMisses++
            if (!currentlyInShortFeed || consecutiveMisses >= 2) {
                exitShortFeedIfActive(hideIsland = true, reason = "feed closed (${platform.shortCode})")
            }
            return
        }

        consecutiveMisses = 0
        consecutiveHits++

        val limit = prefs.dailyLimit
        val isAllDay = isPlatformAllDayBlocked(platform)
        val isLimitReached = isDailyLimitBlocking()

        if (isAllDay || isLimitReached) {
            triggerBlockOverlayNow(platform, isAllDay, if (isAllDay) "all-day" else "limit")
            return
        }

        val justEntered = !currentlyInShortFeed
        if (justEntered) {
            if (!scan.strongConfidence && consecutiveHits < 2) {
                scheduleEval(throttleMs = 160L, forceReset = false)
                return
            }
            currentlyInShortFeed = true
            currentActiveFeed = "${platform.displayName} ${platform.feedLabel}"
            mainHandler.removeCallbacks(scrollTickerRunnable)
            mainHandler.postDelayed(scrollTickerRunnable, 1000L)
            recordDiag("${platform.shortCode} entered")
        }

        val sens = prefs.sensitivity
        val fp = scan.stableId
        val hasStrongFp = fp.length >= 4
        val similarToLast = hasStrongFp && lastCountedId.isNotEmpty() && lastCountedPlatform == platform &&
            areIdentitiesSimilar(fp, lastCountedId)
        val alreadySeenRecently = hasStrongFp && recentIds.any { areIdentitiesSimilar(fp, it) }

        val recentSwipe = (now - lastPagerScrollMs) < 3200L
        val dwellOk = (now - lastCountTimeMs) >= sens.minDwellMs
        val swipeThresholdPx = (screenH * sens.swipeRatioThreshold).toInt()
        val bigVerticalSwipe = burstScrollDeltaY >= swipeThresholdPx

        val shouldIncrement: Boolean
        val reason: String

        when {
            justEntered -> {
                val quickReturnSame = hasStrongFp &&
                    lastCountedPlatform == platform &&
                    similarToLast &&
                    (now - lastExitFeedTimeMs < 20_000L)
                shouldIncrement = !quickReturnSame
                reason = if (shouldIncrement) "entry" else "same video"
            }
            dwellOk && pendingForwardAdvance && !similarToLast && !alreadySeenRecently -> {
                shouldIncrement = true
                reason = "pager forward"
            }
            dwellOk && hasStrongFp && !similarToLast && !alreadySeenRecently && (recentSwipe || pendingSwipeConfirm) -> {
                shouldIncrement = true
                reason = "swipe+new id"
            }
            dwellOk && !hasStrongFp && (pendingForwardAdvance || bigVerticalSwipe) -> {
                shouldIncrement = true
                reason = "swipe"
            }
            dwellOk && hasStrongFp && scan.hasAuthorToken && !similarToLast && !alreadySeenRecently && (now - lastCountTimeMs >= 2600L) -> {
                shouldIncrement = true
                reason = "new author"
            }
            else -> {
                shouldIncrement = false
                reason = ""
            }
        }

        if (shouldIncrement) {
            lastCountTimeMs = now
            pendingForwardAdvance = false
            pendingSwipeConfirm = false
            burstScrollDeltaY = 0
            if (hasStrongFp) {
                lastCountedId = fp
                lastCountedPlatform = platform
                rememberId(fp)
            }
            val pCount = prefs.incrementCount(platform)
            val newTotal = prefs.getTodayTotal()
            val health = prefs.computeBrainHealth(newTotal)
            val sec = prefs.getTodayScrollSeconds()

            recordDiag("${platform.shortCode} +1 ($reason) -> $pCount")

            // Immediately block the exact instant the daily limit is reached (zero delay!)
            if (limit > 0 && newTotal >= limit && prefs.autoBlockAtLimit) {
                triggerBlockOverlayNow(platform, isAllDay = false, sourceTag = "cap hit")
                return
            }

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

            val breakStep = prefs.breakEveryNReels
            if (breakStep > 0 && newTotal > 0 && newTotal % breakStep == 0) {
                val targetPkgCopy = activeAppPackage
                island.hideImmediate()
                breakOverlay.showScrollBreak(
                    todayCount = newTotal,
                    brainHealth = health,
                    onStopScrolling = {
                        forceCloseShortFeed(platform, targetPkgCopy)
                    },
                    onContinueScrolling = {
                        if (currentlyInShortFeed && prefs.dynamicIslandEnabled) {
                            island.showLiveCounter(
                                feedLabel = platform.feedLabel,
                                platformCount = prefs.getTodayCount(platform),
                                totalCount = prefs.getTodayTotal(),
                                dailyLimit = prefs.dailyLimit,
                                brainHealth = prefs.computeBrainHealth(),
                                scrollSeconds = prefs.getTodayScrollSeconds(),
                                accentHex = platform.accentHex,
                                animateIncrement = false
                            )
                        }
                    }
                )
            }
        } else {
            if (hasStrongFp && lastCountedId.isEmpty()) {
                lastCountedId = fp
                lastCountedPlatform = platform
                rememberId(fp)
            }
            if (pendingSwipeConfirm && similarToLast) {
                pendingSwipeConfirm = false
                pendingForwardAdvance = false
                burstScrollDeltaY = 0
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

    private fun normalizeIdentityToken(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw.lowercase(Locale.US)
        s = s.removePrefix("reel by ")
            .removePrefix("video by ")
            .removePrefix("profile picture of ")
            .removePrefix("subscribe to ")
            .removePrefix("go to channel ")
            .removePrefix("original audio - ")
            .removePrefix("audio by ")
        s = s.replace(Regex("\\b\\d+[.,]?\\d*[kmb]?\\b"), " ")
        s = s.replace(Regex("[^a-z@\\s]"), " ")
        s = s.replace(Regex("\\b(likes?|comments?|shares?|views?|followers?|following|follow|subscribe|subscribed|sponsored|more|see|less|ago|hours?|mins?|minutes?|days?|weeks?|original|audio|sound|remix|send|save|saved|like this video|along with|other people|view all|add a|write a|reply|tap|mute|unmute|shorts|reels|spotlight|promoted)\\b"), " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        return if (s.length >= 3) s.take(40) else ""
    }

    private fun areIdentitiesSimilar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        if (a.contains(b) || b.contains(a)) return true
        val tokA = a.split(" ").filter { it.length >= 2 }.toSet()
        val tokB = b.split(" ").filter { it.length >= 2 }.toSet()
        if (tokA.isEmpty() || tokB.isEmpty()) return false
        val intersection = tokA.intersect(tokB).size
        val minSize = minOf(tokA.size, tokB.size)
        return intersection.toFloat() / minSize.toFloat() >= 0.60f
    }

    private fun rememberId(id: String) {
        if (recentIds.any { areIdentitiesSimilar(id, it) }) return
        recentIds.addLast(id)
        while (recentIds.size > 12) recentIds.removeFirst()
    }

    private fun exitShortFeedIfActive(hideIsland: Boolean = true, reason: String = "") {
        if (currentlyInShortFeed) {
            currentlyInShortFeed = false
            currentActiveFeed = "Idle"
            lastExitFeedTimeMs = System.currentTimeMillis()
            lastPagerIndex = -1
            pendingForwardAdvance = false
            pendingSwipeConfirm = false
            burstScrollDeltaY = 0
            consecutiveHits = 0
            consecutiveMisses = 0
            mainHandler.removeCallbacks(scrollTickerRunnable)
            if (hideIsland && ::island.isInitialized) island.hide()
            if (reason.isNotEmpty()) recordDiag("Exit: $reason")
        }
    }

    private fun countVerticallyAlignedRightActions(actionRects: List<Rect>, screenW: Int): Int {
        if (actionRects.size < 2) return actionRects.size
        val toleranceX = (screenW * 0.11f).toInt()
        var bestColumnCount = 1
        for (i in actionRects.indices) {
            val refX = actionRects[i].centerX()
            val yPoints = mutableListOf<Int>()
            for (j in actionRects.indices) {
                if (abs(actionRects[j].centerX() - refX) <= toleranceX) {
                    val cy = actionRects[j].centerY()
                    if (yPoints.none { abs(it - cy) < 38 }) yPoints.add(cy)
                }
            }
            if (yPoints.size > bestColumnCount) bestColumnCount = yPoints.size
        }
        return bestColumnCount
    }

    private data class ScanResult(
        val isShortFeed: Boolean,
        val strongConfidence: Boolean,
        val isOverlaySheetOpen: Boolean,
        val stableId: String,
        val hasAuthorToken: Boolean
    )

    private fun isCenterOnScreen(rect: Rect, screenW: Int, screenH: Int): Boolean {
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return rect.centerX() in 0..screenW && rect.centerY() in 0..screenH
    }

    private fun isCompletelyOffScreen(rect: Rect, screenW: Int, screenH: Int): Boolean {
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return rect.right < -24 || rect.left > screenW + 24 || rect.bottom < -24 || rect.top > screenH + 24
    }

    private fun isCommentsOrShareSheetVisible(
        cls: String,
        id: String,
        text: String,
        rect: Rect,
        screenW: Int,
        screenH: Int
    ): Boolean {
        if (cls.contains("EditText", true) && rect.width() > screenW * 0.45f && rect.top > screenH * 0.40f) {
            return true
        }
        val isHeaderBand = rect.top in (screenH * 0.08f).toInt()..(screenH * 0.62f).toInt()
        val isCenterHeader = rect.centerX() in (screenW * 0.25f).toInt()..(screenW * 0.75f).toInt()
        if (isHeaderBand && isCenterHeader) {
            if (text.equals("Comments", true) ||
                text.equals("Replies", true) ||
                text.equals("Share to", true) ||
                text.equals("Send to", true)
            ) {
                return true
            }
        }
        if ((id.contains("comment_composer", true) || id.contains("engagement_panel_wrapper", true)) &&
            rect.width() > screenW * 0.6f && rect.height() > screenH * 0.22f
        ) {
            return true
        }
        return false
    }

    private fun scanInstagramReels(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundPlayerId = false
        var reelsTabSelected = false
        var hasHomeStoriesRow = false
        var overlayOpen = false
        val rightActionRects = mutableListOf<Rect>()

        var author = ""
        var audio = ""
        var caption = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 720) {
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) overlayOpen = true

                if (rect.top < screenH * 0.26f &&
                    (text.equals("Your story", true) || desc.contains("Your story", true) || id.contains("reel_tray", true))
                ) {
                    hasHomeStoriesRow = true
                }

                if (id.contains("clips_viewer_view_pager", true) ||
                    id.contains("clips_viewer_video_layout", true) ||
                    id.contains("clips_video_container", true) ||
                    id.contains("clips_swipe_refresh_container", true) ||
                    id.contains("clips_ufi_component", true) ||
                    id.contains("clips_author_username", true) ||
                    id.contains("reel_viewer_root", true)
                ) {
                    foundPlayerId = true
                }

                if (rect.top > screenH * 0.84f &&
                    (desc.equals("Reels", true) || text.equals("Reels", true)) && node.isSelected
                ) {
                    reelsTabSelected = true
                }

                val onRight = rect.left > screenW * 0.72f && rect.top > screenH * 0.28f && rect.bottom < screenH * 0.93f
                if (onRight && (desc.equals("Like", true) || desc.equals("Unlike", true) ||
                        desc.contains("Comment", true) || desc.contains("Send", true) ||
                        desc.contains("Share", true) || desc.contains("Audio", true) ||
                        desc.contains("More", true) || desc.contains("Repost", true))
                ) {
                    rightActionRects.add(Rect(rect))
                }

                val inLower = rect.top > screenH * 0.56f && rect.bottom < screenH * 0.94f && rect.left < screenW * 0.78f
                if (inLower) {
                    if (author.isEmpty()) {
                        if (id.contains("clips_author_username", true) && text.isNotBlank()) author = normalizeIdentityToken(text)
                        else if (desc.startsWith("Reel by", true) || desc.startsWith("Profile picture of", true)) author = normalizeIdentityToken(desc)
                    }
                    if (audio.isEmpty() && (desc.contains("Audio", true) || text.contains("Original audio", true))) {
                        audio = normalizeIdentityToken(if (desc.isNotEmpty()) desc else text)
                    }
                    if (caption.isEmpty() && text.length >= 6) {
                        val cleaned = normalizeIdentityToken(text)
                        if (cleaned.isNotEmpty() && cleaned != author) caption = cleaned
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }

        val verticalRightCount = countVerticallyAlignedRightActions(rightActionRects, screenW)
        val isReels = !hasHomeStoriesRow && (foundPlayerId || reelsTabSelected || verticalRightCount >= 3)
        val strong = foundPlayerId || (reelsTabSelected && verticalRightCount >= 2) || verticalRightCount >= 4
        val fp = listOf(author, caption, audio).filter { it.isNotEmpty() }.joinToString(" ")
        return ScanResult(isReels, strong, overlayOpen, fp, author.isNotEmpty())
    }

    private fun scanYouTubeShorts(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundPlayerId = false
        var shortsTabSelected = false
        var regularPlayer = false
        var homeChipBar = false
        var overlayOpen = false
        val rightActionRects = mutableListOf<Rect>()

        var handle = ""
        var title = ""
        var sound = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 720) {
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) overlayOpen = true

                if (id.contains("reel_player_page_container", true) ||
                    id.contains("reel_watch_fragment_root", true) ||
                    id.contains("reel_recycler", true) ||
                    id.contains("reel_progress_bar", true) ||
                    id.contains("shorts_player_view", true) ||
                    id.contains("reel_pivot_button", true) ||
                    id.contains("reel_dyn_", true) ||
                    id.contains("reel_main_title", true)
                ) {
                    foundPlayerId = true
                }

                if (id.contains("watch_while_time_bar", true) || id.contains("next_gen_watch_layout", true)) {
                    regularPlayer = true
                }
                if (rect.top < screenH * 0.22f && id.contains("chip_cloud", true)) {
                    homeChipBar = true
                }
                if (rect.top > screenH * 0.84f &&
                    (desc.equals("Shorts", true) || text.equals("Shorts", true)) && node.isSelected
                ) {
                    shortsTabSelected = true
                }

                val onRight = rect.left > screenW * 0.72f && rect.top > screenH * 0.22f && rect.bottom < screenH * 0.93f
                if (onRight && (desc.contains("Dislike", true) || desc.contains("Remix", true) ||
                        text.equals("Remix", true) || desc.contains("comment", true) ||
                        desc.contains("Share", true) || desc.contains("like this video", true) ||
                        desc.contains("Sound", true))
                ) {
                    rightActionRects.add(Rect(rect))
                }
                if (onRight && sound.isEmpty() && (desc.contains("Sound", true) || desc.contains("Audio", true))) {
                    sound = normalizeIdentityToken(desc)
                }

                val inLower = rect.top > screenH * 0.56f && rect.bottom < screenH * 0.93f && rect.left < screenW * 0.80f
                if (inLower) {
                    if (handle.isEmpty()) {
                        if (text.startsWith("@") && text.length > 2) handle = normalizeIdentityToken(text)
                        else if (desc.startsWith("Subscribe to ", true) || desc.startsWith("Go to channel ", true)) handle = normalizeIdentityToken(desc)
                    }
                    if (title.isEmpty() && text.length >= 6 && !text.startsWith("@")) {
                        val cleaned = normalizeIdentityToken(text)
                        if (cleaned.isNotEmpty() && cleaned != handle) title = cleaned
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }

        val verticalRightCount = countVerticallyAlignedRightActions(rightActionRects, screenW)
        val isShorts = (foundPlayerId || shortsTabSelected || verticalRightCount >= 3) &&
            !(regularPlayer && !foundPlayerId && !shortsTabSelected && verticalRightCount < 3) &&
            !(homeChipBar && !foundPlayerId && !shortsTabSelected)
        val strong = foundPlayerId || (shortsTabSelected && verticalRightCount >= 2) || verticalRightCount >= 4
        val fp = listOf(handle, title, sound).filter { it.isNotEmpty() }.joinToString(" ")
        return ScanResult(isShorts, strong, overlayOpen, fp, handle.isNotEmpty())
    }

    private fun scanFacebookReels(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundPlayerId = false
        var hasReelsHeader = false
        var hasHomeComposer = false
        var overlayOpen = false
        val rightActionRects = mutableListOf<Rect>()

        var creator = ""
        var caption = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 720) {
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) overlayOpen = true

                if (rect.top < screenH * 0.35f && (text.contains("on your mind", true) || desc.contains("Create post", true))) {
                    hasHomeComposer = true
                }

                if (id.contains("fb_shorts", true) ||
                    id.contains("reels_viewer", true) ||
                    id.contains("short_form_video", true) ||
                    id.contains("reels_overlay", true) ||
                    id.contains("reels_tab_container", true)
                ) {
                    foundPlayerId = true
                }

                if (rect.top < screenH * 0.16f && (text.equals("Reels", true) || desc.equals("Reels", true))) {
                    hasReelsHeader = true
                }

                val onRight = rect.left > screenW * 0.72f && rect.top > screenH * 0.30f && rect.bottom < screenH * 0.92f
                if (onRight && (desc.contains("Like", true) || desc.contains("Comment", true) ||
                        desc.contains("Share", true) || desc.contains("Send", true) ||
                        desc.contains("More", true) || desc.contains("Audio", true))
                ) {
                    rightActionRects.add(Rect(rect))
                }

                val inLower = rect.top > screenH * 0.58f && rect.bottom < screenH * 0.93f && rect.left < screenW * 0.76f
                if (inLower && text.length >= 4) {
                    val cleaned = normalizeIdentityToken(text)
                    if (cleaned.isNotEmpty()) {
                        if (creator.isEmpty()) creator = cleaned
                        else if (caption.isEmpty() && cleaned != creator) caption = cleaned
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }

        val verticalRightCount = countVerticallyAlignedRightActions(rightActionRects, screenW)
        val isReels = !hasHomeComposer && (foundPlayerId || (hasReelsHeader && verticalRightCount >= 2) || verticalRightCount >= 3)
        val strong = foundPlayerId || (hasReelsHeader && verticalRightCount >= 3) || verticalRightCount >= 4
        val fp = listOf(creator, caption).filter { it.isNotEmpty() }.joinToString(" ")
        return ScanResult(isReels, strong, overlayOpen, fp, creator.isNotEmpty())
    }

    private fun scanSnapchatSpotlight(root: AccessibilityNodeInfo, screenW: Int, screenH: Int): ScanResult {
        var foundSpotlightId = false
        var spotlightTabSelected = false
        var isCameraOrChat = false
        var overlayOpen = false
        val rightActionRects = mutableListOf<Rect>()

        var creator = ""
        var caption = ""

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < 720) {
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
                if (id.contains("camera_capture_button", true) ||
                    id.contains("chat_input_text_field", true) ||
                    text.equals("Send a chat", true) ||
                    desc.equals("Take a Snap", true)
                ) {
                    isCameraOrChat = true
                }
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) overlayOpen = true

                if (id.contains("spotlight", true) ||
                    id.contains("opera_view_pager", true) ||
                    id.contains("spotlight_chrome", true) ||
                    id.contains("spotlight_action", true) ||
                    id.contains("spotlight_feed", true)
                ) {
                    foundSpotlightId = true
                }
                if (rect.top > screenH * 0.84f &&
                    (desc.contains("Spotlight", true) || text.equals("Spotlight", true)) && node.isSelected
                ) {
                    spotlightTabSelected = true
                }
                val onRight = rect.left > screenW * 0.72f && rect.top > screenH * 0.30f && rect.bottom < screenH * 0.90f
                if (onRight && (desc.contains("Favorite", true) || desc.contains("Like", true) ||
                        desc.contains("Share", true) || desc.contains("Send", true) ||
                        desc.contains("Comment", true) || desc.contains("Remix", true) ||
                        desc.contains("Sound", true) || desc.contains("Bookmark", true) ||
                        desc.contains("More", true))
                ) {
                    rightActionRects.add(Rect(rect))
                }
                val inLower = rect.top > screenH * 0.58f && rect.bottom < screenH * 0.90f && rect.left < screenW * 0.76f
                if (inLower && text.length >= 3) {
                    val cleaned = normalizeIdentityToken(text)
                    if (cleaned.isNotEmpty()) {
                        if (creator.isEmpty()) creator = cleaned
                        else if (caption.isEmpty() && cleaned != creator) caption = cleaned
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }

        val verticalRightCount = countVerticallyAlignedRightActions(rightActionRects, screenW)
        val isSpotlight = !isCameraOrChat && (foundSpotlightId || spotlightTabSelected || verticalRightCount >= 3)
        val strong = foundSpotlightId || (spotlightTabSelected && verticalRightCount >= 2) || verticalRightCount >= 4
        val fp = listOf(creator, caption).filter { it.isNotEmpty() }.joinToString(" ")
        return ScanResult(isSpotlight, strong, overlayOpen, fp, creator.isNotEmpty())
    }

    override fun onInterrupt() {
        isServiceRunning = false
        currentActiveFeed = "Idle"
        mainHandler.removeCallbacksAndMessages(null)
        if (::island.isInitialized) island.hideImmediate()
        if (::breakOverlay.isInitialized) breakOverlay.dismissImmediate()
    }
}

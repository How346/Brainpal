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

    // Non-starving throttle flag
    private var evalScheduled: Boolean = false
    private var lastEvalCompletedMs: Long = 0L

    private var lastCountTimeMs: Long = 0L
    private var lastBlockTimeMs: Long = 0L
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
                exitShortFeedIfActive(hideIsland = true, reason = "screen off")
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
        currentActiveFeed = "Idle"
        mainHandler.removeCallbacks(evaluateRunnable)
        mainHandler.removeCallbacks(scrollTickerRunnable)
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenReceiverRegistered = false
        }
        if (::island.isInitialized) island.hide()
        if (::breakOverlay.isInitialized) breakOverlay.dismiss()
        recordDiag("Service stopped")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!::prefs.isInitialized) prefs = PrefsManager(this)
        initOverlays()

        val pkg = event.packageName?.toString() ?: return

        // Ignore our own overlay windows unless MainActivity is visibly open
        if (pkg == this.packageName) {
            if (MainActivity.isForeground) {
                exitShortFeedIfActive(hideIsland = true, reason = "app foreground")
                breakOverlay.dismiss()
            }
            return
        }

        // Ignore system shade, volume slider, and soft keyboards
        if (pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", true) ||
            pkg.contains("keyboard", true) ||
            pkg.contains("honeyboard", true)
        ) {
            return
        }

        val platform = ShortPlatform.fromPackage(pkg)
        if (platform == null || !prefs.isPlatformTracked(platform)) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                exitShortFeedIfActive(hideIsland = true, reason = "left to $pkg")
            }
            return
        }

        if (activePlatform != platform) {
            exitShortFeedIfActive(hideIsland = true, reason = "switch to ${platform.shortCode}")
            activePlatform = platform
            lastPagerIndex = -1
            consecutiveHits = 0
            consecutiveMisses = 0
        }
        activeAppPackage = pkg

        val now = System.currentTimeMillis()
        val dm = resources.displayMetrics

        // 1. Inspect genuine full-screen vertical pager scroll events
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            var isVerticalFullScreen = false
            var dy = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dy = abs(event.scrollDeltaY)
                val dx = abs(event.scrollDeltaX)
                if (dx > dy && dx > dm.widthPixels * 0.08f) {
                    // Horizontal swipe (e.g. switching tabs or Stories) — ignore as reel scroll
                    scheduleEval(throttleMs = 260L, forceReset = false)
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
                // Fallback when custom views pass null source
                if (dy > dm.heightPixels * 0.07f || (event.fromIndex >= 0 && event.toIndex >= 0 && event.itemCount > 1)) {
                    isVerticalFullScreen = true
                }
            }

            if (isVerticalFullScreen) {
                // Reset scroll burst if gap > 750ms
                if (now - lastScrollEventTimeMs > 750L) {
                    burstScrollDeltaY = 0
                }
                lastScrollEventTimeMs = now
                lastPagerScrollMs = now
                burstScrollDeltaY += dy

                // Detect clean index transition (ignore horizontal/nested recycling resets)
                val toIdx = event.toIndex
                val fromIdx = event.fromIndex
                val candidateIdx = when {
                    toIdx >= 0 && fromIdx >= 0 && toIdx == fromIdx -> toIdx
                    toIdx >= 0 -> toIdx
                    else -> fromIdx
                }
                if (candidateIdx >= 0 && event.itemCount != 1) {
                    if (lastPagerIndex != -1 && candidateIdx != lastPagerIndex) {
                        if (candidateIdx > lastPagerIndex || (lastPagerIndex - candidateIdx) <= 1) {
                            // Forward step or normal snap
                            if (candidateIdx > lastPagerIndex) {
                                pendingForwardAdvance = true
                            }
                        }
                        pendingSwipeConfirm = true
                        recordDiag("${platform.shortCode} pager $lastPagerIndex->$candidateIdx dy=$burstScrollDeltaY")
                    }
                    lastPagerIndex = candidateIdx
                } else {
                    val threshold = (dm.heightPixels * prefs.sensitivity.swipeRatioThreshold).toInt()
                    if (burstScrollDeltaY >= threshold) {
                        pendingSwipeConfirm = true
                    }
                }

                // Schedule evaluation right after swipe settles — NOT endlessly pushed back!
                scheduleEval(throttleMs = 310L, forceReset = true)
                return
            }
        }

        // 2. Non-starving throttle for window/content changes!
        val desiredDelay = when {
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> 180L
            !currentlyInShortFeed -> 260L
            else -> 420L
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
        if (evalScheduled) return // NEVER starve an already-pending evaluation!
        val elapsed = System.currentTimeMillis() - lastEvalCompletedMs
        val delay = (throttleMs - elapsed).coerceAtLeast(100L)
        evalScheduled = true
        mainHandler.postDelayed(evaluateRunnable, delay)
    }

    private fun findTargetAppRoot(targetPkg: String): AccessibilityNodeInfo? {
        try {
            val allWindows = windows
            if (allWindows != null) {
                // Prefer the focused application window matching targetPkg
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

    private fun evaluateWindow() {
        if (MainActivity.isForeground) {
            exitShortFeedIfActive(hideIsland = true, reason = "foreground")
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

        // If a genuine comments/share sheet is open on top of a short video, pause counting without exiting
        if (scan.isOverlaySheetOpen && currentlyInShortFeed) {
            pendingForwardAdvance = false
            pendingSwipeConfirm = false
            burstScrollDeltaY = 0
            return
        }

        if (!scan.isShortFeed) {
            consecutiveHits = 0
            consecutiveMisses++
            // Require 2 misses before closing the pill to avoid brief animation dropouts
            if (!currentlyInShortFeed || consecutiveMisses >= 2) {
                exitShortFeedIfActive(hideIsland = true, reason = "feed closed (${platform.shortCode})")
            }
            return
        }

        consecutiveMisses = 0
        consecutiveHits++

        val now = System.currentTimeMillis()
        val limit = prefs.dailyLimit
        val totalToday = prefs.getTodayTotal()
        val isLimitReached = limit > 0 && totalToday >= limit && prefs.autoBlockAtLimit
        val isAllDay = prefs.blockAllDay || prefs.isPlatformBlocked(platform)

        if (isAllDay || isLimitReached) {
            exitShortFeedIfActive(hideIsland = true, reason = "blocked")
            if (now - lastBlockTimeMs > 1400L) {
                lastBlockTimeMs = now
                prefs.incrementBlockedAttempts()
                recordDiag("${platform.shortCode} blocked (${if (isAllDay) "all-day" else "limit"})")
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

        val justEntered = !currentlyInShortFeed
        if (justEntered) {
            // Confirm strong signal immediately OR require 2 consecutive weak hits
            if (!scan.strongConfidence && consecutiveHits < 2) {
                scheduleEval(throttleMs = 200L, forceReset = false)
                return
            }
            currentlyInShortFeed = true
            currentActiveFeed = "${platform.displayName} ${platform.feedLabel}"
            mainHandler.removeCallbacks(scrollTickerRunnable)
            mainHandler.postDelayed(scrollTickerRunnable, 1000L)
            recordDiag("${platform.shortCode} entered (conf=${if (scan.strongConfidence) "high" else "med"})")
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
                reason = if (shouldIncrement) "entry" else "quick return same"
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
                reason = "swipe (no id)"
            }
            dwellOk && hasStrongFp && scan.hasAuthorToken && !similarToLast && !alreadySeenRecently && (now - lastCountTimeMs >= 2600L) -> {
                // Handles auto-play / next video without emitting TYPE_VIEW_SCROLLED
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

            recordDiag("${platform.shortCode} +1 ($reason) -> $pCount [id=${fp.take(22)}]")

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
            if (breakStep > 0 && newTotal > 0 && newTotal % breakStep == 0 && (limit == 0 || newTotal < limit)) {
                breakOverlay.showScrollBreak(
                    todayCount = newTotal,
                    brainHealth = health,
                    onStopScrolling = {
                        exitShortFeedIfActive(hideIsland = true, reason = "break exit")
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    },
                    onContinueScrolling = { }
                )
            }
        } else {
            // Prime baseline identity on initial frame without incrementing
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

    // Strips volatile counters, timestamps, and boilerplate UI strings so likes/views changing NEVER creates fake counts
    private fun normalizeIdentityToken(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw.lowercase(Locale.US)
        // Strip leading phrases
        s = s.removePrefix("reel by ")
            .removePrefix("video by ")
            .removePrefix("profile picture of ")
            .removePrefix("subscribe to ")
            .removePrefix("go to channel ")
            .removePrefix("original audio - ")
            .removePrefix("audio by ")
        // Remove numbers, counts, punctuation, and relative times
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

    // Geometric right-edge vertical icon column detector (immune to Litho/Compose ID obfuscation!)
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
                    // Require vertically distinct rows (avoid counting nested label + icon as 2)
                    if (yPoints.none { abs(it - cy) < 38 }) {
                        yPoints.add(cy)
                    }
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
        val cx = rect.centerX()
        val cy = rect.centerY()
        return cx in 0..screenW && cy in 0..screenH
    }

    private fun isCompletelyOffScreen(rect: Rect, screenW: Int, screenH: Int): Boolean {
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return rect.right < -24 || rect.left > screenW + 24 || rect.bottom < -24 || rect.top > screenH + 24
    }

    // Accurate Comments/Share bottom sheet detector (never triggers on regular Comment icon buttons!)
    private fun isCommentsOrShareSheetVisible(
        cls: String,
        id: String,
        text: String,
        rect: Rect,
        screenW: Int,
        screenH: Int
    ): Boolean {
        // Real composer input bar stretched horizontally near the bottom
        if (cls.contains("EditText", true) && rect.width() > screenW * 0.45f && rect.top > screenH * 0.40f) {
            return true
        }
        // Real sheet header centered near upper-middle region (not the right-edge icon button!)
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
        // Explicitly named composer / comments sheet panel occupying wide area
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) {
                    overlayOpen = true
                }

                // Home feed guard: "Your story" tray or stories recycler near top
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
                        if (id.contains("clips_author_username", true) && text.isNotBlank()) {
                            author = normalizeIdentityToken(text)
                        } else if (desc.startsWith("Reel by", true) || desc.startsWith("Profile picture of", true)) {
                            author = normalizeIdentityToken(desc)
                        }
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) {
                    overlayOpen = true
                }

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
                        if (text.startsWith("@") && text.length > 2) {
                            handle = normalizeIdentityToken(text)
                        } else if (desc.startsWith("Subscribe to ", true) || desc.startsWith("Go to channel ", true)) {
                            handle = normalizeIdentityToken(desc)
                        }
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) {
                    overlayOpen = true
                }

                // Home feed guard: "What's on your mind?" composer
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
                if (isCommentsOrShareSheetVisible(cls, id, text, rect, screenW, screenH)) {
                    overlayOpen = true
                }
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
        mainHandler.removeCallbacks(evaluateRunnable)
        mainHandler.removeCallbacks(scrollTickerRunnable)
        if (::island.isInitialized) island.hide()
        if (::breakOverlay.isInitialized) breakOverlay.dismiss()
    }
}

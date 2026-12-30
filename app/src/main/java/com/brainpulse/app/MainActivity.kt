package com.brainpulse.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.util.Locale

// Restrained Neutral Graphite Palette (Opal / Apple Health / Linear aesthetic)
private val BgCanvas = Color(0xFF0D0E11)
private val SurfaceCard = Color(0xFF15171C)
private val SurfaceMuted = Color(0xFF1D2027)
private val BorderHairline = Color(0xFF262A33)
private val NavBg = Color(0xFF111318)

private val InkPrimary = Color(0xFFF2F3F5)
private val InkSecondary = Color(0xFF9399A6)
private val InkTertiary = Color(0xFF606775)

private val Sage = Color(0xFF52B788)
private val Ochre = Color(0xFFD4A359)
private val Terracotta = Color(0xFFD9625C)

enum class BpTab(val label: String, val iconActive: ImageVector, val iconIdle: ImageVector) {
    TODAY("Today", Icons.Filled.DonutLarge, Icons.Outlined.DonutLarge),
    LIMITS("Limits", Icons.Filled.Tune, Icons.Outlined.Tune),
    COMPARE("Compare", Icons.Filled.Groups, Icons.Outlined.Groups),
    INSIGHTS("Insights", Icons.Filled.BarChart, Icons.Outlined.BarChart)
}

@DrawableRes
fun platformIconRes(platform: ShortPlatform): Int {
    return when (platform) {
        ShortPlatform.INSTAGRAM -> R.drawable.ic_platform_instagram
        ShortPlatform.YOUTUBE -> R.drawable.ic_platform_youtube
        ShortPlatform.FACEBOOK -> R.drawable.ic_platform_facebook
        ShortPlatform.SNAPCHAT -> R.drawable.ic_platform_snapchat
    }
}

class MainActivity : ComponentActivity() {

    companion object {
        @Volatile
        var isForeground: Boolean = false
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
    }

    override fun onPause() {
        super.onPause()
        isForeground = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = InkPrimary,
                    secondary = InkSecondary,
                    background = BgCanvas,
                    surface = SurfaceCard,
                    onPrimary = BgCanvas,
                    onBackground = InkPrimary,
                    onSurface = InkPrimary
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgCanvas) {
                    BrainPulseApp()
                }
            }
        }
    }
}

fun formatMinSec(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return if (m > 0) "${m}m ${s}s" else "${s}s"
}

fun isTrackerServiceEnabled(context: Context): Boolean {
    if (ScrollTrackerService.isServiceRunning) return true

    try {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val list = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        for (info in list) {
            val svc = info.resolveInfo?.serviceInfo
            if (svc != null && svc.packageName == context.packageName && svc.name.contains("ScrollTrackerService")) {
                return true
            }
        }
    } catch (_: Exception) {
    }

    val comp = ComponentName(context, ScrollTrackerService::class.java)
    val full = comp.flattenToString()
    val short = comp.flattenToShortString()
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false

    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabled)
    while (splitter.hasNext()) {
        val item = splitter.next()
        if (item.equals(full, true) || item.equals(short, true) ||
            (item.contains(context.packageName, true) && item.contains("ScrollTrackerService", true))
        ) {
            return true
        }
    }
    return false
}

@Composable
fun BrainPulseApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember { PrefsManager(context) }
    val previewIsland = remember { BrainIslandOverlay(context) }

    var currentTab by remember { mutableStateOf(BpTab.TODAY) }
    var showDiagnostics by remember { mutableStateOf(false) }

    var serviceEnabled by remember { mutableStateOf(isTrackerServiceEnabled(context)) }
    var overlayEnabled by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    var dailyLimit by remember { mutableStateOf(prefs.dailyLimit) }
    var autoBlockAtLimit by remember { mutableStateOf(prefs.autoBlockAtLimit) }
    var blockAllDay by remember { mutableStateOf(prefs.blockAllDay) }
    var breakEveryN by remember { mutableStateOf(prefs.breakEveryNReels) }
    var dynamicIslandOn by remember { mutableStateOf(prefs.dynamicIslandEnabled) }
    var islandOffsetDp by remember { mutableStateOf(prefs.islandTopOffsetDp) }
    var sensitivity by remember { mutableStateOf(prefs.sensitivity) }

    var platformCounts by remember {
        mutableStateOf(ShortPlatform.entries.associateWith { prefs.getTodayCount(it) })
    }
    var trackedMap by remember {
        mutableStateOf(ShortPlatform.entries.associateWith { prefs.isPlatformTracked(it) })
    }
    var blockedMap by remember {
        mutableStateOf(ShortPlatform.entries.associateWith { prefs.isPlatformBlocked(it) })
    }
    var scrollSeconds by remember { mutableStateOf(prefs.getTodayScrollSeconds()) }
    var blockedAttempts by remember { mutableStateOf(prefs.getTodayBlockedAttempts()) }
    var streakDays by remember { mutableStateOf(prefs.getCleanStreakDays()) }
    var weeklyRecords by remember { mutableStateOf(prefs.getLast7Days()) }
    var rivals by remember { mutableStateOf(prefs.getAllBattleRivals()) }
    var userName by remember { mutableStateOf(prefs.userDisplayName) }
    var diagLogs by remember { mutableStateOf(ScrollTrackerService.getDiagLogs()) }

    val totalToday = platformCounts.values.sum()
    val brainHealth = prefs.computeBrainHealth(totalToday)

    fun refreshState() {
        serviceEnabled = isTrackerServiceEnabled(context)
        overlayEnabled = Settings.canDrawOverlays(context)
        blockAllDay = prefs.blockAllDay
        platformCounts = ShortPlatform.entries.associateWith { prefs.getTodayCount(it) }
        blockedMap = ShortPlatform.entries.associateWith { prefs.isPlatformBlocked(it) }
        scrollSeconds = prefs.getTodayScrollSeconds()
        blockedAttempts = prefs.getTodayBlockedAttempts()
        streakDays = prefs.getCleanStreakDays()
        weeklyRecords = prefs.getLast7Days()
        rivals = prefs.getAllBattleRivals()
        diagLogs = ScrollTrackerService.getDiagLogs()
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshState()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            refreshState()
            delay(1500L)
        }
    }

    if (showDiagnostics) {
        DiagnosticsDialog(
            serviceEnabled = serviceEnabled,
            overlayEnabled = overlayEnabled,
            sensitivity = sensitivity,
            logs = diagLogs,
            onChangeSensitivity = {
                sensitivity = it
                prefs.sensitivity = it
                ScrollTrackerService.recordDiag("Sensitivity -> ${it.label}")
                diagLogs = ScrollTrackerService.getDiagLogs()
            },
            onClearLogs = {
                ScrollTrackerService.clearDiagLogs()
                diagLogs = emptyList()
            },
            onAdjustPlatform = { p, delta ->
                prefs.adjustTodayCount(p, delta)
                refreshState()
            },
            platformCounts = platformCounts,
            onDismiss = { showDiagnostics = false }
        )
    }

    Scaffold(
        containerColor = BgCanvas,
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().background(NavBg)) {
                HorizontalDivider(thickness = 1.dp, color = BorderHairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BpTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { currentTab = tab }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = if (selected) tab.iconActive else tab.iconIdle,
                                contentDescription = tab.label,
                                tint = if (selected) InkPrimary else InkTertiary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) InkPrimary else InkTertiary
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgCanvas)
                .padding(innerPadding)
        ) {
            when (currentTab) {
                BpTab.TODAY -> TodayTab(
                    serviceEnabled = serviceEnabled,
                    overlayEnabled = overlayEnabled,
                    totalToday = totalToday,
                    dailyLimit = dailyLimit,
                    brainHealth = brainHealth,
                    scrollSeconds = scrollSeconds,
                    streakDays = streakDays,
                    platformCounts = platformCounts,
                    onRequestAccessibility = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRequestOverlay = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    },
                    onOpenDiagnostics = { showDiagnostics = true },
                    onAdjustPlatform = { p, delta ->
                        prefs.adjustTodayCount(p, delta)
                        refreshState()
                    }
                )

                BpTab.LIMITS -> LimitsTab(
                    dailyLimit = dailyLimit,
                    totalToday = totalToday,
                    autoBlockAtLimit = autoBlockAtLimit,
                    blockAllDay = blockAllDay,
                    breakEveryN = breakEveryN,
                    dynamicIslandOn = dynamicIslandOn,
                    islandOffsetDp = islandOffsetDp,
                    sensitivity = sensitivity,
                    trackedMap = trackedMap,
                    blockedMap = blockedMap,
                    onChangeLimit = {
                        dailyLimit = it
                        prefs.dailyLimit = it
                        streakDays = prefs.getCleanStreakDays()
                    },
                    onToggleAutoBlock = {
                        autoBlockAtLimit = it
                        prefs.autoBlockAtLimit = it
                    },
                    onToggleAllDay = {
                        blockAllDay = it
                        prefs.blockAllDay = it
                    },
                    onChangeBreakStep = {
                        breakEveryN = it
                        prefs.breakEveryNReels = it
                    },
                    onToggleIsland = {
                        dynamicIslandOn = it
                        prefs.dynamicIslandEnabled = it
                    },
                    onChangeOffset = {
                        islandOffsetDp = it
                        prefs.islandTopOffsetDp = it
                    },
                    onTestIsland = {
                        if (overlayEnabled) {
                            previewIsland.showLiveCounter(
                                feedLabel = "Spotlight",
                                platformCount = maxOf(platformCounts[ShortPlatform.SNAPCHAT] ?: 0, 4),
                                totalCount = maxOf(totalToday, 12),
                                dailyLimit = dailyLimit,
                                brainHealth = prefs.computeBrainHealth(maxOf(totalToday, 12)),
                                scrollSeconds = maxOf(scrollSeconds, 185),
                                accentHex = ShortPlatform.SNAPCHAT.accentHex,
                                animateIncrement = true,
                                autoHideAfterMs = 4000L
                            )
                        } else {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        }
                    },
                    onToggleTracked = { p, en ->
                        prefs.setPlatformTracked(p, en)
                        trackedMap = ShortPlatform.entries.associateWith { prefs.isPlatformTracked(it) }
                    },
                    onTogglePlatformBlock = { p, blk ->
                        prefs.setPlatformBlocked(p, blk)
                        blockedMap = ShortPlatform.entries.associateWith { prefs.isPlatformBlocked(it) }
                    },
                    onOpenDiagnostics = { showDiagnostics = true }
                )

                BpTab.COMPARE -> CompareTab(
                    userName = userName,
                    myCount = totalToday,
                    myHealth = brainHealth,
                    rivals = rivals,
                    myBattleCode = prefs.generateMyBattleCode(),
                    onUpdateUserName = {
                        userName = it
                        prefs.userDisplayName = it
                    },
                    onImportCode = { code ->
                        val ok = prefs.importBattleCode(code)
                        if (ok) {
                            rivals = prefs.getAllBattleRivals()
                            Toast.makeText(context, "Added to today's comparison", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Unrecognized code format", Toast.LENGTH_SHORT).show()
                        }
                        ok
                    },
                    onAddManualFriend = { name, count ->
                        prefs.addOrUpdateFriendBattle(name, count)
                        rivals = prefs.getAllBattleRivals()
                    },
                    onRemoveFriend = { name ->
                        prefs.removeFriendBattle(name)
                        rivals = prefs.getAllBattleRivals()
                    },
                    onShareScore = { shareText ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share daily total"))
                    }
                )

                BpTab.INSIGHTS -> InsightsTab(
                    totalToday = totalToday,
                    scrollSeconds = scrollSeconds,
                    blockedAttempts = blockedAttempts,
                    streakDays = streakDays,
                    brainHealth = brainHealth,
                    weeklyRecords = weeklyRecords,
                    onResetToday = {
                        prefs.resetTodayCounts()
                        refreshState()
                    }
                )
            }
        }
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = InkSecondary,
        modifier = modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
fun QuietCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        border = BorderStroke(1.dp, BorderHairline)
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun TodayTab(
    serviceEnabled: Boolean,
    overlayEnabled: Boolean,
    totalToday: Int,
    dailyLimit: Int,
    brainHealth: Int,
    scrollSeconds: Int,
    streakDays: Int,
    platformCounts: Map<ShortPlatform, Int>,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onAdjustPlatform: (ShortPlatform, Int) -> Unit
) {
    var previewing by remember { mutableStateOf(false) }
    var simulated by remember { mutableStateOf(totalToday) }

    val shownCount = if (previewing) simulated else totalToday
    val shownHealth = if (previewing) {
        val ceiling = if (dailyLimit > 0) maxOf(dailyLimit * 2, 100) else 200
        (100f * (1f - shownCount.toFloat() / ceiling.toFloat())).toInt().coerceIn(0, 100)
    } else brainHealth

    val stage = getBrainStage(shownCount, dailyLimit)
    val thumbMeters = String.format(Locale.US, "%.1f m", totalToday * 0.14f)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Editorial Top Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Today",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkPrimary,
                        letterSpacing = (-0.6).sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (serviceEnabled) Sage else Terracotta)
                        )
                        Text(
                            text = if (serviceEnabled) "Tracking active" else "Tracking paused",
                            fontSize = 13.sp,
                            color = InkSecondary
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceCard)
                            .border(1.dp, BorderHairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_flame_streak),
                            contentDescription = "Streak",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "${streakDays}d",
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary, fontFeatureSettings = "tnum")
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceCard)
                            .border(1.dp, BorderHairline, RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenDiagnostics),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BugReport,
                            contentDescription = "Detection log",
                            tint = InkSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Permissions Banner (clean grouped list, hidden once granted)
        if (!serviceEnabled || !overlayEnabled) {
            item {
                QuietCard {
                    if (!serviceEnabled) {
                        PermissionItemRow(
                            title = "Enable Accessibility service",
                            subtitle = "Required to detect Reels, Shorts, and Spotlight",
                            onClick = onRequestAccessibility
                        )
                    }
                    if (!serviceEnabled && !overlayEnabled) {
                        HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    if (!overlayEnabled) {
                        PermissionItemRow(
                            title = "Allow floating overlay",
                            subtitle = "Shows the live counter pill over short-video feeds",
                            onClick = onRequestOverlay
                        )
                    }
                }
            }
        }

        // Main Precision Dial Card
        item {
            QuietCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(stage.accentColor)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = stage.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkPrimary
                            )
                        }
                        Text(
                            text = if (previewing) "Done" else "Simulate",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = InkSecondary,
                            modifier = Modifier.clickable {
                                previewing = !previewing
                                if (previewing) simulated = maxOf(totalToday, (dailyLimit * 1.1f).toInt())
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    BrainHealthRingHero(
                        reelCount = shownCount,
                        dailyLimit = dailyLimit,
                        brainHealth = shownHealth,
                        size = 230.dp
                    )

                    Text(
                        text = stage.subtitle,
                        fontSize = 13.sp,
                        color = InkSecondary
                    )

                    if (previewing) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Slider(
                            value = simulated.toFloat(),
                            onValueChange = { simulated = it.toInt() },
                            valueRange = 0f..200f,
                            colors = SliderDefaults.colors(
                                thumbColor = InkPrimary,
                                activeTrackColor = stage.accentColor,
                                inactiveTrackColor = SurfaceMuted
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    HorizontalDivider(color = BorderHairline)
                    Spacer(modifier = Modifier.height(14.dp))

                    Row(modifier = Modifier.fillMaxWidth()) {
                        DialFooterMetric("Scroll time", formatMinSec(scrollSeconds), Modifier.weight(1f))
                        DialFooterMetric("Distance", thumbMeters, Modifier.weight(1f))
                        DialFooterMetric("Focus reserve", "$brainHealth%", Modifier.weight(1f))
                    }
                }
            }
        }

        // Clean Grouped Platform Breakdown List
        item {
            Column {
                SectionHeader("By platform")
                QuietCard {
                    ShortPlatform.entries.forEachIndexed { index, platform ->
                        val count = platformCounts[platform] ?: 0
                        val share = if (totalToday > 0) (count.toFloat() / totalToday.toFloat()).coerceIn(0f, 1f) else 0f
                        PlatformRow(
                            platform = platform,
                            count = count,
                            share = share,
                            onDecrement = { onAdjustPlatform(platform, -1) },
                            onIncrement = { onAdjustPlatform(platform, +1) }
                        )
                        if (index < ShortPlatform.entries.lastIndex) {
                            HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(start = 58.dp, end = 16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionItemRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(Ochre)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
            Text(subtitle, fontSize = 12.sp, color = InkSecondary)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = InkTertiary, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun DialFooterMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary, fontFeatureSettings = "tnum"),
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, fontSize = 11.5.sp, color = InkSecondary, maxLines = 1)
    }
}

@Composable
fun PlatformRow(
    platform: ShortPlatform,
    count: Int,
    share: Float,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(id = platformIconRes(platform)),
            contentDescription = platform.displayName,
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${platform.displayName} ${platform.feedLabel}",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = InkPrimary
            )
            Spacer(modifier = Modifier.height(5.dp))
            LinearProgressIndicator(
                progress = { if (count > 0) share.coerceAtLeast(0.05f) else 0f },
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50)),
                color = Color(platform.accentLong),
                trackColor = SurfaceMuted
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "$count",
                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary, fontFeatureSettings = "tnum")
            )
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceMuted)
                    .clickable(onClick = onDecrement),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "Minus 1", tint = InkSecondary, modifier = Modifier.size(13.dp))
            }
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceMuted)
                    .clickable(onClick = onIncrement),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Plus 1", tint = InkSecondary, modifier = Modifier.size(13.dp))
            }
        }
    }
}

@Composable
fun LimitsTab(
    dailyLimit: Int,
    totalToday: Int,
    autoBlockAtLimit: Boolean,
    blockAllDay: Boolean,
    breakEveryN: Int,
    dynamicIslandOn: Boolean,
    islandOffsetDp: Int,
    sensitivity: CountSensitivity,
    trackedMap: Map<ShortPlatform, Boolean>,
    blockedMap: Map<ShortPlatform, Boolean>,
    onChangeLimit: (Int) -> Unit,
    onToggleAutoBlock: (Boolean) -> Unit,
    onToggleAllDay: (Boolean) -> Unit,
    onChangeBreakStep: (Int) -> Unit,
    onToggleIsland: (Boolean) -> Unit,
    onChangeOffset: (Int) -> Unit,
    onTestIsland: () -> Unit,
    onToggleTracked: (ShortPlatform, Boolean) -> Unit,
    onTogglePlatformBlock: (ShortPlatform, Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column {
                Text("Limits", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary, letterSpacing = (-0.6).sp)
                Text("Short-video caps without locking messages or normal feeds.", fontSize = 13.sp, color = InkSecondary)
            }
        }

        // Daily Cap Section
        item {
            Column {
                SectionHeader("Daily quota")
                QuietCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Short videos per day", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                            Text(
                                text = if (dailyLimit == 0) "No limit" else "$totalToday / $dailyLimit",
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (dailyLimit > 0 && totalToday >= dailyLimit) Terracotta else InkPrimary,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15, 30, 50, 75, 100, 0).forEach { cap ->
                                val selected = dailyLimit == cap
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) InkPrimary else SurfaceMuted)
                                        .clickable { onChangeLimit(cap) }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (cap == 0) "Off" else "$cap",
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) BgCanvas else InkSecondary
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsSwitchRow("Auto-block at limit", "Exits short-video feeds once cap is hit", autoBlockAtLimit, onToggleAutoBlock)
                    HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsSwitchRow("Block all short feeds today", "Enforces an immediate break across all four apps", blockAllDay, onToggleAllDay)
                }
            }
        }

        // Periodic Check-in Breaks
        item {
            Column {
                SectionHeader("Pacing check-ins")
                QuietCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Pause for 5 seconds every N videos", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0, 10, 15, 25, 40).forEach { step ->
                                val selected = breakEveryN == step
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) InkPrimary else SurfaceMuted)
                                        .clickable { onChangeBreakStep(step) }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (step == 0) "Off" else "$step",
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) BgCanvas else InkSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Overlay Pill Settings
        item {
            Column {
                SectionHeader("Floating counter pill")
                QuietCard {
                    SettingsSwitchRow("Show on short feeds", "Appears automatically at top of screen", dynamicIslandOn, onToggleIsland)
                    HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Top notch offset (${islandOffsetDp}dp)", fontSize = 13.5.sp, color = InkPrimary)
                            Text(
                                text = "Preview",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceMuted)
                                    .clickable(onClick = onTestIsland)
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Slider(
                            value = islandOffsetDp.toFloat(),
                            onValueChange = { onChangeOffset(it.toInt()) },
                            valueRange = 0f..56f,
                            colors = SliderDefaults.colors(
                                thumbColor = InkPrimary,
                                activeTrackColor = InkPrimary,
                                inactiveTrackColor = SurfaceMuted
                            )
                        )
                    }
                }
            }
        }

        // Per-Platform Controls
        item {
            Column {
                SectionHeader("Apps")
                QuietCard {
                    ShortPlatform.entries.forEachIndexed { idx, p ->
                        val isTracked = trackedMap[p] ?: true
                        val isBlocked = blockedMap[p] ?: false
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = platformIconRes(p)),
                                contentDescription = p.displayName,
                                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${p.displayName} ${p.feedLabel}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                                Text(
                                    text = if (isBlocked) "Blocked today" else if (isTracked) "Counting" else "Disabled",
                                    fontSize = 11.5.sp,
                                    color = if (isBlocked) Terracotta else if (isTracked) Sage else InkTertiary
                                )
                            }
                            Text(
                                text = if (isTracked) "Track" else "Off",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isTracked) BgCanvas else InkSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isTracked) InkPrimary else SurfaceMuted)
                                    .clickable { onToggleTracked(p, !isTracked) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isBlocked) "Blocked" else "Block",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isBlocked) Color.White else InkSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isBlocked) Terracotta else SurfaceMuted)
                                    .clickable { onTogglePlatformBlock(p, !isBlocked) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        if (idx < ShortPlatform.entries.lastIndex) {
                            HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(start = 54.dp, end = 16.dp))
                        }
                    }
                }
            }
        }

        // Calibration & Detection Log Row
        item {
            QuietCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDiagnostics)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.BugReport, contentDescription = null, tint = InkSecondary, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Detection log & sensitivity", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                        Text("Current mode: ${sensitivity.label}", fontSize = 12.sp, color = InkSecondary)
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = InkTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
            Text(subtitle, fontSize = 12.sp, color = InkSecondary)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BgCanvas,
                checkedTrackColor = InkPrimary,
                uncheckedThumbColor = InkSecondary,
                uncheckedTrackColor = SurfaceMuted,
                uncheckedBorderColor = BorderHairline
            )
        )
    }
}

@Composable
fun CompareTab(
    userName: String,
    myCount: Int,
    myHealth: Int,
    rivals: List<BattleRival>,
    myBattleCode: String,
    onUpdateUserName: (String) -> Unit,
    onImportCode: (String) -> Boolean,
    onAddManualFriend: (String, Int) -> Unit,
    onRemoveFriend: (String) -> Unit,
    onShareScore: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showAddDialog by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var friendName by remember { mutableStateOf("") }
    var friendCount by remember { mutableStateOf("") }

    if (showAddDialog) {
        Dialog(onDismissRequest = { showAddDialog = false }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderHairline)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Add friend", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                    Text("Paste a share code (BP2:...) or enter a count manually.", fontSize = 12.5.sp, color = InkSecondary)
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        placeholder = { Text("BP2:Name:24:88", color = InkTertiary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    HorizontalDivider(color = BorderHairline)
                    OutlinedTextField(
                        value = friendName,
                        onValueChange = { friendName = it },
                        placeholder = { Text("Name", color = InkTertiary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = friendCount,
                        onValueChange = { friendCount = it.filter { ch -> ch.isDigit() } },
                        placeholder = { Text("Videos watched today", color = InkTertiary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = InkSecondary) }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (codeInput.isNotBlank()) {
                                    if (onImportCode(codeInput)) {
                                        codeInput = ""
                                        showAddDialog = false
                                    }
                                } else if (friendName.isNotBlank()) {
                                    onAddManualFriend(friendName, friendCount.toIntOrNull() ?: 0)
                                    friendName = ""
                                    friendCount = ""
                                    showAddDialog = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = BgCanvas),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Add", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Compare", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary, letterSpacing = (-0.6).sp)
                    Text("Lower count leads the day.", fontSize = 13.sp, color = InkSecondary)
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(InkPrimary)
                        .clickable { showAddDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add friend", tint = BgCanvas, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Share Code Card
        item {
            QuietCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Your share code", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceMuted)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = myBattleCode,
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = InkPrimary)
                        )
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy",
                            tint = InkSecondary,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    clipboard.setText(AnnotatedString(myBattleCode))
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                }
                        )
                    }
                    Button(
                        onClick = {
                            onShareScore("BrainPulse today\n$userName: $myCount short videos ($myHealth% focus reserve)\nCode: $myBattleCode")
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = BgCanvas),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Share score", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
        }

        // Standings List
        item {
            Column {
                SectionHeader("Head-to-head")
                QuietCard {
                    rivals.forEachIndexed { idx, rival ->
                        val leading = myCount <= rival.count
                        val maxVal = maxOf(myCount, rival.count, 1)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(rival.name, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (leading) "Ahead" else "Behind",
                                        fontSize = 11.5.sp,
                                        color = if (leading) Sage else Terracotta,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                if (rival.isFriend) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove",
                                        tint = InkTertiary,
                                        modifier = Modifier.size(16.dp).clickable { onRemoveFriend(rival.name) }
                                    )
                                } else {
                                    Text(rival.tag, fontSize = 11.5.sp, color = InkTertiary)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$userName: $myCount",
                                    style = TextStyle(fontSize = 13.sp, color = InkPrimary, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
                                )
                                Text(
                                    text = "${rival.name}: ${rival.count}",
                                    style = TextStyle(fontSize = 13.sp, color = InkSecondary, fontFeatureSettings = "tnum")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight((myCount.toFloat() / maxVal.toFloat()).coerceAtLeast(0.06f))
                                        .fillMaxHeight()
                                        .background(if (leading) Sage else Terracotta)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight((rival.count.toFloat() / maxVal.toFloat()).coerceAtLeast(0.06f))
                                        .fillMaxHeight()
                                        .background(Color(0xFF3A404E))
                                )
                            }
                        }
                        if (idx < rivals.lastIndex) {
                            HorizontalDivider(color = BorderHairline, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InsightsTab(
    totalToday: Int,
    scrollSeconds: Int,
    blockedAttempts: Int,
    streakDays: Int,
    brainHealth: Int,
    weeklyRecords: List<DailyScrollRecord>,
    onResetToday: () -> Unit
) {
    var showReset by remember { mutableStateOf(false) }
    var selectedIdx by remember { mutableStateOf(weeklyRecords.lastIndex.coerceAtLeast(0)) }

    val day = weeklyRecords.getOrNull(selectedIdx)
    val weeklyTotal = weeklyRecords.sumOf { it.total }
    val weeklyAvg = weeklyTotal / 7
    val estSavedMins = ((blockedAttempts * 45) / 60).coerceAtLeast(0)

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            containerColor = SurfaceCard,
            title = { Text("Reset today's counters?", color = InkPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("Clears Instagram, YouTube, Facebook, Snapchat counts and scroll time for today.", color = InkSecondary, fontSize = 13.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    onResetToday()
                }) { Text("Reset", color = Terracotta, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("Cancel", color = InkSecondary) }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Insights", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary, letterSpacing = (-0.6).sp)
                    Text("Tap a day below to view the breakdown.", fontSize = 13.sp, color = InkSecondary)
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceCard)
                        .border(1.dp, BorderHairline, RoundedCornerShape(10.dp))
                        .clickable { showReset = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reset today", tint = InkSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Clean 3-column summary row
        item {
            QuietCard {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                    DialFooterMetric("Daily avg", "$weeklyAvg", Modifier.weight(1f))
                    DialFooterMetric("Est. saved", "${estSavedMins}m", Modifier.weight(1f))
                    DialFooterMetric("Streak", "${streakDays}d", Modifier.weight(1f))
                }
            }
        }

        // 7-Day Stacked Bar Chart
        item {
            val maxBar = (weeklyRecords.maxOfOrNull { it.total } ?: 1).coerceAtLeast(10)
            Column {
                SectionHeader("Past 7 days")
                QuietCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LegendDot("IG", Color(ShortPlatform.INSTAGRAM.accentLong))
                            LegendDot("YT", Color(ShortPlatform.YOUTUBE.accentLong))
                            LegendDot("FB", Color(ShortPlatform.FACEBOOK.accentLong))
                            LegendDot("SC", Color(ShortPlatform.SNAPCHAT.accentLong))
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().height(150.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            weeklyRecords.forEachIndexed { idx, rec ->
                                val isSel = idx == selectedIdx
                                val hFrac = (rec.total.toFloat() / maxBar.toFloat()).coerceIn(0.05f, 1f)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSel) SurfaceMuted else Color.Transparent)
                                        .clickable { selectedIdx = idx }
                                        .padding(vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "${rec.total}",
                                        style = TextStyle(
                                            fontSize = 11.sp,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSel || rec.total > 0) InkPrimary else InkTertiary,
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Column(
                                        modifier = Modifier
                                            .width(16.dp)
                                            .height((98f * hFrac).dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    ) {
                                        if (rec.total == 0) {
                                            Box(modifier = Modifier.fillMaxSize().background(Color(0xFF252933)))
                                        } else {
                                            if (rec.snapchat > 0) Box(modifier = Modifier.fillMaxWidth().weight(rec.snapchat.toFloat()).background(Color(ShortPlatform.SNAPCHAT.accentLong)))
                                            if (rec.facebook > 0) Box(modifier = Modifier.fillMaxWidth().weight(rec.facebook.toFloat()).background(Color(ShortPlatform.FACEBOOK.accentLong)))
                                            if (rec.youtube > 0) Box(modifier = Modifier.fillMaxWidth().weight(rec.youtube.toFloat()).background(Color(ShortPlatform.YOUTUBE.accentLong)))
                                            if (rec.instagram > 0) Box(modifier = Modifier.fillMaxWidth().weight(rec.instagram.toFloat()).background(Color(ShortPlatform.INSTAGRAM.accentLong)))
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = rec.dayLabel.take(3),
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSel) InkPrimary else InkTertiary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Day Breakdown Table
        item {
            val title = if (day == null || day.dayLabel == "Today") "Today" else "${day.dayLabel} (${day.dateKey})"
            Column {
                SectionHeader("Details \u00B7 $title")
                QuietCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        StatLine("Instagram Reels", "${day?.instagram ?: 0}")
                        StatLine("YouTube Shorts", "${day?.youtube ?: 0}")
                        StatLine("Facebook Reels", "${day?.facebook ?: 0}")
                        StatLine("Snapchat Spotlight", "${day?.snapchat ?: 0}")
                        HorizontalDivider(color = BorderHairline)
                        StatLine("Total scroll time", formatMinSec(day?.scrollSeconds ?: scrollSeconds))
                        StatLine("Blocked attempts", "${day?.blockedCount ?: blockedAttempts}")
                        if (day == null || day.dayLabel == "Today") {
                            StatLine("Focus reserve", "$brainHealth%")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DiagnosticsDialog(
    serviceEnabled: Boolean,
    overlayEnabled: Boolean,
    sensitivity: CountSensitivity,
    logs: List<String>,
    platformCounts: Map<ShortPlatform, Int>,
    onChangeSensitivity: (CountSensitivity) -> Unit,
    onClearLogs: () -> Unit,
    onAdjustPlatform: (ShortPlatform, Int) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, BorderHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Detection diagnostics", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = InkSecondary, modifier = Modifier.size(18.dp).clickable(onClick = onDismiss))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (serviceEnabled) "Service: Connected" else "Service: Off",
                        fontSize = 12.sp,
                        color = if (serviceEnabled) Sage else Terracotta,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (overlayEnabled) "Overlay: Allowed" else "Overlay: Off",
                        fontSize = 12.sp,
                        color = if (overlayEnabled) Sage else Terracotta,
                        fontWeight = FontWeight.Medium
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Counting sensitivity", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CountSensitivity.entries.forEach { mode ->
                            val selected = sensitivity == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) InkPrimary else SurfaceMuted)
                                    .clickable { onChangeSensitivity(mode) }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) BgCanvas else InkSecondary
                                )
                            }
                        }
                    }
                    Text(sensitivity.description, fontSize = 11.5.sp, color = InkTertiary)
                }

                HorizontalDivider(color = BorderHairline)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Recent events", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                        Text("Clear", fontSize = 12.sp, color = InkTertiary, modifier = Modifier.clickable(onClick = onClearLogs))
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 90.dp, max = 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgCanvas)
                            .border(1.dp, BorderHairline, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (logs.isEmpty()) {
                            Text("No events logged yet. Open a Reel or Short to inspect live detection.", fontSize = 11.5.sp, color = InkTertiary)
                        } else {
                            logs.take(10).forEach { entry ->
                                Text(
                                    text = entry,
                                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = InkSecondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(modifier = Modifier.width(5.dp))
        Text(label, fontSize = 11.5.sp, color = InkSecondary)
    }
}

@Composable
fun StatLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = InkSecondary, fontSize = 13.5.sp)
        Text(value, style = TextStyle(color = InkPrimary, fontWeight = FontWeight.Medium, fontSize = 13.5.sp, fontFeatureSettings = "tnum"))
    }
}

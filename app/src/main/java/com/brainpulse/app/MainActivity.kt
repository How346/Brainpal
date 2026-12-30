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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// True Tonal Dark Palette — Depth via surface contrast, not heavy borders
private val BgTrueDark = Color(0xFF090A0C)
private val SurfaceTonal = Color(0xFF14161B)
private val SurfaceSubtle = Color(0xFF1C1F26)
private val DividerLine = Color(0xFF21242C)
private val NavSurface = Color(0xFF0E1014)

private val TextPrimary = Color(0xFFF4F5F7)
private val TextSecondary = Color(0xFF8B919E)
private val TextMuted = Color(0xFF5A606D)

private val StatusGreen = Color(0xFF4EA87E)
private val StatusAmber = Color(0xFFD4A359)
private val StatusRed = Color(0xFFD65A54)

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
                    primary = TextPrimary,
                    secondary = TextSecondary,
                    background = BgTrueDark,
                    surface = SurfaceTonal,
                    onPrimary = BgTrueDark,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgTrueDark) {
                    BrainPulseApp()
                }
            }
        }
    }
}

fun todayDateHeader(): String {
    return SimpleDateFormat("EEEE, MMM d", Locale.US).format(Date()).uppercase(Locale.US)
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
    var selectedPlatformDialog by remember { mutableStateOf<ShortPlatform?>(null) }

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

    // Platform detail & manual calibration sheet dialog
    selectedPlatformDialog?.let { p ->
        val cnt = platformCounts[p] ?: 0
        val trk = trackedMap[p] ?: true
        val blk = blockedMap[p] ?: false
        Dialog(onDismissRequest = { selectedPlatformDialog = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = SurfaceTonal) {
                Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = platformIconRes(p)),
                                contentDescription = p.displayName,
                                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("${p.displayName} ${p.feedLabel}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Close",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp).clickable { selectedPlatformDialog = null }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceSubtle)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Today's count", fontSize = 13.5.sp, color = TextSecondary)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceTonal)
                                    .clickable {
                                        prefs.adjustTodayCount(p, -1)
                                        refreshState()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Remove, contentDescription = "Decrease", tint = TextPrimary, modifier = Modifier.size(15.dp))
                            }
                            Text(
                                text = "$cnt",
                                style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, fontFeatureSettings = "tnum")
                            )
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceTonal)
                                    .clickable {
                                        prefs.adjustTodayCount(p, +1)
                                        refreshState()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Increase", tint = TextPrimary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }

                    HorizontalDivider(color = DividerLine)

                    InlineSwitchRow("Count short videos", trk) {
                        prefs.setPlatformTracked(p, it)
                        trackedMap = ShortPlatform.entries.associateWith { item -> prefs.isPlatformTracked(item) }
                    }
                    InlineSwitchRow("Block feed today", blk) {
                        prefs.setPlatformBlocked(p, it)
                        blockedMap = ShortPlatform.entries.associateWith { item -> prefs.isPlatformBlocked(item) }
                    }
                }
            }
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
            onDismiss = { showDiagnostics = false }
        )
    }

    Scaffold(
        containerColor = BgTrueDark,
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().background(NavSurface)) {
                HorizontalDivider(thickness = 0.5.dp, color = DividerLine)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 10.dp, start = 8.dp, end = 8.dp),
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
                                tint = if (selected) TextPrimary else TextMuted,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                color = if (selected) TextPrimary else TextMuted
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
                .background(BgTrueDark)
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
                    trackedMap = trackedMap,
                    blockedMap = blockedMap,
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
                    onSelectPlatform = { selectedPlatformDialog = it }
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
                                feedLabel = "Reels",
                                platformCount = maxOf(platformCounts[ShortPlatform.INSTAGRAM] ?: 0, 4),
                                totalCount = maxOf(totalToday, 12),
                                dailyLimit = dailyLimit,
                                brainHealth = prefs.computeBrainHealth(maxOf(totalToday, 12)),
                                scrollSeconds = maxOf(scrollSeconds, 185),
                                accentHex = ShortPlatform.INSTAGRAM.accentHex,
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
                    onSelectPlatform = { selectedPlatformDialog = it },
                    onOpenDiagnostics = { showDiagnostics = true }
                )

                BpTab.COMPARE -> CompareTab(
                    userName = userName,
                    myCount = totalToday,
                    myHealth = brainHealth,
                    rivals = rivals,
                    myBattleCode = prefs.generateMyBattleCode(),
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
fun TonalGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceTonal),
        content = content
    )
}

@Composable
fun GroupCaption(text: String) {
    Text(
        text = text,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        color = TextSecondary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
fun InlineSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, color = TextPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BgTrueDark,
                checkedTrackColor = TextPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceSubtle,
                uncheckedBorderColor = Color.Transparent
            )
        )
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
    trackedMap: Map<ShortPlatform, Boolean>,
    blockedMap: Map<ShortPlatform, Boolean>,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSelectPlatform: (ShortPlatform) -> Unit
) {
    val limitRatio = if (dailyLimit > 0) (totalToday.toFloat() / dailyLimit.toFloat()).coerceIn(0f, 1f) else 0f
    val statusColor = when {
        dailyLimit > 0 && totalToday >= dailyLimit -> StatusRed
        dailyLimit > 0 && limitRatio >= 0.75f -> StatusAmber
        else -> StatusGreen
    }
    val remaining = if (dailyLimit > 0) (dailyLimit - totalToday).coerceAtLeast(0) else 0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Editorial Date Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = todayDateHeader(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextMuted,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Summary",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        letterSpacing = (-0.7).sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_flame_streak),
                            contentDescription = "Streak",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${streakDays}d",
                            style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = TextPrimary, fontFeatureSettings = "tnum")
                        )
                    }

                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Detection log",
                        tint = TextSecondary,
                        modifier = Modifier
                            .size(21.dp)
                            .clickable(onClick = onOpenDiagnostics)
                    )
                }
            }
        }

        // Permissions notice (only if needed)
        if (!serviceEnabled || !overlayEnabled) {
            item {
                TonalGroup {
                    if (!serviceEnabled) {
                        PermissionRow("Enable Accessibility service", "Required to detect and close short-video feeds", onRequestAccessibility)
                    }
                    if (!serviceEnabled && !overlayEnabled) {
                        HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    if (!overlayEnabled) {
                        PermissionRow("Allow display over apps", "Required for the live floating counter pill", onRequestOverlay)
                    }
                }
            }
        }

        // Open Canvas Typographic Hero (Apple Screen Time / Linear style — NO boxed card clutter!)
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = "$totalToday",
                            style = TextStyle(
                                fontSize = 68.sp,
                                fontWeight = FontWeight.Light,
                                color = TextPrimary,
                                letterSpacing = (-2.5).sp,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        Text(
                            text = when {
                                dailyLimit == 0 -> "short videos watched today"
                                totalToday >= dailyLimit -> "daily limit of $dailyLimit reached"
                                else -> "$remaining left of $dailyLimit daily limit"
                            },
                            fontSize = 13.5.sp,
                            color = if (dailyLimit > 0 && totalToday >= dailyLimit) StatusRed else TextSecondary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (serviceEnabled) StatusGreen else StatusRed)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (serviceEnabled) "Active" else "Off",
                            fontSize = 12.5.sp,
                            color = TextSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Proportional Multi-Platform Bar (like iOS Storage / Screen Time)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(SurfaceSubtle),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (totalToday > 0) {
                        val denom = if (dailyLimit > 0) maxOf(dailyLimit, totalToday).toFloat() else totalToday.toFloat()
                        ShortPlatform.entries.forEach { p ->
                            val c = platformCounts[p] ?: 0
                            if (c > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight((c.toFloat() / denom).coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(Color(p.accentLong))
                                )
                            }
                        }
                        val unused = (denom - totalToday.toFloat()) / denom
                        if (unused > 0.01f) {
                            Spacer(modifier = Modifier.weight(unused))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                // Clean 3-column inline telemetry with hairline separators
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SurfaceTonal)
                        .padding(vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    InlineMetric("Time spent", formatMinSec(scrollSeconds), TextPrimary, Modifier.weight(1f))
                    Box(modifier = Modifier.width(0.5.dp).height(28.dp).background(DividerLine))
                    InlineMetric("Focus health", "$brainHealth%", statusColor, Modifier.weight(1f))
                    Box(modifier = Modifier.width(0.5.dp).height(28.dp).background(DividerLine))
                    InlineMetric("Distance", String.format(Locale.US, "%.1f m", totalToday * 0.14f), TextPrimary, Modifier.weight(1f))
                }
            }
        }

        // Clean Platform List (Tap any row for manual edit / track / block)
        item {
            Column {
                GroupCaption("Platforms")
                TonalGroup {
                    ShortPlatform.entries.forEachIndexed { index, platform ->
                        val count = platformCounts[platform] ?: 0
                        val tracked = trackedMap[platform] ?: true
                        val blocked = blockedMap[platform] ?: false

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlatform(platform) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = platformIconRes(platform)),
                                contentDescription = platform.displayName,
                                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp))
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${platform.displayName} ${platform.feedLabel}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = TextPrimary
                                )
                                Text(
                                    text = when {
                                        blocked -> "Blocked today"
                                        !tracked -> "Paused"
                                        else -> "Tracking"
                                    },
                                    fontSize = 12.sp,
                                    color = when {
                                        blocked -> StatusRed
                                        !tracked -> TextMuted
                                        else -> TextSecondary
                                    }
                                )
                            }
                            Text(
                                text = "$count",
                                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = TextPrimary, fontFeatureSettings = "tnum")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                        }

                        if (index < ShortPlatform.entries.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(start = 58.dp, end = 16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(StatusAmber))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = TextSecondary)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun InlineMetric(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = valueColor, fontFeatureSettings = "tnum"),
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, fontSize = 11.5.sp, color = TextSecondary, maxLines = 1)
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
    onSelectPlatform: (ShortPlatform) -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Limits", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, letterSpacing = (-0.7).sp)
                Text("Closes short-video feeds while keeping messages open.", fontSize = 13.sp, color = TextSecondary)
            }
        }

        // Daily Quota Group
        item {
            Column {
                GroupCaption("Daily quota")
                TonalGroup {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Videos per day", fontSize = 14.5.sp, color = TextPrimary)
                            Text(
                                text = if (dailyLimit == 0) "Off" else "$totalToday / $dailyLimit",
                                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (dailyLimit > 0 && totalToday >= dailyLimit) StatusRed else TextSecondary, fontFeatureSettings = "tnum")
                            )
                        }
                        SegmentedPicker(
                            options = listOf(15, 30, 50, 75, 100, 0),
                            selected = dailyLimit,
                            labelFor = { if (it == 0) "Off" else "$it" },
                            onSelect = onChangeLimit
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsRowSwitch("Close feed at daily limit", "Shows limit screen and exits short feed", autoBlockAtLimit, onToggleAutoBlock)
                    HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsRowSwitch("Block all short feeds today", "Immediately closes Reels, Shorts, and Spotlight", blockAllDay, onToggleAllDay)
                }
            }
        }

        // Pacing Check-ins
        item {
            Column {
                GroupCaption("Pacing check-ins")
                TonalGroup {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Pause every N videos", fontSize = 14.5.sp, color = TextPrimary)
                        SegmentedPicker(
                            options = listOf(0, 10, 15, 25, 40),
                            selected = breakEveryN,
                            labelFor = { if (it == 0) "Off" else "$it" },
                            onSelect = onChangeBreakStep
                        )
                    }
                }
            }
        }

        // Floating Counter Pill
        item {
            Column {
                GroupCaption("Floating counter pill")
                TonalGroup {
                    SettingsRowSwitch("Show on short feeds", "Appears automatically at top of screen", dynamicIslandOn, onToggleIsland)
                    HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Top offset (${islandOffsetDp}dp)", fontSize = 14.sp, color = TextPrimary)
                            Text(
                                text = "Preview",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceSubtle)
                                    .clickable(onClick = onTestIsland)
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        Slider(
                            value = islandOffsetDp.toFloat(),
                            onValueChange = { onChangeOffset(it.toInt()) },
                            valueRange = 0f..56f,
                            colors = SliderDefaults.colors(
                                thumbColor = TextPrimary,
                                activeTrackColor = TextPrimary,
                                inactiveTrackColor = SurfaceSubtle
                            )
                        )
                    }
                }
            }
        }

        // Per-App Rules & Diagnostics
        item {
            Column {
                GroupCaption("App controls")
                TonalGroup {
                    ShortPlatform.entries.forEachIndexed { idx, p ->
                        val tracked = trackedMap[p] ?: true
                        val blocked = blockedMap[p] ?: false
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlatform(p) }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = platformIconRes(p)),
                                contentDescription = p.displayName,
                                modifier = Modifier.size(24.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("${p.displayName} ${p.feedLabel}", fontSize = 14.5.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                            Text(
                                text = if (blocked) "Blocked" else if (tracked) "Tracking" else "Off",
                                fontSize = 13.sp,
                                color = if (blocked) StatusRed else if (tracked) TextSecondary else TextMuted
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(start = 52.dp, end = 16.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDiagnostics)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Detection log & sensitivity", fontSize = 14.5.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text(sensitivity.label, fontSize = 13.sp, color = TextSecondary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun <T> SegmentedPicker(
    options: List<T>,
    selected: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgTrueDark)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { opt ->
            val isSel = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSel) SurfaceSubtle else Color.Transparent)
                    .clickable { onSelect(opt) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = labelFor(opt),
                    fontSize = 12.5.sp,
                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSel) TextPrimary else TextMuted
                )
            }
        }
    }
}

@Composable
fun SettingsRowSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, color = TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = TextSecondary)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BgTrueDark,
                checkedTrackColor = TextPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceSubtle,
                uncheckedBorderColor = Color.Transparent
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
            Surface(shape = RoundedCornerShape(18.dp), color = SurfaceTonal) {
                Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Add friend", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text("Paste a share code (BP3:...) or enter today's count.", fontSize = 12.5.sp, color = TextSecondary)
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        placeholder = { Text("BP3:Alex:24:88", color = TextMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    HorizontalDivider(color = DividerLine)
                    OutlinedTextField(
                        value = friendName,
                        onValueChange = { friendName = it },
                        placeholder = { Text("Name", color = TextMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = friendCount,
                        onValueChange = { friendCount = it.filter { ch -> ch.isDigit() } },
                        placeholder = { Text("Count today", color = TextMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = TextSecondary) }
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
                            colors = ButtonDefaults.buttonColors(containerColor = TextPrimary, contentColor = BgTrueDark),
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
        contentPadding = PaddingValues(top = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Compare", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, letterSpacing = (-0.7).sp)
                    Text("Lower count leads the day.", fontSize = 13.sp, color = TextSecondary)
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(TextPrimary)
                        .clickable { showAddDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add", tint = BgTrueDark, modifier = Modifier.size(19.dp))
                }
            }
        }

        item {
            TonalGroup {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Your share code", fontSize = 13.5.sp, color = TextSecondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgTrueDark)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = myBattleCode,
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = TextPrimary)
                        )
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy",
                            tint = TextSecondary,
                            modifier = Modifier
                                .size(17.dp)
                                .clickable {
                                    clipboard.setText(AnnotatedString(myBattleCode))
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                }
                        )
                    }
                    Button(
                        onClick = {
                            onShareScore("BrainPulse today\n$userName: $myCount short videos ($myHealth% focus health)\nCode: $myBattleCode")
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TextPrimary, contentColor = BgTrueDark),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Share score", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
        }

        item {
            Column {
                GroupCaption("Head-to-head")
                TonalGroup {
                    rivals.forEachIndexed { idx, rival ->
                        val leading = myCount <= rival.count
                        val maxVal = maxOf(myCount, rival.count, 1)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(rival.name, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (leading) "Ahead" else "Behind",
                                        fontSize = 12.sp,
                                        color = if (leading) StatusGreen else StatusRed
                                    )
                                }
                                if (rival.isFriend) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove",
                                        tint = TextMuted,
                                        modifier = Modifier.size(16.dp).clickable { onRemoveFriend(rival.name) }
                                    )
                                } else {
                                    Text(rival.tag, fontSize = 12.sp, color = TextMuted)
                                }
                            }

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "$userName \u00B7 $myCount",
                                    style = TextStyle(fontSize = 13.sp, color = TextPrimary, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
                                )
                                Text(
                                    text = "${rival.name} \u00B7 ${rival.count}",
                                    style = TextStyle(fontSize = 13.sp, color = TextSecondary, fontFeatureSettings = "tnum")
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
                                        .background(if (leading) StatusGreen else StatusRed)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight((rival.count.toFloat() / maxVal.toFloat()).coerceAtLeast(0.06f))
                                        .fillMaxHeight()
                                        .background(Color(0xFF343844))
                                )
                            }
                        }
                        if (idx < rivals.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = DividerLine, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InsightsTab(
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
            containerColor = SurfaceTonal,
            title = { Text("Reset today's data?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("Clears Instagram, YouTube, Facebook, Snapchat counts and scroll time for today.", color = TextSecondary, fontSize = 13.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    onResetToday()
                }) { Text("Reset", color = StatusRed, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Insights", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, letterSpacing = (-0.7).sp)
                    Text("Past 7 days across all platforms.", fontSize = 13.sp, color = TextSecondary)
                }
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Reset today",
                    tint = TextSecondary,
                    modifier = Modifier.size(21.dp).clickable { showReset = true }
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceTonal)
                    .padding(vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InlineMetric("Daily avg", "$weeklyAvg", TextPrimary, Modifier.weight(1f))
                Box(modifier = Modifier.width(0.5.dp).height(28.dp).background(DividerLine))
                InlineMetric("Est. saved", "${estSavedMins}m", TextPrimary, Modifier.weight(1f))
                Box(modifier = Modifier.width(0.5.dp).height(28.dp).background(DividerLine))
                InlineMetric("Streak", "${streakDays}d", TextPrimary, Modifier.weight(1f))
            }
        }

        item {
            val maxBar = (weeklyRecords.maxOfOrNull { it.total } ?: 1).coerceAtLeast(10)
            Column {
                GroupCaption("7-day activity")
                TonalGroup {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            LegendItem("IG", Color(ShortPlatform.INSTAGRAM.accentLong))
                            LegendItem("YT", Color(ShortPlatform.YOUTUBE.accentLong))
                            LegendItem("FB", Color(ShortPlatform.FACEBOOK.accentLong))
                            LegendItem("SC", Color(ShortPlatform.SNAPCHAT.accentLong))
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().height(152.dp),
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
                                        .background(if (isSel) SurfaceSubtle else Color.Transparent)
                                        .clickable { selectedIdx = idx }
                                        .padding(vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "${rec.total}",
                                        style = TextStyle(
                                            fontSize = 11.sp,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSel || rec.total > 0) TextPrimary else TextMuted,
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
                                            Box(modifier = Modifier.fillMaxSize().background(Color(0xFF232730)))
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
                                        fontWeight = if (isSel) FontWeight.Medium else FontWeight.Normal,
                                        color = if (isSel) TextPrimary else TextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            val title = if (day == null || day.dayLabel == "Today") "Today" else "${day.dayLabel} (${day.dateKey})"
            Column {
                GroupCaption("Breakdown \u00B7 $title")
                TonalGroup {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatRow("Instagram Reels", "${day?.instagram ?: 0}")
                        StatRow("YouTube Shorts", "${day?.youtube ?: 0}")
                        StatRow("Facebook Reels", "${day?.facebook ?: 0}")
                        StatRow("Snapchat Spotlight", "${day?.snapchat ?: 0}")
                        HorizontalDivider(thickness = 0.5.dp, color = DividerLine)
                        StatRow("Scroll time", formatMinSec(day?.scrollSeconds ?: scrollSeconds))
                        StatRow("Feeds blocked", "${day?.blockedCount ?: blockedAttempts}")
                        if (day == null || day.dayLabel == "Today") {
                            StatRow("Focus health", "$brainHealth%")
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
    onChangeSensitivity: (CountSensitivity) -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = SurfaceTonal, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Detection log", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(18.dp).clickable(onClick = onDismiss))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = if (serviceEnabled) "Service connected" else "Service off",
                        fontSize = 12.sp,
                        color = if (serviceEnabled) StatusGreen else StatusRed
                    )
                    Text(
                        text = if (overlayEnabled) "Overlay ready" else "Overlay off",
                        fontSize = 12.sp,
                        color = if (overlayEnabled) StatusGreen else StatusRed
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sensitivity", fontSize = 12.5.sp, color = TextSecondary)
                    SegmentedPicker(
                        options = CountSensitivity.entries,
                        selected = sensitivity,
                        labelFor = { it.label },
                        onSelect = onChangeSensitivity
                    )
                    Text(sensitivity.description, fontSize = 11.5.sp, color = TextMuted)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Recent events", fontSize = 12.5.sp, color = TextSecondary)
                        Text("Clear", fontSize = 12.sp, color = TextMuted, modifier = Modifier.clickable(onClick = onClearLogs))
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 90.dp, max = 185.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgTrueDark)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (logs.isEmpty()) {
                            Text("No events logged yet.", fontSize = 11.5.sp, color = TextMuted)
                        } else {
                            logs.take(10).forEach { entry ->
                                Text(
                                    text = entry,
                                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = TextSecondary),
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
fun LegendItem(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(modifier = Modifier.width(5.dp))
        Text(label, fontSize = 11.5.sp, color = TextSecondary)
    }
}

@Composable
fun StatRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextSecondary, fontSize = 14.sp)
        Text(value, style = TextStyle(color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp, fontFeatureSettings = "tnum"))
    }
}

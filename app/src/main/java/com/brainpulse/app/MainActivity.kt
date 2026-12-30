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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.util.Locale

private val BgObsidian = Color(0xFF07080F)
private val CardSurface = Color(0xFF101321)
private val CardElevated = Color(0xFF181D31)
private val Hairline = Color(0xFF232B45)
private val TextMain = Color(0xFFF8FAFC)
private val TextSub = Color(0xFF94A3B8)
private val TextDim = Color(0xFF64748B)

private val BrainPink = Color(0xFFFF5C97)
private val ElectricCyan = Color(0xFF38BDF8)
private val NeonViolet = Color(0xFF8B5CF6)
private val Emerald = Color(0xFF10B981)
private val Amber = Color(0xFFF59E0B)
private val DangerRed = Color(0xFFEF4444)

enum class BpTab(val label: String, val icon: ImageVector) {
    BRAIN("Brain", Icons.Default.Home),
    BLOCKS("Blocks", Icons.Default.Block),
    BATTLES("Battles", Icons.Default.SportsEsports),
    STATS("Stats", Icons.Default.BarChart)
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
                    primary = BrainPink,
                    secondary = ElectricCyan,
                    background = BgObsidian,
                    surface = CardSurface,
                    onPrimary = Color(0xFF1A0510),
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgObsidian) {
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

    var currentTab by remember { mutableStateOf(BpTab.BRAIN) }

    var serviceEnabled by remember { mutableStateOf(isTrackerServiceEnabled(context)) }
    var overlayEnabled by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    var dailyLimit by remember { mutableStateOf(prefs.dailyLimit) }
    var autoBlockAtLimit by remember { mutableStateOf(prefs.autoBlockAtLimit) }
    var blockAllDay by remember { mutableStateOf(prefs.blockAllDay) }
    var breakEveryN by remember { mutableStateOf(prefs.breakEveryNReels) }
    var dynamicIslandOn by remember { mutableStateOf(prefs.dynamicIslandEnabled) }
    var islandOffsetDp by remember { mutableStateOf(prefs.islandTopOffsetDp) }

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

    val stage = getBrainStage(totalToday, dailyLimit)
    val ambientGlow by animateColorAsState(
        targetValue = stage.auraColor.copy(alpha = 0.14f),
        animationSpec = tween(500),
        label = "ambient"
    )

    Scaffold(
        containerColor = BgObsidian,
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF080A12))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(CardSurface)
                        .border(1.dp, Hairline, RoundedCornerShape(24.dp))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BpTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) BrainPink.copy(alpha = 0.18f) else Color.Transparent,
                            animationSpec = tween(200),
                            label = "tabBg"
                        )
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(pillBg)
                                .clickable { currentTab = tab }
                                .padding(horizontal = if (selected) 15.dp else 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) BrainPink else TextDim,
                                modifier = Modifier.size(21.dp)
                            )
                            if (selected) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(tab.label, color = BrainPink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(ambientGlow, BgObsidian, BgObsidian)))
                .padding(innerPadding)
        ) {
            when (currentTab) {
                BpTab.BRAIN -> BrainHomeTab(
                    serviceEnabled = serviceEnabled,
                    overlayEnabled = overlayEnabled,
                    totalToday = totalToday,
                    dailyLimit = dailyLimit,
                    brainHealth = brainHealth,
                    scrollSeconds = scrollSeconds,
                    streakDays = streakDays,
                    platformCounts = platformCounts,
                    dynamicIslandOn = dynamicIslandOn,
                    islandOffsetDp = islandOffsetDp,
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
                                autoHideAfterMs = 4500L
                            )
                        } else {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        }
                    }
                )

                BpTab.BLOCKS -> BlocksTab(
                    dailyLimit = dailyLimit,
                    totalToday = totalToday,
                    autoBlockAtLimit = autoBlockAtLimit,
                    blockAllDay = blockAllDay,
                    breakEveryN = breakEveryN,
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
                    onToggleTracked = { p, en ->
                        prefs.setPlatformTracked(p, en)
                        trackedMap = ShortPlatform.entries.associateWith { prefs.isPlatformTracked(it) }
                    },
                    onTogglePlatformBlock = { p, blk ->
                        prefs.setPlatformBlocked(p, blk)
                        blockedMap = ShortPlatform.entries.associateWith { prefs.isPlatformBlocked(it) }
                    }
                )

                BpTab.BATTLES -> BattlesTab(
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
                            Toast.makeText(context, "Friend added to today's Battle!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Invalid code format (use BP1:Name:Count:Health)", Toast.LENGTH_SHORT).show()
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
                        context.startActivity(Intent.createChooser(intent, "Share BrainPulse Battle Card"))
                    }
                )

                BpTab.STATS -> StatsTab(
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
fun BrainHomeTab(
    serviceEnabled: Boolean,
    overlayEnabled: Boolean,
    totalToday: Int,
    dailyLimit: Int,
    brainHealth: Int,
    scrollSeconds: Int,
    streakDays: Int,
    platformCounts: Map<ShortPlatform, Int>,
    dynamicIslandOn: Boolean,
    islandOffsetDp: Int,
    onRequestAccessibility: () -> Unit,
    onRequestOverlay: () -> Unit,
    onToggleIsland: (Boolean) -> Unit,
    onChangeOffset: (Int) -> Unit,
    onTestIsland: () -> Unit
) {
    var showDecayPreview by remember { mutableStateOf(false) }
    var simulatedReels by remember { mutableStateOf(totalToday) }

    val displayCount = if (showDecayPreview) simulatedReels else totalToday
    val displayHealth = if (showDecayPreview) {
        val cap = if (dailyLimit > 0) maxOf(dailyLimit * 2, 100) else 200
        (100f * (1f - displayCount.toFloat() / cap.toFloat())).toInt().coerceIn(0, 100)
    } else {
        brainHealth
    }
    val stage = getBrainStage(displayCount, dailyLimit)
    val thumbMeters = String.format(Locale.US, "%.1f m", totalToday * 0.14f)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand Header + SVG Streak Flame
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(BrainPink.copy(alpha = 0.16f))
                            .border(1.dp, BrainPink.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Psychology, contentDescription = null, tint = BrainPink, modifier = Modifier.size(23.dp))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("BrainPulse", fontSize = 23.sp, fontWeight = FontWeight.Black, color = TextMain, letterSpacing = (-0.6).sp)
                        Text("Reels, Shorts & Spotlight Tracker", fontSize = 11.5.sp, color = TextSub)
                    }
                }

                // BrainPal Flame Streak Badge (Custom Vector SVG)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF1D1512))
                        .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_flame_streak),
                        contentDescription = "Streak",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "$streakDays",
                        style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Black, color = Amber, fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        // Permission Setup Strip (Only shown if missing)
        if (!serviceEnabled || !overlayEnabled) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!serviceEnabled) {
                        SetupPill(
                            title = "Accessibility",
                            subtitle = "Enable counter",
                            icon = Icons.Default.Warning,
                            accent = DangerRed,
                            onClick = onRequestAccessibility,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (!overlayEnabled) {
                        SetupPill(
                            title = "Dynamic Island",
                            subtitle = "Allow overlay",
                            icon = Icons.Default.Layers,
                            accent = Amber,
                            onClick = onRequestOverlay,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Signature Living Brain Health Ring Card
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.2.dp, stage.primaryColor.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xFF15192E), Color(0xFF0D101D))))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(stage.primaryColor.copy(alpha = 0.16f))
                                .padding(horizontal = 11.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${stage.title.uppercase(Locale.US)}  •  $displayHealth%",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Black,
                                color = stage.primaryColor,
                                letterSpacing = 0.8.sp
                            )
                        }

                        Text(
                            text = if (showDecayPreview) "Exit Preview" else "Preview Decay",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = ElectricCyan,
                            modifier = Modifier.clickable {
                                showDecayPreview = !showDecayPreview
                                if (showDecayPreview) simulatedReels = maxOf(totalToday, 80)
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    BrainHealthRingHero(
                        reelCount = displayCount,
                        dailyLimit = dailyLimit,
                        brainHealth = displayHealth,
                        size = 240.dp
                    )

                    Text(
                        text = stage.subtitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSub
                    )

                    if (showDecayPreview) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Slide to see what scrolling does to your brain:", fontSize = 11.sp, color = ElectricCyan)
                        Slider(
                            value = simulatedReels.toFloat(),
                            onValueChange = { simulatedReels = it.toInt() },
                            valueRange = 0f..220f,
                            colors = SliderDefaults.colors(thumbColor = BrainPink, activeTrackColor = BrainPink, inactiveTrackColor = CardElevated)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Time Wasted & Thumb Distance Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HomeStatPill("Time Lost", formatMinSec(scrollSeconds), ElectricCyan, Modifier.weight(1f))
                        HomeStatPill("Thumb Scrolled", thumbMeters, NeonViolet, Modifier.weight(1f))
                        HomeStatPill("Brain Health", "$brainHealth%", stage.primaryColor, Modifier.weight(1f))
                    }
                }
            }
        }

        // 4-Platform Breakdown Grid with Custom Vector SVGs!
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Live Platform Counters", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlatformTile(ShortPlatform.INSTAGRAM, platformCounts[ShortPlatform.INSTAGRAM] ?: 0, totalToday, Modifier.weight(1f))
                    PlatformTile(ShortPlatform.YOUTUBE, platformCounts[ShortPlatform.YOUTUBE] ?: 0, totalToday, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlatformTile(ShortPlatform.FACEBOOK, platformCounts[ShortPlatform.FACEBOOK] ?: 0, totalToday, Modifier.weight(1f))
                    PlatformTile(ShortPlatform.SNAPCHAT, platformCounts[ShortPlatform.SNAPCHAT] ?: 0, totalToday, Modifier.weight(1f))
                }
            }
        }

        // Auto Dynamic Island Studio Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto Dynamic Island", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                            Text("Auto-appears on Reels, Shorts, FB & Spotlight", fontSize = 11.5.sp, color = TextSub)
                        }
                        Switch(checked = dynamicIslandOn, onCheckedChange = onToggleIsland)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF06070D))
                            .border(1.dp, Color(0xFF1D243A), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black)
                                .border(1.dp, Color(0xFF34415C), RoundedCornerShape(50))
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFFACC15)))
                            Spacer(modifier = Modifier.width(7.dp))
                            Text("Spotlight", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSub)
                            Spacer(modifier = Modifier.width(7.dp))
                            Box(modifier = Modifier.width(1.dp).height(10.dp).background(Color(0xFF2B354C)))
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = if (dailyLimit > 0) "$totalToday/$dailyLimit" else "$totalToday",
                                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMain, fontFeatureSettings = "tnum")
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF171E30))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(formatMinSec(scrollSeconds), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = BrainPink)
                            }
                        }

                        TextButton(onClick = onTestIsland) {
                            Text("Test", color = ElectricCyan, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = TextDim, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Notch Position Offset", fontSize = 12.sp, color = TextSub)
                        }
                        Text("${islandOffsetDp}dp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ElectricCyan)
                    }
                    Slider(
                        value = islandOffsetDp.toFloat(),
                        onValueChange = { onChangeOffset(it.toInt()) },
                        valueRange = 0f..56f,
                        colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan, inactiveTrackColor = CardElevated)
                    )
                }
            }
        }
    }
}

@Composable
fun PlatformTile(platform: ShortPlatform, count: Int, total: Int, modifier: Modifier = Modifier) {
    val accent = Color(platform.accentLong)
    val share = if (total > 0) (count.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, if (count > 0) accent.copy(alpha = 0.4f) else Hairline),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = platformIconRes(platform)),
                    contentDescription = platform.displayName,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = "$count",
                    style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Black, color = TextMain, fontFeatureSettings = "tnum")
                )
            }
            Column {
                Text(platform.displayName, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Text(platform.feedLabel, fontSize = 11.sp, color = TextSub)
            }
            LinearProgressIndicator(
                progress = { if (count > 0) share.coerceAtLeast(0.08f) else 0f },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                color = accent,
                trackColor = CardElevated
            )
        }
    }
}

@Composable
fun BlocksTab(
    dailyLimit: Int,
    totalToday: Int,
    autoBlockAtLimit: Boolean,
    blockAllDay: Boolean,
    breakEveryN: Int,
    trackedMap: Map<ShortPlatform, Boolean>,
    blockedMap: Map<ShortPlatform, Boolean>,
    onChangeLimit: (Int) -> Unit,
    onToggleAutoBlock: (Boolean) -> Unit,
    onToggleAllDay: (Boolean) -> Unit,
    onChangeBreakStep: (Int) -> Unit,
    onToggleTracked: (ShortPlatform, Boolean) -> Unit,
    onTogglePlatformBlock: (ShortPlatform, Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Reel Blocks & Limits", fontSize = 25.sp, fontWeight = FontWeight.Black, color = TextMain)
                Text("Block ONLY Reels/Shorts/Spotlight — keep DMs & normal apps working", fontSize = 12.5.sp, color = TextSub)
            }
        }

        // All-Day Master Block Hero Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.5.dp, if (blockAllDay) BrainPink else Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(if (blockAllDay) Color(0xFF281224) else CardSurface, CardSurface)))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (blockAllDay) BrainPink.copy(alpha = 0.22f) else CardElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = if (blockAllDay) BrainPink else TextSub)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Block All Short Feeds Today", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                        Text("Instant monk mode across all 4 apps", fontSize = 11.5.sp, color = TextSub)
                    }
                    Switch(checked = blockAllDay, onCheckedChange = onToggleAllDay)
                }
            }
        }

        // Daily Reel Limit Cap Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Daily Reel Cap", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                        Text(
                            text = if (dailyLimit == 0) "Unlimited" else "$totalToday / $dailyLimit",
                            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Black, color = if (dailyLimit > 0 && totalToday >= dailyLimit) DangerRed else BrainPink, fontFeatureSettings = "tnum")
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(15, 30, 50, 75, 100, 0).forEach { cap ->
                            val selected = dailyLimit == cap
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BrainPink.copy(alpha = 0.22f) else CardElevated)
                                    .border(1.dp, if (selected) BrainPink else Color.Transparent, RoundedCornerShape(10.dp))
                                    .clickable { onChangeLimit(cap) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (cap == 0) "∞" else "$cap", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) BrainPink else TextSub)
                            }
                        }
                    }

                    HorizontalDivider(color = Hairline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Block When Cap Reached", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                            Text("Locks short feeds automatically at daily limit", fontSize = 11.5.sp, color = TextSub)
                        }
                        Switch(checked = autoBlockAtLimit, onCheckedChange = onToggleAutoBlock)
                    }
                }
            }
        }

        // Scroll Breaks Card ("Breaks while scrolling")
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Dopamine Breaks While Scrolling", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    Text("Shows a 5-second breathing check-in after every N reels:", fontSize = 11.5.sp, color = TextSub)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 10, 15, 25, 40).forEach { step ->
                            val selected = breakEveryN == step
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) ElectricCyan.copy(alpha = 0.2f) else CardElevated)
                                    .border(1.dp, if (selected) ElectricCyan else Color.Transparent, RoundedCornerShape(10.dp))
                                    .clickable { onChangeBreakStep(step) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (step == 0) "Off" else "$step", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) ElectricCyan else TextSub)
                            }
                        }
                    }
                }
            }
        }

        // Per-Platform Rules (Instagram, YouTube, Facebook, Snapchat)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Per-Platform Controls", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    ShortPlatform.entries.forEach { platform ->
                        val isTracked = trackedMap[platform] ?: true
                        val isBlocked = blockedMap[platform] ?: false
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF0B0E1A))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = platformIconRes(platform)),
                                contentDescription = platform.displayName,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${platform.displayName} ${platform.feedLabel}", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
                                Text(
                                    text = when {
                                        isBlocked -> "Blocked all day"
                                        isTracked -> "Tracking live"
                                        else -> "Paused"
                                    },
                                    fontSize = 11.sp,
                                    color = if (isBlocked) DangerRed else if (isTracked) Emerald else TextDim
                                )
                            }

                            // Track Toggle Pill
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isTracked) Emerald.copy(alpha = 0.16f) else CardElevated)
                                    .border(1.dp, if (isTracked) Emerald else Hairline, RoundedCornerShape(10.dp))
                                    .clickable { onToggleTracked(platform, !isTracked) }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            ) {
                                Text(if (isTracked) "Track" else "Off", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isTracked) Emerald else TextDim)
                            }

                            Spacer(modifier = Modifier.width(7.dp))

                            // Block Toggle Pill
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isBlocked) DangerRed.copy(alpha = 0.2f) else CardElevated)
                                    .border(1.dp, if (isBlocked) DangerRed else Hairline, RoundedCornerShape(10.dp))
                                    .clickable { onTogglePlatformBlock(platform, !isBlocked) }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            ) {
                                Text(if (isBlocked) "Locked" else "Block", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isBlocked) DangerRed else TextSub)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BattlesTab(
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
    var showAddDialog by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var friendNameInput by remember { mutableStateOf("") }
    var friendCountInput by remember { mutableStateOf("") }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = CardSurface,
            title = { Text("Add Friend to Battle", color = TextMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Paste a friend's Battle Code (BP1:...) OR enter manually:", fontSize = 12.sp, color = TextSub)
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        placeholder = { Text("BP1:Alex:28:86", color = TextDim) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    HorizontalDivider(color = Hairline)
                    OutlinedTextField(
                        value = friendNameInput,
                        onValueChange = { friendNameInput = it },
                        placeholder = { Text("Friend Name", color = TextDim) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = friendCountInput,
                        onValueChange = { friendCountInput = it.filter { ch -> ch.isDigit() } },
                        placeholder = { Text("Their reel count today", color = TextDim) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (codeInput.isNotBlank()) {
                        if (onImportCode(codeInput)) {
                            codeInput = ""
                            showAddDialog = false
                        }
                    } else if (friendNameInput.isNotBlank()) {
                        onAddManualFriend(friendNameInput, friendCountInput.toIntOrNull() ?: 0)
                        friendNameInput = ""
                        friendCountInput = ""
                        showAddDialog = false
                    }
                }) {
                    Text("Add Battle", color = BrainPink, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = TextSub) }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_battle_swords),
                        contentDescription = null,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Scroll Battles", fontSize = 24.sp, fontWeight = FontWeight.Black, color = TextMain)
                        Text("Lower reel count wins today!", fontSize = 12.sp, color = ElectricCyan)
                    }
                }
                FilledIconButton(
                    onClick = { showAddDialog = true },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = BrainPink)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Friend", tint = Color.Black)
                }
            }
        }

        // My Shareable Battle Code Card (100% offline peer-to-peer sharing via WhatsApp!)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.2.dp, NeonViolet.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(listOf(Color(0xFF1A1433), CardSurface)))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Challenge Friends on WhatsApp", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    Text("Share your live Battle Code — whoever scrolled LESS wins!", fontSize = 12.sp, color = TextSub)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0A0C16))
                            .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(myBattleCode, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ElectricCyan)
                        IconButton(
                            onClick = { clipboard.setText(AnnotatedString(myBattleCode)) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = TextSub, modifier = Modifier.size(17.dp))
                        }
                    }

                    Button(
                        onClick = {
                            val msg = "BrainPulse Scroll Battle!\n$userName: $myCount reels today (Brain Health: $myHealth%).\nCan you beat my lower count? Paste my code in BrainPulse:\n$myBattleCode"
                            onShareScore(msg)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrainPink),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share Battle Card", color = Color.Black, fontWeight = FontWeight.Black)
                    }
                }
            }
        }

        // Head-to-Head VS Cards
        items(rivals.size) { index ->
            val rival = rivals[index]
            val iAmWinning = myCount <= rival.count
            val maxVal = maxOf(myCount, rival.count, 1)

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, if (iAmWinning) Emerald.copy(alpha = 0.5f) else DangerRed.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.EmojiEvents,
                                contentDescription = null,
                                tint = if (iAmWinning) Emerald else Amber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (iAmWinning) "YOU ARE WINNING" else "${rival.name.uppercase(Locale.US)} LEADS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = if (iAmWinning) Emerald else DangerRed,
                                letterSpacing = 0.8.sp
                            )
                        }
                        if (rival.isFriend) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove",
                                tint = TextDim,
                                modifier = Modifier.size(18.dp).clickable { onRemoveFriend(rival.name) }
                            )
                        } else {
                            Text(rival.tag, fontSize = 11.sp, color = TextDim, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text(userName, fontSize = 12.sp, color = TextSub)
                            Text(
                                text = "$myCount",
                                style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Black, color = if (iAmWinning) Emerald else BrainPink, fontFeatureSettings = "tnum")
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(CardElevated)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("VS", fontSize = 12.sp, fontWeight = FontWeight.Black, color = TextSub)
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(rival.name, fontSize = 12.sp, color = TextSub)
                            Text(
                                text = "${rival.count}",
                                style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Black, color = if (!iAmWinning) Emerald else TextMain, fontFeatureSettings = "tnum")
                            )
                        }
                    }

                    // Dual comparison bar
                    Row(modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            modifier = Modifier
                                .weight((myCount.toFloat() / maxVal.toFloat()).coerceAtLeast(0.08f))
                                .fillMaxHeight()
                                .background(if (iAmWinning) Emerald else BrainPink)
                        )
                        Box(
                            modifier = Modifier
                                .weight((rival.count.toFloat() / maxVal.toFloat()).coerceAtLeast(0.08f))
                                .fillMaxHeight()
                                .background(NeonViolet)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatsTab(
    totalToday: Int,
    scrollSeconds: Int,
    blockedAttempts: Int,
    streakDays: Int,
    brainHealth: Int,
    weeklyRecords: List<DailyScrollRecord>,
    onResetToday: () -> Unit
) {
    var showResetDialog by remember { mutableStateOf(false) }
    var selectedIdx by remember { mutableStateOf(weeklyRecords.lastIndex.coerceAtLeast(0)) }

    val day = weeklyRecords.getOrNull(selectedIdx)
    val weeklyTotal = weeklyRecords.sumOf { it.total }
    val weeklyAvg = weeklyTotal / 7
    val estSavedMins = ((blockedAttempts * 45) / 60).coerceAtLeast(0)

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = CardSurface,
            title = { Text("Reset Today's Counters?", color = TextMain) },
            text = { Text("Sets today's Instagram, YouTube, Facebook, Snapchat counts and timer back to 0.", color = TextSub) },
            confirmButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    onResetToday()
                }) { Text("Reset", color = DangerRed, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel", color = TextSub) }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Scroll Analytics", fontSize = 25.sp, fontWeight = FontWeight.Black, color = TextMain)
                    Text("Tap any bar to inspect all 4 platforms", fontSize = 12.5.sp, color = TextSub)
                }
                IconButton(onClick = { showResetDialog = true }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reset", tint = TextSub)
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeStatPill("7-Day Avg", "$weeklyAvg/d", ElectricCyan, Modifier.weight(1f))
                HomeStatPill("Est. Saved", "${estSavedMins}m", Emerald, Modifier.weight(1f))
                HomeStatPill("Streak", "${streakDays}d", Amber, Modifier.weight(1f))
            }
        }

        // 7-Day 4-Platform Stacked Bar Chart
        item {
            val maxBar = (weeklyRecords.maxOfOrNull { it.total } ?: 1).coerceAtLeast(10)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("7-Day Multi-Platform Scrolls", fontWeight = FontWeight.Bold, color = TextMain)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LegendDot("IG", Color(ShortPlatform.INSTAGRAM.accentLong))
                        LegendDot("YT", Color(ShortPlatform.YOUTUBE.accentLong))
                        LegendDot("FB", Color(ShortPlatform.FACEBOOK.accentLong))
                        LegendDot("Snap", Color(ShortPlatform.SNAPCHAT.accentLong))
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        weeklyRecords.forEachIndexed { idx, rec ->
                            val isSel = idx == selectedIdx
                            val hFrac = (rec.total.toFloat() / maxBar.toFloat()).coerceIn(0.06f, 1f)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSel) CardElevated.copy(alpha = 0.8f) else Color.Transparent)
                                    .clickable { selectedIdx = idx }
                                    .padding(vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${rec.total}",
                                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isSel || rec.total > 0) TextMain else TextDim, fontFeatureSettings = "tnum")
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Column(
                                    modifier = Modifier
                                        .width(20.dp)
                                        .height((105f * hFrac).dp)
                                        .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                                ) {
                                    if (rec.total == 0) {
                                        Box(modifier = Modifier.fillMaxSize().background(CardElevated))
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
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSel) BrainPink else TextSub
                                )
                            }
                        }
                    }
                }
            }
        }

        // Day Breakdown Card
        item {
            val title = if (day == null || day.dayLabel == "Today") "Today's Breakdown" else "${day.dayLabel} (${day.dateKey})"
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(title, fontWeight = FontWeight.Bold, color = TextMain, fontSize = 16.sp)
                        Text("Health $brainHealth%", color = BrainPink, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    StatLine("Instagram Reels", "${day?.instagram ?: 0} reels", Color(ShortPlatform.INSTAGRAM.accentLong))
                    StatLine("YouTube Shorts", "${day?.youtube ?: 0} shorts", Color(ShortPlatform.YOUTUBE.accentLong))
                    StatLine("Facebook Reels", "${day?.facebook ?: 0} reels", Color(ShortPlatform.FACEBOOK.accentLong))
                    StatLine("Snapchat Spotlight", "${day?.snapchat ?: 0} snaps", Color(ShortPlatform.SNAPCHAT.accentLong))
                    HorizontalDivider(color = Hairline)
                    StatLine("Total Scroll Time", formatMinSec(day?.scrollSeconds ?: scrollSeconds), ElectricCyan)
                    StatLine("Feeds Blocked", "${day?.blockedCount ?: blockedAttempts} times", Emerald)
                }
            }
        }
    }
}

@Composable
fun SetupPill(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
        }
    }
}

@Composable
fun HomeStatPill(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0A0D18))
            .border(1.dp, Hairline, RoundedCornerShape(14.dp))
            .padding(vertical = 9.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Black, color = accent, fontFeatureSettings = "tnum"), maxLines = 1)
        Text(label, fontSize = 10.sp, color = TextSub, maxLines = 1)
    }
}

@Composable
fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = TextSub)
    }
}

@Composable
fun StatLine(label: String, value: String, accent: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextSub, fontSize = 13.5.sp)
        Text(value, style = TextStyle(color = accent, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, fontFeatureSettings = "tnum"))
    }
}

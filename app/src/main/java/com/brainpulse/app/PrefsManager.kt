package com.brainpulse.app

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class ShortPlatform(
    val id: String,
    val displayName: String,
    val feedLabel: String,
    val accentHex: String,
    val accentLong: Long,
    val packages: Set<String>
) {
    INSTAGRAM(
        id = "instagram",
        displayName = "Instagram",
        feedLabel = "Reels",
        accentHex = "#E1306C",
        accentLong = 0xFFE1306CL,
        packages = setOf("com.instagram.android", "com.instagram.lite")
    ),
    YOUTUBE(
        id = "youtube",
        displayName = "YouTube",
        feedLabel = "Shorts",
        accentHex = "#FF2D2D",
        accentLong = 0xFFFF2D2DL,
        packages = setOf("com.google.android.youtube", "app.revanced.android.youtube")
    ),
    FACEBOOK(
        id = "facebook",
        displayName = "Facebook",
        feedLabel = "FB Reels",
        accentHex = "#1877F2",
        accentLong = 0xFF1877F2L,
        packages = setOf("com.facebook.katana", "com.facebook.lite")
    ),
    SNAPCHAT(
        id = "snapchat",
        displayName = "Snapchat",
        feedLabel = "Spotlight",
        accentHex = "#FACC15",
        accentLong = 0xFFFACC15L,
        packages = setOf("com.snapchat.android")
    );

    companion object {
        fun fromPackage(pkg: String): ShortPlatform? {
            return entries.firstOrNull { it.packages.contains(pkg) }
        }
    }
}

data class DailyScrollRecord(
    val dateKey: String,
    val dayLabel: String,
    val instagram: Int,
    val youtube: Int,
    val facebook: Int,
    val snapchat: Int,
    val scrollSeconds: Int,
    val blockedCount: Int
) {
    val total: Int get() = instagram + youtube + facebook + snapchat
}

data class BattleRival(
    val id: String,
    val name: String,
    val tag: String,
    val count: Int,
    val isFriend: Boolean
)

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("brainpulse_prefs_v1", Context.MODE_PRIVATE)

    private fun dateKey(offsetDays: Int = 0): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, offsetDays)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    private fun dayLabel(offsetDays: Int = 0): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, offsetDays)
        return SimpleDateFormat("EEE", Locale.US).format(cal.time)
    }

    // Core BrainPal Settings
    var dailyLimit: Int
        get() = prefs.getInt("daily_limit", 50) // 0 = unlimited
        set(value) = prefs.edit().putInt("daily_limit", value.coerceIn(0, 250)).apply()

    var autoBlockAtLimit: Boolean
        get() = prefs.getBoolean("auto_block_at_limit", true)
        set(value) = prefs.edit().putBoolean("auto_block_at_limit", value).apply()

    var blockAllDay: Boolean
        get() = prefs.getBoolean("block_all_day", false)
        set(value) = prefs.edit().putBoolean("block_all_day", value).apply()

    var strictLock: Boolean
        get() = prefs.getBoolean("strict_lock", false)
        set(value) = prefs.edit().putBoolean("strict_lock", value).apply()

    var breakEveryNReels: Int
        get() = prefs.getInt("break_every_n", 15) // 0 = off
        set(value) = prefs.edit().putInt("break_every_n", value).apply()

    var dynamicIslandEnabled: Boolean
        get() = prefs.getBoolean("dynamic_island_enabled", true)
        set(value) = prefs.edit().putBoolean("dynamic_island_enabled", value).apply()

    var islandTopOffsetDp: Int
        get() = prefs.getInt("island_top_offset_dp", 8)
        set(value) = prefs.edit().putInt("island_top_offset_dp", value.coerceIn(0, 64)).apply()

    var userDisplayName: String
        get() = prefs.getString("user_name", "You") ?: "You"
        set(value) = prefs.edit().putString("user_name", value.trim().ifEmpty { "You" }).apply()

    // Per-platform tracking & blocking toggles
    fun isPlatformTracked(platform: ShortPlatform): Boolean {
        return prefs.getBoolean("track_${platform.id}", true)
    }

    fun setPlatformTracked(platform: ShortPlatform, enabled: Boolean) {
        prefs.edit().putBoolean("track_${platform.id}", enabled).apply()
    }

    fun isPlatformBlocked(platform: ShortPlatform): Boolean {
        return prefs.getBoolean("block_${platform.id}", false)
    }

    fun setPlatformBlocked(platform: ShortPlatform, blocked: Boolean) {
        prefs.edit().putBoolean("block_${platform.id}", blocked).apply()
    }

    // Platform counts
    fun getTodayCount(platform: ShortPlatform): Int {
        return prefs.getInt("cnt_${platform.id}_${dateKey()}", 0)
    }

    fun incrementCount(platform: ShortPlatform): Int {
        val k = "cnt_${platform.id}_${dateKey()}"
        val next = prefs.getInt(k, 0) + 1
        prefs.edit().putInt(k, next).apply()
        markActiveDay()
        return next
    }

    fun getTodayTotal(): Int {
        return ShortPlatform.entries.sumOf { getTodayCount(it) }
    }

    fun getTodayScrollSeconds(): Int = prefs.getInt("sec_${dateKey()}", 0)

    fun addScrollSeconds(deltaSec: Int): Int {
        if (deltaSec <= 0) return getTodayScrollSeconds()
        val k = "sec_${dateKey()}"
        val next = prefs.getInt(k, 0) + deltaSec
        prefs.edit().putInt(k, next).apply()
        return next
    }

    fun getTodayBlockedAttempts(): Int = prefs.getInt("blk_${dateKey()}", 0)

    fun incrementBlockedAttempts(): Int {
        val k = "blk_${dateKey()}"
        val next = prefs.getInt(k, 0) + 1
        prefs.edit().putInt(k, next).apply()
        return next
    }

    // Brain Health (100% at 0 reels -> 0% at max(200, dailyLimit*2))
    fun computeBrainHealth(reelCount: Int = getTodayTotal()): Int {
        val fryThreshold = if (dailyLimit > 0) maxOf(dailyLimit * 2, 100) else 200
        val ratio = reelCount.toFloat() / fryThreshold.toFloat()
        return (100f * (1f - ratio)).toInt().coerceIn(0, 100)
    }

    // Streak: consecutive days active under daily limit (just like BrainPal's flame!)
    fun markActiveDay() {
        prefs.edit().putBoolean("active_${dateKey()}", true).apply()
    }

    fun getCleanStreakDays(): Int {
        markActiveDay()
        val cap = if (dailyLimit > 0) dailyLimit else 100
        var streak = 0
        for (i in 0 until 90) {
            val k = dateKey(-i)
            val wasActive = prefs.getBoolean("active_$k", false)
            if (!wasActive && i > 0) break
            val dayTotal = ShortPlatform.entries.sumOf { prefs.getInt("cnt_${it.id}_$k", 0) }
            if (dayTotal <= cap) {
                streak++
            } else {
                break
            }
        }
        return streak.coerceAtLeast(if (getTodayTotal() <= cap) 1 else 0)
    }

    fun getLast7Days(): List<DailyScrollRecord> {
        val list = mutableListOf<DailyScrollRecord>()
        for (offset in -6..0) {
            val k = dateKey(offset)
            list.add(
                DailyScrollRecord(
                    dateKey = k,
                    dayLabel = if (offset == 0) "Today" else dayLabel(offset),
                    instagram = prefs.getInt("cnt_instagram_$k", 0),
                    youtube = prefs.getInt("cnt_youtube_$k", 0),
                    facebook = prefs.getInt("cnt_facebook_$k", 0),
                    snapchat = prefs.getInt("cnt_snapchat_$k", 0),
                    scrollSeconds = prefs.getInt("sec_$k", 0),
                    blockedCount = prefs.getInt("blk_$k", 0)
                )
            )
        }
        return list
    }

    fun resetTodayCounts() {
        val k = dateKey()
        val ed = prefs.edit()
        ShortPlatform.entries.forEach { ed.putInt("cnt_${it.id}_$k", 0) }
        ed.putInt("sec_$k", 0)
        ed.putInt("blk_$k", 0)
        ed.apply()
    }

    // Offline Scroll Battles (Friends via Shareable Code + Built-in Challengers)
    fun getFriendBattles(): List<BattleRival> {
        val raw = prefs.getString("friends_raw_${dateKey()}", "") ?: ""
        val friends = mutableListOf<BattleRival>()
        if (raw.isNotBlank()) {
            raw.split(";;").forEachIndexed { idx, entry ->
                val parts = entry.split("|")
                if (parts.size >= 2) {
                    val name = parts[0]
                    val cnt = parts[1].toIntOrNull() ?: 0
                    friends.add(BattleRival("f_$idx", name, "Friend Challenge", cnt, true))
                }
            }
        }
        return friends
    }

    fun addOrUpdateFriendBattle(name: String, count: Int) {
        val cleanName = name.trim().replace("|", "").replace(";", "").take(18)
        if (cleanName.isEmpty()) return
        val existing = getFriendBattles().toMutableList()
        val idx = existing.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        val updatedItem = BattleRival("f_${existing.size}", cleanName, "Friend Challenge", count.coerceIn(0, 9999), true)
        if (idx >= 0) existing[idx] = updatedItem else existing.add(0, updatedItem)
        val serialized = existing.joinToString(";;") { "${it.name}|${it.count}" }
        prefs.edit().putString("friends_raw_${dateKey()}", serialized).apply()
    }

    fun removeFriendBattle(name: String) {
        val existing = getFriendBattles().filterNot { it.name.equals(name, ignoreCase = true) }
        val serialized = existing.joinToString(";;") { "${it.name}|${it.count}" }
        prefs.edit().putString("friends_raw_${dateKey()}", serialized).apply()
    }

    fun getAllBattleRivals(): List<BattleRival> {
        val builtIn = listOf(
            BattleRival("bot_monk", "Zen Monk", "Hard Mode", 15, false),
            BattleRival("bot_focus", "Study Ace", "Balanced", 35, false),
            BattleRival("bot_avg", "Avg Scroller", "Easy Mode", 90, false)
        )
        return getFriendBattles() + builtIn
    }

    fun generateMyBattleCode(): String {
        val cleanName = userDisplayName.replace(" ", "_").replace("|", "").replace(":", "").take(14)
        return "BP1:$cleanName:${getTodayTotal()}:${computeBrainHealth()}"
    }

    fun importBattleCode(code: String): Boolean {
        val trimmed = code.trim()
        if (!trimmed.startsWith("BP1:")) return false
        val parts = trimmed.split(":")
        if (parts.size < 3) return false
        val name = parts[1].replace("_", " ").trim()
        val count = parts[2].toIntOrNull() ?: return false
        if (name.isEmpty()) return false
        addOrUpdateFriendBattle(name, count)
        return true
    }
}

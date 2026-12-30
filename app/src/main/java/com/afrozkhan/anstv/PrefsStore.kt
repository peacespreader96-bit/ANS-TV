package com.afrozkhan.anstv

import android.content.Context
import java.io.File

enum class AuroraTheme(
    val id: String,
    val displayName: String,
    val primaryColor: Int,
    val secondaryColor: Int,
    val warmColor: Int
) {
    PRISMATIC("prismatic", "Prismatic Nebula", 0xFF8B5CF6.toInt(), 0xFF00E5FF.toInt(), 0xFFFFB74D.toInt()),
    ROYAL_GOLD("royal_gold", "Royal Gold", 0xFFF59E0B.toInt(), 0xFFFDE68A.toInt(), 0xFFEA580C.toInt()),
    CRIMSON_NOIR("crimson_noir", "Crimson Noir", 0xFFE11D48.toInt(), 0xFFFB7185.toInt(), 0xFF7C3AED.toInt()),
    CYBER_EMERALD("cyber_emerald", "Cyber Emerald", 0xFF10B981.toInt(), 0xFF06B6D4.toInt(), 0xFF34D399.toInt());

    companion object {
        fun fromId(id: String?): AuroraTheme =
            entries.firstOrNull { it.id == id } ?: PRISMATIC
    }
}

enum class WallpaperMode(val id: String) {
    SHADER("shader"),
    IMAGE("image"),
    VIDEO("video");

    companion object {
        fun fromId(id: String?): WallpaperMode =
            entries.firstOrNull { it.id == id } ?: SHADER
    }
}

/**
 * Single SharedPreferences store for all ANS v2.0 settings:
 * - First-run brand renamer (Top-Left Brand, Aurora Center Name, Boot Greeting)
 * - Aurora theme, wallpaper photo/video path, sound toggle, screensaver timeout, stats pill
 * - Per-app custom names, custom banner paths, hidden set, dock ordering
 */
class PrefsStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isBrandSetupDone: Boolean
        get() = prefs.getBoolean(KEY_BRAND_SETUP_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_BRAND_SETUP_DONE, value).apply()

    var brandTopLeft: String
        get() = prefs.getString(KEY_BRAND_TOP, DEFAULT_BRAND_TOP).orEmpty().ifBlank { DEFAULT_BRAND_TOP }
        set(value) = prefs.edit().putString(KEY_BRAND_TOP, value.trim().ifBlank { DEFAULT_BRAND_TOP }).apply()

    var brandCenterAurora: String
        get() = prefs.getString(KEY_BRAND_CENTER, DEFAULT_BRAND_CENTER).orEmpty().ifBlank { DEFAULT_BRAND_CENTER }
        set(value) = prefs.edit().putString(KEY_BRAND_CENTER, value.trim().ifBlank { DEFAULT_BRAND_CENTER }).apply()

    var splashGreeting: String
        get() = prefs.getString(KEY_SPLASH_GREETING, DEFAULT_GREETING).orEmpty().ifBlank { DEFAULT_GREETING }
        set(value) = prefs.edit().putString(KEY_SPLASH_GREETING, value.trim().ifBlank { DEFAULT_GREETING }).apply()

    var auroraTheme: AuroraTheme
        get() = AuroraTheme.fromId(prefs.getString(KEY_AURORA_THEME, AuroraTheme.PRISMATIC.id))
        set(value) = prefs.edit().putString(KEY_AURORA_THEME, value.id).apply()

    var wallpaperMode: WallpaperMode
        get() = WallpaperMode.fromId(prefs.getString(KEY_WALLPAPER_MODE, WallpaperMode.SHADER.id))
        set(value) = prefs.edit().putString(KEY_WALLPAPER_MODE, value.id).apply()

    var wallpaperSource: String
        get() = prefs.getString(KEY_WALLPAPER_SOURCE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_WALLPAPER_SOURCE, value).apply()

    var auroraMotionEnabled: Boolean
        get() = prefs.getBoolean(KEY_AURORA_MOTION, true)
        set(value) = prefs.edit().putBoolean(KEY_AURORA_MOTION, value).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUND_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SOUND_ENABLED, value).apply()

    var showStatsPill: Boolean
        get() = prefs.getBoolean(KEY_SHOW_STATS, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_STATS, value).apply()

    /** Idle screensaver timeout in seconds (0 = disabled, default 120s = 2 min). */
    var screensaverTimeoutSec: Int
        get() = prefs.getInt(KEY_SCREENSAVER_SEC, 120)
        set(value) = prefs.edit().putInt(KEY_SCREENSAVER_SEC, value.coerceAtLeast(0)).apply()

    fun getHiddenPackages(): Set<String> =
        prefs.getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()

    fun saveHiddenPackages(set: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN, set).apply()
    }

    fun getSavedOrder(): List<String> {
        val raw = prefs.getString(KEY_ORDER, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(',').filter { it.isNotBlank() }
    }

    fun saveOrder(order: List<String>) {
        prefs.edit().putString(KEY_ORDER, order.joinToString(",")).apply()
    }

    fun getCustomAppName(packageName: String): String? {
        val value = prefs.getString("$PREFIX_APP_NAME$packageName", null)
        return value?.takeIf { it.isNotBlank() }
    }

    fun setCustomAppName(packageName: String, customName: String?) {
        val editor = prefs.edit()
        if (customName.isNullOrBlank()) {
            editor.remove("$PREFIX_APP_NAME$packageName")
        } else {
            editor.putString("$PREFIX_APP_NAME$packageName", customName.trim())
        }
        editor.apply()
    }

    fun customBannerFile(packageName: String): File {
        val dir = File(context.filesDir, "banners")
        if (!dir.exists()) dir.mkdirs()
        val safe = packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(dir, "$safe.jpg")
    }

    fun hasCustomBanner(packageName: String): Boolean {
        val f = customBannerFile(packageName)
        return f.exists() && f.length() > 0L
    }

    fun clearCustomBanner(packageName: String) {
        runCatching { customBannerFile(packageName).delete() }
    }

    fun clearWallpaper() {
        wallpaperMode = WallpaperMode.SHADER
        wallpaperSource = ""
    }

    companion object {
        private const val PREFS_NAME = "ans_launcher_prefs"
        private const val KEY_BRAND_SETUP_DONE = "brand_setup_done"
        private const val KEY_BRAND_TOP = "brand_top_left"
        private const val KEY_BRAND_CENTER = "brand_center_aurora"
        private const val KEY_SPLASH_GREETING = "splash_greeting"
        private const val KEY_AURORA_THEME = "aurora_theme"
        private const val KEY_WALLPAPER_MODE = "wallpaper_mode"
        private const val KEY_WALLPAPER_SOURCE = "wallpaper_source"
        private const val KEY_AURORA_MOTION = "aurora_motion_enabled"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_SHOW_STATS = "show_stats_pill"
        private const val KEY_SCREENSAVER_SEC = "screensaver_timeout_sec"
        private const val KEY_HIDDEN = "hidden_packages"
        private const val KEY_ORDER = "package_order"
        private const val PREFIX_APP_NAME = "custom_name_"

        const val DEFAULT_BRAND_TOP = "ANS"
        const val DEFAULT_BRAND_CENTER = "KHANS"
        const val DEFAULT_GREETING = "WELCOME BOSS"
    }
}
